package com.nuvio.app.features.collection.builtin

import com.nuvio.app.core.time.isoDateFromEpochDay
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.requiredExtraNames
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionFolder
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.TmdbCollectionFilters
import com.nuvio.app.features.collection.TmdbCollectionMediaType
import com.nuvio.app.features.collection.TmdbCollectionSort
import com.nuvio.app.features.collection.TmdbCollectionSourceType
import com.nuvio.app.features.collection.TmdbTrendingSourceType
import com.nuvio.app.features.livetv.LiveTopic
import org.jetbrains.compose.resources.StringResource

/**
 * What the built-in collections hold for the addons and TMDB key a profile has now.
 *
 * [collections] are ready to show. A collection that nothing can fill yet keeps its folders, without sources, if an
 * addon could fill it, and is left out if only TMDB could. [sources] has every folder that can be filled, by its id.
 * [hot] are the folders with the most titles among what is trending.
 */
internal data class BuiltInCollections(
    val collections: List<Collection> = emptyList(),
    val sources: Map<String, List<CollectionSource>> = emptyMap(),
    val hot: Set<String> = emptySet(),
)

/** A built-in collection that no addon or TMDB key can fill yet. The live channels never are: without any, they stay away. */
internal fun Collection.isWaitingForSources(): Boolean =
    isBuiltInCollectionId(id) && id != LiveCollectionId && folders.none { it.resolvedSources.isNotEmpty() }

internal class BuiltInLabels(
    val movies: String,
    val series: String,
    val bestOf: (year: Int) -> String,
    val title: (StringResource) -> String,
)

/** One of the titles people are watching now. Its genres are TMDB's ids or an addon's names, whichever it came with. */
internal data class TrendingTitle(
    val name: String,
    val isSeries: Boolean,
    val genreIds: Set<Int> = emptySet(),
    val genreNames: Set<String> = emptySet(),
)

/** What changes from day to day. [keywords] are TMDB's ids for the keywords the seasonal folders ask for. */
internal data class BuiltInMoment(
    val today: String,
    val trending: List<TrendingTitle> = emptyList(),
    val keywords: Map<String, Int> = emptyMap(),
    val hideUnreleased: Boolean = false,
    /** The topics with live channels, in order. Empty while those aren't read yet, null when there can't be any. */
    val liveTopics: List<LiveTopic>? = null,
)

/** The year whose best titles are worth showing: until April little of the new one is out. */
internal fun chartYear(today: String): Int = today.take(4).toInt() - if (today.substring(5, 7).toInt() <= 3) 1 else 0

private fun String.plusDays(days: Int): String = isoDateFromEpochDay(isoEpochDay(this) + days)

internal fun buildBuiltInCollections(
    addons: List<ManagedAddon>,
    hasTmdbKey: Boolean,
    labels: BuiltInLabels,
    moment: BuiltInMoment,
): BuiltInCollections {
    val catalogs = SourceCatalogs(addons)
    val sources = mutableMapOf<String, List<CollectionSource>>()
    val hot = mutableSetOf<String>()
    var seasonTaken = false
    val collections = BuiltInCatalog.mapNotNull { builtIn ->
        if (!builtIn.isInSeason(moment.today) || (builtIn.season != null && seasonTaken)) return@mapNotNull null
        seasonTaken = seasonTaken || builtIn.season != null
        val chosen = if (builtIn.id == LiveCollectionId) {
            val topics = moment.liveTopics ?: return@mapNotNull null
            topics.mapNotNull { topic -> builtIn.folders.firstOrNull { it.query == BuiltInQuery.LiveTv(topic) } }.ifEmpty { builtIn.folders }
        } else {
            builtIn.folders
        }
        val folders = chosen.map { folder ->
            val folderSources = folder.query.sources(catalogs, hasTmdbKey, labels, moment)
            if (folderSources.isNotEmpty()) sources[folder.id] = folderSources
            CollectionFolder(
                id = folder.id,
                title = when (val title = folder.title) {
                    is BuiltInTitle.Name -> title.text
                    is BuiltInTitle.Translated -> labels.title(title.resource)
                    BuiltInTitle.BestOfYear -> labels.bestOf(chartYear(moment.today))
                },
                coverEmoji = folder.emoji,
                tileShape = builtIn.tileShape,
                sources = folderSources,
            )
        }
        val heat = builtIn.folders.associate { it.id to it.heat(builtIn, moment.trending) }
        hot += heat.entries.filter { it.value >= it.key.hotFrom() }.sortedByDescending { it.value }.take(MaxHot).map { it.key }
        // What is hot comes first; the rest keeps its order.
        val filled = folders.filter { it.sources.isNotEmpty() }
            .sortedByDescending { folder -> if (folder.id in hot) heat.getValue(folder.id) else 0 }
        Collection(
            id = builtIn.id,
            title = labels.title(builtIn.title),
            folders = filled.ifEmpty { if (builtIn.needsTmdb) return@mapNotNull null else folders },
        )
    }
    return BuiltInCollections(collections, sources, hot)
}

private const val MaxHot = 3

/** One title makes a franchise hot; a genre is hot when several of the trending titles are in it. */
private fun String.hotFrom(): Int = if (startsWith("franchise-")) 1 else 3

/** How many of the [trending] titles belong in this folder. Only genres and franchises are compared. */
private fun BuiltInFolder.heat(collection: BuiltInCollection, trending: List<TrendingTitle>): Int = when {
    collection.id == "${BuiltInIdPrefix}genres" && query is BuiltInQuery.Genres -> {
        val names = query.names.flatMap { listOf(it) + GenreAliases[it].orEmpty() }.mapTo(mutableSetOf()) { it.lowercase() }
        trending.count { title ->
            val id = if (title.isSeries) query.tmdbSeries else query.tmdbMovie
            id?.toInt() in title.genreIds || title.genreNames.any { it.lowercase() in names }
        }
    }
    collection.id == "${BuiltInIdPrefix}franchises" && title is BuiltInTitle.Name -> {
        val name = title.text.withoutArticle()
        trending.count {
            val other = it.name.withoutArticle()
            other.startsWith(name) && other.getOrNull(name.length)?.isLetterOrDigit() != true
        }
    }
    else -> 0
}

private fun String.withoutArticle() = lowercase().removePrefix("the ")

internal fun BuiltInQuery.sources(
    catalogs: SourceCatalogs,
    hasTmdbKey: Boolean,
    labels: BuiltInLabels,
    moment: BuiltInMoment,
): List<CollectionSource> = when (this) {
    is BuiltInQuery.Genres -> {
        val fromAddons = catalogs.sources(names)
        val useTmdb = hasTmdbKey && (preferTmdb || fromAddons.isEmpty())
        if (!useTmdb) {
            fromAddons
        } else {
            listOfNotNull(
                discover(TmdbCollectionMediaType.MOVIE, labels, TmdbCollectionFilters(withGenres = tmdbMovie, voteCountGte = minVotes)),
                tmdbSeries?.let {
                    discover(TmdbCollectionMediaType.TV, labels, TmdbCollectionFilters(withGenres = it, voteCountGte = minVotes))
                },
            )
        }
    }
    is BuiltInQuery.Live -> if (hasTmdbKey) chart.tmdbSources(labels, moment) else chart.addonSources(catalogs, moment)
    is BuiltInQuery.Discover -> {
        val keywordId = keyword?.let { moment.keywords[it] }
        if (!hasTmdbKey || (keyword != null && keywordId == null)) {
            emptyList()
        } else {
            val filters = TmdbCollectionFilters(
                withKeywords = keywordId?.toString(),
                withGenres = genres,
                releaseDateLte = before?.let { "${it - 1}-12-31" },
            )
            listOfNotNull(TmdbCollectionMediaType.MOVIE, TmdbCollectionMediaType.TV.takeIf { series }).map { discover(it, labels, filters) }
        }
    }
    is BuiltInQuery.Years -> {
        val filters = TmdbCollectionFilters(
            releaseDateGte = from?.let { "$it-01-01" },
            releaseDateLte = "$to-12-31",
            voteCountGte = 300,
        )
        if (!hasTmdbKey) {
            // The addons that sort by year give a list for each.
            catalogs.ofYears((from ?: 1960)..minOf(to, moment.today.take(4).toInt()))
        } else {
            TmdbCollectionMediaType.entries.map { discover(it, labels, filters) } // most watched now, not of all time
        }
    }
    is BuiltInQuery.LiveTv -> emptyList()
    is BuiltInQuery.Asked -> if (!hasTmdbKey) {
        emptyList()
    } else {
        listOfNotNull(
            movies?.let { discover(TmdbCollectionMediaType.MOVIE, labels, it, sort) },
            series?.let { discover(TmdbCollectionMediaType.TV, labels, it, sort) },
        )
    }
    is BuiltInQuery.Tmdb -> if (!hasTmdbKey) {
        emptyList()
    } else {
        val media = when (type) {
            TmdbCollectionSourceType.NETWORK -> listOf(TmdbCollectionMediaType.TV)
            TmdbCollectionSourceType.COMPANY -> TmdbCollectionMediaType.entries
            else -> listOf(TmdbCollectionMediaType.MOVIE)
        }
        val sort = when (type) {
            TmdbCollectionSourceType.COLLECTION -> TmdbCollectionSort.ORIGINAL
            TmdbCollectionSourceType.DIRECTOR -> TmdbCollectionSort.VOTE_COUNT_DESC // what most people know comes first
            else -> TmdbCollectionSort.POPULAR_DESC
        }
        media.map {
            CollectionSource(
                provider = "tmdb",
                tmdbSourceType = type.name,
                title = if (it == TmdbCollectionMediaType.TV) labels.series else labels.movies,
                tmdbId = id,
                mediaType = it.value,
                sortBy = sort.value,
            )
        }
    }
}

/** The titles of a folder in another order. */
enum class BuiltInOrder { BestRated, Newest }

/**
 * The orders that make sense for this query besides its own. A time has no newest titles, and what was made for a list,
 * such as a franchise, has its order already.
 */
internal val BuiltInQuery.orders: List<BuiltInOrder>
    get() = when (this) {
        is BuiltInQuery.Years -> listOf(BuiltInOrder.BestRated)
        is BuiltInQuery.Genres -> BuiltInOrder.entries
        is BuiltInQuery.Tmdb -> if (type == TmdbCollectionSourceType.COLLECTION) emptyList() else BuiltInOrder.entries
        is BuiltInQuery.Discover -> if (series) BuiltInOrder.entries else emptyList()
        is BuiltInQuery.Asked -> {
            val filters = movies ?: series
            val isRanked = sort != TmdbCollectionSort.POPULAR_DESC || filters?.voteAverageGte != null
            if (isRanked || filters?.releaseDateLte != null) emptyList() else BuiltInOrder.entries
        }
        is BuiltInQuery.Live, is BuiltInQuery.LiveTv -> emptyList()
    }

/** What is in this folder in the orders it can also be in. Only for a built-in one, and only from TMDB. */
internal fun CollectionFolder.sourcesInOrder(today: String): List<Pair<BuiltInOrder, CollectionSource>> {
    val query = builtInFolder(id)?.query ?: return emptyList()
    val own = resolvedSources.firstOrNull { it.isTmdb }
    // Its own lists may come from addons, which can't sort.
    val source = own ?: (query as? BuiltInQuery.Genres)?.takeIf { resolvedSources.isNotEmpty() }?.let {
        CollectionSource(
            provider = "tmdb",
            tmdbSourceType = TmdbCollectionSourceType.DISCOVER.name,
            mediaType = TmdbCollectionMediaType.MOVIE.value,
            filters = TmdbCollectionFilters(withGenres = it.tmdbMovie),
        )
    } ?: return emptyList()
    return query.orders.map { it to source.inOrder(it, query, today) }
}

/** This TMDB source in another [order], up to [today]. */
internal fun CollectionSource.inOrder(order: BuiltInOrder, query: BuiltInQuery, today: String): CollectionSource {
    // Few people vote for what isn't in English, and few films of one person have thousands of votes.
    val hasFewVotes = query is BuiltInQuery.Asked || (query as? BuiltInQuery.Tmdb)?.type == TmdbCollectionSourceType.NETWORK
    val filters = filters ?: TmdbCollectionFilters()
    return when (order) {
        BuiltInOrder.BestRated -> copy(
            sortBy = TmdbCollectionSort.VOTE_AVERAGE_DESC.value,
            filters = filters.copy(voteCountGte = if (hasFewVotes) 150 else 400),
        )
        BuiltInOrder.Newest -> copy(
            sortBy = TmdbCollectionSort.RELEASE_DATE_DESC.value,
            filters = filters.copy(voteCountGte = 10, releaseDateLte = today),
        )
    }
}

/** How far back "new" goes, and how far ahead "coming soon" looks. */
private const val NewForDays = 60
private const val SoonWithinDays = 120

private fun BuiltInChart.tmdbSources(labels: BuiltInLabels, moment: BuiltInMoment): List<CollectionSource> {
    val today = moment.today
    val movies = TmdbCollectionMediaType.MOVIE
    val series = TmdbCollectionMediaType.TV
    val sinceNew = TmdbCollectionFilters(releaseDateGte = today.plusDays(-NewForDays), releaseDateLte = today)
    return when (this) {
        BuiltInChart.TrendingMovies -> listOf(trending(movies, labels))
        BuiltInChart.TrendingSeries -> listOf(trending(series, labels))
        BuiltInChart.NewMovies -> listOf(discover(movies, labels, sinceNew))
        BuiltInChart.NewSeries -> listOf(discover(series, labels, sinceNew))
        BuiltInChart.ComingSoon -> if (moment.hideUnreleased) {
            emptyList()
        } else {
            val soon = TmdbCollectionFilters(releaseDateGte = today.plusDays(1), releaseDateLte = today.plusDays(SoonWithinDays))
            listOf(discover(movies, labels, soon), discover(series, labels, soon))
        }
        BuiltInChart.BestOfYear -> {
            val year = chartYear(today)
            val best = TmdbCollectionFilters(releaseDateGte = "$year-01-01", releaseDateLte = "$year-12-31", voteCountGte = 200)
            listOf(movies, series).map { discover(it, labels, best, TmdbCollectionSort.VOTE_AVERAGE_DESC) }
        }
    }
}

private fun BuiltInChart.addonSources(catalogs: SourceCatalogs, moment: BuiltInMoment): List<CollectionSource> = listOfNotNull(
    when (this) {
        BuiltInChart.TrendingMovies -> catalogs.popular("movie")
        BuiltInChart.TrendingSeries -> catalogs.popular("series")
        BuiltInChart.NewMovies -> catalogs.new("movie", moment.today.take(4))
        BuiltInChart.NewSeries -> catalogs.new("series", moment.today.take(4))
        BuiltInChart.ComingSoon, BuiltInChart.BestOfYear -> null
    },
)

/** What TMDB counts as trending this week. Nuvio apps that don't know the type show the most popular titles instead. */
internal fun trending(mediaType: TmdbCollectionMediaType, labels: BuiltInLabels) =
    discover(mediaType, labels, TmdbCollectionFilters()).copy(tmdbSourceType = TmdbTrendingSourceType)

internal fun discover(
    mediaType: TmdbCollectionMediaType,
    labels: BuiltInLabels,
    filters: TmdbCollectionFilters,
    sort: TmdbCollectionSort = TmdbCollectionSort.POPULAR_DESC,
) = CollectionSource(
    provider = "tmdb",
    tmdbSourceType = TmdbCollectionSourceType.DISCOVER.name,
    title = if (mediaType == TmdbCollectionMediaType.TV) labels.series else labels.movies,
    mediaType = mediaType.value,
    sortBy = sort.value,
    filters = filters,
)

/** Other names addons use for a genre. */
private val GenreAliases = mapOf(
    "Action" to listOf("Action & Adventure"),
    "Adventure" to listOf("Action & Adventure"),
    "Sci-Fi" to listOf("Science Fiction", "SciFi", "Sci-Fi & Fantasy"),
    "Fantasy" to listOf("Sci-Fi & Fantasy"),
    "War" to listOf("War & Politics"),
    "Biography" to listOf("Biographical"),
)

/** The movie and series catalogs that can fill a built-in folder, in the person's own addon order. */
internal class SourceCatalogs(addons: List<ManagedAddon>) {
    private class Entry(val addonId: String, val catalog: AddonCatalog, val genres: Map<String, String>)

    private val manifests = addons.enabledAddons().mapNotNull { it.manifest }.filterNot { it.behaviorHints.adult }

    private val entries: List<Entry> = manifests
        .flatMap { manifest ->
            manifest.catalogs
                .filter { catalog -> catalog.requiredExtraNames().all { it.equals("genre", ignoreCase = true) } }
                .map { catalog ->
                    val options = catalog.extra
                        .filter { it.name.trim().equals("genre", ignoreCase = true) }
                        .flatMap { it.options }
                    Entry(manifest.id, catalog, options.associateBy { it.trim().lowercase() })
                }
                .filter { it.genres.isNotEmpty() }
        }

    /** The catalog of [type] that says it follows what people watch: "trending" before "popular" before "top". */
    fun popular(type: String): CollectionSource? = PopularWords.firstNotNullOfOrNull { word -> plain(type) { word in it.words() } }

    /** The catalog of [type] for the new titles: one that is asked by [year], or else one called "new". */
    fun new(type: String, year: String): CollectionSource? = source(year, type) ?: plain(type) { catalog ->
        catalog.words().any { it in NewWords }
    }

    private fun plain(type: String, matches: (AddonCatalog) -> Boolean): CollectionSource? = manifests.firstNotNullOfOrNull { manifest ->
        manifest.catalogs.firstOrNull { it.type == type && it.requiredExtraNames().isEmpty() && matches(it) }
            ?.let { CollectionSource(addonId = manifest.id, type = type, catalogId = it.id) }
    }

    /** The catalogs of films and series that have a [name] in theirs, such as a country's charts. */
    fun named(name: String): List<CollectionSource> = manifests.flatMap { manifest ->
        manifest.catalogs
            .filter { it.type in CatalogTypes && it.requiredExtraNames().isEmpty() && name.lowercase() in it.name.lowercase() }
            .map { CollectionSource(addonId = manifest.id, type = it.type, catalogId = it.id) }
    }

    private fun AddonCatalog.words(): Set<String> = "$id $name".lowercase().split(NotLetters).toSet()

    /** One movie and one series catalog for each of the genres in [names]. */
    fun sources(names: List<String>): List<CollectionSource> = names.flatMap { name ->
        CatalogTypes.mapNotNull { type -> source(name, type) }
    }

    /** One catalog of films for each of the [years] that an addon can be asked for, the latest first. */
    fun ofYears(years: IntRange): List<CollectionSource> = years.reversed().mapNotNull { source("$it", "movie") }

    private fun source(name: String, type: String): CollectionSource? =
        (listOf(name) + GenreAliases[name].orEmpty()).firstNotNullOfOrNull { alias ->
            entries.filter { it.catalog.type == type }.firstNotNullOfOrNull { entry ->
                entry.genres[alias.lowercase()]?.let { option ->
                    CollectionSource(addonId = entry.addonId, type = type, catalogId = entry.catalog.id, genre = option)
                }
            }
        }

    private companion object {
        val CatalogTypes = listOf("movie", "series")
        val PopularWords = listOf("trending", "popular", "top")
        val NewWords = setOf("new", "latest")
        val NotLetters = Regex("[^a-z]+")
    }
}
