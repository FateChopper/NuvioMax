package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SteadyTest {
    /** Plays a channel in steps of a tenth of a second. [arrives] says how much of it comes in the step at a time. */
    private fun play(seconds: Int, start: Long, arrives: (Long) -> Long): Pair<Int, Long> {
        val steady = Steady()
        var ahead = start.toDouble()
        var waiting = false
        var stops = 0
        for (at in 0 until seconds * 1000L step 100) {
            ahead += arrives(at)
            val advice = steady.look(ahead.toLong(), waiting, at)
            if (waiting && ahead >= 2_000) {
                waiting = false
            } else if (!waiting && ahead < 100) {
                waiting = true
                stops++
            }
            if (!waiting) ahead -= 100 * advice.speed
        }
        return stops to ahead.toLong()
    }

    @Test
    fun growsAReserveOutOfAChannelThatArrivesAsFastAsItPlays() {
        val (stops, ahead) = play(240, 500) { 100 }
        assertEquals(0, stops)
        assertTrue(ahead > 4_500, "$ahead")
    }

    @Test
    fun aHiccupThatWouldStopItPassesUnseenLater() {
        val hiccup = { at: Long ->
            when (at) {
                in 120_000 until 123_000 -> 0L
                123_000L -> 3_100L
                else -> 100L
            }
        }
        assertEquals(0, play(200, 500, hiccup).first)
    }

    @Test
    fun keepsItsSpeedBetweenTheTwo() {
        val steady = Steady()
        val speeds = listOf(1_000L, 3_000, 5_000, 2_600, 2_400).map { steady.look(it, false, 0).speed }
        assertEquals(listOf(Steady.SLOWEST, Steady.SLOW, Steady.NORMAL, Steady.NORMAL, Steady.SLOW), speeds)
    }

    @Test
    fun asksForANewConnectionOnceNothingComesForLong() {
        val steady = Steady()
        assertEquals(listOf(false, false, true, false), listOf(10_000L, 15_000, 23_000, 24_000).map { steady.look(0, true, it).again })
        // A pause is no hiccup.
        steady.rest()
        assertFalse(steady.look(0, true, 60_000).again)
    }

    @Test
    fun showsTheViewersOwnSpeed() {
        val steady = Steady().apply { told = Steady.SLOW }
        assertEquals(listOf(1f, 1f, 1.5f), listOf(Steady.SLOW, 1f, 1.5f).map(steady::shown))
    }

    @Test
    fun givesUpAChannelThatBreaksOffAgainAndAgain() {
        val reconnects = ChannelReconnects()
        assertEquals(listOf<Long?>(0, 1_000, 2_000, 3_000, 4_000), List(5) { reconnects.next() })
        // However long that took: a dead server is asked again only every 12 seconds.
        reconnects.look(plays = false, now = 90_000)
        assertNull(reconnects.next())
        // A picture for a moment is no channel that came back.
        for (now in 100_000L..105_000L step 500) reconnects.look(plays = true, now)
        reconnects.look(plays = false, now = 105_500)
        reconnects.look(plays = true, now = 111_000)
        assertNull(reconnects.next())
        for (now in 120_000L..130_000L step 500) reconnects.look(plays = true, now)
        assertEquals(0, reconnects.next())
    }
}
