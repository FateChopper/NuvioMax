package com.nuvio.app.features.home

import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionFolder
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.builtin.BuiltInCatalog
import com.nuvio.app.features.home.personal.ChartSlot
import com.nuvio.app.features.home.personal.PersonalSlot
import com.nuvio.app.features.home.personal.personalListKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HomeOrderTest {
    private fun builtIn(id: String) = "collection_nuvio-builtin-$id"

    @Test
    fun `every row of the app has a place of its own`() {
        val rows = PersonalSlot.entries.map { it.key } + ChartSlot.entries.map { it.key } +
            BuiltInCatalog.filter { it.season == null }.map { "collection_${it.id}" }
        rows.forEach { assertNotNull(homePlace(it), it) }
        assertEquals(rows.size, rows.map { homePlace(it) }.toSet().size)
    }

    @Test
    fun `a new Home has the app's order with addon catalogs below its tiles`() {
        val rows = listOf("a:movie:1", "a:movie:2", "a:movie:3", builtIn("genres"), builtIn("streaming"), PersonalSlot.Watchlist.key, builtIn("live"))
        val placed = placeOnHome(emptyList(), rows)
        assertEquals(
            listOf(PersonalSlot.Watchlist.key, builtIn("live"), "a:movie:1", "a:movie:2", builtIn("streaming"), "a:movie:3", builtIn("genres")),
            placed,
        )
        assertEquals(placed, inHomeOrder(rows))
    }

    @Test
    fun `a new row goes below its neighbour wherever that was moved`() {
        val order = listOf(builtIn("genres"), "a:movie:1", PersonalSlot.Watchlist.key, builtIn("streaming"))
        assertEquals(
            listOf(builtIn("genres"), ChartSlot.Genre.key, "a:movie:1", PersonalSlot.Watchlist.key, builtIn("season-christmas"), builtIn("streaming"), ChartSlot.Netflix.key),
            placeOnHome(order, listOf(ChartSlot.Netflix.key, ChartSlot.Genre.key, builtIn("season-christmas"))),
        )
        // What belongs on top opens the app's rows, and lists of the person close them.
        assertEquals(PersonalSlot.BecauseLatest.key, placeOnHome(order, listOf(PersonalSlot.BecauseLatest.key)).first())
        assertEquals(1, placeOnHome(order, listOf(personalListKey("x"))).indexOf(personalListKey("x")))
    }

    @Test
    fun `an earlier Home gets the new order unless its rows were moved by hand`() {
        val fresh = listOf(PersonalSlot.Watchlist.key, PersonalSlot.Trending.key, "a:movie:1", builtIn("trending"), builtIn("season-christmas"), builtIn("genres"), builtIn("best"), PersonalSlot.TopRated.key, builtIn("decades"))
        val updated = listOf("collection_mine", builtIn("trending"), builtIn("live"), builtIn("genres"), builtIn("decades"), builtIn("best"))
        listOf(fresh, updated, emptyList()).forEach { assertEquals(inHomeOrder(it), fromEarlierLayout(it)) }
        val movedTiles = listOf(builtIn("decades"), builtIn("trending"), builtIn("genres"), "a:movie:1")
        val movedTitles = listOf(PersonalSlot.TopRated.key, PersonalSlot.Watchlist.key, builtIn("trending"), builtIn("genres"))
        listOf(movedTiles, movedTitles).forEach { assertEquals(it, fromEarlierLayout(it)) }
    }

    @Test
    fun `the person's own collections and servers come after live TV`() {
        val rows = listOf(builtIn("genres"), "collection_mine", builtIn("live"), "server:1:movies", ChartSlot.NewMovies.key)
        assertEquals(listOf(builtIn("live"), "collection_mine", "server:1:movies", ChartSlot.NewMovies.key, builtIn("genres")), inHomeOrder(rows))
    }

    @Test
    fun `a collection of nothing but addon catalogs is on Home only with those`() {
        val catalog = CollectionSource(addonId = "a", type = "movie", catalogId = "1")
        val tmdb = CollectionSource(provider = "tmdb", tmdbSourceType = "DISCOVER")
        fun collection(id: String, vararg sources: CollectionSource) =
            Collection(id, id, folders = listOf(CollectionFolder("f", "F", sources = sources.toList())))
        val all = listOf(collection("addons", catalog), collection("mixed", catalog, tmdb), collection("nuvio-builtin-genres", catalog), collection("empty"))
        assertEquals(listOf("mixed", "nuvio-builtin-genres", "empty"), all.onHome(addonCatalogs = false).map { it.id })
        assertTrue(all.onHome(addonCatalogs = true) == all)
    }
}
