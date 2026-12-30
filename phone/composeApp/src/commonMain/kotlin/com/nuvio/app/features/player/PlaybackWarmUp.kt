package com.nuvio.app.features.player

import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Connects to the servers of the sources a person is most likely to pick while they still read the list, so the video
 * doesn't wait for the name lookup and the handshakes. Nothing of the video is asked for. The idea is from Nuviofy
 * (GPL-3.0).
 */
internal class PlaybackWarmUp(
    private val time: TimeSource = TimeSource.Monotonic,
    private val connect: (List<String>) -> Unit = ::openPlaybackConnections,
) {
    private val warmed = LinkedHashMap<String, TimeMark>()

    fun warm(urls: List<String>) {
        val origins = urls.mapNotNull(::playbackOrigin).distinct().take(MaxAtOnce)
            .filter { origin -> warmed[origin]?.let { it.elapsedNow() < Lasts } != true }
        if (origins.isEmpty()) return
        origins.forEach { warmed[it] = time.markNow() }
        while (warmed.size > Remembered) warmed.remove(warmed.keys.first())
        connect(origins)
    }

    private companion object {
        const val MaxAtOnce = 3
        const val Remembered = 32
        /** Most servers close an idle connection after a minute or so. */
        val Lasts = 45.seconds
    }
}

/** Scheme, host and port of [url], or null when there is nothing to gain: on this device, or with a login in it. */
internal fun playbackOrigin(url: String): String? {
    val scheme = url.substringBefore("://", "").lowercase()
    if (scheme != "https" && scheme != "http") return null
    val host = url.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }.lowercase()
    if (host.isEmpty() || '@' in host || ' ' in host) return null
    val name = if (host.startsWith("[")) host.substringBefore(']') + "]" else host.substringBefore(':')
    if (name == "localhost" || name == "[::1]" || name.startsWith("127.")) return null
    return "$scheme://$host"
}

/** Opens a connection to each of [origins] in the background, and leaves it open for the player. */
internal expect fun openPlaybackConnections(origins: List<String>)
