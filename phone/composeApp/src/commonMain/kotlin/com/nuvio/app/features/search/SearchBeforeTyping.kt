package com.nuvio.app.features.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.shelfTitleStyle
import com.nuvio.app.features.browse.BrowseActiveFilter
import com.nuvio.app.features.browse.BrowseFilterGroup
import com.nuvio.app.features.browse.BrowseFilterSheet
import com.nuvio.app.features.browse.BrowseHeaderButton
import com.nuvio.app.features.browse.BrowseShelf
import com.nuvio.app.features.browse.BrowseSide
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.builtin.BuiltInIdPrefix
import com.nuvio.app.features.collection.builtin.FolderCover
import com.nuvio.app.features.themestore.CinemaMark
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.cinematic
import com.nuvio.app.foldable.ChipRow
import com.nuvio.app.foldable.motion.sinks
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.builtin_genres
import nuvio.composeapp.generated.resources.builtin_trending
import nuvio.composeapp.generated.resources.collections_editor_tmdb_filters
import nuvio.composeapp.generated.resources.compose_search_recent_searches
import nuvio.composeapp.generated.resources.compose_search_remove_recent_search
import nuvio.composeapp.generated.resources.discover_all_genres
import nuvio.composeapp.generated.resources.discover_select_catalog
import nuvio.composeapp.generated.resources.discover_select_genre
import nuvio.composeapp.generated.resources.discover_select_type
import nuvio.composeapp.generated.resources.search_filter_catalog
import nuvio.composeapp.generated.resources.search_filter_everything
import org.jetbrains.compose.resources.stringResource

/** As many of the last searches as stay easy to take in. */
internal const val RecentSearchesShown = 5

@Composable
internal fun SearchHeading(text: String, modifier: Modifier = Modifier) {
    if (LocalSkin.current.skin.cinematic) {
        Row(modifier.semantics { heading() }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            CinemaMark()
            Text(
                text, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }
    Text(
        text, modifier.semantics { heading() },
        style = shelfTitleStyle, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/** The last searches as chips. A tap searches again, a hold takes one away. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RecentSearchChips(searches: List<String>, onSearch: (String) -> Unit, onRemove: (String) -> Unit) {
    val remove = stringResource(Res.string.compose_search_remove_recent_search)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SearchHeading(stringResource(Res.string.compose_search_recent_searches), BrowseSide)
        ChipRow {
            searches.forEach { search ->
                Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .sinks()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .combinedClickable(role = Role.Button, onLongClickLabel = remove, onLongClick = { onRemove(search) }) { onSearch(search) }
                        .semantics { customActions = listOf(CustomAccessibilityAction(remove) { onRemove(search); true }) }
                        .padding(horizontal = 16.dp),
                    Arrangement.spacedBy(8.dp),
                    Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        search, Modifier.widthIn(max = 240.dp),
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                        color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** The built-in collection of genres, while it is on and has sources. */
internal fun List<Collection>.genres(): Collection? = firstOrNull { it.id == "${BuiltInIdPrefix}genres" && it.folders.isNotEmpty() }

/** The genres with a picture each, from the built-in [collection]. Without it: the [names] that the add-ons know. */
@Composable
internal fun GenreShelf(collection: Collection?, names: List<String>, onFolder: ((collectionId: String, folderId: String) -> Unit)?, onName: (String) -> Unit) {
    val title = stringResource(Res.string.builtin_genres)
    val corner = RoundedCornerShape(rememberPosterCardStyleUiState().cornerRadiusDp.dp)
    val tile = Modifier.aspectRatio(16f / 9f).sinks().clip(corner)
    if (collection != null && onFolder != null) {
        BrowseShelf(title, collection.folders, { it.id }, GenreWidth) { folder, cell ->
            FolderCover(
                folder,
                cell.then(tile).clickable(role = Role.Button) { onFolder(collection.id, folder.id) }.semantics { contentDescription = folder.title },
                showTitle = true,
            )
        }
    } else {
        BrowseShelf(title, names, { it }, GenreWidth) { name, cell ->
            Box(
                cell.then(tile).background(MaterialTheme.colorScheme.primaryContainer).clickable(role = Role.Button) { onName(name) }.padding(12.dp),
                Alignment.BottomStart,
            ) {
                Text(
                    name, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val GenreWidth = 152.dp

/** Over the popular titles: their filters behind one button, and those in use, which a tap takes away again. */
@Composable
internal fun PopularHeader(state: DiscoverUiState, onType: (String?) -> Unit, onCatalog: (String?) -> Unit, onGenre: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Row(BrowseSide.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            SearchHeading(stringResource(Res.string.builtin_trending), Modifier.weight(1f))
            BrowseHeaderButton(Icons.Rounded.Tune, stringResource(Res.string.collections_editor_tmdb_filters)) { open = true }
        }
        if (state.selectedType != null || state.selectedGenre != null || state.selectedCatalog != null) {
            ChipRow {
                state.selectedType?.let { BrowseActiveFilter(it.displayTypeLabel()) { onType(null) } }
                state.selectedGenre?.let { BrowseActiveFilter(it) { onGenre(null) } }
                state.selectedCatalog?.let { BrowseActiveFilter(it.catalogName) { onCatalog(null) } }
            }
        }
    }
    if (open) {
        BrowseFilterSheet(onDismiss = { open = false }) {
            PopularFilter(stringResource(Res.string.discover_select_type), stringResource(Res.string.search_filter_everything), state.selectedType, state.typeOptions.map { it to it.displayTypeLabel() }, onType)
            PopularFilter(stringResource(Res.string.discover_select_genre), stringResource(Res.string.discover_all_genres), state.selectedGenre, state.genreOptions.map { it to it }, onGenre)
            PopularFilter(stringResource(Res.string.discover_select_catalog), stringResource(Res.string.search_filter_catalog), state.selectedCatalogKey, state.catalogOptions.map { it.key to "${it.catalogName} · ${it.addonName}" }, onCatalog)
        }
    }
}

/** [options] are keys and names. [all] takes the choice away. */
@Composable
private fun PopularFilter(title: String, all: String, selected: String?, options: List<Pair<String, String>>, onSelect: (String?) -> Unit) {
    if (options.isEmpty()) return
    BrowseFilterGroup(title) {
        Chip(all, selected == null, { onSelect(null) })
        options.forEach { (key, name) -> Chip(name, key == selected, { onSelect(key) }) }
    }
}
