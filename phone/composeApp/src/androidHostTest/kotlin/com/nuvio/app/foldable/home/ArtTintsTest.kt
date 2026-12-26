package com.nuvio.app.foldable.home

import com.nuvio.app.core.ui.SampledPixels
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtTintsTest {
    private fun art(vararg parts: Pair<Int, Int>) = parts.flatMap { (pixel, count) -> List(count) { pixel } }.let { SampledPixels(it.toIntArray(), it.size, 1) }

    @Test
    fun greyArtLeavesTheThemeAlone() {
        assertNull(artTints(art(0xFF101010.toInt() to 50, 0xFFE8E6E4.toInt() to 50)))
    }

    @Test
    fun theStrongestColourLeadsAndAnotherFollows() {
        val tints = assertNotNull(artTints(art(0xFF082050.toInt() to 60, 0xFFC04010.toInt() to 25, 0xFF202020.toInt() to 15)))
        val warm = listOf(tints.accent, tints.other).single { it.red > it.blue }
        val cold = listOf(tints.accent, tints.other).single { it.blue > it.red }
        assertTrue(warm.red > 0.9f && cold.blue > 0.9f, "$tints")
    }

    @Test
    fun oneColourGetsALighterCompanion() {
        val tints = assertNotNull(artTints(art(0xFF0A5020.toInt() to 100)))
        assertTrue(tints.other.red > tints.accent.red && tints.other.green >= tints.accent.green, "$tints")
    }
}
