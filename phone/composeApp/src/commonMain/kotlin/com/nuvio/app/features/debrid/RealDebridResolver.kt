package com.nuvio.app.features.debrid

import com.nuvio.app.features.streams.StreamClientResolve
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * A link to the wanted file of [magnet], if Real-Debrid has it ready. A torrent the account already
 * holds is used again; one added here that turns out not to be ready is removed again.
 */
internal suspend fun resolveRealDebrid(
    apiKey: String,
    magnet: String,
    resolve: StreamClientResolve,
    season: Int?,
    episode: Int?,
    api: RealDebridTorrents = RealDebridApiClient,
    fileSelector: RealDebridFileSelector = RealDebridFileSelector(),
): DirectDebridResolveResult {
    suspend fun link(torrent: RealDebridTorrentInfoDto, file: RealDebridTorrentFileDto): DirectDebridResolveResult? {
        val hosted = torrent.linkOf(file) ?: return null
        val unrestricted = api.unrestrictLink(apiKey, hosted)
        val body = unrestricted.body?.takeIf { unrestricted.isSuccessful }
        val url = body?.download?.takeIf { it.isNotBlank() } ?: return unrestricted.toRealDebridFailure()
        return DirectDebridResolveResult.Success(
            url = url,
            filename = body.filename?.takeIf { it.isNotBlank() } ?: file.displayName().takeIf { it.isNotBlank() },
            videoSize = body.filesize ?: file.bytes,
        )
    }

    fun wantedFile(torrent: RealDebridTorrentInfoDto): RealDebridTorrentFileDto? =
        fileSelector.selectFile(torrent.files.orEmpty(), resolve, season, episode)

    return try {
        val hash = resolve.infoHash?.trim()?.ifBlank { null } ?: magnet.magnetHash()
        // Without the list there is no telling what is the user's own, so nothing is added either.
        val held = api.listTorrents(apiKey).torrentsOrNull() ?: return DirectDebridResolveResult.Error
        val same = held.filter { hash != null && it.hash.equals(hash, ignoreCase = true) }
        same.filter { it.isDownloaded }.forEach { known ->
            val torrent = known.id?.let { api.getTorrentInfo(apiKey, it).body } ?: return@forEach
            val file = wantedFile(torrent)?.takeIf { it.selected == 1 } ?: return@forEach
            (link(torrent, file) as? DirectDebridResolveResult.Success)?.let { return it }
        }
        if (same.any { it.isRunning }) return DirectDebridResolveResult.NotCached

        val added = api.addMagnet(apiKey, magnet)
        val id = added.body?.id?.takeIf { added.isSuccessful && it.isNotBlank() } ?: return added.toRealDebridFailure()
        var result: DirectDebridResolveResult = DirectDebridResolveResult.NotCached
        try {
            val listed = api.awaitTorrent(apiKey, id, listOf(0, 700, 1_300, 2_000)) { it.files.orEmpty().isNotEmpty() }
            if (listed != null) {
                val file = wantedFile(listed)
                val fileId = file?.id
                if (file == null || fileId == null) {
                    result = DirectDebridResolveResult.Stale
                } else {
                    // All its videos, so that the other episodes of a season play from this one too.
                    val videos = listed.files.orEmpty().filter { it.displayName().hasVideoExtension() }.mapNotNull { it.id }
                    api.selectFiles(apiKey, id, (videos + fileId).distinct().joinToString(","))
                    val ready = api.awaitTorrent(apiKey, id, listOf(0, 500, 1_000)) { it.isDownloaded }
                    if (ready != null) result = link(ready, file) ?: DirectDebridResolveResult.Stale
                }
            }
            result
        } finally {
            // It would otherwise stay in the account, downloading. One that was there before is the user's.
            if (result !is DirectDebridResolveResult.Success && held.none { it.id == id }) {
                withContext(NonCancellable) { runCatching { api.deleteTorrent(apiKey, id) } }
            }
        }
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        DirectDebridResolveResult.Error
    }
}

/** The torrent once it is as [wanted], asked for after each of [waits] in turn, or null if it never is. */
internal suspend fun RealDebridTorrents.awaitTorrent(
    apiKey: String,
    id: String,
    waits: List<Long>,
    wanted: (RealDebridTorrentInfoDto) -> Boolean,
): RealDebridTorrentInfoDto? {
    for (wait in waits) {
        delay(wait)
        val torrent = getTorrentInfo(apiKey, id).body ?: continue
        if (wanted(torrent)) return torrent
        if (torrent.hasFailed) return null
    }
    return null
}

internal val RealDebridTorrentInfoDto.isDownloaded: Boolean
    get() = status.equals("downloaded", ignoreCase = true)

/** On its way, with its files chosen. */
internal val RealDebridTorrentInfoDto.isRunning: Boolean
    get() = status?.lowercase() in setOf("queued", "downloading", "compressing", "uploading")

internal val RealDebridTorrentInfoDto.hasFailed: Boolean
    get() = status?.lowercase() in setOf("magnet_error", "error", "virus", "dead")

/** The listed torrents, or null if the list didn't load. An empty account is answered with an empty body. */
internal fun DebridApiResponse<List<RealDebridTorrentInfoDto>>.torrentsOrNull(): List<RealDebridTorrentInfoDto>? =
    (body ?: emptyList<RealDebridTorrentInfoDto>().takeIf { rawBody.isBlank() }).takeIf { isSuccessful }

private val magnetHash = Regex("btih:([0-9a-fA-F]{40})", RegexOption.IGNORE_CASE)

internal fun String.magnetHash(): String? = magnetHash.find(this)?.groupValues?.get(1)

/** Real-Debrid gives one link for each selected file, in their order, unless it packed them together. */
internal fun RealDebridTorrentInfoDto.linkOf(file: RealDebridTorrentFileDto): String? {
    val links = links.orEmpty()
    // The file may have been selected after this list of files was read.
    val selected = files.orEmpty().filter { it.selected == 1 }.ifEmpty { listOf(file) }
    if (links.size != selected.size) return null
    return links.getOrNull(selected.indexOfFirst { it.id == file.id })?.takeIf { it.isNotBlank() }
}

private fun DebridApiResponse<*>.toRealDebridFailure(): DirectDebridResolveResult =
    when (status) {
        // 429 is asked too often. Searching again, as for a stale stream, would only add to that.
        401, 403, 429 -> DirectDebridResolveResult.Error
        // Refused for this one torrent, so another stream or account may well work.
        451, 503 -> DirectDebridResolveResult.NotCached
        else -> DirectDebridResolveResult.Stale
    }
