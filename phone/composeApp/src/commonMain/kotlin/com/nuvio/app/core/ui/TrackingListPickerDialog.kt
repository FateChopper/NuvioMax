package com.nuvio.app.core.ui

import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.features.player.PageLoading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.nuvio.app.features.tracking.TrackingLibraryTab
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.trackingMembershipSources
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.compose_tracking_list_picker_subtitle
import nuvio.composeapp.generated.resources.library_title
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackingListPickerDialog(
    visible: Boolean,
    title: String,
    tabs: List<TrackingLibraryTab>,
    membership: Map<String, Boolean>,
    isPending: Boolean,
    errorMessage: String?,
    onToggle: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    preferredProviderId: TrackingProviderId? = null,
) {
    if (!visible) return
    val tokens = MaterialTheme.nuvio
    val sources = trackingMembershipSources(tabs)
    val showSourceTitles = sources.size > 1

    DialogSurface(
        onDismissRequest = onDismiss,
        title = title,
    ) {
        Text(
            text = stringResource(Res.string.compose_tracking_list_picker_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textMuted,
        )

        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )
        }

        if (isPending && sources.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .height(NuvioTokens.Space.s80 + NuvioTokens.Space.s80 + NuvioTokens.Space.s80 + NuvioTokens.Space.s40),
                contentAlignment = Alignment.Center,
            ) {
                PageLoading()
            }
        } else {
            val preferredIndex = remember {
                val sourceIndex = sources.indexOfFirst { (providerId, _) -> providerId == preferredProviderId }
                if (!showSourceTitles || sourceIndex <= 0) {
                    0
                } else {
                    sources.take(sourceIndex).sumOf { (_, sourceTabs) -> sourceTabs.size + 1 }
                }
            }
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = preferredIndex)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .height(NuvioTokens.Space.s80 + NuvioTokens.Space.s80 + NuvioTokens.Space.s80 + NuvioTokens.Space.s40),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
            ) {
                sources.forEach { (providerId, sourceTabs) ->
                    if (showSourceTitles) {
                        movingItem(key = "source:${providerId?.storageId}") {
                            Text(
                                text = providerId?.displayName ?: stringResource(Res.string.library_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = tokens.colors.textMuted,
                                modifier = Modifier.padding(top = NuvioTokens.Space.s8),
                            )
                        }
                    }
                    movingItems(items = sourceTabs, key = { it.key }) { tab ->
                        DialogOption(
                            text = tab.title,
                            selected = membership[tab.key] == true,
                            enabled = !isPending,
                            role = if (tab.selectionGroup != null) Role.RadioButton else Role.Checkbox,
                            onClick = { onToggle(tab.key) },
                        )
                    }
                }
            }
        }

        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_cancel),
                onClick = onDismiss,
                enabled = !isPending,
            )
            DialogButton(
                text = stringResource(Res.string.action_save),
                onClick = onSave,
                style = DialogButtonStyle.Primary,
                loading = isPending,
            )
        }
    }
}
