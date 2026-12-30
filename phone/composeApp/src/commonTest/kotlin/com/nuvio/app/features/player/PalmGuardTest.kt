package com.nuvio.app.features.player

import com.nuvio.app.features.player.PalmGuard.Finger
import com.nuvio.app.features.player.PalmGuard.Kind
import com.nuvio.app.features.player.PalmGuard.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals

class PalmGuardTest {
    private val guard = PalmGuard()

    private fun touch(kind: Kind, changed: Int, at: Long, vararg fingers: Finger, edge: Float = 50f) =
        guard.onTouch(kind, changed, fingers.toList(), at, width = 1000f, edge = edge, slop = 10f)

    private val palm = Finger(0, 20f, 500f)
    private val tap = Finger(1, 500f, 500f)

    @Test
    fun aTapOnTheEdgeStillWorks() {
        assertEquals(Verdict.Unchanged, touch(Kind.Down, 0, 0, palm))
        assertEquals(Verdict.Unchanged, touch(Kind.Up, 0, 80, palm))
    }

    @Test
    fun aRestingHandLeavesTheTouchToTheOtherOne() {
        touch(Kind.Down, 0, 0, palm)
        assertEquals(Verdict.Rewritten(setOf(1), cancelFirst = true), touch(Kind.Down, 1, 1000, palm, tap))
        assertEquals(Verdict.Rewritten(setOf(1), cancelFirst = false), touch(Kind.Move, 0, 1010, palm, tap))
        assertEquals(Verdict.Rewritten(setOf(1), cancelFirst = false), touch(Kind.Up, 1, 1050, palm, tap))
        assertEquals(Verdict.Swallowed, touch(Kind.Move, 0, 1100, palm))
        // The next tap is a new touch, with nothing left to end.
        assertEquals(Verdict.Rewritten(setOf(1), cancelFirst = false), touch(Kind.Down, 1, 1200, palm, tap))
        assertEquals(Verdict.Swallowed, touch(Kind.Up, 0, 1300, palm, tap))
        assertEquals(Verdict.Unchanged, touch(Kind.Up, 1, 1400, tap))
    }

    @Test
    fun twoFingersAtOnceAreAPinch() {
        touch(Kind.Down, 0, 0, palm)
        assertEquals(Verdict.Unchanged, touch(Kind.Down, 1, 60, palm, tap))
    }

    @Test
    fun aFingerThatMovesFromTheEdgeIsASwipe() {
        touch(Kind.Down, 0, 0, palm)
        touch(Kind.Move, 0, 300, Finger(0, 90f, 500f))
        assertEquals(Verdict.Unchanged, touch(Kind.Down, 1, 1000, Finger(0, 90f, 500f), tap))
    }

    @Test
    fun awayFromTheEdgeOrSwitchedOffNothingChanges() {
        val middle = Finger(0, 400f, 500f)
        touch(Kind.Down, 0, 0, middle)
        assertEquals(Verdict.Unchanged, touch(Kind.Down, 1, 1000, middle, tap))
        touch(Kind.Cancel, 0, 1100, middle, tap)
        touch(Kind.Down, 0, 2000, palm, edge = 0f)
        assertEquals(Verdict.Unchanged, touch(Kind.Down, 1, 3000, palm, tap, edge = 0f))
    }
}
