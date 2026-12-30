package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import com.nuvio.app.core.ui.collectMappedAsState
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.player.PlayerStreamsRepository
import com.nuvio.app.features.player.playbackCacheUsableSpaceBytes
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.NetworkKind
import com.nuvio.app.features.streams.currentNetworkKind
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watched.releasedMainSeasonEpisodes
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.foldable.ProfileValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** A show whose next [count] episodes to watch stay downloaded. */
@Serializable
internal data class KeptShow(
    val metaId: String,
    val metaType: String,
    val title: String,
    val poster: String? = null,
    val background: String? = null,
    val count: Int,
    val maxHeight: Int? = null,
    val removeWatched: Boolean = false,
    /** What this asked for, as [downloadKey]. One of these that is gone was removed by the person, and stays away. */
    val fetched: Set<String> = emptySet(),
)

@Serializable
internal data class KeptShowList(val shows: List<KeptShow> = emptyList()) {
    fun of(metaId: String): KeptShow? = shows.firstOrNull { it.metaId == metaId }
    fun with(show: KeptShow) = KeptShowList(shows.filterNot { it.metaId == show.metaId } + show)
    fun without(metaId: String) = KeptShowList(shows.filterNot { it.metaId == metaId })
}

internal class KeptPlan(val fetch: List<MetaVideo>, val remove: List<DownloadItem>)

/**
 * What to do so that the next episodes of [show] are here. [episodes] are those that are out, in order. Only downloads
 * that the show itself asked for are ever removed, and only finished ones. With [retry], it asks again for those that
 * failed or weren't found.
 */
internal fun planKeptShow(
    show: KeptShow,
    episodes: List<MetaVideo>,
    isWatched: (MetaVideo) -> Boolean,
    downloads: List<DownloadItem>,
    queued: List<WantedDownload>,
    retry: Boolean,
    isWatchedDownload: (DownloadItem) -> Boolean,
): KeptPlan {
    fun MetaVideo.key() = downloadKey(show.metaId, season, episode)
    val here = downloads.filter { it.parentMetaId == show.metaId }
    val known = here.mapTo(HashSet()) { it.logicalContentKey } + queued.map { it.key }
    val stuck = if (!retry) emptySet() else {
        here.filter { it.status == DownloadStatus.Failed }.mapTo(HashSet()) { it.logicalContentKey } +
            queued.filter { it.state == WantedState.NotFound }.map { it.key }
    }
    val next = episodes
        .drop(episodes.indexOfLast(isWatched) + 1)
        .filterNot { it.key() in show.fetched && it.key() !in known }
        .take(show.count)
    return KeptPlan(
        fetch = next.filter { it.key() !in known || it.key() in stuck },
        remove = if (!show.removeWatched) emptyList() else here.filter {
            it.status == DownloadStatus.Completed && it.logicalContentKey in show.fetched && isWatchedDownload(it)
        },
    )
}

/**
 * Keeps the next episodes of the shows a person chose downloaded, and clears away the ones they have watched if they
 * want that. Off for every show until it is turned on. The idea is from NuvioRoid (GPL-3.0).
 */
internal object KeptShows {
    val counts = listOf(1, 2, 3, 5)

    val value = ProfileValue("fold_kept_shows", KeptShowList.serializer(), KeptShowList())

    private class Episodes(val meta: MetaDetails, val read: TimeMark)

    private val read = mutableMapOf<String, Episodes>()
    private val retried = mutableMapOf<String, TimeMark>()

    /** Keeps [count] episodes of [meta] from now on, or none. Downloads that are already here stay. */
    fun keep(meta: MetaDetails, count: Int?, maxHeight: Int?, removeWatched: Boolean) = value.update { list ->
        if (count == null) {
            list.without(meta.id)
        } else {
            val before = list.of(meta.id)
            list.with(
                KeptShow(
                    metaId = meta.id,
                    metaType = meta.type,
                    title = meta.name,
                    poster = meta.poster,
                    background = meta.background,
                    count = count,
                    maxHeight = maxHeight,
                    removeWatched = removeWatched,
                    fetched = before?.fetched.orEmpty(),
                ),
            )
        }
    }

    /** Looks after the shows for as long as it is called: when one is added, when something was watched, when Wi-Fi or the queue comes back, and now and then. */
    suspend fun lookAfter() {
        delay(StartDelay)
        combine(
            value.state.map { value.current.shows.map { show -> show.copy(fetched = emptySet()) } },
            WatchedRepository.uiState.map { it.watchedKeys },
            PlayerStreamsRepository.openPlayers.map { it > 0 },
            combine(onWifi, DownloadQueue.state.map { it.paused }, ::Pair),
        ) { shows, watched, playing, held -> Occasion(shows, watched, playing, held) }
            .distinctUntilChanged()
            .collectLatest { (shows, _, playing) ->
                if (shows.isEmpty() || playing) return@collectLatest
                // Several episodes marked at once, or a sync, count as one change.
                delay(Settle)
                while (true) {
                    for (show in shows) {
                        try {
                            check(show.metaId)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            // Asked again next time.
                        }
                    }
                    delay(Again)
                }
            }
    }

    private suspend fun check(metaId: String) {
        // A new episode often has no source on its first day.
        val retry = retried[metaId]?.let { it.elapsedNow() >= Again } ?: true
        val show = value.current.of(metaId) ?: return
        val meta = episodesOf(show) ?: return
        val downloads = DownloadsRepository.uiState.value.items
        val queue = DownloadQueue.state.value
        val progress = WatchProgressRepository.uiState.value
        val plan = withContext(Dispatchers.Default) {
            planKeptShow(
                show = show,
                episodes = meta.releasedMainSeasonEpisodes(CurrentDateProvider.todayIsoDate())
                    .filter { it.season != null && it.episode != null },
                isWatched = { WatchedRepository.isWatched(meta.id, meta.type, it.season, it.episode) },
                downloads = downloads,
                queued = queue.items,
                retry = retry,
                isWatchedDownload = { it.watchStatus(progress).isWatched },
            )
        }
        plan.remove.forEach { DownloadsRepository.cancelDownload(it.id) }
        // Adding to a queue that the person paused would start it.
        if (plan.fetch.isEmpty() || queue.paused || !hasRoom() || !isOnWifi()) return
        val pick = DownloadPick(maxHeight = show.maxHeight)
        value.update { list ->
            val now = list.of(metaId) ?: return@update list
            val asked = plan.fetch.map { downloadKey(metaId, it.season, it.episode) }
            list.with(now.copy(fetched = (now.fetched + asked).toList().takeLast(Remembered).toSet()))
        }
        if (retry) retried[metaId] = TimeSource.Monotonic.markNow()
        DownloadQueue.add(plan.fetch.map { meta.wanted(it, pick) })
    }

    private suspend fun episodesOf(show: KeptShow): MetaDetails? {
        read[show.metaId]?.takeIf { it.read.elapsedNow() < Again }?.let { return it.meta }
        val meta = MetaDetailsRepository.fetch(show.metaType, show.metaId, cacheResult = false) ?: return null
        read[show.metaId] = Episodes(meta, TimeSource.Monotonic.markNow())
        return meta
    }

    /** Whether to look after the shows again: when any of this changes. */
    private data class Occasion(val shows: List<KeptShow>, val watched: Set<String>, val playing: Boolean, val held: Pair<Boolean, Boolean>)

    private fun isOnWifi() = currentNetworkKind() != NetworkKind.CELLULAR

    /** Only reads what the app already knows about its network. */
    private val onWifi = flow {
        while (true) {
            emit(isOnWifi())
            delay(NetworkLook)
        }
    }.distinctUntilChanged()

    /** iOS doesn't tell, and answers 0. */
    private suspend fun hasRoom(): Boolean =
        withContext(Dispatchers.Default) { playbackCacheUsableSpaceBytes() }.let { it <= 0L || it > SpareBytes }

    private val StartDelay = 15.seconds
    private val Settle = 5.seconds
    private val Again = 6.hours
    private val NetworkLook = 20.seconds
    private const val Remembered = 300
    /** Left free for the rest of the phone. */
    private const val SpareBytes = 5_000_000_000L
}

@Composable
internal fun KeptShowsEffect() {
    val profileId by ProfileRepository.state.collectMappedAsState { it.activeProfile?.profileIndex }
    LaunchedEffect(profileId) { if (profileId != null) KeptShows.lookAfter() }
}
