package com.nuvio.app.features.debrid

import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.debrid.TorBoxMusicResult.NotConnected
import com.nuvio.app.features.debrid.TorBoxMusicResult.Pending
import com.nuvio.app.features.debrid.TorBoxMusicResult.Ready
import com.nuvio.app.features.debrid.TorBoxMusicResult.Unavailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal sealed interface TorBoxMusicResult {
    /** Temporary playback address. Keep in memory only, and out of logs and track metadata. */
    class Ready(val link: String) : TorBoxMusicResult
    data object Pending : TorBoxMusicResult
    data object Unavailable : TorBoxMusicResult
    data object NotConnected : TorBoxMusicResult
}

/** One cache per signed-in profile. The caller captures [owner] before doing any metadata lookup. */
internal object TorBoxMusicCache {
    // Holding the token after a profile switch must not retain old playback links.
    private class Session {
        val owner = Any()
        val store by lazy { TorBoxWebAudioStore() }
    }

    private val session = MutableStateFlow(Session())
    val owner: Any get() = session.value.owner

    private fun key(): String? = DebridSettingsRepository.snapshot()
        .takeIf { it.cloudLibraryEnabled }?.torboxApiKey?.takeIf { it.isNotBlank() }

    fun connected(): Boolean = key() != null
    fun forget() { session.value = Session() }
    fun invalidate(url: String) { session.value.store.invalidate(url) }

    /** The caller must have checked the track's license before requesting a copy. */
    suspend fun resolve(url: String, directUrl: String, owner: Any = this.owner): TorBoxMusicResult =
        lookup(url, directUrl, owner)

    /** Read only. Looking at a cache status never adds anything to the user's account. */
    suspend fun probe(url: String, owner: Any = this.owner): TorBoxMusicResult =
        lookup(url, null, owner)

    private suspend fun lookup(url: String, direct: String?, owner: Any): TorBoxMusicResult {
        val active = session.value.takeIf { it.owner === owner } ?: return NotConnected
        val token = key() ?: return NotConnected
        fun current() = session.value === active && token == key()
        val result = withContext(Dispatchers.Default) {
            active.store.lookup(url, direct, token, ::current)
        }
        return if (current()) result else NotConnected
    }
}

/**
 * Work is demand driven. A first lookup reads a lightweight index without file arrays.
 * Subsequent taps read only a known job, with a five-second minimum between checks.
 * No per-track background loops, no API key or signed URL on disk.
 */
internal class TorBoxWebAudioStore(
    private val page: suspend (String, Int, Int) -> TorboxResponse<List<WebAudioJob>> = TorboxApiClient::webAudioPage,
    private val add: suspend (String, String, String) -> TorboxResponse<WebAudioAdd> = TorboxApiClient::addWebAudio,
    private val item: suspend (String, Long) -> TorboxResponse<WebAudioJob> = TorboxApiClient::webAudioJob,
    private val download: suspend (String, String, String?) -> TorboxResponse<String> = TorboxApiClient::requestCloudWebDownloadLink,
    private val refresh: () -> Unit = {
        if (!CloudLibraryRepository.uiState.value.isRefreshing) CloudLibraryRepository.refresh()
    },
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private class Entry(val id: Long?, val result: TorBoxMusicResult, val until: TimeMark)
    private val entries = MutableStateFlow(emptyMap<String, Entry>())
    private val locks = Array(16) { Mutex() }
    private val indexLock = Mutex()
    private var index = mutableMapOf<String, Long>()
    private val indexExpiry = MutableStateFlow<TimeMark?>(null)
    private val refreshAfter = MutableStateFlow<TimeMark?>(null)
    private val postAfter = MutableStateFlow<TimeMark?>(null)

    fun invalidate(url: String) {
        val path = ArchiveAudioPath.of(url, null)?.path ?: return
        entries.update { map ->
            val old = map[path]
            if (old?.result is Ready) map + (path to Entry(old.id, Unavailable, clock.markNow())) else map
        }
    }

    private fun remember(path: String, entry: Entry) {
        entries.update { map ->
            val kept = if (map.size >= 128 && path !in map) map - map.keys.first() else map
            kept + (path to entry)
        }
    }

    suspend fun lookup(
        url: String,
        direct: String?,
        key: String,
        current: () -> Boolean,
    ): TorBoxMusicResult {
        val file = ArchiveAudioPath.of(url, direct) ?: return Unavailable
        return try {
            withTimeoutOrNull(12.seconds) {
                locks[file.path.hashCode() and locks.lastIndex].withLock {
                    if (!current()) return@withLock NotConnected
                    val previous = entries.value[file.path]
                    if (previous != null && !previous.until.hasPassedNow()) return@withLock previous.result
                    resolve(file, direct, key, previous?.id, current)
                }
            } ?: Unavailable
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // HTTP errors may include a URL containing TorBox credentials.
            Unavailable
        }.let { if (current()) it else NotConnected }
    }

    private suspend fun resolve(
        file: ArchiveAudioPath,
        direct: String?,
        key: String,
        known: Long?,
        current: () -> Boolean,
    ): TorBoxMusicResult {
        var id = known ?: existing(file, key, current)
        fun save(result: TorBoxMusicResult, duration: Duration): TorBoxMusicResult {
            if (!current()) return NotConnected
            remember(file.path, Entry(id, result, clock.markNow() + duration))
            return result
        }
        if (!current()) return NotConnected
        val job: WebAudioJob
        if (id == null) {
            if (direct == null || postAfter.value?.hasPassedNow() == false) return Unavailable
            // A cancellation or a lost response after POST must not immediately create a duplicate.
            save(Unavailable, 30.seconds)
            try {
                val response = add(key, direct, file.label)
                if (response.status == 429) postAfter.value = clock.markNow() + 1.minutes
                val data = response.value() ?: return Unavailable
                val postedId = data.id ?: data.details?.id ?: return save(Pending, 30.seconds)
                if (!current()) return NotConnected
                indexLock.withLock { index[file.path] = postedId }
                id = postedId
                job = data.details ?: return save(Pending, 5.seconds)
            } finally {
                // Only an uncertain POST forces a fresh index. A successful add updates one row.
                if (id == null) indexExpiry.value = null
            }
        } else {
            val response = item(key, id)
            if (response.status == 404) {
                indexExpiry.value = null
                id = null
                return save(Unavailable, 30.seconds)
            }
            job = response.value() ?: return save(Unavailable, 10.seconds)
        }
        if (!current()) return NotConnected
        if (id < 0 || job.id != id || job.failed || (!job.original.isNullOrBlank() && !file.matches(job.original))) {
            return save(Unavailable, 1.minutes)
        }
        if (!job.ready) return save(Pending, 5.seconds)
        val fileId = file.fileId(job) ?: return save(Unavailable, 30.seconds)
        val link = download(key, id.toString(), fileId.toString()).value()
        if (!current()) return NotConnected
        if (link == null || !link.startsWith("https://") || link.contains(key) || link.any { it <= ' ' }) {
            return save(Unavailable, 10.seconds)
        }
        val next = refreshAfter.value
        if (next?.hasPassedNow() != false && refreshAfter.compareAndSet(next, clock.markNow() + 20.seconds)) {
            refresh()
        }
        return save(Ready(link), 10.minutes)
    }

    private suspend fun existing(file: ArchiveAudioPath, key: String, current: () -> Boolean): Long? =
        indexLock.withLock {
            if (indexExpiry.value?.hasPassedNow() != false) {
                val rows = mutableMapOf<String, Long>()
                var offset = 0
                val size = 500
                do {
                    if (!current()) return null
                    // A failed/read-truncated listing cannot be treated as an empty account.
                    val jobs = checkNotNull(page(key, offset, size).value())
                    for (job in jobs) {
                        val id = job.id?.takeIf { it >= 0 } ?: continue
                        if (job.failed) continue
                        val path = if (!job.original.isNullOrBlank()) {
                            ArchiveAudioPath.fromAny(job.original)?.path
                        } else job.name?.takeIf { " - NM" in it }
                        if (path != null && (path !in rows || job.ready)) rows[path] = id
                    }
                    offset += jobs.size
                } while (jobs.size >= size)
                index = rows
                indexExpiry.value = clock.markNow() + 2.minutes
            }
            index[file.path] ?: index[file.label]
        }

    private fun <T> TorboxResponse<T>.value(): T? =
        body?.takeIf { isSuccessful && it.success == true }?.data
}
