package com.nuvio.app.foldable.home

import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomePreviewTest {
    @Test
    fun oneTitleEndingLeavesTheNextOnePlaying() {
        val turn = HomePreviewTurn()
        turn.begin("movie:1")
        turn.begin("movie:2")
        turn.end("movie:1")
        assertEquals("movie:2", turn.playing)
        turn.end("movie:2")
        assertNull(turn.playing)
    }

    @Test
    fun aTitleWithoutATrailerIsNotLookedUpAgain() {
        val turn = HomePreviewTurn()
        turn.begin("movie:1")
        turn.hasNone("movie:1")
        assertNull(turn.playing)
        assertFalse(turn.worthTrying("movie:1"))
        assertTrue(turn.worthTrying("movie:2"))
    }

    @Test
    fun aBannerScrolledHalfAwayIsNotInView() {
        val banner = Size(1000f, 800f)
        assertEquals(1f, shareInView(banner, banner))
        assertEquals(0.5f, shareInView(banner, Size(1000f, 400f)))
        assertEquals(0f, shareInView(banner, Size.Zero))
        assertEquals(0f, shareInView(Size.Zero, Size.Zero))
    }
}
