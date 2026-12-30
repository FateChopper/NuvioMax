package com.nuvio.app.features.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.IconButton
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.firstEnabledManifestError
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import com.nuvio.app.features.aisearch.AiSearchDialog
import com.nuvio.app.features.aisearch.AiSearchRepository
import com.nuvio.app.features.aisearch.AiSearchSetup
import com.nuvio.app.features.aisearch.AiSearchUiState
import com.nuvio.app.features.aisearch.TitlePool
import com.nuvio.app.features.browse.BrowseHalvesFrom
import com.nuvio.app.features.browse.BrowseHit
import com.nuvio.app.features.browse.BrowseHitPreview
import com.nuvio.app.features.browse.BrowseHits
import com.nuvio.app.features.browse.BrowsePreviewActions
import com.nuvio.app.features.browse.BrowseSide
import com.nuvio.app.features.browse.BrowseTiles
import com.nuvio.app.features.browse.besideList
import com.nuvio.app.features.browse.browseHits
import com.nuvio.app.features.browse.columns
import com.nuvio.app.features.browse.rememberBegunTitles
import com.nuvio.app.features.browse.rememberBrowseLook
import com.nuvio.app.features.browse.sideOfFold
import com.nuvio.app.features.browse.type
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.builtin.FoundFolder
import com.nuvio.app.features.collection.builtin.LocalCollectionLinks
import com.nuvio.app.features.collection.builtin.foldersNamed
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.buildAddonCatalogRefreshSignature
import com.nuvio.app.features.home.components.foldPosterGridColumns
import com.nuvio.app.features.player.LoadingAnimation
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.cinematic
import com.nuvio.app.features.themestore.SkinBrowse
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingActions
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.foldable.FoldEmptyPage
import com.nuvio.app.foldable.HingeStack
import com.nuvio.app.foldable.endBeforeVerticalHinge
import com.nuvio.app.foldable.glass.FoldPageArt
import com.nuvio.app.foldable.glass.foldHeaderBackground
import com.nuvio.app.foldable.hinge.KeepRowInColumns
import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.foldable.motion.sinks
import com.nuvio.app.foldable.rememberFoldGridState
import com.nuvio.app.foldable.rememberHingeSpan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun SearchScreen(
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    onContinue: ((ContinueWatchingItem) -> Unit)? = null,
    searchFocusRequestCount: Int = 0,
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
) {
    val focusRequester = remember { FocusRequester() }
    // The tabletop header pane's scroll; hoisted so it outlives flat ↔ tabletop, which recomposes that pane.
    val topPaneListState = rememberLazyListState()
    var isSearchFocused by remember { mutableStateOf(false) }

    ScreenActivityEffect(listState) { screenActive ->
        if (!screenActive) {
            isSearchFocused = false
            listState.stopScroll()
        }
    }

    ScreenActivityEffect(searchFocusRequestCount) { screenActive ->
        if (screenActive && searchFocusRequestCount > 0) {
            focusRequester.requestFocus()
        }
    }

    LaunchedEffect(Unit) {
        AddonRepository.initialize()
        WatchedRepository.ensureLoaded()
        SearchHistoryRepository.ensureLoaded()
    }

    val addonsUiState by AddonRepository.uiState.collectAsStateWithLifecycle()
    val uiState by SearchRepository.uiState.collectAsStateWithLifecycle()
    val discoverUiState by SearchRepository.discoverUiState.collectAsStateWithLifecycle()
    val homeCatalogSettingsUiState by remember {
        HomeCatalogSettingsRepository.snapshot()
        HomeCatalogSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val recentSearches by SearchHistoryRepository.uiState.collectAsStateWithLifecycle()
    val watchedUiState by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filters by remember { mutableStateOf(SearchFilters()) }
    var aiDialogOpen by rememberSaveable { mutableStateOf(false) }
    val aiUiState by AiSearchRepository.uiState.collectAsStateWithLifecycle()
    val aiSetup by AiSearchRepository.setup.collectAsStateWithLifecycle()
    val collections by CollectionRepository.collections.collectAsStateWithLifecycle()
    val collectionLinks = LocalCollectionLinks.current
    var lastRequestedQuery by rememberSaveable { mutableStateOf<String?>(null) }
    var observedOfflineState by remember { mutableStateOf(false) }
    val showDiscover = query.isBlank()
    val pages = LocalSkin.current.skin.pages
    // One catalog alone goes on and on, which a shelf can't.
    val isShelfOpen = showDiscover && discoverUiState.selectedCatalog != null && pages.browse == SkinBrowse.Shelves
    val browse = if (isShelfOpen) SkinBrowse.Grid else pages.browse
    PlatformBackHandler(enabled = isShelfOpen && LocalScreenActive.current) { SearchRepository.selectDiscoverCatalog(null) }
    val card = pages.card
    val begun = rememberBegunTitles()
    var shownKey by rememberSaveable { mutableStateOf<String?>(null) }
    // A shelf doesn't grow at its end, so more is only worth asking for while there are catalogs without one.
    val wantsMore = discoverUiState.canLoadMore && (browse != SkinBrowse.Shelves || discoverUiState.hasUnaskedCatalogs)

    ScreenActivityEffect(scrollToTopRequests) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        scrollToTopRequests.collect {
            listState.animateScrollToItem(0)
        }
    }

    val addonRefreshKey = remember(addonsUiState.addons) {
        buildAddonCatalogRefreshSignature(addonsUiState.addons)
    }
    val addonManifestsLoading = addonsUiState.addons.hasPendingEnabledManifests()

    ScreenActivityEffect(addonRefreshKey, homeCatalogSettingsUiState.hideUnreleasedContent) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        SearchRepository.refreshDiscover(addonsUiState.addons)
    }

    ScreenActivityEffect(query, addonRefreshKey, homeCatalogSettingsUiState.hideUnreleasedContent) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) {
            lastRequestedQuery = null
            filters = SearchFilters()
            SearchRepository.clear()
            AiSearchRepository.clear()
        } else {
            delay(350)
            lastRequestedQuery = normalizedQuery
            SearchRepository.search(
                query = normalizedQuery,
                addons = addonsUiState.addons,
            )
            AiSearchRepository.search(normalizedQuery, addonsUiState.addons)
        }
    }

    ScreenActivityEffect(Unit) { screenActive ->
        if (screenActive) AiSearchRepository.checkSetup()
    }
    // What was searched while the large model was on its way is asked again once it is here.
    var setupBefore by remember { mutableStateOf(aiSetup) }
    LaunchedEffect(aiSetup) {
        if (setupBefore is AiSearchSetup.Downloading && aiSetup == AiSearchSetup.Ready && query.isNotBlank()) {
            AiSearchRepository.search(query, addonsUiState.addons, again = true)
        }
        setupBefore = aiSetup
    }

    ScreenActivityEffect(listState, showDiscover, wantsMore, discoverUiState.isLoading) { screenActive ->
        if (!screenActive || !showDiscover) return@ScreenActivityEffect

        snapshotFlow {
                val layoutInfo = listState.layoutInfo
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible >= layoutInfo.totalItemsCount - 4
            }
            .filter { it && wantsMore && !discoverUiState.isLoading }
            .collect {
                SearchRepository.loadMoreDiscover()
            }
    }

    ScreenActivityEffect(query, lastRequestedQuery, uiState.isLoading, uiState.sections, aiUiState.titles) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) return@ScreenActivityEffect
        if (lastRequestedQuery != normalizedQuery) return@ScreenActivityEffect
        if (uiState.isLoading || (uiState.sections.isEmpty() && aiUiState.titles.isEmpty())) return@ScreenActivityEffect
        SearchHistoryRepository.recordSearch(normalizedQuery)
    }

    ScreenActivityEffect(networkStatusUiState.condition, query, addonRefreshKey) { screenActive ->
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

                val normalizedQuery = query.trim()
                if (normalizedQuery.isBlank()) {
                    SearchRepository.refreshDiscover(
                        addons = addonsUiState.addons,
                        forceRefresh = true,
                    )
                } else {
                    SearchRepository.search(
                        query = normalizedQuery,
                        addons = addonsUiState.addons,
                        forceRefresh = true,
                    )
                    AiSearchRepository.search(normalizedQuery, addonsUiState.addons, again = true)
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    val page = rememberHingeSpan()
    BoxWithConstraints(
        modifier = modifier.fillMaxSize().then(page.sharedRowModifier),
    ) {
        // Alpha's poster column count; our FoldGridState splits it per side when a vertical hinge crosses the grid.
        val gridState = rememberFoldGridState(maxWidth, fallbackColumns = foldPosterGridColumns(maxWidth, rememberPosterCardStyleUiState().copy(hideLabelsEnabled = true)))
        val columns = if (browse == SkinBrowse.Grid) card.columns(maxWidth, page) else 1
        val isOpen = maxWidth >= BrowseHalvesFrom
        val searched = query.trim()
        val titles = remember(searched, uiState.sections, aiUiState) {
            val ai = aiUiState.takeIf { it.request == searched } ?: AiSearchUiState()
            mixTitles(searched, uiState.sections.map { it.items }, ai.titles, ai.alike)
        }
        val folders by produceState(emptyList<FoundFolder>(), searched, collections) {
            value = if (searched.isEmpty()) emptyList() else withContext(Dispatchers.Default) { collections.foldersNamed(searched) }
        }
        val lookedUpGenres = rememberGenres(titles, wanted = filters.genre != null)
        // The hits so far, with what they answer.
        val placed = remember { arrayOf<Pair<Any, List<BrowseHit>>?>(null) }
        val hits = remember(titles, folders, filters, lookedUpGenres) {
            val shown = titles.narrowed(filters) { item -> item.genres.ifEmpty { lookedUpGenres[item.titleKey()] ?: TitlePool.genresOf(item) } }
            val onlyFolders = filters.type == COLLECTION_TYPE
            val new = withFolders(if (onlyFolders) emptyList() else shown, folders.takeIf { filters.showsCollections() }.orEmpty())
            val question = searched to filters
            val before = placed[0]?.takeIf { it.first == question && listState.firstVisibleItemIndex > 0 }?.second
            // What arrives late goes to the end once the user has scrolled, so that nothing moves away under a finger.
            (if (before == null) new else new.keepingPlaces(before)).also { placed[0] = question to it }
        }
        FoldPageArt {
            val row = (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
            val items = if (showDiscover) discoverUiState.items else titles
            (items.getOrNull(row * columns) ?: items.firstOrNull())?.poster
        }
        val focusManager = LocalFocusManager.current
        val searchScope = rememberCoroutineScope()
        fun showFirstResult() {
            if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                searchScope.launch { listState.scrollToItem(0) }
            }
        }
        fun useHistory(value: String) {
            query = value
            focusManager.clearFocus()
            showFirstResult()
        }
        val completions = remember(isSearchFocused, query, recentSearches) {
            if (isSearchFocused) foldCompletions(query.trim(), recentSearches) else emptyList()
        }
        // Reserve room for the separate 48 dp remove target in each cell.
        val pairHistory = maxWidth >= 640.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val tabletop = LocalFold.current != null
        // Moving the header detaches its focus target, which drops focus: take it back if the user was typing.
        val typing = isSearchFocused
        LaunchedEffect(tabletop) {
            if (typing) {
                withFrameNanos {}
                focusRequester.requestFocus()
            }
        }
        val header = remember {
            // Moved, not recreated, between the flat and tabletop layouts, so the field keeps its state.
            movableContentOf {
                SearchHeader(
                    query = query,
                    onQueryChange = {
                        query = it
                        showFirstResult()
                    },
                    isThinking = aiUiState.isLoading,
                    hasFullAi = aiSetup == AiSearchSetup.Ready,
                    onAiClick = { aiDialogOpen = true },
                    onSearch = {
                        AiSearchRepository.submit()
                        focusManager.clearFocus()
                    },
                    focusRequester = focusRequester,
                    onFocusChanged = { isSearchFocused = it },
                )
            }
        }

        // The lists get one fixed answer per composition: a new one landing mid-measure would change their item count.
        val discover = discoverUiState
        val shownFilters = filters
        val matchesShown = !showDiscover && completions.isNotEmpty()
        val filtersShown = showDiscover || titles.isNotEmpty() || folders.isNotEmpty()
        val years = remember(titles) { yearsIn(titles, CurrentDateProvider.todayIsoDate().take(4).toInt()) }
        val types = remember(titles, folders) {
            titles.map { it.type }.distinct().sortedBy { it.typeSortKey() } + if (folders.isEmpty()) emptyList() else listOf(COLLECTION_TYPE)
        }
        val genres = remember(titles, lookedUpGenres, discoverUiState.genreOptions) {
            // Search results often come without genres, so the ones that the sources know are offered too.
            val known = genresIn(titles.map { it.genres.ifEmpty { lookedUpGenres[it.titleKey()] ?: TitlePool.genresOf(it) } })
            (known + genresIn(listOf(discoverUiState.genreOptions))).distinctBy { it.plainGenre() }
        }
        val tiles = remember(watchedUiState.watchedKeys, fullyWatchedSeriesKeys, begun, onPosterClick, onPosterLongClick, collectionLinks) {
            BrowseTiles(
                watchedKeys = watchedUiState.watchedKeys,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                begun = begun,
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
                onFolderClick = collectionLinks?.open,
            )
        }
        // On an open page the title that was tapped shows beside the list. Elsewhere the one that the words name stands first, large.
        val popular = remember(discover.items) { discover.items.map(BrowseHit::Title) }
        val shownHits = if (showDiscover) popular else hits
        val hasPreview = browse == SkinBrowse.List && isOpen && !(tabletop && showDiscover)
        val shown = if (!hasPreview) null else shownHits.filterIsInstance<BrowseHit.Title>().map { it.item }.let { items ->
            items.firstOrNull { it.titleKey() == shownKey } ?: items.firstOrNull()
        }
        val isSearching = lastRequestedQuery != searched || uiState.isLoading || addonManifestsLoading || aiUiState.isLoading
        val best = if (showDiscover || shown != null) null else remember(searched, hits, isSearching) { bestMatch(searched, hits, isComplete = !isSearching) }
        val listed = remember(best, shownHits) { if (best == null) shownHits else shownHits.drop(1) }
        val typeNames = (if (showDiscover) discover.typeOptions else types).associateWith { it.displayTypeLabel() }
        val shelves = when {
            browse != SkinBrowse.Shelves -> emptyList()
            showDiscover -> remember(discover.items, discover.catalogOf, typeNames) {
                popularShelves(discover, { "${it.catalogName} · ${typeNames[it.type] ?: it.type}" }, SearchRepository::selectDiscoverCatalog)
            }
            else -> remember(listed, typeNames) {
                types.map { type -> BrowseHits(type, typeNames[type] ?: type, listed.filter { it.type == type }) }.filter { it.hits.isNotEmpty() }
            }
        }
        val look = rememberBrowseLook(browse, card, maxWidth, page, shown, isHalf = shown != null && !tabletop)
        val previewActions = BrowsePreviewActions(
            onOpen = { onPosterClick?.invoke(it) },
            onContinue = onContinue,
            onWatched = { item -> searchScope.launch { WatchingActions.togglePosterWatched(item) } },
            onMenu = onPosterLongClick,
        )
        val genreCollection = remember(collections) { collections.genres() }
        val recentsShown = showDiscover && recentSearches.isNotEmpty()
        val genresShown = showDiscover && discover.selectedGenre == null && (genreCollection != null || discover.genreOptions.isNotEmpty())
        val halfOf = if (look.isHalf) Modifier.sideOfFold(rememberHingeSpan()) else Modifier
        val headerItems: LazyListScope.() -> Unit = {
            if (recentsShown) {
                movingItem(key = "recent_searches") {
                    Box(halfOf) {
                        val lastOnes = recentSearches.take(RecentSearchesShown)
                        if (browse == SkinBrowse.List) {
                            SearchRecentSection(
                                recentSearches = lastOnes,
                                pairHistory = pairHistory && !look.isHalf,
                                onSearchPress = { useHistory(it) },
                                onRemoveSearch = SearchHistoryRepository::removeSearch,
                            )
                        } else {
                            RecentSearchChips(lastOnes, { useHistory(it) }, SearchHistoryRepository::removeSearch)
                        }
                    }
                }
            }
            if (genresShown) {
                movingItem(key = "genres") {
                    Box(halfOf) { GenreShelf(genreCollection, discover.genreOptions, tiles.onFolderClick, SearchRepository::selectDiscoverGenre) }
                }
            }
            if (matchesShown) {
                movingItem(key = "fold_recent_matches") { FoldHistoryMatches(searched, completions) { useHistory(it) } }
            }
            if (filtersShown) {
                movingItem(key = "filters") {
                    Box(halfOf) {
                        if (showDiscover) {
                            PopularHeader(
                                state = discover,
                                onType = SearchRepository::selectDiscoverType,
                                onCatalog = SearchRepository::selectDiscoverCatalog,
                                onGenre = SearchRepository::selectDiscoverGenre,
                            )
                        } else {
                            ResultFilterRow(shownFilters, types, genres, years, onFilters = {
                                filters = it
                                showFirstResult()
                            })
                        }
                    }
                }
            }
        }

        fun retry() {
            NetworkStatusRepository.requestRefresh(force = true)
            if (addonsUiState.addons.firstEnabledManifestError() != null) {
                AddonRepository.refreshAll()
            } else if (searched.isEmpty()) {
                SearchRepository.refreshDiscover(addons = addonsUiState.addons, forceRefresh = true)
            } else {
                SearchRepository.search(query = searched, addons = addonsUiState.addons, forceRefresh = true)
                AiSearchRepository.search(searched, addonsUiState.addons, again = true)
            }
        }

        val resultItems: LazyListScope.() -> Unit = {
            when {
                showDiscover -> popularTitles(
                    state = discover,
                    isSourceLoading = addonManifestsLoading,
                    skeleton = { searchSkeleton(gridState.columns, gridState) },
                    networkCondition = networkStatusUiState.condition,
                    onRetry = ::retry,
                ) { browseHits(popular, shelves, look, tiles) { shownKey = it.titleKey() } }
                hits.isNotEmpty() -> {
                    best?.let { bestMatchCard(it, look, tiles, previewActions, isWide = isOpen) }
                    browseHits(listed, shelves, look, tiles) { shownKey = it.titleKey() }
                }
                isSearching -> searchSkeleton(gridState.columns, gridState)
                else -> movingItem(key = "search_empty") {
                    val placed = Modifier.padding(horizontal = 16.dp).endBeforeVerticalHinge()
                    if (shownFilters.isActive && filtersShown) {
                        FoldEmptyPage(
                            icon = Icons.Rounded.SearchOff,
                            modifier = placed,
                            title = stringResource(Res.string.compose_search_empty_no_results_title),
                            message = stringResource(Res.string.search_empty_filtered_message),
                            actionLabel = stringResource(Res.string.search_filter_clear),
                            onAction = { filters = SearchFilters() },
                        )
                    } else {
                        SearchEmptyStateCard(
                            reason = uiState.emptyStateReason,
                            errorMessage = uiState.errorMessage,
                            networkCondition = networkStatusUiState.condition,
                            onRetry = ::retry,
                            onGetAi = { aiDialogOpen = true }.takeIf { aiSetup is AiSearchSetup.NeedsDownload },
                            modifier = placed,
                        )
                    }
                }
            }
        }

        KeepRowInColumns(
            state = listState,
            columns = columns,
            header = if (tabletop) 0 else 1 + listOf(recentsShown, genresShown, matchesShown, filtersShown, best != null).count { it },
        )
        if (tabletop) {
            // Tabletop: the field and filters above the hinge, the results below it, each scrolling on its own.
            HingeStack(
                modifier = Modifier.fillMaxSize(),
                top = {
                    NuvioScreen(horizontalPadding = 0.dp, listState = topPaneListState) {
                        movingItem { header() }
                        headerItems()
                        if (shown != null) movingItem(key = "preview") { BrowseHitPreview(shown, listed, look, tiles, previewActions, BrowseSide.padding(vertical = 8.dp)) }
                    }
                },
                bottom = {
                    NuvioScreen(horizontalPadding = 0.dp, topPadding = NuvioTokens.Space.s16, listState = listState) {
                        resultItems()
                    }
                },
            )
        } else {
            var headerHeight by remember { mutableIntStateOf(0) }
            NuvioScreen(
                horizontalPadding = 0.dp,
                listState = listState,
                modifier = Modifier.fillMaxSize(),
            ) {
                stickyHeader { Box(Modifier.onSizeChanged { headerHeight = it.height }) { header() } }
                headerItems()
                resultItems()
            }
            if (shown != null) {
                val top = with(LocalDensity.current) { headerHeight.toDp() }
                BrowseHitPreview(shown, listed, look, tiles, previewActions, Modifier.besideList().padding(top = top + 16.dp))
            }
        }
        if (aiDialogOpen) {
            AiSearchDialog(
                setup = aiSetup,
                onDownload = AiSearchRepository::download,
                onRemoveModel = AiSearchRepository::removeModel,
                onDismiss = { aiDialogOpen = false },
            )
        }
    }
}

/** The genres of titles whose source didn't send any, by [titleKey]. Asked for only once a genre is [wanted]. */
@Composable
private fun rememberGenres(titles: List<MetaPreview>, wanted: Boolean): Map<String, List<String>> {
    val found = remember { mutableStateMapOf<String, List<String>>() }
    LaunchedEffect(titles, wanted) {
        if (!wanted) return@LaunchedEffect
        val permits = Semaphore(GENRE_LOOKUPS_AT_ONCE)
        titles.take(MOST_GENRE_LOOKUPS)
            .filter { it.genres.isEmpty() && it.titleKey() !in found && TitlePool.genresOf(it).isEmpty() }
            .forEach { item ->
                launch {
                    val genres = permits.withPermit { MetaDetailsRepository.fetch(item.type, item.id)?.genres }
                    if (genres != null) found[item.titleKey()] = genres
                }
            }
    }
    return found.toMap()
}

private const val GENRE_LOOKUPS_AT_ONCE = 6
private const val MOST_GENRE_LOOKUPS = 60

@Composable
private fun SearchHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    isThinking: Boolean,
    hasFullAi: Boolean,
    onAiClick: () -> Unit,
    onSearch: () -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
) {
    val cinema = LocalSkin.current.skin.cinematic
    Box(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .foldHeaderBackground(MaterialTheme.colorScheme.background)
                .nuvioConsumePointerEvents(),
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            NuvioScreenHeader(
                title = stringResource(Res.string.compose_nav_search),
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(modifier = Modifier.padding(horizontal = 16.dp).endBeforeVerticalHinge(halfOpenedOnly = true)) {
                NuvioInputField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = stringResource(Res.string.search_anything_placeholder),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                    shape = RoundedCornerShape(if (cinema) 6.dp else NuvioTokens.Radius.xl),
                    leadingContent = if (cinema) ({ Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurface) }) else null,
                    modifier = Modifier
                        .focusRequester(focusRequester)
                        .onFocusChanged { onFocusChanged(it.isFocused) },
                    onSearch = onSearch,
                    trailingContent = {
                        Row {
                            if (query.isNotBlank()) {
                                IconButton(onClick = { onQueryChange("") }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(Res.string.compose_search_clear),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (AiSearchRepository.isOffered) {
                                IconButton(onClick = onAiClick) {
                                    if (isThinking) {
                                        LoadingAnimation(modifier = Modifier.size(24.dp))
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = stringResource(Res.string.ai_search_title),
                                            tint = MaterialTheme.colorScheme.run { if (hasFullAi) primary else onSurfaceVariant },
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun SearchEmptyStateCard(
    reason: SearchEmptyStateReason?,
    errorMessage: String?,
    networkCondition: NetworkCondition,
    onRetry: () -> Unit,
    onGetAi: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (
        reason == SearchEmptyStateReason.RequestFailed &&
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
        SearchEmptyStateReason.NoActiveAddons -> {
            title = stringResource(Res.string.home_empty_no_sources_title)
            message = stringResource(Res.string.search_empty_no_sources_message)
        }

        SearchEmptyStateReason.NoSearchCatalogs -> {
            title = stringResource(Res.string.compose_search_empty_no_search_catalogs_title)
            message = stringResource(Res.string.compose_search_empty_no_search_catalogs_message)
        }

        SearchEmptyStateReason.RequestFailed -> {
            title = stringResource(Res.string.compose_search_empty_failed_title)
            message = errorMessage ?: stringResource(Res.string.compose_search_empty_failed_message)
        }

        SearchEmptyStateReason.NoResults, null -> {
            title = stringResource(Res.string.compose_search_empty_no_results_title)
            message = stringResource(Res.string.compose_search_empty_no_results_message)
        }
    }

    FoldEmptyPage(
        icon = Icons.Rounded.SearchOff,
        modifier = modifier,
        title = title,
        message = message,
        actionLabel = when {
            reason == SearchEmptyStateReason.RequestFailed -> stringResource(Res.string.action_retry)
            onGetAi != null -> stringResource(Res.string.ai_search_get)
            else -> null
        },
        onAction = { if (reason != SearchEmptyStateReason.RequestFailed && onGetAi != null) onGetAi() else onRetry() },
    )
}

@Composable
private fun SearchRecentSection(
    pairHistory: Boolean,
    recentSearches: List<String>,
    onSearchPress: (String) -> Unit,
    onRemoveSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SearchHeading(stringResource(Res.string.compose_search_recent_searches))
        Spacer(modifier = Modifier.height(4.dp))
        val columns = if (pairHistory && recentSearches.size > 1) 2 else 1
        for (first in recentSearches.indices step columns) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                repeat(columns) { offset ->
                    val recentQuery = recentSearches.getOrNull(first + offset)
                    if (recentQuery == null) {
                        Spacer(modifier = Modifier.weight(1f))
                    } else {
                        SearchRecentRow(
                            query = recentQuery,
                            onSearchPress = { onSearchPress(recentQuery) },
                            onRemovePress = { onRemoveSearch(recentQuery) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
internal fun SearchRecentRow(
    query: String,
    onSearchPress: () -> Unit,
    onRemovePress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .sinks()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onSearchPress)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = query,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onRemovePress) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(Res.string.compose_search_remove_recent_search) + ", " + query,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
