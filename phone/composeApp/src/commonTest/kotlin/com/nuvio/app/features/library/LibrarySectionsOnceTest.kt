package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class LibrarySectionsOnceTest {
    private fun section(type: String, vararg ids: String) =
        LibrarySection(type, type, ids.map { LibraryItem(id = it, type = "movie", name = it, savedAtEpochMs = 0) })

    @Test
    fun a_list_that_is_named_twice_is_one_row_with_the_titles_of_both() {
        val once = listOf(section("a", "1", "2"), section("b", "9"), section("a", "2", "3")).onePerType()
        assertEquals(listOf("a", "b"), once.map { it.type })
        assertEquals(listOf("1", "2", "3"), once.first().items.map { it.id })
    }

    @Test
    fun lists_that_differ_are_left_alone() {
        val lists = listOf(section("a", "1"), section("b", "1"))
        assertSame(lists, lists.onePerType())
    }
}
