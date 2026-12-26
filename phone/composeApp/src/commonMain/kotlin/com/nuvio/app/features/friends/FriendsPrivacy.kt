package com.nuvio.app.features.friends

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioIconActionButton
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.party.ConfirmDialog
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSection
import com.nuvio.app.features.settings.SettingsSwitchRow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.friends_blocked_title
import nuvio.composeapp.generated.resources.friends_code_new
import nuvio.composeapp.generated.resources.friends_code_new_description
import nuvio.composeapp.generated.resources.friends_code_new_done
import nuvio.composeapp.generated.resources.friends_error_network
import nuvio.composeapp.generated.resources.friends_key_copied
import nuvio.composeapp.generated.resources.friends_key_copy
import nuvio.composeapp.generated.resources.friends_key_copy_description
import nuvio.composeapp.generated.resources.friends_key_warning
import nuvio.composeapp.generated.resources.friends_leave
import nuvio.composeapp.generated.resources.friends_leave_confirm
import nuvio.composeapp.generated.resources.friends_leave_description
import nuvio.composeapp.generated.resources.friends_leave_message
import nuvio.composeapp.generated.resources.friends_leave_title
import nuvio.composeapp.generated.resources.friends_loading
import nuvio.composeapp.generated.resources.friends_privacy_title
import nuvio.composeapp.generated.resources.friends_share_description
import nuvio.composeapp.generated.resources.friends_share_off_confirm
import nuvio.composeapp.generated.resources.friends_share_off_message
import nuvio.composeapp.generated.resources.friends_share_off_title
import nuvio.composeapp.generated.resources.friends_share_title
import nuvio.composeapp.generated.resources.friends_shared_empty
import nuvio.composeapp.generated.resources.friends_shared_failed
import nuvio.composeapp.generated.resources.friends_shared_remove
import nuvio.composeapp.generated.resources.friends_shared_title
import nuvio.composeapp.generated.resources.friends_unblock
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private enum class PrivacyDialog { StopSharing, Key, Leave, Shared }

@Composable
internal fun Privacy(snapshot: FriendsSnapshot, runner: FriendsRunner) {
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<PrivacyDialog?>(null) }
    SettingsSection(title = stringResource(Res.string.friends_privacy_title), isTablet = false) {
        SettingsGroup(isTablet = false) {
            SettingsSwitchRow(
                title = stringResource(Res.string.friends_share_title),
                description = stringResource(Res.string.friends_share_description),
                checked = snapshot.me.sharing,
                enabled = !runner.busy,
                isTablet = false,
                onCheckedChange = { if (it) runner.run { FriendsRepository.setSharing(true) } else dialog = PrivacyDialog.StopSharing },
            )
            if (snapshot.me.sharing) {
                SettingsGroupDivider(isTablet = false)
                SettingsNavigationRow(
                    title = stringResource(Res.string.friends_shared_title),
                    description = null,
                    icon = Icons.Rounded.Visibility,
                    isTablet = false,
                    onClick = { dialog = PrivacyDialog.Shared },
                )
            }
            SettingsGroupDivider(isTablet = false)
            SettingsNavigationRow(
                title = stringResource(Res.string.friends_code_new),
                description = stringResource(Res.string.friends_code_new_description),
                icon = Icons.Rounded.Refresh,
                isTablet = false,
                onClick = {
                    runner.run(onDone = { NuvioToastController.show(getString(Res.string.friends_code_new_done)) }) { FriendsRepository.newCode() }
                },
            )
            SettingsGroupDivider(isTablet = false)
            SettingsNavigationRow(
                title = stringResource(Res.string.friends_key_copy),
                description = stringResource(Res.string.friends_key_copy_description),
                icon = Icons.Rounded.Key,
                isTablet = false,
                onClick = { dialog = PrivacyDialog.Key },
            )
            SettingsGroupDivider(isTablet = false)
            SettingsNavigationRow(
                title = stringResource(Res.string.friends_leave),
                description = stringResource(Res.string.friends_leave_description),
                icon = Icons.Rounded.DeleteOutline,
                isTablet = false,
                onClick = { dialog = PrivacyDialog.Leave },
            )
        }
    }
    if (snapshot.blocked.isNotEmpty()) {
        SettingsSection(title = stringResource(Res.string.friends_blocked_title), isTablet = false) {
            SettingsGroup(isTablet = false) {
                snapshot.blocked.forEach { person ->
                    FriendRow(friend = person, detail = null) {
                        DialogButton(
                            text = stringResource(Res.string.friends_unblock),
                            onClick = { runner.run { FriendsRepository.block(person.id, false) } },
                            enabled = !runner.busy,
                        )
                    }
                }
            }
        }
    }
    val close = { dialog = null }
    when (dialog) {
        null -> Unit
        PrivacyDialog.Shared -> SharedDialog(close)
        PrivacyDialog.StopSharing -> ConfirmDialog(
            title = stringResource(Res.string.friends_share_off_title),
            message = stringResource(Res.string.friends_share_off_message),
            confirmLabel = stringResource(Res.string.friends_share_off_confirm),
            onConfirm = {
                close()
                runner.run { FriendsRepository.setSharing(false) }
            },
            onDismiss = close,
        )
        PrivacyDialog.Key -> ConfirmDialog(
            title = stringResource(Res.string.friends_key_copy),
            message = stringResource(Res.string.friends_key_warning),
            confirmLabel = stringResource(Res.string.friends_key_copy),
            confirmStyle = DialogButtonStyle.Primary,
            onConfirm = {
                close()
                FriendsRepository.key?.let {
                    clipboard.setText(AnnotatedString(it))
                    scope.launch { NuvioToastController.show(getString(Res.string.friends_key_copied)) }
                }
            },
            onDismiss = close,
        )
        PrivacyDialog.Leave -> ConfirmDialog(
            title = stringResource(Res.string.friends_leave_title),
            message = stringResource(Res.string.friends_leave_message),
            confirmLabel = stringResource(Res.string.friends_leave_confirm),
            onConfirm = {
                close()
                runner.run { FriendsRepository.leave() }
            },
            onDismiss = close,
        )
    }
}

/** What this profile shares now, read from the server so it is exactly what friends get. */
@Composable
private fun SharedDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var shared by remember { mutableStateOf<List<FriendMedia>?>(null) }
    LaunchedEffect(Unit) {
        shared = FriendsRepository.shared()
        loading = false
    }
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.friends_shared_title)) {
        val titles = shared
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            when {
                loading -> Note(stringResource(Res.string.friends_loading))
                titles == null -> Note(stringResource(Res.string.friends_shared_failed))
                titles.isEmpty() -> Note(stringResource(Res.string.friends_shared_empty))
                else -> titles.forEach { media ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = titleLine(media.title, media.season, media.episode),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.nuvio.colors.textPrimary,
                            )
                            Text(
                                text = media.agoLine(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.nuvio.colors.textMuted,
                            )
                        }
                        NuvioIconActionButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = stringResource(Res.string.friends_shared_remove, media.title),
                            tint = MaterialTheme.nuvio.colors.textMuted,
                            onClick = {
                                scope.launch {
                                    if (FriendsRepository.unshare(media)) {
                                        shared = shared?.filterNot { it.key == media.key }
                                    } else {
                                        NuvioToastController.show(getString(Res.string.friends_error_network))
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        DialogButtons { DialogButton(text = stringResource(Res.string.action_close), onClick = onDismiss) }
    }
}
