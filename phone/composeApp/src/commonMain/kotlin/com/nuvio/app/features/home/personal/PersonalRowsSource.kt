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
import com.nuvio.app.features.collection.builtin.BuiltInCatalog
import com.nuvio.app.features.collection.builtin.BuiltInFolder
import com.nuvio.app.features.collection.builtin.BuiltInLabels
import com.nuvio.app.features.collection.builtin.BuiltInMoment
import com.nuvio.app.features.collection.builtin.BuiltInOrder
import com.nuvio.app.features.collection.builtin.BuiltInQuery
import com.nuvio.app.features.collection.builtin.BuiltInTitle
import com.nuvio.app.features.collection.builtin.SourceCatalogs
import com.nuvio.app.features.collection.builtin.builtInFolder
import com.nuvio.app.features.collection.builtin.chartYear
import com.nuvio.app.features.collection.builtin.discover
import com.nuvio.app.features.collection.builtin.firstPage
import com.nuvio.app.features.collection.builtin.inOrder
import com.nuvio.app.features.collection.builtin.interleaved
import com.nuvio.app.features.collection.builtin.orders
import com.nuvio.app.features.collection.builtin.sources
import com.nuvio.app.features.collection.builtin.trending
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.HomeCatalogSection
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
import nuvio.composeapp.generated.resources.builtin_trending_best
import nuvio.composeapp.generated.resources.personal_because
import nuvio.composeapp.generated.resources.personal_country
import nuvio.composeapp.generated.resources.personal_genre
import nuvio.composeapp.generated.resources.personal_popular_movies
import nuvio.composeapp.generated.resources.personal_popular_on
import nuvio.composeapp.generated.resources.personal_popular_series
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
            var asked: Inputs? = null
            combine(
                ProfileRepository.state.map { profileKey() }.distinctUntilChanged(),
                AddonRepository.uiState.map { state -> state.addons.map { it.copy(isRefreshing = false, errorMessage = null) } }.distinctUntilChanged(),
                TmdbSettingsRepository.uiState.map { TmdbSettingsRepository.effectiveApiKey().isNotBlank() }.distinctUntilChanged(),
                ::Inputs,
            ).distinctUntilChanged().collectLatest { inputs ->
                val isFirst = asked == null || asked?.profile != inputs.profile
                val canAnswer = inputs.hasTmdbKey || inputs.addons.any { it.manifest != null }
                var settleMs = if (isFirst && canAnswer) FirstSettleMs else SettleMs
                val maker = PersonalRowsMaker(inputs.addons, inputs.hasTmdbKey)
                combine(tastes(), moments()) { taste, _ -> taste }.collectLatest { taste ->
                    delay(settleMs) // several repositories answer at once when a profile opens
                    // Whoever just opened Home looks at it. What changes after that can wait a little longer.
                    asked = inputs
                    settleMs = SettleMs
                    maker.sections(taste, today(), country()) { sections ->
                        if (inputs.profile == profileKey()) HomeRepository.setPersonalSections(sections)
                    }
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

    private const val FirstSettleMs = 200L
    private const val SettleMs = 1_500L
    private const val CheckEveryMs = 60 * 60 * 1000L
}

private const val AnswersLastMs = 6 * 60 * 60 * 1000L
private const val MaxRequests = 4
private const val MaxRequestsWithTmdb = 8
private const val PagesOfBest = 5
private const val ChartsAtOnce = 6
private const val FewestStreamed = 4

/** Makes the rows with these addons and remembers the answers, so that a new watch only asks for what it changes. */
internal class PersonalRowsMaker(private val addons: List<ManagedAddon>, private val hasTmdbKey: Boolean) {
    private class Answer(val asked: String, val at: Long, val titles: List<MetaPreview>)

    private val catalogs = SourceCatalogs(addons)
    private val requests = Semaphore(if (hasTmdbKey) MaxRequestsWithTmdb else MaxRequests)
    private val answers = mutableMapOf<String, Answer>()
    private val genres = mutableMapOf<String, List<String>>()

    private val keywords = mutableMapOf<String, Int>()

    /** Makes every row, the highest on Home first. [show] gets all that there are whenever some more are done. */
    suspend fun sections(taste: Taste, today: String, country: Country?, show: suspend (List<HomeCatalogSection>) -> Unit = {}): List<HomeCatalogSection> {
        val source = getString(Res.string.personal_source)
        val personal = rows(taste, today, country)
        val charts = linkedMapOf<ChartSlot, PersonalRow>()
        val shownCharts = HomeRepository.personalSections.value.associateBy { it.key }
        fun sections(): List<HomeCatalogSection> {
            val made = personalSections(personal + charts.values, taste.started, source)
            // The ones of last time stay until their turn comes, so that Home doesn't shrink and grow.
            return made + ChartSlot.entries.filter { it !in charts }.mapNotNull { shownCharts[it.key] }
        }
        show(sections())
        val folders = foldersOfTheDay(BuiltInCatalog, today, taken = favorites(taste, today)) { it.canBeFilled(today) }
        ChartSlot.entries.chunked(ChartsAtOnce).forEach { slots ->
            coroutineScope {
                slots.map { slot -> async { slot to chart(slot, folders[slot], today, country) } }.awaitAll()
            }.forEach { (slot, row) -> charts[slot] = row ?: PersonalRow(slot.key, "", emptyList(), isChart = true) }
            show(sections())
        }
        return sections()
    }

    private fun favorites(taste: Taste, today: String): Set<String> =
        taste.favoriteGenres { genres[it.id].orEmpty() }.genresOfTheDay(today).toList().mapNotNullTo(mutableSetOf()) { it?.id }

    /** Whether an addon or TMDB has something for this folder. A story's keyword is looked up when its turn comes. */
    private fun BuiltInFolder.canBeFilled(today: String): Boolean =
        if (query is BuiltInQuery.Discover) hasTmdbKey else query.sources(catalogs, hasTmdbKey, Labels, BuiltInMoment(today)).isNotEmpty()

    private suspend fun chart(slot: ChartSlot, folderOfTheDay: BuiltInFolder?, today: String, country: Country?): PersonalRow? {
        val folder = folderOfTheDay ?: slot.folder?.let(::builtInFolder)
        if (folder == null) {
            val (type, title) = when (slot) {
                ChartSlot.PopularMovies -> TmdbCollectionMediaType.MOVIE to Res.string.personal_popular_movies
                ChartSlot.PopularSeries -> TmdbCollectionMediaType.TV to Res.string.personal_popular_series
                else -> return null
            }
            return row(slot.key, getString(title), today, isChart = true) { popular(type) }
        }
        val name = folder.name(today) ?: return null
        val title = if (slot.providers != null) getString(Res.string.personal_popular_on, name) else name
        return row(slot.key, title, folder.id + country?.code.orEmpty() + today, isChart = true) {
            val streamed = if (slot.providers != null && hasTmdbKey && country != null) streamedIn(country, slot.providers) else null
            // A service that isn't in the country still has its own series.
            streamed?.takeIf { it.size >= FewestStreamed } ?: titlesOf(folder, today)
        }
    }

    private suspend fun popular(type: TmdbCollectionMediaType): List<MetaPreview>? = if (hasTmdbKey) {
        ask { pages(discover(type, Labels, TmdbCollectionFilters()), 1..2) }
    } else {
        catalogs.popular(if (type == TmdbCollectionMediaType.TV) "series" else "movie")?.let { firstPages(listOf(it)) }
    }

    private suspend fun streamedIn(country: Country, providers: String): List<MetaPreview>? = everyType { type ->
        discover(type, Labels, TmdbCollectionFilters(watchRegion = country.code, withWatchProviders = providers)).firstPage()
    }

    /** What is in the folder, with its best rated titles between the popular ones where TMDB can tell. */
    private suspend fun titlesOf(folder: BuiltInFolder, today: String): List<MetaPreview>? {
        val query = folder.query
        val word = (query as? BuiltInQuery.Discover)?.keyword
        if (word != null && word !in keywords) {
            ask { TmdbCollectionSourceResolver.searchKeywords(word).entries.firstOrNull { it.value.equals(word, ignoreCase = true) } }
                ?.let { keywords[word] = it.key }
        }
        val sources = query.sources(catalogs, hasTmdbKey, Labels, BuiltInMoment(today, keywords = keywords.toMap()))
        val best = sources.firstOrNull { it.isTmdb }?.takeIf { BuiltInOrder.BestRated in query.orders }?.inOrder(BuiltInOrder.BestRated, query, today)
        val all = sources + listOfNotNull(best)
        // A single list needs more of itself to fill a row.
        return all.singleOrNull()?.takeIf { it.isTmdb }?.let { ask { pages(it, 1..2) } } ?: firstPages(all)
    }

    private suspend fun BuiltInFolder.name(today: String): String? = when (val title = title) {
        is BuiltInTitle.Name -> title.text
        is BuiltInTitle.Translated -> getString(title.resource)
        BuiltInTitle.BestOfYear -> getString(Res.string.builtin_trending_best, "${chartYear(today)}")
    }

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
                }
            }
        }.awaitAll().filterNotNull()
        rows + taste.lists.map { list ->
            PersonalRow(personalListKey(list.type), list.displayTitle, list.items.map { it.toMetaPreview() }, suggests = false)
        }
    }

    private inline fun ifKey(row: () -> PersonalRow?): PersonalRow? = if (hasTmdbKey) row() else null

    /** The row with the titles [load] gives, or with the last ones while they still answer [asked] or nothing better comes. */
    private suspend fun row(slot: PersonalSlot, title: String, asked: String, load: suspend () -> List<MetaPreview>?): PersonalRow =
        row(slot.key, title, asked, isChart = false, load)

    private suspend fun row(key: String, title: String, asked: String, isChart: Boolean, load: suspend () -> List<MetaPreview>?): PersonalRow {
        val last = answers[key]?.takeIf { it.asked == asked }
        val now = TraktPlatformClock.nowEpochMs()
        if (last != null && now - last.at < AnswersLastMs) return PersonalRow(key, title, last.titles, isChart = isChart)
        val titles = orNull { load() }.orEmpty()
        if (titles.isEmpty()) return PersonalRow(key, title, last?.titles ?: shownBefore(key, title), isChart = isChart)
        answers[key] = Answer(asked, now, titles)
        return PersonalRow(key, title, titles, isChart = isChart)
    }

    /** What Home still shows from the last time the app ran, for when the phone is offline now. */
    private fun shownBefore(key: String, title: String): List<MetaPreview> = if (!hasTmdbKey && addons.isEmpty()) {
        emptyList()
    } else {
        HomeRepository.personalSections.value.firstOrNull { it.key == key && it.title == title }?.items.orEmpty()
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
