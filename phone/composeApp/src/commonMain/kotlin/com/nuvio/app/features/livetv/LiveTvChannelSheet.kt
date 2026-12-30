package com.nuvio.app.features.livetv

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.SignSwap
import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.movingItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.IconButton
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_beside
import nuvio.composeapp.generated.resources.live_tv_channel_number
import nuvio.composeapp.generated.resources.live_tv_later
import nuvio.composeapp.generated.resources.live_tv_reminder_add
import nuvio.composeapp.generated.resources.live_tv_reminder_blocked
import nuvio.composeapp.generated.resources.live_tv_reminder_remove
import nuvio.composeapp.generated.resources.live_tv_reminder_set
import nuvio.composeapp.generated.resources.live_tv_watch
import nuvio.composeapp.generated.resources.live_tv_yours_add
import nuvio.composeapp.generated.resources.live_tv_yours_remove
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Everything about [channel] apart from its picture: watch it, keep it, put it beside others, and hear about what comes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveTvChannelSheet(channel: LiveTvChannel, actions: LiveTvActions, onBeside: () -> Unit, onDismiss: () -> Unit) {
    val state by LiveTvRepository.state.collectAsStateWithLifecycle()
    val nowMs = actions.nowMs
    val station = remember(channel, actions.stations, actions.guide) { actions.stationOf(channel) }
    val later = remember(station, nowMs) { station.programmes.filter { it.startMs > nowMs }.distinctBy { it.startMs } }
    val reminders = remember(state.library.reminders) { state.library.reminders.mapTo(HashSet()) { it.key } }
    val isYours = channel.id in state.favourites
    val colors = MaterialTheme.nuvio.colors
    val side = Modifier.padding(horizontal = MaterialTheme.nuvio.spacing.sheetPadding)
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            movingItem("channel") {
                Row(side.padding(top = 4.dp, bottom = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    ChannelTile(station, station.on(nowMs), Modifier.size(width = 96.dp, height = 54.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = channel.name,
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val about = listOfNotNull(channel.number?.let { stringResource(Res.string.live_tv_channel_number, it) }, channel.group.ifBlank { null })
                        if (about.isNotEmpty()) {
                            Text(about.joinToString(" · "), color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            movingItem("actions") {
                Column(side) {
                    NuvioPrimaryButton(stringResource(Res.string.live_tv_watch), Modifier.padding(bottom = 6.dp)) {
                        onDismiss()
                        actions.watch(channel)
                    }
                    SheetAction(
                        if (isYours) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        stringResource(if (isYours) Res.string.live_tv_yours_remove else Res.string.live_tv_yours_add),
                        onClick = { LiveTvRepository.toggleFavourite(channel.id) },
                    )
                    SheetAction(Icons.Rounded.GridView, stringResource(Res.string.live_tv_beside), onClick = onBeside)
                }
            }
            if (later.isNotEmpty()) {
                movingItem("later") { LiveTvHeading(stringResource(Res.string.live_tv_later), side.padding(top = 14.dp, bottom = 4.dp)) }
                movingItems(later, key = { it.startMs }) { programme ->
                    val reminder = LiveTvReminder(channel.id, channel.name, programme.title, programme.startMs)
                    ReminderLine(reminder, actions.clock, reminded = reminder.key in reminders, side)
                }
            }
        }
    }
}

/** A programme to come with its time, and a bell where the system can ring. */
@Composable
internal fun ReminderLine(reminder: LiveTvReminder, clock: (Long) -> String, reminded: Boolean, modifier: Modifier = Modifier, detail: String? = null, hasBell: Boolean = true) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.nuvio.colors
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Text(clock(reminder.startMs), color = colors.textSecondary, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        Column(Modifier.weight(1f)) {
            Text(reminder.title, color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hasBell && LiveTvReminderAlarms.supported) {
            IconButton(
                onClick = {
                    scope.launch {
                        if (!reminded && !LiveTvReminderAlarms.allowed()) {
                            NuvioToastController.show(getString(Res.string.live_tv_reminder_blocked))
                            return@launch
                        }
                        LiveTvRepository.toggleReminder(reminder)
                        if (!reminded) NuvioToastController.show(getString(Res.string.live_tv_reminder_set, reminder.title))
                    }
                },
            ) {
                SignSwap(reminded) { rings ->
                    Icon(
                        imageVector = if (rings) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        contentDescription = stringResource(if (rings) Res.string.live_tv_reminder_remove else Res.string.live_tv_reminder_add, reminder.title),
                        tint = if (rings) colors.accent else colors.textSecondary,
                    )
                }
            }
        }
    }
}
