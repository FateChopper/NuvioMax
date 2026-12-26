package com.nuvio.app.features.friends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioIconActionButton
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsSection
import com.nuvio.app.features.settings.SettingsSwitchRow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.friends_add_action
import nuvio.composeapp.generated.resources.friends_add_done
import nuvio.composeapp.generated.resources.friends_add_placeholder
import nuvio.composeapp.generated.resources.friends_add_title
import nuvio.composeapp.generated.resources.friends_code_copied
import nuvio.composeapp.generated.resources.friends_code_copy
import nuvio.composeapp.generated.resources.friends_code_label
import nuvio.composeapp.generated.resources.friends_code_message
import nuvio.composeapp.generated.resources.friends_have_key
import nuvio.composeapp.generated.resources.friends_intro_message
import nuvio.composeapp.generated.resources.friends_intro_title
import nuvio.composeapp.generated.resources.friends_key_enter_message
import nuvio.composeapp.generated.resources.friends_key_enter_title
import nuvio.composeapp.generated.resources.friends_key_placeholder
import nuvio.composeapp.generated.resources.friends_key_wrong
import nuvio.composeapp.generated.resources.friends_share_description
import nuvio.composeapp.generated.resources.friends_share_title
import nuvio.composeapp.generated.resources.friends_start
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Intro(runner: FriendsRunner) {
    val tokens = MaterialTheme.nuvio
    var sharing by rememberSaveable { mutableStateOf(false) }
    var enteringKey by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(Res.string.friends_intro_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            color = tokens.colors.textPrimary,
        )
        Note(stringResource(Res.string.friends_intro_message))
    }
    SettingsGroup(isTablet = false) {
        SettingsSwitchRow(
            title = stringResource(Res.string.friends_share_title),
            description = stringResource(Res.string.friends_share_description),
            checked = sharing,
            isTablet = false,
            onCheckedChange = { sharing = it },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DialogButton(
            text = stringResource(Res.string.friends_start),
            onClick = { runner.run { FriendsRepository.join(sharing) } },
            style = DialogButtonStyle.Primary,
            loading = runner.busy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        )
        DialogButton(
            text = stringResource(Res.string.friends_have_key),
            onClick = { enteringKey = true },
            enabled = !runner.busy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        )
    }
    if (enteringKey) {
        var key by remember { mutableStateOf("") }
        DialogSurface(
            onDismissRequest = { enteringKey = false },
            title = stringResource(Res.string.friends_key_enter_title),
            message = stringResource(Res.string.friends_key_enter_message),
        ) {
            NuvioInputField(value = key, onValueChange = { key = it }, placeholder = stringResource(Res.string.friends_key_placeholder))
            DialogButtons {
                DialogButton(text = stringResource(Res.string.action_cancel), onClick = { enteringKey = false })
                DialogButton(
                    text = stringResource(Res.string.friends_start),
                    onClick = {
                        runner.run(
                            messages = { if (it == FriendsProblem.Network || it == FriendsProblem.RateLimited) it.messageRes else Res.string.friends_key_wrong },
                            onDone = { enteringKey = false },
                        ) { FriendsRepository.join(sharing = false, key = key) }
                    },
                    style = DialogButtonStyle.Primary,
                    enabled = key.isNotBlank(),
                    loading = runner.busy,
                )
            }
        }
    }
}

@Composable
internal fun AddFriend(me: FriendsMe, initialCode: String, runner: FriendsRunner) {
    val tokens = MaterialTheme.nuvio
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf(formatFriendCode(normalizeFriendCode(initialCode))) }
    val invite = stringResource(Res.string.friends_code_message, formatFriendCode(me.code), friendLink(me.code))
    SettingsSection(title = stringResource(Res.string.friends_add_title), isTablet = false) {
        SettingsGroup(isTablet = false) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    NuvioInputField(
                        value = code,
                        // A pasted invite holds the code after the #.
                        onValueChange = { code = formatTyped(it) },
                        placeholder = stringResource(Res.string.friends_add_placeholder),
                        modifier = Modifier.weight(1f),
                    )
                    DialogButton(
                        text = stringResource(Res.string.friends_add_action),
                        onClick = {
                            runner.run(onDone = {
                                code = ""
                                NuvioToastController.show(getString(Res.string.friends_add_done))
                            }) { FriendsRepository.request(code) }
                        },
                        enabled = normalizeFriendCode(code).length == FriendCodeLength,
                        loading = runner.busy,
                        style = DialogButtonStyle.Primary,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(Res.string.friends_code_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = tokens.colors.textMuted,
                        )
                        Text(
                            text = formatFriendCode(me.code),
                            style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = 2.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.colors.textPrimary,
                            maxLines = 1,
                        )
                    }
                    NuvioIconActionButton(
                        icon = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(Res.string.friends_code_copy),
                        tint = tokens.colors.textPrimary,
                        onClick = {
                            clipboard.setText(AnnotatedString(invite))
                            scope.launch { NuvioToastController.show(getString(Res.string.friends_code_copied)) }
                        },
                    )
                }
            }
        }
    }
}
