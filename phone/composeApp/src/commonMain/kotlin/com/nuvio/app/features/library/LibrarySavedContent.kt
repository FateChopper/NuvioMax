package com.nuvio.app.features.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.i18n.localizedMediaTypeLabel
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.Menu
import com.nuvio.app.core.ui.MenuItem
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.browse.BegunTitles
import com.nuvio.app.features.browse.BrowseActiveFilter
import com.nuvio.app.features.browse.BrowseCard
import com.nuvio.app.features.browse.BrowseFilterGroup
import com.nuvio.app.features.browse.BrowseFilterSheet
import com.nuvio.app.features.browse.BrowseGridRow
import com.nuvio.app.features.browse.BrowseHeaderButton
import com.nuvio.app.features.browse.BrowseRow
import com.nuvio.app.features.browse.sideOfFold
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.PosterGridSkeletonRow
import com.nuvio.app.features.search.titleKey
import com.nuvio.app.features.themestore.SkinBrowse
import com.nuvio.app.features.themestore.SkinCard
import com.nuvio.app.features.themestore.skinProgress
import com.nuvio.app.foldable.ChipRow
import com.nuvio.app.foldable.FoldGridState
import com.nuvio.app.foldable.HingeSpan
import com.nuvio.app.foldable.motion.FoldMotion
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.browse_as_theme
import nuvio.composeapp.generated.resources.browse_grid
import nuvio.composeapp.generated.resources.browse_more
import nuvio.composeapp.generated.resources.browse_shelves
import nuvio.composeapp.generated.resources.collections_editor_tmdb_filters
import nuvio.composeapp.generated.resources.compose_settings_page_layout
import nuvio.composeapp.generated.resources.library_filter_all_types
import nuvio.composeapp.generated.resources.library_filter_genre
import nuvio.composeapp.generated.resources.library_filter_sort
import nuvio.composeapp.generated.resources.library_filter_type
import nuvio.composeapp.generated.resources.library_filter_watched
import nuvio.composeapp.generated.resources.library_filter_year
import nuvio.composeapp.generated.resources.library_sort_added_asc
import nuvio.composeapp.generated.resources.library_sort_added_desc
import nuvio.composeapp.generated.resources.library_sort_provider_order
import nuvio.composeapp.generated.resources.library_sort_released_asc
import nuvio.composeapp.generated.resources.library_sort_released_desc
import nuvio.composeapp.generated.resources.library_sort_title_asc
import nuvio.composeapp.generated.resources.library_sort_title_desc
import nuvio.composeapp.generated.resources.library_type_all
import nuvio.composeapp.generated.resources.library_watched_filter_all
import nuvio.composeapp.generated.resources.library_watched_filter_unwatched
import nuvio.composeapp.generated.resources.library_watched_filter_watched
import nuvio.composeapp.generated.resources.settings_meta_episode_style_list
import org.jetbrains.compose.resources.stringResource

/** What the library shows of the saved titles, and what each choice does. */
internal class LibraryFilters(
    val projection: LibraryVerticalProjection,
    val sortOptions: List<LibrarySortOption>,
    val sortOption: LibrarySortOption,
    val watched: LibraryWatchedFilter,
    val onSection: (String) -> Unit,
    val onType: (String?) -> Unit,
    val onGenre: (String?) -> Unit,
    val onYear: (String?) -> Unit,
    val onWatched: (LibraryWatchedFilter) -> Unit,
    val onSort: (LibrarySortOption) -> Unit,
)

internal val SkinBrowse.layoutMode: LibraryLayoutMode
    get() = when (this) {
        SkinBrowse.Grid -> LibraryLayoutMode.GRID
        SkinBrowse.List -> LibraryLayoutMode.LIST
        SkinBrowse.Shelves -> LibraryLayoutMode.SHELVES
    }

private val LibraryLayoutMode.icon: ImageVector
    get() = when (this) {
        LibraryLayoutMode.GRID -> Icons.Rounded.GridView
        LibraryLayoutMode.LIST -> Icons.AutoMirrored.Rounded.ViewList
        LibraryLayoutMode.SHELVES -> Icons.Rounded.ViewAgenda
    }

/** Grid, list, shelves, or whatever the theme has, which is where [chosen] is null. [shown] is on the page now. */
@Composable
internal fun LibraryViewButton(shown: LibraryLayoutMode, chosen: LibraryLayoutMode?, onChoose: (LibraryLayoutMode?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        BrowseHeaderButton(shown.icon, stringResource(Res.string.compose_settings_page_layout)) { open = true }
        Menu(expanded = open, onDismissRequest = { open = false }) {
            fun choose(layout: LibraryLayoutMode?) {
                open = false
                onChoose(layout)
            }
            MenuItem(stringResource(Res.string.browse_as_theme), { choose(null) }, selected = chosen == null)
            MenuItem(stringResource(Res.string.browse_grid), { choose(LibraryLayoutMode.GRID) }, selected = chosen == LibraryLayoutMode.GRID)
            MenuItem(stringResource(Res.string.settings_meta_episode_style_list), { choose(LibraryLayoutMode.LIST) }, selected = chosen == LibraryLayoutMode.LIST)
            MenuItem(stringResource(Res.string.browse_shelves), { choose(LibraryLayoutMode.SHELVES) }, selected = chosen == LibraryLayoutMode.SHELVES)
        }
    }
}

/** The library's other pages, by name. */
@Composable
internal fun LibraryMoreButton(entries: List<Pair<String, () -> Unit>>) {
    if (entries.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        BrowseHeaderButton(Icons.Rounded.MoreHoriz, stringResource(Res.string.browse_more)) { open = true }
        Menu(expanded = open, onDismissRequest = { open = false }) {
            entries.forEach { (name, onOpen) ->
                MenuItem(name, {
                    open = false
                    onOpen()
                })
            }
        }
    }
}

/** Opens everything the saved titles can be filtered and ordered by. Shelves are only ordered, as each status has its own. */
@Composable
internal fun LibraryFilterButton(filters: LibraryFilters, layout: LibraryLayoutMode) {
    var open by remember { mutableStateOf(false) }
    BrowseHeaderButton(Icons.Rounded.Tune, stringResource(Res.string.collections_editor_tmdb_filters)) { open = true }
    if (open) FilterSheet(filters, layout, onDismiss = { open = false })
}

@Composable
private fun FilterSheet(filters: LibraryFilters, layout: LibraryLayoutMode, onDismiss: () -> Unit) {
    val projection = filters.projection
    BrowseFilterSheet(onDismiss) {
        BrowseFilterGroup(stringResource(Res.string.library_filter_sort)) {
            filters.sortOptions.forEach { Chip(librarySortOptionLabel(it), it == filters.sortOption, { filters.onSort(it) }) }
        }
        if (layout != LibraryLayoutMode.SHELVES) {
            val all = stringResource(Res.string.library_type_all)
            if (projection.availableTypes.size > 1) {
                BrowseFilterGroup(stringResource(Res.string.library_filter_type)) {
                    Chip("${stringResource(Res.string.library_filter_all_types)} (${projection.allTypesCount})", projection.selectedType == null, { filters.onType(null) })
                    projection.availableTypes.forEach { type ->
                        Chip("${localizedMediaTypeLabel(type)} (${projection.typeCounts[type] ?: 0})", projection.selectedType == type, { filters.onType(type) })
                    }
                }
            }
            BrowseFilterGroup(stringResource(Res.string.library_filter_watched)) {
                LibraryWatchedFilter.entries.forEach { Chip(libraryWatchedFilterLabel(it), it == filters.watched, { filters.onWatched(it) }) }
            }
            Facets(stringResource(Res.string.library_filter_genre), all, projection.availableGenres, projection.selectedGenre, filters.onGenre)
            Facets(stringResource(Res.string.library_filter_year), all, projection.availableYears, projection.selectedYear, filters.onYear)
        }
    }
}

@Composable
private fun Facets(title: String, all: String, options: List<LibraryFilterOption>, selected: String?, onSelect: (String?) -> Unit) {
    if (options.isEmpty()) return
    BrowseFilterGroup(title) {
        Chip(all, selected == null, { onSelect(null) })
        options.forEach { Chip("${it.key} (${it.count})", it.key == selected, { onSelect(it.key) }) }
    }
}

/** The lists or statuses of the saved titles, one tap away, after the filters in use, which a tap takes away again. */
@Composable
internal fun LibrarySavedControls(filters: LibraryFilters, modifier: Modifier = Modifier) {
    val projection = filters.projection
    ChipRow(modifier) {
        projection.selectedType?.let { BrowseActiveFilter(localizedMediaTypeLabel(it)) { filters.onType(null) } }
        projection.selectedGenre?.let { BrowseActiveFilter(it) { filters.onGenre(null) } }
        projection.selectedYear?.let { BrowseActiveFilter(it) { filters.onYear(null) } }
        if (filters.watched != LibraryWatchedFilter.ALL) {
            BrowseActiveFilter(libraryWatchedFilterLabel(filters.watched)) { filters.onWatched(LibraryWatchedFilter.ALL) }
        }
        if (projection.availableSections.size > 1) {
            projection.availableSections.forEach { section ->
                LibraryChip(
                    label = localizedLibrarySectionTitle(section.type, section.displayTitle),
                    selected = section.type == projection.selectedSectionKey,
                    onClick = { filters.onSection(section.type) },
                )
            }
        }
    }
}

/** The saved titles as a card or a row needs them. */
internal class LibraryTitle(val entry: LibraryVerticalEntry, val preview: MetaPreview, val isWatched: Boolean)

internal fun LazyListScope.libraryGrid(
    titles: List<LibraryTitle>,
    begun: BegunTitles,
    card: SkinCard,
    columns: Int,
    gap: Dp,
    hinge: HingeSpan,
    onClick: (LibraryTitle) -> Unit,
    onMenu: ((LibraryTitle) -> Unit)?,
) {
    items(titles.chunked(columns), key = { row -> row.first().rowKey }) { row ->
        BrowseGridRow(columns, gap, hinge, libraryContentTransitionModifier().padding(horizontal = 16.dp)) {
            row.forEach { title ->
                BrowseCard(
                    title.preview, card, progress = begun[title.preview]?.skinProgress(), isWatched = title.isWatched, isInLibrary = false,
                    onClick = { onClick(title) }, onLongClick = onMenu?.let { { it(title) } },
                )
            }
        }
    }
}

/** [shownKey] is the title in the preview, null without one. With the preview beside them ([isHalf]) the rows end before the fold. */
internal fun LazyListScope.libraryList(
    titles: List<LibraryTitle>,
    begun: BegunTitles,
    card: SkinCard,
    shownKey: String?,
    hinge: HingeSpan,
    isHalf: Boolean,
    onClick: (LibraryTitle) -> Unit,
    onMenu: ((LibraryTitle) -> Unit)?,
) {
    items(titles, key = { it.rowKey }) { title ->
        BrowseRow(
            title.preview, card, begun[title.preview], title.isWatched,
            onClick = { onClick(title) },
            onMenu = onMenu?.let { { it(title) } },
            modifier = libraryContentTransitionModifier()
                .then(if (isHalf) Modifier.sideOfFold(hinge).padding(start = 8.dp, end = 14.dp) else Modifier.fillMaxWidth().padding(horizontal = 8.dp)),
            isShown = title.preview.titleKey() == shownKey,
            hasMenuButton = shownKey == null,
        )
    }
}

private val LibraryTitle.rowKey get() = "library-title:${entry.item.type}:${entry.item.id}"

internal fun LazyListScope.libraryVerticalSkeletonItems(columns: Int, gridState: FoldGridState) {
    items(
        count = 2,
        key = { index -> "library-vertical-skeleton:$index" },
    ) {
        PosterGridSkeletonRow(
            columns = columns,
            gridState = gridState,
            modifier = libraryContentTransitionModifier()
                .padding(horizontal = 16.dp),
        )
    }
}

internal fun LazyItemScope.libraryContentTransitionModifier(): Modifier =
    Modifier.animateItem(
        fadeInSpec = FoldMotion.fade(),
        placementSpec = FoldMotion.settle(),
        fadeOutSpec = FoldMotion.fade(),
    )

@Composable
private fun librarySortOptionLabel(option: LibrarySortOption): String =
    when (option) {
        LibrarySortOption.DEFAULT -> stringResource(Res.string.library_sort_provider_order)
        LibrarySortOption.ADDED_DESC -> stringResource(Res.string.library_sort_added_desc)
        LibrarySortOption.ADDED_ASC -> stringResource(Res.string.library_sort_added_asc)
        LibrarySortOption.RELEASED_DESC -> stringResource(Res.string.library_sort_released_desc)
        LibrarySortOption.RELEASED_ASC -> stringResource(Res.string.library_sort_released_asc)
        LibrarySortOption.TITLE_ASC -> stringResource(Res.string.library_sort_title_asc)
        LibrarySortOption.TITLE_DESC -> stringResource(Res.string.library_sort_title_desc)
    }

@Composable
private fun libraryWatchedFilterLabel(filter: LibraryWatchedFilter): String =
    when (filter) {
        LibraryWatchedFilter.ALL -> stringResource(Res.string.library_watched_filter_all)
        LibraryWatchedFilter.WATCHED -> stringResource(Res.string.library_watched_filter_watched)
        LibraryWatchedFilter.UNWATCHED -> stringResource(Res.string.library_watched_filter_unwatched)
    }
