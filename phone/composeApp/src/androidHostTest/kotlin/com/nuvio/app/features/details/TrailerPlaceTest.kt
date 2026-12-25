package com.nuvio.app.features.details

import com.nuvio.app.features.details.components.TrailerPlace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrailerPlaceTest {
    @Test
    fun theSameTrailerGoesOnAfterUnfolding() {
        TrailerPlace.keep("a", 12_000, now = 1_000)
        assertEquals(12_000, TrailerPlace.of("a", now = 2_000))
    }

    @Test
    fun anotherTrailerOrALaterVisitStartsOver() {
        TrailerPlace.keep("a", 12_000, now = 1_000)
        assertNull(TrailerPlace.of("b", now = 2_000))
        assertNull(TrailerPlace.of("a", now = 60_000))
    }

    @Test
    fun aTrailerThatEndedIsNotKept() {
        TrailerPlace.keep("a", null, now = 1_000)
        assertNull(TrailerPlace.of("a", now = 1_000))
    }
}
