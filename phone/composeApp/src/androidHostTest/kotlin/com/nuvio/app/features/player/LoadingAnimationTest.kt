package com.nuvio.app.features.player

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinChoice
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.settings.AppIconOption
import com.nuvio.app.features.settings.LoadingStyleRow
import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.foldable.glass.FoldGlassSettings
import com.nuvio.app.foldable.glass.foldGlassContrast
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w420dp-h700dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LoadingAnimationTest {
    @get:Rule
    val compose = createComposeRule()

    private val drawn = LoadingStyle.entries - LoadingStyle.Theme

    @BeforeTest
    fun start() {
        PlayerSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        LoadingStyleSettings.choose(LoadingStyle.Logo)
    }

    @AfterTest
    fun stop() = LoadingStyleSettings.choose(LoadingStyle.Logo)

    @Test
    fun `every animation is seen and moves`() {
        val moments = listOf(0.15f, 0.5f, 0.85f, 1.2f, 1.55f)
        compose.setContent {
            NuvioTheme {
                Column(Modifier.testTag("all").background(Color(0xFF14161C))) {
                    drawn.forEach { style ->
                        Row { moments.forEach { LoadingAnimation(Modifier.testTag("${style.key} $it"), 80.dp, style, still = it) } }
                    }
                }
            }
        }
        File("build/loading").mkdirs()
        File("build/loading/all.png").outputStream().use {
            compose.onNodeWithTag("all").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        drawn.forEach { style ->
            val frames = moments.map { moment ->
                val picture = compose.onNodeWithTag("${style.key} $moment").captureToImage().toPixelMap()
                picture.buffer.toList()
            }
            assertTrue(frames.all { frame -> frame.toSet().size > 8 }, "$style shows nothing")
            assertEquals(moments.size, frames.toSet().size, "$style stands still")
        }
    }

    @Test
    fun `they are made of glass where a shader works`() {
        var glass: LoadingGlass? = null
        compose.setContent { glass = rememberLoadingGlass() }
        compose.waitForIdle()
        val built = assertNotNull(glass)
        val size = Size(200f, 200f)
        assertNotNull(built.logo(0.5f, size, AppIconOption.ORIGINAL, traced = true, onLight = false))
        assertNotNull(built.light(0.5f, size, AppIconOption.ORIGINAL, traced = true, onLight = false))
        drawn.filter { it != LoadingStyle.Logo }.forEach { assertNotNull(built.brush(it, 0.5f, size, Color.Red, Color.Blue, onLight = false), "$it") }
    }

    @Test
    fun `the logo follows the switches for ray tracing and global illumination`() {
        compose.setContent {
            NuvioTheme { Box(Modifier.background(Color.Black).padding(40.dp)) { LoadingAnimation(Modifier.testTag("logo"), 160.dp, LoadingStyle.Logo, still = 0.4f) } }
        }
        fun picture() = compose.onNodeWithTag("logo").captureToImage().toPixelMap()
        val rays = FoldGlassSettings.rayTracing.value
        val light = FoldGlassSettings.globalIllumination.value
        try {
            FoldGlassSettings.setRayTracing(true)
            FoldGlassSettings.setGlobalIllumination(true)
            compose.waitForIdle()
            val both = picture()
            File("build/loading").mkdirs()
            File("build/loading/logo.png").outputStream().use {
                compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            // The light has the colors of the mark: blue above the back of it, and not grey.
            val above = both[both.width * 3 / 10, both.height * 12 / 100]
            assertTrue(above.blue > above.red * 1.3f && above.blue > 0.1f, "the light is $above")
            FoldGlassSettings.setRayTracing(false)
            compose.waitForIdle()
            val painted = picture()
            assertNotEquals(both.buffer.toList(), painted.buffer.toList(), "the rays make no difference")
            FoldGlassSettings.setGlobalIllumination(false)
            compose.waitForIdle()
            val black = Color.Black.toArgb()
            // Without its light, what is around the mark stays black.
            val unlit = picture().buffer.count { it == black }
            assertTrue(unlit > painted.buffer.count { it == black } + painted.buffer.size / 10, "the light makes no difference")
        } finally {
            FoldGlassSettings.setRayTracing(rays)
            FoldGlassSettings.setGlobalIllumination(light)
        }
    }

    @Test
    @Config(sdk = [32])
    fun `older phones draw them flat`() {
        var glass: LoadingGlass? = null
        compose.setContent { NuvioTheme { glass = rememberLoadingGlass(); LoadingAnimation(Modifier.testTag("flat"), 80.dp, LoadingStyle.Ring, still = 0.5f) } }
        compose.waitForIdle()
        assertNull(glass)
        assertTrue(compose.onNodeWithTag("flat").captureToImage().toPixelMap().buffer.toSet().size > 8)
    }

    @Test
    fun `on a light page every animation is dark enough to be seen`() {
        val plaza = Skins.all.first { skin -> skin.palettes.any { it.light } }
        val palette = plaza.palettes.first { it.light }
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalSkin provides SkinChoice(plaza, palette)) {
                    MaterialTheme(lightColorScheme(background = palette.background, onBackground = palette.ink)) {
                        Row(Modifier.testTag("page").background(palette.background)) {
                            drawn.forEach { LoadingAnimation(Modifier.testTag(it.key), 50.dp, it, still = 0.7f, onPage = true) }
                        }
                    }
                }
            }
        }
        File("build/loading/light.png").apply { parentFile.mkdirs() }.outputStream().use {
            compose.onNodeWithTag("page").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        drawn.forEach { style ->
            val picture = compose.onNodeWithTag(style.key).captureToImage().toPixelMap()
            val most = picture.buffer.toSet().maxOf { foldGlassContrast(palette.background, Color(it)) }
            assertTrue(most >= 3f, "$style is too faint: $most")
        }
    }

    @Test
    fun `the logo is shown until another is picked, and the pick is kept`() {
        Skins.all.forEach { assertNotEquals(LoadingStyle.Theme, LoadingStyle.Theme.under(it)) }
        assertEquals(LoadingStyle.Reel, LoadingStyle.Reel.under(Skins.LiquidGlass))

        compose.setContent { NuvioTheme { LoadingStyleRow(isTablet = false) } }
        compose.onNodeWithText("NUVIO logo").assertIsSelected()
        compose.onNodeWithText("Film reel").performClick()
        compose.onNodeWithText("Film reel").assertIsSelected()
        assertEquals(LoadingStyle.Reel, LoadingStyleSettings.style.value)
        assertTrue("reel" in PlayerSettingsStorage.loadFoldDeviceSettings().orEmpty())
        File("build/loading/row.png").apply { parentFile.mkdirs() }.outputStream().use {
            compose.onNodeWithText("Film reel").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
