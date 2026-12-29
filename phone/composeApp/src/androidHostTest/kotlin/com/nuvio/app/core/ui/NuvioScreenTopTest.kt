package com.nuvio.app.core.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The title of a page clears the clock's row once, not twice. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w400dp-h800dp-mdpi")
class NuvioScreenTopTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theTitleSitsRightBelowTheClock() {
        compose.setContent {
            NuvioTheme {
                NuvioScreen {
                    stickyHeader { NuvioScreenHeader(title = "Downloads") }
                    item { Text("Row") }
                }
            }
        }
        compose.runOnUiThread {
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 40, 0, 0)).build()
            ViewCompat.dispatchApplyWindowInsets(compose.activity.window.decorView, insets)
        }
        compose.waitForIdle()
        val top = compose.onNodeWithText("Downloads").fetchSemanticsNode().boundsInRoot.top
        assertTrue("the title starts at $top", top in 40f..70f)
    }
}
