package com.nuvio.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.DisintegrationRequest
import com.nuvio.app.features.cloud.CloudLibraryContentType
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvScreen
import com.nuvio.app.foldable.glass.FoldPageGlass
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.HomeScreen
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryScreen
import com.nuvio.app.features.library.LibrarySection
import com.nuvio.app.features.library.LibrarySortOption
import com.nuvio.app.features.media.AudioCollection
import com.nuvio.app.features.media.MediaScreen
import com.nuvio.app.features.profiles.LocalCornerOrb
import com.nuvio.app.features.search.SearchScreen
import com.nuvio.app.features.settings.SettingsScreen
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.foldable.hinge.settlesAsOne
import com.nuvio.app.foldable.motion.BackSwipe
import com.nuvio.app.navigation.AppRoute
import com.nuvio.app.navigation.NuvioNavigator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Composable
internal fun rememberGuardedPopBackStack(
    navController: NuvioNavigator,
    route: AppRoute,
    beforePop: () -> Unit = {},
): () -> Unit {
    var popHandled by remember(route) { mutableStateOf(false) }

    return remember(navController, route, popHandled, beforePop) {
        {
            if (!popHandled && navController.currentRoute == route) {
                popHandled = true
                beforePop()
                navController.popBackStack(expectedRoute = route)
            }
        }
    }
}

internal data class AppTabState(
    val searchListState: LazyListState,
    val homeContentGeneration: Int = 0,
    val profileId: Int? = null,
    val searchFocusRequestCount: Int = 0,
    val rootActionsEnabled: Boolean = true,
    val animateHomeCollectionGifs: Boolean = true,
    val libraryDisintegrationRequest: DisintegrationRequest<String>? = null,
    val continueWatchingDisintegrationRequest: DisintegrationRequest<String>? = null,
    val requestedSettingsPageName: String? = null,
)

internal data class AppTabRequests(
    val homeScrollToTopRequests: Flow<Unit>,
    val searchScrollToTopRequests: Flow<Unit>,
    val libraryScrollToTopRequests: Flow<Unit>,
    val mediaScrollToTopRequests: Flow<Unit> = emptyFlow(),
    val liveTvScrollToTopRequests: Flow<Unit> = emptyFlow(),
    val settingsRootActionRequests: Flow<Unit>,
)

internal data class AppTabActions(
    val onCatalogClick: ((HomeCatalogSection) -> Unit)? = null,
    val onPosterClick: ((MetaPreview) -> Unit)? = null,
    val onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    val onLibraryPosterClick: ((LibraryItem) -> Unit)? = null,
    val onLibraryPosterLongClick: ((LibraryItem, LibrarySection) -> Unit)? = null,
    val onLibrarySectionViewAllClick: ((LibrarySection, LibrarySortOption) -> Unit)? = null,
    val onCloudFilePlay: ((CloudLibraryItem, CloudLibraryFile) -> Unit)? = null,
    val onConnectCloudClick: (() -> Unit)? = null,
    val onDownloadsClick: () -> Unit = {},
    val onOpenDownload: ((DownloadItem) -> Unit)? = null,
    val onOpenDownloadDetails: ((DownloadItem) -> Unit)? = null,
    val onOpenDownloadShow: ((String, String) -> Unit)? = null,
    val onCalendarClick: () -> Unit = {},
    val onJournalClick: () -> Unit = {},
    val onPickTitleClick: () -> Unit = {},
    val onSearchClick: () -> Unit = {},
    val onContinueWatchingClick: ((ContinueWatchingItem) -> Unit)? = null,
    val onContinueWatchingLongPress: ((ContinueWatchingItem) -> Unit)? = null,
    val onSwitchProfile: (() -> Unit)? = null,
    val onSettingsPageClick: ((pageName: String, title: String) -> Unit)? = null,
    val onHomescreenSettingsClick: () -> Unit = {},
    val onCatalogsSettingsClick: () -> Unit = {},
    val onMetaScreenSettingsClick: () -> Unit = {},
    val onContinueWatchingSettingsClick: () -> Unit = {},
    val onAddonsSettingsClick: () -> Unit = {},
    val onPluginsSettingsClick: () -> Unit = {},
    val onAccountSettingsClick: () -> Unit = {},
    val onSupportersContributorsSettingsClick: () -> Unit = {},
    val onLicensesAttributionsSettingsClick: () -> Unit = {},
    val onCheckForUpdatesClick: (() -> Unit)? = null,
    val onTestUpdateBannerClick: (() -> Unit)? = null,
    val onCollectionsSettingsClick: () -> Unit = {},
    val onWatchPartySettingsClick: () -> Unit = {},
    val onMediaCollectionClick: (AudioCollection) -> Unit = {},
    val onVideoSiteClick: (url: String) -> Unit = {},
    val onLiveTvChannelClick: (LiveTvChannel) -> Unit = {},
    val onLiveTvPlaylistsClick: () -> Unit = {},
    val onLiveTvWallClick: () -> Unit = {},
    val onFolderClick: ((collectionId: String, folderId: String) -> Unit)? = null,
    val onRequestedSettingsPageConsumed: () -> Unit = {},
    val onInitialHomeContentRendered: () -> Unit = {},
)

@Composable
internal fun AppTabHost(
    selectedTab: AppScreenTab,
    requests: AppTabRequests,
    state: AppTabState,
    actions: AppTabActions,
    modifier: Modifier = Modifier,
    backSwipe: BackSwipe? = null,
    position: Int = selectedTab.ordinal,
) {
    RootTabHost(
        selectedTab = selectedTab,
        modifier = modifier,
        active = state.rootActionsEnabled,
        profileId = state.profileId,
        backSwipe = backSwipe,
        position = position,
    ) { tab ->
        CompositionLocalProvider(LocalCornerOrb provides LocalCornerOrb.current.takeIf { tab in OrbTabs }) {
        when (tab) {
            AppScreenTab.Home -> {
                key(state.homeContentGeneration) {
                    FoldPageGlass {
                        HomeScreen(
                            modifier = Modifier.fillMaxSize(),
                            animateCollectionGifs = state.animateHomeCollectionGifs,
                            scrollToTopRequests = requests.homeScrollToTopRequests,
                            onCatalogClick = actions.onCatalogClick,
                            onPosterClick = actions.onPosterClick,
                            onPosterLongClick = actions.onPosterLongClick,
                            onContinueWatchingClick = actions.onContinueWatchingClick,
                            onContinueWatchingLongPress = actions.onContinueWatchingLongPress,
                            continueWatchingDisintegrationRequest = state.continueWatchingDisintegrationRequest,
                            onFolderClick = actions.onFolderClick,
                            onAddonsClick = actions.onAddonsSettingsClick,
                            onInitialContentRendered = actions.onInitialHomeContentRendered,
                        )
                    }
                }
            }

            AppScreenTab.Search -> {
                FoldPageGlass {
                    SearchScreen(
                        modifier = Modifier.fillMaxSize().settlesAsOne(),
                        listState = state.searchListState,
                        onPosterClick = actions.onPosterClick,
                        onPosterLongClick = actions.onPosterLongClick,
                        onContinue = actions.onContinueWatchingClick,
                        searchFocusRequestCount = state.searchFocusRequestCount,
                        scrollToTopRequests = requests.searchScrollToTopRequests,
                    )
                }
            }

            AppScreenTab.Library -> {
                FoldPageGlass {
                    LibraryScreen(
                        modifier = Modifier.fillMaxSize().settlesAsOne(),
                        scrollToTopRequests = requests.libraryScrollToTopRequests,
                        onPosterClick = actions.onLibraryPosterClick,
                        onPosterLongClick = actions.onLibraryPosterLongClick,
                        onContinue = actions.onContinueWatchingClick,
                        onSectionViewAllClick = actions.onLibrarySectionViewAllClick,
                        onCloudFilePlay = actions.onCloudFilePlay,
                        onConnectCloudClick = actions.onConnectCloudClick,
                        onCatalogClick = actions.onCatalogClick,
                        onPreviewClick = actions.onPosterClick,
                        onPreviewLongClick = actions.onPosterLongClick,
                        onDownloadsClick = actions.onDownloadsClick,
                        onOpenDownload = actions.onOpenDownload,
                        onOpenDownloadDetails = actions.onOpenDownloadDetails,
                        onOpenDownloadShow = actions.onOpenDownloadShow,
                        onCalendarClick = actions.onCalendarClick,
                        onJournalClick = actions.onJournalClick,
                        onPickTitleClick = actions.onPickTitleClick,
                        onSearchClick = actions.onSearchClick,
                        disintegrationRequest = state.libraryDisintegrationRequest,
                    )
                }
            }

            AppScreenTab.Media -> {
                FoldPageGlass {
                    MediaScreen(
                        modifier = Modifier.fillMaxSize().settlesAsOne(),
                        scrollToTopRequests = requests.mediaScrollToTopRequests,
                        onOpen = actions.onMediaCollectionClick,
                        onVideoSite = actions.onVideoSiteClick,
                        onConnectCloud = { actions.onConnectCloudClick?.invoke() },
                    )
                }
            }

            AppScreenTab.LiveTv -> {
                FoldPageGlass {
                    LiveTvScreen(
                        modifier = Modifier.fillMaxSize().settlesAsOne(),
                        scrollToTopRequests = requests.liveTvScrollToTopRequests,
                        onChannelClick = actions.onLiveTvChannelClick,
                        onPlaylistsClick = actions.onLiveTvPlaylistsClick,
                        onWallClick = actions.onLiveTvWallClick,
                    )
                }
            }

            AppScreenTab.Settings -> {
                FoldPageGlass {
                    SettingsScreen(
                        modifier = Modifier.fillMaxSize().settlesAsOne(),
                        rootActionRequests = requests.settingsRootActionRequests,
                        requestedPageName = state.requestedSettingsPageName,
                        onRequestedPageConsumed = actions.onRequestedSettingsPageConsumed,
                        rootActionsEnabled = state.rootActionsEnabled,
                        isSelectedTab = selectedTab == AppScreenTab.Settings,
                        onNavigatePage = actions.onSettingsPageClick,
                        onSwitchProfile = actions.onSwitchProfile,
                        onHomescreenClick = actions.onHomescreenSettingsClick,
                        onCatalogsClick = actions.onCatalogsSettingsClick,
                        onMetaScreenClick = actions.onMetaScreenSettingsClick,
                        onContinueWatchingClick = actions.onContinueWatchingSettingsClick,
                        onAddonsClick = actions.onAddonsSettingsClick,
                        onPluginsClick = actions.onPluginsSettingsClick,
                        onAccountClick = actions.onAccountSettingsClick,
                        onSupportersContributorsClick = actions.onSupportersContributorsSettingsClick,
                        onLicensesAttributionsClick = actions.onLicensesAttributionsSettingsClick,
                        onCheckForUpdatesClick = actions.onCheckForUpdatesClick,
                        onTestUpdateBannerClick = actions.onTestUpdateBannerClick,
                        onCollectionsClick = actions.onCollectionsSettingsClick,
                        onWatchPartyClick = actions.onWatchPartySettingsClick,
                        onLiveTvClick = actions.onLiveTvPlaylistsClick,
                    )
                }
            }
        }
        }
    }
}

internal fun ContinueWatchingItem.isCloudLibraryContinueWatchingItem(): Boolean =
    parentMetaType.equals(CloudLibraryContentType, ignoreCase = true)
