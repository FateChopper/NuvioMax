package com.nuvio.app.features.friends

import com.nuvio.app.foldable.motion.ComesAndGoes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.party.ActiveParty
import com.nuvio.app.features.party.formatPartyCode
import com.nuvio.app.features.party.partyInviteLink
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSection
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.discord_connect
import nuvio.composeapp.generated.resources.discord_connect_description
import nuvio.composeapp.generated.resources.discord_connected
import nuvio.composeapp.generated.resources.discord_connected_description
import nuvio.composeapp.generated.resources.discord_disconnect
import nuvio.composeapp.generated.resources.discord_failed
import nuvio.composeapp.generated.resources.discord_gone
import nuvio.composeapp.generated.resources.discord_help
import nuvio.composeapp.generated.resources.discord_message
import nuvio.composeapp.generated.resources.discord_message_code
import nuvio.composeapp.generated.resources.discord_placeholder
import nuvio.composeapp.generated.resources.discord_save
import nuvio.composeapp.generated.resources.discord_send
import nuvio.composeapp.generated.resources.discord_sent
import nuvio.composeapp.generated.resources.discord_title
import nuvio.composeapp.generated.resources.discord_wrong_link
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DiscordSettings() {
    val connected by DiscordRepository.connected.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    SettingsSection(title = stringResource(Res.string.discord_title), isTablet = false) {
        SettingsGroup(isTablet = false) {
            SettingsNavigationRow(
                title = stringResource(if (connected) Res.string.discord_connected else Res.string.discord_connect),
                description = stringResource(if (connected) Res.string.discord_connected_description else Res.string.discord_connect_description),
                icon = Icons.Rounded.Forum,
                isTablet = false,
                onClick = { editing = true },
            )
        }
    }
    if (!editing) return
    var link by remember { mutableStateOf("") }
    DialogSurface(
        onDismissRequest = { editing = false },
        title = stringResource(Res.string.discord_connect),
        message = stringResource(Res.string.discord_help),
    ) {
        NuvioInputField(value = link, onValueChange = { link = it }, placeholder = stringResource(Res.string.discord_placeholder))
        if (connected) {
            DialogButton(
                text = stringResource(Res.string.discord_disconnect),
                onClick = {
                    DiscordRepository.disconnect()
                    editing = false
                },
                style = DialogButtonStyle.Destructive,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = { editing = false })
            DialogButton(
                text = stringResource(Res.string.discord_save),
                onClick = {
                    if (DiscordRepository.connect(link)) editing = false
                    else scope.launch { NuvioToastController.show(getString(Res.string.discord_wrong_link)) }
                },
                enabled = link.isNotBlank(),
                style = DialogButtonStyle.Primary,
            )
        }
    }
}

/** Sends the invite to [party] to the connected channel, once for each tap and only on a tap. */
@Composable
internal fun PartyDiscordInvite(party: ActiveParty, modifier: Modifier = Modifier) {
    val connected by DiscordRepository.connected.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var sent by remember(party.code) { mutableStateOf(false) }
    val message = stringResource(Res.string.discord_message)
    val title = titleLine(party.media.title, party.media.season, party.media.episode)
    val detail = stringResource(Res.string.discord_message_code, formatPartyCode(party.code))
    ComesAndGoes(Unit.takeIf { connected && party.members.size < party.maxMembers }, modifier, upright = true) {
        DialogButton(
            text = stringResource(if (sent) Res.string.discord_sent else Res.string.discord_send),
            onClick = {
                sending = true
                scope.launch {
                    val poster = posterOf(party.media.metaId, party.media.poster)
                    when (DiscordRepository.send(message, title, detail, partyInviteLink(party.code), poster)) {
                        DiscordResult.Sent -> sent = true
                        DiscordResult.Gone -> NuvioToastController.show(getString(Res.string.discord_gone))
                        DiscordResult.Failed -> NuvioToastController.show(getString(Res.string.discord_failed))
                    }
                    sending = false
                }
            },
            enabled = !sent && !sending,
            loading = sending,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
