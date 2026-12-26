package com.nuvio.app.foldable.home

import com.nuvio.app.core.ui.SampledPixels
import com.nuvio.app.features.themestore.DriftZoom
import com.nuvio.app.features.themestore.SkinLive
import com.nuvio.app.features.themestore.driftX
import com.nuvio.app.features.themestore.driftY
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class ArtDepthTest {
    /** A bright figure right of the middle, in front of a dark sky. */
    private val art = SampledPixels(IntArray(96 * 54) { if (it % 96 in 54..68 && it / 96 > 18) 0xFFDCBEA0.toInt() else 0xFF141828.toInt() }, 96, 54)

    @Test
    fun aFigureIsNearerThanTheSkyAndNothingIsTorn() {
        val depth = artDepth(art)
        fun near(x: Float, y: Float) = depth.pixels[(y * depth.height).toInt() * depth.width + (x * depth.width).toInt()] and 255
        assertTrue(near(0.63f, 0.6f) > near(0.1f, 0.1f) + 50)
        for (at in depth.pixels.indices) if (at % depth.width != depth.width - 1) {
            assertTrue(abs((depth.pixels[at] and 255) - (depth.pixels[at + 1] and 255)) < 40)
        }
    }

    @Test
    fun aPictureIsNeverStillAndShowsNoEdge() {
        val live = SkinLive().apply { onGravity(0f, 0f); onGravity(9f, 9f) }
        repeat(1200) {
            val (x, y) = driftX(live) to driftY(live)
            assertTrue(maxOf(abs(x), abs(y)) < (DriftZoom - 0.02f - 1f) / 2, "$x $y")
            live.step(0.5f)
        }
    }
}
