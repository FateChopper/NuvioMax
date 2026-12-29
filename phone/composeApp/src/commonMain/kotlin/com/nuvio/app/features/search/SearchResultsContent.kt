package com.nuvio.app.features.search

import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.movingItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.collection.builtin.FolderCover
import com.nuvio.app.features.collection.builtin.FoundFolder
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.home.components.PosterGridSkeletonRow
import com.nuvio.app.features.home.components.PosterGridTile
import com.nuvio.app.features.player.LoadingAnimation
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.foldable.ChipRow
import com.nuvio.app.foldable.FoldGridRow
import com.nuvio.app.foldable.FoldGridState
import com.nuvio.app.foldable.motion.sinks
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** One tile of the grid: anything that search can find. */
internal sealed interface SearchHit {
    data class Title(val item: MetaPreview) : SearchHit
    data class Folder(val found: FoundFolder) : SearchHit
}

/** What a tap on a tile does, and which titles were watched. */
internal class SearchTiles(
    val watchedKeys: Set<String>,
    val fullyWatchedSeriesKeys: Set<String>,
    val onPosterClick: ((MetaPreview) -> Unit)?,
    val onPosterLongClick: ((MetaPreview) -> Unit)?,
    val onFolderClick: ((collectionId: String, folderId: String) -> Unit)?,
)

private val side = Modifier.padding(horizontal = 16.dp)

/** Only pictures. One that is missing has the name in its place, and screen readers read the name of each. */
internal fun LazyListScope.searchGrid(hits: List<SearchHit>, columns: Int, gridState: FoldGridState, tiles: SearchTiles) {
    movingItems(count = (hits.size + columns - 1) / columns, key = { "tiles_$it" }, contentType = { "tiles" }) { row ->
        val first = row * columns
        val style = rememberPosterCardStyleUiState()
        FoldGridRow(columns = columns, spacing = 12.dp, state = gridState, modifier = side.fillMaxWidth()) { cell ->
            repeat(columns) { column ->
                when (val hit = hits.getOrNull(first + column)) {
                    is SearchHit.Title -> PosterGridTile(
                        item = hit.item,
                        cornerRadiusDp = style.cornerRadiusDp,
                        hideLabels = true,
                        modifier = cell,
                        isWatched = WatchingState.isPosterWatched(tiles.watchedKeys, hit.item, tiles.fullyWatchedSeriesKeys),
                        onClick = tiles.onPosterClick?.let { { it(hit.item) } },
                        onLongClick = tiles.onPosterLongClick?.let { { it(hit.item) } },
                    )
                    is SearchHit.Folder -> FolderTile(hit.found, style.cornerRadiusDp, tiles.onFolderClick, cell)
                    null -> Spacer(cell)
                }
            }
        }
    }
}

@Composable
private fun FolderTile(
    found: FoundFolder,
    cornerRadiusDp: Int,
    onClick: ((collectionId: String, folderId: String) -> Unit)?,
    modifier: Modifier,
) {
    val title = found.folder.title
    // In a column, because the row stretches its cells to the height of the captions beside it.
    Column(modifier) {
        FolderCover(
            folder = found.folder,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f)
                .sinks()
                .clip(RoundedCornerShape(cornerRadiusDp.dp))
                .clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke(found.collection.id, found.folder.id) }
                .semantics { contentDescription = title },
            showTitle = true,
        )
    }
}

internal fun LazyListScope.searchSkeleton(columns: Int, gridState: FoldGridState) {
    movingItems(2, key = { "search_skeleton_$it" }) { PosterGridSkeletonRow(columns = columns, gridState = gridState, modifier = side, showLabels = false) }
}

/** Popular titles of every source, mixed, before anything is typed. */
internal fun LazyListScope.discoverGrid(
    state: DiscoverUiState,
    isSourceLoading: Boolean,
    columns: Int,
    gridState: FoldGridState,
    networkCondition: NetworkCondition,
    onRetry: () -> Unit,
    tiles: SearchTiles,
) {
    when {
        state.items.isNotEmpty() -> {
            searchGrid(state.items.map(SearchHit::Title), columns, gridState, tiles)
            if (state.isLoading) movingItem(key = "discover_loading") { LoadingFooter(side) }
        }
        state.isLoading || isSourceLoading -> searchSkeleton(columns, gridState)
        else -> movingItem(key = "discover_empty") {
            DiscoverEmptyStateCard(state.emptyStateReason, state.errorMessage, networkCondition, onRetry, side)
        }
    }
}

/** The filters before anything is typed. They choose what is asked for. */
@Composable
internal fun DiscoverFilterRow(
    state: DiscoverUiState,
    onTypeSelected: (String?) -> Unit,
    onCatalogSelected: (String?) -> Unit,
    onGenreSelected: (String?) -> Unit,
) {
    ChipRow {
        TypeFilter(state.selectedType, state.typeOptions, onTypeSelected)
        GenreFilter(state.selectedGenre, state.genreOptions, onGenreSelected)
        Filter(
            title = stringResource(Res.string.discover_select_catalog),
            all = stringResource(Res.string.search_filter_catalog),
            selected = state.selectedCatalogKey,
            options = state.catalogOptions.map { NuvioDropdownOption(key = it.key, label = "${it.catalogName} · ${it.addonName}") },
            onSelected = onCatalogSelected,
        )
    }
}

/** The filters on results. They hide what doesn't fit. */
@Composable
internal fun ResultFilterRow(
    filters: SearchFilters,
    types: List<String>,
    genres: List<String>,
    years: List<IntRange>,
    onFilters: (SearchFilters) -> Unit,
) {
    ChipRow {
        TypeFilter(filters.type, types) { onFilters(filters.copy(type = it)) }
        GenreFilter(filters.genre, genres) { onFilters(filters.copy(genre = it)) }
        Filter(
            title = stringResource(Res.string.search_filter_year),
            all = stringResource(Res.string.search_filter_year),
            selected = filters.years?.toString(),
            options = years.map { NuvioDropdownOption(key = it.toString(), label = it.label()) },
            onSelected = { key -> onFilters(filters.copy(years = years.firstOrNull { it.toString() == key })) },
        )
        NuvioDropdownChip(
            title = stringResource(Res.string.search_filter_order),
            label = filters.order.label(),
            selectedKey = filters.order.name,
            options = SearchOrder.entries.map { NuvioDropdownOption(key = it.name, label = it.label()) },
            onSelected = { option -> onFilters(filters.copy(order = SearchOrder.valueOf(option.key))) },
        )
    }
}

/** "1990s", or one year. */
private fun IntRange.label(): String = if (first == last) "$first" else "${first}s"

@Composable
private fun SearchOrder.label(): String = stringResource(
    when (this) {
        SearchOrder.Best -> Res.string.search_order_best
        SearchOrder.Newest -> Res.string.search_order_newest
        SearchOrder.Rating -> Res.string.search_order_rating
    },
)

@Composable
private fun TypeFilter(selected: String?, types: List<String>, onSelected: (String?) -> Unit) = Filter(
    title = stringResource(Res.string.discover_select_type),
    all = stringResource(Res.string.search_filter_everything),
    selected = selected,
    options = types.map { NuvioDropdownOption(key = it, label = it.displayTypeLabel()) },
    onSelected = onSelected,
)

@Composable
private fun GenreFilter(selected: String?, genres: List<String>, onSelected: (String?) -> Unit) = Filter(
    title = stringResource(Res.string.discover_select_genre),
    all = stringResource(Res.string.discover_all_genres),
    selected = selected,
    options = genres.map { NuvioDropdownOption(key = it, label = it) },
    onSelected = onSelected,
)

/** One filter, left out when there is nothing to choose. [all] takes it away again, and names it while nothing is chosen. */
@Composable
private fun Filter(
    title: String,
    all: String,
    selected: String?,
    options: List<NuvioDropdownOption>,
    onSelected: (String?) -> Unit,
) {
    if (options.isEmpty() && selected == null) return
    NuvioDropdownChip(
        title = title,
        label = options.firstOrNull { it.key == selected }?.label ?: all,
        selectedKey = selected.orEmpty(),
        options = listOf(NuvioDropdownOption(key = "", label = all)) + options,
        onSelected = { onSelected(it.key.ifEmpty { null }) },
    )
}

@Composable
private fun LoadingFooter(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        LoadingAnimation(size = 36.dp, onPage = true)
    }
}

@Composable
private fun DiscoverEmptyStateCard(
    reason: DiscoverEmptyStateReason?,
    errorMessage: String?,
    networkCondition: NetworkCondition,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (
        reason == DiscoverEmptyStateReason.RequestFailed &&
        (networkCondition == NetworkCondition.NoInternet || networkCondition == NetworkCondition.ServersUnreachable)
    ) {
        NuvioNetworkOfflineCard(
            condition = networkCondition,
            modifier = modifier,
            onRetry = onRetry,
        )
        return
    }

    val title: String
    val message: String

    when (reason) {
        DiscoverEmptyStateReason.NoActiveAddons -> {
            title = stringResource(Res.string.home_empty_no_sources_title)
            message = stringResource(Res.string.search_empty_no_sources_message)
        }

        DiscoverEmptyStateReason.NoDiscoverCatalogs -> {
            title = stringResource(Res.string.discover_empty_no_catalogs_title)
            message = stringResource(Res.string.discover_empty_no_catalogs_message)
        }

        DiscoverEmptyStateReason.RequestFailed -> {
            title = stringResource(Res.string.discover_empty_load_failed_title)
            message = errorMessage ?: stringResource(Res.string.discover_empty_load_failed_message)
        }

        DiscoverEmptyStateReason.NoResults, null -> {
            title = stringResource(Res.string.discover_empty_no_results_title)
            message = stringResource(Res.string.discover_empty_no_results_message)
        }
    }

    HomeEmptyStateCard(
        modifier = modifier,
        title = title,
        message = message,
        actionLabel = if (reason == DiscoverEmptyStateReason.RequestFailed) {
            stringResource(Res.string.action_retry)
        } else {
            null
        },
        onActionClick = if (reason == DiscoverEmptyStateReason.RequestFailed) onRetry else null,
    )
}

@Composable
private fun String.displayTypeLabel(): String =
    when (lowercase()) {
        "movie" -> stringResource(Res.string.media_movies)
        "series" -> stringResource(Res.string.media_series)
        "anime" -> stringResource(Res.string.media_anime)
        "channel" -> stringResource(Res.string.media_channels)
        "tv" -> stringResource(Res.string.media_tv)
        COLLECTION_TYPE -> stringResource(Res.string.collections_header)
        else -> replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
