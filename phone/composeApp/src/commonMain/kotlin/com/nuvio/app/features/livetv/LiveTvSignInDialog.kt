package com.nuvio.app.features.livetv

import androidx.compose.foundation.layout.padding
import com.nuvio.app.foldable.motion.ComesAndGoes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.live_tv_field_mac
import nuvio.composeapp.generated.resources.live_tv_field_name
import nuvio.composeapp.generated.resources.live_tv_field_password
import nuvio.composeapp.generated.resources.live_tv_field_password_optional
import nuvio.composeapp.generated.resources.live_tv_field_server
import nuvio.composeapp.generated.resources.live_tv_field_username
import nuvio.composeapp.generated.resources.live_tv_field_username_optional
import nuvio.composeapp.generated.resources.live_tv_login_incomplete
import nuvio.composeapp.generated.resources.live_tv_login_stalker
import nuvio.composeapp.generated.resources.live_tv_login_xtream
import nuvio.composeapp.generated.resources.live_tv_sign_in
import nuvio.composeapp.generated.resources.live_tv_sign_in_action
import org.jetbrains.compose.resources.stringResource

/** Signs in at a TV provider that gives a server and a login rather than a playlist. */
@Composable
internal fun LiveTvSignInDialog(onDismiss: () -> Unit, onAdded: (first: Boolean) -> Unit) {
    // Not saved, for the same reason as a playlist link: it is a login.
    var kind by remember { mutableStateOf(LiveTvLoginKind.Xtream) }
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val incomplete = stringResource(Res.string.live_tv_login_incomplete)
    var problem by remember { mutableStateOf<LiveTvProblem?>(null) }
    fun edited() {
        message = null
        problem = null
    }
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.live_tv_sign_in)) {
        // Above a bent hinge there isn't room for every field, so they scroll and the buttons stay.
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(Res.string.live_tv_login_xtream), kind == LiveTvLoginKind.Xtream, { kind = LiveTvLoginKind.Xtream; edited() })
                Chip(stringResource(Res.string.live_tv_login_stalker), kind == LiveTvLoginKind.Stalker, { kind = LiveTvLoginKind.Stalker; edited() })
            }
            val optional = kind == LiveTvLoginKind.Stalker
            Column {
                NuvioInputField(server, { server = it; edited() }, stringResource(Res.string.live_tv_field_server))
                ComesAndGoes(Unit.takeIf { optional }, Modifier.padding(top = 10.dp), upright = true) {
                    NuvioInputField(mac, { mac = it; edited() }, stringResource(Res.string.live_tv_field_mac))
                }
            }
            NuvioInputField(
                username,
                { username = it; edited() },
                stringResource(if (optional) Res.string.live_tv_field_username_optional else Res.string.live_tv_field_username),
            )
            NuvioInputField(
                password,
                { password = it; edited() },
                stringResource(if (optional) Res.string.live_tv_field_password_optional else Res.string.live_tv_field_password),
                secret = true,
            )
            Column {
                NuvioInputField(name, { name = it }, stringResource(Res.string.live_tv_field_name))
                ComesAndGoes(message ?: problem?.let { stringResource(it.message()) }, Modifier.padding(top = 10.dp), upright = true) {
                    Text(it, color = MaterialTheme.nuvio.colors.danger, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(
                text = stringResource(Res.string.live_tv_sign_in_action),
                style = DialogButtonStyle.Primary,
                enabled = server.isNotBlank() && !adding,
                loading = adding,
                onClick = {
                    val login = liveTvLogin(kind, server, username, password, mac)
                    if (login == null) {
                        message = incomplete
                        return@DialogButton
                    }
                    adding = true
                    scope.launch {
                        val first = LiveTvRepository.state.value.playlists.isEmpty()
                        problem = LiveTvRepository.addLogin(login, name)
                        adding = false
                        if (problem == null) onAdded(first)
                    }
                },
            )
        }
    }
}
