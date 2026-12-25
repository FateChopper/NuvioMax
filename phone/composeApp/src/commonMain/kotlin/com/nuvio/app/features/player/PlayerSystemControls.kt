package com.nuvio.app.features.player

import androidx.compose.runtime.staticCompositionLocalOf

/** Handles playback requests from system controls (PiP, Now Playing). False keeps the local path. */
interface PlayerSystemControlHandler {
    fun handleSetPlaying(playing: Boolean): Boolean
    fun handleSeekTo(positionMs: Long): Boolean
    fun handleSeekBy(offsetMs: Long): Boolean
}

/**
 * Tells the player that its engine was started or paused from outside: the notification, a headset, headphones pulled out or
 * another app that took over the sound. Without it, coming back to the app would undo what was asked for there.
 */
internal val LocalOutsidePlayback = staticCompositionLocalOf<(playing: Boolean) -> Unit> { {} }

/** Optional platform capability of a player instance. */
interface PlayerSystemControlSource {
    val keepsPlaybackInBackground: Boolean
    fun setSystemControlHandler(handler: PlayerSystemControlHandler?)
}
