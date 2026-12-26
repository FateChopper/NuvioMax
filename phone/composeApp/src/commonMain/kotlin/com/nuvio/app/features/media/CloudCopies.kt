package com.nuvio.app.features.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.debrid.CloudSource
import com.nuvio.app.features.debrid.DebridCloudSaver
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.library.CloudAddLinkDialog
import com.nuvio.app.features.settings.SettingsSwitchRow
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cloud_add
import nuvio.composeapp.generated.resources.cloud_save_to
import nuvio.composeapp.generated.resources.media_cloud_copy_fetching
import nuvio.composeapp.generated.resources.media_cloud_copy_none
import nuvio.composeapp.generated.resources.media_cloud_copy_ready
import nuvio.composeapp.generated.resources.media_cloud_free
import nuvio.composeapp.generated.resources.media_cloud_free_about
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The free audiobooks and concerts of the Internet Archive, which shares each as a torrent of its own, by way of the user's
 * cloud account. A copy there has the same files, so a song keeps its address and place and only plays from somewhere else.
 */
internal object CloudCopies {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Songs the cloud had no link for a moment ago. */
    private var misses = mapOf<String, TimeMark>()

    /** Where [url] is best played: from the copy in the cloud when there is one that answers, else as it is. */
    suspend fun best(url: String): String {
        if (!url.startsWith(Downloads) || misses[url]?.let { it.elapsedNow() < MissLife } == true) return url
        val copy = CloudLibraryRepository.uiState.value.copyOfFile(url) ?: return url
        val link = try {
            withTimeoutOrNull(Patience) { CloudAudio.link(copy) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (link == null) misses = misses.filterValues { it.elapsedNow() < MissLife } + (url to TimeSource.Monotonic.markNow())
        return link ?: url
    }

    /** The service that takes a copy; null when none is connected. */
    fun service(): String? {
        DebridSettingsRepository.ensureLoaded()
        val settings = DebridSettingsRepository.snapshot()
        return DebridCloudSaver.serviceFor(CloudSource(CloudSource.Kind.Magnet, "magnet:?"), settings)?.displayName?.takeIf { settings.cloudLibraryEnabled }
    }

    /** What the user plays goes to their cloud too, once and unless they turned that off. */
    fun onPlay(collection: AudioCollection) {
        val library = MediaRepository.library.value
        val cloud = CloudLibraryRepository.uiState.value
        if (!library.freeToCloud || !collection.isFromArchive || library.cloudCopies.any { it.id == collection.id }) return
        // Until the list is there, nobody knows whether the cloud has it already.
        if (service() == null || !cloud.isLoaded || cloud.providers.any { it.errorMessage != null } || cloud.copyOf(collection.id) != null) return
        send(collection, asked = false)
    }

    fun send(collection: AudioCollection, asked: Boolean) {
        val service = service() ?: return
        scope.launch {
            val magnet = try {
                MediaCatalog.archive.magnet(collection.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (magnet != null) {
                MediaRepository.sentToCloud(collection)
                DebridCloudSaver.save(CloudSource(CloudSource.Kind.Magnet, magnet))
            } else if (asked) {
                NuvioToastController.show(getString(Res.string.media_cloud_copy_none, service))
            }
        }
    }

    const val Downloads = "https://archive.org/download/"
    private val MissLife = 10.minutes
    private val Patience = 6.seconds
}

/** The other sources mark their ids with a word and a colon, which the archive does not use. */
internal val AudioCollection.isFromArchive: Boolean get() = ':' !in id

/** The torrent of an item of the archive is called after the item. */
internal fun CloudLibraryUiState.copyOf(archiveId: String): CloudLibraryItem? =
    items.filter { it.name.trim().equals(archiveId, ignoreCase = true) }.let { found -> found.firstOrNull { it.isWhole } ?: found.firstOrNull() }

internal val CloudLibraryItem.isWhole: Boolean get() = (progressFraction ?: 1f) >= 1f && files.any { it.id != null }

/** The address in the cloud of the same file as [url]; null when it is not there, or could be one of several. */
internal fun CloudLibraryUiState.copyOfFile(url: String): String? {
    val path = url.removePrefix(CloudCopies.Downloads).split('/').map { it.decodeURLPart() }
    val item = copyOf(path.first())?.takeIf { it.isWhole } ?: return null
    val file = item.files.filter { it.id != null && it.name.substringAfterLast('/') == path.last() }.singleOrNull() ?: return null
    return CloudAudio.trackUrl(item, file)
}

/** On the page of a book or concert: where it plays from, or the way to have the cloud fetch it. */
@Composable
internal fun CloudCopyRow(collection: AudioCollection) {
    val cloud by CloudLibraryRepository.uiState.collectAsStateWithLifecycle()
    val settings by DebridSettingsRepository.uiState.collectAsStateWithLifecycle()
    val service = remember(settings) { CloudCopies.service() } ?: return
    LaunchedEffect(settings) { CloudLibraryRepository.ensureLoaded() }
    if (!cloud.isLoaded) return
    val copy = cloud.copyOf(collection.id)
    val fetching = copy != null && !copy.isWhole
    // A copy the cloud is still fetching gets ready at some point. Asked for a while, and less and less often.
    if (fetching) LaunchedEffect(collection.id) {
        for (wait in listOf(15, 30, 60, 120, 240, 480)) {
            delay(wait.seconds)
            CloudLibraryRepository.refresh()
        }
    }
    when {
        copy == null -> MediaActionRow(Icons.Rounded.CloudDownload, stringResource(Res.string.cloud_save_to, service)) { CloudCopies.send(collection, asked = true) }
        fetching -> SourceNote(stringResource(Res.string.media_cloud_copy_fetching, copy.providerName))
        else -> SourceNote(stringResource(Res.string.media_cloud_copy_ready, copy.providerName))
    }
}

/** Below what is in the cloud: the ways to get more into it. */
@Composable
internal fun CloudMore(library: MediaLibrary) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CloudAddRow()
        Box(Modifier.fillMaxWidth().clip(RowShape).background(MaterialTheme.nuvio.colors.surfaceCard)) {
            SettingsSwitchRow(
                title = stringResource(Res.string.media_cloud_free),
                description = stringResource(Res.string.media_cloud_free_about),
                checked = library.freeToCloud,
                isTablet = false,
                onCheckedChange = MediaRepository::freeToCloud,
            )
        }
    }
}

@Composable
internal fun CloudAddRow() {
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) CloudAddLinkDialog(onDismiss = { adding = false })
    MediaActionRow(Icons.Rounded.Add, stringResource(Res.string.cloud_add)) { adding = true }
}
