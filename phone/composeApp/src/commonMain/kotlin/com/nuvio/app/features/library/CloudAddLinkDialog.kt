package com.nuvio.app.features.library

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.debrid.CloudSource
import com.nuvio.app.features.debrid.DebridCloudSaver
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.cloud_add
import nuvio.composeapp.generated.resources.cloud_add_message
import nuvio.composeapp.generated.resources.cloud_add_not_a_link
import nuvio.composeapp.generated.resources.cloud_add_placeholder
import nuvio.composeapp.generated.resources.cloud_save_no_account
import nuvio.composeapp.generated.resources.cloud_save_to
import org.jetbrains.compose.resources.stringResource

/** Takes a link the user already has, for a connected service to fetch. */
@Composable
internal fun CloudAddLinkDialog(onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val source = CloudSource.of(text)
    val service = source?.let { DebridCloudSaver.serviceFor(it) }
    val problem = when {
        text.isBlank() || service != null -> null
        source == null -> stringResource(Res.string.cloud_add_not_a_link)
        else -> stringResource(Res.string.cloud_save_no_account)
    }
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.cloud_add)) {
        Text(
            text = stringResource(Res.string.cloud_add_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 4,
            isError = problem != null,
            placeholder = { Text(stringResource(Res.string.cloud_add_placeholder)) },
            supportingText = problem?.let { { Text(it) } },
        )
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(
                text = service?.let { stringResource(Res.string.cloud_save_to, it.displayName) }
                    ?: stringResource(Res.string.action_save),
                onClick = {
                    source?.let(DebridCloudSaver::save)
                    onDismiss()
                },
                enabled = service != null,
                style = DialogButtonStyle.Primary,
            )
        }
    }
}
