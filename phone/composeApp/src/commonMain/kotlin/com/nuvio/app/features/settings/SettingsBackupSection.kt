package com.nuvio.app.features.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.nuvio.app.core.storage.rememberTextFileOpener
import com.nuvio.app.core.storage.rememberTextFileSaver
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.settings_backup_confirm_message
import nuvio.composeapp.generated.resources.settings_backup_confirm_title
import nuvio.composeapp.generated.resources.settings_backup_failed
import nuvio.composeapp.generated.resources.settings_backup_links
import nuvio.composeapp.generated.resources.settings_backup_links_description
import nuvio.composeapp.generated.resources.settings_backup_not_a_backup
import nuvio.composeapp.generated.resources.settings_backup_restore
import nuvio.composeapp.generated.resources.settings_backup_restore_action
import nuvio.composeapp.generated.resources.settings_backup_restore_description
import nuvio.composeapp.generated.resources.settings_backup_restored
import nuvio.composeapp.generated.resources.settings_backup_restored_without
import nuvio.composeapp.generated.resources.settings_backup_restoring
import nuvio.composeapp.generated.resources.settings_backup_save
import nuvio.composeapp.generated.resources.settings_backup_save_description
import nuvio.composeapp.generated.resources.settings_backup_saved
import nuvio.composeapp.generated.resources.settings_backup_section
import org.jetbrains.compose.resources.stringResource

private sealed interface BackupNote {
    data object Saved : BackupNote
    data object SaveFailed : BackupNote
    data object NotABackup : BackupNote
    data object Restoring : BackupNote
    data class Restored(val missingAddons: Int) : BackupNote
}

/** Saves the profile's settings to a file and reads them back. Hidden where there is no file picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsBackupSection(isTablet: Boolean) {
    val scope = rememberCoroutineScope()
    var includeLinks by rememberSaveable { mutableStateOf(false) }
    var saveNote by remember { mutableStateOf<BackupNote?>(null) }
    var restoreNote by remember { mutableStateOf<BackupNote?>(null) }
    var opened by remember { mutableStateOf<SettingsBackup?>(null) }
    val save = rememberTextFileSaver(text = { SettingsBackups.create(includeLinks).toJson() }) {
        saveNote = if (it) BackupNote.Saved else BackupNote.SaveFailed
    }
    val open = rememberTextFileOpener(SettingsBackup.MaxBytes) { text ->
        opened = text?.let(SettingsBackup::parse)
        restoreNote = BackupNote.NotABackup.takeIf { opened == null }
    }
    if (save == null || open == null) return
    SettingsSection(title = stringResource(Res.string.settings_backup_section), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_backup_save),
                description = stringResource(
                    when (saveNote) {
                        BackupNote.Saved -> Res.string.settings_backup_saved
                        BackupNote.SaveFailed -> Res.string.settings_backup_failed
                        else -> Res.string.settings_backup_save_description
                    },
                ),
                isTablet = isTablet,
                onClick = { save(SettingsBackups.fileName()) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_backup_links),
                description = stringResource(Res.string.settings_backup_links_description),
                checked = includeLinks,
                isTablet = isTablet,
                onCheckedChange = { includeLinks = it },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_backup_restore),
                description = when (val note = restoreNote) {
                    BackupNote.NotABackup -> stringResource(Res.string.settings_backup_not_a_backup)
                    BackupNote.Restoring -> stringResource(Res.string.settings_backup_restoring)
                    is BackupNote.Restored ->
                        if (note.missingAddons == 0) {
                            stringResource(Res.string.settings_backup_restored)
                        } else {
                            stringResource(Res.string.settings_backup_restored_without, note.missingAddons)
                        }
                    else -> stringResource(Res.string.settings_backup_restore_description)
                },
                isTablet = isTablet,
                onClick = { if (restoreNote != BackupNote.Restoring) open() },
            )
        }
    }
    opened?.let { backup ->
        DialogSurface(
            onDismissRequest = { opened = null },
            title = stringResource(Res.string.settings_backup_confirm_title),
        ) {
            Text(
                stringResource(Res.string.settings_backup_confirm_message),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.nuvio.colors.textMuted,
            )
            DialogButtons {
                DialogButton(
                    text = stringResource(Res.string.action_cancel),
                    onClick = { opened = null },
                )
                DialogButton(
                    text = stringResource(Res.string.settings_backup_restore_action),
                    style = DialogButtonStyle.Primary,
                    onClick = {
                        opened = null
                        restoreNote = BackupNote.Restoring
                        scope.launch {
                            restoreNote = SettingsBackups.restore(backup)?.let(BackupNote::Restored) ?: BackupNote.NotABackup
                        }
                    },
                )
            }
        }
    }
}
