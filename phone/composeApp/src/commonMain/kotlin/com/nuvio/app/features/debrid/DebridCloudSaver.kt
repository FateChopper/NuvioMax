package com.nuvio.app.features.debrid

import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cloud_save_failed
import nuvio.composeapp.generated.resources.cloud_save_no_account
import nuvio.composeapp.generated.resources.cloud_save_saved
import org.jetbrains.compose.resources.getString

/** Something a debrid service can fetch into the user's cloud. */
internal data class CloudSource(val kind: Kind, val link: String) {
    enum class Kind { Magnet, Nzb, Web }

    companion object {
        /** What the user typed or pasted: a magnet, a bare torrent hash or a web address. */
        fun of(text: String): CloudSource? {
            val link = text.trim()
            return when {
                link.any(Char::isWhitespace) -> null
                link.startsWith("magnet:?", ignoreCase = true) -> CloudSource(Kind.Magnet, link)
                torrentHash.matches(link) -> CloudSource(Kind.Magnet, "magnet:?xt=urn:btih:$link")
                webAddress.containsMatchIn(link) -> {
                    val path = link.substringBefore('#').substringBefore('?')
                    CloudSource(if (path.endsWith(".nzb", ignoreCase = true)) Kind.Nzb else Kind.Web, link)
                }
                else -> null
            }
        }

        fun of(stream: StreamItem): CloudSource? {
            stream.nzbUrl?.takeIf { stream.isUsenet }?.let { return CloudSource(Kind.Nzb, it) }
            if (!stream.isInstalledAddonStream) return null
            return DebridMagnetBuilder.fromStream(stream)?.let { CloudSource(Kind.Magnet, it) }
        }

        private val torrentHash = Regex("[0-9a-fA-F]{40}")
        private val webAddress = Regex("^https?://[^/]", RegexOption.IGNORE_CASE)
    }
}

internal sealed interface CloudSaveResult {
    data class Saved(val service: DebridProvider) : CloudSaveResult

    /** [refused] is whether the service said no, so that it certainly isn't saving it. */
    data class Failed(val service: DebridProvider, val reason: String?, val refused: Boolean = false) : CloudSaveResult
    data object NoAccount : CloudSaveResult
}

/** Has a connected service fetch things into the user's cloud, the preferred one first. */
internal object DebridCloudSaver {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The service that [save] asks first for [source], or null if none of the connected ones takes it. */
    fun serviceFor(source: CloudSource, settings: DebridSettings = DebridSettingsRepository.snapshot()): DebridProvider? =
        accountsFor(source, settings).firstOrNull()?.provider

    /** Saves [source] and says how that went, also when the user has left the screen by then. */
    fun save(source: CloudSource) {
        scope.launch {
            val result = saveWith(accountsFor(source, DebridSettingsRepository.snapshot())) { account ->
                saveToCloud(account, source)
            }
            NuvioToastController.show(result.message(), durationMillis = 4_000L)
            if (result is CloudSaveResult.Saved) CloudLibraryRepository.refresh()
        }
    }

    private fun accountsFor(source: CloudSource, settings: DebridSettings): List<DebridServiceCredential> =
        settings.orderedResolverServices.filter { it.provider.takes(source.kind) }

    private suspend fun CloudSaveResult.message(): String =
        when (this) {
            is CloudSaveResult.Saved -> getString(Res.string.cloud_save_saved, service.displayName)
            is CloudSaveResult.Failed -> listOfNotNull(getString(Res.string.cloud_save_failed, service.displayName), reason)
                .joinToString(" ")
            CloudSaveResult.NoAccount -> getString(Res.string.cloud_save_no_account)
        }
}

private fun DebridProvider.takes(kind: CloudSource.Kind): Boolean =
    when (id) {
        DebridProviders.TORBOX_ID, DebridProviders.PREMIUMIZE_ID -> true
        // It opens web links one at a time and doesn't keep them, so they never reach its cloud.
        DebridProviders.REAL_DEBRID_ID -> kind == CloudSource.Kind.Magnet
        else -> false
    }

/**
 * The first of [accounts] to take it, or why the first one didn't. The next is only asked after a clear
 * no: one that didn't answer in time may be saving it all the same, and then it would be saved twice.
 */
internal suspend fun saveWith(
    accounts: List<DebridServiceCredential>,
    save: suspend (DebridServiceCredential) -> CloudSaveResult,
): CloudSaveResult {
    var first: CloudSaveResult? = null
    for (account in accounts) {
        val result = try {
            save(account)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            CloudSaveResult.Failed(account.provider, reason = null)
        }
        if (result is CloudSaveResult.Saved) return result
        if (first == null) first = result
        if ((result as? CloudSaveResult.Failed)?.refused != true) break
    }
    return first ?: CloudSaveResult.NoAccount
}

private suspend fun saveToCloud(account: DebridServiceCredential, source: CloudSource): CloudSaveResult {
    val apiKey = account.apiKey.trim()
    val service = account.provider
    return when (service.id) {
        DebridProviders.TORBOX_ID -> when (source.kind) {
            CloudSource.Kind.Magnet -> TorboxApiClient.createTorrent(apiKey, source.link, onlyIfCached = false).toSaveResult(service)
            CloudSource.Kind.Nzb -> TorboxApiClient.createUsenetDownload(apiKey, source.link).toSaveResult(service)
            CloudSource.Kind.Web -> TorboxApiClient.createWebDownload(apiKey, source.link).toSaveResult(service)
        }
        DebridProviders.PREMIUMIZE_ID -> {
            val response = PremiumizeApiClient.createTransfer(apiKey, source.link)
            if (response.isSuccessful && response.body?.status.equals("success", ignoreCase = true)) {
                CloudSaveResult.Saved(service)
            } else {
                CloudSaveResult.Failed(service, response.body?.message, refused = response.isRefusal || response.body?.status.equals("error", ignoreCase = true))
            }
        }
        DebridProviders.REAL_DEBRID_ID -> saveToRealDebrid(apiKey, source.link)
        else -> CloudSaveResult.Failed(service, reason = null)
    }
}

internal fun <T> DebridApiResponse<TorboxEnvelopeDto<T>>.toSaveResult(service: DebridProvider): CloudSaveResult =
    when {
        isSuccessful && body?.success == true -> CloudSaveResult.Saved(service)
        // Already there is what was asked for.
        body?.error.equals("DUPLICATE_ITEM", ignoreCase = true) -> CloudSaveResult.Saved(service)
        else -> CloudSaveResult.Failed(service, body?.detail, refused = isRefusal || isSuccessful && body?.success == false)
    }

/** Turned down, and not only out of time. */
private val DebridApiResponse<*>.isRefusal: Boolean
    get() = status in 400..499 && status != 408

/** A magnet with few people sharing it can take a minute or two to give its list of files. */
private val MAGNET_WAITS = listOf<Long>(0, 1_000, 2_000, 4_000, 8_000, 15_000, 15_000, 15_000, 30_000, 30_000)

/** Real-Debrid only starts once it is told which files are wanted: the videos, or all if there are none. */
internal suspend fun saveToRealDebrid(
    apiKey: String,
    magnet: String,
    api: RealDebridTorrents = RealDebridApiClient,
): CloudSaveResult {
    val service = DebridProviders.RealDebrid
    val list = api.listTorrents(apiKey)
    val held = list.torrentsOrNull() ?: return CloudSaveResult.Failed(service, reason = null, refused = list.isRefusal)
    val hash = magnet.magnetHash()
    // Already there is what was asked for.
    if (held.any { hash != null && it.hash.equals(hash, ignoreCase = true) && (it.isDownloaded || it.isRunning) }) {
        return CloudSaveResult.Saved(service)
    }
    val added = api.addMagnet(apiKey, magnet)
    val id = added.body?.id?.takeIf { added.isSuccessful && it.isNotBlank() }
        ?: return CloudSaveResult.Failed(service, reason = null, refused = added.isRefusal)
    var saved = false
    try {
        val torrent = api.awaitTorrent(apiKey, id, MAGNET_WAITS) { it.files.orEmpty().isNotEmpty() }
            ?: return CloudSaveResult.Failed(service, reason = null)
        val videos = torrent.files.orEmpty().filter { it.displayName().hasVideoExtension() }.mapNotNull { it.id }
        val files = if (videos.isEmpty()) "all" else videos.joinToString(",")
        saved = api.selectFiles(apiKey, id, files).isSuccessful
        return if (saved) CloudSaveResult.Saved(service) else CloudSaveResult.Failed(service, reason = null)
    } finally {
        // One without chosen files would only wait in the account.
        if (!saved && held.none { it.id == id }) withContext(NonCancellable) { runCatching { api.deleteTorrent(apiKey, id) } }
    }
}
