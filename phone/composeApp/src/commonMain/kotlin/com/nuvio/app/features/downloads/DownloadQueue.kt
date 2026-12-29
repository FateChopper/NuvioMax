package com.nuvio.app.features.downloads

import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.player.PlayerStreamsRepository
import com.nuvio.app.features.servers.ServerStreams
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class WantedState { Waiting, Searching, NotFound }

/** An episode or film to download once it is its turn. Its source is found only then, as links expire. */
@Serializable
data class WantedDownload(
    val contentType: String,
    val videoId: String,
    val parentMetaId: String,
    val parentMetaType: String,
    val title: String,
    val logo: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val episodeThumbnail: String? = null,
    val pick: DownloadPick = DownloadPick(),
    val state: WantedState = WantedState.Waiting,
) {
    val key: String
        get() = downloadKey(parentMetaId, seasonNumber, episodeNumber)
}

@Serializable
data class WantedDownloads(
    val items: List<WantedDownload> = emptyList(),
    val paused: Boolean = false,
) {
    val hasWork: Boolean
        get() = !paused && items.any { it.state != WantedState.NotFound }
}

internal fun downloadKey(parentMetaId: String, season: Int?, episode: Int?): String =
    if (season != null && episode != null) "${parentMetaId.trim()}|$season|$episode" else "${parentMetaId.trim()}|movie"

/** What the queue needs from the rest of the app. */
internal interface DownloadQueueWork {
    val downloads: StateFlow<DownloadsUiState>
    /** Whether there is no internet, asked now and not remembered. */
    suspend fun isOffline(): Boolean
    /** False while the phone would refuse a new download, as it does for an app nobody is looking at. */
    fun canStart(): Boolean
    /** Gets the add-ons ready to be asked. False when none of them answers. */
    suspend fun prepare(): Boolean
    /** While a player is open, only add-ons are searched. */
    val openPlayers: StateFlow<Int>
    /** Whether [item] was downloaded and its file is gone. */
    fun isLost(item: DownloadItem): Boolean = false
    suspend fun sources(wanted: WantedDownload): List<StreamItem>
    /** [streams] without those that aren't worth a try. */
    fun worthTrying(streams: List<StreamItem>): List<StreamItem> = streams
    /** [stream] with a link that can be downloaded now, or null when it has none. */
    suspend fun ready(wanted: WantedDownload, stream: StreamItem): StreamItem?
    fun start(wanted: WantedDownload, stream: StreamItem): DownloadEnqueueResult
    fun load(): String?
    fun save(payload: String)
}

/**
 * Downloads that wait for their turn: a season, or several episodes at once. It keeps [MaxActive]
 * downloads going, and looks for the next one's source when one of them ends. A download that a
 * person starts from a source isn't held back by it.
 */
internal class DownloadQueueRunner(
    private val work: DownloadQueueWork,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(WantedDownloads())
    val state: StateFlow<WantedDownloads> = _state.asStateFlow()
    private var job: Job? = null
    private var startFailed = false
    private var lastNoRoom = 0L

    /** Reads the current profile's queue, and carries on with it. */
    fun load() {
        job?.cancel()
        val stored = work.load()?.takeIf { it.isNotBlank() }
            ?.let { runCatching { json.decodeFromString<WantedDownloads>(it) }.getOrNull() }
            ?: WantedDownloads()
        // A search the app was closed in starts again.
        _state.value = stored.copy(items = stored.items.distinctBy { it.key }.map { if (it.state == WantedState.Searching) it.copy(state = WantedState.Waiting) else it })
        run()
    }

    fun clear() {
        job?.cancel()
        job = null
        _state.value = WantedDownloads()
    }

    /** Adds [wanted], without the ones already here or downloaded. Returns how many were added. */
    fun add(wanted: List<WantedDownload>): Int {
        val fresh = wanted.distinctBy { it.key }.filterNot { isHeld(it.key) }
        if (fresh.isEmpty()) return 0
        val keys = fresh.mapTo(HashSet()) { it.key }
        change { current ->
            // One already being looked for keeps going.
            val searching = current.items.filter { it.state == WantedState.Searching }.mapTo(HashSet()) { it.key }
            current.copy(
                items = current.items.filter { it.key !in keys || it.key in searching } + fresh.filter { it.key !in searching },
                paused = false,
            )
        }
        run()
        return fresh.size
    }

    /** Downloaded or on its way. A failed one, or one whose file is gone, is worth looking for again. */
    private fun isHeld(key: String): Boolean =
        work.downloads.value.items.any { it.status != DownloadStatus.Failed && it.logicalContentKey == key && !work.isLost(it) }

    fun remove(key: String) {
        val searching = state.value.items.any { it.key == key && it.state == WantedState.Searching }
        drop(key)
        if (searching) run(restart = true)
    }

    fun removeAll() {
        change { it.copy(items = emptyList()) }
        job?.cancel()
    }

    /** Looks again for one that wasn't found, or for all of them. */
    fun retry(key: String? = null) {
        change {
            it.copy(
                items = it.items.map { item ->
                    if (item.state == WantedState.NotFound && (key == null || item.key == key)) item.copy(state = WantedState.Waiting) else item
                },
                paused = false,
            )
        }
        run()
    }

    fun setPaused(paused: Boolean) {
        if (state.value.paused == paused) return
        change { it.copy(paused = paused, items = it.items.map { item -> if (item.state == WantedState.Searching) item.copy(state = WantedState.Waiting) else item }) }
        if (paused) job?.cancel() else run()
    }

    private fun run(restart: Boolean = false) {
        if (!restart && job?.isActive == true) return
        job?.cancel()
        if (!state.value.hasWork) return
        // Going on is a new try: only what stops from now on counts.
        lastNoRoom = latestNoRoom()
        job = scope.launch {
            var unanswered = 0
            while (true) {
                combine(state, work.downloads) { wanted, downloads ->
                    !wanted.hasWork || downloads.items.count { it.status == DownloadStatus.Downloading } < MaxActive
                }.first { it }
                if (!state.value.hasWork) return@launch
                if (isFull()) {
                    change { it.copy(paused = true) }
                    return@launch
                }
                val next = state.value.items.firstOrNull { it.state != WantedState.NotFound } ?: return@launch
                // The person may have downloaded it from a source in the meantime.
                if (isHeld(next.key)) {
                    drop(next.key)
                    continue
                }
                if (!work.canStart() || work.isOffline()) {
                    delay(OfflineWaitMs)
                    continue
                }
                if (!work.prepare() && unanswered++ < MaxUnanswered) {
                    delay(OfflineWaitMs)
                    continue
                }
                unanswered = 0
                mark(next.key, WantedState.Searching)
                val started = try {
                    startBest(next)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    false
                }
                currentCoroutineContext().ensureActive()
                when {
                    started -> {
                        drop(next.key)
                        if (startFailed) {
                            // Most often the phone is full. The others wait until the person goes on, instead of failing one by one.
                            change { it.copy(paused = it.items.isNotEmpty()) }
                            return@launch
                        }
                    }
                    // The connection went away while looking: that says nothing about the sources.
                    !work.canStart() || work.isOffline() -> mark(next.key, WantedState.Waiting)
                    isFull() -> mark(next.key, WantedState.Waiting)
                    work.openPlayers.value > 0 -> {
                        mark(next.key, WantedState.Waiting)
                        work.openPlayers.first { it == 0 }
                    }
                    else -> mark(next.key, WantedState.NotFound)
                }
            }
        }
    }

    /** Whether the phone has filled up since the queue last went on. */
    private fun isFull(): Boolean = latestNoRoom() > lastNoRoom

    /** When a download last stopped because the phone is full, or 0. One that is only too large doesn't stop the others. */
    private fun latestNoRoom(): Long =
        work.downloads.value.items.filter { it.foundPhoneFull }.maxOfOrNull { it.updatedAtEpochMs } ?: 0L

    private suspend fun startBest(wanted: WantedDownload): Boolean {
        startFailed = false
        for (stream in work.worthTrying(wanted.pick.order(work.sources(wanted))).take(MaxTries)) {
            val ready = try {
                work.ready(wanted, stream)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                null
            } ?: continue
            currentCoroutineContext().ensureActive()
            if (isHeld(wanted.key)) return true
            if (!work.canStart() || isFull()) return false
            when (work.start(wanted, ready)) {
                // A failed start is already visible as a retryable transfer. Trying every
                // provider again here would duplicate the row and hammer a full disk.
                DownloadEnqueueResult.Started, DownloadEnqueueResult.Replaced,
                DownloadEnqueueResult.AlreadyDownloaded -> return true
                DownloadEnqueueResult.Failed -> {
                    startFailed = true
                    return true
                }
                else -> Unit
            }
        }
        return false
    }

    private fun drop(key: String) = change { it.copy(items = it.items.filterNot { item -> item.key == key }) }

    private fun mark(key: String, state: WantedState) =
        change { it.copy(items = it.items.map { item -> if (item.key == key) item.copy(state = state) else item }) }

    private fun change(transform: (WantedDownloads) -> WantedDownloads) {
        _state.update(transform)
        work.save(json.encodeToString(_state.value))
    }

    companion object {
        const val MaxActive = 2
        const val MaxTries = 6
        const val OfflineWaitMs = 15_000L
        const val MaxUnanswered = 4
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}

object DownloadQueue {
    private val runner by lazy {
        DownloadQueueRunner(AppDownloadQueueWork, CoroutineScope(SupervisorJob() + Dispatchers.Main))
    }

    val state: StateFlow<WantedDownloads>
        get() = runner.state

    fun add(wanted: List<WantedDownload>): Int {
        DownloadsRepository.ensureLoaded()
        return runner.add(wanted)
    }

    fun remove(key: String) = runner.remove(key)
    fun removeAll() = runner.removeAll()
    fun retry(key: String? = null) = runner.retry(key)
    internal fun setPaused(paused: Boolean) = runner.setPaused(paused)
    internal fun load() = runner.load()
    internal fun clear() = runner.clear()
}

private object AppDownloadQueueWork : DownloadQueueWork {
    override val downloads: StateFlow<DownloadsUiState>
        get() = DownloadsRepository.uiState

    override val openPlayers: StateFlow<Int>
        get() = PlayerStreamsRepository.openPlayers

    override fun isLost(item: DownloadItem): Boolean = DownloadsRepository.isLost(item)

    override suspend fun isOffline(): Boolean = NetworkStatusRepository.check() == NetworkCondition.NoInternet

    override fun canStart(): Boolean = DownloadsPlatformDownloader.canStartNow()

    override suspend fun prepare(): Boolean {
        AddonRepository.initialize()
        val addons = withTimeoutOrNull(AddonTimeoutMs) {
            AddonRepository.uiState.first { state -> state.addons.none { it.enabled && it.isRefreshing } }
        }?.addons ?: AddonRepository.uiState.value.addons
        val enabled = addons.filter { it.enabled }
        if (enabled.isEmpty() || enabled.any { it.manifest != null }) return true
        AddonRepository.refreshAll()
        return false
    }

    override suspend fun sources(wanted: WantedDownload): List<StreamItem> =
        PlayerStreamsRepository.findSources(
            type = wanted.contentType,
            videoId = wanted.videoId,
            season = wanted.seasonNumber,
            episode = wanted.episodeNumber,
            parentMetaId = wanted.parentMetaId,
            timeoutMs = SearchTimeoutMs,
        )

    override fun worthTrying(streams: List<StreamItem>): List<StreamItem> {
        val settings = DebridSettingsRepository.snapshot()
        return StreamAutoPlaySelector.worthTrying(streams, settings.canResolvePlayableLinks, settings.resolverProviderIds)
    }

    override suspend fun ready(wanted: WantedDownload, stream: StreamItem): StreamItem? = when {
        stream.needsServerPreparation -> ServerStreams.prepareDownload(stream)
        DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream) ->
            (DirectDebridPlaybackResolver.resolveToPlayableStream(stream, wanted.seasonNumber, wanted.episodeNumber)
                as? DirectDebridPlayableResult.Success)?.stream
        else -> stream
    }

    override fun start(wanted: WantedDownload, stream: StreamItem): DownloadEnqueueResult =
        DownloadsRepository.enqueueFromStream(
            contentType = wanted.contentType,
            videoId = wanted.videoId,
            parentMetaId = wanted.parentMetaId,
            parentMetaType = wanted.parentMetaType,
            title = wanted.title,
            logo = wanted.logo,
            poster = wanted.poster,
            background = wanted.background,
            seasonNumber = wanted.seasonNumber,
            episodeNumber = wanted.episodeNumber,
            episodeTitle = wanted.episodeTitle,
            episodeThumbnail = wanted.episodeThumbnail,
            stream = stream,
        )

    override fun load(): String? = DownloadsStorage.loadQueue()
    override fun save(payload: String) = DownloadsStorage.saveQueue(payload)

    private const val SearchTimeoutMs = 45_000L
    private const val AddonTimeoutMs = 30_000L
}
