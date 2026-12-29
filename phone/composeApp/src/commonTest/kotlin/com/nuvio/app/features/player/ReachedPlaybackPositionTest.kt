package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class ReachedPlaybackPositionTest {
    private val position = ReachedPlaybackPosition().apply { onLoad(0L) }

    private fun at(positionMs: Long, loading: Boolean = false, ended: Boolean = false) = PlayerPlaybackSnapshot(
        isLoading = loading, isPlaying = !loading && !ended, isEnded = ended, positionMs = positionMs, durationMs = 7_200_000L,
    )

    private fun saved(snapshot: PlayerPlaybackSnapshot, brokeOff: Boolean = false): Long {
        position.observe(snapshot)
        return position.reached(snapshot, brokeOff).positionMs
    }

    @Test
    fun aSeekTargetIsNotSavedBeforeItShows() {
        assertEquals(600_000L, saved(at(600_000L)))
        position.onSeek(6_900_000L)
        assertEquals(600_000L, saved(at(6_900_000L, loading = true)))
        assertEquals(6_900_100L, saved(at(6_900_100L)))
    }

    @Test
    fun aSeekBackIsSavedAtOnce() {
        saved(at(600_000L))
        position.onSeek(60_000L)
        assertEquals(60_000L, saved(at(60_000L, loading = true)))
    }

    @Test
    fun aStreamThatDiesAfterASeekIsSavedWhereItPlayed() {
        saved(at(600_000L))
        position.onSeek(6_900_000L)
        position.observe(at(7_200_000L, ended = true))
        assertEquals(600_000L, saved(at(6_900_000L, ended = true), brokeOff = true))
    }

    @Test
    fun theResumePositionIsKeptWhileTheStreamOpens() {
        position.onLoad(351_000L)
        assertEquals(351_000L, saved(at(0L, loading = true)))
    }

    @Test
    fun theRealEndIsSavedAsTheEnd() {
        saved(at(7_199_000L))
        assertEquals(7_200_000L, saved(at(7_200_000L, ended = true)))
    }
}
