package com.nuvio.app.features.media

import com.nuvio.app.features.debrid.TorBoxMusicResult
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

internal enum class DiscoveryState { Saving, Queued, Saved, Failed }

/**
 * A profile's recent plays. Browsing and preloading never submit work. Playback always has the
 * original URL while TorBox is busy. Temporary URLs stay inside this session, away from MediaLibrary.
 */
internal class DiscoveryTransfers(
    parent: CoroutineScope,
    private val current: () -> Boolean,
    private val submit: suspend (AudioTrack) -> TorBoxMusicResult,
    private val probe: suspend (String) -> TorBoxMusicResult,
) {
    private class Entry {
        var task: Job? = null
        var link: String? = null
        var used = false
        var updated = TimeSource.Monotonic.markNow()
    }

    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private val slots = Semaphore(2)
    private val entries = MutableStateFlow<Map<String, Entry>>(emptyMap())
    private val states = MutableStateFlow<Map<String, DiscoveryState>>(emptyMap())

    fun state(url: String): DiscoveryState? = if (current()) states.value[url] else null
    fun observe(url: String) = states.map { state(url) }.distinctUntilChanged()

    // Entry fields and jobs are owned by the UI and player threads. No I/O inside this lock.
    private val lock = SynchronizedObject()
    private inline fun <T> locked(action: () -> T) = synchronized(lock) { action() }

    fun start(track: AudioTrack) {
        if (!current() || !scope.isActive) return
        val url = track.url
        locked {
            val existing = entries.value[url]
            if (existing != null && (existing.task?.isActive == true ||
                existing.link != null && existing.updated.elapsedNow().inWholeSeconds < LinkLifetime)) return
            val entry = Entry()
            val next = LinkedHashMap(entries.value)
            next.remove(url)
            if (next.size >= MaxEntries) {
                val oldest = next.keys.first()
                next.remove(oldest)?.task?.cancel()
                states.update { it - oldest }
            }
            next[url] = entry
            entries.value = next
            states.update { it + (url to DiscoveryState.Saving) }
            entry.task = scope.launch { transfer(track, entry) }
        }
    }

    private suspend fun transfer(track: AudioTrack, entry: Entry) {
        val url = track.url
        suspend fun request(call: suspend () -> TorBoxMusicResult): TorBoxMusicResult = slots.withPermit {
            if (!current()) return@withPermit TorBoxMusicResult.NotConnected
            withTimeoutOrNull(16_000) { call() } ?: TorBoxMusicResult.Unavailable
        }
        try {
            var result = request { submit(track) }
            // Never repeat a create while polling. Leave long-running jobs to the cloud.
            for (pause in PollIntervals) {
                if (result != TorBoxMusicResult.Pending) break
                publish(url, entry, DiscoveryState.Queued)
                delay(pause)
                result = request { probe(url) }
            }
            when (val final = result) {
                is TorBoxMusicResult.Ready -> publish(url, entry, DiscoveryState.Saved, final.link)
                TorBoxMusicResult.Pending -> publish(url, entry, DiscoveryState.Queued)
                TorBoxMusicResult.NotConnected, TorBoxMusicResult.Unavailable -> publish(url, entry, DiscoveryState.Failed)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            publish(url, entry, DiscoveryState.Failed)
        }
    }

    private fun publish(url: String, entry: Entry, status: DiscoveryState, link: String? = null) {
        if (!current()) return
        locked {
            if (entries.value[url] !== entry) return
            entry.updated = TimeSource.Monotonic.markNow()
            entry.link = link
            states.update { it + (url to status) }
        }
    }

    /** Called on the media loader. No network, disk, stream switching mid-read or delays. */
    fun playable(url: String): String? {
        if (url !in entries.value || !current()) return null
        return locked {
            val entry = entries.value[url] ?: return@locked null
            val link = entry.link?.takeIf { entry.updated.elapsedNow().inWholeSeconds < LinkLifetime }
            entry.used = link != null
            link ?: url
        }
    }

    fun retryDirect(url: String): Boolean = locked {
        val entry = entries.value[url] ?: return@locked false
        if (!entry.used) return@locked false
        entry.link = null
        entry.used = false
        true
    }

    fun clear() {
        scope.cancel()
        locked {
            entries.value = emptyMap()
            states.value = emptyMap()
        }
    }

    private companion object {
        const val MaxEntries = 24
        const val LinkLifetime = 240
        val PollIntervals = longArrayOf(6_000, 10_000, 20_000, 30_000)
    }
}
