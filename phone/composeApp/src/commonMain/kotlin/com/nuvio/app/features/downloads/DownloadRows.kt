package com.nuvio.app.features.downloads

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.SignSwap
import com.nuvio.app.foldable.motion.ComesAndGoes
import com.nuvio.app.foldable.motion.TurnsInto
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.accentBrush
import com.nuvio.app.core.ui.gradientMask
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.themePalette
import com.nuvio.app.features.p2p.P2pDownloadStreamStats
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_resume
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.compose_action_pause
import nuvio.composeapp.generated.resources.details_actions_menu_label
import nuvio.composeapp.generated.resources.downloads_downloading_count
import nuvio.composeapp.generated.resources.downloads_episodes
import nuvio.composeapp.generated.resources.downloads_no_room
import nuvio.composeapp.generated.resources.downloads_speed
import nuvio.composeapp.generated.resources.downloads_status_downloading
import nuvio.composeapp.generated.resources.downloads_status_failed
import nuvio.composeapp.generated.resources.downloads_status_paused
import nuvio.composeapp.generated.resources.downloads_too_large
import nuvio.composeapp.generated.resources.downloads_torrent_waiting
import nuvio.composeapp.generated.resources.episodes_cd_watched
import nuvio.composeapp.generated.resources.fold_dl_keep_stop
import nuvio.composeapp.generated.resources.fold_dl_kept_count
import nuvio.composeapp.generated.resources.fold_dl_not_found
import nuvio.composeapp.generated.resources.fold_dl_remove
import nuvio.composeapp.generated.resources.fold_dl_searching
import nuvio.composeapp.generated.resources.fold_dl_waiting
import nuvio.composeapp.generated.resources.home_continue_watching_watched
import nuvio.composeapp.generated.resources.media_movie
import nuvio.composeapp.generated.resources.media_series
import nuvio.composeapp.generated.resources.player_torrent_connecting_peers
import nuvio.composeapp.generated.resources.player_torrent_peer_info
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ActiveDownloadRow(
    item: DownloadItem,
    speedBytesPerSecond: Long?,
    inShowPage: Boolean,
    onToggle: () -> Unit,
    onOpenActions: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val progress by animateFloatAsState(targetValue = item.progressFraction, label = "downloadProgress")
    val torrentStats by DownloadTorrentStatsStore.stats.collectAsState()
    val queuedTorrents by DownloadTorrentStatsStore.queued.collectAsState()
    DownloadRow(
        artwork = {
            DownloadThumbnail(imageUrl = item.landscapeArtwork())
        },
        title = if (inShowPage) item.episodeDisplayTitle() else item.title,
        subtitle = if (inShowPage) null else item.episodeLabel(),
        onClick = onOpenActions,
        onLongClick = onOpenActions,
        footer = {
            TurnsInto(item, Modifier.fillMaxWidth(), kind = { it.status }) { now ->
                if (now.status == DownloadStatus.Failed) {
                    StatusText(
                        text = when {
                            now.foundPhoneFull -> stringResource(Res.string.downloads_no_room)
                            now.isTooLarge -> stringResource(Res.string.downloads_too_large)
                            else -> now.errorMessage ?: stringResource(Res.string.downloads_status_failed)
                        },
                        color = tokens.colors.danger,
                    )
                } else {
                    StatusText(text = activeStatusText(now, speedBytesPerSecond))
                    if (now.torrentSource != null && now.status == DownloadStatus.Downloading) {
                        StatusText(
                            text = if (now.id in queuedTorrents) {
                                stringResource(Res.string.downloads_torrent_waiting)
                            } else {
                                torrentStatusText(torrentStats[now.id])
                            },
                            modifier = Modifier.padding(top = NuvioTokens.Space.s2),
                        )
                    }
                }
            }
        },
        trailing = {
            TransferButton(item = item, progress = progress, onClick = onToggle)
        },
    )
}

/** One that waits for its turn, or that no source was found for. */
@Composable
internal fun WantedDownloadRow(
    item: WantedDownload,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    DownloadRow(
        artwork = {
            DownloadThumbnail(imageUrl = listOf(item.episodeThumbnail, item.background, item.poster).firstOrNull { !it.isNullOrBlank() })
        },
        title = item.title,
        subtitle = listOfNotNull(
            localizedSeasonEpisodeCode(item.seasonNumber, item.episodeNumber),
            item.episodeTitle?.trim()?.takeIf { it.isNotBlank() },
        ).joinToString(DownloadTextSeparator),
        onClick = { if (item.state == WantedState.NotFound) onRetry() },
        onLongClick = null,
        footer = {
            TurnsInto(item.state, Modifier.fillMaxWidth()) { now ->
                when (now) {
                    WantedState.Waiting -> StatusText(text = stringResource(Res.string.fold_dl_waiting))
                    WantedState.Searching -> StatusText(text = stringResource(Res.string.fold_dl_searching))
                    WantedState.NotFound -> StatusText(text = stringResource(Res.string.fold_dl_not_found), color = tokens.colors.danger)
                }
            }
        },
        trailing = {
            ComesAndGoes(Unit.takeIf { item.state == WantedState.NotFound }) {
                IconButton(onClick = onRetry) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(Res.string.action_retry), tint = tokens.colors.danger)
                }
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(Res.string.fold_dl_remove), tint = tokens.colors.textMuted)
            }
        },
    )
}

@Composable
internal fun KeptShowRow(show: KeptShow, onRemove: () -> Unit) {
    DownloadRow(
        artwork = { DownloadThumbnail(imageUrl = listOf(show.background, show.poster).firstOrNull { !it.isNullOrBlank() }) },
        title = show.title,
        subtitle = pluralStringResource(Res.plurals.fold_dl_kept_count, show.count, show.count),
        onClick = null,
        onLongClick = null,
        trailing = {
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(Res.string.fold_dl_keep_stop),
                    tint = MaterialTheme.nuvio.colors.textMuted,
                )
            }
        },
    )
}

@Composable
internal fun DownloadedMovieRow(
    item: DownloadItem,
    watchStatus: DownloadWatchStatus,
    onPlay: () -> Unit,
    onOpenActions: () -> Unit,
) {
    DownloadRow(
        artwork = {
            DownloadPoster(item = item)
        },
        title = item.title,
        subtitle = listOf(
            stringResource(Res.string.media_movie),
            formatBytes(item.sizeOnDiskBytes),
        ).joinToString(DownloadTextSeparator),
        onClick = onPlay,
        onLongClick = onOpenActions,
        footer = {
            watchStatusText(watchStatus)?.let { StatusText(text = it) }
        },
        trailing = {
            MoreActionsButton(onClick = onOpenActions)
        },
    )
}

@Composable
internal fun DownloadedShowRow(
    cover: DownloadItem,
    episodeCount: Int,
    sizeBytes: Long,
    downloadingCount: Int,
    onOpen: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    DownloadRow(
        artwork = {
            DownloadPoster(item = cover)
        },
        title = cover.title,
        subtitle = listOf(
            stringResource(Res.string.media_series),
            pluralStringResource(Res.plurals.downloads_episodes, episodeCount, episodeCount),
            formatBytes(sizeBytes),
        ).joinToString(DownloadTextSeparator),
        onClick = onOpen,
        onLongClick = null,
        footer = {
            if (downloadingCount > 0) {
                StatusText(text = stringResource(Res.string.downloads_downloading_count, downloadingCount))
            }
        },
        trailing = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = tokens.colors.textMuted,
                modifier = Modifier.padding(horizontal = NuvioTokens.Space.s12),
            )
        },
    )
}

@Composable
internal fun DownloadedEpisodeRow(
    item: DownloadItem,
    watchStatus: DownloadWatchStatus,
    onPlay: () -> Unit,
    onOpenActions: () -> Unit,
) {
    DownloadRow(
        artwork = {
            DownloadThumbnail(
                imageUrl = item.landscapeArtwork(),
                watchProgress = watchStatus.progress,
            )
        },
        title = item.episodeDisplayTitle(),
        subtitle = listOfNotNull(
            formatBytes(item.sizeOnDiskBytes),
            watchStatusText(watchStatus),
        ).joinToString(DownloadTextSeparator),
        onClick = onPlay,
        onLongClick = onOpenActions,
        trailing = {
            MoreActionsButton(onClick = onOpenActions)
        },
    )
}

@Composable
private fun DownloadRow(
    artwork: @Composable () -> Unit,
    title: String,
    subtitle: String?,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    footer: @Composable ColumnScope.() -> Unit = {},
    trailing: @Composable () -> Unit = {},
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        artwork()
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = tokens.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.nuvioTypeScale.bodySm,
                    color = tokens.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            footer()
        }
        trailing()
    }
}

@Composable
private fun TransferButton(
    item: DownloadItem,
    progress: Float,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    IconButton(onClick = onClick) { SignSwap(item.status == DownloadStatus.Failed) { failed ->
        if (failed) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = stringResource(Res.string.action_retry),
                tint = tokens.colors.danger,
            )
        } else {
            val isDownloading = item.status == DownloadStatus.Downloading
            val trackColor = tokens.colors.borderStrong
            val strokeWidth = NuvioTokens.Space.s2
            val ringColor = if (isDownloading) Color.White else tokens.colors.textMuted
            val ringModifier = Modifier
                .size(NuvioTokens.Space.s32)
                .then(
                    if (isDownloading) {
                        Modifier.gradientMask(MaterialTheme.themePalette.accentBrush())
                    } else {
                        Modifier
                    },
                )
            Box(
                modifier = Modifier
                    .size(NuvioTokens.Space.s32)
                    .drawBehind {
                        val strokePx = strokeWidth.toPx()
                        drawCircle(
                            color = trackColor,
                            radius = (size.minDimension - strokePx) / 2f,
                            style = Stroke(width = strokePx),
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (isDownloading && !item.hasKnownSize) {
                    CircularProgressIndicator(
                        modifier = ringModifier,
                        color = ringColor,
                        strokeWidth = strokeWidth,
                        trackColor = Color.Transparent,
                    )
                } else {
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = ringModifier,
                        color = ringColor,
                        strokeWidth = strokeWidth,
                        trackColor = Color.Transparent,
                        gapSize = NuvioTokens.Space.none,
                    )
                }
                SignSwap(isDownloading) { loads ->
                    Icon(
                        imageVector = if (loads) Icons.Rounded.Pause else Icons.Rounded.Download,
                        contentDescription = stringResource(if (loads) Res.string.compose_action_pause else Res.string.action_resume),
                        tint = tokens.colors.textPrimary,
                        modifier = Modifier.size(NuvioTokens.Icon.sm),
                    )
                }
            }
        }
    } }
}

@Composable
private fun MoreActionsButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = stringResource(Res.string.details_actions_menu_label),
            tint = MaterialTheme.nuvio.colors.textSecondary,
        )
    }
}

@Composable
private fun StatusText(
    text: String,
    color: Color = MaterialTheme.nuvio.colors.textMuted,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.nuvioTypeScale.bodySm,
        color = color,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun torrentStatusText(stats: P2pDownloadStreamStats?): String =
    if (stats == null || stats.connectedPeers <= 0) {
        stringResource(Res.string.player_torrent_connecting_peers)
    } else {
        stringResource(Res.string.player_torrent_peer_info, stats.connectedSeeds, stats.connectedPeers)
    }

@Composable
private fun activeStatusText(item: DownloadItem, speedBytesPerSecond: Long?): String {
    val total = item.totalBytes?.takeIf { it > 0L }
    val transferred = if (total != null) {
        "${formatBytes(item.downloadedBytes)} / ${formatBytes(total)}"
    } else {
        formatBytes(item.downloadedBytes)
    }
    if (item.status == DownloadStatus.Paused) {
        return stringResource(Res.string.downloads_status_paused, transferred)
    }
    val percent = "${(item.progressFraction * 100f).toInt()}%"
    val speed = speedBytesPerSecond?.takeIf { it > 0L }
    if (speed == null) {
        return if (total != null) {
            listOf(percent, transferred).joinToString(DownloadTextSeparator)
        } else {
            stringResource(Res.string.downloads_status_downloading, transferred)
        }
    }
    val speedText = stringResource(Res.string.downloads_speed, formatBytes(speed))
    if (total == null) {
        return listOf(transferred, speedText).joinToString(DownloadTextSeparator)
    }
    val timeLeft = formatTimeLeft((total - item.downloadedBytes).coerceAtLeast(0L) * 1_000L / speed)
    return listOf(percent, speedText, timeLeft).joinToString(DownloadTextSeparator)
}

@Composable
private fun watchStatusText(status: DownloadWatchStatus): String? = when {
    status.isWatched -> stringResource(Res.string.episodes_cd_watched)
    status.remainingMs > 0L -> formatTimeLeft(status.remainingMs)
    status.progress > 0f -> stringResource(
        Res.string.home_continue_watching_watched,
        "${(status.progress * 100f).toInt()}%",
    )
    else -> null
}
