package com.nuvio.app.foldable.home

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.SampledPixels
import com.nuvio.app.features.themestore.SkinLive
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.test.assertTrue

private const val Wide = 480
private const val High = 270

/** The art of a hero with depth, as the graphics chip draws it. At 36, as Robolectric reads such shaders only there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w600dp-h400dp-mdpi")
class ArtDepthPictureTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun drawByHardware() {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
    }

    @After
    fun reset() {
        System.clearProperty("robolectric.pixelCopyRenderMode")
    }

    /** Stripes in front of a dark sky, right of the middle. */
    private val art: Bitmap = Bitmap.createBitmap(IntArray(Wide * High) { at ->
        if (at % Wide in 260..350 && at / Wide > 90) { if (at % 16 < 8) 0xFFDCBEA0.toInt() else 0xFF907050.toInt() } else 0xFF1C2238.toInt()
    }, Wide, High, Bitmap.Config.ARGB_8888)

    private fun Bitmap.light(): FoldArtLight {
        val small = Bitmap.createScaledBitmap(this, 96, 54, true)
        return FoldArtLight(ImageBitmap(1, 1), SampledPixels(IntArray(96 * 54).also { small.getPixels(it, 0, 96, 0, 0, 96, 54) }, 96, 54))
    }

    private fun drawn(name: String): IntArray {
        val picture = compose.onNodeWithTag("art").captureToImage().asAndroidBitmap()
        File("build/wallpapers").mkdirs()
        File("build/wallpapers/depth-$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return IntArray(Wide * High).also { picture.getPixels(it, 0, Wide, 0, 0, Wide, High) }
    }

    private fun green(pixel: Int) = pixel shr 8 and 255

    @Test
    fun aFigureMovesAndNothingGetsBrighterOrTornAtTheEdges() {
        val live = SkinLive()
        val light = art.light()
        compose.setContent {
            Image(
                art.asImageBitmap(), null,
                Modifier.testTag("art").size(Wide.dp, High.dp).seenWithDepth(live, light, Alignment.Center, 1f),
                contentScale = ContentScale.Crop,
            )
        }
        val before = drawn("before")
        compose.runOnIdle { live.step(4f) }
        val after = drawn("after")
        for (pixels in listOf(before, after)) {
            assertTrue(pixels.maxOf(::green) <= 0xBE + 1, "brighter than the art")
            assertTrue((0 until Wide).all { green(pixels[it]) > 10 }, "an edge shows")
        }
        assertTrue(before.indices.count { abs(green(before[it]) - green(after[it])) > 8 } > before.size / 40, "still")
    }
}
