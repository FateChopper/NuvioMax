package com.nuvio.app.features.player

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.icons.Icon
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_done
import nuvio.composeapp.generated.resources.bar_earlier
import nuvio.composeapp.generated.resources.bar_later
import nuvio.composeapp.generated.resources.bar_reorder
import nuvio.composeapp.generated.resources.player_buttons_hint
import nuvio.composeapp.generated.resources.player_buttons_title
import nuvio.composeapp.generated.resources.player_buttons_usual
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** The order of the player's buttons. Every change counts at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerButtonsSheet(onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = { scope.launch { dismissNuvioBottomSheet(sheetState, onDismiss) } }
    NuvioModalBottomSheet(onDismissRequest = dismiss, sheetState = sheetState) { PlayerButtonsList(dismiss) }
}

@Composable
internal fun PlayerButtonsList(onDone: () -> Unit) {
    val order = PlayerButton.order(PlayerExtrasRepository.value.collect().buttonOrder)
    val haptics = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    fun move(button: PlayerButton, to: PlayerButton) {
        val next = order.toMutableList()
        val target = next.indexOf(to)
        next.remove(button)
        next.add(target, button)
        PlayerExtrasRepository.setButtonOrder(next)
    }
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val source = order.firstOrNull { it.name == from.key }
        val target = order.firstOrNull { it.name == to.key }
        if (source != null && target != null) {
            move(source, target)
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    LazyColumn(Modifier.fillMaxWidth(), listState) {
        item(key = "title") {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.player_buttons_title),
                    Modifier.weight(1f).padding(vertical = 12.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { PlayerExtrasRepository.setButtonOrder(PlayerButton.entries) }, enabled = order != PlayerButton.entries) {
                    Text(stringResource(Res.string.player_buttons_usual))
                }
            }
            Text(
                stringResource(Res.string.player_buttons_hint),
                Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(order, key = { it.name }) { button ->
            ReorderableItem(reorderState, key = button.name) {
                val index = order.indexOf(button)
                val name = stringResource(button.label)
                val earlier = stringResource(Res.string.bar_earlier)
                val later = stringResource(Res.string.bar_later)
                val reorder = stringResource(Res.string.bar_reorder, name)
                fun step(label: String, to: PlayerButton?) = to?.let {
                    CustomAccessibilityAction(label) {
                        move(button, it)
                        true
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name,
                        Modifier.weight(1f).padding(end = 14.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = {},
                        Modifier.draggableHandle(onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }).semantics {
                            contentDescription = reorder
                            customActions = listOfNotNull(step(earlier, order.getOrNull(index - 1)), step(later, order.getOrNull(index + 1)))
                        },
                    ) { Icon(Icons.Rounded.DragHandle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        item(key = "done") {
            NuvioPrimaryButton(stringResource(Res.string.action_done), Modifier.padding(horizontal = 20.dp, vertical = 16.dp), onClick = onDone)
        }
    }
}
