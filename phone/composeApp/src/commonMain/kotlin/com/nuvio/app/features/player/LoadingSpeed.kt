package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.downloads.formatBytes
import kotlinx.coroutines.flow.MutableStateFlow

/** How fast a video that is starting arrives, for the loading screen. */
internal object LoadingSpeed {
    val bytesPerSecond = MutableStateFlow(0L)

    private var windowBytes = 0L
    private var windowMs = 0L

    fun reset() {
        windowBytes = 0L
        windowMs = 0L
        bytesPerSecond.value = 0L
    }

    /** Adds what arrived in the last [elapsedMs], and shows a new figure once a second, so it can be read. */
    fun onBytes(bytes: Long, elapsedMs: Long) {
        windowBytes += bytes
        windowMs += elapsedMs
        if (windowMs < 1_000L) return
        bytesPerSecond.value = windowBytes * 1_000L / windowMs
        windowBytes = 0L
        windowMs = 0L
    }

    /** Null while nothing arrives. Only call it on the loading screen: it changes every second. */
    @Composable
    fun label(): String? {
        val speed by bytesPerSecond.collectAsStateWithLifecycle()
        return speed.takeIf { it > 0L }?.let { "${formatBytes(it)}/s" }
    }
}
