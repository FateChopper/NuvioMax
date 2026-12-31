package com.nuvio.app.features.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryPlaybackResult
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.supports
import io.ktor.http.decodeURLPart
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The music and audiobooks the user has put in their own cloud account, such as TorBox. */
internal object CloudAudio {
    const val IdPrefix = "cloud:"

    /** The address of a cloud file until it plays. The real one holds for a few hours only, so it is never kept. */
    const val Scheme = "nuvio-cloud"
    private class Session(val profile: Int?, val account: Any) {
        val owner = Any()
        val links = MutableStateFlow(mapOf<String, Pair<TimeMark, String>>())
    }
    private val session = MutableStateFlow<Session?>(null)

    private val music = MutableStateFlow<CloudMusic?>(null)

    fun reset() {
        session.value = null
        music.value = null
    }

    /** Cloud snapshots are immutable. Reuse one index for lists, searches, playback and recovery. */
    fun musicIn(cloud: CloudLibraryUiState): CloudMusic = music.updateAndGet { previous ->
        previous?.takeIf { it.cloud === cloud } ?: CloudMusic(cloud)
    }!!

    private fun activeSession(): Session {
        val account = DebridSettingsRepository.uiState.value
        val profile = MediaRepository.profile
        return session.updateAndGet { existing ->
            existing?.takeIf { it.profile == profile && it.account === account } ?: Session(profile, account)
        }!!
    }

    /** Opaque lifetime for lookups. Consumers never retain the cloud settings or keys. */
    val owner: Any get() = activeSession().owner

    fun invalidate(url: String) {
        session.value?.links?.update { it - url }
    }

    suspend fun tracks(collectionId: String): List<AudioTrack> {
        CloudLibraryRepository.ensureLoaded()
        val cloud = CloudLibraryRepository.uiState.first { it.isLoaded && !it.isRefreshing }
        return cloud.providers.firstNotNullOfOrNull { provider ->
            provider.items.firstOrNull { IdPrefix + it.stableKey == collectionId }
        }?.audioTracks().orEmpty()
    }

    fun trackUrl(item: CloudLibraryItem, file: CloudLibraryFile): String =
        "$Scheme://" + listOf(item.providerId, item.type.name, item.id, file.stableKey).joinToString("/") { it.encodeURLPathPart() }

    /** Where the file behind [url] can be played now. */
    suspend fun link(url: String): String {
        val current = activeSession()
        current.links.value[url]?.let { (since, link) -> if (since.elapsedNow() < LinkLife) return link }
        val link = when (val result = resolve(url)) {
            is CloudLibraryPlaybackResult.Success -> result.url
            is CloudLibraryPlaybackResult.Failed -> {
                val message = result.message ?: "No link for this cloud file"
                throw if (result.fileOnly) CloudFileMissing(message) else IllegalStateException(message)
            }
            else -> error("The cloud account is not connected")
        }
        check(activeSession() === current) { "Cloud account changed" }
        current.links.update { values ->
            val retained = values.entries.filter { it.value.first.elapsedNow() < LinkLife }.takeLast(63).associate { it.toPair() }
            retained + (url to (TimeSource.Monotonic.markNow() to link))
        }
        return link
    }

    private suspend fun resolve(url: String): CloudLibraryPlaybackResult {
        val parts = url.removePrefix("$Scheme://").split('/').map { it.decodeURLPart() }
        val type = CloudLibraryItemType.entries.firstOrNull { it.name == parts.getOrNull(1) }
        if (parts.size != 4 || type == null) return CloudLibraryPlaybackResult.NotPlayable
        val (provider, _, itemId, fileId) = parts
        val known = CloudLibraryRepository.uiState.value.providers.firstNotNullOfOrNull { group ->
            group.items.firstOrNull { it.providerId == provider && it.type == type && it.id == itemId }
        }
        val file = known?.files?.firstOrNull { it.stableKey == fileId } ?: CloudLibraryFile(id = fileId, name = "")
        return CloudLibraryRepository.resolvePlayback(
            known ?: CloudLibraryItem(provider, provider, itemId, type, name = ""),
            // To the cloud library, only films are playable. A link it already has may be as old as the list.
            file.copy(playable = true, playbackUrl = null),
        )
    }

    private val LinkLife = 30.minutes
}

internal sealed interface CloudShelf {
    data object Loading : CloudShelf
    data object NotConnected : CloudShelf
    data object Failed : CloudShelf

    /** Albums and books, and the songs that came as a single file. */
    data class Ready(val collections: List<AudioCollection>, val songs: List<AudioTrack>) : CloudShelf
}

@Composable
internal fun rememberCloudShelf(kind: AudioKind, library: MediaLibrary): CloudShelf {
    val cloud by CloudLibraryRepository.uiState.collectAsStateWithLifecycle()
    val settings by remember {
        DebridSettingsRepository.ensureLoaded()
        DebridSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    LaunchedEffect(settings.cloudLibraryEnabled, settings.providerApiKeys) { CloudLibraryRepository.ensureLoaded() }
    val snapshot = cloud
    if (!snapshot.isLoaded || !snapshot.isEnabled || snapshot.providers.all { it.items.isEmpty() }) return snapshot.shelf(kind)
    val known = remember(library.cloudCopies, library.collections, library.books) { library.archiveItems }
    // Folder parsing and format selection need not block the first frame. The refresh flag alone
    // doesn't change an existing shelf. A new snapshot gets its own state, including on sign-out.
    var shelf by remember(snapshot.providers, kind, known) { mutableStateOf<CloudShelf>(CloudShelf.Loading) }
    LaunchedEffect(snapshot.providers, kind, known) {
        shelf = withContext(Dispatchers.Default) { snapshot.shelf(kind, known) }
    }
    return shelf
}

/** Whether a cloud account is connected, known before anything of it has loaded. */
@Composable
internal fun rememberCloudConnected(): Boolean {
    val settings by remember {
        DebridSettingsRepository.ensureLoaded()
        DebridSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    return settings.cloudLibraryEnabled && DebridProviders.configuredServices(settings).any { it.provider.supports(DebridProviderCapability.CloudLibrary) }
}

/** What the cloud holds of [kind]. An item that is one of [known] shows as that, with its cover and names. */
internal fun CloudLibraryUiState.shelf(kind: AudioKind, known: List<AudioCollection> = emptyList()): CloudShelf {
    val empty = providers.all { it.items.isEmpty() }
    if (!isLoaded || isRefreshing && empty) return CloudShelf.Loading
    if (!isEnabled || !hasConnectedProvider) return CloudShelf.NotConnected
    if (empty && providers.any { it.errorMessage != null }) return CloudShelf.Failed

    // Visit each provider's files once. A complete copy from any provider wins, and saved
    // albums keep their metadata and original order even when providers return different orders.
    val names = known.mapTo(hashSetOf()) { it.id.lowercase() }
    val complete = hashSetOf<String>()
    val collections = mutableListOf<AudioCollection>()
    val single = mutableListOf<AudioTrack>()
    for (provider in providers) for (item in provider.items) {
        if (names.isNotEmpty()) {
            val name = item.name.trim().lowercase()
            if (name in names) {
                if (item.isWhole) complete.add(name)
                continue
            }
        }
        val files = item.audioFiles()
        if (item.audioKind(files) != kind) continue
        if (kind == AudioKind.Music && files.size == 1) single += item.audioTracks(files)
        else collections += item.audioCollection(kind, files)
    }
    val copies = known.filter { it.kind == kind && it.id.lowercase() in complete }
    return CloudShelf.Ready(if (copies.isEmpty()) collections else copies + collections, single)
}

/** Build only what the current screen needs. Grouping by title avoids scanning a whole library for one track. */
internal class CloudMusic(val cloud: CloudLibraryUiState) {
    private class Index {
        val listed = mutableListOf<AudioTrack>()
        val copies = mutableMapOf<String, List<AudioTrack>>()
    }

    // Browsing keeps one entry per song. The Sources sheet and recovery also need the
    // other files in the same TorBox item, including file 0 when a FLAC is preferred.
    private val index by lazy {
        val result = Index()
        val variants = mutableMapOf<String, List<CloudLibraryFile>>()
        for (provider in cloud.providers) for (item in provider.items) {
            variants.clear()
            val files = item.audioFiles(variants)
            if (item.audioKind(files) != AudioKind.Music) continue
            val tracks = item.audioTracks(files)
            result.listed.addAll(tracks)
            if (variants.isEmpty()) continue
            for (track in tracks) {
                val others = variants[track.id] ?: continue
                result.copies[track.url] = others.map { file ->
                    track.copy(
                        id = item.trackId(file),
                        url = CloudAudio.trackUrl(item, file),
                        lossless = file.extension() in LosslessTypes,
                        audioFormat = file.extension().uppercase(),
                    )
                }
            }
        }
        result
    }
    val songs: List<AudioTrack> get() = index.listed

    // Search results from each provider trigger a new merge. Keep just the current local query.
    private val lastSearch = MutableStateFlow<Pair<String, List<AudioTrack>>?>(null)

    fun search(query: String): List<AudioTrack> {
        if (query.isBlank()) return songs
        // Appending characters can only narrow an all-terms match. Edits elsewhere (including
        // deleting the last character) start from the full snapshot again.
        val previous = lastSearch.value
        if (previous != null && previous.first.equals(query, ignoreCase = true)) return previous.second
        val candidates = if (previous != null && query.startsWith(previous.first, ignoreCase = true)) previous.second else songs
        val terms = query.split(' ').filter(String::isNotEmpty)
        val results = candidates.filter { song ->
            val text = "${song.title} ${song.artist}"
            terms.all { text.contains(it, ignoreCase = true) }
        }
        lastSearch.value = query to results
        return results
    }

    private val titles by lazy { songs.groupBy { words(it.title) } }
    private val answers = MutableStateFlow(emptyMap<AudioTrack, List<AudioTrack>>())

    fun matches(song: AudioTrack): List<AudioTrack> {
        answers.value[song]?.let { return it }
        val recording = Recording(song)
        val found = buildList {
            for (track in titles[words(song.title)].orEmpty()) {
                if (!recording.matches(track)) continue
                add(track)
                addAll(index.copies[track.url].orEmpty())
            }
        }
        answers.update { previous ->
            (if (previous.size >= 256) emptyMap() else previous) + (song to found)
        }
        return found
    }
}

internal fun CloudLibraryUiState.songs(): List<AudioTrack> = CloudAudio.musicIn(this).songs

/** Null when this is not something to listen to: a film with its theme tune is still a film. */
private fun CloudLibraryItem.audioKind(audio: List<CloudLibraryFile>): AudioKind? {
    if (audio.isEmpty() || (progressFraction ?: 1f) < 1f || files.count { it.playable } >= audio.size) return null
    return if (audio.any { it.extension() == "m4b" } || BookName.containsMatchIn(name)) AudioKind.Book else AudioKind.Music
}

private fun CloudLibraryItem.trackId(file: CloudLibraryFile) = "${CloudAudio.IdPrefix}$stableKey/${file.stableKey}"

/** Prefer lossless, then size, with alternate formats retained only for source selection.
 * Identically named files may belong to separate discs, so leave those groups intact.
 */
private fun CloudLibraryItem.audioFiles(variants: MutableMap<String, List<CloudLibraryFile>>? = null): List<CloudLibraryFile> {
    val audio = files.filter { it.id != null && !it.playable && (it.extension() in AudioExtensions || it.mimeType?.startsWith("audio/") == true) }
    if (audio.size < 2) return audio
    val bySong = audio.groupBy { it.name.substringBeforeLast('.').replace(Quality, "").lowercase() }
    if (bySong.size == audio.size) return audio
    val best = compareBy<CloudLibraryFile> { it.extension() in LosslessTypes }.thenBy { it.sizeBytes ?: 0 }
    val hidden = mutableSetOf<CloudLibraryFile>()
    for (versions in bySong.values) {
        if (versions.size == 1 || versions.distinctBy { it.name.lowercase() }.size < versions.size) continue
        val primary = versions.maxWith(best)
        val others = versions.filter { it.stableKey != primary.stableKey }
        hidden.addAll(others)
        variants?.put(trackId(primary), others)
    }
    return audio.filterNot { it in hidden }
}

private fun CloudLibraryFile.extension() = name.substringAfterLast('.', "").lowercase()

internal fun CloudLibraryItem.audioCollection(): AudioCollection {
    val files = audioFiles()
    return audioCollection(audioKind(files) ?: AudioKind.Music, files)
}

private fun CloudLibraryItem.audioCollection(kind: AudioKind, files: List<CloudLibraryFile>): AudioCollection {
    val (creator, title) = albumName(name)
    val lossless = files.isNotEmpty() && files.all { it.extension() in LosslessTypes }
    return AudioCollection(CloudAudio.IdPrefix + stableKey, kind, title, creator, lossless = lossless)
}

internal fun CloudLibraryItem.audioTracks(): List<AudioTrack> = audioTracks(audioFiles())

private fun CloudLibraryItem.audioTracks(files: List<CloudLibraryFile>): List<AudioTrack> {
    val creator = albumName(name).first
    val tracks = files.map { file ->
        // A song on its own has no number, so "99 Red Kites" keeps its own.
        val (place, title) = if (files.size == 1) null to spaced(file.name.substringBeforeLast('.')) else trackName(file.name)
        val parts = title.split(" - ", limit = 2)
        val named = parts.size == 2 && (creator.isEmpty() || parts[0].equals(creator, ignoreCase = true))
        place to AudioTrack(
            id = trackId(file),
            title = if (named) parts[1] else title,
            artist = if (named) parts[0] else creator,
            url = CloudAudio.trackUrl(this, file),
            lossless = file.extension() in LosslessTypes,
            audioFormat = file.extension().uppercase(),
        )
    }
    // Discs that each start at 1 without saying so are left in the order of the cloud.
    val places = tracks.mapNotNull { it.first }
    val numbered = places.size == tracks.size && places.toSet().size == places.size
    return (if (numbered) tracks.sortedBy { it.first } else tracks).map { it.second }
}

/** The maker and title in a name such as "Mira Vale - Paper Lanterns (2019) [FLAC]". */
internal fun albumName(name: String): Pair<String, String> {
    val bare = spaced(if (name.substringAfterLast('.', "").lowercase() in AudioExtensions) name.substringBeforeLast('.') else name)
        .replace(Tags, " ").replace(Spaces, " ").trim().ifEmpty { name }
    val parts = bare.split(" - ", limit = 2).map(String::trim)
    return if (parts.size == 2 && parts.none(String::isEmpty)) parts[0] to parts[1] else "" to bare
}

/** The place and title in a file name such as "1-03 Slow Tide.flac" or "03. Slow Tide.mp3". */
internal fun trackName(file: String): Pair<Int?, String> {
    val bare = spaced(file.substringBeforeLast('.')).trim()
    val number = TrackNumber.find(bare) ?: return null to bare
    val (disc, track) = number.destructured
    val title = bare.substring(number.range.last + 1).trim().ifEmpty { bare }
    return (disc.ifEmpty { "0" }.toInt() * 1000 + track.toInt()) to title
}

private fun spaced(name: String) = if (' ' in name) name else name.replace('_', ' ')

private val AudioExtensions = setOf("mp3", "flac", "m4a", "m4b", "aac", "ogg", "oga", "opus", "wav")
private val BookName = Regex("audio ?book|unabridged|librivox", RegexOption.IGNORE_CASE)
private val Quality = Regex("_(?:64kb|128kb|vbr)$", RegexOption.IGNORE_CASE)
private val Tags = Regex("\\[[^]]*]|\\{[^}]*\\}|\\((?:[^)]*\\b(?:flac|mp3|aac|web|cd|vinyl|320|v0|kbps|lossless)\\b[^)]*)\\)", RegexOption.IGNORE_CASE)
private val Spaces = Regex("\\s+")
private val TrackNumber = Regex("^(?:(\\d{1,2})[-.])?(\\d{1,3})(?:\\s*[-.)]\\s*|\\s+)(?=\\S)")

/** The cloud account works, but it has no link for this one file. */
internal class CloudFileMissing(message: String) : IllegalStateException(message)
