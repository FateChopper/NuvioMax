package com.nuvio.app.features.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.debrid.CloudSource
import com.nuvio.app.features.debrid.magnetHash
import com.nuvio.app.features.p2p.P2pConsentDialog
import com.nuvio.app.features.p2p.P2pDownloadStream
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.p2p.P2pStreamRequest
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.p2p.P2pTorrentFile
import com.nuvio.app.features.settings.SettingsSwitchRow
import io.ktor.http.decodeURLPart
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.media_p2p
import nuvio.composeapp.generated.resources.media_p2p_about
import nuvio.composeapp.generated.resources.media_p2p_add
import nuvio.composeapp.generated.resources.media_p2p_add_about
import nuvio.composeapp.generated.resources.media_p2p_none
import nuvio.composeapp.generated.resources.media_p2p_open
import nuvio.composeapp.generated.resources.media_p2p_play
import nuvio.composeapp.generated.resources.media_p2p_unnamed
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Music and books from a torrent, for who has no cloud account or whose cloud does not have it. Only of what the user adds
 * themselves, or what the Internet Archive shares as a torrent. Others in it see the phone's address and get parts from it, so
 * it is off until the user allows it, and only runs while something plays.
 */
internal object P2pAudio {
    const val IdPrefix = "p2p:"

    /** The address of a file in a torrent: the torrent, the place and name of the file, and who knows others with it. */
    const val Scheme = "nuvio-p2p"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()

    /** The one that plays and the next, the last asked for at the end. */
    private var open = listOf<Pair<String, P2pDownloadStream>>()

    val allowed: Boolean
        get() {
            P2pSettingsRepository.ensureLoaded()
            return P2pSettingsRepository.isVisible && P2pSettingsRepository.uiState.value.p2pEnabled
        }

    fun allow(allowed: Boolean) {
        P2pSettingsRepository.setP2pEnabled(allowed)
        if (!allowed) stop()
    }

    suspend fun tracks(collection: AudioCollection): List<AudioTrack> {
        if (!allowed) throw TrackUnavailable("P2P is off")
        val magnet = collection.id.removePrefix(IdPrefix)
        val hash = checkNotNull(magnet.magnetHash())
        val trackers = magnetTrackers(magnet)
        return torrentTracks(collection, hash, trackers, P2pStreamingEngine.torrentFiles(hash, trackers))
    }

    /** Where the file behind [url] can be read on this phone while it comes in. */
    suspend fun link(url: String): String {
        if (!allowed) throw TrackUnavailable("P2P is off")
        return lock.withLock {
            val known = open.firstOrNull { it.first == url }?.second?.takeIf { P2pStreamingEngine.downloadStreamStats(it.id) != null }
            val stream = known ?: P2pStreamingEngine.openDownloadStream(request(url))
            open = open.filter { it.first != url } + (url to stream)
            while (open.size > MostOpen) {
                val oldest = open.first()
                open = open.drop(1)
                P2pStreamingEngine.closeDownloadStream(oldest.second.id)
            }
            stream.url
        }
    }

    /** For a download, which does not get in the way of what plays. */
    suspend fun <T> withStream(url: String, use: suspend (link: String) -> T): T {
        if (!allowed) throw TrackUnavailable("P2P is off")
        val stream = P2pStreamingEngine.openDownloadStream(request(url))
        return try {
            use(stream.url)
        } finally {
            withContext(NonCancellable) { P2pStreamingEngine.closeDownloadStream(stream.id) }
        }
    }

    /** Leaves the torrents: nothing comes in or goes out any more. */
    fun stop() {
        scope.launch {
            lock.withLock {
                open.forEach { P2pStreamingEngine.closeDownloadStream(it.second.id) }
                open = emptyList()
            }
        }
    }

    private fun request(url: String): P2pStreamRequest {
        val parts = url.removePrefix("$Scheme://").split('/').map { it.decodeURLPart() }
        check(parts.size == 4) { "Not a file of a torrent" }
        return P2pStreamRequest(parts[0], parts[1].toInt(), parts[2], parts[3].split('\n').filter(String::isNotEmpty))
    }

    private const val MostOpen = 2
}

/** What the magnet [magnet] is called by itself. */
internal fun magnetName(magnet: String): String? = magnetValues(magnet, "dn").firstOrNull()

internal fun magnetTrackers(magnet: String): List<String> = magnetValues(magnet, "tr").distinct().take(MostTrackers)

private fun magnetValues(magnet: String, name: String): List<String> = magnet.substringAfter('?', "").split('&')
    .filter { it.startsWith("$name=", ignoreCase = true) }
    .mapNotNull { runCatching { it.substringAfter('=').decodeURLQueryComponent(plusIsSpace = true).trim() }.getOrNull()?.ifEmpty { null } }

private const val MostTrackers = 12

/** The songs or chapters among [files], named and put in order as those in the cloud are. */
internal fun torrentTracks(collection: AudioCollection, hash: String, trackers: List<String>, files: List<P2pTorrentFile>): List<AudioTrack> {
    val item = CloudLibraryItem(
        providerId = P2pAudio.Scheme,
        providerName = "",
        id = hash,
        type = CloudLibraryItemType.Torrent,
        name = magnetName(collection.id) ?: collection.title,
        files = files.map { CloudLibraryFile(it.index.toString(), it.path.substringAfterLast('/'), it.size, playable = false) },
    )
    val urls = item.files.associate { file ->
        val address = listOf(hash, file.stableKey, file.name, trackers.joinToString("\n")).joinToString("/") { it.encodeURLPathPart() }
        CloudAudio.trackUrl(item, file) to "${P2pAudio.Scheme}://$address"
    }
    return item.audioTracks().map { track ->
        track.copy(id = P2pAudio.IdPrefix + track.id, url = urls.getValue(track.url), artist = track.artist.ifEmpty { collection.creator }, artworkUrl = collection.artworkUrl)
    }
}

/** The switch, with what it means for the user. Shows nothing where the app has no P2P. */
@Composable
internal fun P2pSwitch() {
    if (!P2pSettingsRepository.isVisible) return
    val settings by remember {
        P2pSettingsRepository.ensureLoaded()
        P2pSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking) P2pConsentDialog(
        onEnableP2p = {
            asking = false
            P2pAudio.allow(true)
        },
        onDismiss = { asking = false },
    )
    Box(Modifier.fillMaxWidth().clip(RowShape).background(MaterialTheme.nuvio.colors.surfaceCard)) {
        SettingsSwitchRow(
            title = stringResource(Res.string.media_p2p),
            description = stringResource(Res.string.media_p2p_about),
            checked = settings.p2pEnabled,
            isTablet = false,
            onCheckedChange = { if (it) asking = true else P2pAudio.allow(false) },
        )
    }
}

/** The switch, and a way to add a torrent of one's own. */
@Composable
internal fun P2pRows(onAdd: () -> Unit) {
    if (!P2pSettingsRepository.isVisible) return
    val settings by P2pSettingsRepository.uiState.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        P2pSwitch()
        if (settings.p2pEnabled) MediaActionRow(Icons.Rounded.Add, stringResource(Res.string.media_p2p_add), onAdd)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddMagnetSheet(kind: AudioKind, onOpen: (AudioCollection) -> Unit, onDismiss: () -> Unit) {
    var link by rememberSaveable { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val unnamed = stringResource(Res.string.media_p2p_unnamed)
    val add = {
        val magnet = CloudSource.of(link)?.takeIf { it.kind == CloudSource.Kind.Magnet && it.link.magnetHash() != null }?.link
        if (magnet == null) wrong = true else {
            val (creator, title) = magnetName(magnet)?.let(::albumName) ?: ("" to unnamed)
            val collection = AudioCollection(P2pAudio.IdPrefix + magnet, kind, title, creator)
            if (!MediaRepository.library.value.hasCollection(collection.id)) MediaRepository.toggle(collection)
            onDismiss()
            onOpen(collection)
        }
    }
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(contentPadding = SheetPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { SectionTitle(stringResource(Res.string.media_p2p_add)) }
            item { SourceNote(stringResource(Res.string.media_p2p_add_about)) }
            item { NuvioInputField(link, { link = it; wrong = false }, "magnet:?", onSearch = add) }
            if (wrong) item { SourceNote(stringResource(Res.string.media_p2p_none)) }
            item { NuvioPrimaryButton(stringResource(Res.string.media_p2p_open), enabled = link.isNotBlank(), onClick = add) }
        }
    }
}

/** On the page of a free recording: its torrent, for when the archive itself is slow or down. */
@Composable
internal fun ArchiveP2pRow(collection: AudioCollection, onOpen: (AudioCollection) -> Unit) {
    if (!P2pSettingsRepository.isVisible) return
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    MediaActionRow(Icons.Rounded.Share, stringResource(Res.string.media_p2p_play)) {
        if (!asking) scope.launch {
            asking = true
            try {
                val magnet = MediaCatalog.archive.magnet(collection.id)
                if (magnet != null) onOpen(collection.copy(id = P2pAudio.IdPrefix + magnet))
                else NuvioToastController.show(getString(Res.string.media_p2p_none))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                NuvioToastController.show(getString(Res.string.media_p2p_none))
            } finally {
                asking = false
            }
        }
    }
}
