package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AskedWordTest {
    @get:Rule
    val compose = createComposeRule()

    private val asked = mutableListOf<String>()
    private var tapsOnPlayer = 0

    private fun show(text: String, asks: Boolean = true) {
        compose.setContent {
            CompositionLocalProvider(LocalWordAsk provides if (asks) { word, _ -> asked += word } else null) {
                Box(Modifier.size(400.dp, 100.dp).testTag("player").pointerInput(Unit) { detectTapGestures { tapsOnPlayer++ } }) {
                    StyledSubtitleText(text, SubtitleStyleState())
                }
            }
        }
    }

    private fun tapAcross() {
        repeat(80) { step ->
            compose.onNodeWithTag("player").performTouchInput {
                down(Offset(width * step / 80f, 16.dp.toPx()))
                advanceEventTime(30)
                up()
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `a tap on a word asks for it and nothing else happens`() {
        show("\u201CDon't, stop!\u201D")
        tapAcross()
        assertEquals(listOf("Don't", "stop"), asked.distinct())
        assertTrue(tapsOnPlayer > 0, "Beside the words the player still gets the tap")
        assertEquals(80, asked.size + tapsOnPlayer)
    }

    @Test
    fun `without a wish for it words are only read`() {
        show("Stop there", asks = false)
        tapAcross()
        assertEquals(80, tapsOnPlayer)
    }

    @Test
    fun `a swipe that starts on a word is no question`() {
        show("Stopping")
        compose.onNodeWithTag("player").performTouchInput {
            down(Offset(width / 2f, 16.dp.toPx()))
            moveBy(Offset(120.dp.toPx(), 0f))
            up()
        }
        compose.waitForIdle()
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `the video waits and goes on, unless it stood still`() {
        PlayerSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        val runtime = PlayerScreenRuntime(playerScreenArgs()).apply {
            subtitleTracks = listOf(SubtitleTrack(index = 2, id = "2", label = "Español", language = "spa"))
            selectedSubtitleIndex = 2
        }
        runtime.askAbout("casa", "Mi casa")
        assertFalse(runtime.shouldPlay)
        assertEquals("es", runtime.askedWord?.language)
        runtime.endAsking()
        assertTrue(runtime.shouldPlay)
        assertNull(runtime.askedWord)
        runtime.shouldPlay = false
        runtime.askAbout("casa", "Mi casa")
        runtime.endAsking()
        assertFalse(runtime.shouldPlay)
    }
}
