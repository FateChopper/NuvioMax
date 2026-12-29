package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.nuvio.app.foldable.SubtitleSizeByClass
import com.nuvio.app.foldable.SubtitleSizeClass
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The player draws the user's subtitle size times "Size on this screen", and re-applies when it changes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-mdpi")
class FoldSubtitleSizeTest {
    @get:Rule
    val compose = createComposeRule()

    @AfterTest
    fun resetScales() = SubtitleSizeClass.entries.forEach { SubtitleSizeByClass.setScale(it, 1f) }

    @Test
    fun `the drawn size is the user's size times the window's scale`() {
        assertEquals(18f, effectiveSubtitleSizeSp(18, 1f))
        assertEquals(21.6f, effectiveSubtitleSizeSp(18, 1.2f), 0.001f)
        assertEquals(9f, effectiveSubtitleSizeSp(18, 0.5f))
    }

    @Test
    fun `the player reads the current window's scale and follows a change`() {
        SubtitleSizeByClass.setScale(SubtitleSizeClass.COVER, 1.4f)
        SubtitleSizeByClass.setScale(SubtitleSizeClass.PIP, 0.8f)
        compose.setContent { Text("cover ${subtitleClassScale(inPip = false)} pip ${subtitleClassScale(inPip = true)}") }
        compose.onNodeWithText("cover 1.4 pip 0.8").assertExists()

        SubtitleSizeByClass.setScale(SubtitleSizeClass.COVER, 1.2f)

        compose.onNodeWithText("cover 1.2 pip 0.8").assertExists()
    }

    @Test
    fun `the guard applies once for the same view, style and scale`() {
        val guard = SubtitleStyleGuard()
        val view = Any()

        assertTrue(guard.shouldApply(view, SubtitleStyleState.DEFAULT, pipVideoHeightPx = null, classScale = 1f))
        assertFalse(guard.shouldApply(view, SubtitleStyleState.DEFAULT, pipVideoHeightPx = null, classScale = 1f))
    }

    /** The size changes while playing, the style does not: the view must still get the new size. */
    @Test
    fun `the guard re-applies when only the scale changes`() {
        val guard = SubtitleStyleGuard()
        val view = Any()
        guard.shouldApply(view, SubtitleStyleState.DEFAULT, pipVideoHeightPx = null, classScale = 1f)

        assertTrue(guard.shouldApply(view, SubtitleStyleState.DEFAULT, pipVideoHeightPx = null, classScale = 1.2f))
        assertFalse(guard.shouldApply(view, SubtitleStyleState.DEFAULT, pipVideoHeightPx = null, classScale = 1.2f))
    }

    @Test
    fun `the guard re-applies for a new view, a new style or a PiP height change`() {
        val guard = SubtitleStyleGuard()
        val view = Any()
        guard.shouldApply(view, SubtitleStyleState.DEFAULT, pipVideoHeightPx = null, classScale = 1f)

        assertTrue(guard.shouldApply(Any(), SubtitleStyleState.DEFAULT, pipVideoHeightPx = null, classScale = 1f))
        val other = Any()
        assertTrue(guard.shouldApply(other, SubtitleStyleState.DEFAULT.copy(bold = true), null, 1f))
        assertTrue(guard.shouldApply(other, SubtitleStyleState.DEFAULT.copy(bold = true), 540f, 1f))
    }

    @Test
    fun `each screen gets lines that suit its picture`() {
        fun sp(width: Float, height: Float, tabletop: Boolean = false) =
            18f * automaticSubtitleScale(width, height, tabletop)

        assertEquals(16f, sp(411f, 914f), 0.01f, "a phone held upright has a small picture, and lines that can be read")
        val coverSideways = sp(914f, 411f)
        val inner = sp(938f, 872f)
        val tablet = sp(1280f, 800f)
        assertTrue(coverSideways in 18f..21f, "cover, sideways: $coverSideways")
        assertTrue(inner in 24f..26f, "unfolded: $inner")
        assertTrue(tablet in 31f..32f, "tablet: $tablet")
        assertEquals(coverSideways / 411f, inner / (938f * 9 / 16), 1e-4f, "the same part of the picture")
        assertEquals(sp(938f, 436f), sp(938f, 872f, tabletop = true), 0.01f, "half open, the picture has the upper half")
        assertEquals(1f, automaticSubtitleScale(0f, 0f, tabletop = false), "not laid out yet")
    }

    @Test
    fun `the small window keeps the size of the screen it came from`() {
        var inPip by mutableStateOf(false)
        var window by mutableStateOf(IntSize(938, 872))
        val info = object : WindowInfo {
            override val isWindowFocused = true
            override val containerSize get() = window
        }
        compose.setContent {
            CompositionLocalProvider(LocalWindowInfo provides info, LocalDensity provides Density(1f)) {
                Text("scale ${(rememberAutomaticSubtitleScale(inPip) * 100).toInt()}")
            }
        }
        val unfolded = (automaticSubtitleScale(938f, 872f, tabletop = false) * 100).toInt()
        compose.onNodeWithText("scale $unfolded").assertExists()

        inPip = true
        window = IntSize(240, 135)
        compose.onNodeWithText("scale $unfolded").assertExists()

        inPip = false
        window = IntSize(411, 914)
        compose.onNodeWithText("scale 88").assertExists()
    }

    /** mpv measures text in 720ths of the height that it draws on, so a tall window used to get huge lines. */
    @Test
    fun `mpv draws the same size in a tall window as in a flat one`() {
        for (height in listOf(1080, 2440)) {
            assertEquals(60.0, mpvSubtitleUnits(60f, height) * height / 720, 1e-6)
        }
    }
}
