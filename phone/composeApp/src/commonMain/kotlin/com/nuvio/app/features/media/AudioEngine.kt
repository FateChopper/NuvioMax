package com.nuvio.app.features.media

import androidx.compose.runtime.Composable

/** What the platform's player tells [AudioPlayer]. Called on the main thread. */
internal interface AudioEngineListener {
    /** [playing] is what the user asked for; [loading] is whether sound is still to come. */
    fun onPlayback(playing: Boolean, loading: Boolean, durationMs: Long)

    /** Track [index] is now playing; [byItself] when the one before it had ended. */
    fun onTrack(index: Int, byItself: Boolean)

    /** The last track has ended. */
    fun onEnd()

    /** [trackOnly] when the fault lies with this track, not with the connection or the player. */
    fun onError(trackOnly: Boolean)

    /** The system closed the player. */
    fun onClosed()
}

/**
 * The platform's audio player: it goes on in the background, with the system's own media controls, and gives way to
 * other sound. To be used on the main thread.
 */
internal expect object AudioEngine {
    /** Whether the Media tab is offered on this platform. */
    val supported: Boolean

    /** The place in the current track. */
    val positionMs: Long

    fun play(queue: AudioQueue, index: Int, positionMs: Long, speed: Float, listener: AudioEngineListener)
    fun setPlaying(playing: Boolean)
    fun seekTo(index: Int, positionMs: Long)
    fun setSpeed(speed: Float)
    fun stop()
}

/** An audio file on the phone. */
internal data class PhoneTrack(val track: AudioTrack, val album: String, val albumId: String, val isBook: Boolean)

/** The audio files on the phone, once the user lets the app see them. */
internal class PhoneAudio(
    val allowed: Boolean,
    /** Shows the system's question, or the app's settings when the system no longer asks. */
    val ask: () -> Unit,
    val load: suspend () -> List<PhoneTrack>,
)

@Composable
internal expect fun rememberPhoneAudio(): PhoneAudio
