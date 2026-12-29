package com.nuvio.app.features.collection.builtin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.nuvio.app.core.ui.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.features.livetv.LiveStation
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Where a collection's own buttons lead, and [open] to one of its folders from anywhere in the app. [watch] plays a channel. */
@Immutable
internal class CollectionLinks(
    val edit: (collectionId: String) -> Unit,
    val openAddons: () -> Unit,
    val openTmdb: () -> Unit,
    val open: (collectionId: String, folderId: String) -> Unit = { _, _ -> },
    val watch: (LiveStation) -> Unit = {},
)

internal val LocalCollectionLinks = staticCompositionLocalOf<CollectionLinks?> { null }

/** Shown in a folder that nothing fills yet: the two ways to fill it. Names no addon, like the first-run guide. */
@Composable
internal fun CollectionNeedsSource(modifier: Modifier = Modifier) {
    val links = LocalCollectionLinks.current
    NuvioSurfaceCard(modifier) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(Res.string.collection_needs_source_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(Res.string.collection_needs_source_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (links != null) {
                Spacer(Modifier.height(4.dp))
                NuvioPrimaryButton(stringResource(Res.string.fold_home_open_addons), onClick = links.openAddons)
                TextButton(links.openTmdb, Modifier.align(Alignment.CenterHorizontally)) {
                    Text(stringResource(Res.string.collection_add_tmdb_key))
                }
            }
        }
    }
}
