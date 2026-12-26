package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LastPlayedStreamsTest {
    @Test
    fun onlyTheLatestTitlesAreKept() {
        val marks = (1..600).fold(LastPlayedStreams.Marks()) { all, title -> all.with("t$title", "s") }
        assertEquals(500, marks.sources.size)
        assertFalse("t100" in marks.sources)
        assertTrue("t600" in marks.sources)
    }

    @Test
    fun playingATitleAgainKeepsItLongest() {
        val marks = LastPlayedStreams.Marks(linkedMapOf("a" to "1", "b" to "2")).with("a", "3")
        assertEquals(listOf("b" to "2", "a" to "3"), marks.sources.toList())
    }
}
