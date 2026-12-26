package com.nuvio.app.features.themestore

import android.app.Application
import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.media.ImageReader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The moving backgrounds as the graphics chip draws them. Every dark palette of every theme is looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class SkinWallpaperTest {
    private val size = Size(378f, 407f)

    private val nuvio = "nuvio" to (SkinScene.Ribbons to SkinSceneColors(Color(0xFF0D0D0D), Color(0xFF0D0D0D), Color(0xFFF5F5F5), Color(0xFFE0E0E0)))

    private val scenes = listOf(nuvio) + Skins.all.flatMap { skin ->
        skin.palettes.filter { !it.light }.map { palette ->
            "${skin.id}-${palette.name}" to ((skin.scene ?: SkinScene.Ribbons) to SkinSceneColors(palette.background, palette.backgroundEnd, palette.accent, palette.accentAlt, skin.lights.orEmpty()))
        }
    }

    private fun picture(scene: SkinScene, colors: SkinSceneColors, seconds: Float, touch: Boolean = false): Bitmap {
        val live = SkinLive().apply { step(seconds) }
        if (touch) {
            live.touch(Offset(size.width / 2, size.height / 2))
            live.step(0.15f)
        }
        val density = Density(0.866f)
        val painter = SkinScenePainter(scene, colors, size, density)
        return drawnByHardware { canvas ->
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(canvas), size) { with(painter) { draw(live, null) } }
        }
    }

    /** A shader cannot be drawn into a bitmap directly. */
    private fun drawnByHardware(draw: (android.graphics.Canvas) -> Unit): Bitmap {
        val (width, height) = size.width.toInt() to size.height.toInt()
        val node = RenderNode("wallpaper").apply { setPosition(0, 0, width, height) }
        draw(node.beginRecording())
        node.endRecording()
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1)
        val renderer = HardwareRenderer().apply {
            setSurface(reader.surface)
            setContentRoot(node)
        }
        try {
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            val plane = reader.acquireNextImage().planes[0]
            val whole = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, height, Bitmap.Config.ARGB_8888)
            whole.copyPixelsFromBuffer(plane.buffer)
            return Bitmap.createBitmap(whole, 0, 0, width, height)
        } finally {
            renderer.destroy()
            reader.close()
        }
    }

    private fun Bitmap.all() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    @Test
    fun everySceneIsDrawnByTheGraphicsChip() = SkinScene.entries.forEach { assertNotNull(wallpaperBrush(it, nuvio.second.second), "$it") }

    @Test
    @Config(sdk = [33])
    fun alsoOnTheFirstAndroidWithShaders() = everySceneIsDrawnByTheGraphicsChip()

    @Test
    @Config(sdk = [32])
    fun olderDevicesKeepTheOutlines() = scenes.forEach { (name, it) ->
        assertNull(wallpaperBrush(it.first, it.second))
        assertTrue(picture(it.first, it.second, 3f).all().distinct().size > 8, name)
    }

    @Test
    fun whiteWordsCanBeReadOnAllOfThem() {
        val hard = scenes.flatMap { (name, it) -> listOf(1f, 27f, 64f).mapNotNull { seconds ->
            val bitmap = picture(it.first, it.second, seconds)
            File("build/wallpapers").mkdirs()
            File("build/wallpapers/$name-${seconds.toInt()}.png").outputStream().use { file -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, file) }
            val light = bitmap.all().map { pixel -> Color(pixel).luminance() }.sorted()
            // The sun, a star or the edge of a drop may be brighter.
            val contrast = 1.05f / (light[(light.size * 0.97f).toInt()] + 0.05f)
            "$name after $seconds s: $contrast".takeIf { contrast < 4.5f }
        } }
        assertTrue(hard.isEmpty(), hard.joinToString())
    }

    /** What the user sees as moving: a good part of the page is different after a second. */
    @Test
    fun allOfThemAreSeenToMove() = scenes.forEach { (name, it) ->
        val before = picture(it.first, it.second, 20f).all()
        val after = picture(it.first, it.second, 21f).all()
        val changed = before.indices.count { index -> listOf(0, 8, 16).any { abs((before[index] shr it and 255) - (after[index] shr it and 255)) >= 3 } }
        assertTrue(changed > before.size / 20, "$name: $changed of ${before.size}")
    }

    @Test
    fun aTouchSendsAWaveThroughThem() = scenes.forEach { (name, it) ->
        val calm = picture(it.first, it.second, 20.15f).all()
        val touched = picture(it.first, it.second, 20f, touch = true).all()
        assertTrue(calm.indices.count { index -> calm[index] != touched[index] } > calm.size / 50, name)
    }
}
