package com.nuvio.app.features.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.IconButton
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.foldable.glass.foldPanel
import com.nuvio.app.foldable.motion.sinks
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_remove
import org.jetbrains.compose.resources.stringResource

/** A round button in the row of a page's title. */
@Composable
internal fun BrowseHeaderButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(modifier = Modifier.foldPanel(), onClick = onClick) {
        Icon(icon, description, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** All that a page can be narrowed to, in one sheet of [BrowseFilterGroup]s. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowseFilterSheet(onDismiss: () -> Unit, groups: @Composable () -> Unit) {
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = nuvioSafeBottomPadding(16.dp)),
            Arrangement.spacedBy(18.dp),
        ) { groups() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrowseFilterGroup(title: String, chips: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.nuvio.colors.textPrimary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
    }
}

/** A filter in use. A tap takes it away again. */
@Composable
internal fun BrowseActiveFilter(label: String, onRemove: () -> Unit) {
    val remove = stringResource(Res.string.action_remove)
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .sinks()
            .clip(CircleShape)
            .background(colors.primaryContainer)
            .clickable(onClickLabel = remove, role = Role.Button, onClick = onRemove)
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 12.dp),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterVertically,
    ) {
        Text(label, color = colors.onPrimaryContainer, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Icon(Icons.Rounded.Close, null, Modifier.size(18.dp), tint = colors.onPrimaryContainer)
    }
}
