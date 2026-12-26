package com.nuvio.app.foldable.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FoldTentTest {
    @Test
    fun aHalfOpenHingeStandsAsATent() {
        assertTrue(standsAsTent(stands = false, degrees = 60f))
        assertFalse(standsAsTent(stands = false, degrees = 0f))
        assertFalse(standsAsTent(stands = false, degrees = 180f))
        assertFalse(standsAsTent(stands = false, degrees = Float.NaN))
    }

    @Test
    fun aTentNearTheLimitDoesNotFlicker() {
        assertFalse(standsAsTent(stands = false, degrees = 20f))
        assertTrue(standsAsTent(stands = true, degrees = 20f))
        assertFalse(standsAsTent(stands = true, degrees = 5f))
    }

    @Test
    fun theTimeLeftFollowsTheSpeed() {
        val time = TentTime(positionMs = 30 * Minute, durationMs = 90 * Minute, speed = 1.5f, now = 1_000)
        assertEquals(40, time.minutesLeft)
        assertEquals(1_000 + 40 * Minute, time.endsAt)
    }

    @Test
    fun aVideoAtItsEndHasNothingLeft() {
        assertEquals(0, TentTime(positionMs = 95 * Minute, durationMs = 90 * Minute, speed = 1f, now = 0).minutesLeft)
    }

    private companion object {
        const val Minute = 60_000L
    }
}
