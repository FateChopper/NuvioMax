package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.Feel
import com.nuvio.app.core.ui.Haptics
import com.nuvio.app.core.ui.LocalHaptics
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.foldable.motion.Touch
import com.nuvio.app.foldable.player.Detents
import com.nuvio.app.foldable.player.FoldLevelCapsule
import com.nuvio.app.foldable.player.FoldPlayerTransport
import com.nuvio.app.foldable.player.FoldTransportActions
import com.nuvio.app.foldable.player.foldGlassOverVideo
import com.nuvio.app.foldable.player.level
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LightMode
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TestTimeSource
import kotlin.time.Duration.Companion.seconds

/** What the fingertip gets from the player's controls, and what they show when touched. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h360dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerFeelTest {
    @get:Rule
    val compose = createComposeRule(StandardTestDispatcher())

    private val felt = mutableListOf<Feel>()
    private val clock = TestTimeSource()

    /** Every call moves the clock on, so no step is left out for coming too soon. */
    private val haptics = Haptics(clock) {
        clock += 1.seconds
        felt += it
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        NuvioTheme(darkTheme = true) {
            CompositionLocalProvider(LocalHaptics provides haptics, LocalIndication provides Touch) { Box(Modifier.fillMaxSize().background(Color.Black)) { content() } }
        }
    }

    @Test
    fun `a value that slides clicks once a step, and once where it ends`() {
        val detents = Detents(felt::add)
        for (level in listOf(0.5f, 0.51f, 0.6f, 0.99f, 1f, 1f, 0.9f)) detents.level(level)
        assertEquals(listOf(Feel.Step, Feel.Step, Feel.Edge, Feel.Step), felt)
    }

    @Test
    fun `play is a firmer click than a skip, and both are felt once`() {
        var playing by mutableStateOf(true)
        show {
            FoldPlayerTransport(playing, loading = false, FoldTransportActions({}, { playing = !playing }, {}), foldGlassOverVideo(), 88.dp, 36.dp)
        }
        tap("Pause")
        assertEquals(listOf(Feel.Main), felt)
        compose.onNodeWithContentDescription("Play").assertIsDisplayed()
        felt.clear()
        tap("Seek forward 10 seconds")
        tap("Seek backward 10 seconds")
        assertEquals(listOf(Feel.Tap, Feel.Tap), felt)
    }

    @Test
    fun `dragging the bar clicks for each chapter it enters, and at the end`() {
        var position by mutableLongStateOf(5 * Minute)
        val chapters = listOf(0L, 20L, 40L).map { PlayerChapter(title = "At $it", startMs = it * Minute) }
        show { PlayerTimeline(60 * Minute, { position }, { position = it }, { position = it }, chapters = chapters) }
        val bar = compose.onNodeWithContentDescription("Playback position")
        bar.performTouchInput { down(centerLeft + Offset(width / 12f, 0f)) }
        for (part in listOf(0.2f, 0.3f, 0.4f, 0.6f, 0.7f, 0.9f)) bar.performTouchInput { moveTo(centerLeft + Offset(width * part, 0f)) }
        compose.waitForIdle()
        compose.onNodeWithText("At 40").assertIsDisplayed()
        assertEquals(listOf(Feel.Step, Feel.Step), felt)
        bar.performTouchInput { moveTo(centerRight + Offset(60f, 0f)) }
        bar.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf(Feel.Step, Feel.Step, Feel.Edge), felt)
    }

    @Test
    fun `after a jump the bar runs to its new place`() {
        var position by mutableLongStateOf(6 * Minute)
        show { PlayerTimeline(60 * Minute, { position }, {}, {}) }
        // The knob is the brightest thing on the bar's middle line.
        fun knob(): Float {
            val pixels = compose.onNodeWithContentDescription("Playback position").captureToImage().toPixelMap()
            val y = pixels.height / 2 - 7
            val lit = (0 until pixels.width).filter { pixels[it, y].let { c -> c.red > 0.9f && c.green > 0.9f && c.blue > 0.9f } }
            return lit.average().toFloat() / pixels.width
        }
        assertEquals(0.1f, knob(), 0.02f)
        compose.mainClock.autoAdvance = false
        position = 54 * Minute
        compose.mainClock.advanceTimeBy(96)
        assertTrue(knob() in 0.15f..0.85f, "on its way, at ${knob()}")
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(0.9f, knob(), 0.02f)
    }

    @Test
    fun `the brightness capsule clicks its way up and stops at the top`() {
        var level = 0.5f
        show {
            FoldLevelCapsule(
                { Icons.Rounded.LightMode }, "Brightness", foldGlassOverVideo(), active = false, read = { level },
                write = { value -> value.also { level = it } }, onInteraction = {}, modifier = Modifier.size(52.dp, 120.dp),
            )
        }
        val capsule = compose.onNodeWithContentDescription("Brightness")
        capsule.performTouchInput { down(center) }
        for (y in listOf(0.4f, 0.3f, 0.1f, -0.2f, -0.6f)) capsule.performTouchInput { moveTo(Offset(centerX, height * y)) }
        capsule.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(Feel.Edge, felt.last())
        assertEquals(1, felt.count { it == Feel.Edge })
        assertTrue(felt.count { it == Feel.Step } in 2..4, "$felt")
        assertEquals(1f, level)
    }

    private fun tap(label: String) {
        compose.onNodeWithContentDescription(label).performTouchInput { click() }
        compose.waitForIdle()
    }

    private companion object {
        const val Minute = 60_000L
    }
}
