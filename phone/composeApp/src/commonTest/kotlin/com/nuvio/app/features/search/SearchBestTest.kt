package com.nuvio.app.features.search

import com.nuvio.app.features.browse.BrowseHit
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SearchBestTest {
    private fun title(id: String, name: String) = MetaPreview(id = id, type = "movie", name = name)

    @Test
    fun `the first title is the best match when its name begins with the words`() {
        val dune = title("1", "Dune: Part Two")
        val hits = listOf(BrowseHit.Title(dune), BrowseHit.Title(title("2", "Jodorowsky's Dune")))

        assertEquals(dune, bestMatch("dune", hits))
        assertEquals(dune, bestMatch("Dune part", hits))
        assertNull(bestMatch("sandworms", hits))
        assertNull(bestMatch("", hits))
        assertNull(bestMatch("dune", emptyList()))
    }

    @Test
    fun `an article in front of the name does not matter`() {
        val matrix = title("1", "The Matrix")
        assertEquals(matrix, bestMatch("matrix", listOf(BrowseHit.Title(matrix))))
    }

    @Test
    fun `popular titles stand on the shelf of the catalog that brought them`() {
        fun catalog(key: String) = DiscoverCatalogOption(key = key, addonName = "Addon", manifestUrl = "", type = "movie", catalogId = key, catalogName = "Catalog $key")
        val items = listOf(title("1", "One"), title("2", "Two"), title("3", "Three"))
        val state = DiscoverUiState(
            catalogOptions = listOf(catalog("a"), catalog("b"), catalog("empty")),
            items = items,
            catalogOf = mapOf(items[0].titleKey() to "b", items[1].titleKey() to "a", items[2].titleKey() to "b"),
        )

        val chosen = mutableListOf<String>()
        val shelves = popularShelves(state, { it.catalogName }, { chosen += it })
        shelves[1].onViewAll?.invoke()
        assertEquals(listOf("b"), chosen)
        assertEquals(listOf("Catalog a", "Catalog b"), shelves.map { it.title })
        assertEquals(listOf("One", "Three"), shelves[1].hits.map { (it as BrowseHit.Title).item.name })
    }
}
