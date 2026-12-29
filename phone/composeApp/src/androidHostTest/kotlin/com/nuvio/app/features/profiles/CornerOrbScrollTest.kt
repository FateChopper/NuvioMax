package com.nuvio.app.features.profiles

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import kotlin.test.Test
import kotlin.test.assertEquals

class CornerOrbScrollTest {
    private val orb = CornerOrbScroll()

    @Test
    fun `it leaves with the page and is back when the page is at its top or pulled down there`() {
        scrolled(consumed = -2_000f)
        assertEquals(1f, orb.away())
        orb.comeBack()
        assertEquals(0f, orb.away())

        scrolled(consumed = -2_000f)
        scrolled(consumed = 0f, left = 400f)
        assertEquals(0f, orb.away())
    }

    @Test
    fun `it stays away at the page's end`() {
        scrolled(consumed = -2_000f)
        scrolled(consumed = 0f, left = -400f)
        assertEquals(1f, orb.away())
    }

    private fun scrolled(consumed: Float, left: Float = 0f) =
        orb.onPostScroll(Offset(0f, consumed), Offset(0f, left), NestedScrollSource.UserInput)
}
