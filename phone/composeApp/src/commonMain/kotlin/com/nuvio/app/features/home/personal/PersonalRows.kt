package com.nuvio.app.features.home.personal

import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.collection.builtin.BuiltInCatalog
import com.nuvio.app.features.collection.builtin.BuiltInCollection
import com.nuvio.app.features.collection.builtin.BuiltInFolder
import com.nuvio.app.features.collection.builtin.BuiltInIdPrefix
import com.nuvio.app.features.collection.builtin.BuiltInQuery
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibrarySection
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.library.LibraryUiState
import com.nuvio.app.features.library.toMetaPreview
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.tracking.TrackingLibraryTab
import com.nuvio.app.features.tracking.TrackingLibraryTabKind
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.math.abs

private const val KeyPrefix = "nuvio-personal:"

/** The rows Home makes by itself, in the order it first shows them. Lists come last, one row each. */
internal enum class PersonalSlot(id: String) {
    BecauseLatest("because-latest"),
    Watchlist("watchlist"),
    FavoriteGenre("genre-favorite"),
    Trending("trending"),
    BecauseRecent("because-recent"),
    Country("country"),
    TopRated("top-rated"),
    OtherGenre("genre-other");

    val key = KeyPrefix + id
}

/**
 * The rows that Home has for everyone, in the place of the addons' own. Each is about one folder of the built-in
 * collections: always about [folder], or about another one of [collection] every day.
 */
internal enum class ChartSlot(id: String, val folder: String? = null, val collection: String? = null, val providers: String? = null) {
    NewMovies("new-movies", folder = "trending-new-movies"),
    NewSeries("new-series", folder = "trending-new-series"),
    Netflix("netflix", folder = "network-213", providers = "8"),
    PrimeVideo("prime", folder = "network-1024", providers = "9|119"),
    Genre("genre", collection = "genres"),
    DisneyPlus("disney", folder = "network-2739", providers = "337"),
    Hbo("hbo", folder = "network-49", providers = "1899|384"),
    PopularMovies("popular-movies"),
    PopularSeries("popular-series"),
    BestOfYear("best", folder = "trending-best"),
    Story("story", collection = "stories"),
    SecondGenre("genre-2", collection = "genres"),
    AppleTv("apple", folder = "network-2552", providers = "350"),
    Hulu("hulu", folder = "network-453", providers = "15"),
    Family("family", collection = "family"),
    Decade("decade", collection = "decades"),
    World("world", collection = "world"),
    Anime("anime", collection = "anime"),
    HiddenGems("gems", folder = "best-hidden"),
    Studio("studio", collection = "studios"),
    Star("star", collection = "stars"),
    ThirdGenre("genre-3", collection = "genres"),
    Director("director", collection = "directors"),
    ComingSoon("soon", folder = "trending-soon");

    val key = "${KeyPrefix}chart-$id"
}

/**
 * The folders the slots that change are about on the day [today]. Slots of one collection never share one, and none is
 * about a folder in [taken], which has a row already.
 */
internal fun foldersOfTheDay(
    collections: List<BuiltInCollection>,
    today: String,
    taken: Set<String>,
    canFill: (BuiltInFolder) -> Boolean,
): Map<ChartSlot, BuiltInFolder> = buildMap {
    ChartSlot.entries.filter { it.collection != null }.groupBy { it.collection }.forEach { (id, slots) ->
        val folders = collections.firstOrNull { it.id == BuiltInIdPrefix + id }?.folders.orEmpty().filter { it.id !in taken && canFill(it) }
        slots.take(folders.size).forEachIndexed { index, slot ->
            put(slot, folders[((isoEpochDay(today) * slots.size + index) % folders.size).toInt()])
        }
    }
}

internal fun isPersonalKey(key: String): Boolean = key.startsWith(KeyPrefix)

/** Whether the row is a chart, the same for everyone and in order. */
internal fun isPersonalChart(key: String): Boolean =
    key in PersonalCharts || ChartSlot.entries.any { it.key == key }

private val PersonalCharts = setOf(PersonalSlot.Trending.key, PersonalSlot.Country.key, PersonalSlot.TopRated.key)

private const val ListKeyPrefix = "${KeyPrefix}list-"

internal fun personalListKey(sectionType: String): String = ListKeyPrefix + sectionType

/** A film or a series that was watched. */
internal data class WatchedTitle(val id: String, val type: String, val name: String, val year: Int? = null)

/** What a person watched and saved, as far as the personal rows look at it. */
internal data class Taste(
    /** Newest first, a series once, without what was left after a few minutes. */
    val watched: List<WatchedTitle> = emptyList(),
    /** Everything that was ever started. */
    val started: List<WatchedTitle> = watched,
    /** Saved to watch, newest first, without what was started. */
    val watchlist: List<LibraryItem> = emptyList(),
    /** Every saved title with genres, for the favorite ones. */
    val saved: List<LibraryItem> = emptyList(),
    val lists: List<LibrarySection> = emptyList(),
)

private const val MaxLists = 4

internal fun tasteOf(
    watched: List<WatchedItem>,
    progress: List<WatchProgressEntry>,
    library: LibraryUiState,
    tabs: List<TrackingLibraryTab>,
): Taste {
    val seen = buildList {
        watched.forEach { add(Seen(it.markedAtEpochMs, WatchedTitle(it.id, it.type.asKind(), it.name, it.releaseInfo.year()), true)) }
        progress.forEach { add(Seen(it.lastUpdatedEpochMs, WatchedTitle(it.parentMetaId, it.parentMetaType.asKind(), it.title), it.isWellUnderWay())) }
    }
        .filter { (_, title) -> title.type in Kinds && title.name.isNotBlank() && title.id.isKnownElsewhere() }
        .sortedByDescending { it.at }
    val started = seen.map { it.title }.distinctBy { it.id }
    val startedTitles = TitleSet().apply { started.forEach { add(it) } }
    val kinds = tabs.associate { it.key to it.kind }
    val watchlist = if (library.sourceMode == LibrarySourceMode.LOCAL) {
        library.items.filter { it.effectiveStatus == TrackingListStatus.PLAN_TO_WATCH }
    } else {
        val planned = library.sections.filter { kinds[it.type] == TrackingLibraryTabKind.WATCHLIST }.flatMap { it.items }
        (planned + library.items.filter { it.status == TrackingListStatus.PLAN_TO_WATCH }).sortedByDescending { it.savedAtEpochMs }
    }
    return Taste(
        watched = seen.filter { it.liked }.map { it.title }.distinctBy { it.id },
        started = started,
        watchlist = watchlist.distinctBy { it.id }.filterNot { it.toMetaPreview() in startedTitles },
        saved = library.items,
        lists = library.sections
            .filter { kinds[it.type] == TrackingLibraryTabKind.PERSONAL && it.items.isNotEmpty() }
            .take(MaxLists),
    )
}

private data class Seen(val at: Long, val title: WatchedTitle, val liked: Boolean)

/** Watched long enough to say something about the person's taste. */
private fun WatchProgressEntry.isWellUnderWay(): Boolean {
    val percent = normalizedProgressPercent ?: if (durationMs > 0) lastPositionMs * 100f / durationMs else 0f
    return isEffectivelyCompleted || percent >= 20f || (episodeNumber ?: 1) > 1
}

private val Kinds = setOf("movie", "series")

private fun String.asKind(): String = when (lowercase()) {
    "movie", "film" -> "movie"
    "series", "show", "tv", "tvshow" -> "series"
    else -> this
}

/** Titles on someone's own server have ids that nothing else can look up. */
private fun String.isKnownElsewhere() = isNotBlank() && !ServerItemRef.isServerId(this)

private fun String?.year(): Int? = this?.let { Regex("\\d{4}").find(it)?.value?.toInt() }

/**
 * Titles whichever id they come with: addons count by IMDb and TMDB by its own. The same name from the same year, give or
 * take one, is the same title.
 */
internal class TitleSet {
    private val ids = mutableSetOf<String>()
    private val years = mutableMapOf<String, MutableList<Int?>>()

    fun add(id: String, type: String, name: String, year: Int?) {
        ids += id
        years.getOrPut(nameKey(type, name)) { mutableListOf() } += year
    }

    fun add(title: WatchedTitle) = add(title.id, title.type, title.name, title.year)

    /** False when it was there already. */
    fun add(title: MetaPreview): Boolean {
        if (title in this) return false
        add(title.id, title.type.asKind(), title.name, title.releaseInfo.year())
        return true
    }

    operator fun contains(title: MetaPreview): Boolean {
        if (title.id in ids) return true
        val known = years[nameKey(title.type.asKind(), title.name)] ?: return false
        val year = title.releaseInfo.year()
        return known.any { it == null || year == null || abs(it - year) <= 1 }
    }

    private fun nameKey(type: String, name: String) = type + ":" + name.lowercase().filter(Char::isLetterOrDigit).ifEmpty { name }
}

/** The title a "because you watched" row starts from: always the last one, and another of the recent ones every day. */
internal fun Taste.seeds(today: String): Pair<WatchedTitle?, WatchedTitle?> {
    val others = watched.drop(1).take(RecentSeeds)
    return watched.firstOrNull() to others.takeIf { it.isNotEmpty() }?.let { it[(isoEpochDay(today) % it.size).toInt()] }
}

private const val RecentSeeds = 6

/** The genre folders of the built-in collections, which know what to ask addons and TMDB for. */
private val GenreFolders: List<Pair<BuiltInFolder, Set<String>>> = BuiltInCatalog.first { it.id.endsWith("genres") }.folders
    .mapNotNull { folder -> (folder.query as? BuiltInQuery.Genres)?.let { query -> folder to query.names.mapTo(mutableSetOf()) { it.genreKey() } } }

/** Genres by one name: "Science Fiction", "Sci-Fi & Fantasy" and "Sci-Fi" all count for science fiction. */
internal fun genreKeys(names: List<String>): Set<String> = names.flatMap { it.split('&', ',') }.mapTo(mutableSetOf()) { it.genreKey() } - ""

private fun String.genreKey(): String = when (val key = lowercase().filter(Char::isLetterOrDigit)) {
    "sciencefiction" -> "scifi"
    "biographical" -> "biography"
    else -> key
}

/**
 * The built-in genre folders by how much was watched and saved in them, the favorite first. What was watched last counts
 * most, and a saved title half as much as a watched one. [genresOf] gives the genres of a watched title, as far as known.
 */
internal fun Taste.favoriteGenres(genresOf: (WatchedTitle) -> List<String>): List<BuiltInFolder> {
    val points = mutableMapOf<String, Double>()
    fun count(genres: Set<String>, weight: Double) {
        // A title in five genres says less about each of them than one in two.
        genres.forEach { points[it] = (points[it] ?: 0.0) + weight / genres.size }
    }
    watched.take(TitlesForGenres).forEachIndexed { index, title -> count(genreKeys(genresOf(title)), 1.0 / (1 + index / 6.0)) }
    saved.take(TitlesForGenres).forEachIndexed { index, item -> count(genreKeys(item.genres), 0.5 / (1 + index / 6.0)) }
    return GenreFolders.map { (folder, names) -> folder to names.sumOf { points[it] ?: 0.0 } }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .map { it.first }
}

internal const val TitlesForGenres = 20

/** The favorite genre, and one of the next three that changes every day. */
internal fun List<BuiltInFolder>.genresOfTheDay(today: String): Pair<BuiltInFolder?, BuiltInFolder?> {
    val others = drop(1).take(3)
    return firstOrNull() to others.takeIf { it.isNotEmpty() }?.let { it[(isoEpochDay(today) % it.size).toInt()] }
}

/** The titles of [this] most like one with [genres] from [year]: at least two genres in common where it has two. */
internal fun List<MetaPreview>.mostLike(genres: List<String>, year: Int?): List<MetaPreview> {
    val wanted = genreKeys(genres)
    if (wanted.isEmpty()) return emptyList()
    return mapNotNull { title ->
        val own = genreKeys(title.genres)
        val shared = (own intersect wanted).size
        if (shared < minOf(2, wanted.size)) return@mapNotNull null
        val apart = title.releaseInfo.year()?.let { other -> year?.let { abs(it - other) } } ?: 20
        title to shared * 2.0 / (own.size + wanted.size) - minOf(apart, 40) / 200.0
    }.sortedByDescending { it.second }.map { it.first }
}

/** The best rated of these, best first. */
internal fun List<MetaPreview>.bestRated(): List<MetaPreview> = mapNotNull { title -> title.imdbRating?.toDoubleOrNull()?.let { title to it } }
    .filter { it.second >= 7.5 }
    .sortedByDescending { it.second }
    .map { it.first }

/**
 * A row before it is weeded: [suggests] is false for what the person put together, which is shown whole. A [isChart] is
 * the same for everyone, and has what belongs in it even when another row has it too.
 */
internal class PersonalRow(
    val key: String,
    val title: String,
    val items: List<MetaPreview>,
    val suggests: Boolean = true,
    val isChart: Boolean = false,
)

private const val MaxTitles = 60
private const val FewestSuggestions = 4

/**
 * The rows as Home shows them. Nothing that was watched is suggested, and nothing twice but in charts; a row with too
 * little left stays away. The person's own rows are claimed first, wherever they are.
 */
internal fun personalSections(rows: List<PersonalRow>, started: List<WatchedTitle>, source: String): List<HomeCatalogSection> {
    val shown = TitleSet().apply { started.forEach { add(it) } }
    val known = TitleSet().apply { started.forEach { add(it) } }
    rows.filterNot { it.suggests }.forEach { row -> row.items.forEach { shown.add(it) } }
    return rows.mapNotNull { row ->
        val items = if (row.suggests || row.isChart) {
            val hidden = if (row.isChart) known else shown
            row.items.filterNot { it.poster.isNullOrBlank() || it in hidden }.distinctBy { it.id }.take(MaxTitles)
        } else {
            row.items.take(MaxTitles)
        }
        if (items.size < if (row.suggests) FewestSuggestions else 1) return@mapNotNull null
        if (row.suggests && !row.isChart) items.forEach { shown.add(it) }
        HomeCatalogSection(
            key = row.key,
            title = row.title,
            subtitle = source,
            addonName = source,
            target = CatalogTarget.Personal(row.key, items.first().type),
            items = items,
        )
    }
}
