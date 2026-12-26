package com.nuvio.app.features.themestore

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WallpaperPartsTest {
    private val window = Size(1000f, 2000f)

    private fun parts(scene: SkinScene) = WallpaperParts(scene, Color.Red, Color.Blue)

    /** What a scene hands to its shader must be as long as the shader says. */
    @Test
    fun theyFillWhatTheShaderAsksFor() = SkinScene.entries.forEach { scene ->
        val parts = parts(scene)
        listOf("parts" to parts.places, "tints" to parts.tints, "forms" to parts.forms).forEach { (name, numbers) ->
            val asked = Regex("""uniform float(\d) $name\[(\d+)];""").find(scene.shader)
            if (asked == null) assertNull(numbers, "$scene $name")
            else assertEquals(asked.groupValues[1].toInt() * asked.groupValues[2].toInt(), numbers?.size, "$scene $name")
        }
    }

    @Test
    fun discsStayOnThePageForHours() {
        val discs = parts(SkinScene.Discs)
        for (time in listOf(0f, 1f, 700f, 20_000f)) {
            discs.move(window, 2f, time, 0f, 0f)
            discs.places!!.toList().chunked(4).forEach { (x, y, size, edge) ->
                assertTrue(x in -size..window.width + size, "$x")
                assertTrue(y in -1.3f * size..window.height + 1.3f * size, "$y")
                assertTrue(edge > 0f)
            }
        }
    }

    @Test
    fun beamsPointAtOneLength() {
        val beams = parts(SkinScene.Beams)
        beams.move(window, 2f, 30f, 1f, 0f)
        beams.places!!.toList().chunked(3).forEach { (_, x, y) -> assertEquals(1f, x * x + y * y, 0.001f) }
    }
}
