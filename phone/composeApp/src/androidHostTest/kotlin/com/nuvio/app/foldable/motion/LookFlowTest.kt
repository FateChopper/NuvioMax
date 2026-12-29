package com.nuvio.app.foldable.motion

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w300dp-h300dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LookFlowTest {
    private var scale = 1f

    @get:Rule
    val compose = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor get() = scale
    })

    private val look = mutableStateOf(Color.Red)

    @Test
    fun `a new look spreads from the finger over the whole screen`() {
        show()
        compose.onRoot().performTouchInput { click(Offset(20f, 20f)) }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle { look.value = Color.Blue }
        val near = mutableListOf<Float>()
        val far = mutableListOf<Float>()
        repeat(90) {
            compose.mainClock.advanceTimeByFrame()
            val pixels = compose.onRoot().captureToImage().toPixelMap()
            near += pixels[30, 30].blue
            far += pixels[290, 290].blue
        }
        assertTrue(near.indexOfFirst { it > 0.5f } < far.indexOfFirst { it > 0.5f }, "$near $far")
        assertTrue(far.count { it in 0.05f..0.95f } >= 2, "it opens softly: $far")
        assertTrue(far.zipWithNext().all { (one, next) -> next >= one - 0.01f }, "$far")
        assertEquals(1f, far.last())
    }

    @Test
    fun `a colour on its slider shows at once`() {
        show(flows = false)
        compose.runOnIdle { look.value = Color.Blue }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(Color.Blue, soon())
    }

    @Test
    fun `without animations the look only changes`() {
        scale = 0f
        show()
        compose.runOnIdle { look.value = Color.Blue }
        repeat(6) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(Color.Blue, soon())
    }

    @Test
    fun `beside a video the look only changes`() {
        show(video = true)
        compose.runOnIdle { look.value = Color.Blue }
        repeat(6) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(Color.Blue, soon())
    }

    /** The first picture still shows the frame before. */
    private fun soon() = List(3) {
        compose.mainClock.advanceTimeByFrame()
        compose.onRoot().captureToImage().toPixelMap()[290, 290]
    }.last()

    private fun show(flows: Boolean = true, video: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            if (video) NoStillOfVideo()
            LookFlow(look.value, { _, _ -> flows }) { Box(Modifier.size(300.dp).background(it)) }
        }
        compose.mainClock.advanceTimeBy(100)
    }
}
