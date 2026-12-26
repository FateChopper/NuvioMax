package com.nuvio.app.features.themestore

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * What is the same for every pixel of a frame: where the drops, discs, cookies and beams of a scene are. Worked out here once
 * for each frame, because the graphics chip would do it again for each of its millions of pixels.
 */
internal class WallpaperParts(private val scene: SkinScene, private val accent: Color, private val other: Color) {
    /** The uniform `parts` of the scene's shader, null where it has none. */
    val places: FloatArray? = when (scene) {
        SkinScene.Orbs -> FloatArray(OrbCount * 3)
        SkinScene.Discs -> FloatArray(DiscCount * 4)
        SkinScene.Shapes -> FloatArray(CookieBumps.size * 4)
        SkinScene.Beams -> FloatArray(BeamCount * 3)
        else -> null
    }

    /** The light of each disc: the uniform `tints`. */
    val tints: FloatArray? = if (scene == SkinScene.Discs) FloatArray(DiscCount * 3) else null

    /** The outline of each cookie: the uniform `forms`. */
    val forms: FloatArray? = if (scene == SkinScene.Shapes) FloatArray(CookieBumps.size * 3) else null

    fun move(window: Size, density: Float, time: Float, tiltX: Float, tiltY: Float) {
        val into = places ?: return
        when (scene) {
            SkinScene.Orbs -> orbs(into, window, time, tiltX, tiltY)
            SkinScene.Discs -> discs(into, tints!!, window, density, time, tiltX, tiltY)
            SkinScene.Shapes -> cookies(into, forms!!, window, density, time, tiltX, tiltY)
            SkinScene.Beams -> beams(into, window, time, tiltX)
            else -> Unit
        }
    }

    private fun orbs(into: FloatArray, window: Size, time: Float, tiltX: Float, tiltY: Float) {
        val small = window.minDimension
        for (n in 0 until OrbCount) {
            val follow = small * (0.02f + 0.012f * n)
            into[n * 3] = window.width * (0.5f + 0.47f * sin(time * (0.19f - 0.018f * n) + n * 1.7f)) + tiltX * follow
            into[n * 3 + 1] = window.height * (0.5f + 0.44f * sin(time * (0.15f + 0.012f * n) + n * 2.6f)) - tiltY * follow
            into[n * 3 + 2] = small * (0.17f + 0.025f * (n * 3 % 5))
        }
    }

    private fun discs(into: FloatArray, light: FloatArray, window: Size, density: Float, time: Float, tiltX: Float, tiltY: Float) {
        for (n in 0 until DiscCount) {
            val a = DiscSeeds[n * 2]
            val b = DiscSeeds[n * 2 + 1]
            val near = part(a * 7.31f + b)
            val size = window.minDimension * (0.035f + 0.115f * near)
            val climb = window.height + size * 2.4f
            val risen = b * climb + time * (7f + 15f * near) * density
            val y = climb - (risen - climb * floor(risen / climb)) - size * 1.2f - tiltY * size * 0.4f
            into[n * 4] = a * window.width + sin(time * (0.23f + 0.11f * b) + n) * 16f * density + tiltX * size * 0.6f
            into[n * 4 + 1] = y
            into[n * 4 + 2] = size
            into[n * 4 + 3] = (1f + 26f * near * near) * density / size
            val risenFrom = ((window.height - y + size) / (2f * size)).coerceIn(0f, 1f)
            val shown = 0.5f + (0.55f + 0.45f * sin(time * (0.4f + 0.3f * a) + n * 2f)) * risenFrom * risenFrom * (3f - 2f * risenFrom)
            light[n * 3] = (accent.red + (other.red - accent.red) * b) * shown
            light[n * 3 + 1] = (accent.green + (other.green - accent.green) * b) * shown
            light[n * 3 + 2] = (accent.blue + (other.blue - accent.blue) * b) * shown
        }
    }

    private fun cookies(into: FloatArray, form: FloatArray, window: Size, density: Float, time: Float, tiltX: Float, tiltY: Float) {
        for (n in CookieBumps.indices) {
            val size = window.minDimension * CookieSizes[n]
            into[n * 4] = CookiePlaces[n * 2] * window.width + tiltX * size * 0.16f
            into[n * 4 + 1] = CookiePlaces[n * 2 + 1] * window.height - tiltY * size * 0.16f + sin(time * (0.33f - 0.04f * n) + n * 2f) * 14f * density
            into[n * 4 + 2] = size
            // A whole turn changes nothing, and small numbers stay exact on the graphics chip.
            into[n * 4 + 3] = (time * if (n % 2 == 0) 0.085f else -0.065f) % (2 * PI).toFloat()
            form[n * 3] = CookieBumps[n]
            form[n * 3 + 1] = 0.30f / (CookieBumps[n] + 1f) + 0.035f
            form[n * 3 + 2] = 1f + 0.02f * sin(time * 0.9f + n)
        }
    }

    private fun beams(into: FloatArray, window: Size, time: Float, tiltX: Float) {
        for (n in 0 until BeamCount) {
            val lean = 0.40f * sin(time * (0.27f - 0.028f * n) + n * 2.1f) + (n - 2) * 0.12f + tiltX * 0.12f
            into[n * 3] = window.width / window.height * (0.06f + 0.22f * n)
            into[n * 3 + 1] = sin(lean)
            into[n * 3 + 2] = -cos(lean)
        }
    }

    private companion object {
        const val OrbCount = 6
        const val DiscCount = 16
        const val BeamCount = 5
        val CookieBumps = floatArrayOf(9f, 4f, 12f, 6f, 8f)
        val CookieSizes = floatArrayOf(0.36f, 0.25f, 0.34f, 0.14f, 0.12f)
        val CookiePlaces = floatArrayOf(0.92f, 0.10f, 0.04f, 0.40f, 0.86f, 0.84f, 0.44f, 0.66f, 0.34f, 0.06f)

        /** Two numbers from 0 to 1 for each disc, as good as random. */
        val DiscSeeds = FloatArray(DiscCount * 2) { index ->
            val seed = index / 2 + 3
            part((sin(seed * (if (index % 2 == 0) 127.1 else 311.7) + 0.7) * 43758.5453).let { it - floor(it) }.toFloat())
        }

        fun part(value: Float) = value - floor(value)
    }
}
