package com.nuvio.app.features.themestore

import android.app.Application
import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.media.ImageReader
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.foldable.home.ArtTints
import com.nuvio.app.foldable.home.FoldAmbientState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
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

    private fun picture(scene: SkinScene, colors: SkinSceneColors, seconds: Float, touch: Boolean = false, art: FoldAmbientState? = null): Bitmap {
        val live = SkinLive().apply { step(seconds) }
        if (touch) {
            live.touch(Offset(size.width / 2, size.height / 2))
            live.step(0.15f)
        }
        val density = Density(0.866f)
        val painter = SkinScenePainter(scene, colors, size, density)
        return drawnByHardware { canvas ->
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(canvas), size) { with(painter) { draw(live, art) } }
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
    fun aSoftwareCaptureUsesSoftLightsAndAnEmptyWindowDrawsNothing() {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(android.graphics.Canvas(bitmap))
        val density = Density(1f)
        val (scene, colors) = nuvio.second
        val area = Size(64f, 64f)
        assertTrue(!assertNotNull(wallpaperBrush(scene)).canDrawOn(canvas))
        fun render(window: Size) {
            val painter = SkinScenePainter(scene, colors, window, density)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, canvas, area) {
                with(painter) { draw(SkinLive(), null) }
            }
        }
        render(Size.Zero)
        assertTrue(bitmap.all().all { it == 0 })
        render(area)
        assertTrue(bitmap.all().distinct().size > 1)
    }

    @Test
    fun everySceneIsDrawnByTheGraphicsChip() = SkinScene.entries.forEach { assertNotNull(wallpaperBrush(it), "$it") }

    @Test
    @Config(sdk = [33])
    fun alsoOnTheFirstAndroidWithShaders() = everySceneIsDrawnByTheGraphicsChip()

    @Test
    @Config(sdk = [32])
    fun olderDevicesHaveSoftLightsToo() = scenes.forEach { (name, it) ->
        assertNull(wallpaperBrush(it.first))
        assertTrue(picture(it.first, it.second, 3f).all().distinct().size > 8, name)
    }

    @Test
    fun whiteWordsCanBeReadOnAllOfThem() {
        val hard = scenes.flatMap { (name, it) -> listOf(1f, 27f, 64f).mapNotNull { seconds ->
            val bitmap = picture(it.first, it.second, seconds)
            File("build/wallpapers").mkdirs()
            File("build/wallpapers/$name-${seconds.toInt()}.png").outputStream().use { file -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, file) }
            val light = bitmap.all().map { pixel -> Color(pixel).luminance() }.sorted()
            val contrast = 1.05f / (light[(light.size * 0.97f).toInt()] + 0.05f)
            "$name after $seconds s: $contrast".takeIf { contrast < 4.5f }
        } }
        assertTrue(hard.isEmpty(), hard.joinToString())
    }

    /** The page as it is once the light of [tints] has arrived. The picture itself is left out: it is dark by itself. */
    private fun lit(tints: ArtTints): FoldAmbientState = runBlocking(TestFrameClock()) {
        FoldAmbientState().apply {
            show(ImageBitmap(1, 1), tints)
            val following = launch { follow() }
            while (!arrived) delay(1)
            following.cancel()
        }
    }

    @Test
    fun theyTakeTheColoursOfTheArtAndStayReadable() {
        val art = listOf(
            "yellow" to ArtTints(Color(0.92f, 0.90f, 0.10f), Color(0.10f, 0.92f, 0.85f)),
            "red" to ArtTints(Color(0.92f, 0.10f, 0.08f), Color(0.95f, 0.55f, 0.10f)),
        ).map { (name, tints) -> name to lit(tints) }
        for ((name, it) in scenes.distinctBy { it.second.first }) {
            val own = picture(it.first, it.second, 27f).all()
            for ((colour, state) in art) {
                val bitmap = picture(it.first, it.second, 27f, art = state)
                File("build/wallpapers/$name-$colour.png").apply { parentFile.mkdirs() }.outputStream().use { file -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, file) }
                val pixels = bitmap.all()
                assertTrue(pixels.indices.count { index -> pixels[index] != own[index] } > pixels.size / 8, "$name stays as it was with $colour art")
                val light = pixels.map { pixel -> Color(pixel).luminance() }.sorted()
                val contrast = 1.05f / (light[(light.size * 0.97f).toInt()] + 0.05f)
                assertTrue(contrast >= 4.5f, "$name with $colour art: $contrast")
            }
        }
    }

    /** What the user sees as moving: a good part of the page is different after a second. */
    @Test
    fun allOfThemAreSeenToMove() = scenes.forEach { (name, it) ->
        val before = picture(it.first, it.second, 20f).all()
        val after = picture(it.first, it.second, 21f).all()
        val changed = before.indices.count { index -> listOf(0, 8, 16).any { abs((before[index] shr it and 255) - (after[index] shr it and 255)) >= 3 } }
        assertTrue(changed > before.size / 20, "$name: $changed of ${before.size}")
    }

    /** Nothing behind the posters has an edge: from one pixel to the next the light hardly changes. */
    @Test
    fun nothingInThemIsSharp() = scenes.forEach { (name, it) ->
        val pixels = picture(it.first, it.second, 27f).all()
        val wide = size.width.toInt()
        val steepest = pixels.indices.filter { index -> index % wide != wide - 1 }.maxOf { index -> listOf(0, 8, 16).maxOf { abs((pixels[index] shr it and 255) - (pixels[index + 1] shr it and 255)) } }
        assertTrue(steepest <= 6, "$name: $steepest")
    }

    @Test
    fun aTouchSendsAWaveThroughThem() = scenes.forEach { (name, it) ->
        val calm = picture(it.first, it.second, 20.15f).all()
        val touched = picture(it.first, it.second, 20f, touch = true).all()
        assertTrue(calm.indices.count { index -> calm[index] != touched[index] } > calm.size / 50, name)
    }
}

/** Frames as fast as they are asked for. */
private class TestFrameClock : MonotonicFrameClock {
    private var nanos = 0L
    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
        yield()
        nanos += 16_000_000
        return onFrame(nanos)
    }
}
