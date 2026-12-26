package com.nuvio.app.features.home

import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.library.LibrarySortOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeSnapshotTest {
    private val owner = HomeSnapshotOwner("user|profile", 2)
    private val film = MetaPreview(
        id = "tt1",
        type = "movie",
        name = "Film",
        poster = "https://img/p.jpg",
        posterShape = PosterShape.Landscape,
        genres = listOf("Drama"),
        runtime = "2h",
        language = "en",
        externalRatings = listOf(MetaExternalRating("imdb", 8.1, isCertified = true)),
    )

    private fun row(cacheKey: String, target: CatalogTarget, key: String = cacheKey) =
        HomeSnapshotRow(cacheKey, HomeCatalogSection(key, "Title $key", "Sub", "Addon", target, listOf(film), 40, true))

    private val addonRow = row("a", CatalogTarget.Addon("https://a/manifest.json", "movie", "top", "Drama", true))
    private val serverRow = row("s", CatalogTarget.Server("home", "films", "movie"))
    private val personalRow = row("p", CatalogTarget.Personal("p", "movie"))

    @Test
    fun aSavedHomeComesBackUnchanged() {
        val home = HomeSnapshot(listOf(addonRow, serverRow, personalRow), listOf(film))
        assertEquals(home, decodeHomeSnapshot(encodeHomeSnapshot(home, owner), owner))
    }

    @Test
    fun aHomeOfAnotherAccountOrABrokenFileIsIgnored() {
        val text = encodeHomeSnapshot(HomeSnapshot(listOf(addonRow), emptyList()), owner)
        assertNull(decodeHomeSnapshot(text, owner.copy(account = "other|profile")))
        assertNull(decodeHomeSnapshot(text.dropLast(5), owner))
    }

    @Test
    fun rowsThatOnlyExistOnTheDeviceAreNotSaved() {
        val library = row("l", CatalogTarget.Library("movie", "films", LibrarySortOption.DEFAULT))
        val home = decodeHomeSnapshot(encodeHomeSnapshot(HomeSnapshot(listOf(library, addonRow), emptyList()), owner), owner)
        assertEquals(listOf("a"), home?.rows?.map { it.cacheKey })
    }

    @Test
    fun aRowWaitsOnlyWhileItsAddonIsPending() {
        val home = RestoredHome(HomeSnapshot(listOf(addonRow, serverRow), emptyList()))
        assertEquals(listOf("a", "s"), home.waitingRows(emptySet(), null).map { it.cacheKey })
        assertEquals(listOf("a"), home.waitingRows(emptySet(), setOf("https://a/manifest.json")).map { it.cacheKey })
        assertEquals(emptyList(), home.waitingRows(setOf("a"), setOf("https://a/manifest.json")))
        assertEquals(emptyList(), home.waitingRows(emptySet(), emptySet()))
    }

    @Test
    fun waitingRowsTakeTheirUsualPlaces() {
        fun item(key: String, order: Int) = HomeCatalogSettingsItem(key, key, "Addon", order = order)
        val known = listOf(item("a", 0), item("c", 2))
        assertEquals(listOf("a", "b", "c"), known.withWaitingRows(listOf(item("c", 2), item("b", 1))).map { it.key })
        assertEquals(known, known.withWaitingRows(emptyList()))
    }
}
