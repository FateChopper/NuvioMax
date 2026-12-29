package com.nuvio.app.features.collection.builtin

import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.core.sync.AppForegroundMonitor
import com.nuvio.app.core.sync.AppVisibility
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionFolder
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.TmdbCollectionMediaType
import com.nuvio.app.features.collection.TmdbCollectionSourceResolver
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.livetv.LiveTvCollections
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.trakt.TraktPlatformClock
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.builtin_movies
import nuvio.composeapp.generated.resources.builtin_series
import nuvio.composeapp.generated.resources.builtin_trending_best
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/** What the tiles show of the moment: for those about trends the backdrop of the top title and the next [posters], and which folders are [hot]. */
internal data class LiveTiles(
    val covers: Map<String, String> = emptyMap(),
    val hot: Set<String> = emptySet(),
    val posters: Map<String, List<String>> = emptyMap(),
)

/** Keeps the built-in collections filled from the addons and TMDB key of the current profile, and up to date with the day. */
internal object BuiltInCollectionSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)) // so that the faces need no locks
    private var job: Job? = null
    private val _tiles = MutableStateFlow(LiveTiles())
    val tiles: StateFlow<LiveTiles> = _tiles.asStateFlow()

    /** Today as an ISO date. Tests set another day. */
    internal var today: () -> String = CurrentDateProvider::todayIsoDate

    private data class Inputs(val addons: List<ManagedAddon>, val hasTmdbKey: Boolean, val hideUnreleased: Boolean)

    /** Follows addons, the TMDB key and the day from now on. Called again, it also picks up a new app language. */
    fun start() {
        TmdbSettingsRepository.ensureLoaded()
        job?.cancel()
        job = scope.launch {
            val labels = loadLabels()
            combine(
                // Without what changes while an addon is only being asked for its manifest again.
                AddonRepository.uiState.map { state -> state.addons.map { it.copy(isRefreshing = false, errorMessage = null) } }.distinctUntilChanged(),
                TmdbSettingsRepository.uiState.map { TmdbSettingsRepository.effectiveApiKey().isNotBlank() }.distinctUntilChanged(),
                HomeCatalogSettingsRepository.uiState.map { it.hideUnreleasedContent }.distinctUntilChanged(),
                ::Inputs,
            ).distinctUntilChanged().collectLatest { follow(it, labels) }
        }
    }

    /** Fills the collections at once from [inputs], then looks at what is trending, again and again while the app is used. */
    private suspend fun follow(inputs: Inputs, labels: BuiltInLabels) {
        var moment = BuiltInMoment(today(), hideUnreleased = inputs.hideUnreleased)
        var askedAt = 0L
        forgetFaces() // the last inputs may have been another profile's
        merge(ticks(), foregrounds(), LiveTvCollections.topics.map { }).conflate().collect {
            moment = moment.copy(today = today(), liveTopics = LiveTvCollections.topics.value)
            var built = publish(inputs, labels, moment)
            val now = TraktPlatformClock.nowEpochMs()
            if (now - askedAt < TrendsLastMs) return@collect
            val fresh = moment.refreshed(inputs, built) ?: return@collect // offline: the next tick asks again
            askedAt = now
            moment = fresh
            built = publish(inputs, labels, moment)
            forgetFaces()
            _tiles.update { it.copy(hot = built.hot) }
            // What is trending comes first, so that no other tile takes its cover.
            built.collections.firstOrNull { it.id == TrendingCollectionId }?.folders?.let { showFaces(it) }
            wanted.values.toList().let { showFaces(it) }
        }
    }

    private fun publish(inputs: Inputs, labels: BuiltInLabels, moment: BuiltInMoment): BuiltInCollections =
        buildBuiltInCollections(inputs.addons, inputs.hasTmdbKey, labels, moment).also { built ->
            CollectionRepository.setBuiltIns(built)
            _tiles.update { it.copy(hot = built.hot) }
        }

    /** The platforms' lifecycles are followed on the main thread. */
    private fun foregrounds() = AppForegroundMonitor.events().filter { it == AppVisibility.Foreground }.map { }.flowOn(Dispatchers.Main)

    private fun ticks() = flow {
        while (true) {
            emit(Unit)
            delay(CheckEveryMs)
        }
    }

    /** This moment with what is trending now, or null when nothing answered. */
    private suspend fun BuiltInMoment.refreshed(inputs: Inputs, built: BuiltInCollections): BuiltInMoment? = coroutineScope {
        val titles = if (inputs.hasTmdbKey) {
            TmdbCollectionMediaType.entries.map { type ->
                async {
                    TmdbCollectionSourceResolver.trendingGenres(type)?.map { (name, ids) ->
                        TrendingTitle(name, isSeries = type == TmdbCollectionMediaType.TV, genreIds = ids)
                    }
                }
            }
        } else {
            built.collections.firstOrNull { it.id == TrendingCollectionId }?.folders.orEmpty()
                .filter { it.id == "trending-movies" || it.id == "trending-series" }
                .map { folder ->
                    async {
                        loadFolderPreview(folder)?.map { TrendingTitle(it.name, it.type == "series", genreNames = it.genres.toSet()) }
                    }
                }
        }
        val missing = if (inputs.hasTmdbKey) BuiltInCatalog.keywordsOn(today) - keywords.keys else emptySet()
        val found = missing.map { word ->
            async { TmdbCollectionSourceResolver.searchKeywords(word).entries.firstOrNull { it.value.equals(word, ignoreCase = true) }?.key?.let { word to it } }
        }.awaitAll().filterNotNull()
        val answers = titles.awaitAll()
        if (answers.isNotEmpty() && answers.all { it == null }) return@coroutineScope null
        copy(trending = answers.filterNotNull().flatten(), keywords = keywords + found)
    }

    /** The folders on screen lately, whose tiles get new faces when the trends do. */
    private val wanted = mutableMapOf<String, CollectionFolder>()
    private val faced = mutableSetOf<String>()
    private val shownTitles = mutableSetOf<String>()
    private val faceRequests = Semaphore(3)

    /** Puts today's titles on the tile of [folder], which just came on screen, if it is one about trends. */
    fun want(folder: CollectionFolder) {
        if (folder.resolvedSources.isEmpty() || !folder.showsTrends) return
        scope.launch {
            wanted[folder.id] = folder
            showFaces(listOf(folder))
        }
    }

    private fun forgetFaces() {
        faced.clear()
        shownTitles.clear()
        _tiles.value = LiveTiles()
    }

    /** The top title's backdrop for each folder and the posters of the next two, never the same title on two tiles. */
    private suspend fun showFaces(folders: List<CollectionFolder>) = coroutineScope {
        val loaded = folders.filter { faced.add(it.id) }
            .map { folder -> async { folder.id to faceRequests.withPermit { loadFolderPreview(folder) } } }
            .awaitAll()
        val pattern = CustomPosterUrlRepository.patternForScreen(CustomPosterScreen.COLLECTIONS)
        val covers = mutableMapOf<String, String>()
        val posters = mutableMapOf<String, List<String>>()
        for ((id, titles) in loaded) {
            if (titles == null) {
                faced -= id // offline: asked again when the tile comes back on screen
                continue
            }
            val fresh = titles.filter { it.stableKey() !in shownTitles }
            val cover = fresh.firstOrNull { !it.banner.isNullOrBlank() } ?: continue
            val fan = (fresh - cover).filter { !it.poster.isNullOrBlank() && it.posterShape == PosterShape.Poster }.take(2)
            (fan + cover).forEach { shownTitles += it.stableKey() }
            covers[id] = cover.banner.orEmpty().replace("/t/p/w1280/", "/t/p/w780/") // a tile needs no more
            if (fan.size == 2) posters[id] = fan.withCustomPosterUrls(pattern).mapNotNull { it.poster }
        }
        if (covers.isNotEmpty()) _tiles.update { it.copy(covers = it.covers + covers, posters = it.posters + posters) }
    }

    /** Stops following and takes the built-in collections away. For tests. */
    internal fun stop() {
        job?.cancel()
        job = null
        today = CurrentDateProvider::todayIsoDate
        forgetFaces()
        wanted.clear()
        CollectionRepository.setBuiltIns(BuiltInCollections())
    }

    private suspend fun loadLabels(): BuiltInLabels {
        val titles: Map<StringResource, String> = BuiltInCatalog
            .flatMap { collection -> collection.folders.mapNotNull { (it.title as? BuiltInTitle.Translated)?.resource } + collection.title }
            .associateWith { getString(it) }
        val bestOf = getString(Res.string.builtin_trending_best, YearMark)
        return BuiltInLabels(
            movies = getString(Res.string.builtin_movies),
            series = getString(Res.string.builtin_series),
            bestOf = { year -> bestOf.replace(YearMark, "$year") },
            title = titles::getValue,
        )
    }

    private const val YearMark = "{year}"
    private const val CheckEveryMs = 60 * 60 * 1000L
    private const val TrendsLastMs = 6 * CheckEveryMs
}

private fun List<BuiltInCollection>.keywordsOn(today: String): Set<String> = filter { it.isInSeason(today) }
    .flatMap { it.folders }
    .mapNotNullTo(mutableSetOf()) { (it.query as? BuiltInQuery.Discover)?.keyword }

/**
 * These own collections followed by the built-in ones that aren't among them. A built-in folder someone moved before
 * anything could fill it gets its titles as soon as something can, and one with moving dates gets today's.
 */
internal fun List<Collection>.withBuiltIns(builtIns: BuiltInCollections): List<Collection> {
    val ownIds = mapTo(mutableSetOf()) { it.id }
    val filled = map { collection ->
        if (!isBuiltInCollectionId(collection.id)) return@map collection
        collection.copy(
            folders = collection.folders.map { folder ->
                val sources = builtIns.sources[folder.id]
                if (sources != null && folder.takesSources(sources)) folder.copy(sources = sources) else folder
            },
        )
    }
    return filled + builtIns.collections.filter { it.id !in ownIds }
}

private fun CollectionFolder.takesSources(fresh: List<CollectionSource>): Boolean {
    val saved = resolvedSources
    if (saved.isEmpty()) return true
    val rolls = (builtInFolder(id)?.query as? BuiltInQuery.Live)?.chart?.rolls == true
    return rolls && saved.map { it.withoutDates() } == fresh.map { it.withoutDates() }
}

/** The source without what moves with the calendar, or with the app's language. */
private fun CollectionSource.withoutDates() =
    copy(title = null, genre = null, filters = filters?.copy(releaseDateGte = null, releaseDateLte = null))

/** How many of a profile's own rows stay above the first built-in collection. */
private const val RowsAboveBuiltIns = 2

/**
 * Home's row [order] with the built-in rows in [new] moved up to where they are seen: after the built-in rows already
 * there, or else below the first two rows. A seasonal row comes first among them, after what is trending, or nobody
 * would find it in time, and so does what is on TV now. Every other row keeps its place among the rest.
 */
internal fun placeNewBuiltIns(order: List<String>, new: List<String>): List<String> {
    val live = "collection_$LiveCollectionId"
    val timely = new.filter { isSeasonalCollectionId(it.removePrefix("collection_")) } + listOf(live).filter { it in new }
    val placed = placeAfterBuiltIns(order - timely.toSet(), new - timely.toSet())
    if (timely.isEmpty()) return placed
    val trending = placed.indexOf("collection_$TrendingCollectionId")
    val firstBuiltIn = placed.indexOfFirst { isBuiltInCollectionId(it.removePrefix("collection_")) }
    val at = if (trending >= 0) trending + 1 else if (firstBuiltIn >= 0) firstBuiltIn else minOf(RowsAboveBuiltIns, placed.size)
    return placed.take(at) + timely + placed.drop(at)
}

private fun placeAfterBuiltIns(order: List<String>, new: List<String>): List<String> {
    if (new.isEmpty()) return order
    val rest = order.filterNot { it in new }
    val lastBuiltIn = rest.indexOfLast { isBuiltInCollectionId(it.removePrefix("collection_")) }
    val at = if (lastBuiltIn >= 0) lastBuiltIn + 1 else minOf(RowsAboveBuiltIns, rest.size)
    return rest.take(at) + new + rest.drop(at)
}
