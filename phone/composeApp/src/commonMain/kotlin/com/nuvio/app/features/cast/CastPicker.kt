package com.nuvio.app.features.cast

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.movingItems
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Tv
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import com.nuvio.app.core.ui.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.foldable.foldPane
import com.nuvio.app.foldable.glass.FoldDialogGlass
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.cast_hint
import nuvio.composeapp.generated.resources.cast_playing_on
import nuvio.composeapp.generated.resources.cast_searching
import nuvio.composeapp.generated.resources.cast_stop
import nuvio.composeapp.generated.resources.cast_title
import nuvio.composeapp.generated.resources.cast_volume
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

/** The player's cast button, where there is something to cast. */
internal class PlayerCastButton(val active: Boolean, val onClick: () -> Unit)

internal val LocalPlayerCast = compositionLocalOf<PlayerCastButton?> { null }

@Composable
internal fun CastPicker(target: CastTarget?, onPick: (CastDevice) -> Unit, onStop: () -> Unit, onDismiss: () -> Unit) {
    val devices by produceState(emptyList<CastDevice>()) { CastPlatform.devices().collect { value = it } }
    CastPickerDialog(target, devices, onPick, onStop, onDismiss)
}

@Composable
internal fun CastPickerDialog(
    target: CastTarget?,
    devices: List<CastDevice>,
    onPick: (CastDevice) -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), contentAlignment = Alignment.Center) {
            FoldDialogGlass(Modifier.foldPane().widthIn(max = 440.dp).fillMaxWidth().heightIn(max = 560.dp)) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            target?.let { stringResource(Res.string.cast_playing_on, it.device.name) } ?: stringResource(Res.string.cast_title),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, stringResource(Res.string.action_close)) }
                    }
                    if (target != null) CastVolume(target.session)
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        movingItems(devices.filter { it.id != target?.device?.id }, key = { it.id }) { device ->
                            Row(
                                Modifier.fillMaxWidth().sinks().clip(MaterialTheme.nuvio.shapes.compactCard)
                                    .clickable(role = Role.Button) { onPick(device) }.heightIn(min = 60.dp).padding(horizontal = 8.dp),
                                Arrangement.spacedBy(16.dp),
                                Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Tv, null)
                                Column {
                                    Text(device.name, style = MaterialTheme.typography.titleMedium)
                                    if (device.model.isNotBlank()) {
                                        Text(device.model, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.nuvio.colors.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                    if (target == null && devices.isEmpty()) {
                        Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            NuvioLoadingIndicator(Modifier.size(24.dp))
                            Text(stringResource(Res.string.cast_searching), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    if (target == null) {
                        Text(stringResource(Res.string.cast_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.nuvio.colors.textMuted)
                    } else {
                        NuvioPrimaryButton(text = stringResource(Res.string.cast_stop), onClick = onStop)
                    }
                }
            }
        }
    }
}

@Composable
private fun CastVolume(session: CastSession) {
    val playback by session.playback.collectAsStateWithLifecycle()
    val volume = playback.volume ?: return
    var dragged by remember { mutableStateOf<Float?>(null) }
    val label = stringResource(Res.string.cast_volume)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null)
        Slider(
            value = dragged ?: volume,
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let(session::setVolume)
                dragged = null
            },
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
        )
    }
}
