package com.nuvio.app.features.player

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinChoice
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.settings.LoadingStyleRow
import com.nuvio.app.features.themestore.Skins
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
        LoadingStyleSettings.choose(LoadingStyle.Theme)
    }

    @AfterTest
    fun stop() = LoadingStyleSettings.choose(LoadingStyle.Theme)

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
    fun `the theme decides until one is picked, and the pick is kept`() {
        Skins.all.forEach { assertNotEquals(LoadingStyle.Theme, LoadingStyle.Theme.under(it)) }
        assertEquals(LoadingStyle.Reel, LoadingStyle.Reel.under(Skins.LiquidGlass))

        compose.setContent { NuvioTheme { LoadingStyleRow(isTablet = false) } }
        compose.onNodeWithText("Suits the theme").assertIsSelected()
        compose.onNodeWithText("Film reel").performClick()
        compose.onNodeWithText("Film reel").assertIsSelected()
        assertEquals(LoadingStyle.Reel, LoadingStyleSettings.style.value)
        assertTrue("reel" in PlayerSettingsStorage.loadFoldDeviceSettings().orEmpty())
        File("build/loading/row.png").apply { parentFile.mkdirs() }.outputStream().use {
            compose.onNodeWithText("Film reel").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
