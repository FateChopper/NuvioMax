package com.nuvio.app.features.player

import android.app.Application
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerAudioFocusTest {
    private val app = RuntimeEnvironment.getApplication()
    private var playing = true
    private var stopped = 0
    private val focus = PlayerAudioFocus(
        context = app,
        playWhenReady = { playing },
        pause = { playing = false },
        resume = { playing = true },
        onStopped = { stopped++ },
    )

    private fun pullHeadphonesOut() {
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `pulling the headphones out pauses for good`() {
        focus.request()
        pullHeadphonesOut()
        assertFalse(playing)
        assertEquals(1, stopped)
        pullHeadphonesOut()
        assertEquals(1, stopped, "A paused player has nothing to stop")
    }

    @Test
    fun `a closed player does not listen for headphones`() {
        focus.request()
        focus.request()
        focus.abandon()
        focus.abandon()
        pullHeadphonesOut()
        assertTrue(playing)
    }
}
