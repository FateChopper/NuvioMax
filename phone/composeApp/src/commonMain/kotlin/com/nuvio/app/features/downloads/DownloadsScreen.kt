package com.nuvio.app.features.downloads

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.TurnsInto
import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.foldable.FoldEmptyPage
import com.nuvio.app.foldable.FoldTwoPanes
import com.nuvio.app.foldable.glass.foldPanel
import com.nuvio.app.foldable.glass.FoldPageArt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioActionLabel
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.foldable.motion.rememberPageStep
import com.nuvio.app.foldable.roomForTwoPanes
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.action_delete_confirm_message
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import nuvio.composeapp.generated.resources.downloads_delete_message
import nuvio.composeapp.generated.resources.downloads_delete_title
import nuvio.composeapp.generated.resources.downloads_empty_title
import nuvio.composeapp.generated.resources.downloads_episodes
import nuvio.composeapp.generated.resources.downloads_open_directory
import nuvio.composeapp.generated.resources.downloads_open_directory_failed
import nuvio.composeapp.generated.resources.downloads_pause_all
import nuvio.composeapp.generated.resources.downloads_resume_all
import nuvio.composeapp.generated.resources.downloads_section_active
import nuvio.composeapp.generated.resources.downloads_section_downloaded
import nuvio.composeapp.generated.resources.downloads_show_downloads
import nuvio.composeapp.generated.resources.downloads_titles
import nuvio.composeapp.generated.resources.downloads_watched_count
import nuvio.composeapp.generated.resources.episodes_season
import nuvio.composeapp.generated.resources.episodes_specials
import nuvio.composeapp.generated.resources.fold_dl_empty
import nuvio.composeapp.generated.resources.fold_dl_kept
import nuvio.composeapp.generated.resources.fold_dl_remove_all
import nuvio.composeapp.generated.resources.fold_dl_section_next
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onOpenDownload: (DownloadItem) -> Unit,
    onOpenDetails: ((DownloadItem) -> Unit)?,
    initialShowId: String? = null,
    onNavigateToShow: ((showId: String, title: String) -> Unit)? = null,
    onBackFromShow: (() -> Unit)? = null,
) {
    var selectedShowId by rememberSaveable(initialShowId) { mutableStateOf(initialShowId) }
    val downloads = rememberDownloadList(onOpenDownload, onOpenDetails)
    val openDownloadsDirectoryFailedText = stringResource(Res.string.downloads_open_directory_failed)
    val selectedShowTitle = remember(selectedShowId, downloads.items) {
        selectedShowId?.let { showId ->
            downloads.items.firstOrNull { it.isEpisode && it.parentMetaId == showId }?.title
        }
    }
    val pageStep = rememberPageStep(
        page = selectedShowId,
        order = if (selectedShowId == null) 0 else 1,
        backEnabled = selectedShowId != null && onBackFromShow == null,
        onBack = { selectedShowId = null },
    )

    val header = @Composable {
        NuvioScreenHeader(
            title = if (selectedShowId == null) {
                stringResource(Res.string.compose_settings_root_downloads_title)
            } else {
                selectedShowTitle ?: stringResource(Res.string.downloads_show_downloads)
            },
            onBack = {
                if (selectedShowId != null) {
                    onBackFromShow?.invoke() ?: run { selectedShowId = null }
                } else {
                    onBack()
                }
            },
            actions = {
                IconButton(
                    modifier = Modifier.foldPanel(),
                    onClick = {
                        if (!DownloadsPlatformDownloader.openDownloadsDirectory()) {
                            NuvioToastController.show(openDownloadsDirectoryFailedText)
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = stringResource(Res.string.downloads_open_directory),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            },
        )
    }
    val showId = selectedShowId
    val twoPanes = roomForTwoPanes()
    val lists = downloads.rootLists(onOpenDownload) { item ->
        onNavigateToShow?.invoke(item.parentMetaId, item.title) ?: run { selectedShowId = item.parentMetaId }
    }
    // Once there, they stay: a download that finishes must not turn the page over under the reader.
    var panesShown by rememberSaveable { mutableStateOf(false) }
    val bothFilled = lists.loading.rows.isNotEmpty() && lists.ready.rows.isNotEmpty()
    LaunchedEffect(bothFilled) { if (bothFilled) panesShown = true }
    val anyFilled = lists.loading.rows.isNotEmpty() || lists.ready.rows.isNotEmpty()
    if (showId == null && twoPanes && (bothFilled || panesShown && anyFilled)) {
        FoldTwoPanes(
            header = {
                header()
                RootSummary(downloads.items, downloads.queue.items)
            },
            start = { DownloadPane(lists.loading) },
            end = { DownloadPane(lists.ready) },
            modifier = pageStep,
        )
    } else {
        NuvioScreen(pageStep) {
            stickyHeader { header() }
            if (showId == null) {
                downloadsRootContent(downloads.items, downloads.queue.items, lists, twoPanes)
            } else {
                downloadsShowContent(
                    twoPanes = twoPanes,
                    episodes = downloads.items
                        .filter { it.isEpisode && it.parentMetaId == showId }
                        .sortedForSeriesDownloads(),
                    wanted = downloads.queue.items.filter { it.seasonNumber != null && it.parentMetaId == showId },
                    speeds = downloads.speeds,
                    watchStatusOf = downloads.watchStatusOf,
                    onPlay = onOpenDownload,
                    onOpenActions = downloads.onOpenActions,
                )
            }
        }
    }
}

/** Add to the Library's own lazy list so the header stays pinned and no vertical scrollers are nested. */
@Composable
internal fun libraryDownloadItems(
    onOpenDownload: (DownloadItem) -> Unit,
    onOpenDetails: ((DownloadItem) -> Unit)?,
    onOpenShow: (String, String) -> Unit,
): LazyListScope.() -> Unit {
    val downloads = rememberDownloadList(onOpenDownload, onOpenDetails)
    val lists = downloads.rootLists(onOpenDownload) { item -> onOpenShow(item.parentMetaId, item.title) }
    val twoPanes = roomForTwoPanes()
    return { downloadsRootContent(downloads.items, downloads.queue.items, lists, twoPanes, readyFirst = true) }
}

private class DownloadList(
    val items: List<DownloadItem>,
    val queue: WantedDownloads,
    val kept: List<KeptShow>,
    val speeds: Map<String, Long>,
    val watchStatusOf: (DownloadItem) -> DownloadWatchStatus,
    val onOpenActions: (DownloadItem) -> Unit,
)

@Composable
private fun rememberDownloadList(
    onOpenDownload: (DownloadItem) -> Unit,
    onOpenDetails: ((DownloadItem) -> Unit)?,
): DownloadList {
    val uiState by remember {
        DownloadsRepository.ensureLoaded()
        DownloadsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchProgressState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    ScreenActivityEffect(uiState.items.count { it.status == DownloadStatus.Completed }) { active ->
        if (active) DownloadsRepository.markCompletedSeen()
    }

    val queue by DownloadQueue.state.collectAsStateWithLifecycle()
    val kept = KeptShows.value.collect().shows

    var actionsItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteItemId by rememberSaveable { mutableStateOf<String?>(null) }
    val speeds = rememberDownloadSpeeds(uiState.items)
    val watchStatusOf = remember(watchProgressState, watchedState) {
        { item: DownloadItem -> item.watchStatus(watchProgressState) }
    }
    val onOpenActions: (DownloadItem) -> Unit = { actionsItemId = it.id }

    FoldPageArt { uiState.items.firstOrNull()?.let { it.background ?: it.poster } }
    val actionsItem = actionsItemId?.let { id -> uiState.items.firstOrNull { it.id == id } }
    DownloadActionSheet(
        item = actionsItem,
        watchStatus = actionsItem?.let(watchStatusOf) ?: DownloadWatchStatus(),
        onDismiss = { actionsItemId = null },
        onPlay = { actionsItem?.let(onOpenDownload) },
        onToggleTransfer = { actionsItem?.toggleTransfer() },
        onOpenDetails = onOpenDetails?.let { open -> { actionsItem?.let(open) } },
        onDelete = { deleteItemId = actionsItem?.id },
    )

    val deleteItem = deleteItemId?.let { id -> uiState.items.firstOrNull { it.id == id } }
    if (deleteItem != null) {
        DeleteDownloadDialog(
            item = deleteItem,
            onConfirm = {
                DownloadsRepository.cancelDownload(deleteItem.id)
                deleteItemId = null
            },
            onDismiss = { deleteItemId = null },
        )
    }
    return DownloadList(uiState.items, queue, kept, speeds, watchStatusOf, onOpenActions)
}

/** What is on its way, and what is there to watch. */
private class RootLists(val loading: DownloadRowList, val ready: DownloadRowList)

private fun DownloadList.rootLists(
    onPlay: (DownloadItem) -> Unit,
    onOpenShow: (DownloadItem) -> Unit,
): RootLists {
    val wanted = queue
    val activeItems = items.filter { it.status != DownloadStatus.Completed }
    // The header of the active ones already offers "Resume all" for both lists when everything in it is paused.
    val resumeOfferedAbove = activeItems.any { it.status == DownloadStatus.Paused } &&
        activeItems.none { it.status == DownloadStatus.Downloading }
    return RootLists(
        loading = DownloadRowList {
            activeRows(activeItems, wanted, speeds, onOpenActions)
            wantedRows(wanted.items, offerResume = wanted.paused && !resumeOfferedAbove)
            keptRows(kept)
        },
        ready = DownloadRowList { downloadedRows(items.downloadedEntries(), watchStatusOf, onPlay, onOpenShow, onOpenActions) },
    )
}

private fun LazyListScope.downloadsRootContent(
    items: List<DownloadItem>,
    wanted: List<WantedDownload>,
    lists: RootLists,
    twoPanes: Boolean,
    readyFirst: Boolean = false,
) {
    if (items.isEmpty() && lists.loading.rows.isEmpty()) {
        movingItem(key = "empty") {
            FoldEmptyPage(
                icon = Icons.Rounded.Download,
                title = stringResource(Res.string.downloads_empty_title),
                message = stringResource(Res.string.fold_dl_empty),
            )
        }
        return
    }
    movingItem(key = "summary") { RootSummary(items, wanted) }
    if (readyFirst) downloadList("ready", twoPanes, lists.ready)
    downloadList("loading", twoPanes, lists.loading)
    if (!readyFirst) downloadList("ready", twoPanes, lists.ready)
}

@Composable
private fun RootSummary(items: List<DownloadItem>, wanted: List<WantedDownload>) {
    val titleCount = (items.map { it.parentMetaId } + wanted.map { it.parentMetaId }).distinct().size
    SummaryText(
        listOf(
            pluralStringResource(Res.plurals.downloads_titles, titleCount, titleCount),
            formatBytes(items.sumOf { it.sizeOnDiskBytes }),
        ),
    )
}

private fun DownloadRowList.activeRows(
    items: List<DownloadItem>,
    wanted: WantedDownloads,
    speeds: Map<String, Long>,
    onOpenActions: (DownloadItem) -> Unit,
) {
    if (items.isEmpty()) return
    heading("active_header") {
        val hasDownloading = items.any { it.status == DownloadStatus.Downloading }
        val hasPaused = items.any { it.status == DownloadStatus.Paused }
        SectionHeader(
            title = stringResource(Res.string.downloads_section_active),
            actionText = when {
                items.size < 2 && wanted.items.isEmpty() -> null
                hasDownloading -> stringResource(Res.string.downloads_pause_all)
                hasPaused -> stringResource(Res.string.downloads_resume_all)
                else -> null
            },
            onAction = {
                if (hasDownloading) {
                    DownloadsRepository.pauseActiveDownloads()
                } else {
                    DownloadsRepository.resumePausedDownloads()
                }
            },
        )
    }
    items.forEach { item ->
        row("active:${item.id}") {
            ActiveDownloadRow(
                item = item,
                speedBytesPerSecond = speeds[item.id],
                inShowPage = false,
                onToggle = item::toggleTransfer,
                onOpenActions = { onOpenActions(item) },
            )
        }
    }
}

private fun DownloadRowList.downloadedRows(
    entries: List<DownloadedEntry>,
    watchStatusOf: (DownloadItem) -> DownloadWatchStatus,
    onPlay: (DownloadItem) -> Unit,
    onOpenShow: (DownloadItem) -> Unit,
    onOpenActions: (DownloadItem) -> Unit,
) {
    if (entries.isEmpty()) return
    heading("downloaded_header") {
        SectionHeader(title = stringResource(Res.string.downloads_section_downloaded))
    }
    entries.forEach { entry ->
        row(entry.key) {
            when (entry) {
                is DownloadedEntry.Movie -> DownloadedMovieRow(
                    item = entry.item,
                    watchStatus = watchStatusOf(entry.item),
                    onPlay = { onPlay(entry.item) },
                    onOpenActions = { onOpenActions(entry.item) },
                )
                is DownloadedEntry.Show -> DownloadedShowRow(
                    cover = entry.episodes.first(),
                    episodeCount = entry.episodes.size,
                    sizeBytes = entry.episodes.sumOf { it.sizeOnDiskBytes },
                    downloadingCount = entry.downloadingCount,
                    onOpen = { onOpenShow(entry.episodes.first()) },
                )
            }
        }
    }
}

private fun LazyListScope.downloadsShowContent(
    twoPanes: Boolean,
    episodes: List<DownloadItem>,
    wanted: List<WantedDownload>,
    speeds: Map<String, Long>,
    watchStatusOf: (DownloadItem) -> DownloadWatchStatus,
    onPlay: (DownloadItem) -> Unit,
    onOpenActions: (DownloadItem) -> Unit,
) {
    if (episodes.isEmpty() && wanted.isEmpty()) {
        movingItem(key = "empty") {
            FoldEmptyPage(icon = Icons.Rounded.Download, title = stringResource(Res.string.downloads_empty_title))
        }
        return
    }

    movingItem(key = "summary") {
        val watchedCount = episodes.count { watchStatusOf(it).isWatched }
        SummaryText(
            listOfNotNull(
                pluralStringResource(Res.plurals.downloads_episodes, episodes.size, episodes.size),
                formatBytes(episodes.sumOf { it.sizeOnDiskBytes }),
                stringResource(Res.string.downloads_watched_count, watchedCount).takeIf { watchedCount > 0 },
            ),
        )
    }

    downloadList("wanted", twoPanes, DownloadRowList { wantedRows(wanted, offerResume = false) })

    episodes
        .groupBy { it.seasonNumber ?: 0 }
        .toList()
        .sortedBy { (season, _) -> season }
        .forEach { (season, seasonEpisodes) ->
            movingItem(key = "season_$season") {
                SectionHeader(
                    title = if (season == 0) {
                        stringResource(Res.string.episodes_specials)
                    } else {
                        stringResource(Res.string.episodes_season, season)
                    },
                    detail = listOf(
                        pluralStringResource(Res.plurals.downloads_episodes, seasonEpisodes.size, seasonEpisodes.size),
                        formatBytes(seasonEpisodes.sumOf { it.sizeOnDiskBytes }),
                    ).joinToString(DownloadTextSeparator),
                )
            }
            val rows = DownloadRowList {
                seasonEpisodes.forEach { item ->
                    row("episode:${item.id}") {
                        if (item.status == DownloadStatus.Completed) {
                            DownloadedEpisodeRow(
                                item = item,
                                watchStatus = watchStatusOf(item),
                                onPlay = { onPlay(item) },
                                onOpenActions = { onOpenActions(item) },
                            )
                        } else {
                            ActiveDownloadRow(
                                item = item,
                                speedBytesPerSecond = speeds[item.id],
                                inShowPage = true,
                                onToggle = item::toggleTransfer,
                                onOpenActions = { onOpenActions(item) },
                            )
                        }
                    }
                }
            }
            downloadList("season_$season", twoPanes, rows)
        }
}

private fun DownloadRowList.wantedRows(wanted: List<WantedDownload>, offerResume: Boolean) {
    if (wanted.isEmpty()) return
    heading("wanted_header") {
        SectionHeader(
            title = stringResource(Res.string.fold_dl_section_next),
            actionText = when {
                offerResume -> stringResource(Res.string.downloads_resume_all)
                wanted.size > 1 -> stringResource(Res.string.fold_dl_remove_all)
                else -> null
            },
            onAction = {
                if (offerResume) DownloadsRepository.resumePausedDownloads() else wanted.forEach { DownloadQueue.remove(it.key) }
            },
        )
    }
    wanted.distinctBy { it.key }.forEach { item ->
        row("wanted:${item.key}") {
            WantedDownloadRow(
                item = item,
                onRetry = { DownloadQueue.retry(item.key) },
                onRemove = { DownloadQueue.remove(item.key) },
            )
        }
    }
}

private fun DownloadRowList.keptRows(shows: List<KeptShow>) {
    if (shows.isEmpty()) return
    heading("kept_header") { SectionHeader(title = stringResource(Res.string.fold_dl_kept)) }
    shows.forEach { show ->
        row("kept:${show.metaId}") {
            KeptShowRow(show) { KeptShows.value.update { it.without(show.metaId) } }
        }
    }
}

@Composable
private fun SummaryText(parts: List<String>) {
    Text(
        text = parts.joinToString(DownloadTextSeparator),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.nuvio.colors.textSecondary,
    )
}

@Composable
private fun SectionHeader(
    title: String,
    detail: String? = null,
    actionText: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = NuvioTokens.Space.s8),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NuvioSectionLabel(text = title)
        TurnsInto(actionText to detail) { (action, words) ->
            when {
                action != null -> NuvioActionLabel(text = action, onClick = onAction)
                words != null -> Text(
                    text = words,
                    style = MaterialTheme.nuvioTypeScale.bodySm,
                    color = MaterialTheme.nuvio.colors.textMuted,
                )
            }
        }
    }
}

@Composable
private fun DeleteDownloadDialog(
    item: DownloadItem,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val name = listOfNotNull(item.title, item.episodeCode()).joinToString(" ")
    val sizeBytes = item.sizeOnDiskBytes
    NuvioStatusModal(
        title = stringResource(Res.string.downloads_delete_title, name),
        message = if (sizeBytes > 0L) {
            stringResource(Res.string.downloads_delete_message, formatBytes(sizeBytes))
        } else {
            stringResource(Res.string.action_delete_confirm_message)
        },
        isVisible = true,
        destructive = true,
        confirmText = stringResource(Res.string.action_delete),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

internal sealed interface DownloadedEntry {
    val key: String
    val addedAtEpochMs: Long

    data class Movie(val item: DownloadItem) : DownloadedEntry {
        override val key: String get() = "movie:${item.id}"
        override val addedAtEpochMs: Long get() = item.createdAtEpochMs
    }

    data class Show(
        val episodes: List<DownloadItem>,
        val downloadingCount: Int,
    ) : DownloadedEntry {
        override val key: String get() = "show:${episodes.first().parentMetaId}"
        override val addedAtEpochMs: Long get() = episodes.maxOf { it.createdAtEpochMs }
    }
}

internal fun List<DownloadItem>.downloadedEntries(): List<DownloadedEntry> {
    val completed = filter { it.status == DownloadStatus.Completed }
    val downloadingByShow = filter { it.isEpisode && it.status != DownloadStatus.Completed }
        .groupingBy { it.parentMetaId }
        .eachCount()
    val movies = completed
        .filterNot { it.isEpisode }
        .map { DownloadedEntry.Movie(it) }
    val shows = completed
        .filter { it.isEpisode }
        .groupBy { it.parentMetaId }
        .map { (showId, episodes) ->
            DownloadedEntry.Show(
                episodes = episodes.sortedForSeriesDownloads(),
                downloadingCount = downloadingByShow[showId] ?: 0,
            )
        }
    return (movies + shows).sortedByDescending { it.addedAtEpochMs }
}

private fun DownloadItem.toggleTransfer() {
    when (status) {
        DownloadStatus.Downloading -> DownloadsRepository.pauseDownload(id)
        DownloadStatus.Paused -> DownloadsRepository.resumeDownload(id)
        DownloadStatus.Failed -> DownloadsRepository.retryDownload(id)
        DownloadStatus.Completed -> Unit
    }
}
