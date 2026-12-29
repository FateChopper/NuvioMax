package com.nuvio.app.foldable.bar

import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.foldable.motion.movingItems
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.collectMappedAsState
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.features.livetv.LiveTvFiles
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.media.AudioEngine
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

internal val BarButton.label: StringResource
    get() = when (this) {
        BarButton.Home -> Res.string.compose_nav_home
        BarButton.Search -> Res.string.compose_nav_search
        BarButton.Library -> Res.string.compose_nav_library
        BarButton.Media -> Res.string.media_title
        BarButton.Music -> Res.string.media_music
        BarButton.YouTube -> Res.string.media_youtube
        BarButton.Streams -> Res.string.media_streams
        BarButton.Audiobooks -> Res.string.media_audiobooks
        BarButton.Podcasts -> Res.string.media_podcasts
        BarButton.LiveTv -> Res.string.live_tv_title
        BarButton.Settings -> Res.string.compose_nav_profile
    }

/** The name under the button, where there is room for one short word. */
internal val BarButton.shortLabel: StringResource
    get() = when (this) {
        BarButton.Streams -> Res.string.bar_streams
        BarButton.Audiobooks -> Res.string.bar_books
        else -> label
    }

/** Null where [drawable] has the picture. */
internal val BarButton.icon: ImageVector?
    get() = when (this) {
        BarButton.Home -> Icons.Filled.Home
        BarButton.Search, BarButton.Library -> null
        BarButton.Media -> Icons.Rounded.MusicNote
        BarButton.Music -> Icons.Rounded.Album
        BarButton.YouTube -> Icons.Rounded.SmartDisplay
        BarButton.Streams -> Icons.Rounded.Sensors
        BarButton.Audiobooks -> Icons.Rounded.Headphones
        BarButton.Podcasts -> Icons.Rounded.Podcasts
        BarButton.LiveTv -> Icons.Rounded.LiveTv
        BarButton.Settings -> Icons.Rounded.Person
    }

internal val BarButton.drawable: DrawableResource?
    get() = when (this) {
        BarButton.Search -> Res.drawable.sidebar_search
        BarButton.Library -> Res.drawable.sidebar_library
        else -> null
    }

@Composable
private fun BarButton.painter(): Painter = icon?.let { rememberVectorPainter(it) } ?: painterResource(drawable!!)

/** The active profile's bar with what this phone and its playlists offer. */
@Composable
internal fun rememberBarLayout(): BarLayout {
    val chosen by BarButtonsRepository.chosen.collectAsStateWithLifecycle()
    val hasPlaylists by LiveTvRepository.state.collectMappedAsState { it.playlists.isNotEmpty() }
    return remember(chosen, hasPlaylists) {
        barLayout(
            chosen,
            BarButton.entries.filterTo(mutableSetOf()) {
                when (it) {
                    BarButton.LiveTv -> LiveTvFiles.supported && hasPlaylists
                    BarButton.Media, BarButton.Music, BarButton.YouTube, BarButton.Streams, BarButton.Audiobooks, BarButton.Podcasts -> AudioEngine.supported
                    else -> true
                }
            },
        )
    }
}

/** What did not fit on the bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BarMenuSheet(buttons: List<BarButton>, current: BarButton?, onOpen: (BarButton) -> Unit, onChoose: () -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun leave(then: () -> Unit = {}) {
        scope.launch {
            dismissNuvioBottomSheet(sheetState, onDismiss)
            then()
        }
    }
    NuvioModalBottomSheet(onDismissRequest = { leave() }, sheetState = sheetState) {
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            movingItems(buttons, key = { it.name }) { button ->
                MenuRow(button, selected = button == current) { leave { onOpen(button) } }
            }
            movingItem {
                NuvioBottomSheetDivider()
                NuvioBottomSheetActionRow(stringResource(Res.string.bar_choose), onClick = { leave(onChoose) }, icon = Icons.Rounded.Tune)
            }
        }
    }
}

@Composable
private fun MenuRow(button: BarButton, selected: Boolean, onClick: () -> Unit) {
    val icon = button.icon ?: vectorResource(button.drawable!!)
    NuvioBottomSheetActionRow(stringResource(button.label), onClick, icon = icon, selected = selected)
}

/** Which buttons the bar has, and in which order. Every change shows on the bar at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BarButtonsSheet(onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = { scope.launch { dismissNuvioBottomSheet(sheetState, onDismiss) } }
    NuvioModalBottomSheet(onDismissRequest = dismiss, sheetState = sheetState) { BarButtonsList(dismiss) }
}

@Composable
internal fun BarButtonsList(onDone: () -> Unit) {
    val layout = rememberBarLayout()
    // Changed as a whole: it also has the buttons that are not shown now, such as Live TV without a playlist.
    val chosen by BarButtonsRepository.chosen.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val target = layout.bar.firstOrNull { it.name == to.key }
        val source = layout.bar.firstOrNull { it.name == from.key }
        if (source != null && target != null) {
            BarButtonsRepository.choose(chosen.moved(source, target))
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    LazyColumn(Modifier.fillMaxWidth(), listState) {
        movingItem(key = "title") {
            Text(
                stringResource(Res.string.bar_buttons),
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Hint(stringResource(if (layout.places >= MaxBarButtons) Res.string.bar_full else Res.string.bar_hint))
        }
        items(layout.bar, key = { it.name }) { button ->
            ReorderableItem(reorderState, key = button.name) {
                val index = layout.bar.indexOf(button)
                val up = stringResource(Res.string.bar_earlier)
                val down = stringResource(Res.string.bar_later)
                val reorder = stringResource(Res.string.bar_reorder, stringResource(button.label))
                fun step(name: String, to: BarButton?) = to?.let {
                    CustomAccessibilityAction(name) {
                        BarButtonsRepository.choose(chosen.moved(button, it))
                        true
                    }
                }
                ButtonRow(
                    button,
                    handle = {
                        IconButton(
                            onClick = {},
                            Modifier.draggableHandle(onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }).semantics {
                                contentDescription = reorder
                                customActions = listOfNotNull(step(up, layout.bar.getOrNull(index - 1)), step(down, layout.bar.getOrNull(index + 1)))
                            },
                        ) { Icon(Icons.Rounded.DragHandle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    },
                ) {
                    if (!button.stays) {
                        IconButton(onClick = { BarButtonsRepository.choose(chosen - button) }) {
                            Icon(Icons.Rounded.Remove, stringResource(Res.string.bar_take_off, stringResource(button.label)), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        if (layout.off.isNotEmpty()) {
            movingItem(key = "off") {
                NuvioBottomSheetDivider()
                Hint(stringResource(if (layout.menu.isEmpty()) Res.string.bar_not_shown else Res.string.bar_in_menu))
            }
            movingItems(layout.off, key = { it.name }) { button ->
                // Only what really goes on: with a full bar, another button would have to drop out unasked.
                val next = chosen.withNew(button)
                val fits = barLayout(next, (layout.bar + layout.off).toSet()).bar.containsAll(layout.bar + button)
                ButtonRow(button) {
                    IconButton(onClick = { BarButtonsRepository.choose(next) }, enabled = fits) {
                        Icon(
                            Icons.Rounded.Add,
                            stringResource(Res.string.bar_put_on, stringResource(button.label)),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = if (fits) 1f else 0.3f),
                        )
                    }
                }
            }
        }
        movingItem(key = "done") {
            NuvioPrimaryButton(stringResource(Res.string.action_done), Modifier.padding(horizontal = 20.dp, vertical = 16.dp), onClick = onDone)
        }
    }
}

@Composable
private fun Hint(text: String) = Text(
    text,
    Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun ButtonRow(button: BarButton, modifier: Modifier = Modifier, handle: @Composable () -> Unit = {}, action: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(button.painter(), null, Modifier.padding(vertical = 12.dp).size(24.dp), MaterialTheme.colorScheme.onSurface)
        Text(
            stringResource(button.label),
            Modifier.weight(1f).padding(horizontal = 14.dp),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        action()
        handle()
    }
}
