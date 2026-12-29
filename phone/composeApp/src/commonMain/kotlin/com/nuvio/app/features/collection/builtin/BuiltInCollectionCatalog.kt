package com.nuvio.app.features.collection.builtin

import com.nuvio.app.features.collection.TmdbCollectionFilters
import com.nuvio.app.features.collection.TmdbCollectionSort
import com.nuvio.app.features.collection.TmdbCollectionSourceType
import com.nuvio.app.features.livetv.LiveTopic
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

    /** TMDB films about [keyword], in [genres], or both, from before the year [before], and with [series] also those. */
    data class Discover(
        val keyword: String? = null,
        val genres: String? = null,
        val before: Int? = null,
        val series: Boolean = false,
    ) : BuiltInQuery

    /** What TMDB finds with these filters: only films, only series, or both. */
    data class Asked(
        val movies: TmdbCollectionFilters? = null,
        val series: TmdbCollectionFilters? = null,
        val sort: TmdbCollectionSort = TmdbCollectionSort.POPULAR_DESC,
    ) : BuiltInQuery

    data class Years(val from: Int?, val to: Int) : BuiltInQuery

    data class Tmdb(val type: TmdbCollectionSourceType, val id: Int) : BuiltInQuery

    /** The channels about [topic], from playlists and add-ons. They are no titles, so no source can hold them. */
    data class LiveTv(val topic: LiveTopic) : BuiltInQuery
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
    val needsTmdb: Boolean = folders.none { it.query is BuiltInQuery.Genres || it.query is BuiltInQuery.Live || it.query is BuiltInQuery.LiveTv }

    fun isInSeason(today: String): Boolean = season == null || today.substring(5, 7).toInt() * 100 + today.substring(8, 10).toInt() in season
}

internal const val TrendingCollectionId = "${BuiltInIdPrefix}trending"

/** The collection of live channels, which come from [com.nuvio.app.features.livetv.LiveTvCollections]. */
internal const val LiveCollectionId = "${BuiltInIdPrefix}live"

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

private fun channels(topic: LiveTopic, title: StringResource, emoji: String) =
    BuiltInFolder(liveFolderId(topic), BuiltInTitle.Translated(title), emoji, BuiltInQuery.LiveTv(topic))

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

private fun director(id: Int, name: String) =
    BuiltInFolder("director-$id", BuiltInTitle.Name(name), "🎬", BuiltInQuery.Tmdb(TmdbCollectionSourceType.DIRECTOR, id))

private fun star(id: Int, name: String) =
    BuiltInFolder("star-$id", BuiltInTitle.Name(name), "⭐", films(TmdbCollectionFilters(withCast = "$id")))

private fun more(id: String, title: StringResource, emoji: String, query: BuiltInQuery) =
    BuiltInFolder(id, BuiltInTitle.Translated(title), emoji, query)

private fun films(filters: TmdbCollectionFilters, sort: TmdbCollectionSort = TmdbCollectionSort.POPULAR_DESC) =
    BuiltInQuery.Asked(movies = filters, sort = sort)

private fun series(filters: TmdbCollectionFilters, sort: TmdbCollectionSort = TmdbCollectionSort.POPULAR_DESC) =
    BuiltInQuery.Asked(series = filters, sort = sort)

/** In one of the [languages]. Anime is left out, because it has a collection of its own. */
private fun spoken(languages: String) =
    TmdbCollectionFilters(withOriginalLanguage = languages, withoutGenres = "16".takeIf { languages == "ja" }, voteCountGte = 10)
        .let { BuiltInQuery.Asked(it, it) }

private fun from(country: String) =
    TmdbCollectionFilters(withOriginCountry = country, voteCountGte = 10).let { BuiltInQuery.Asked(it, it) }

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
        id = "${BuiltInIdPrefix}streaming",
        title = Res.string.builtin_streaming,
        tileShape = "landscape",
        folders = listOf(
            network(213, "Netflix", "📺"),
            network(1024, "Prime Video", "📺"),
            network(2739, "Disney+", "📺"),
            network(49, "HBO", "📺"),
            network(2552, "Apple TV+", "📺"),
            network(453, "Hulu", "📺"),
            network(4330, "Paramount+", "📺"),
            network(174, "AMC", "📺"),
            network(3353, "Peacock", "📺"),
            network(88, "FX", "📺"),
            network(4, "BBC One", "📺"),
            network(67, "Showtime", "📺"),
            network(56, "Cartoon Network", "📺"),
        ),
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
        id = "${BuiltInIdPrefix}best",
        title = Res.string.builtin_best,
        tileShape = "landscape",
        folders = listOf(
            more("best-films", Res.string.builtin_best_films, "🥇", films(TmdbCollectionFilters(voteCountGte = 3000), TmdbCollectionSort.VOTE_AVERAGE_DESC)),
            more("best-series", Res.string.builtin_best_series, "📺", series(TmdbCollectionFilters(voteCountGte = 1000), TmdbCollectionSort.VOTE_AVERAGE_DESC)),
            more("best-hidden", Res.string.builtin_best_hidden, "💎", films(TmdbCollectionFilters(voteAverageGte = 7.3, voteCountGte = 200, voteCountLte = 1500))),
            more("best-classics", Res.string.builtin_best_classics, "🎞️", films(TmdbCollectionFilters(voteAverageGte = 7.6, voteCountGte = 500, releaseDateLte = "1975-12-31"))),
            more("best-animation", Res.string.builtin_best_animation, "🎨", films(TmdbCollectionFilters(withGenres = "16", voteAverageGte = 7.5, voteCountGte = 1000))),
            more(
                "best-documentary", Res.string.builtin_best_documentary, "🎥",
                BuiltInQuery.Asked(
                    movies = TmdbCollectionFilters(withGenres = "99", voteAverageGte = 7.4, voteCountGte = 150),
                    series = TmdbCollectionFilters(withGenres = "99", voteAverageGte = 7.5, voteCountGte = 50),
                ),
            ),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}stories",
        title = Res.string.builtin_stories,
        tileShape = "landscape",
        folders = listOf(
            more("story-heist", Res.string.builtin_story_heist, "💰", BuiltInQuery.Discover("heist", series = true)),
            more("story-time-travel", Res.string.builtin_story_time_travel, "⏰", BuiltInQuery.Discover("time travel", series = true)),
            more("story-superhero", Res.string.builtin_story_superhero, "🦸", BuiltInQuery.Discover("superhero", series = true)),
            more("story-spy", Res.string.builtin_story_spy, "🕶️", BuiltInQuery.Discover("spy", series = true)),
            more("story-killer", Res.string.builtin_story_killer, "🔎", BuiltInQuery.Discover("serial killer", series = true)),
            more("story-ai", Res.string.builtin_story_ai, "🤖", BuiltInQuery.Discover("artificial intelligence", series = true)),
            more("story-dystopia", Res.string.builtin_story_dystopia, "🌆", BuiltInQuery.Discover("dystopia", series = true)),
            more("story-invasion", Res.string.builtin_story_invasion, "🛸", BuiltInQuery.Discover("alien invasion", series = true)),
            more("story-zombie", Res.string.builtin_story_zombie, "🧟", BuiltInQuery.Discover("zombie", series = true)),
            more("story-vampire", Res.string.builtin_story_vampire, "🧛", BuiltInQuery.Discover("vampire", series = true)),
            more("story-survival", Res.string.builtin_story_survival, "🏕️", BuiltInQuery.Discover("survival", series = true)),
            more("story-martial", Res.string.builtin_story_martial, "🥋", BuiltInQuery.Discover("martial arts", series = true)),
            more("story-whodunit", Res.string.builtin_story_whodunit, "🕵️", BuiltInQuery.Discover("whodunit", series = true)),
            more("story-musical", Res.string.builtin_story_musical, "🎶", BuiltInQuery.Discover("musical", series = true)),
            more("story-game", Res.string.builtin_story_game, "🎮", BuiltInQuery.Discover("based on video game", series = true)),
            more("story-road", Res.string.builtin_story_road, "🛣️", BuiltInQuery.Discover("road trip", series = true)),
            more("story-gangster", Res.string.builtin_story_gangster, "🎩", BuiltInQuery.Discover("gangster", series = true)),
            more("story-prison", Res.string.builtin_story_prison, "⛓️", BuiltInQuery.Discover("prison", series = true)),
            more("story-court", Res.string.builtin_story_court, "⚖️", BuiltInQuery.Discover("courtroom", series = true)),
            more("story-haunted", Res.string.builtin_story_haunted, "🏚️", BuiltInQuery.Discover("haunted house", series = true)),
            more("story-pirate", Res.string.builtin_story_pirate, "🏴‍☠️", BuiltInQuery.Discover("pirate", series = true)),
            more("story-samurai", Res.string.builtin_story_samurai, "⚔️", BuiltInQuery.Discover("samurai", series = true)),
            more("story-war", Res.string.builtin_story_war, "🪖", BuiltInQuery.Discover("world war ii", series = true)),
            more("story-growing", Res.string.builtin_story_growing, "🌱", BuiltInQuery.Discover("coming of age", series = true)),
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
            franchise(748, "X-Men", "🧬"),
            franchise(556, "Spider-Man", "🕷️"),
            franchise(295, "Pirates of the Caribbean", "🏴‍☠️"),
            franchise(131635, "The Hunger Games", "🏹"),
            franchise(173710, "Planet of the Apes", "🐒"),
            franchise(535313, "MonsterVerse", "🦍"),
            franchise(528, "The Terminator", "🤖"),
            franchise(230, "The Godfather", "🌹"),
            franchise(1575, "Rocky", "🥊"),
            franchise(31562, "Bourne", "🛂"),
            franchise(2150, "Shrek", "🐸"),
            franchise(86066, "Despicable Me", "🍌"),
            franchise(89137, "How to Train Your Dragon", "🐉"),
            franchise(386382, "Frozen", "⛄"),
            franchise(8354, "Ice Age", "🧊"),
            franchise(77816, "Kung Fu Panda", "🐼"),
            franchise(87118, "Cars", "🏎️"),
            franchise(121938, "The Hobbit", "💍"),
            franchise(8650, "Transformers", "🚛"),
            franchise(399, "Predator", "🔺"),
            franchise(313086, "The Conjuring", "🪆"),
            franchise(2602, "Scream", "🔪"),
            franchise(33514, "Twilight", "🌘"),
            franchise(284433, "Guardians of the Galaxy", "🦝"),
            franchise(87096, "Avatar", "🌿"),
            franchise(131292, "Iron Man", "🦾"),
            franchise(131295, "Captain America", "🛡️"),
            franchise(131296, "Thor", "🔨"),
            franchise(529892, "Black Panther", "🐆"),
            franchise(573436, "Spider-Verse", "🕸️"),
            franchise(137697, "Finding Nemo", "🐠"),
            franchise(720879, "Sonic the Hedgehog", "🦔"),
            franchise(304, "Ocean's", "🎰"),
            franchise(14890, "Bad Boys", "🚓"),
            franchise(8581, "A Nightmare on Elm Street", "🛏️"),
            franchise(9735, "Friday the 13th", "🏕️"),
            franchise(656, "Saw", "🪚"),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}family",
        title = Res.string.builtin_family,
        tileShape = "landscape",
        folders = listOf(
            more("family-animated", Res.string.builtin_family_animated, "🎨", films(TmdbCollectionFilters(withGenres = "16,10751", voteCountGte = 500))),
            more("family-tales", Res.string.builtin_family_tales, "🏰", BuiltInQuery.Discover("fairy tale", series = true)),
            more("family-magic", Res.string.builtin_family_magic, "🪄", BuiltInQuery.Discover("magic", series = true)),
            more("family-dragons", Res.string.builtin_family_dragons, "🐉", BuiltInQuery.Discover("dragon", series = true)),
            more("family-dinosaurs", Res.string.builtin_family_dinosaurs, "🦕", BuiltInQuery.Discover("dinosaur", series = true)),
            more("family-dogs", Res.string.builtin_family_dogs, "🐶", BuiltInQuery.Discover("dog", series = true)),
            more("family-cartoons", Res.string.builtin_family_cartoons, "📺", series(TmdbCollectionFilters(withGenres = "16,10762", voteCountGte = 100))),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}sport",
        title = Res.string.builtin_sport,
        tileShape = "landscape",
        folders = listOf(
            more("sport-football", Res.string.builtin_sport_football, "⚽", BuiltInQuery.Discover("football (soccer)", series = true)),
            more("sport-racing", Res.string.builtin_sport_racing, "🏎️", BuiltInQuery.Discover("car race", series = true)),
            more("sport-boxing", Res.string.builtin_sport_boxing, "🥊", BuiltInQuery.Discover("boxing", series = true)),
            more("sport-basketball", Res.string.builtin_sport_basketball, "🏀", BuiltInQuery.Discover("basketball", series = true)),
            more("sport-baseball", Res.string.builtin_sport_baseball, "⚾", BuiltInQuery.Discover("baseball", series = true)),
            more("sport-american", Res.string.builtin_sport_american, "🏈", BuiltInQuery.Discover("american football", series = true)),
            more("sport-hockey", Res.string.builtin_sport_hockey, "🏒", BuiltInQuery.Discover("ice hockey", series = true)),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}page",
        title = Res.string.builtin_page,
        tileShape = "landscape",
        folders = listOf(
            more("page-novel", Res.string.builtin_page_novel, "📖", BuiltInQuery.Discover("based on novel or book", series = true)),
            more("page-true", Res.string.builtin_page_true, "📰", BuiltInQuery.Discover("based on true story", series = true)),
            more("page-comic", Res.string.builtin_page_comic, "💬", BuiltInQuery.Discover("based on comic", series = true)),
            more("page-children", Res.string.builtin_page_children, "🧸", BuiltInQuery.Discover("based on children's book", series = true)),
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
        id = "${BuiltInIdPrefix}world",
        title = Res.string.builtin_world,
        tileShape = "landscape",
        folders = listOf(
            more("world-ko", Res.string.builtin_world_ko, "🇰🇷", spoken("ko")),
            more("world-ja", Res.string.builtin_world_ja, "🇯🇵", spoken("ja")),
            more("world-gb", Res.string.builtin_world_gb, "🇬🇧", from("GB")),
            more("world-hi", Res.string.builtin_world_hi, "🇮🇳", from("IN")),
            more("world-fr", Res.string.builtin_world_fr, "🇫🇷", spoken("fr")),
            more("world-es", Res.string.builtin_world_es, "🇪🇸", from("ES")),
            more("world-it", Res.string.builtin_world_it, "🇮🇹", spoken("it")),
            more("world-de", Res.string.builtin_world_de, "🇩🇪", spoken("de")),
            more("world-nordic", Res.string.builtin_world_nordic, "❄️", spoken("sv|da|no|is|fi")),
            more("world-el", Res.string.builtin_world_el, "🇬🇷", spoken("el")),
            more("world-tr", Res.string.builtin_world_tr, "🇹🇷", spoken("tr")),
            more("world-zh", Res.string.builtin_world_zh, "🏮", spoken("zh|cn")),
            more("world-br", Res.string.builtin_world_br, "🇧🇷", from("BR")),
            more("world-mx", Res.string.builtin_world_mx, "🇲🇽", from("MX")),
            more("world-pl", Res.string.builtin_world_pl, "🇵🇱", from("PL")),
            more("world-ie", Res.string.builtin_world_ie, "🇮🇪", from("IE")),
            more("world-au", Res.string.builtin_world_au, "🇦🇺", from("AU")),
            more("world-th", Res.string.builtin_world_th, "🇹🇭", from("TH")),
            more("world-ar", Res.string.builtin_world_ar, "🇦🇷", from("AR")),
            more("world-ca", Res.string.builtin_world_ca, "🇨🇦", from("CA")),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}anime",
        title = Res.string.builtin_anime,
        tileShape = "landscape",
        folders = listOf(
            more("anime-series", Res.string.builtin_anime_series, "🌸", series(TmdbCollectionFilters(withGenres = "16", withOriginalLanguage = "ja", voteCountGte = 100))),
            more("anime-films", Res.string.builtin_anime_films, "🎏", films(TmdbCollectionFilters(withGenres = "16", withOriginalLanguage = "ja", voteCountGte = 100))),
            more("anime-action", Res.string.builtin_anime_action, "⚔️", series(TmdbCollectionFilters(withGenres = "16,10759", withOriginalLanguage = "ja", voteCountGte = 50))),
            more(
                "anime-fantasy", Res.string.builtin_anime_fantasy, "🏯",
                BuiltInQuery.Asked(
                    movies = TmdbCollectionFilters(withGenres = "16,14", withOriginalLanguage = "ja", voteCountGte = 50),
                    series = TmdbCollectionFilters(withGenres = "16,10765", withOriginalLanguage = "ja", voteCountGte = 50),
                ),
            ),
            more("anime-scifi", Res.string.builtin_anime_scifi, "🦾", films(TmdbCollectionFilters(withGenres = "16,878", withOriginalLanguage = "ja", voteCountGte = 30))),
            more("anime-romance", Res.string.builtin_anime_romance, "💮", films(TmdbCollectionFilters(withGenres = "16,10749", withOriginalLanguage = "ja", voteCountGte = 30))),
            more("anime-comedy", Res.string.builtin_anime_comedy, "🍡", series(TmdbCollectionFilters(withGenres = "16,35", withOriginalLanguage = "ja", voteCountGte = 30))),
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
            studio(10342, "Studio Ghibli", "🎬"),
            studio(174, "Warner Bros.", "🎬"),
            studio(2, "Walt Disney Pictures", "🎬"),
            studio(33, "Universal", "🎬"),
            studio(1, "Lucasfilm", "🎬"),
            studio(521, "DreamWorks", "🎬"),
            studio(4, "Paramount", "🎬"),
            studio(5, "Columbia Pictures", "🎬"),
            studio(25, "20th Century", "🎬"),
            studio(923, "Legendary", "🎬"),
            studio(3172, "Blumhouse", "🎬"),
            studio(12, "New Line Cinema", "🎬"),
            studio(14, "Miramax", "🎬"),
            studio(6125, "Disney Animation", "🎬"),
            studio(6704, "Illumination", "🎬"),
            studio(34, "Sony Pictures", "🎬"),
            studio(9993, "DC", "🎬"),
            studio(21, "MGM", "🎬"),
            studio(297, "Aardman", "🎬"),
            studio(43, "Searchlight Pictures", "🎬"),
            studio(10146, "Focus Features", "🎬"),
            studio(90733, "Neon", "🎬"),
            studio(694, "StudioCanal", "🎬"),
            studio(10163, "Working Title", "🎬"),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}stars",
        title = Res.string.builtin_stars,
        tileShape = "poster",
        folders = listOf(
            star(31, "Tom Hanks"),
            star(6193, "Leonardo DiCaprio"),
            star(1245, "Scarlett Johansson"),
            star(500, "Tom Cruise"),
            star(5064, "Meryl Streep"),
            star(5292, "Denzel Washington"),
            star(287, "Brad Pitt"),
            star(54693, "Emma Stone"),
            star(192, "Morgan Freeman"),
            star(6384, "Keanu Reeves"),
            star(524, "Natalie Portman"),
            star(1158, "Al Pacino"),
            star(380, "Robert De Niro"),
            star(112, "Cate Blanchett"),
            star(30614, "Ryan Gosling"),
            star(234352, "Margot Robbie"),
            star(505710, "Zendaya"),
            star(1373737, "Florence Pugh"),
            star(85, "Johnny Depp"),
            star(2888, "Will Smith"),
            star(3894, "Christian Bale"),
            star(1892, "Matt Damon"),
            star(2231, "Samuel L. Jackson"),
            star(3, "Harrison Ford"),
            star(1204, "Julia Roberts"),
            star(72129, "Jennifer Lawrence"),
            star(1190668, "Timothée Chalamet"),
            star(1813, "Anne Hathaway"),
            star(18277, "Sandra Bullock"),
            star(19492, "Viola Davis"),
            star(224513, "Ana de Armas"),
            star(18897, "Jackie Chan"),
            star(2157, "Robin Williams"),
            star(1932, "Audrey Hepburn"),
            star(955, "Penélope Cruz"),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}directors",
        title = Res.string.builtin_directors,
        tileShape = "square",
        folders = listOf(
            director(525, "Christopher Nolan"),
            director(488, "Steven Spielberg"),
            director(138, "Quentin Tarantino"),
            director(1032, "Martin Scorsese"),
            director(137427, "Denis Villeneuve"),
            director(7467, "David Fincher"),
            director(608, "Hayao Miyazaki"),
            director(2636, "Alfred Hitchcock"),
            director(240, "Stanley Kubrick"),
            director(578, "Ridley Scott"),
            director(2710, "James Cameron"),
            director(5655, "Wes Anderson"),
            director(45400, "Greta Gerwig"),
            director(21684, "Bong Joon Ho"),
            director(510, "Tim Burton"),
            director(1223, "Joel Coen"),
            director(1776, "Francis Ford Coppola"),
            director(108, "Peter Jackson"),
            director(10828, "Guillermo del Toro"),
            director(1, "George Lucas"),
            director(1769, "Sofia Coppola"),
            director(14392, "Kathryn Bigelow"),
            director(956, "Guy Ritchie"),
            director(5026, "Akira Kurosawa"),
            director(309, "Pedro Almodóvar"),
            director(291263, "Jordan Peele"),
            director(11090, "Edgar Wright"),
            director(10099, "Park Chan-wook"),
            director(11218, "Alfonso Cuarón"),
            director(4385, "Sergio Leone"),
            director(122423, "Yorgos Lanthimos"),
            director(2034, "Danny Boyle"),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}real",
        title = Res.string.builtin_real,
        tileShape = "landscape",
        folders = listOf(
            more("real-nature", Res.string.builtin_real_nature, "🐻‍❄️", BuiltInQuery.Discover("nature", "99", series = true)),
            more("real-crime", Res.string.builtin_real_crime, "🔍", BuiltInQuery.Discover("true crime", "99", series = true)),
            more("real-music", Res.string.builtin_real_music, "🎤", films(TmdbCollectionFilters(withGenres = "99,10402", voteCountGte = 30))),
            more("real-history", Res.string.builtin_real_history, "📜", films(TmdbCollectionFilters(withGenres = "99,36", voteCountGte = 30))),
            more("real-sport", Res.string.builtin_real_sport, "🏅", BuiltInQuery.Discover("sports", "99", series = true)),
            more("real-food", Res.string.builtin_real_food, "🍽️", BuiltInQuery.Discover("cooking", "99", series = true)),
            more("real-space", Res.string.builtin_real_space, "🌌", BuiltInQuery.Discover("space", "99", series = true)),
        ),
    ),
    BuiltInCollection(
        id = "${BuiltInIdPrefix}time",
        title = Res.string.builtin_time,
        tileShape = "landscape",
        folders = listOf(
            more("time-short", Res.string.builtin_time_short, "⏱️", films(TmdbCollectionFilters(withRuntimeGte = 60, withRuntimeLte = 90, voteCountGte = 500))),
            more("time-quick", Res.string.builtin_time_quick, "☕", series(TmdbCollectionFilters(withRuntimeGte = 15, withRuntimeLte = 32, voteCountGte = 200))),
            more("time-mini", Res.string.builtin_time_mini, "📅", series(TmdbCollectionFilters(withType = "2", voteCountGte = 100))),
            more("time-long", Res.string.builtin_time_long, "🌙", films(TmdbCollectionFilters(withRuntimeGte = 150, voteCountGte = 500))),
        ),
    ),
    BuiltInCollection(
        id = LiveCollectionId,
        title = Res.string.builtin_live,
        tileShape = "landscape",
        folders = listOf(
            channels(LiveTopic.Mine, Res.string.builtin_live_mine, "⭐"),
            channels(LiveTopic.Sport, Res.string.builtin_live_sport, "⚽"),
            channels(LiveTopic.News, Res.string.builtin_live_news, "📰"),
            channels(LiveTopic.Films, Res.string.builtin_live_films, "🎬"),
            channels(LiveTopic.Shows, Res.string.builtin_live_shows, "📺"),
            channels(LiveTopic.Kids, Res.string.builtin_live_kids, "🧸"),
            channels(LiveTopic.Documentary, Res.string.builtin_live_documentary, "🌍"),
            channels(LiveTopic.Music, Res.string.builtin_live_music, "🎵"),
            channels(LiveTopic.Country, Res.string.builtin_live_country, "📍"),
        ),
    ),
)

private val BuiltInFolders: Map<String, BuiltInFolder> by lazy {
    BuiltInCatalog.flatMap { it.folders }.associateBy { it.id }
}

internal fun builtInFolder(id: String): BuiltInFolder? = BuiltInFolders[id]

/** The folder with the channels about [topic]. */
internal fun liveFolderId(topic: LiveTopic): String = "live-${topic.name.lowercase()}"

/** The topic of a folder of live channels, or null for every other folder. */
internal fun liveTopicOfFolder(id: String): LiveTopic? = (builtInFolder(id)?.query as? BuiltInQuery.LiveTv)?.topic
