package com.nuvio.app.features.player.skip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerNextEpisodeRulesTest {
    private fun outro(startSec: Double, endSec: Double) =
        SkipInterval(startTime = startSec, endTime = endSec, type = "outro", provider = "introdb")

    @Test
    fun postCreditsSkipStartsAtTheOutroFollowedByAnExplicitScene() {
        val intervals = listOf(
            outro(startSec = 2_400.0, endSec = 2_520.0),
            SkipInterval(startTime = 2_525.0, endTime = 2_580.0, type = "post-credits", provider = "introdb"),
        )
        assertEquals(2_400_000L, PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun postCreditsSkipStartsAtTheOutroFollowedByALongTail() {
        val intervals = listOf(outro(startSec = 2_400.0, endSec = 2_520.0))
        assertEquals(2_400_000L, PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun noPostCreditsSkipWhenTheOutroEndsAtTheFileEnd() {
        val intervals = listOf(outro(startSec = 2_400.0, endSec = 2_598.0))
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun noPostCreditsSkipWithoutCreditsIntervals() {
        val intervals = listOf(
            SkipInterval(startTime = 60.0, endTime = 150.0, type = "intro", provider = "introdb"),
        )
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    private val episodeMs = 2_533_000L
    private val credits = listOf(outro(startSec = 2_400.0, endSec = 2_531.0))

    private fun showsAt(seconds: Int, intervals: List<SkipInterval>, durationMs: Long = episodeMs) =
        PlayerNextEpisodeRules.shouldShowNextEpisodeCard(seconds * 1_000L, durationMs, intervals)

    private fun rollingAt(seconds: Int, intervals: List<SkipInterval>) =
        PlayerNextEpisodeRules.areCreditsRolling(seconds * 1_000L, episodeMs, intervals)

    @Test
    fun theCardWaitsForTheCredits() {
        assertFalse(showsAt(2_399, credits))
        assertTrue(showsAt(2_400, credits))
    }

    @Test
    fun withoutAUsableMarkerThereIsNoCardBeforeTheEnd() {
        assertFalse(showsAt(2_532, emptyList()))
        // Starts after the end of this file, or in its first half.
        assertFalse(showsAt(2_427, listOf(outro(2_506.0, 2_531.0)), durationMs = 2_428_000L))
        assertFalse(showsAt(2_532, listOf(outro(60.0, 150.0))))
    }

    @Test
    fun theCardNeverCoversASceneAfterTheCredits() {
        val scene = SkipInterval(startTime = 2_480.0, endTime = 2_510.0, type = "post-credits", provider = "introdb")
        val marked = listOf(outro(2_400.0, 2_480.0), scene)
        assertFalse(showsAt(2_490, marked))
        assertTrue(showsAt(2_510, marked))
        assertFalse(showsAt(2_520, listOf(outro(2_400.0, 2_480.0))))
    }

    @Test
    fun creditsStopRollingDuringASceneThatFollowsThem() {
        val scene = SkipInterval(startTime = 2_480.0, endTime = 2_510.0, type = "post-credits", provider = "introdb")
        val marked = listOf(outro(2_400.0, 2_480.0), scene)
        assertEquals(listOf(false, true, false, true), listOf(2_399, 2_400, 2_490, 2_515).map { rollingAt(it, marked) })
        assertFalse(rollingAt(2_532, emptyList()))
    }

    @Test
    fun aBuildWithoutSettingsKnowsWhereTheCreditsAreListed() =
        assertTrue(IntroDbConfig.URL.startsWith("https://"), "without it neither Skip Intro nor the next episode is ever offered")
}
