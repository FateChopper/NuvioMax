package com.nuvio.app.features.media

import com.nuvio.app.features.cloud.CloudLibraryRepository
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** A source is a playable track, never a provider key or a resolved cloud link. */
internal data class MusicSource(val track: AudioTrack, val provider: String?, val offline: Boolean = false)

internal val AudioTrack.isCloudFile get() = url.startsWith("${CloudAudio.Scheme}://")
internal val AudioTrack.isAddonFile get() = url.startsWith("${EclipseAddons.Scheme}://")

internal fun AudioTrack.qualityRank(): Long =
    (if (lossless) 1L shl 48 else 0L) + (bitDepth.coerceIn(0, 64).toLong() shl 38) +
        (sampleRateHz.coerceIn(0, 1_536_000).toLong() shl 16) + bitrateKbps.coerceIn(0, 65535)

internal fun AudioTrack.qualityLabel(): String = listOfNotNull(
    audioFormat.takeIf(String::isNotBlank),
    bitDepth.takeIf { it > 0 }?.let { "$it bit" },
    sampleRateHz.takeIf { it > 0 }?.let { "${(it / 1000.0).toString().removeSuffix(".0")} kHz" },
    bitrateKbps.takeIf { it > 0 }?.let { "$it kbps" },
).joinToString(" · ")

internal const val DurationToleranceMs = 3_000L

/** Automatic switches are stricter than browsing. Keep the artist, recording and duration. */
internal class Recording(private val original: AudioTrack) {
    private val code = recordingCode(original.isrc)
    private val artist = label(original.artist)
    private val title = label(original.title)
    val nameKey: Pair<String, String>? get() = if (artist.isEmpty() || title.isEmpty()) null else artist to title

    fun matches(candidate: AudioTrack): Boolean {
        if (code != null) recordingCode(candidate.isrc)?.let { if (it != code) return false }
        if (candidate.url.isNotEmpty() && candidate.url == original.url &&
            candidate.title == original.title && candidate.artist == original.artist &&
            candidate.durationMs == original.durationMs) return true
        if (artist.isEmpty() || title.isEmpty()) return false
        if (artist != label(candidate.artist) || title != label(candidate.title)) return false
        return candidate.durationMs <= 0 || original.durationMs <= 0 ||
            kotlin.math.abs(original.durationMs - candidate.durationMs) <= DurationToleranceMs
    }

    private companion object {
        // Search strips notes and guest credits for discovery. Playback must preserve them,
        // along with word order and edition years. Only ignore punctuation, spacing and case.
        val separators = Regex("""[^\p{L}\p{N}]+""")
        fun label(value: String) = value.lowercase().replace(separators, " ").trim()
    }
}

/** A filename can match several recordings individually. Check the whole set before an automatic switch. */
internal class RecordingRange {
    private var code: String? = null
    private var shortest = Long.MAX_VALUE
    private var longest = 0L
    var differentCodes = false
        private set
    val differentLengths get() = longest - shortest > DurationToleranceMs
    val ambiguous get() = differentCodes || differentLengths

    fun include(track: AudioTrack) {
        recordingCode(track.isrc)?.let {
            if (code != null && it != code) differentCodes = true
            code = it
        }
        if (track.durationMs > 0) {
            shortest = minOf(shortest, track.durationMs)
            longest = maxOf(longest, track.durationMs)
        }
    }
}

internal fun List<MusicSource>.forPlayback(song: AudioTrack): List<MusicSource> {
    if (size < 2) return this
    val evidence = RecordingRange()
    for (source in this) {
        evidence.include(source.track)
        if (evidence.ambiguous) return filter { it.track.url == song.url }
    }
    return this
}

/** When a better copy has only a filename, keep what the listener selected for the next retry. */
internal fun AudioTrack.withRecordingOf(selected: AudioTrack): AudioTrack = copy(
    artworkUrl = artworkUrl ?: selected.artworkUrl,
    isrc = if (recordingCode(isrc) == null) selected.isrc else isrc,
    durationMs = durationMs.takeIf { it > 0 } ?: selected.durationMs,
)

internal fun rankedSources(song: AudioTrack, sources: List<MusicSource>, preferQuality: Boolean, manual: Boolean = false): List<MusicSource> {
    val recording = Recording(song)
    val matches = sources.filter { recording.matches(it.track) && (!it.track.isCatalogSong || it.offline) }
    return (if (manual) matches else matches.forPlayback(song))
        .sortedWith(compareByDescending<MusicSource> { if (preferQuality) it.track.qualityRank() else 0L }
            .thenByDescending { it.offline }.thenByDescending { it.track.isCloudFile })
        .distinctBy { it.track.url }.toList()
}

/** Search installed manifests concurrently with a process-wide bound. One failing provider cannot hide the rest. */
internal object MusicSources {
    private val slots = Semaphore(4)
    private class Entry(val options: List<MusicSource>, val at: TimeMark = TimeSource.Monotonic.markNow())

    // Keep evidence of conflicts even when a provider returns more than the cache limit.
    private fun bounded(sources: List<MusicSource>): List<MusicSource> {
        if (sources.size <= 24) return sources.toList()
        val codes = sources.asSequence().mapNotNull { source ->
            recordingCode(source.track.isrc)?.let { it to source }
        }.distinctBy { it.first }.take(2).map { it.second }.toList()
        val durations = sources.filter { it.track.durationMs > 0 }
        val evidence = codes + listOfNotNull(
            durations.minByOrNull { it.track.durationMs }, durations.maxByOrNull { it.track.durationMs },
        )
        return (sources.take(24 - evidence.size) + evidence).distinct()
    }

    private class Cache(val owner: Any) {
        val recent = MutableStateFlow<Map<String, Entry>>(emptyMap())
        val attempts = MutableStateFlow<Map<String, Attempt>>(emptyMap())
    }
    private val cache = MutableStateFlow<Cache?>(null)
    private fun activeCache(): Cache {
        val owner = CloudAudio.owner
        return cache.updateAndGet { current -> current?.takeIf { it.owner === owner } ?: Cache(owner) }!!
    }

    // Each pending lookup writes only to the session that started it, even after switching away and back.
    val session: Any get() = activeCache()
    fun clear() { cache.value = null }

    /** Opening Sources can re-rank results mid-song. Keep the actual attempt distinct from
     * those suggestions, including during preloading. Never keep a resolved playback URL here.
     */
    internal data class Attempt(val trackId: String, val virtualLink: String?, val isrc: String, val durationMs: Long) {
        fun anchor(song: AudioTrack) = song.copy(
            isrc = isrc.ifEmpty { song.isrc },
            durationMs = durationMs.takeIf { it > 0 } ?: song.durationMs,
        )
    }
    val attempts get() = activeCache().attempts.asStateFlow()

    fun markAttempt(catalogUrl: String, track: AudioTrack, owner: Any): Boolean {
        val current = activeCache()
        if (owner !== current) return false
        val attempt = Attempt(track.id, track.url.takeIf { track.isCloudFile || track.isAddonFile },
            recordingCode(track.isrc).orEmpty(), track.durationMs)
        current.attempts.update { previous ->
            val next = LinkedHashMap(previous)
            next.remove(catalogUrl)
            next[catalogUrl] = attempt
            if (next.size > 8) next.remove(next.keys.first())
            next
        }
        return true
    }

    private fun remembered(song: AudioTrack): List<MusicSource> {
        val entry = activeCache().recent.value[song.url] ?: return emptyList()
        if (entry.at.elapsedNow() > 5.minutes) return emptyList()
        val recording = Recording(song)
        return entry.options.filter { recording.matches(it.track) }
    }

    fun cached(song: AudioTrack, manual: Boolean = false): List<MusicSource> {
        val matches = remembered(song)
        val choices = if (manual) matches else matches.forPlayback(song)
        return if (MediaRepository.library.value.losslessOnly) choices.filter { it.track.lossless } else choices
    }

    fun remember(song: AudioTrack, sources: List<MusicSource>, owner: Any = session) {
        rememberGroups(mapOf(song.url to sources), owner)
    }

    fun rememberGroups(groups: Map<String, List<MusicSource>>, owner: Any) {
        val current = activeCache()
        if (groups.isEmpty() || current !== owner) return
        current.recent.update { previous ->
            val next = LinkedHashMap(previous)
            for ((url, sources) in groups) {
                if (sources.isEmpty()) continue
                val entry = Entry(bounded(sources))
                for (key in (listOf(url) + sources.map { it.track.url }).distinct().take(12)) {
                    next.remove(key)
                    next[key] = entry
                }
                while (next.size > 160) next.remove(next.keys.first())
            }
            next
        }
    }

    fun label(track: AudioTrack, library: MediaLibrary): String? {
        val provider = track.url.substringAfter("://", "").substringBefore('/')
        return when {
            track.isCloudFile -> provider.decodeURLPart().let { if (it.equals("torbox", true)) "TorBox" else it }
            track.isAddonFile -> library.addons.firstOrNull { it.id == provider.decodeURLPart() }?.name
            track.id.startsWith(EclipseAddons.IdPrefix) -> library.addons
                .filter { track.id.startsWith("${EclipseAddons.IdPrefix}${it.id}/") }
                .maxByOrNull { it.id.length }?.name
            track.id.startsWith("audius:") -> "Audius"
            track.id.startsWith("openverse:") -> "Openverse"
            track.id.startsWith("openaudio:") -> "Open Audio"
            track.url.startsWith("https://archive.org/") -> "Internet Archive"
            else -> null
        }
    }

    /** Bound every provider separately. A slow sibling cannot discard a completed high-quality match. */
    suspend fun collect(
        addons: List<MusicAddon>,
        timeoutMs: Long,
        onMissed: () -> Unit,
        lookup: suspend (MusicAddon) -> List<MusicSource>,
    ): List<MusicSource> = coroutineScope {
        val results = addons.map { addon ->
            async {
                try {
                    withTimeoutOrNull(timeoutMs) { slots.withPermit { lookup(addon) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll()
        if (results.any { it == null }) onMissed()
        results.filterNotNull().flatten()
    }

    suspend fun fromAddons(
        song: AudioTrack,
        addons: List<MusicAddon>,
        onMissed: () -> Unit = {},
        timeoutMs: Long = 4_000L,
    ): List<MusicSource> {
        val query = "${song.artist} ${song.title}".trim()
        val recording = Recording(song)
        val providers = addons.filter { !it.books && (it.searchable || it.resolvesIsrc && song.isrc.isNotBlank()) }
        return collect(providers, timeoutMs, onMissed) { addon ->
            val exact = if (addon.resolvesIsrc) MediaCatalog.addons.resolveRecording(addon, song) else null
            when {
                exact != null -> listOf(MusicSource(exact, addon.name))
                !addon.searchable -> emptyList()
                else -> MediaCatalog.search(addon, query).flatMap { it.songs }.filter(recording::matches)
                    .map { MusicSource(it, addon.name) }
            }
        }
    }

    suspend fun choices(song: AudioTrack, timeoutMs: Long = 4_000L, manual: Boolean = false): List<MusicSource> = withContext(Dispatchers.Default) {
        val owner = session
        val library = MediaRepository.library.value
        val profile = MediaRepository.profile
        val cloud = CloudLibraryRepository.uiState.value
        val recording = Recording(song)
        val known = buildList {
            addAll(remembered(song).filterNot { it.offline })
            if (!song.isCatalogSong && (!song.isAddonFile || label(song, library) != null)) add(MusicSource(song, label(song, library)))
            for (copy in library.downloads) {
                if (copy.done && recording.matches(copy.track) && AudioDownloads.file(copy.track.url) != null) {
                    add(MusicSource(copy.track, label(copy.track, library), offline = true))
                }
            }
            CloudAudio.musicIn(cloud).matches(song).forEach { add(MusicSource(it, label(it, library))) }
        }
        val others = library.addons.filterNot { song.id.startsWith("${EclipseAddons.IdPrefix}${it.id}/") }
        var missed = false
        val candidates = known + fromAddons(song, others, { missed = true }, timeoutMs)
        if (owner !== session || profile != MediaRepository.profile || library.addons != MediaRepository.library.value.addons) return@withContext emptyList()
        val matches = rankedSources(song, candidates, library.lossless || library.losslessOnly, manual = true)
        remember(song, matches, owner)
        val choices = if (manual) matches else matches.forPlayback(song)
        val allowed = if (library.losslessOnly) choices.filter { it.track.lossless } else choices
        if (allowed.isEmpty() && missed) error("Some providers did not respond")
        allowed
    }
}
