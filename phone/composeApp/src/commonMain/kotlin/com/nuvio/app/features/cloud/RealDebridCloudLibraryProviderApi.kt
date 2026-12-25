package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.RealDebridApiClient
import com.nuvio.app.features.debrid.RealDebridTorrentInfoDto
import com.nuvio.app.features.debrid.RealDebridTorrents
import com.nuvio.app.features.debrid.hasVideoExtension
import com.nuvio.app.features.debrid.isDownloaded
import com.nuvio.app.features.debrid.linkOf
import com.nuvio.app.features.debrid.torrentsOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

internal class RealDebridCloudLibraryProviderApi(
    private val api: RealDebridTorrents = RealDebridApiClient,
) : CloudLibraryProviderApi {
    override val provider = DebridProviders.RealDebrid

    /** The files of downloaded torrents, which don't change, by torrent id. */
    private val details = mutableMapOf<String, RealDebridTorrentInfoDto>()
    private val detailsLock = Mutex()

    override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> =
        try {
            val response = api.listTorrents(apiKey)
            val torrents = response.torrentsOrNull()
            check(torrents != null) { "Real-Debrid request failed (HTTP ${response.status})." }
            Result.success(withDetails(apiKey, torrents).mapNotNull { it.toCloudLibraryItem() })
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Result.failure(error)
        }

    /** The list names no files, so torrents that need them are asked for on their own, the newest first. */
    private suspend fun withDetails(
        apiKey: String,
        torrents: List<RealDebridTorrentInfoDto>,
    ): List<RealDebridTorrentInfoDto> = coroutineScope {
        val known = detailsLock.withLock { details.toMap() }
        val missing = torrents
            .filter { it.isDownloaded && it.needsDetails && it.id != null && it.id !in known }
            .take(MAX_DETAILS_PER_REFRESH)
        val permits = Semaphore(MAX_PARALLEL_DETAILS)
        var refused = false
        val loaded = missing.map { torrent ->
            async {
                val id = torrent.id.orEmpty()
                permits.withPermit {
                    // After one refusal for asking too often, the rest waits for the next refresh.
                    if (refused) return@withPermit null
                    val response = try {
                        api.getTorrentInfo(apiKey, id)
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        return@withPermit null
                    }
                    if (response.status == 429) refused = true
                    // An error is answered in the same shape, only without an id.
                    response.body?.takeIf { response.isSuccessful && it.id == id }?.let { id to it }
                }
            }
        }.awaitAll().filterNotNull().toMap()
        detailsLock.withLock { details += loaded }
        torrents.map { torrent -> loaded[torrent.id] ?: known[torrent.id] ?: torrent }
    }

    override suspend fun resolvePlayback(
        apiKey: String,
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        if (!file.playable) return CloudLibraryPlaybackResult.NotPlayable
        val link = file.id?.takeIf { it.isNotBlank() }?.toRealDebridLink() ?: return CloudLibraryPlaybackResult.Failed()
        return try {
            val response = api.unrestrictLink(apiKey, link)
            val body = response.body?.takeIf { response.isSuccessful }
                ?: return CloudLibraryPlaybackResult.Failed(fileOnly = cloudFileRefused(response.status))
            val url = body.download?.takeIf { it.isNotBlank() }
                ?: return CloudLibraryPlaybackResult.Failed(fileOnly = true)
            CloudLibraryPlaybackResult.Success(
                url = url,
                filename = body.filename?.takeIf { it.isNotBlank() } ?: file.name.takeIf { it.isNotBlank() },
                videoSizeBytes = body.filesize ?: file.sizeBytes,
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            CloudLibraryPlaybackResult.Failed(error.message)
        }
    }

    private companion object {
        // Real-Debrid allows 250 requests a minute, and playing needs some of them too.
        const val MAX_DETAILS_PER_REFRESH = 30
        const val MAX_PARALLEL_DETAILS = 4
    }
}

/** It has several files, or goes by the name of its folder, which doesn't tell what its file is. */
private val RealDebridTorrentInfoDto.needsDetails: Boolean
    get() = links.orEmpty().size > 1 || !filename.orEmpty().hasVideoExtension()

internal fun RealDebridTorrentInfoDto.toCloudLibraryItem(): CloudLibraryItem? {
    val torrentId = id?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val title = filename?.trim()?.takeIf { it.isNotBlank() } ?: torrentId
    return CloudLibraryItem(
        providerId = DebridProviders.RealDebrid.id,
        providerName = DebridProviders.RealDebrid.displayName,
        id = torrentId,
        type = CloudLibraryItemType.Torrent,
        name = title,
        status = if (isDownloaded) "Ready" else status,
        sizeBytes = bytes,
        progressFraction = progress?.takeUnless { isDownloaded }?.let { (it / 100.0).toFloat().coerceIn(0f, 1f) },
        files = if (isDownloaded) cloudFiles(title) else emptyList(),
    )
}

private fun RealDebridTorrentInfoDto.cloudFiles(title: String): List<CloudLibraryFile> {
    val named = files.orEmpty()
        .filter { it.selected == 1 }
        .mapNotNull { file ->
            val link = linkOf(file) ?: return@mapNotNull null
            cloudFile(link = link, name = file.displayName().ifBlank { title }, size = file.bytes)
        }
    if (named.isNotEmpty()) return named.sortedBy { it.name.lowercase() }
    val held = links.orEmpty().filter { it.isNotBlank() }
    held.singleOrNull()?.let { return listOf(cloudFile(link = it, name = title, size = bytes)) }
    // Its files aren't known yet, only that there are several.
    return held.mapIndexed { index, link -> CloudLibraryFile(id = link.realDebridLinkId(), name = "$title (${index + 1})") }
}

private fun cloudFile(link: String, name: String, size: Long?): CloudLibraryFile =
    CloudLibraryFile(
        id = link.realDebridLinkId(),
        name = name,
        sizeBytes = size,
        playable = isPlayableCloudFile(name = name, mimeType = null),
    )

private const val REAL_DEBRID_LINK_PREFIX = "https://real-debrid.com/d/"

private fun String.realDebridLinkId(): String = trim().removePrefix(REAL_DEBRID_LINK_PREFIX)

private fun String.toRealDebridLink(): String = if ("://" in this) this else REAL_DEBRID_LINK_PREFIX + this
