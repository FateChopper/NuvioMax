package com.nuvio.app.foldable.player

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.IntSize
import com.nuvio.app.FoldOptions
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.player.PlayerScreenRuntime
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.player.RenderListening
import com.nuvio.app.features.player.playerScreenArgs
import com.nuvio.app.foldable.motion.DeviceScreen
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FoldListeningTest {
    @get:Rule
    val compose = createComposeRule()

    private val inner = DeviceScreen(IntSize(2440, 2268))
    private val cover = DeviceScreen(IntSize(1116, 2484))
    private var screen by mutableStateOf(inner)
    private var tent by mutableStateOf(false)

    private fun start(): PlayerScreenRuntime {
        PlayerSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        val runtime = PlayerScreenRuntime(playerScreenArgs()).apply {
            initialLoadCompleted = true
            playbackSnapshot = PlayerPlaybackSnapshot(isPlaying = true, isLoading = false, durationMs = 60_000)
        }
        compose.setContent {
            CompositionLocalProvider(LocalDeviceScreen provides screen, LocalTent provides tent) { runtime.RenderListening(isInPip = false) }
        }
        compose.waitForIdle()
        return runtime
    }

    private fun PlayerScreenRuntime.expect(on: Boolean) {
        compose.waitForIdle()
        assertEquals(on, listening)
        assertEquals(on, ListeningNow.on)
    }

    private fun moveTo(to: DeviceScreen) = compose.runOnUiThread { screen = to }

    @After
    fun reset() = FoldOptions.change("listening", true)

    @Test
    fun `folding starts it and unfolding ends it`() {
        val runtime = start()
        runtime.expect(false)
        moveTo(cover)
        runtime.expect(true)
        moveTo(cover.copy(size = IntSize(2484, 1116), rotated = true))
        runtime.expect(true)
        moveTo(inner)
        runtime.expect(false)
    }

    @Test
    fun `the picture comes back on the cover when asked for`() {
        val runtime = start()
        moveTo(cover)
        runtime.expect(true)
        compose.onNodeWithText("Watch here").performClick()
        runtime.expect(false)
    }

    @Test
    fun `a paused video stays a video`() {
        val runtime = start()
        compose.runOnUiThread { runtime.shouldPlay = false }
        moveTo(cover)
        runtime.expect(false)
    }

    @Test
    fun `not when it is turned off`() {
        FoldOptions.change("listening", false)
        val runtime = start()
        moveTo(cover)
        runtime.expect(false)
    }

    @Test
    fun `a tent and an error show the player`() {
        val runtime = start()
        moveTo(cover)
        runtime.expect(true)
        compose.runOnUiThread { tent = true }
        runtime.expect(false)
        compose.runOnUiThread { tent = false }
        runtime.expect(false)
        moveTo(inner)
        moveTo(cover)
        compose.waitForIdle()
        compose.runOnUiThread { runtime.errorMessage = "x" }
        runtime.expect(false)
    }

    @Test
    fun `a locked player stays locked`() {
        val runtime = start()
        compose.runOnUiThread { runtime.playerControlsLocked = true }
        moveTo(cover)
        runtime.expect(false)
    }

    @Test
    fun `a touch gives a fading sleep timer more time`() {
        val runtime = start()
        moveTo(cover)
        runtime.expect(true)
        var extended = 0
        runtime.extendSleep = { extended++ }
        compose.onNodeWithText("Listening").performClick()
        compose.waitForIdle()
        assertEquals(1, extended)
    }

    @Test
    fun `the screen rests, but not when the next episode has to start by itself`() {
        val runtime = start()
        moveTo(cover)
        runtime.expect(true)
        assertEquals(AppFeaturePolicy.mediaPlaybackForegroundServiceEnabled, ListeningNow.screenRests)
        compose.runOnUiThread {
            runtime.playerSettingsUiState = runtime.playerSettingsUiState.copy(streamAutoPlayNextEpisodeEnabled = true)
            runtime.nextEpisodeInfo = NextEpisodeInfo(
                videoId = "s:1:2", season = 1, episode = 2, title = "Next", thumbnail = null, overview = null,
                released = null, hasAired = true, isWatched = false, unairedMessage = null,
            )
        }
        runtime.expect(true)
        assertEquals(false, ListeningNow.screenRests)
    }
}
