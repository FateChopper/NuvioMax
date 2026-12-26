package com.nuvio.app.core.ui

import android.app.Application
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.foldable.motion.Touch
import com.nuvio.app.foldable.motion.sinks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HapticsTest {
    /** Coroutines take their turn, as on a phone: a press is heard of after the click, not in the middle of it. */
    @OptIn(ExperimentalTestApi::class)
    @get:Rule
    val compose = createComposeRule(StandardTestDispatcher())

    private val felt = mutableListOf<Feel>()
    private val clock = TestTimeSource()
    private val haptics = Haptics(clock, felt::add)

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalHaptics provides haptics, LocalIndication provides Touch) {
            Column(Modifier.background(Color.White)) { content() }
        }
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performTouchInput { click() }
        compose.waitForIdle()
    }

    @Test
    fun `a tap is felt once, and as what it did when that has a feel of its own`() {
        show {
            Box(Modifier.testTag("plain").clickable {}.size(50.dp))
            Box(Modifier.testTag("main").sinks(Feel.Main).clickable {}.size(50.dp))
            Box(Modifier.testTag("saves").clickable { haptics.play(Feel.On) }.size(50.dp))
            var on by remember { mutableStateOf(false) }
            Switch(on, { on = it }, Modifier.testTag("switch"))
            IconButton({}, Modifier.testTag("icon")) {}
            Button({}, Modifier.testTag("button")) {}
        }
        for ((tag, feel) in listOf(
            "plain" to Feel.Tap, "main" to Feel.Main, "saves" to Feel.On, "switch" to Feel.On, "switch" to Feel.Off,
            "icon" to Feel.Tap, "button" to Feel.Main,
        )) {
            felt.clear()
            tap(tag)
            assertEquals(listOf(feel), felt, tag)
        }
    }

    @Test
    fun `a button takes its background along, and a quick tap goes all the way in`() {
        show { Box(Modifier.testTag("button").size(100.dp).sinks().background(Color.Red).clickable {}) }
        fun edge() = compose.onNodeWithTag("button").captureToImage().asAndroidBitmap().getPixel(1, 50)
        assertEquals(android.graphics.Color.RED, edge())
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("button").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(100)
        assertNotEquals(android.graphics.Color.RED, edge())
        compose.mainClock.advanceTimeBy(1000)
        assertEquals(android.graphics.Color.RED, edge())
    }

    @Test
    fun `the steps of a fast drag stay apart`() {
        repeat(10) {
            haptics.play(Feel.Step)
            clock += 10.milliseconds
        }
        assertEquals(4, felt.size)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        assertEquals(Feel.Hold, felt.last())
    }

    @Test
    fun `a slider has notches and a stop at either end`() {
        assertEquals(Feel.Step, sliderFeel(1f, 2f, 0f..5f, steps = 4))
        assertEquals(Feel.Edge, sliderFeel(4f, 5f, 0f..5f, steps = 4))
        assertEquals(Feel.Edge, sliderFeel(0.1f, 0f, 0f..1f, steps = 0))
        assertNull(sliderFeel(0.1f, 0.2f, 0f..1f, steps = 0))
        assertNull(sliderFeel(1f, 1f, 0f..1f, steps = 0))
    }

    @Test
    fun `older systems get a click they know`() {
        for (feel in Feel.entries) {
            val oldest = feel.constant(24)
            assertEquals(true, oldest in setOf(HapticFeedbackConstants.VIRTUAL_KEY, HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.CLOCK_TICK, HapticFeedbackConstants.CONTEXT_CLICK), feel.name)
        }
    }
}
