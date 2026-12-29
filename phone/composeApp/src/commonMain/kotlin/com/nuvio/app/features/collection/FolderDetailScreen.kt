package com.nuvio.app.features.collection

import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.foldable.motion.movingItems
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalWindowInfo
import com.nuvio.app.features.player.LoadingAnimation
import com.nuvio.app.features.player.PageLoading
import com.nuvio.app.foldable.rememberFoldGridCells
import com.nuvio.app.core.ui.rememberPosterGridState
import com.nuvio.app.foldable.glass.foldScreenBackground
import com.nuvio.app.foldable.glass.FoldPageArt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material3.Icon
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioPosterCard
import com.nuvio.app.core.ui.NuvioPosterShape
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LocalLibraryMembershipLookup
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.home.canOpenCatalog
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.home.components.HomeCatalogRowSection
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import com.nuvio.app.features.collection.builtin.CollectionNeedsSource
import com.nuvio.app.features.collection.builtin.builtInPicture
import com.nuvio.app.features.collection.builtin.pictureUrl
import com.nuvio.app.features.collection.builtin.showsTrends
import com.nuvio.app.foldable.endBeforeVerticalHinge
import com.nuvio.app.foldable.glass.foldPanel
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

        when (uiState.viewMode) {
            FolderViewMode.TABBED_GRID -> TabbedGridContent(
                uiState = uiState,
                watchedKeys = watchedUiState.watchedKeys,
                modifier = Modifier.weight(1f).then(contentModifier),
                onTabSelected = { FolderDetailRepository.selectTab(it) },
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
            )
            FolderViewMode.ROWS -> RowsContent(
                uiState = uiState,
                watchedKeys = watchedUiState.watchedKeys,
                modifier = Modifier.weight(1f).then(contentModifier),
                onCatalogClick = onCatalogClick,
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
            )
            FolderViewMode.FOLLOW_LAYOUT -> RowsContent(
                uiState = uiState,
                watchedKeys = watchedUiState.watchedKeys,
                modifier = Modifier.weight(1f).then(contentModifier),
                onCatalogClick = onCatalogClick,
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
            )
        }
    }
}

@Composable
private fun TabbedGridContent(
    uiState: FolderDetailUiState,
    watchedKeys: Set<String>,
    modifier: Modifier = Modifier,
    onTabSelected: (Int) -> Unit,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
) {
    val gridState = rememberPosterGridState()

    LaunchedEffect(gridState, uiState.selectedTabIndex, uiState.selectedTabCanLoadMore, uiState.selectedTabIsLoadingMore) {
        snapshotFlow { gridState.layoutInfo }
            .map { layoutInfo ->
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible >= layoutInfo.totalItemsCount - 6
            }
            .distinctUntilChanged()
            .filter { it && uiState.selectedTabCanLoadMore && !uiState.selectedTabIsLoadingMore }
            .collect {
                FolderDetailRepository.loadMoreSelectedTab()
            }
    }

    Column(modifier = modifier.fillMaxSize()) {
        FolderTabs(uiState, onTabSelected)

        Spacer(modifier = Modifier.height(8.dp))

        val selectedTab = uiState.tabs.getOrNull(uiState.selectedTabIndex)
        if (selectedTab == null) return

        // Only the width counts: the height changes at every frame while the cover folds away.
        val density = LocalDensity.current
        val windowWidth = LocalWindowInfo.current.containerDpSize.width
        var width by remember(density) { mutableStateOf(windowWidth) }
        Box(Modifier.fillMaxSize().onSizeChanged { width = with(density) { it.width.toDp() } }) {
            val columns = folderDetailGridColumnsForWidth(width)

            FolderTitles(uiState, selectedTab, columns, gridState, watchedKeys, onPosterClick, onPosterLongClick)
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

@Composable
private fun FolderTitles(
    uiState: FolderDetailUiState,
    selectedTab: FolderTab,
    columns: Int,
    gridState: LazyGridState,
    watchedKeys: Set<String>,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
) {
    when {
        selectedTab.isLoading && selectedTab.items.isEmpty() -> LoadingIndicator()
        selectedTab.error != null && selectedTab.items.isEmpty() -> ErrorMessage(selectedTab.error)
        selectedTab.items.isEmpty() -> EmptyMessage()
        else -> {
            val cells = rememberFoldGridCells(columns, padding = 16.dp)
            LazyVerticalGrid(
                columns = cells,
                state = gridState,
                modifier = Modifier.fillMaxSize().then(cells.modifier),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = nuvioSafeBottomPadding(18.dp),
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                movingItems(
                    items = selectedTab.items.withDuplicateSafeLazyKeys { item -> item.stableKey() },
                    key = { item -> item.lazyKey },
                ) { keyedItem ->
                    val item = keyedItem.value
                    NuvioPosterCard(
                        title = item.name,
                        imageUrl = item.poster,
                        fallbackImageUrl = item.rawPosterUrl,
                        shape = NuvioPosterShape.Poster,
                        detailLine = item.releaseInfo,
                        isWatched = WatchingState.isPosterWatched(
                            watchedKeys = watchedKeys,
                            item = item,
                        ),
                        isInLibrary = LocalLibraryMembershipLookup.current.contains(item.id, item.type),
                        onClick = { onPosterClick(item) },
                        onLongClick = onPosterLongClick?.let { { it(item) } },
                    )
                }

                if (uiState.selectedTabIsLoadingMore) {
                    movingItem(span = { GridItemSpan(maxLineSpan) }) {
                        PaginationLoadingFooter()
                    }
                }
            }
        }
    }
}

@Composable
private fun RowsContent(
    uiState: FolderDetailUiState,
    watchedKeys: Set<String>,
    modifier: Modifier = Modifier,
    onCatalogClick: (HomeCatalogSection) -> Unit,
    onPosterClick: (MetaPreview) -> Unit,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
) {
    val sections = FolderDetailRepository.getCatalogSectionsForRows()

    if (uiState.isLoading && sections.isEmpty()) {
        LoadingIndicator()
        return
    }

    if (sections.isEmpty() && !uiState.isLoading) {
        EmptyMessage()
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            bottom = nuvioSafeBottomPadding(18.dp),
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        movingItems(
            items = sections.withDuplicateSafeLazyKeys { it.key },
            key = { it.lazyKey },
        ) { keyedSection ->
            val section = keyedSection.value
            HomeCatalogRowSection(
                section = section,
                entries = section.items.take(18),
                onViewAllClick = if (section.canOpenCatalog(18)) {
                    { onCatalogClick(section) }
                } else {
                    null
                },
                watchedKeys = watchedKeys,
                onPosterClick = { onPosterClick(it) },
                onPosterLongClick = onPosterLongClick,
            )
        }
    }
}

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

private fun folderDetailGridColumnsForWidth(screenWidth: Dp): Int =
    when {
        screenWidth >= 1400.dp -> 7
        screenWidth >= 1200.dp -> 6
        screenWidth >= 1000.dp -> 5
        screenWidth >= 840.dp -> 4
        else -> 3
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

private fun PosterShape.toNuvioPosterShape(): NuvioPosterShape =
    when (this) {
        PosterShape.Poster -> NuvioPosterShape.Poster
        PosterShape.Square -> NuvioPosterShape.Square
        PosterShape.Landscape -> NuvioPosterShape.Landscape
    }
