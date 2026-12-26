package com.nuvio.app.features.collection.builtin

import com.nuvio.app.features.collection.TmdbCollectionSourceType
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource

internal const val BuiltInIdPrefix = "nuvio-builtin-"

/** Where a built-in folder's titles come from. */
internal sealed interface BuiltInQuery {
    /** Addon catalogs for each genre in [names], or TMDB's own genre ids for movies and series. */
    data class Genres(
        val names: List<String>,
        val tmdbMovie: String,
        val tmdbSeries: String? = null,
        val minVotes: Int? = null,
        val preferTmdb: Boolean = false,
    ) : BuiltInQuery

    /** What [chart] holds today: the dates in it move by themselves. */
    data class Live(val chart: BuiltInChart) : BuiltInQuery

    /** TMDB titles about [keyword], in [genres], or both, from before the year [before]. */
    data class Discover(val keyword: String? = null, val genres: String? = null, val before: Int? = null) : BuiltInQuery

    data class Years(val from: Int?, val to: Int) : BuiltInQuery

    data class Tmdb(val type: TmdbCollectionSourceType, val id: Int) : BuiltInQuery
}

internal enum class BuiltInChart {
    TrendingMovies, TrendingSeries, NewMovies, NewSeries, ComingSoon, BestOfYear;

    /** The dates move along, so a saved copy gets today's instead of the ones from when it was saved. */
    val rolls: Boolean get() = this == NewMovies || this == NewSeries || this == ComingSoon
}

/** A folder's name: translated, or a proper name that reads the same everywhere. */
internal sealed interface BuiltInTitle {
    data class Translated(val resource: StringResource) : BuiltInTitle
    data class Name(val text: String) : BuiltInTitle

    /** "The best of 2026", for the year [chartYear] gives. */
    data object BestOfYear : BuiltInTitle
}

/** [emoji] is the cover in other Nuvio apps, which don't have this app's pictures, once someone's own version syncs there. */
internal data class BuiltInFolder(
    val id: String,
    val title: BuiltInTitle,
    val emoji: String,
    val query: BuiltInQuery,
)

internal data class BuiltInCollection(
    val id: String,
    val title: StringResource,
    val tileShape: String,
    val folders: List<BuiltInFolder>,
    /** The days, as month * 100 + day, on which the collection is there. Null for the whole year. */
    val season: IntRange? = null,
) {
    /** Addons have no catalogs for these, so without a TMDB key they stay off Home. */
    val needsTmdb: Boolean = folders.none { it.query is BuiltInQuery.Genres || it.query is BuiltInQuery.Live }

    fun isInSeason(today: String): Boolean = season == null || today.substring(5, 7).toInt() * 100 + today.substring(8, 10).toInt() in season
}

internal const val TrendingCollectionId = "${BuiltInIdPrefix}trending"

internal fun isSeasonalCollectionId(id: String): Boolean = id.startsWith("${BuiltInIdPrefix}season-")

internal fun isBuiltInCollectionId(id: String): Boolean = id.startsWith(BuiltInIdPrefix)

private fun genre(
    id: String,
    title: StringResource,
    emoji: String,
    movie: Int,
    series: Int?,
    name: String,
) = BuiltInFolder("genre-$id", BuiltInTitle.Translated(title), emoji, BuiltInQuery.Genres(listOf(name), "$movie", series?.toString()))

private fun mood(
    id: String,
    title: StringResource,
    emoji: String,
    movie: String,
    series: String?,
    vararg names: String,
) = BuiltInFolder(
    "mood-$id",
    BuiltInTitle.Translated(title),
    emoji,
    BuiltInQuery.Genres(names.toList(), movie, series, minVotes = 200, preferTmdb = true),
)

private fun live(id: String, title: BuiltInTitle, emoji: String, chart: BuiltInChart) =
    BuiltInFolder("trending-$id", title, emoji, BuiltInQuery.Live(chart))

private fun live(id: String, title: StringResource, emoji: String, chart: BuiltInChart) =
    live(id, BuiltInTitle.Translated(title), emoji, chart)

private fun seasonal(id: String, title: StringResource, emoji: String, query: BuiltInQuery) =
    BuiltInFolder("season-$id", BuiltInTitle.Translated(title), emoji, query)

/** A seasonal folder that addons can fill too. */
private fun seasonal(id: String, title: StringResource, emoji: String, movie: String, series: String?, vararg names: String) =
    seasonal(id, title, emoji, BuiltInQuery.Genres(names.toList(), movie, series, minVotes = 200, preferTmdb = true))

private fun season(id: String, title: StringResource, days: IntRange, vararg folders: BuiltInFolder) =
    BuiltInCollection("${BuiltInIdPrefix}season-$id", title, tileShape = "landscape", folders = folders.toList(), season = days)

private fun decade(from: Int, emoji: String) =
    BuiltInFolder("decade-$from", BuiltInTitle.Name("${from}s"), emoji, BuiltInQuery.Years(from, from + 9))

private fun studio(id: Int, name: String, emoji: String) =
    BuiltInFolder("studio-$id", BuiltInTitle.Name(name), emoji, BuiltInQuery.Tmdb(TmdbCollectionSourceType.COMPANY, id))

private fun network(id: Int, name: String, emoji: String) =
    BuiltInFolder("network-$id", BuiltInTitle.Name(name), emoji, BuiltInQuery.Tmdb(TmdbCollectionSourceType.NETWORK, id))

private fun franchise(id: Int, name: String, emoji: String) =
    BuiltInFolder("franchise-$id", BuiltInTitle.Name(name), emoji, BuiltInQuery.Tmdb(TmdbCollectionSourceType.COLLECTION, id))

/** The collections every profile starts with, in the order Home first shows them. */
internal val BuiltInCatalog: List<BuiltInCollection> = listOf(
    BuiltInCollection(
        id = TrendingCollectionId,
        title = Res.string.builtin_trending,
        tileShape = "landscape",
        folders = listOf(
            live("movies", Res.string.builtin_trending_movies, "🔥", BuiltInChart.TrendingMovies),
            live("series", Res.string.builtin_trending_series, "📈", BuiltInChart.TrendingSeries),
            live("new-movies", Res.string.builtin_trending_new_movies, "🎟️", BuiltInChart.NewMovies),
            live("new-series", Res.string.builtin_trending_new_series, "✨", BuiltInChart.NewSeries),
            live("soon", Res.string.builtin_trending_soon, "⏳", BuiltInChart.ComingSoon),
            live("best", BuiltInTitle.BestOfYear, "🏆", BuiltInChart.BestOfYear),
        ),
    ),
    season(
        "christmas", Res.string.builtin_season_christmas, 1201..1231,
        seasonal("christmas-movies", Res.string.builtin_christmas_movies, "🎄", BuiltInQuery.Discover("christmas")),
        seasonal("christmas-family", Res.string.builtin_christmas_family, "🧦", BuiltInQuery.Discover("christmas", "10751")),
        seasonal("christmas-romance", Res.string.builtin_christmas_romance, "❄️", BuiltInQuery.Discover("christmas", "10749")),
        seasonal("christmas-classics", Res.string.builtin_christmas_classics, "🔔", BuiltInQuery.Discover("christmas", before = 1990)),
        seasonal("christmas-together", Res.string.builtin_christmas_together, "🎁", "10751,16", "10751", "Family", "Animation"),
        seasonal("christmas-fire", Res.string.builtin_christmas_fire, "🕯️", "10749,35", null, "Romance", "Comedy"),
        seasonal("christmas-magic", Res.string.builtin_christmas_magic, "🌟", "14,10751", null, "Fantasy", "Adventure"),
    ),
    season(
        "valentine", Res.string.builtin_season_valentine, 201..214,
        seasonal("valentine-romance", Res.string.builtin_valentine_romance, "💘", "10749", null, "Romance"),
        seasonal("valentine-comedy", Res.string.builtin_valentine_comedy, "💌", "10749,35", null, "Romance", "Comedy"),
        seasonal("valentine-drama", Res.string.builtin_valentine_drama, "🌹", "10749,18", null, "Romance", "Drama"),
        seasonal("valentine-classics", Res.string.builtin_valentine_classics, "💍", BuiltInQuery.Discover(genres = "10749", before = 1990)),
    ),
    season(
        "awards", Res.string.builtin_season_awards, 101..315,
        seasonal("awards-best", Res.string.builtin_awards_best, "🏆", BuiltInQuery.Live(BuiltInChart.BestOfYear)),
        seasonal("awards-drama", Res.string.builtin_awards_drama, "🎭", "18", "18", "Drama"),
        seasonal("awards-true", Res.string.builtin_awards_true, "📖", "36,18", null, "Biography", "History"),
        seasonal("awards-documentary", Res.string.builtin_awards_documentary, "🎥", "99", "99", "Documentary"),
    ),
    season(
        "blockbusters", Res.string.builtin_season_blockbusters, 601..831,
        seasonal("blockbusters-action", Res.string.builtin_blockbusters_action, "💥", "28,12", "10759", "Action", "Adventure"),
        seasonal("blockbusters-space", Res.string.builtin_blockbusters_space, "🚀", "878,12", "10765", "Sci-Fi"),
        seasonal("blockbusters-family", Res.string.builtin_blockbusters_family, "🍿", "10751,12", "10751", "Family", "Animation"),
        seasonal("blockbusters-laughs", Res.string.builtin_blockbusters_laughs, "😎", "35,28", null, "Comedy", "Action"),
    ),
    season(
        "halloween", Res.string.builtin_season_halloween, 1001..1031,
        seasonal("halloween-movies", Res.string.builtin_halloween_movies, "🎃", BuiltInQuery.Discover("halloween")),
        seasonal("halloween-horror", Res.string.builtin_halloween_horror, "🦇", "27", null, "Horror"),
        seasonal("halloween-family", Res.string.builtin_halloween_family, "👻", BuiltInQuery.Discover("halloween", "10751")),
        seasonal("halloween-mystery", Res.string.builtin_halloween_mystery, "🕸️", "9648,27", "9648", "Mystery", "Thriller"),
        seasonal("halloween-classics", Res.string.builtin_halloween_classics, "🧛", BuiltInQuery.Discover(genres = "27", before = 1990)),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}genres",
        title = Res.string.builtin_genres,
        tileShape = "poster",
        folders = listOf(
            genre("action", Res.string.builtin_genre_action, "💥", 28, 10759, "Action"),
            genre("comedy", Res.string.builtin_genre_comedy, "😂", 35, 35, "Comedy"),
            genre("scifi", Res.string.builtin_genre_scifi, "🪐", 878, 10765, "Sci-Fi"),
            genre("thriller", Res.string.builtin_genre_thriller, "🌀", 53, null, "Thriller"),
            genre("drama", Res.string.builtin_genre_drama, "🎭", 18, 18, "Drama"),
            genre("animation", Res.string.builtin_genre_animation, "🎨", 16, 16, "Animation"),
            genre("horror", Res.string.builtin_genre_horror, "🌲", 27, null, "Horror"),
            genre("romance", Res.string.builtin_genre_romance, "💞", 10749, null, "Romance"),
            genre("adventure", Res.string.builtin_genre_adventure, "🏔️", 12, 10759, "Adventure"),
            genre("crime", Res.string.builtin_genre_crime, "🕵️", 80, 80, "Crime"),
            genre("fantasy", Res.string.builtin_genre_fantasy, "🌙", 14, 10765, "Fantasy"),
            genre("mystery", Res.string.builtin_genre_mystery, "🗝️", 9648, 9648, "Mystery"),
            genre("family", Res.string.builtin_genre_family, "🎈", 10751, 10751, "Family"),
            genre("documentary", Res.string.builtin_genre_documentary, "🎥", 99, 99, "Documentary"),
            genre("war", Res.string.builtin_genre_war, "🎖️", 10752, 10768, "War"),
            genre("western", Res.string.builtin_genre_western, "🌵", 37, 37, "Western"),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}moods",
        title = Res.string.builtin_moods,
        tileShape = "landscape",
        folders = listOf(
            mood("feel-good", Res.string.builtin_mood_feel_good, "☀️", "35,10751", "35,10751", "Comedy", "Family"),
            mood("edge", Res.string.builtin_mood_edge, "⚡", "53,28", "80,9648", "Thriller", "Action"),
            mood("mind", Res.string.builtin_mood_mind, "🧠", "878,9648", "10765,9648", "Sci-Fi", "Mystery"),
            mood("date", Res.string.builtin_mood_date, "🥂", "10749,35", null, "Romance", "Comedy"),
            mood("scare", Res.string.builtin_mood_scare, "🔦", "27,53", null, "Horror", "Thriller"),
            mood("epic", Res.string.builtin_mood_epic, "🗺️", "12,14", "10759,10765", "Adventure", "Fantasy"),
            mood("cry", Res.string.builtin_mood_cry, "🌧️", "18,10749", null, "Drama", "Romance"),
            mood("true", Res.string.builtin_mood_true, "📖", "36,18", "99", "Biography", "Documentary", "History"),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}decades",
        title = Res.string.builtin_decades,
        tileShape = "square",
        folders = listOf(
            decade(2020, "📱"),
            decade(2010, "🎧"),
            decade(2000, "💿"),
            decade(1990, "📼"),
            decade(1980, "🕹️"),
            decade(1970, "🪩"),
            BuiltInFolder(
                "decade-classics",
                BuiltInTitle.Translated(Res.string.builtin_decade_classics),
                "🎞️",
                BuiltInQuery.Years(null, 1969),
            ),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}studios",
        title = Res.string.builtin_studios,
        tileShape = "landscape",
        folders = listOf(
            studio(420, "Marvel Studios", "🎬"),
            studio(3, "Pixar", "🎬"),
            studio(41077, "A24", "🎬"),
            network(49, "HBO", "📺"),
            studio(10342, "Studio Ghibli", "🎬"),
            studio(174, "Warner Bros.", "🎬"),
            network(213, "Netflix", "📺"),
            studio(2, "Walt Disney Pictures", "🎬"),
            studio(33, "Universal", "🎬"),
            network(2552, "Apple TV+", "📺"),
            studio(1, "Lucasfilm", "🎬"),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}franchises",
        title = Res.string.builtin_franchises,
        tileShape = "poster",
        folders = listOf(
            franchise(10, "Star Wars", "🌌"),
            franchise(119, "The Lord of the Rings", "⛰️"),
            franchise(1241, "Harry Potter", "🪄"),
            franchise(726871, "Dune", "🏜️"),
            franchise(86311, "The Avengers", "🛡️"),
            franchise(263, "The Dark Knight", "🌃"),
            franchise(2344, "The Matrix", "🟩"),
            franchise(328, "Jurassic Park", "🦖"),
            franchise(645, "James Bond", "🍸"),
            franchise(404609, "John Wick", "🎯"),
            franchise(87359, "Mission: Impossible", "🧨"),
            franchise(9485, "Fast & Furious", "🏁"),
            franchise(84, "Indiana Jones", "🧭"),
            franchise(264, "Back to the Future", "⏱️"),
            franchise(8091, "Alien", "👽"),
            franchise(10194, "Toy Story", "🧸"),
        ),
    ),
)

private val BuiltInFolders: Map<String, BuiltInFolder> by lazy {
    BuiltInCatalog.flatMap { it.folders }.associateBy { it.id }
}

internal fun builtInFolder(id: String): BuiltInFolder? = BuiltInFolders[id]
