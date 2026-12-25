package com.nuvio.app.features.cast

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A TV, or another screen with Google Cast, on the same network. */
data class CastDevice(
    val id: String,
    val name: String,
    val model: String,
    val host: String,
    val port: Int,
)

/** What a TV should play. [url] may be a file or an address only this phone can reach. */
data class CastMedia(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val streamType: String? = null,
    val title: String,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val isLive: Boolean = false,
    val startPositionMs: Long = 0L,
    val play: Boolean = true,
    /** WebVTT text of the subtitles to show. */
    val captions: String? = null,
)

enum class CastProblem { Unreachable, CannotPlay, Ended }

data class CastPlayback(
    /** The [CastSession.load] this is about. */
    val load: Int = 0,
    val connected: Boolean = false,
    val loading: Boolean = true,
    val playing: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    val volume: Float? = null,
    val muted: Boolean = false,
    val problem: CastProblem? = null,
)

/** A connection to one TV. It lasts from one episode to the next. */
interface CastSession {
    val playback: StateFlow<CastPlayback>
    /** The position now, between two reports of the TV. */
    fun positionMs(): Long
    /** Returns the number that [CastPlayback.load] has from then on. */
    fun load(media: CastMedia): Int
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun setSpeed(speed: Float)
    fun setVolume(volume: Float)
    fun setMuted(muted: Boolean)
    /** Stops the TV's player and hangs up. */
    fun close()
}

expect object CastPlatform {
    val available: Boolean
    /** The TVs found while this is collected. */
    fun devices(): Flow<List<CastDevice>>
    fun connect(device: CastDevice): CastSession
}

data class CastTarget(val device: CastDevice, val session: CastSession)

/** The TV that plays instead of this phone. */
object CastRepository {
    private val _target = MutableStateFlow<CastTarget?>(null)
    val target: StateFlow<CastTarget?> = _target.asStateFlow()

    fun connect(device: CastDevice) {
        if (_target.value?.device?.id == device.id) return
        val previous = _target.value
        _target.value = CastTarget(device, CastPlatform.connect(device))
        previous?.session?.close()
    }

    fun disconnect() {
        val previous = _target.value ?: return
        _target.value = null
        previous.session.close()
    }
}
