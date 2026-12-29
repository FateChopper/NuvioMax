package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class SourceFailuresTest {
    private val hour = 60 * 60 * 1000L
    private val now = 1_800_000_000_000L

    private fun stream(name: String, url: String = "https://cdn.example/$name?token=1") =
        StreamItem(name = name, url = url, addonName = "Add-on", addonId = "addon")

    @Test
    fun aFailureCountsForSixHours() {
        val marks = SourceFailures.Marks().with("a", now)
        assertEquals(setOf("a"), marks.recent(now + 5 * hour))
        assertEquals(emptySet(), marks.recent(now + 7 * hour))
    }

    @Test
    fun aClockThatWasFarAheadKeepsNothingBack() {
        assertEquals(emptySet(), SourceFailures.Marks().with("a", now + 1000 * hour).recent(now))
    }

    @Test
    fun oldAndSurplusFailuresAreForgotten() {
        val old = SourceFailures.Marks(mapOf("old" to now - 9 * hour)).with("new", now)
        assertEquals(setOf("new"), old.failedAt.keys)
        val many = (1..300).fold(SourceFailures.Marks()) { all, i -> all.with("s$i", now + i) }
        assertEquals(200, many.failedAt.size)
        assertEquals("s300", many.failedAt.keys.last())
    }

    @Test
    fun playingAfterAllForgetsTheFailure() {
        assertEquals(emptySet(), SourceFailures.Marks().with("a", now).without("a").recent(now))
    }

    @Test
    fun failedSourcesGoLastAndNothingIsHidden() {
        val streams = listOf("a", "b", "c", "d").map(::stream)
        val failed = setOf(streamFingerprint(streams[0]), streamFingerprint(stream("c", url = "https://cdn.example/c?token=2")))
        val order = SourceFailures.last(streams) { streamFingerprint(it) in failed }
        assertEquals(listOf("b", "d", "a", "c"), order.map { it.name })
        assertSame(streams, SourceFailures.last(streams, SourceFailures.NoneFailed))
        assertSame(streams, SourceFailures.last(streams) { true })
    }
}
