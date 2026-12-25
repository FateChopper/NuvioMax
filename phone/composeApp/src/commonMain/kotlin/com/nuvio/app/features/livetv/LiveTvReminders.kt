package com.nuvio.app.features.livetv

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.Row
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
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_live
import nuvio.composeapp.generated.resources.live_tv_no_programmes
import nuvio.composeapp.generated.resources.live_tv_reminder_add
import nuvio.composeapp.generated.resources.live_tv_reminder_blocked
import nuvio.composeapp.generated.resources.live_tv_reminder_remove
import nuvio.composeapp.generated.resources.live_tv_reminder_set
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** A programme that the user wants to hear about before it starts. Holds no link, so it can wait in an alarm. */
@Serializable
internal data class LiveTvReminder(
    val channelId: String,
    val channelName: String,
    val title: String,
    val startMs: Long,
) {
    /** One channel can only start one programme at a time. */
    val key: String get() = "$channelId@$startMs"

    /** The notification comes a little early, so there is time to sit down. */
    val alertMs: Long get() = startMs - LiveTvReminderLeadMs
}

internal const val LiveTvReminderLeadMs = 2L * 60 * 1000

/** Adds [reminder], or takes it away when it is there. Those that are over go too. */
internal fun List<LiveTvReminder>.toggled(reminder: LiveTvReminder, nowMs: Long): List<LiveTvReminder> {
    val coming = filter { it.startMs > nowMs }
    return if (coming.any { it.key == reminder.key }) {
        coming.filterNot { it.key == reminder.key }
    } else {
        (coming + reminder).sortedBy(LiveTvReminder::startMs)
    }
}

/** The system alarm behind each reminder. */
internal expect object LiveTvReminderAlarms {
    val supported: Boolean

    /** Asks for the notification permission when it is missing. False when the user keeps it off. */
    suspend fun allowed(): Boolean

    fun set(reminder: LiveTvReminder)

    fun cancel(reminder: LiveTvReminder)
}

/** What [channel] shows from now on, with a bell for each programme that is still to come. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveTvProgrammeSheet(channel: LiveTvChannel, nowMs: Long, clock: (Long) -> String, onDismiss: () -> Unit) {
    val state by LiveTvRepository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val programmes = remember(state.guide, channel, nowMs) { state.guide.programmesFor(channel).filter { it.endMs > nowMs }.distinctBy { it.startMs } }
    val reminders = remember(state.library.reminders) { state.library.reminders.mapTo(HashSet()) { it.key } }
    val spacing = MaterialTheme.nuvio.spacing
    val colors = MaterialTheme.nuvio.colors
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                text = channel.name,
                modifier = Modifier.padding(horizontal = spacing.sheetPadding, vertical = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            if (programmes.isEmpty()) {
                Text(
                    text = stringResource(Res.string.live_tv_no_programmes),
                    modifier = Modifier.padding(horizontal = spacing.sheetPadding, vertical = 16.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textSecondary,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                items(programmes, key = { it.startMs }) { programme ->
                    val reminder = LiveTvReminder(channel.id, channel.name, programme.title, programme.startMs)
                    ProgrammeRow(
                        programme = programme,
                        on = programme.isOn(nowMs),
                        reminded = reminder.key in reminders,
                        clock = clock,
                        onRemind = {
                            scope.launch {
                                val adding = reminder.key !in reminders
                                if (adding && !LiveTvReminderAlarms.allowed()) {
                                    NuvioToastController.show(getString(Res.string.live_tv_reminder_blocked))
                                    return@launch
                                }
                                LiveTvRepository.toggleReminder(reminder)
                                if (adding) NuvioToastController.show(getString(Res.string.live_tv_reminder_set, programme.title))
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgrammeRow(programme: LiveTvProgramme, on: Boolean, reminded: Boolean, clock: (Long) -> String, onRemind: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = MaterialTheme.nuvio.spacing.sheetPadding, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                text = programme.title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${clock(programme.startMs)} – ${clock(programme.endMs)}",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
        }
        when {
            on -> Text(
                text = stringResource(Res.string.live_tv_live),
                modifier = Modifier.padding(horizontal = 12.dp),
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
            )
            LiveTvReminderAlarms.supported -> IconButton(onClick = onRemind) {
                Icon(
                    imageVector = if (reminded) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                    contentDescription = stringResource(
                        if (reminded) Res.string.live_tv_reminder_remove else Res.string.live_tv_reminder_add,
                        programme.title,
                    ),
                    tint = if (reminded) colors.accent else colors.textSecondary,
                )
            }
        }
    }
}
