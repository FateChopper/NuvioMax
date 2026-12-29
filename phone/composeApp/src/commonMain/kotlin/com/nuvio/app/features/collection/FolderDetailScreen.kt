package com.nuvio.app.features.collection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.IconButton
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.browse.BrowseHalvesFrom
import com.nuvio.app.features.browse.BrowseHit
import com.nuvio.app.features.browse.BrowseHitPreview
import com.nuvio.app.features.browse.BrowseHits
import com.nuvio.app.features.browse.BrowsePreviewActions
import com.nuvio.app.features.browse.BrowseTiles
import com.nuvio.app.features.browse.besideList
import com.nuvio.app.features.browse.browseHits
import com.nuvio.app.features.browse.rememberBegunTitles
import com.nuvio.app.features.browse.rememberBrowseLook
import com.nuvio.app.features.collection.builtin.CollectionNeedsSource
import com.nuvio.app.features.collection.builtin.builtInPicture
import com.nuvio.app.features.collection.builtin.pictureUrl
import com.nuvio.app.features.collection.builtin.showsTrends
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.canOpenCatalog
import com.nuvio.app.features.library.LibraryDisplaySettingsRepository
import com.nuvio.app.features.library.LibraryLayoutMode
import com.nuvio.app.features.player.LoadingAnimation
import com.nuvio.app.features.player.PageLoading
import com.nuvio.app.features.search.titleKey
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinBrowse
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingActions
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.foldable.endBeforeVerticalHinge
import com.nuvio.app.foldable.glass.FoldPageArt
import com.nuvio.app.foldable.glass.foldPanel
import com.nuvio.app.foldable.glass.foldScreenBackground
import com.nuvio.app.foldable.hinge.KeepRowInColumns
import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.rememberHingeSpan
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collection_surprise
import nuvio.composeapp.generated.resources.collections_folder_empty_items
import nuvio.composeapp.generated.resources.collections_folder_not_found
import nuvio.composeapp.generated.resources.collections_tab_all
import org.jetbrains.compose.resources.stringResource

@Composable
fun FolderDetailScreen(
    onBack: () -> Unit,
    onCatalogClick: (HomeCatalogSection) -> Unit,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    onContinue: ((ContinueWatchingItem) -> Unit)? = null,
) {
    val uiState by FolderDetailRepository.uiState.collectAsState()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsState()
    val folder = uiState.folder
    val useNativeNavigation = LocalUseNativeNavigation.current
    val hasStage = folder != null && (!folder.coverImageUrl.isNullOrBlank() || folder.builtInPicture() != null)
    val stage = rememberFolderStageState(folder?.id, hasBar = !useNativeNavigation)
    // The titles on the page, whichever tabs or rows show them.
    val titles = remember(uiState.tabs) { uiState.tabs.filterNot { it.order != null }.flatMap { it.items }.distinctBy { it.id } }
    val surprise: @Composable () -> Unit = {
        if (titles.size > 1) {
            IconButton(modifier = Modifier.foldPanel(), onClick = { onPosterClick(titles.random()) }) {
                Icon(
                    Icons.Rounded.Casino,
                    contentDescription = stringResource(Res.string.collection_surprise),
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
    val contentModifier = if (hasStage) Modifier.nestedScroll(stage) else Modifier

    FoldPageArt { folder?.pictureUrl() ?: uiState.selectedTab?.items?.firstOrNull()?.poster }
    // The width is asked for out here: the titles below the cover get another height with every frame it folds away.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        Column(
            modifier = Modifier
                .fillMaxSize()
                .foldScreenBackground(MaterialTheme.colorScheme.background),
        ) {
            if (folder != null && hasStage) {
                FolderStage(
                    folder,
                    line = remember(titles) { titleLine(titles.map { it.name }) },
                    state = stage,
                    onBack = onBack.takeUnless { useNativeNavigation },
                    liveCover = if (folder.showsTrends) titles.firstOrNull { !it.banner.isNullOrBlank() }?.banner else null,
                    actions = surprise,
                )
            } else if (!useNativeNavigation) {
                NuvioScreenHeader(
                    title = folder?.title ?: uiState.collectionTitle,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    onBack = onBack,
                    actions = { surprise() },
                )
            }

            if (folder == null && !uiState.isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.collections_folder_not_found),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Column
            }

            if (folder != null && uiState.tabs.isEmpty()) {
                CollectionNeedsSource(Modifier.padding(16.dp).endBeforeVerticalHinge())
                return@Column
            }

            FolderTitles(
                uiState = uiState,
                width = width,
                watchedKeys = watchedUiState.watchedKeys,
                modifier = Modifier.weight(1f).then(contentModifier),
                onCatalogClick = onCatalogClick,
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
                onContinue = onContinue,
            )
        }
    }
}

/** Grid, list or shelves: as the library has it, unless whoever made the collection chose tabs or rows. */
@Composable
private fun FolderDetailUiState.browse(): SkinBrowse {
    val library by remember {
        LibraryDisplaySettingsRepository.ensureLoaded()
        LibraryDisplaySettingsRepository.uiState
    }.collectAsState()
    val followed = when (library.layoutMode) {
        LibraryLayoutMode.GRID -> SkinBrowse.Grid
        LibraryLayoutMode.LIST -> SkinBrowse.List
        LibraryLayoutMode.SHELVES -> SkinBrowse.Shelves
        null -> LocalSkin.current.skin.pages.browse
    }
    return when {
        isBuiltIn || viewMode == FolderViewMode.FOLLOW_LAYOUT -> followed
        viewMode == FolderViewMode.ROWS -> SkinBrowse.Shelves
        else -> SkinBrowse.Grid
    }
}

@Composable
private fun FolderTitles(
    uiState: FolderDetailUiState,
    width: Dp,
    watchedKeys: Set<String>,
    modifier: Modifier,
    onCatalogClick: (HomeCatalogSection) -> Unit,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onContinue: ((ContinueWatchingItem) -> Unit)?,
) {
    val browse = uiState.browse()
    val tab = uiState.selectedTab
    val listState = key(uiState.selectedTabIndex) { rememberLazyListState() }
    var shownKey by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val titles = remember(tab?.items) { tab?.items.orEmpty().distinctBy { it.titleKey() }.map(BrowseHit::Title) }
    val shelves = if (browse != SkinBrowse.Shelves) emptyList() else {
        remember(uiState.tabs, onCatalogClick) {
            FolderDetailRepository.getCatalogSectionsForRows().distinctBy { it.key }.map { section ->
                BrowseHits(
                    key = section.key,
                    title = section.title,
                    hits = section.items.distinctBy { it.titleKey() }.take(ShelfLength).map(BrowseHit::Title),
                    onViewAll = if (section.canOpenCatalog(ShelfLength)) ({ onCatalogClick(section) }) else null,
                )
            }
        }
    }
    if (browse != SkinBrowse.Shelves) {
        LaunchedEffect(listState, uiState.selectedTabIndex, uiState.selectedTabCanLoadMore, uiState.selectedTabIsLoadingMore) {
            snapshotFlow { listState.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: -1) >= totalItemsCount - 3 } }
                .distinctUntilChanged()
                .filter { it && uiState.selectedTabCanLoadMore && !uiState.selectedTabIsLoadingMore }
                .collect { FolderDetailRepository.loadMoreSelectedTab() }
        }
    }

    val page = rememberHingeSpan()
    Column(modifier.fillMaxSize()) {
        if (browse != SkinBrowse.Shelves) {
            FolderTabs(uiState) { FolderDetailRepository.selectTab(it) }
            Spacer(Modifier.height(8.dp))
        }
        when {
            browse == SkinBrowse.Shelves && shelves.isEmpty() -> if (uiState.isLoading) LoadingIndicator() else EmptyMessage()
            browse == SkinBrowse.Shelves || titles.isNotEmpty() -> Box(Modifier.fillMaxSize().then(page.sharedRowModifier)) {
                val shown = if (browse != SkinBrowse.List || width < BrowseHalvesFrom) null else {
                    titles.firstOrNull { it.item.titleKey() == shownKey }?.item ?: titles.firstOrNull()?.item
                }
                val look = rememberBrowseLook(browse, LocalSkin.current.skin.pages.card, width, page, shown, isHalf = shown != null)
                val watchedSeries by WatchedRepository.fullyWatchedSeriesKeys.collectAsState()
                val begun = rememberBegunTitles()
                val tiles = remember(watchedKeys, watchedSeries, begun, onPosterClick, onPosterLongClick) {
                    BrowseTiles(watchedKeys, watchedSeries, begun, onPosterClick, onPosterLongClick, onFolderClick = null)
                }
                KeepRowInColumns(listState, look.columns, header = 0)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(18.dp)),
                    verticalArrangement = Arrangement.spacedBy(if (browse == SkinBrowse.List) 2.dp else maxOf(look.gap, 2.dp)),
                ) {
                    browseHits(titles, shelves, look, tiles) { shownKey = it.titleKey() }
                    if (browse != SkinBrowse.Shelves && uiState.selectedTabIsLoadingMore) movingItem { PaginationLoadingFooter() }
                }
                if (shown != null) {
                    val actions = BrowsePreviewActions(
                        onOpen = onPosterClick,
                        onContinue = onContinue,
                        onWatched = { item -> scope.launch { WatchingActions.togglePosterWatched(item) } },
                        onMenu = onPosterLongClick,
                    )
                    BrowseHitPreview(shown, titles, look, tiles, actions, Modifier.besideList())
                }
            }
            tab == null || tab.isLoading -> LoadingIndicator()
            tab.error != null -> ErrorMessage(tab.error)
            else -> EmptyMessage()
        }
    }
}

/** What the folder can show: everything, its films or its series, and the same in other orders. */
@Composable
private fun FolderTabs(uiState: FolderDetailUiState, onTabSelected: (Int) -> Unit) {
    val shown = remember(uiState.tabs, uiState.selectedTabIndex) { uiState.shownTabs }
    if (shown.size < 2) return
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        movingItems(shown, key = { it.index }) { (index, tab) ->
            Chip(
                label = if (tab.isAllTab) stringResource(Res.string.collections_tab_all) else tab.label,
                selected = index == uiState.selectedTabIndex,
                onClick = { onTabSelected(index) },
            )
        }
    }
}

/** A shelf leads to its whole catalog from here on. */
private const val ShelfLength = 18

@Composable
private fun PaginationLoadingFooter() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        LoadingAnimation(size = 36.dp, onPage = true)
    }
}

@Composable
private fun LoadingIndicator() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        PageLoading()
    }
}

@Composable
private fun ErrorMessage(error: String) {
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = error,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EmptyMessage() {
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(Res.string.collections_folder_empty_items),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
