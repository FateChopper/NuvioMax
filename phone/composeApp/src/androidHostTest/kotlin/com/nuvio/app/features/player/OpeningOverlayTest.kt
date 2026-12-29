package com.nuvio.app.features.player

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w640dp-h360dp-land-xhdpi")
class OpeningOverlayTest {
    @get:Rule
    val compose = createComposeRule()

    private var closed = false

    @Test
    fun `there are no words while a video opens`() {
        showOverlay()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).assertCountEquals(0)
        File("build/loading").mkdirs()
        File("build/loading/opening.png").outputStream().use {
            compose.onNodeWithTag("opening-overlay").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val logo = compose.onNodeWithContentDescription("Example title").captureToImage().toPixelMap()
        assertTrue(logo.buffer.toSet().size > 100, "the logo isn't seen")
    }

    @Test
    fun `the logo is in the middle, and a screen reader says what opens`() {
        showOverlay()
        val overlay = compose.onNodeWithTag("opening-overlay").getUnclippedBoundsInRoot()
        val logo = compose.onNodeWithContentDescription("Example title").getUnclippedBoundsInRoot()
        assertEquals((overlay.left.value + overlay.right.value) / 2, (logo.left.value + logo.right.value) / 2, absoluteTolerance = 3f)
        assertEquals((overlay.top.value + overlay.bottom.value) / 2, (logo.top.value + logo.bottom.value) / 2, absoluteTolerance = 3f)
    }

    @Test
    fun `it can be left`() {
        showOverlay()
        compose.onNodeWithContentDescription("Close player").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    private fun showOverlay() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(640.dp, 360.dp)) {
                    OpeningOverlay(
                        artwork = null,
                        title = "Example title",
                        onBack = { closed = true },
                        horizontalSafePadding = 0.dp,
                        modifier = Modifier.testTag("opening-overlay"),
                    )
                }
            }
        }
        // Step by step, as each part of the way in starts after the one before.
        repeat(20) {
            compose.mainClock.advanceTimeBy(100)
            compose.waitForIdle()
        }
    }
}
