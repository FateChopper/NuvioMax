package com.nuvio.app.features.downloads

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.movingItems
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import com.nuvio.app.core.ui.Checkbox
import com.nuvio.app.core.ui.FilterChip
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nuvio.app.core.i18n.localizedEpisodeTitle
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.normalizeSeasonNumber
import com.nuvio.app.features.details.seasonSortKey
import com.nuvio.app.features.watched.releasedPlayableEpisodes
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.foldable.foldPane
import com.nuvio.app.foldable.glass.FoldDialogGlass
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.episodes_season
import nuvio.composeapp.generated.resources.episodes_specials
import nuvio.composeapp.generated.resources.fold_dl_added
import nuvio.composeapp.generated.resources.fold_dl_already
import nuvio.composeapp.generated.resources.fold_dl_here
import nuvio.composeapp.generated.resources.fold_dl_keep
import nuvio.composeapp.generated.resources.fold_dl_keep_hint
import nuvio.composeapp.generated.resources.fold_dl_keep_off
import nuvio.composeapp.generated.resources.fold_dl_keep_remove
import nuvio.composeapp.generated.resources.fold_dl_not_out
import nuvio.composeapp.generated.resources.fold_dl_quality
import nuvio.composeapp.generated.resources.fold_dl_quality_best
import nuvio.composeapp.generated.resources.fold_dl_quality_hint
import nuvio.composeapp.generated.resources.fold_dl_same_source
import nuvio.composeapp.generated.resources.fold_dl_select_all
import nuvio.composeapp.generated.resources.fold_dl_select_none
import nuvio.composeapp.generated.resources.fold_dl_select_unwatched
import nuvio.composeapp.generated.resources.fold_dl_start_episodes
import nuvio.composeapp.generated.resources.fold_dl_start_film
import nuvio.composeapp.generated.resources.fold_dl_title
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.core.ui.felt
import com.nuvio.app.foldable.motion.sinks

/** The heights offered, with the usual names for them. Null is the best there is. */
private val qualities = listOf(null to null, 2160 to "4K", 1080 to "1080p", 720 to "720p")

/** Full HD looks sharp on a phone at a fraction of a 4K file's size. */
private const val DefaultHeight = 1080

internal fun MetaDetails.wanted(episode: MetaVideo?, pick: DownloadPick) = WantedDownload(
    contentType = type,
    videoId = episode?.id ?: id,
    parentMetaId = id,
    parentMetaType = type,
    title = name,
    logo = logo,
    poster = poster,
    background = background,
    seasonNumber = episode?.season,
    episodeNumber = episode?.episode,
    episodeTitle = episode?.title,
    episodeThumbnail = episode?.thumbnail,
    pick = pick,
)

/**
 * Chooses what to download of [meta]: a film, a whole season, or any episodes of any seasons. With
 * [like], a source the person picked, the rest comes from the same release where there is one.
 */
@Composable
internal fun DownloadPicker(
    meta: MetaDetails,
    initialSeason: Int?,
    isWatched: (MetaVideo) -> Boolean,
    like: DownloadPick? = null,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val downloads by remember {
        DownloadsRepository.ensureLoaded()
        DownloadsRepository.uiState
    }.collectAsState()
    val queue by DownloadQueue.state.collectAsState()
    val episodes = remember(meta) {
        // Without a number it can't be told apart from the others once it is downloaded.
        meta.releasedPlayableEpisodes(CurrentDateProvider.todayIsoDate()).filter { it.season != null && it.episode != null }
    }
    val seasons = remember(episodes) { episodes.map { normalizeSeasonNumber(it.season) }.distinct().sortedBy(::seasonSortKey) }
    val ofTitle = remember(downloads) { downloads.items.filter { it.parentMetaId.trim() == meta.id.trim() } }
    // Files are only looked for when a download comes, goes or ends, not with every step of a running one.
    val lost = remember(ofTitle.map { it.logicalContentKey to it.status }) {
        ofTitle.filter(DownloadsRepository::isLost).mapTo(HashSet()) { it.logicalContentKey }
    }
    val held = remember(ofTitle, lost, queue) {
        ofTitle.filter { it.status != DownloadStatus.Failed && it.logicalContentKey !in lost }.mapTo(HashSet()) { it.logicalContentKey } +
            queue.items.filter { it.state != WantedState.NotFound }.map { it.key }
    }
    fun MetaVideo.isHeld() = downloadKey(meta.id, season, episode) in held

    var season by rememberSaveable(meta.id) { mutableStateOf(initialSeason?.let(::normalizeSeasonNumber)?.takeIf { it in seasons } ?: seasons.firstOrNull()) }
    var chosen by rememberSaveable(meta.id) { mutableStateOf(emptyList<String>()) }
    var height by rememberSaveable(meta.id) { mutableStateOf<Int?>(DefaultHeight) }
    val shown = remember(episodes, season) { episodes.filter { normalizeSeasonNumber(it.season) == season } }
    val picked = remember(episodes, chosen, held) { episodes.filter { it.id in chosen && !it.isHeld() } }
    // A show whose episodes are not out yet is not a film.
    val isFilm = episodes.isEmpty() && meta.videos.isEmpty()
    val filmHeld = isFilm && downloadKey(meta.id, null, null) in held

    fun choose(from: List<MetaVideo>) {
        val here = shown.mapTo(HashSet()) { it.id }
        chosen = chosen.filterNot { it in here } + from.filterNot { it.isHeld() }.map { it.id }
    }

    fun start() {
        val pick = like ?: DownloadPick(maxHeight = height)
        val added = DownloadQueue.add(if (isFilm) listOf(meta.wanted(null, pick)) else picked.map { meta.wanted(it, pick) })
        scope.launch {
            NuvioToastController.show(
                if (added > 0) getPluralString(Res.plurals.fold_dl_added, added, added) else getString(Res.string.fold_dl_already),
            )
            onDismiss()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), contentAlignment = Alignment.Center) {
            FoldDialogGlass(Modifier.foldPane().widthIn(max = 600.dp).fillMaxWidth().heightIn(max = 720.dp)) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(Res.string.fold_dl_title), style = MaterialTheme.typography.titleLarge)
                            Text(
                                meta.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.nuvio.colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(Res.string.action_close))
                        }
                    }
                    if (like != null) {
                        Text(stringResource(Res.string.fold_dl_same_source), style = MaterialTheme.typography.labelLarge)
                    } else {
                        Text(stringResource(Res.string.fold_dl_quality), style = MaterialTheme.typography.labelLarge)
                        Chips {
                            qualities.forEach { (lines, name) ->
                                FilterChip(
                                    selected = height == lines,
                                    onClick = { height = lines },
                                    label = { Text(name ?: stringResource(Res.string.fold_dl_quality_best)) },
                                )
                            }
                        }
                        Text(
                            stringResource(Res.string.fold_dl_quality_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.nuvio.colors.textMuted,
                        )
                    }
                    if (!isFilm && episodes.isEmpty()) {
                        Text(stringResource(Res.string.fold_dl_not_out), style = MaterialTheme.typography.bodyLarge)
                    } else if (!isFilm) {
                        if (seasons.size > 1) {
                            Chips {
                                seasons.forEach { number ->
                                    FilterChip(
                                        selected = number == season,
                                        onClick = { season = number },
                                        label = {
                                            Text(
                                                if (number <= 0) stringResource(Res.string.episodes_specials)
                                                else stringResource(Res.string.episodes_season, number),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                        Chips {
                            val free = shown.filterNot { it.isHeld() }
                            val unwatched = free.filterNot(isWatched)
                            val here = free.filter { it.id in chosen }
                            FilterChip(
                                selected = free.isNotEmpty() && here.size == free.size,
                                enabled = free.isNotEmpty(),
                                onClick = { choose(free) },
                                label = { Text(stringResource(Res.string.fold_dl_select_all)) },
                            )
                            if (unwatched.isNotEmpty() && unwatched.size < free.size) {
                                FilterChip(
                                    selected = here == unwatched,
                                    onClick = { choose(unwatched) },
                                    label = { Text(stringResource(Res.string.fold_dl_select_unwatched)) },
                                )
                            }
                            FilterChip(
                                selected = here.isEmpty(),
                                onClick = { choose(emptyList()) },
                                label = { Text(stringResource(Res.string.fold_dl_select_none)) },
                            )
                        }
                        LazyColumn(Modifier.weight(1f, fill = false)) {
                            movingItems(shown, key = { it.id }) { episode ->
                                EpisodeChoice(
                                    episode = episode,
                                    checked = episode.id in chosen,
                                    held = episode.isHeld(),
                                    onChange = { on -> chosen = if (on) chosen + episode.id else chosen - episode.id },
                                )
                            }
                        }
                    }
                    if (!isFilm && like == null) KeepNext(meta, height)
                    NuvioPrimaryButton(
                        text = when {
                            filmHeld -> stringResource(Res.string.fold_dl_already)
                            isFilm -> stringResource(Res.string.fold_dl_start_film)
                            else -> pluralStringResource(Res.plurals.fold_dl_start_episodes, picked.size, picked.size)
                        },
                        enabled = if (isFilm) !filmHeld else picked.isNotEmpty(),
                        onClick = ::start,
                    )
                }
            }
        }
    }
}

@Composable
private fun Chips(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** Keeps the next episodes to watch downloaded, from the moment a number is chosen. */
@Composable
private fun KeepNext(meta: MetaDetails, height: Int?) {
    val kept = KeptShows.value.collect().of(meta.id)
    fun keep(count: Int?, removeWatched: Boolean = kept?.removeWatched == true) =
        KeptShows.keep(meta, count, height, removeWatched)
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.fold_dl_keep), style = MaterialTheme.typography.labelLarge)
        Chips {
            FilterChip(selected = kept == null, onClick = { keep(null) }, label = { Text(stringResource(Res.string.fold_dl_keep_off)) })
            KeptShows.counts.forEach { count ->
                FilterChip(selected = kept?.count == count, onClick = { keep(count) }, label = { Text("$count") })
            }
        }
        if (kept != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = kept.removeWatched,
                        role = Role.Checkbox,
                        onValueChange = felt { on -> keep(kept.count, on) },
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(Res.string.fold_dl_keep_remove),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Checkbox(checked = kept.removeWatched, onCheckedChange = null, modifier = Modifier.padding(12.dp))
            }
            Text(
                stringResource(Res.string.fold_dl_keep_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.nuvio.colors.textMuted,
            )
        }
    }
}

@Composable
private fun EpisodeChoice(
    episode: MetaVideo,
    checked: Boolean,
    held: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .sinks()
            .clip(MaterialTheme.nuvio.shapes.compactCard)
            .toggleable(value = checked, enabled = !held, role = Role.Checkbox, onValueChange = felt(onChange))
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                localizedSeasonEpisodeCode(episode.season, episode.episode).orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.nuvio.colors.textSecondary,
            )
            Text(
                localizedEpisodeTitle(episode.title, episode.episode) ?: episode.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (held) {
            Icon(
                Icons.Rounded.DownloadDone,
                contentDescription = stringResource(Res.string.fold_dl_here),
                tint = MaterialTheme.nuvio.colors.textMuted,
                modifier = Modifier.padding(12.dp),
            )
        } else {
            Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        }
    }
}
