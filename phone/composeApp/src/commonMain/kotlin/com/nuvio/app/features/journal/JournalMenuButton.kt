package com.nuvio.app.features.journal

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.Menu
import com.nuvio.app.core.ui.MenuItem
import com.nuvio.app.foldable.glass.foldPanel
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.journal_title
import nuvio.composeapp.generated.resources.picker_open_from_library
import org.jetbrains.compose.resources.stringResource

/** The Library's way to the watch history and to the page that picks something to watch. */
@Composable
internal fun JournalMenuButton(onHistory: () -> Unit, onPickTitle: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(modifier = Modifier.foldPanel(), onClick = { open = true }) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = stringResource(Res.string.journal_title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Menu(expanded = open, onDismissRequest = { open = false }) {
            MenuItem(stringResource(Res.string.picker_open_from_library), { open = false; onPickTitle() })
            MenuItem(stringResource(Res.string.journal_title), { open = false; onHistory() })
        }
    }
}
