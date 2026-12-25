package com.nuvio.app.foldable.glass

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asAndroidBitmap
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
}
