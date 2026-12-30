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

    fun play(queue: AudioQueue, index: Int, positionMs: Long, speed: Float, playWhenReady: Boolean, listener: AudioEngineListener)
    fun setPlaying(playing: Boolean)
    fun seekTo(index: Int, positionMs: Long)
    fun setSpeed(speed: Float)
    fun setRepeat(repeat: Repeat)

    /** Puts other tracks around the one that plays, which goes on and is now at [index]. */
    fun arrange(queue: AudioQueue, index: Int)
    fun stop()
}

/** Where the app keeps what the user downloads. Only the app itself can open it. */
internal expect object AudioFiles {
    /** The address of the file [name]; null until all of it is there. */
    fun address(name: String): String?

    /** Fetches [url], going on where it stopped before. [onProgress] gets a part of 1, or null when the length is unknown. */
    suspend fun save(name: String, url: String, onProgress: (Float?) -> Unit)
    fun delete(name: String)

    /** Deletes all files whose name starts with [prefix]. */
    fun deleteAll(prefix: String)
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
