package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class DuplicateSafeLazyKeysTest {
    @Test
    fun `duplicate lazy keys receive stable occurrence suffixes`() {
        val result = listOf("duplicate", "other", "duplicate")
            .withDuplicateSafeLazyKeys { value -> value }

        assertEquals(listOf("duplicate#0", "other", "duplicate#1"), result.map { it.lazyKey })
    }

    @Test
    fun `provider IDs that look like generated keys remain unique and stable`() {
        val keys = listOf("movie:x", "movie:x#1", "movie:x", "movie:x#0", "movie:x#3")
            .withDuplicateSafeLazyKeys { it }
            .map { it.lazyKey }

        assertEquals(listOf("movie:x#2", "movie:x#1", "movie:x#4", "movie:x#0", "movie:x#3"), keys)
    }

    @Test
    fun `different key types can share a string representation`() {
        val values = listOf<Any>(7, "7", 7, "7", "7#0", 8)
        val result = values.withDuplicateSafeLazyKeys { it }

        assertEquals(values, result.map { it.value })
        assertEquals(values.size, result.map { it.lazyKey }.distinct().size)
        assertEquals(8, result.last().lazyKey)
    }
}
