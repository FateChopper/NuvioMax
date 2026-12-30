package com.nuvio.app.features.library

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.i18n.localizedByteUnit
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.withCustomPosterUrl
import com.nuvio.app.core.ui.DisintegratingContainer
import com.nuvio.app.core.ui.DisintegrationRequest
import com.nuvio.app.core.ui.IconButton
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioShelfItemSpacing
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.ScopedDisintegrationTracker
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.SkeletonBlock
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.rememberShelfState
import com.nuvio.app.core.ui.shimmer
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.core.ui.withVerticalBar
import com.nuvio.app.features.browse.BegunTitles
import com.nuvio.app.features.browse.BrowseCard
import com.nuvio.app.features.browse.BrowseHalvesFrom
import com.nuvio.app.features.browse.BrowsePreview
import com.nuvio.app.features.browse.BrowsePreviewActions
import com.nuvio.app.features.browse.PreviewPlace
import com.nuvio.app.features.browse.besideList
import com.nuvio.app.features.browse.browseGap
import com.nuvio.app.features.browse.columns
import com.nuvio.app.features.browse.relatedTitles
import com.nuvio.app.features.browse.rememberBegunTitles
import com.nuvio.app.features.browse.shelfWidth
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.libraryDownloadItems
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.home.components.HomeSkeletonRow
import com.nuvio.app.features.home.components.foldPosterGridColumns
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.search.titleKey
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinCard
import com.nuvio.app.features.themestore.skinProgress
import com.nuvio.app.features.tracking.TrackingRefreshIntent
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingActions
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.foldable.FoldEmptyPage
import com.nuvio.app.foldable.HingeStack
import com.nuvio.app.foldable.endBeforeVerticalHinge
import com.nuvio.app.foldable.glass.FoldPageArt
import com.nuvio.app.foldable.glass.foldHeaderBackground
import com.nuvio.app.foldable.glass.foldPanel
import com.nuvio.app.foldable.hinge.KeepRowInColumns
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.pressScale
import com.nuvio.app.foldable.rememberFoldGridState
import com.nuvio.app.foldable.rememberHingeAlignedRow
import com.nuvio.app.foldable.rememberHingeSpan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import nuvio.composeapp.generated.resources.fold_library_find
import org.jetbrains.compose.resources.stringResource

@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier,
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
    onPosterClick: ((LibraryItem) -> Unit)? = null,
    onPosterLongClick: ((LibraryItem, LibrarySection) -> Unit)? = null,
    onContinue: ((ContinueWatchingItem) -> Unit)? = null,
    onSectionViewAllClick: ((LibrarySection, LibrarySortOption) -> Unit)? = null,
    onCloudFilePlay: ((CloudLibraryItem, CloudLibraryFile) -> Unit)? = null,
    onConnectCloudClick: (() -> Unit)? = null,
    onCatalogClick: ((HomeCatalogSection) -> Unit)? = null,
    onPreviewClick: ((MetaPreview) -> Unit)? = null,
    onPreviewLongClick: ((MetaPreview) -> Unit)? = null,
    onDownloadsClick: (() -> Unit)? = null,
    onCalendarClick: (() -> Unit)? = null,
    onJournalClick: (() -> Unit)? = null,
    onPickTitleClick: (() -> Unit)? = null,
    onSearchClick: () -> Unit = {},
    disintegrationRequest: DisintegrationRequest<String>? = null,
    onOpenDownload: ((DownloadItem) -> Unit)? = null,
    onOpenDownloadDetails: ((DownloadItem) -> Unit)? = null,
    onOpenDownloadShow: ((String, String) -> Unit)? = null,
) {
    val uiState by remember {
        LibraryRepository.ensureLoaded()
        LibraryRepository.uiState
    }.collectAsStateWithLifecycle()
    val libraryPosterPattern by remember {
        CustomPosterUrlRepository.ensureLoaded()
        CustomPosterUrlRepository.pattern
    }.collectAsStateWithLifecycle()
    val libraryPosterScreens by CustomPosterUrlRepository.enabledScreens.collectAsStateWithLifecycle()
    val effectivePosterPattern = remember(libraryPosterPattern, libraryPosterScreens) {
        if (CustomPosterScreen.LIBRARY in libraryPosterScreens) libraryPosterPattern else ""
    }
    val cloudUiState by CloudLibraryRepository.uiState.collectAsStateWithLifecycle()
    val cloudSettings by remember {
        DebridSettingsRepository.ensureLoaded()
        DebridSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val displaySettings by remember {
        LibraryDisplaySettingsRepository.ensureLoaded()
        LibraryDisplaySettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val pages = LocalSkin.current.skin.pages
    val layout = displaySettings.layoutMode ?: pages.browse.layoutMode
    val card = pages.card
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    var observedOfflineState by remember { mutableStateOf(false) }
    val serversUiState by remember {
        ServerRepository.ensureLoaded()
        ServerRepository.uiState
    }.collectAsStateWithLifecycle()
    val hasServers = serversUiState.connections.any { it.enabled }
    var sourceModeName by rememberSaveable { mutableStateOf(LibraryViewMode.Saved.name) }
    val downloads = if (onOpenDownload != null && onOpenDownloadDetails != null && onOpenDownloadShow != null) {
        LibraryDownloadActions(onOpenDownload, onOpenDownloadDetails, onOpenDownloadShow)
    } else {
        null
    }
    val sourceMode = libraryViewMode(sourceModeName, hasServers, hasDownloads = downloads != null)
    var serverShelves by remember(serversUiState.revision) { mutableStateOf<List<LibraryServerShelf>?>(null) }
    var serverShelvesRequest by remember { mutableStateOf(0) }
    var selectedProviderId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTypeName by rememberSaveable { mutableStateOf<String?>(null) }
    var cloudSearchQuery by rememberSaveable { mutableStateOf("") }
    val selectedType = remember(selectedTypeName) {
        selectedTypeName?.let { runCatching { CloudLibraryItemType.valueOf(it) }.getOrNull() }
    }
    var selectedCloudItemKey by rememberSaveable { mutableStateOf<String?>(null) }
    var libraryGenre by rememberSaveable { mutableStateOf<String?>(null) }
    var libraryYear by rememberSaveable { mutableStateOf<String?>(null) }
    var libraryWatchedFilterName by rememberSaveable { mutableStateOf(LibraryWatchedFilter.ALL.name) }
    val libraryWatchedFilter = remember(libraryWatchedFilterName) {
        runCatching { LibraryWatchedFilter.valueOf(libraryWatchedFilterName) }.getOrDefault(LibraryWatchedFilter.ALL)
    }
    var shownKey by rememberSaveable { mutableStateOf<String?>(null) }
    val begun = rememberBegunTitles()
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberShelfState()
    // The tabletop header pane's scroll; hoisted so it outlives flat ↔ tabletop, which recomposes that pane.
    val topPaneListState = rememberShelfState()
    ScreenActivityEffect(listState) { screenActive ->
        if (!screenActive) listState.stopScroll()
    }
    val isRemoteSource = uiState.sourceMode != LibrarySourceMode.LOCAL
    val effectiveSortOption = effectiveLibrarySortOption(
        selected = displaySettings.sortOption,
        sourceMode = uiState.sourceMode,
    )
    val orderListKeys = if (sourceMode != LibraryViewMode.Saved) emptyList() else {
        if (layout == LibraryLayoutMode.SHELVES) uiState.sections.map { it.type }
        else listOfNotNull(uiState.sections.firstOrNull { it.type == displaySettings.selectedSectionKey }?.type
            ?: uiState.sections.firstOrNull()?.type)
    }
    val providerOrders = rememberLibraryProviderOrders(uiState.sourceMode, orderListKeys, effectiveSortOption)
    val visibleSortOption = if (providerOrders.failed) LibrarySortOption.DEFAULT else effectiveSortOption
    val sortedSections = remember(uiState.sections, displaySettings, layout, uiState.sourceMode, sourceMode, providerOrders) {
        if (sourceMode == LibraryViewMode.Saved && layout == LibraryLayoutMode.SHELVES) {
            sortLibrarySections(
                sections = uiState.sections,
                selected = visibleSortOption,
                sourceMode = uiState.sourceMode,
                providerOrders = providerOrders.ranks,
            )
        } else {
            emptyList()
        }
    }
    val verticalProjection = remember(
        uiState.sections,
        uiState.sourceMode,
        libraryGenre,
        libraryYear,
        libraryWatchedFilter,
        watchedUiState.watchedKeys,
        fullyWatchedSeriesKeys,
        displaySettings,
        layout,
        sourceMode,
        providerOrders,
    ) {
        if (sourceMode == LibraryViewMode.Saved && layout != LibraryLayoutMode.SHELVES) {
            buildLibraryVerticalProjection(
                sections = uiState.sections,
                sourceMode = uiState.sourceMode,
                selectedSectionKey = displaySettings.selectedSectionKey,
                selectedType = displaySettings.selectedType,
                sortOption = visibleSortOption,
                providerOrders = providerOrders.ranks,
                selectedGenre = libraryGenre,
                selectedYear = libraryYear,
                watchedFilter = libraryWatchedFilter,
                isWatched = { item ->
                    WatchingState.isPosterWatched(
                        watchedKeys = watchedUiState.watchedKeys,
                        item = item.toMetaPreview(),
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    )
                },
            )
        } else {
            LibraryVerticalProjection(
                availableSections = emptyList(),
                selectedSectionKey = null,
                availableTypes = emptyList(),
                selectedType = null,
                entries = emptyList(),
            )
        }
    }
    val retryLibraryLoad: () -> Unit = {
        NetworkStatusRepository.requestRefresh(force = true)
        coroutineScope.launch {
            LibraryRepository.pullFromServer(
                profileId = ProfileRepository.activeProfileId,
                refreshIntent = TrackingRefreshIntent.USER_INITIATED,
            )
        }
    }

    ScreenActivityEffect(networkStatusUiState.condition, isRemoteSource) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        when (networkStatusUiState.condition) {
            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> {
                observedOfflineState = true
            }

            NetworkCondition.Online -> {
                if (!observedOfflineState) return@ScreenActivityEffect
                observedOfflineState = false
                if (isRemoteSource) {
                    coroutineScope.launch {
                        LibraryRepository.pullFromServer(ProfileRepository.activeProfileId)
                    }
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    ScreenActivityEffect(scrollToTopRequests) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        scrollToTopRequests.collect {
            listState.animateScrollToItem(0)
        }
    }

    LaunchedEffect(sourceMode, serversUiState.revision, serverShelvesRequest) {
        if (sourceMode == LibraryViewMode.Servers) serverShelves = loadServerShelves()
    }

    ScreenActivityEffect(sourceMode, cloudSettings.cloudLibraryEnabled, cloudSettings.providerApiKeys) { screenActive ->
        if (screenActive && sourceMode == LibraryViewMode.Cloud) {
            CloudLibraryRepository.ensureLoaded()
            selectedCloudItemKey = null
        }
    }

    val disintegration = remember { LibraryDisintegrationHolder() }
    val librarySectionsDisplay = if (
        sourceMode == LibraryViewMode.Saved &&
        layout == LibraryLayoutMode.SHELVES &&
        uiState.isLoaded &&
        sortedSections.isNotEmpty()
    ) {
        disintegration.sync(
            sourceMode = uiState.sourceMode,
            sections = sortedSections,
            previewLimit = LIBRARY_SECTION_PREVIEW_LIMIT,
            request = disintegrationRequest,
        )
    } else {
        disintegration.reset()
        emptyList()
    }

    val page = rememberHingeSpan()
    BoxWithConstraints(modifier = modifier.fillMaxSize().then(page.sharedRowModifier)) {
        // Alpha's poster column count; our FoldGridState splits it per side when a vertical hinge crosses the grid.
        val gridState = rememberFoldGridState(maxWidth, fallbackColumns = foldPosterGridColumns(maxWidth))
        val titleColumns = if (layout == LibraryLayoutMode.GRID) card.columns(maxWidth, page) else 1
        val hinge = rememberHingeSpan()
        val gap = browseGap
        val downloadItems = if (sourceMode == LibraryViewMode.Downloads && downloads != null) {
            libraryDownloadItems(downloads.play, downloads.details, downloads.show)
        } else {
            null
        }
        val contentPadding = if (downloadItems != null) LibraryRowPadding else 0.dp
        val isTabletop = LocalFold.current != null
        val headerPadding = if (isTabletop) 0.dp else contentPadding
        if (downloadItems == null) FoldPageArt {
            val scrolled = (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
            val item = librarySectionsDisplay.getOrNull(scrolled)?.previewEntries?.firstOrNull()?.item
                ?: verticalProjection.entries.getOrNull(scrolled * titleColumns)?.item
                ?: uiState.items.firstOrNull()
            item?.let { it.banner ?: it.poster }
        }

        val filters = LibraryFilters(
            projection = verticalProjection,
            sortOptions = availableLibrarySortOptions(uiState.sourceMode),
            sortOption = effectiveSortOption,
            watched = libraryWatchedFilter,
            onSection = LibraryDisplaySettingsRepository::setSelectedSection,
            onType = LibraryDisplaySettingsRepository::setSelectedType,
            onGenre = { genre -> libraryGenre = genre },
            onYear = { year -> libraryYear = year },
            onWatched = { filter -> libraryWatchedFilterName = filter.name },
            onSort = LibraryDisplaySettingsRepository::setSortOption,
        )
        val hasTitles = sourceMode == LibraryViewMode.Saved && uiState.isLoaded && uiState.sections.isNotEmpty()
        val titles = remember(verticalProjection, effectivePosterPattern, watchedUiState.watchedKeys, fullyWatchedSeriesKeys) {
            verticalProjection.entries.map { entry ->
                val preview = entry.item.toMetaPreview().let {
                    if (effectivePosterPattern.isNotBlank()) it.withCustomPosterUrl(effectivePosterPattern) else it
                }
                LibraryTitle(
                    entry = entry,
                    preview = preview,
                    isWatched = WatchingState.isPosterWatched(watchedUiState.watchedKeys, preview, fullyWatchedSeriesKeys),
                )
            }
        }
        // On an open page the title that was tapped shows beside the list.
        val shown = if (hasTitles && layout == LibraryLayoutMode.LIST && maxWidth >= BrowseHalvesFrom) {
            titles.firstOrNull { it.preview.titleKey() == shownKey } ?: titles.firstOrNull()
        } else {
            null
        }
        val openTitle: (LibraryTitle) -> Unit = { onPosterClick?.invoke(it.entry.item) }
        val openMenu: ((LibraryTitle) -> Unit)? = onPosterLongClick?.let { open -> { title -> open(title.entry.item, title.entry.section) } }
        val header: @Composable () -> Unit = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .nuvioHorizontalScrollBleed(PaddingValues(horizontal = headerPadding).withVerticalBar()),
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .foldHeaderBackground(MaterialTheme.colorScheme.background)
                        .nuvioConsumePointerEvents(),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(LocalVerticalBarPadding.current),
                ) {
                    NuvioScreenHeader(
                        title = if (sourceMode != LibraryViewMode.Saved) {
                            stringResource(Res.string.library_title)
                        } else {
                            when (uiState.sourceMode) {
                                LibrarySourceMode.LOCAL -> stringResource(Res.string.library_title)
                                LibrarySourceMode.TRAKT -> stringResource(Res.string.library_trakt_title)
                                LibrarySourceMode.SIMKL -> stringResource(Res.string.library_simkl_title)
                                LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_title)
                            }
                        },
                        modifier = Modifier.padding(horizontal = 16.dp),
                        actions = {
                            if (hasTitles) {
                                LibraryViewButton(layout, displaySettings.layoutMode, LibraryDisplaySettingsRepository::setLayoutMode)
                                LibraryFilterButton(filters, layout)
                            }
                            LibraryMoreButton(
                                listOfNotNull(
                                    onCalendarClick?.let { stringResource(Res.string.calendar_title) to it },
                                    onJournalClick?.let { stringResource(Res.string.journal_title) to it },
                                    onPickTitleClick?.let { stringResource(Res.string.picker_open_from_library) to it },
                                    libraryListManagement()?.takeIf { sourceMode == LibraryViewMode.Saved }
                                        ?.let { stringResource(Res.string.library_create_list) to it },
                                ),
                            )
                        },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        Modifier.padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LibrarySourceSwitch(
                            selectedMode = sourceMode,
                            showServers = hasServers,
                            showDownloads = downloads != null,
                            onModeSelected = { mode ->
                                if (sourceMode != mode) {
                                    listState.requestScrollToItem(0)
                                    sourceModeName = mode.name
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (onDownloadsClick != null) LibraryDownloadsButton(onClick = onDownloadsClick)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }

        val hasControls = hasTitles && layout != LibraryLayoutMode.SHELVES
        val controlItems: LazyListScope.() -> Unit = {
            if (hasControls) {
                item(key = "library-saved-controls:${uiState.sourceMode}:$layout") {
                    LibrarySavedControls(filters, libraryContentTransitionModifier())
                }
            }
        }

        val contentItems: LazyListScope.() -> Unit = {
            if (downloadItems != null) {
                downloadItems()
            } else if (sourceMode == LibraryViewMode.Cloud) {
                cloudLibraryContent(
                    uiState = cloudUiState,
                    selectedProviderId = selectedProviderId,
                    selectedType = selectedType,
                    selectedCloudItemKey = selectedCloudItemKey,
                    searchQuery = cloudSearchQuery,
                    onSearchQueryChange = {
                        cloudSearchQuery = it
                        selectedCloudItemKey = null
                    },
                    onProviderSelected = {
                        selectedProviderId = it
                        selectedTypeName = null
                        selectedCloudItemKey = null
                    },
                    onTypeSelected = {
                        selectedTypeName = it?.name
                        selectedCloudItemKey = null
                    },
                    onItemSelected = { item ->
                        val playableFiles = item.playableFiles
                        when {
                            playableFiles.size == 1 -> onCloudFilePlay?.invoke(item, playableFiles.first())
                            playableFiles.size > 1 -> selectedCloudItemKey = item.stableKey
                        }
                    },
                    onFileSelected = { item, file -> onCloudFilePlay?.invoke(item, file) },
                    onBackToItems = { selectedCloudItemKey = null },
                    onRefresh = { CloudLibraryRepository.refresh() },
                    onConnectCloudClick = onConnectCloudClick,
                )
            } else if (sourceMode == LibraryViewMode.Servers) {
                serverLibraryContent(
                    shelves = serverShelves,
                    watchedKeys = watchedUiState.watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    onCatalogClick = onCatalogClick,
                    onPosterClick = onPreviewClick,
                    onPosterLongClick = onPreviewLongClick,
                    onRetry = { serverShelvesRequest++ },
                )
            } else {
                when {
                    !uiState.isLoaded || (uiState.isLoading && uiState.sections.isEmpty()) -> {
                        if (layout != LibraryLayoutMode.SHELVES) {
                            libraryVerticalSkeletonItems(gridState.columns, gridState)
                        } else {
                            movingItems(3, key = { "library_skeleton_$it" }) {
                                HomeSkeletonRow(
                                    horizontalPadding = 16.dp,
                                )
                            }
                        }
                    }

                    !uiState.errorMessage.isNullOrBlank() && uiState.sections.isEmpty() -> {
                        movingItem(key = "library_error") {
                            if (networkStatusUiState.isOfflineLike) {
                                NuvioNetworkOfflineCard(
                                    condition = networkStatusUiState.condition,
                                    modifier = Modifier.padding(horizontal = 16.dp).endBeforeVerticalHinge(),
                                    onRetry = retryLibraryLoad,
                                )
                            } else {
                                HomeEmptyStateCard(
                                    modifier = Modifier.padding(horizontal = 16.dp).endBeforeVerticalHinge(),
                                    title = when (uiState.sourceMode) {
                                        LibrarySourceMode.LOCAL -> stringResource(Res.string.library_load_failed)
                                        LibrarySourceMode.TRAKT -> stringResource(Res.string.library_trakt_load_failed)
                                        LibrarySourceMode.SIMKL -> stringResource(Res.string.library_simkl_load_failed)
                                        LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_load_failed)
                                    },
                                    message = uiState.errorMessage.orEmpty(),
                                    actionLabel = stringResource(Res.string.action_retry),
                                    onActionClick = retryLibraryLoad,
                                )
                            }
                        }
                    }

                    uiState.sections.isEmpty() -> {
                        movingItem(key = "library_empty") {
                            FoldEmptyPage(
                                icon = Icons.Rounded.BookmarkBorder,
                                title = when (uiState.sourceMode) {
                                    LibrarySourceMode.LOCAL -> stringResource(Res.string.library_empty_title)
                                    LibrarySourceMode.TRAKT -> stringResource(Res.string.library_trakt_empty_title)
                                    LibrarySourceMode.SIMKL -> stringResource(Res.string.library_simkl_empty_title)
                                    LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_empty_title)
                                },
                                message = when (uiState.sourceMode) {
                                    LibrarySourceMode.LOCAL -> stringResource(Res.string.library_empty_message)
                                    LibrarySourceMode.TRAKT -> stringResource(Res.string.library_trakt_empty_message)
                                    LibrarySourceMode.SIMKL -> stringResource(Res.string.library_simkl_empty_message)
                                    LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_empty_message)
                                },
                                actionLabel = stringResource(Res.string.fold_library_find),
                                onAction = onSearchClick,
                            )
                        }
                    }

                    else -> {
                        when (layout) {
                            LibraryLayoutMode.SHELVES -> librarySections(
                                card = card,
                                begun = begun,
                                displaySections = librarySectionsDisplay,
                                watchedKeys = watchedUiState.watchedKeys,
                                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                sortOption = effectiveSortOption,
                                posterPattern = effectivePosterPattern,
                                onPosterClick = onPosterClick,
                                onSectionViewAllClick = onSectionViewAllClick,
                                onPosterLongClick = onPosterLongClick,
                                onDisintegrated = disintegration::onExited,
                            )
                            LibraryLayoutMode.GRID -> libraryGrid(titles, begun, card, titleColumns, gap, hinge, openTitle, openMenu)
                            LibraryLayoutMode.LIST -> libraryList(
                                titles = titles,
                                begun = begun,
                                card = card,
                                shownKey = shown?.preview?.titleKey(),
                                hinge = hinge,
                                isHalf = shown != null && !isTabletop,
                                onClick = { title ->
                                    if (shown == null || shown === title) openTitle(title) else shownKey = title.preview.titleKey()
                                },
                                onMenu = openMenu,
                            )
                        }
                    }
                }
            }
        }

        // Column changes preserve the first poster within a source, never across unrelated sources.
        key(sourceMode) {
            KeepRowInColumns(
                state = listState,
                columns = if (hasControls && layout != LibraryLayoutMode.SHELVES) titleColumns else 1,
                header = if (isTabletop) 0 else if (hasControls && shown == null) 2 else 1,
            )
        }
        val preview: @Composable (PreviewPlace, Modifier) -> Unit = { place, previewModifier ->
            shown?.let { title ->
                BrowsePreview(
                    item = title.preview,
                    begun = begun[title.preview],
                    isWatched = title.isWatched,
                    related = remember(title.preview.titleKey(), titles) { relatedTitles(title.preview, titles.map { it.preview }) },
                    card = card,
                    actions = BrowsePreviewActions(
                        onOpen = { item -> titles.firstOrNull { it.preview.titleKey() == item.titleKey() }?.let(openTitle) },
                        onContinue = onContinue,
                        onWatched = { item -> coroutineScope.launch { WatchingActions.togglePosterWatched(item) } },
                        onMenu = openMenu?.let { open -> { item -> titles.firstOrNull { it.preview.titleKey() == item.titleKey() }?.let(open) } },
                    ),
                    modifier = previewModifier,
                    place = place,
                )
            }
        }
        if (isTabletop) {
            // Tabletop: the header, the filters and the preview above the hinge, the titles below it, each scrolling on its own.
            HingeStack(
                modifier = Modifier.fillMaxSize(),
                top = {
                    NuvioScreen(horizontalPadding = 0.dp, listState = topPaneListState) {
                        movingItem { header() }
                        controlItems()
                        if (shown != null) item(key = "library-preview") { preview(PreviewPlace.AboveHinge, Modifier.padding(horizontal = LibraryRowPadding, vertical = 8.dp)) }
                    }
                },
                bottom = {
                    NuvioScreen(horizontalPadding = contentPadding, topPadding = NuvioTokens.Space.s16, listState = listState) {
                        contentItems()
                    }
                },
            )
        } else {
            var headerHeight by remember { mutableIntStateOf(0) }
            NuvioScreen(
                modifier = Modifier.fillMaxSize(),
                horizontalPadding = contentPadding,
                listState = listState,
            ) {
                // The preview stays where it is, so the choice of a list stays above it.
                if (shown != null) {
                    stickyHeader {
                        Column(
                            Modifier.onSizeChanged { headerHeight = it.height }.foldHeaderBackground(MaterialTheme.colorScheme.background)) {
                            header()
                            LibrarySavedControls(filters, Modifier.padding(top = 8.dp))
                        }
                    }
                } else {
                    stickyHeader { header() }
                    controlItems()
                }
                contentItems()
            }
            preview(PreviewPlace.Beside, Modifier.besideList().padding(top = with(LocalDensity.current) { headerHeight.toDp() } + LibraryRowPadding))
        }
    }
}

private fun LazyListScope.cloudLibraryContent(
    uiState: CloudLibraryUiState,
    selectedProviderId: String?,
    selectedType: CloudLibraryItemType?,
    selectedCloudItemKey: String?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onProviderSelected: (String?) -> Unit,
    onTypeSelected: (CloudLibraryItemType?) -> Unit,
    onItemSelected: (CloudLibraryItem) -> Unit,
    onFileSelected: (CloudLibraryItem, CloudLibraryFile) -> Unit,
    onBackToItems: () -> Unit,
    onRefresh: () -> Unit,
    onConnectCloudClick: (() -> Unit)?,
) {
    when {
        !uiState.isLoaded -> {
            cloudLibrarySkeletonItems()
        }

        !uiState.isEnabled -> {
            movingItem(key = "cloud-library-off") {
                FoldEmptyPage(
                    icon = Icons.Rounded.Cloud,
                    title = stringResource(Res.string.cloud_library_disabled_title),
                    message = stringResource(Res.string.cloud_library_disabled_message),
                    actionLabel = stringResource(Res.string.cloud_library_disabled_action),
                    onAction = { onConnectCloudClick?.invoke() },
                )
            }
        }

        !uiState.hasConnectedProvider -> {
            movingItem(key = "cloud-library-connect") {
                FoldEmptyPage(
                    icon = Icons.Rounded.Cloud,
                    title = stringResource(Res.string.cloud_library_connect_title),
                    message = stringResource(Res.string.cloud_library_connect_message),
                    actionLabel = stringResource(Res.string.cloud_library_connect_action),
                    onAction = { onConnectCloudClick?.invoke() },
                )
            }
        }

        else -> {
            // Providers can return the same entry on overlapping pages. The file picker
            // and playback routes already identify one entry by this key.
            val providerItems = uiState.items
                .filter { selectedProviderId == null || it.providerId == selectedProviderId }
                .distinctBy { it.stableKey }
            val availableTypes = providerItems
                .map { item -> item.type }
                .distinct()
                .sortedBy { type -> type.ordinal }
            val effectiveSelectedType = selectedType?.takeIf { type -> type in availableTypes }
            val typeFilteredItems = if (effectiveSelectedType == null) providerItems else
                providerItems.filter { item -> item.type == effectiveSelectedType }
            // Local filter over the already-loaded library. Matches the item name or any of its
            // file names, since the useful identifier is often in the filename, not the title.
            val trimmedQuery = searchQuery.trim()
            val hasActiveFilter = selectedProviderId != null || effectiveSelectedType != null || trimmedQuery.isNotEmpty()
            val filteredItems = if (trimmedQuery.isEmpty()) {
                typeFilteredItems
            } else {
                typeFilteredItems.filter { item ->
                    item.name.contains(trimmedQuery, ignoreCase = true) ||
                        item.files.any { file -> file.name.contains(trimmedQuery, ignoreCase = true) }
                }
            }
            val selectedItem = selectedCloudItemKey?.let { key -> filteredItems.firstOrNull { it.stableKey == key } }

            if (selectedItem != null) {
                movingItem(key = "cloud-library-files:${selectedItem.stableKey}") {
                    CloudLibraryFilePicker(
                        item = selectedItem,
                        onBack = onBackToItems,
                        onFileSelected = { file -> onFileSelected(selectedItem, file) },
                    )
                }
            } else {
                movingItem(key = "cloud-library-toolbar") {
                    CloudLibraryToolbar(
                        uiState = uiState,
                        selectedProviderId = selectedProviderId,
                        selectedType = effectiveSelectedType,
                        availableTypes = availableTypes,
                        onProviderSelected = onProviderSelected,
                        onTypeSelected = onTypeSelected,
                        onRefresh = onRefresh,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }

                movingItem(key = "cloud-library-search") {
                    CloudLibrarySearchField(
                        query = searchQuery,
                        onQueryChange = onSearchQueryChange,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                val visibleProviderStates = uiState.providers.filter { providerState ->
                    selectedProviderId == null || providerState.providerId == selectedProviderId
                }
                val failedProviderStates = visibleProviderStates.filter { providerState ->
                    !providerState.errorMessage.isNullOrBlank() && providerState.items.isEmpty()
                }
                failedProviderStates.forEach { providerState ->
                    movingItem(key = "cloud-error-${providerState.providerId}") {
                        HomeEmptyStateCard(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            title = stringResource(Res.string.cloud_library_load_failed, providerState.providerName),
                            message = providerState.errorMessage.orEmpty(),
                            actionLabel = stringResource(Res.string.action_retry),
                            onActionClick = onRefresh,
                        )
                    }
                }

                if (uiState.isRefreshing && filteredItems.isEmpty()) {
                    cloudLibrarySkeletonItems()
                } else if (filteredItems.isEmpty() && failedProviderStates.isEmpty()) {
                    movingItem(key = "cloud-library-empty") {
                        FoldEmptyPage(
                            icon = Icons.Rounded.Cloud,
                            title = stringResource(
                                if (hasActiveFilter) {
                                    Res.string.cloud_library_no_matches_title
                                } else {
                                    Res.string.cloud_library_empty_title
                                },
                            ),
                            message = stringResource(
                                if (hasActiveFilter) {
                                    Res.string.cloud_library_no_matches_message
                                } else {
                                    Res.string.cloud_library_empty_message
                                },
                            ),
                            actionLabel = if (hasActiveFilter) null else stringResource(Res.string.action_retry),
                            onAction = onRefresh,
                        )
                    }
                } else {
                    movingItems(
                        items = filteredItems.withDuplicateSafeLazyKeys { item -> item.stableKey },
                        key = { it.lazyKey },
                    ) { (item) ->
                        CloudLibraryRow(
                            item = item,
                            onClick = { onItemSelected(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudLibrarySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        placeholder = { Text(stringResource(Res.string.cloud_library_search_label)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(Res.string.compose_search_clear),
                    )
                }
            }
        },
    )
}

private fun LazyListScope.cloudLibrarySkeletonItems() {
    movingItem(key = "cloud-library-skeleton-toolbar") {
        CloudLibrarySkeletonToolbar(
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
    movingItems(3, key = { "cloud-library-skeleton-$it" }) {
        CloudLibrarySkeletonRow()
    }
}

@Composable
private fun LibrarySourceSwitch(
    selectedMode: LibraryViewMode,
    showServers: Boolean,
    showDownloads: Boolean,
    onModeSelected: (LibraryViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LibraryChip(
            label = stringResource(Res.string.library_source_saved),
            selected = selectedMode == LibraryViewMode.Saved,
            onClick = { onModeSelected(LibraryViewMode.Saved) },
        )
        if (showDownloads) {
            LibraryChip(
                label = stringResource(Res.string.compose_settings_root_downloads_title),
                selected = selectedMode == LibraryViewMode.Downloads,
                onClick = { onModeSelected(LibraryViewMode.Downloads) },
            )
        }
        LibraryChip(
            label = stringResource(Res.string.library_source_cloud),
            selected = selectedMode == LibraryViewMode.Cloud,
            onClick = { onModeSelected(LibraryViewMode.Cloud) },
        )
        if (showServers) {
            LibraryChip(
                label = stringResource(Res.string.library_source_servers),
                selected = selectedMode == LibraryViewMode.Servers,
                onClick = { onModeSelected(LibraryViewMode.Servers) },
            )
        }
    }
}

@Composable
private fun CloudLibraryToolbar(
    uiState: CloudLibraryUiState,
    selectedProviderId: String?,
    selectedType: CloudLibraryItemType?,
    availableTypes: List<CloudLibraryItemType>,
    onProviderSelected: (String?) -> Unit,
    onTypeSelected: (CloudLibraryItemType?) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val providerOptions = buildList {
        add(NuvioDropdownOption(key = "", label = stringResource(Res.string.cloud_library_provider_all)))
        addAll(
            uiState.providers.map { provider ->
                NuvioDropdownOption(
                    key = provider.providerId,
                    label = provider.providerName,
                )
            },
        )
    }
    val typeOptions = buildList {
        add(NuvioDropdownOption(key = "", label = stringResource(Res.string.cloud_library_type_all)))
        addAll(
            availableTypes.map { type ->
                NuvioDropdownOption(
                    key = type.name,
                    label = cloudLibraryTypeLabel(type),
                )
            },
        )
    }
    val selectedProviderName = uiState.providers
        .firstOrNull { provider -> provider.providerId == selectedProviderId }
        ?.providerName
        ?: stringResource(Res.string.cloud_library_provider_all)
    val selectedTypeLabel = selectedType?.let { type -> cloudLibraryTypeLabel(type) }
        ?: stringResource(Res.string.cloud_library_type_all)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NuvioDropdownChip(
                    title = stringResource(Res.string.cloud_library_select_provider),
                    label = selectedProviderName,
                    selectedKey = selectedProviderId.orEmpty(),
                    options = providerOptions,
                    enabled = providerOptions.size > 1,
                    onSelected = { option ->
                        onProviderSelected(option.key.ifBlank { null })
                    },
                )
                NuvioDropdownChip(
                    title = stringResource(Res.string.cloud_library_select_type),
                    label = selectedTypeLabel,
                    selectedKey = selectedType?.name.orEmpty(),
                    options = typeOptions,
                    enabled = typeOptions.size > 1,
                    onSelected = { option ->
                        val type = option.key
                            .takeIf { it.isNotBlank() }
                            ?.let(CloudLibraryItemType::valueOf)
                        onTypeSelected(type)
                    },
                )
            }
            var addingLink by rememberSaveable { mutableStateOf(false) }
            IconButton(onClick = { addingLink = true }) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(Res.string.cloud_add),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (addingLink) CloudAddLinkDialog(onDismiss = { addingLink = false })
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(Res.string.cloud_library_refresh),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun LibraryChip(
    label: String,
    selected: Boolean,
    loading: Boolean = false,
    error: Boolean = false,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val container by animateColorAsState(
        if (selected) colorScheme.primaryContainer else colorScheme.surfaceContainerLow,
        FoldMotion.fade(),
    )
    Surface(
        modifier = Modifier
            .pressScale(press)
            .clip(RoundedCornerShape(24.dp))
            .selectable(selected, press, LocalIndication.current, role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
            .heightIn(min = 48.dp),
        shape = RoundedCornerShape(24.dp),
        color = container,
        border = if (selected) BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.45f)) else null,
    ) {
        Text(
            text = label,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .shimmer(loading),
            style = MaterialTheme.typography.labelLarge,
            color = when {
                error -> colorScheme.error
                selected -> colorScheme.onPrimaryContainer
                else -> colorScheme.onSurfaceVariant
            },
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CloudLibraryRow(
    item: CloudLibraryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playableCount = item.playableFiles.size
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable(enabled = playableCount > 0, onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = cloudLibrarySubtitle(item),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = cloudLibraryStatusLine(item),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (playableCount > 0) {
                    IconButton(onClick = onClick) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(Res.string.action_play),
                        )
                    }
                }
            }
            item.progressFraction?.takeIf { it in 0f..0.999f }?.let { progress ->
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CloudLibraryFilePicker(
    item: CloudLibraryItem,
    onBack: () -> Unit,
    onFileSelected: (CloudLibraryFile) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(modifier = Modifier.foldPanel(), onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(Res.string.action_back),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(Res.string.cloud_library_file_picker_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val files = item.playableFiles
            if (files.isEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.cloud_library_no_files_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(Res.string.cloud_library_no_files_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                files.forEach { file ->
                    CloudLibraryFileRow(
                        file = file,
                        onClick = { onFileSelected(file) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CloudLibraryFileRow(
    file: CloudLibraryFile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.58f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp),
                    imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    modifier = Modifier.weight(1f),
                    text = file.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = file.sizeBytes?.let { size -> formatCloudBytes(size) }.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(Res.string.cloud_library_play_file),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun cloudLibrarySubtitle(item: CloudLibraryItem): String {
    val fileLine = when (val playableCount = item.playableFiles.size) {
        0 -> stringResource(Res.string.cloud_library_no_playable_files)
        1 -> item.playableFiles.first().name
        else -> stringResource(Res.string.cloud_library_playable_file_count, playableCount)
    }
    return listOf(item.providerName, cloudLibraryTypeLabel(item.type), fileLine).joinToString(" • ")
}

@Composable
private fun cloudLibraryStatusLine(item: CloudLibraryItem): String {
    val fallback = if (item.playableFiles.isEmpty()) {
        stringResource(Res.string.cloud_library_no_playable_files)
    } else {
        stringResource(Res.string.cloud_library_status_ready)
    }
    return listOfNotNull(
        item.status?.toDisplayStatus(),
        item.sizeBytes?.let(::formatCloudBytes),
        item.progressFraction?.let { "${(it * 100f).toInt()}%" },
    ).joinToString(" • ").ifBlank { fallback }
}

@Composable
private fun cloudLibraryTypeLabel(type: CloudLibraryItemType): String =
    when (type) {
        CloudLibraryItemType.Torrent -> stringResource(Res.string.cloud_library_type_torrents)
        CloudLibraryItemType.Usenet -> stringResource(Res.string.cloud_library_type_usenet)
        CloudLibraryItemType.WebDownload -> stringResource(Res.string.cloud_library_type_web)
        CloudLibraryItemType.File -> stringResource(Res.string.cloud_library_type_files)
    }

private fun formatCloudBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 ${localizedByteUnit("B")}"
    val kib = 1024.0
    val mib = kib * 1024.0
    val gib = mib * 1024.0
    val value = bytes.toDouble()
    return when {
        value >= gib -> "${((value / gib) * 10.0).toInt() / 10.0} ${localizedByteUnit("GB")}"
        value >= mib -> "${((value / mib) * 10.0).toInt() / 10.0} ${localizedByteUnit("MB")}"
        value >= kib -> "${((value / kib) * 10.0).toInt() / 10.0} ${localizedByteUnit("KB")}"
        else -> "$bytes ${localizedByteUnit("B")}"
    }
}

private fun String.toDisplayStatus(): String =
    replace('_', ' ')
        .lowercase()
        .replaceFirstChar { it.titlecase() }

@Composable
private fun CloudLibrarySkeletonToolbar(
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SkeletonBlock(width = 112.dp, height = 36.dp, cornerRadius = 12.dp)
            SkeletonBlock(width = 92.dp, height = 36.dp, cornerRadius = 12.dp)
        }
    }
}

@Composable
private fun CloudLibrarySkeletonRow(
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SkeletonBlock(
                        modifier = Modifier.fillMaxWidth(0.74f),
                        height = 18.dp,
                        cornerRadius = 6.dp,
                    )
                    SkeletonBlock(
                        modifier = Modifier.fillMaxWidth(0.9f),
                        height = 14.dp,
                        cornerRadius = 6.dp,
                    )
                    SkeletonBlock(
                        modifier = Modifier.fillMaxWidth(0.52f),
                        height = 12.dp,
                        cornerRadius = 6.dp,
                    )
                }
                SkeletonBlock(width = 48.dp, height = 48.dp, cornerRadius = 24.dp)
            }
        }
    }
}

private class LibraryDownloadActions(
    val play: (DownloadItem) -> Unit,
    val details: (DownloadItem) -> Unit,
    val show: (String, String) -> Unit,
)

internal enum class LibraryViewMode {
    Saved,
    Downloads,
    Cloud,
    Servers,
}

internal fun libraryViewMode(savedName: String, hasServers: Boolean, hasDownloads: Boolean): LibraryViewMode =
    when (val mode = LibraryViewMode.entries.firstOrNull { it.name == savedName }) {
        LibraryViewMode.Servers -> if (hasServers) mode else LibraryViewMode.Saved
        LibraryViewMode.Downloads -> if (hasDownloads) mode else LibraryViewMode.Saved
        else -> mode ?: LibraryViewMode.Saved
    }

private fun LazyListScope.librarySections(
    card: SkinCard,
    begun: BegunTitles,
    displaySections: List<LibraryDisplaySection>,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    sortOption: LibrarySortOption,
    posterPattern: String,
    onPosterClick: ((LibraryItem) -> Unit)?,
    onSectionViewAllClick: ((LibrarySection, LibrarySortOption) -> Unit)?,
    onPosterLongClick: ((LibraryItem, LibrarySection) -> Unit)?,
    onDisintegrated: (String) -> Unit,
) {
    items(
        items = displaySections.withDuplicateSafeLazyKeys { "library-horizontal:${it.type}" },
        key = { it.lazyKey },
    ) { entry ->
        val section = entry.value
        val rowState = rememberLazyListState()
        val cardWidth = card.shelfWidth(rememberPosterCardStyleUiState().widthDp)
        val hingeRow = rememberHingeAlignedRow(
            state = rowState,
            baseCardWidth = cardWidth,
            baseSpacing = NuvioShelfItemSpacing,
            contentPadding = LibraryRowPadding,
        )
        NuvioShelfSection(
            title = localizedLibrarySectionTitle(section.type, section.displayTitle),
            entries = section.previewEntries,
            modifier = libraryContentTransitionModifier(),
            headerHorizontalPadding = LibraryRowPadding,
            rowContentPadding = hingeRow?.contentPaddingFor(section.previewEntries.size)
                ?: PaddingValues(horizontal = LibraryRowPadding),
            rowModifier = hingeRow?.rowModifier ?: Modifier,
            itemSpacing = hingeRow?.spacing ?: NuvioShelfItemSpacing,
            onViewAllClick = section.source
                ?.takeIf { it.items.size > LIBRARY_SECTION_PREVIEW_LIMIT }
                ?.let { source -> onSectionViewAllClick?.let { { it(source, sortOption) } } },
            key = { entry -> entry.globalKey },
            animatePlacement = true,
            state = rowState,
            flingBehavior = hingeRow?.flingBehavior,
        ) { entry ->
            val item = entry.item
            val posterItem = remember(item, posterPattern) {
                item.toMetaPreview().let {
                    if (posterPattern.isNotBlank()) it.withCustomPosterUrl(posterPattern) else it
                }
            }
            val entrySource = entry.section
            DisintegratingContainer(
                disintegrating = entry.exiting,
                onDisintegrated = { onDisintegrated(entry.globalKey) },
            ) {
                BrowseCard(
                    item = posterItem,
                    card = card,
                    modifier = (hingeRow?.cardModifier ?: Modifier).width(cardWidth),
                    progress = begun[posterItem]?.skinProgress(),
                    isInLibrary = false,
                    isWatched = WatchingState.isPosterWatched(
                        watchedKeys = watchedKeys,
                        item = posterItem,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    ),
                    onClick = if (entry.exiting) null else onPosterClick?.let { { it(item) } },
                    onLongClick = if (entry.exiting || entrySource == null) {
                        null
                    } else {
                        onPosterLongClick?.let { { it(item, entrySource) } }
                    },
                )
            }
        }
    }
}

private const val LIBRARY_SECTION_PREVIEW_LIMIT = 18
private val LibraryRowPadding = 16.dp

private data class LibraryDisplayEntry(
    val globalKey: String,
    val item: LibraryItem,
    val section: LibrarySection?,
    val exiting: Boolean,
)

private data class LibraryDisplaySection(
    val source: LibrarySection?,
    val type: String,
    val displayTitle: String,
    val previewEntries: List<LibraryDisplayEntry>,
)

private class LibraryExitingEntry(
    val item: LibraryItem,
    val sectionType: String,
    val sectionTitle: String,
    val index: Int,
)

private class LibraryDisintegrationHolder {
    private val tracker = ScopedDisintegrationTracker<LibrarySourceMode, String, LibraryExitingEntry> { entry ->
        librarySectionItemKey(entry.sectionType, entry.item)
    }

    fun onExited(globalKey: String) {
        tracker.onDisintegrated(globalKey)
    }

    fun reset() {
        tracker.reset()
    }

    fun sync(
        sourceMode: LibrarySourceMode,
        sections: List<LibrarySection>,
        previewLimit: Int,
        request: DisintegrationRequest<String>?,
    ): List<LibraryDisplaySection> {
        val current = ArrayList<LibraryExitingEntry>()
        sections.forEach { section ->
            section.items.take(previewLimit).forEachIndexed { index, item ->
                current += LibraryExitingEntry(item, section.type, section.displayTitle, index)
            }
        }
        val exitingBySection = tracker.sync(sourceMode, current, request)
            .asSequence()
            .filter { entry -> entry.exiting }
            .map { entry -> entry.item }
            .groupBy { entry -> entry.sectionType }
        val seenTypes = HashSet<String>(sections.size)
        val result = ArrayList<LibraryDisplaySection>(sections.size + 1)

        for (section in sections) {
            seenTypes += section.type
            val entries = ArrayList<LibraryDisplayEntry>(previewLimit + 1)
            section.items.take(previewLimit).forEach { item ->
                entries += LibraryDisplayEntry(
                    globalKey = librarySectionItemKey(section.type, item),
                    item = item,
                    section = section,
                    exiting = false,
                )
            }
            exitingBySection[section.type]?.sortedBy { it.index }?.forEach { ex ->
                val key = librarySectionItemKey(section.type, ex.item)
                if (entries.none { it.globalKey == key }) {
                    entries.add(
                        ex.index.coerceIn(0, entries.size),
                        LibraryDisplayEntry(key, ex.item, section, exiting = true),
                    )
                }
            }
            result += LibraryDisplaySection(section, section.type, section.displayTitle, entries)
        }

        for ((type, list) in exitingBySection) {
            if (type in seenTypes) continue
            val sorted = list.sortedBy { it.index }
            val entries = sorted.map { ex ->
                LibraryDisplayEntry(librarySectionItemKey(type, ex.item), ex.item, section = null, exiting = true)
            }
            result += LibraryDisplaySection(null, type, sorted.first().sectionTitle, entries)
        }

        return result
    }
}
