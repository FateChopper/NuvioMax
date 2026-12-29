package com.nuvio.app.features.home

import com.nuvio.app.features.collection.builtin.BuiltInIdPrefix
import com.nuvio.app.features.collection.builtin.LiveCollectionId
import com.nuvio.app.features.collection.builtin.TrendingCollectionId
import com.nuvio.app.features.collection.builtin.isBuiltInCollectionId
import com.nuvio.app.features.collection.builtin.isSeasonalCollectionId
import com.nuvio.app.features.home.personal.ChartSlot
import com.nuvio.app.features.home.personal.PersonalSlot
import com.nuvio.app.features.home.personal.isPersonalKey
import com.nuvio.app.features.servers.ServerCatalog

/** Goes up when Home gets another order, which every profile then gets once, unless its rows were moved by hand. */
internal const val HomeLayout = 1

private const val CollectionKeyPrefix = "collection_"
private const val Season = "season"

/** What the person put on Home: the libraries of their own servers and their own collections. */
private const val Theirs = "theirs"

private fun tiles(id: String) = "$CollectionKeyPrefix$BuiltInIdPrefix$id"

/**
 * The app's own rows from the top down: what is made for the person, what is on now, what is new, where to stream it,
 * what kind it is, and who made it. Rows of titles and rows of tiles take turns. The same as on TV and computers.
 */
private val HomeOrder: List<String> = listOf(
    PersonalSlot.BecauseLatest.key,
    PersonalSlot.Watchlist.key,
    "$CollectionKeyPrefix$LiveCollectionId",
    Theirs,
    PersonalSlot.Trending.key,
    ChartSlot.NewMovies.key,
    "$CollectionKeyPrefix$TrendingCollectionId",
    Season,
    PersonalSlot.FavoriteGenre.key,
    ChartSlot.NewSeries.key,
    tiles("streaming"),
    ChartSlot.Netflix.key,
    ChartSlot.PrimeVideo.key,
    tiles("genres"),
    ChartSlot.Genre.key,
    ChartSlot.DisneyPlus.key,
    ChartSlot.Hbo.key,
    tiles("moods"),
    PersonalSlot.Country.key,
    ChartSlot.PopularMovies.key,
    ChartSlot.PopularSeries.key,
    tiles("best"),
    PersonalSlot.TopRated.key,
    ChartSlot.BestOfYear.key,
    PersonalSlot.BecauseRecent.key,
    tiles("stories"),
    ChartSlot.Story.key,
    ChartSlot.SecondGenre.key,
    tiles("franchises"),
    ChartSlot.AppleTv.key,
    ChartSlot.Hulu.key,
    tiles("family"),
    ChartSlot.Family.key,
    tiles("page"),
    PersonalSlot.OtherGenre.key,
    tiles("decades"),
    ChartSlot.Decade.key,
    tiles("world"),
    ChartSlot.World.key,
    tiles("anime"),
    ChartSlot.Anime.key,
    tiles("sport"),
    ChartSlot.HiddenGems.key,
    tiles("studios"),
    ChartSlot.Studio.key,
    tiles("stars"),
    ChartSlot.Star.key,
    ChartSlot.ThirdGenre.key,
    tiles("directors"),
    ChartSlot.Director.key,
    tiles("real"),
    ChartSlot.ComingSoon.key,
    tiles("time"),
)
private val Places: Map<String, Int> = HomeOrder.withIndex().associate { (place, key) -> key to place }

/** Where the row belongs on Home. Null for an addon's own catalog, which goes between the others. */
internal fun homePlace(key: String): Int? = Places[key] ?: when {
    ServerCatalog.isServerKey(key) -> Places[Theirs]
    isPersonalKey(key) -> HomeOrder.size // the person's lists
    !key.startsWith(CollectionKeyPrefix) -> null
    isSeasonalCollectionId(key.removePrefix(CollectionKeyPrefix)) -> Places[Season]
    isBuiltInCollectionId(key.removePrefix(CollectionKeyPrefix)) -> HomeOrder.size
    else -> Places[Theirs]
}

/** Every row in the app's order. Addons' own catalogs, which [order] has too, go below the rows of tiles. */
internal fun inHomeOrder(order: List<String>): List<String> {
    val (own, addons) = order.partition { homePlace(it) != null }
    return own.sortedBy { homePlace(it) }.withCatalogs(addons)
}

/** The rows of tiles as they stood in the versions before [HomeLayout] 1: as a new profile had them, and one that had the first six before. */
private val EarlierTiles = listOf(
    listOf("genres", "moods", "best", "stories", "decades", "time", "studios", "stars", "anime", "franchises", "directors", "world"),
    listOf("genres", "moods", "decades", "studios", "franchises", "best", "stories", "time", "stars", "anime", "directors", "world"),
).map { ids -> listOf("$CollectionKeyPrefix$TrendingCollectionId") + ids.map(::tiles) }

/** The app's rows of titles as they stood then. */
private val EarlierTitles = listOf(
    PersonalSlot.BecauseLatest, PersonalSlot.Watchlist, PersonalSlot.FavoriteGenre, PersonalSlot.Trending, PersonalSlot.BecauseRecent,
    PersonalSlot.Country, PersonalSlot.TopRated, PersonalSlot.OtherGenre,
).map { it.key }

/**
 * An [order] from before [HomeLayout] 1 in the app's new order. One that somebody arranged stays: that shows in the app's
 * own rows no longer following each other as they did, which is all that was saved about it.
 */
internal fun fromEarlierLayout(order: List<String>): List<String> {
    fun List<String>.isKept() = order.filter { it in this } == filter { it in order }
    val untouched = EarlierTiles.any { it.isKept() } && EarlierTitles.isKept()
    return if (untouched) inHomeOrder(order) else order
}

private const val CatalogsBetween = 2

/** These rows with [catalogs] between them, two below each row of tiles. */
private fun List<String>.withCatalogs(catalogs: List<String>): List<String> {
    val rest = catalogs.iterator()
    return buildList {
        this@withCatalogs.forEach { key ->
            add(key)
            if (isBuiltInCollectionId(key.removePrefix(CollectionKeyPrefix))) repeat(CatalogsBetween) { if (rest.hasNext()) add(rest.next()) }
        }
        rest.forEach { add(it) }
    }
}

/**
 * Home's row [order] with the rows in [new] put in where they belong: right below the closest row that belongs above
 * them, wherever that was moved to. Every other row keeps its place, so a Home that someone arranged stays that way.
 */
internal fun placeOnHome(order: List<String>, new: List<String>): List<String> {
    val before = order - new.toSet()
    if (before.none { homePlace(it) != null }) return inHomeOrder(before + new)
    val (own, catalogs) = new.partition { homePlace(it) != null }
    val placed = own.sortedBy { homePlace(it) }.fold(before) { rows, key ->
        val place = homePlace(key)!!
        val closest = rows.mapNotNull(::homePlace).filter { it <= place }.maxOrNull()
        val at = if (closest != null) rows.indexOfLast { homePlace(it) == closest } + 1 else rows.indexOfFirst { homePlace(it) != null }
        rows.take(at) + key + rows.drop(at)
    }
    return if (before.any { homePlace(it) == null }) placed + catalogs else placed.withCatalogs(catalogs)
}
