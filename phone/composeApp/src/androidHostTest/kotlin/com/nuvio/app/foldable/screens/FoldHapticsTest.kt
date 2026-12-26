package com.nuvio.app.foldable.screens

import android.app.Application
import android.os.VibrationEffect.Composition.PRIMITIVE_CLICK
import android.os.VibrationEffect.Composition.PRIMITIVE_TICK
import android.os.VibratorManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowVibrator
import kotlin.test.assertEquals

/** Every touch is felt once, on the folded phone as on the open one. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoldHapticsTest(private val device: FoldDevice) {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val motor = shadowOf(ApplicationProvider.getApplicationContext<Application>().getSystemService(VibratorManager::class.java).defaultVibrator)
    private val felt = mutableMapOf<String, Int>()

    @Test
    fun everyTouchClicksOnce() {
        motor.setSupportedPrimitives(listOf(PRIMITIVE_CLICK, PRIMITIVE_TICK))
        FoldWindow(compose, publisher, device).use { window ->
            window.showApp()
            window.advance(1_500)
            window.feels("poster") { poster().performClick() }
            window.back()
            window.feels("View Details") { compose.onAllNodes(hasText("View Details") and hasClickAction())[0].performClick() }
            window.back()
            for (tab in listOf("Search", "Library", "Media", "Profile", "Search", "Home")) window.feels(tab) {
                // As a finger does it: down, a moment of rest, up.
                compose.onNodeWithContentDescription(tab).performTouchInput { down(center) }
                window.advance(80)
                compose.onNodeWithContentDescription(tab).performTouchInput { up() }
            }
            window.feels("hero") { window.tapTopWindowAt(0.5f, 0.2f) }
            window.back()
            window.feels("held poster") { poster().performTouchInput { longClick() } }
        }
        assertEquals(felt.keys.associateWith { 1 }, felt)
    }

    private fun poster() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and hasClickAction())[0]

    private fun FoldWindow.feels(what: String, touch: () -> Unit) {
        ShadowVibrator.reset()
        touch()
        advance(1_500)
        felt[what] = motor.primitiveSegmentsInPrimitiveEffects.size
    }

    private companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun devices() = listOf(FoldDevice.FoldCover, FoldDevice.FoldInnerFlat)
    }
}
