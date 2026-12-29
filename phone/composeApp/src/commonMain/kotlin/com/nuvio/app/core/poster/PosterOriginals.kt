package com.nuvio.app.core.poster

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * The title's own poster behind each address of a poster service, so that every screen can fall back to it without
 * passing it along, and what the service lately had no poster for, so that it isn't asked again at once.
 */
internal object PosterOriginals {
    private const val Capacity = 4_000
    private const val MissesUntilPause = 6
    private val lock = SynchronizedObject()
    private val originals = LinkedHashMap<String, String>()
    private val missing = LinkedHashMap<String, TimeSource.Monotonic.ValueTimeMark>()
    private var missesInARow = 0
    private var pausedAt: TimeSource.Monotonic.ValueTimeMark? = null
    private val pause: Duration = 5.minutes
    private val missingFor: Duration = 60.minutes

    fun remember(url: String?, original: String?) {
        if (url == null || original.isNullOrBlank() || url == original) return
        synchronized(lock) {
            if (originals.remove(url) == null && originals.size >= Capacity) originals.remove(originals.keys.first())
            originals[url] = original
        }
    }

    fun of(url: String): String? = synchronized(lock) { originals[url] }

    /** Whether to go straight to the original: this poster is missing, or the service hasn't answered at all for a while. */
    fun isUnavailable(url: String): Boolean = synchronized(lock) {
        pausedAt?.let { if (it.elapsedNow() < pause) return@synchronized true else pausedAt = null }
        missing[url]?.let { it.elapsedNow() < missingFor } == true
    }

    fun loaded() = synchronized(lock) { missesInARow = 0 }

    fun failed(url: String) = synchronized(lock) {
        if (missing.remove(url) == null && missing.size >= Capacity) missing.remove(missing.keys.first())
        missing[url] = TimeSource.Monotonic.markNow()
        missesInARow++
        if (missesInARow >= MissesUntilPause) {
            missesInARow = 0
            pausedAt = TimeSource.Monotonic.markNow()
        }
    }

    /** For tests. */
    fun forget() = synchronized(lock) {
        originals.clear()
        missing.clear()
        missesInARow = 0
        pausedAt = null
    }
}
