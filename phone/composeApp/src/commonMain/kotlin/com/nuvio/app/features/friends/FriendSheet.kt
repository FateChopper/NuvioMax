package com.nuvio.app.features.friends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPosterCard
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.party.ConfirmDialog
import com.nuvio.app.features.settings.SettingsNavigationRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_remove
import nuvio.composeapp.generated.resources.friends_block
import nuvio.composeapp.generated.resources.friends_block_message
import nuvio.composeapp.generated.resources.friends_block_title
import nuvio.composeapp.generated.resources.friends_remove
import nuvio.composeapp.generated.resources.friends_remove_message
import nuvio.composeapp.generated.resources.friends_remove_title
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FriendSheet(friend: Friend, runner: FriendsRunner, onDismiss: () -> Unit, onOpen: (FriendMedia) -> Unit) {
    var confirmRemove by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(bottom = nuvioSafeBottomPadding(16.dp)),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FriendRow(friend = friend, detail = friend.activityLine())
            if (friend.activity.isNotEmpty()) {
                NuvioShelfSection(
                    title = "",
                    entries = friend.activity,
                    key = { it.key },
                    rowContentPadding = PaddingValues(horizontal = 16.dp),
                ) { media ->
                    NuvioPosterCard(
                        title = media.title,
                        imageUrl = posterOf(media.id, media.poster),
                        detailLine = media.agoLine(),
                        onClick = { onOpen(media) },
                    )
                }
            }
            SettingsNavigationRow(
                title = stringResource(Res.string.friends_remove),
                description = null,
                icon = Icons.Rounded.PersonRemove,
                isTablet = false,
                onClick = { confirmRemove = true },
            )
            SettingsNavigationRow(
                title = stringResource(Res.string.friends_block),
                description = null,
                icon = Icons.Rounded.Block,
                isTablet = false,
                onClick = { confirmBlock = true },
            )
        }
    }
    if (confirmRemove) {
        ConfirmDialog(
            title = stringResource(Res.string.friends_remove_title, friend.name),
            message = stringResource(Res.string.friends_remove_message),
            confirmLabel = stringResource(Res.string.action_remove),
            onConfirm = {
                confirmRemove = false
                runner.run { FriendsRepository.remove(friend.id) }
            },
            onDismiss = { confirmRemove = false },
        )
    }
    if (confirmBlock) {
        ConfirmDialog(
            title = stringResource(Res.string.friends_block_title, friend.name),
            message = stringResource(Res.string.friends_block_message),
            confirmLabel = stringResource(Res.string.friends_block),
            onConfirm = {
                confirmBlock = false
                runner.run { FriendsRepository.block(friend.id, true) }
            },
            onDismiss = { confirmBlock = false },
        )
    }
}
