package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BuiltInBarsTest {
    private val width = BuiltInBars.SampleWidth
    private val height = BuiltInBars.SampleHeight
    private val cover = 2.226f
    private val picture = 16f / 9f
    private val scope = 23f / 180f

    private fun copy(above: Int, below: Int, scene: Int = 0xFF808080.toInt()) = IntArray(width * height) {
        val row = it / width
        if (row < above || row >= height - below) 0xFF000000.toInt() else scene
    }

    private fun measure(pixels: IntArray) = BuiltInBars.measure(pixels, width, height)

    private fun bars(vararg samples: Float?) = BuiltInBars().apply { samples.forEach(::onSample) }

    @Test
    fun `measures bars and tells them from dark scenes`() {
        assertEquals(scope, measure(copy(23, 23)))
        assertEquals(0f, measure(copy(0, 0)))
        assertEquals(0f, measure(copy(40, 10)))
        assertNull(measure(copy(0, 0, scene = 0xFF050505.toInt())))
    }

    @Test
    fun `a wide film fills a wide screen once it is sure`() {
        assertFalse(bars(scope, scope, scope).fill(cover, picture))
        assertTrue(bars(scope, null, scope, scope, scope).fill(cover, picture))
        // Also the longest phones, where the film is as wide as the screen.
        assertTrue(bars(scope, scope, scope, scope).fill(2.4f, picture))
    }

    @Test
    fun `nothing of the film is cut`() {
        val lower = 10f / 180f
        assertFalse(bars(lower, lower, lower, lower).fill(cover, picture))
        assertFalse(bars(0f, 0f, 0f, 0f).fill(cover, picture))
    }

    @Test
    fun `a screen that is not wider than the picture stays as it is`() {
        val sure = bars(scope, scope, scope, scope)
        assertFalse(sure.fill(1.08f, picture))
        assertFalse(sure.fill(picture, picture))
    }

    @Test
    fun `a film that changes its shape goes back for good`() {
        val bars = bars(scope, scope, scope, scope, 0f)
        assertFalse(bars.fill(cover, picture))
        repeat(8) { bars.onSample(scope) }
        assertFalse(bars.fill(cover, picture))
    }

    @Test
    fun `bars that come after the opening still count`() {
        assertTrue(bars(0f, 0f, 0f, 0f, scope, scope, scope, scope).fill(cover, picture))
    }
}
