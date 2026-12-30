package com.nuvio.app.features.media

import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** How far a download is. [part] is null while its length is unknown. */
internal data class DownloadProgress(val part: Float? = null, val failed: Boolean = false)

/**
 * Keeps on the phone what its maker or the user may keep: files in the user's own cloud, songs and books whose makers give
 * them away, podcasts, and torrents the user added. One after the other, while the app runs; what is left goes on when it starts again.
 */
internal object AudioDownloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutableProgress = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    // The job, not just the profile number, identifies this run after switching away and back.
    private var working: Job? = null
    private class Write(val worker: Job, var discard: Boolean = false)
    private val writes = mutableMapOf<String, Write>()

    /** By the id of the track, of those that are not done. */
    val progress: StateFlow<Map<String, DownloadProgress>> = mutableProgress.asStateFlow()

    fun canKeep(track: AudioTrack): Boolean = when {
        track.isCatalogSong -> SongFinder.inCloud(track) != null
        else -> track.mayKeep || track.isEpisode || track.url.startsWith("${CloudAudio.Scheme}://") || track.url.startsWith(CloudCopies.Downloads) ||
            track.url.startsWith("${P2pAudio.Scheme}://") && P2pAudio.allowed
    }

    fun add(tracks: List<AudioTrack>, source: AudioCollection? = null) = synchronized(mediaLock) {
        val wanted = tracks.filter(::canKeep)
        MediaRepository.addDownloads(wanted, source?.takeIf { it.kind.isSpoken })
        val again = wanted.map { it.id }.toSet()
        mutableProgress.value = mutableProgress.value.filterNot { it.key in again && it.value.failed }
        start()
    }

    fun retry(trackIds: Set<String>) = synchronized(mediaLock) {
        mutableProgress.value = mutableProgress.value - trackIds
        start()
    }

    fun remove(tracks: List<AudioTrack>) = synchronized(mediaLock) {
        val profile = MediaRepository.profile ?: return@synchronized
        val ids = tracks.map { it.id }.toSet()
        // The same song may have another address by now, such as that of its lossless copy.
        val addresses = MediaRepository.library.value.downloads.map { it.track }.filter { it.id in ids }.map { it.url }
        stop()
        MediaRepository.removeDownloads(ids)
        addresses.forEach { url ->
            val name = fileName(profile, url)
            writes[name]?.discard = true
            AudioFiles.delete(name)
        }
        start()
    }

    /** Where the audio of [url] is on this phone; null when it is not. */
    fun file(url: String): String? = synchronized(mediaLock) {
        val profile = MediaRepository.profile ?: return@synchronized null
        if (MediaRepository.library.value.downloads.none { it.done && it.track.url == url }) return@synchronized null
        AudioFiles.address(fileName(profile, url))
    }

    private fun nextTrack() = MediaRepository.library.value.downloads.firstOrNull {
        !it.done && mutableProgress.value[it.track.id]?.failed != true
    }?.track

    fun start() = synchronized(mediaLock) {
        val profile = MediaRepository.profile ?: return@synchronized
        if (working?.isActive == true || nextTrack() == null) return@synchronized
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val worker = coroutineContext.job
            while (true) {
                val track = synchronized(mediaLock) {
                    if (working !== worker) return@launch
                    // Become idle under the same lock as add(), so a new track cannot miss its worker.
                    nextTrack().also { if (it == null) working = null }
                } ?: break
                fetch(track, profile, worker)
            }
        }
        working = job
        job.start()
        Unit
    }

    fun stop() = synchronized(mediaLock) {
        working?.cancel()
        working = null
        mutableProgress.value = emptyMap()
    }

    fun forgetProfile(profile: Int) = deleteFiles("$profile-")

    fun forgetAll() = deleteFiles("")

    private fun deleteFiles(prefix: String) = synchronized(mediaLock) {
        writes.forEach { (name, write) -> if (name.startsWith(prefix)) write.discard = true }
        AudioFiles.deleteAll(prefix)
    }

    private fun report(worker: Job, id: String, value: DownloadProgress) = synchronized(mediaLock) {
        worker.ensureActive()
        if (working === worker && mutableProgress.value[id] != value) {
            mutableProgress.value = mutableProgress.value + (id to value)
        }
    }

    private suspend fun fetch(track: AudioTrack, profile: Int, worker: Job) {
        val id = track.id
        report(worker, id, DownloadProgress())
        repeat(Tries) { attempt ->
            try {
                withLink(track.url) { link ->
                    save(worker, fileName(profile, track.url), link) { part ->
                        // Often enough for the eye.
                        val shown = part?.let { (it * 50).toInt() / 50f }
                        report(worker, id, DownloadProgress(shown))
                    }
                }
                synchronized(mediaLock) {
                    if (working !== worker || MediaRepository.profile != profile) return
                    MediaRepository.downloaded(id)
                    mutableProgress.value = mutableProgress.value - id
                }
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (attempt < Tries - 1) delay(4_000L * (attempt + 1))
            }
        }
        report(worker, id, DownloadProgress(failed = true))
    }

    // A cancelled network read can return late. Only a download for this exact file needs to wait.
    private suspend fun save(worker: Job, name: String, link: String, progress: (Float?) -> Unit) {
        val write = Write(worker)
        while (true) {
            val previous = synchronized(mediaLock) {
                worker.ensureActive()
                writes[name]?.worker.also { if (it == null) writes[name] = write }
            } ?: break
            previous.join()
        }
        try {
            AudioFiles.save(name, link, progress)
        } finally {
            synchronized(mediaLock) {
                writes.remove(name)
                if (write.discard) AudioFiles.delete(name)
            }
        }
    }

    private suspend fun withLink(url: String, use: suspend (link: String) -> Unit) =
        if (url.startsWith("${P2pAudio.Scheme}://")) P2pAudio.withStream(url, use) else use(link(url))

    private suspend fun link(url: String): String = when {
        url.startsWith("${CloudAudio.Scheme}://") -> CloudAudio.link(url)
        url.startsWith("$CatalogSongScheme://") -> SongFinder.inCloud(url)?.let { CloudAudio.link(it.url) } ?: throw TrackUnavailable("No longer in the cloud")
        else -> CloudCopies.best(url)
    }

    private const val Tries = 3
}

/** A name of its own for each address, and for each profile. */
internal fun fileName(profile: Int, url: String): String {
    var hash = -3750763034362895579L
    for (byte in url.encodeToByteArray()) hash = (hash xor (byte.toLong() and 0xff)) * 1099511628211L
    return "$profile-${hash.toULong().toString(16)}"
}
