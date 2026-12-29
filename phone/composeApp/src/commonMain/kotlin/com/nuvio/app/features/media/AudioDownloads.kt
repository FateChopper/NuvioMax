package com.nuvio.app.features.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    private var working: Job? = null

    /** By the id of the track, of those that are not done. */
    val progress: StateFlow<Map<String, DownloadProgress>> = mutableProgress.asStateFlow()

    fun canKeep(track: AudioTrack): Boolean = when {
        track.isCatalogSong -> SongFinder.inCloud(track) != null
        else -> track.mayKeep || track.isEpisode || track.url.startsWith("${CloudAudio.Scheme}://") || track.url.startsWith(CloudCopies.Downloads) ||
            track.url.startsWith("${P2pAudio.Scheme}://") && P2pAudio.allowed
    }

    fun add(tracks: List<AudioTrack>, source: AudioCollection? = null) {
        val wanted = tracks.filter(::canKeep)
        MediaRepository.addDownloads(wanted, source?.takeIf { it.kind.isSpoken })
        val again = wanted.map { it.id }.toSet()
        mutableProgress.update { all -> all.filterNot { it.key in again && it.value.failed } }
        start()
    }

    fun retry(trackIds: Set<String>) {
        mutableProgress.update { it - trackIds }
        start()
    }

    fun remove(tracks: List<AudioTrack>) {
        val profile = MediaRepository.profile ?: return
        val ids = tracks.map { it.id }.toSet()
        // The same song may have another address by now, such as that of its lossless copy.
        val addresses = MediaRepository.library.value.downloads.map { it.track }.filter { it.id in ids }.map { it.url }
        MediaRepository.removeDownloads(ids)
        stop()
        addresses.forEach { AudioFiles.delete(fileName(profile, it)) }
        start()
    }

    /** Where the audio of [url] is on this phone; null when it is not. */
    fun file(url: String): String? {
        val profile = MediaRepository.profile ?: return null
        if (MediaRepository.library.value.downloads.none { it.done && it.track.url == url }) return null
        return AudioFiles.address(fileName(profile, url))
    }

    fun start() {
        if (working?.isActive == true) return
        val profile = MediaRepository.profile ?: return
        working = scope.launch {
            while (true) {
                val next = MediaRepository.library.value.downloads.firstOrNull { !it.done && mutableProgress.value[it.track.id]?.failed != true } ?: break
                fetch(next.track, profile)
            }
        }
    }

    fun stop() {
        working?.cancel()
        working = null
        mutableProgress.value = emptyMap()
    }

    fun forgetProfile(profile: Int) = AudioFiles.deleteAll("$profile-")

    fun forgetAll() = AudioFiles.deleteAll("")

    private suspend fun fetch(track: AudioTrack, profile: Int) {
        val id = track.id
        mutableProgress.update { it + (id to DownloadProgress()) }
        repeat(Tries) { attempt ->
            try {
                withLink(track.url) { link ->
                    AudioFiles.save(fileName(profile, track.url), link) { part ->
                        // Often enough for the eye.
                        val shown = part?.let { (it * 50).toInt() / 50f }
                        mutableProgress.update { if (id in it) it + (id to DownloadProgress(shown)) else it }
                    }
                }
                if (MediaRepository.profile == profile) MediaRepository.downloaded(id)
                mutableProgress.update { it - id }
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (attempt < Tries - 1) delay(4_000L * (attempt + 1))
            }
        }
        mutableProgress.update { it + (id to DownloadProgress(failed = true)) }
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
