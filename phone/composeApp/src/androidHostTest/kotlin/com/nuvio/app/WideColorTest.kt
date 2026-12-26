package com.nuvio.app

import android.app.Activity
import android.app.Application
import android.content.pm.ActivityInfo
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.ThemeColors
import com.nuvio.app.core.ui.WideColor
import com.nuvio.app.core.ui.inWideColor
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WideColorTest {
    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        WideColor.attach({ false }) {}
        WideColor.available = false
        WideColor.drawn = false
    }

    @Test
    fun `a wide screen is drawn in wide colour only when that is wanted`() {
        var saved: Boolean? = null
        WideColor.attach({ false }) { saved = it }
        RuntimeEnvironment.setQualifiers("widecg")
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

        activity.suitWideColor()
        assertTrue(WideColor.available)
        assertFalse(WideColor.drawn)
        assertEquals(ActivityInfo.COLOR_MODE_DEFAULT, activity.window.colorMode)

        WideColor.change(true)
        activity.suitWideColor()
        assertEquals(true, saved)
        assertTrue(WideColor.drawn)
        assertEquals(ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT, activity.window.colorMode)
    }

    @Test
    fun `folding to an ordinary screen goes back to ordinary colours`() {
        WideColor.attach({ true }) {}
        RuntimeEnvironment.setQualifiers("widecg")
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        controller.get().suitWideColor()
        assertTrue(WideColor.drawn)

        RuntimeEnvironment.setQualifiers("nowidecg")
        controller.configurationChange(RuntimeEnvironment.getApplication().resources.configuration)
        controller.get().suitWideColor()
        assertFalse(WideColor.available)
        assertFalse(WideColor.drawn)
        assertEquals(ActivityInfo.COLOR_MODE_DEFAULT, controller.get().window.colorMode)
    }

    @Test
    fun `the theme's accent follows the screen, and its greys do not change`() {
        var accent = Color.Unspecified
        var background = Color.Unspecified
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.JADE) {
                accent = MaterialTheme.colorScheme.primary
                background = MaterialTheme.colorScheme.background
            }
        }
        compose.waitForIdle()
        assertEquals(ThemeColors.Jade.secondary, accent)

        WideColor.drawn = true
        compose.waitForIdle()
        assertEquals(ColorSpaces.DisplayP3, accent.colorSpace)
        assertEquals(ThemeColors.Jade.secondary.green, accent.green, 0.01f)
        assertEquals(ThemeColors.Jade.background, background)

        assertEquals(Color(0xFF808080).toArgb(), Color(0xFF808080).inWideColor().toArgb())
    }
}
