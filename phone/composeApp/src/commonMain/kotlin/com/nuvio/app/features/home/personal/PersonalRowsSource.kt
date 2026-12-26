package com.nuvio.app.features.home.personal

import com.nuvio.app.core.sync.AppForegroundMonitor
import com.nuvio.app.core.sync.AppVisibility
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.TmdbCollectionFilters
import com.nuvio.app.features.collection.TmdbCollectionMediaType
import com.nuvio.app.features.collection.TmdbCollectionSort
import com.nuvio.app.features.collection.TmdbCollectionSourceResolver
import com.nuvio.app.features.collection.builtin.BuiltInFolder
import com.nuvio.app.features.collection.builtin.BuiltInLabels
import com.nuvio.app.features.collection.builtin.BuiltInMoment
import com.nuvio.app.features.collection.builtin.BuiltInQuery
import com.nuvio.app.features.collection.builtin.BuiltInTitle
import com.nuvio.app.features.collection.builtin.SourceCatalogs
import com.nuvio.app.features.collection.builtin.discover
import com.nuvio.app.features.collection.builtin.firstPage
import com.nuvio.app.features.collection.builtin.interleaved
import com.nuvio.app.features.collection.builtin.sources
import com.nuvio.app.features.collection.builtin.trending
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.toMetaPreview
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.trakt.TraktPlatformClock
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.personal_because
import nuvio.composeapp.generated.resources.personal_country
import nuvio.composeapp.generated.resources.personal_genre
import nuvio.composeapp.generated.resources.personal_popular
import nuvio.composeapp.generated.resources.personal_source
import nuvio.composeapp.generated.resources.personal_top_rated
import nuvio.composeapp.generated.resources.personal_trending
import nuvio.composeapp.generated.resources.personal_watchlist
import org.jetbrains.compose.resources.getString

/**
 * Makes Home's personal rows from what the profile watched and saved, and makes them again when that changes, when a day
 * passes, or after a few hours. Nothing about the person leaves the phone except the titles that are looked up.
 */
internal object PersonalRowsSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)) // so that a maker needs no locks
    private var job: Job? = null

    /** Today as an ISO date, and where the phone is from. Tests set others. */
    internal var today: () -> String = CurrentDateProvider::todayIsoDate
    internal var country: () -> Country? = ::deviceCountry

    /** [profile] is only compared: another profile starts from nothing. */
    private data class Inputs(val profile: String?, val addons: List<ManagedAddon>, val hasTmdbKey: Boolean)

    /** Follows the current profile from now on. Called again, it also picks up a new app language. */
    fun start() {
        TmdbSettingsRepository.ensureLoaded()
        LibraryRepository.ensureLoaded()
        WatchedRepository.ensureLoaded()
        WatchProgressRepository.ensureLoaded()
        job?.cancel()
        job = scope.launch {
            combine(
                ProfileRepository.state.map { profileKey() }.distinctUntilChanged(),
                AddonRepository.uiState.map { state -> state.addons.map { it.copy(isRefreshing = false, errorMessage = null) } }.distinctUntilChanged(),
                TmdbSettingsRepository.uiState.map { TmdbSettingsRepository.effectiveApiKey().isNotBlank() }.distinctUntilChanged(),
                ::Inputs,
            ).distinctUntilChanged().collectLatest { inputs ->
                val maker = PersonalRowsMaker(inputs.addons, inputs.hasTmdbKey)
                combine(tastes(), moments()) { taste, _ -> taste }.collectLatest { taste ->
                    delay(SettleMs) // several repositories answer at once when a profile opens
                    val sections = maker.sections(taste, today(), country())
                    if (inputs.profile == profileKey()) HomeRepository.setPersonalSections(sections)
                }
            }
        }
    }

    private fun profileKey(): String? = ProfileRepository.state.value.activeProfile?.let { "${it.userId}|${it.id}" }

    /** Waits for the history, or Home would lose its last rows until it is read. */
    private fun tastes() = combine(WatchedRepository.uiState, WatchProgressRepository.uiState, LibraryRepository.uiState) { watched, progress, library ->
        if (watched.isLoaded) tasteOf(watched.items, progress.entries, library, LibraryRepository.libraryListTabs()) else null
    }.filterNotNull().distinctUntilChanged()

    private fun moments() = merge(
        flow {
            while (true) {
                emit(Unit)
                delay(CheckEveryMs)
            }
        },
        AppForegroundMonitor.events().filter { it == AppVisibility.Foreground }.map { }.flowOn(Dispatchers.Main),
    )

    /** Stops following. For tests. */
    internal fun stop() {
        job?.cancel()
        job = null
        today = CurrentDateProvider::todayIsoDate
        country = ::deviceCountry
    }

    private const val SettleMs = 1_500L
    private const val CheckEveryMs = 60 * 60 * 1000L
}

private const val AnswersLastMs = 6 * 60 * 60 * 1000L
private const val MaxRequests = 4
private const val PagesOfBest = 5

/** Makes the rows with these addons and remembers the answers, so that a new watch only asks for what it changes. */
internal class PersonalRowsMaker(private val addons: List<ManagedAddon>, private val hasTmdbKey: Boolean) {
    private class Answer(val asked: String, val at: Long, val titles: List<MetaPreview>)

    private val catalogs = SourceCatalogs(addons)
    private val requests = Semaphore(MaxRequests)
    private val answers = mutableMapOf<String, Answer>()
    private val genres = mutableMapOf<String, List<String>>()

    suspend fun sections(taste: Taste, today: String, country: Country?) =
        personalSections(rows(taste, today, country), taste.started, getString(Res.string.personal_source))

    private suspend fun rows(taste: Taste, today: String, country: Country?): List<PersonalRow> = coroutineScope {
        learnGenres(taste)
        val (latest, recent) = taste.seeds(today)
        val (favorite, other) = taste.favoriteGenres { genres[it.id].orEmpty() }.genresOfTheDay(today)
        val rows = PersonalSlot.entries.map { slot ->
            async {
                when (slot) {
                    PersonalSlot.BecauseLatest -> latest?.let { because(slot, it) }
                    PersonalSlot.BecauseRecent -> recent?.let { because(slot, it) }
                    PersonalSlot.Watchlist -> PersonalRow(slot.key, getString(Res.string.personal_watchlist), taste.watchlist.map { it.toMetaPreview() }, suggests = false)
                    PersonalSlot.FavoriteGenre -> favorite?.let { genre(slot, it, today) }
                    PersonalSlot.OtherGenre -> other?.let { genre(slot, it, today) }
                    PersonalSlot.Trending -> ifKey {
                        row(slot, getString(Res.string.personal_trending), today) { everyType { trending(it, Labels).firstPage() } }
                    }
                    PersonalSlot.Country -> country?.let { here ->
                        row(slot, getString(Res.string.personal_country, here.name), here.code + today) { popularIn(here) }
                    }
                    PersonalSlot.TopRated -> row(slot, getString(Res.string.personal_top_rated), today) { topRated(today) }
                    PersonalSlot.Popular -> ifKey {
                        row(slot, getString(Res.string.personal_popular), today) {
                            everyType { type -> pages(discover(type, Labels, TmdbCollectionFilters()), 1..2) }
                        }
                    }
                }
            }
        }.awaitAll().filterNotNull()
        rows + taste.lists.map { list ->
            PersonalRow(personalListKey(list.type), list.displayTitle, list.items.map { it.toMetaPreview() }, suggests = false)
        }
    }

    private inline fun ifKey(row: () -> PersonalRow?): PersonalRow? = if (hasTmdbKey) row() else null

    /** The row with the titles [load] gives, or with the last ones while they still answer [asked] or nothing better comes. */
    private suspend fun row(slot: PersonalSlot, title: String, asked: String, load: suspend () -> List<MetaPreview>?): PersonalRow? {
        val last = answers[slot.key]?.takeIf { it.asked == asked }
        val now = TraktPlatformClock.nowEpochMs()
        if (last != null && now - last.at < AnswersLastMs) return PersonalRow(slot.key, title, last.titles)
        val titles = orNull { load() }.orEmpty()
        if (titles.isEmpty()) return PersonalRow(slot.key, title, last?.titles ?: shownBefore(slot, title))
        answers[slot.key] = Answer(asked, now, titles)
        return PersonalRow(slot.key, title, titles)
    }

    /** What Home still shows from the last time the app ran, for when the phone is offline now. */
    private fun shownBefore(slot: PersonalSlot, title: String): List<MetaPreview> = if (!hasTmdbKey && addons.isEmpty()) {
        emptyList()
    } else {
        HomeRepository.personalSections.value.firstOrNull { it.key == slot.key && it.title == title }?.items.orEmpty()
    }

    private suspend fun because(slot: PersonalSlot, seed: WatchedTitle): PersonalRow? =
        row(slot, getString(Res.string.personal_because, seed.name), seed.id) { similarTo(seed) }

    /** From TMDB with a key, else from the tracker someone signed in to, else from the addons' catalogs of its genres. */
    private suspend fun similarTo(seed: WatchedTitle): List<MetaPreview> {
        if (hasTmdbKey) {
            ask { TmdbMetadataService.recommendations(seed.id, seed.type) }.orEmpty().ifEmpty { null }?.let { return it }
        }
        val meta = ask { MetaDetailsRepository.fetch(seed.type, seed.id, cacheResult = false) } ?: return emptyList()
        return ask { MetaDetailsRepository.relatedTitles(meta) }.orEmpty().ifEmpty {
            inGenres(meta.genres.take(3)).orEmpty().filter { it.id != seed.id }.mostLike(meta.genres, seed.year ?: meta.releaseInfo?.take(4)?.toIntOrNull())
        }
    }

    private suspend fun inGenres(names: List<String>): List<MetaPreview>? =
        firstPages(names.flatMap { name -> catalogs.sources(listOf(name)).ifEmpty { catalogs.sources(listOf(name.substringBefore(" "))) } })

    private suspend fun genre(slot: PersonalSlot, folder: BuiltInFolder, today: String): PersonalRow? {
        val name = (folder.title as? BuiltInTitle.Translated)?.let { getString(it.resource) } ?: return null
        return row(slot, getString(Res.string.personal_genre, name), folder.id) {
            firstPages((folder.query as BuiltInQuery.Genres).sources(catalogs, hasTmdbKey, Labels, BuiltInMoment(today)))
        }
    }

    /** What is popular where the person lives: TMDB's titles that can be watched there and those made there, or an addon's charts. */
    private suspend fun popularIn(country: Country): List<MetaPreview>? = coroutineScope {
        if (!hasTmdbKey) return@coroutineScope firstPages(catalogs.named(country.name))
        listOf(false, true).flatMap { local ->
            TmdbCollectionMediaType.entries.map { type ->
                async { ask { TmdbCollectionSourceResolver.popularIn(type, country.code, local) } }
            }
        }.awaitAll().filterNotNull().interleaved()
    }

    /** The best of all time by thousands of votes, another page of them every day, or the best of what the addons have. */
    private suspend fun topRated(today: String): List<MetaPreview>? = if (hasTmdbKey) {
        val page = 1 + (isoEpochDay(today) % PagesOfBest).toInt()
        everyType { type ->
            val votes = if (type == TmdbCollectionMediaType.MOVIE) 3_000 else 800
            pages(discover(type, Labels, TmdbCollectionFilters(voteCountGte = votes), TmdbCollectionSort.VOTE_AVERAGE_DESC), page..page + 1)
        }
    } else {
        val popular = TmdbCollectionMediaType.entries.mapNotNull { catalogs.popular(if (it == TmdbCollectionMediaType.TV) "series" else "movie") }
        firstPages(popular + catalogs.sources(listOf("Drama", "Crime", "Animation")))?.distinctBy { it.id }?.bestRated()
    }

    private suspend fun everyType(load: suspend (TmdbCollectionMediaType) -> List<MetaPreview>?): List<MetaPreview>? = coroutineScope {
        TmdbCollectionMediaType.entries.map { type -> async { ask { load(type) } } }.awaitAll().filterNotNull().interleaved()
    }

    private suspend fun pages(source: CollectionSource, pages: IntRange): List<MetaPreview> =
        pages.flatMap { source.firstPage(it).orEmpty() }

    private suspend fun firstPages(sources: List<CollectionSource>): List<MetaPreview>? = coroutineScope {
        sources.distinct().map { source -> async { ask { source.firstPage() } } }.awaitAll().filterNotNull().interleaved().ifEmpty { null }
    }

    /** The genres of the last watched titles, from the library or else from the addons. */
    private suspend fun learnGenres(taste: Taste) = coroutineScope {
        val saved = taste.saved.filter { it.genres.isNotEmpty() }.associate { it.id to it.genres }
        val unknown = taste.watched.take(TitlesForGenres).filter { it.id !in genres }
        unknown.map { title ->
            async { title.id to (saved[title.id] ?: ask { MetaDetailsRepository.fetch(title.type, title.id, cacheResult = false) }?.genres) }
        }.awaitAll().forEach { (id, names) -> if (names != null) genres[id] = names }
    }

    private suspend fun <T> ask(load: suspend () -> T?): T? = requests.withPermit { orNull { load() } }

    private inline fun <T> orNull(load: () -> T?): T? = try {
        load()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        /** Names of the sources, which these rows never show. */
        val Labels = BuiltInLabels(movies = "", series = "", bestOf = { "" }, title = { "" })
    }
}
