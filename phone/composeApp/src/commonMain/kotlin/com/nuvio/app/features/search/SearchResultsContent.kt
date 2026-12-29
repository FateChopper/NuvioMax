package com.nuvio.app.features.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.features.browse.BrowseSide
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.home.components.PosterGridSkeletonRow
import com.nuvio.app.features.player.LoadingAnimation
import com.nuvio.app.foldable.ChipRow
import com.nuvio.app.foldable.FoldGridState
import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.foldable.motion.movingItems
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.searchSkeleton(columns: Int, gridState: FoldGridState) {
    movingItems(2, key = { "search_skeleton_$it" }) { PosterGridSkeletonRow(columns = columns, gridState = gridState, modifier = BrowseSide, showLabels = false) }
}

/** Popular titles of every source, before anything is typed: mixed, or a shelf for each. */
internal fun LazyListScope.popularTitles(
    state: DiscoverUiState,
    isSourceLoading: Boolean,
    skeleton: LazyListScope.() -> Unit,
    networkCondition: NetworkCondition,
    onRetry: () -> Unit,
    titles: LazyListScope.() -> Unit,
) {
    when {
        state.items.isNotEmpty() -> {
            titles()
            if (state.isLoading) movingItem(key = "discover_loading") { LoadingFooter(BrowseSide) }
        }
        state.isLoading || isSourceLoading -> skeleton()
        else -> movingItem(key = "discover_empty") {
            DiscoverEmptyStateCard(state.emptyStateReason, state.errorMessage, networkCondition, onRetry, BrowseSide)
        }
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
        if (types.size > 1) {
            Chip(stringResource(Res.string.search_filter_everything), filters.type == null, { onFilters(filters.copy(type = null)) })
            types.forEach { Chip(it.displayTypeLabel(), it == filters.type, { onFilters(filters.copy(type = it)) }) }
        }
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
internal fun String.displayTypeLabel(): String =
    when (lowercase()) {
        "movie" -> stringResource(Res.string.media_movies)
        "series" -> stringResource(Res.string.media_series)
        "anime" -> stringResource(Res.string.media_anime)
        "channel" -> stringResource(Res.string.media_channels)
        "tv" -> stringResource(Res.string.media_tv)
        COLLECTION_TYPE -> stringResource(Res.string.collections_header)
        else -> replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
