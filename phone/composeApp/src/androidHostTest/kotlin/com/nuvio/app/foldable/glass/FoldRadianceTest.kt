package com.nuvio.app.foldable.glass

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.player.PlayerSettingsStorage
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The real light shader, drawn: a red and a blue poster on a dark page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w400dp-h300dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoldRadianceTest {
    @get:Rule
    val compose = createComposeRule()

    @BeforeTest
    fun start() {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        PlayerSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        FoldGlassSettings.setGlobalIllumination(true)
    }

    @AfterTest
    fun stop() {
        System.clearProperty("robolectric.pixelCopyRenderMode")
        FoldGlassSettings.setGlobalIllumination(true)
        FoldGlassSettings.setRayTracing(true)
    }

    private val page = Color(0xFF101014)

    private fun picture(name: String): PixelMap {
        compose.setContent {
            Box(Modifier.testTag("page").fillMaxSize().background(page).foldRadiance()) {
                Box(Modifier.offset(60.dp, 80.dp).size(90.dp, 135.dp).background(Color(0xFFE02828)))
                Box(Modifier.offset(250.dp, 80.dp).size(90.dp, 135.dp).background(Color(0xFF2050F0)))
            }
        }
        val image = compose.onNodeWithTag("page").captureToImage()
        File("build/radiance").mkdirs()
        File("build/radiance/$name.png").outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        return image.toPixelMap()
    }

    @Test
    fun `a poster lights the page beside it in its own colour, less the farther away, and stays as it was itself`() {
        val lit = picture("on")

        val nearRed = lit[2 * 45, 2 * 147]
        val nearBlue = lit[2 * 355, 2 * 147]
        val far = lit[2 * 6, 2 * 292]
        assertTrue(nearRed.red > page.red + 0.05f && nearRed.red > nearRed.blue + 0.03f, "$nearRed")
        assertTrue(nearBlue.blue > page.blue + 0.05f && nearBlue.blue > nearBlue.red + 0.03f, "$nearBlue")
        assertTrue(far.red < nearRed.red - 0.03f, "$far is as bright as $nearRed")
        assertEquals(Color(0xFFE02828), lit[2 * 105, 2 * 147])
    }

    @Test
    fun `switched off, the page is plain`() {
        FoldGlassSettings.setGlobalIllumination(false)

        assertEquals(page, picture("off")[2 * 45, 2 * 147])
    }

    /** A poster with a yellow foot under a blue rest, and a large letter's stem beside it. */
    private fun mirrored(name: String): PixelMap {
        FoldGlassSettings.setGlobalIllumination(false)
        compose.setContent {
            Box(Modifier.testTag("page").fillMaxSize().background(Color(0xFF404048)).foldRadiance()) {
                Box(Modifier.offset(60.dp, 60.dp).size(90.dp, 135.dp).background(Color(0xFF2050F0)))
                Box(Modifier.offset(60.dp, 145.dp).size(90.dp, 50.dp).background(Color(0xFFF0D020)))
                Box(Modifier.offset(300.dp, 150.dp).size(6.dp, 40.dp).background(Color.White))
            }
        }
        val image = compose.onNodeWithTag("page").captureToImage()
        File("build/radiance").mkdirs()
        File("build/radiance/$name.png").outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        return image.toPixelMap()
    }

    @Test
    fun `the page mirrors a poster under it, less the farther down, and lies in its shadow beside it`() {
        val seen = mirrored("mirrored")
        val plain = Color(0xFF404048)

        val under = seen[2 * 100, 2 * 200]
        val lower = seen[2 * 100, 2 * 225]
        assertTrue(under.red > plain.red + 0.1f && under.red > under.blue + 0.15f, "$under")
        assertTrue(under.red - under.blue > lower.red - lower.blue, "$lower")
        val beside = seen[2 * 156, 2 * 150]
        assertTrue(beside.red < plain.red - 0.03f, "$beside has no shadow")
        assertTrue(seen[2 * 303, 2 * 196].red <= plain.red + 0.02f, "A letter is mirrored")
        assertTrue(seen[2 * 309, 2 * 185].red >= plain.red - 0.01f, "A letter throws a shadow")
        assertEquals(plain, seen[2 * 220, 2 * 40])
    }

    @Test
    fun `a pinned header hides the rows under it and stands out from the page by nothing`() {
        FoldGlassSettings.setGlobalIllumination(false)
        val lit = RadianceScope()
        compose.setContent {
            CompositionLocalProvider(LocalFoldAmbience provides true, LocalRadianceScope provides lit) {
                Box(Modifier.testTag("page").fillMaxSize().background(page).foldRadiance(lit)) {
                    Box(Modifier.offset(60.dp, 20.dp).size(90.dp, 135.dp).background(Color(0xFFE02828)))
                    Box(Modifier.fillMaxWidth().height(90.dp).foldHeaderBackground(Color.Green))
                }
            }
        }
        val seen = compose.onNodeWithTag("page").captureToImage().toPixelMap()

        assertEquals(page, seen[2 * 100, 2 * 60])
        assertEquals(Color(0xFFE02828), seen[2 * 100, 2 * 120])
        for (y in listOf(60, 88, 92, 100)) assertEquals(page, seen[2 * 300, 2 * y])
    }

    @Test
    fun `without ray tracing there are no reflections and shadows`() {
        FoldGlassSettings.setRayTracing(false)

        val seen = mirrored("not-mirrored")
        assertEquals(Color(0xFF404048), seen[2 * 100, 2 * 200])
        assertEquals(Color(0xFF404048), seen[2 * 156, 2 * 150])
    }

    @Test
    fun `white words stay readable where many bright pictures light the page`() {
        compose.setContent {
            Box(Modifier.testTag("page").fillMaxSize().background(page).foldRadiance()) {
                for (x in 0..3) for (y in 0..2) {
                    Box(Modifier.offset((10 + x * 98).dp, (10 + y * 98).dp).size(84.dp).background(Color(0xFFFFE840)))
                }
            }
        }
        val between = compose.onNodeWithTag("page").captureToImage().toPixelMap()[2 * 101, 2 * 101]
        assertTrue(1.05f / (between.luminance() + 0.05f) > 4.5f, "$between")
    }
}
