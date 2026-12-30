package com.nuvio.app.features.search

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchHistoryRepositoryTest {
    @Test
    fun `applySearchHistoryEntry moves existing query to front`() {
        val updated = applySearchHistoryEntry(
            current = listOf("batman", "dune", "silo"),
            query = "dune",
            limit = 10,
        )

        assertEquals(listOf("dune", "batman", "silo"), updated)
    }

    @Test
    fun `applySearchHistoryEntry respects max size`() {
        val updated = applySearchHistoryEntry(
            current = listOf("a", "b", "c"),
            query = "d",
            limit = 3,
        )

        assertEquals(listOf("d", "a", "b"), updated)
    }

    @Test
    fun `the beginnings of a word that was typed slowly give way to it`() {
        val typed = listOf("or", "orch", "Orchard").fold(listOf("batman", "o brother")) { list, query -> applySearchHistoryEntry(list, query, limit = 10) }

        assertEquals(listOf("Orchard", "batman", "o brother"), typed)
    }

    @Test
    fun `an older search stays when a longer one follows others`() {
        assertEquals(listOf("dune part two", "silo", "dune"), applySearchHistoryEntry(listOf("silo", "dune"), "dune part two", limit = 10))
    }
}
