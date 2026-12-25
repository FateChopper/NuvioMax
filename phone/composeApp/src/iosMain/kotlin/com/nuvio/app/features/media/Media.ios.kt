package com.nuvio.app.features.media

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The Media tab is not offered on iOS yet. */
internal actual object AudioEngine {
    actual val supported: Boolean = false
    actual val positionMs: Long = 0
    actual fun play(queue: AudioQueue, index: Int, positionMs: Long, speed: Float, listener: AudioEngineListener) = Unit
    actual fun setPlaying(playing: Boolean) = Unit
    actual fun seekTo(index: Int, positionMs: Long) = Unit
    actual fun setSpeed(speed: Float) = Unit
    actual fun stop() = Unit
}

@Composable
internal actual fun rememberPhoneAudio(): PhoneAudio = PhoneAudio(allowed = false, ask = {}, load = { emptyList() })

@Composable
internal actual fun SiteBrowser(state: SiteBrowserState, modifier: Modifier) = Unit

internal actual suspend fun clearSites() = true

internal actual fun startClearingSites() = Unit

@Composable
internal actual fun SongVideo(videoId: String, blockAds: Boolean, onEnded: () -> Unit, onRefused: () -> Unit, modifier: Modifier) = Unit
