package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.player.upscale.UpscaleSettings
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Stands for the row that asks for a number of one's own. */
private const val Own = -1

@Composable
internal fun motionRateLabel(rate: Int): String = when (rate) {
    0 -> stringResource(Res.string.settings_playback_upscaling_off)
    else -> stringResource(Res.string.settings_playback_smooth_motion_rate, rate)
}

/** Off, one of the usual frame rates, or a number of one's own. */
@Composable
internal fun MotionRateDialog(onDismiss: () -> Unit) {
    var types by remember { mutableStateOf(false) }
    val now = UpscaleSettings.motionRate
    val isOwn = now != 0 && now !in UpscaleSettings.MotionRates
    if (types) return OwnMotionRateDialog(now, onDismiss)
    SettingsChoiceDialog(
        title = stringResource(Res.string.settings_playback_smooth_motion),
        options = listOf(0) + UpscaleSettings.MotionRates + Own,
        selected = if (isOwn) Own else now,
        label = { if (it == Own) stringResource(Res.string.settings_playback_smooth_motion_own) else motionRateLabel(it) },
        description = { if (it == Own && isOwn) motionRateLabel(now) else null },
        footer = stringResource(Res.string.settings_playback_smooth_motion_description),
        onSelect = {
            if (it == Own) {
                types = true
            } else {
                UpscaleSettings.changeMotionRate(it)
                onDismiss()
            }
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun OwnMotionRateDialog(now: Int, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(if (now > 0) "$now" else "") }
    val range = UpscaleSettings.OwnMotionRates
    val rate = text.toIntOrNull()?.takeIf { it in range }
    val save = {
        if (rate != null) {
            UpscaleSettings.changeMotionRate(rate)
            onDismiss()
        }
    }
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.settings_playback_smooth_motion_own)) {
        OutlinedTextField(
            value = text,
            onValueChange = { typed -> text = typed.filter { it in '0'..'9' }.take(3) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.settings_playback_smooth_motion_own_hint, range.first, range.last)) },
            isError = text.isNotEmpty() && rate == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            shape = MaterialTheme.nuvio.shapes.button,
            colors = sheetFieldColors(),
        )
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(text = stringResource(Res.string.action_save), onClick = save, style = DialogButtonStyle.Primary, enabled = rate != null)
        }
    }
}
