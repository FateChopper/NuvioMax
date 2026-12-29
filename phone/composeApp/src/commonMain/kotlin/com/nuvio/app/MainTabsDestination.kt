package com.nuvio.app

import kotlinx.coroutines.flow.merge
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.nuvio.app.core.ui.pageTop
import com.nuvio.app.foldable.dock.rememberFoldDockSlidingPadding
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import com.nuvio.app.core.ui.floatingNavigationBarPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding
import com.nuvio.app.core.ui.nuvioBottomNavigationBarInsets
import com.nuvio.app.core.ui.nuvioPlatformExtraBottomPadding
import com.nuvio.app.core.ui.LocalNuvioNavBarScrollState
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.NuvioNavBarScrollState
import com.nuvio.app.core.ui.NuvioClassicNavigationBar
import com.nuvio.app.core.ui.FloatingNavigationBar
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.rememberNuvioNavBarScrollState
import com.nuvio.app.core.ui.collectMappedAsState
import com.nuvio.app.features.media.MediaRepository
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ActiveProfileMiniAvatar
import com.nuvio.app.features.profiles.CornerOrb
import com.nuvio.app.features.profiles.CornerOrbInset
import com.nuvio.app.features.profiles.CornerOrbScroll
import com.nuvio.app.features.profiles.CornerOrbTouch
import com.nuvio.app.features.profiles.LocalCornerOrb
import com.nuvio.app.features.profiles.LocalOrbInBar
import com.nuvio.app.features.profiles.OrbCorner
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSwitcherTab
import com.nuvio.app.features.profiles.orbCorner
import com.nuvio.app.features.profiles.orbInFirstCard
import com.nuvio.app.features.settings.NavBarStyle
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.LocalSkinTopBar
import com.nuvio.app.features.themestore.SkinNavigation
import com.nuvio.app.features.themestore.SkinNavigationPlace
import com.nuvio.app.features.themestore.SkinSwitcher
import com.nuvio.app.features.themestore.SkinTopBarHeight
import com.nuvio.app.features.themestore.barHeight
import com.nuvio.app.features.themestore.place
import com.nuvio.app.features.themestore.SkinRailWidth
import com.nuvio.app.features.themestore.railInsets
import com.nuvio.app.features.themestore.skinRailWidth
import com.nuvio.app.features.themestore.topBarSides
import com.nuvio.app.foldable.FoldWidthClass
import com.nuvio.app.foldable.ReportFoldBottomBarHeightOf
import com.nuvio.app.foldable.ReportFoldDockInset
import com.nuvio.app.foldable.bar.BarButton
import com.nuvio.app.foldable.bar.BarButtonsSheet
import com.nuvio.app.foldable.bar.BarMenuSheet
import com.nuvio.app.foldable.bar.drawable
import com.nuvio.app.foldable.bar.icon
import com.nuvio.app.foldable.bar.rememberBarLayout
import com.nuvio.app.foldable.bar.shortLabel
import com.nuvio.app.foldable.dock.FoldDock
import com.nuvio.app.foldable.dock.FoldDockSide
import com.nuvio.app.foldable.dock.FoldHandPrompt
import com.nuvio.app.foldable.dock.LocalFloatingTopBarShown
import com.nuvio.app.foldable.dock.LocalFoldSideDockShown
import com.nuvio.app.foldable.dock.foldDockContentPadding
import com.nuvio.app.foldable.glass.FoldGlassBackdropHost
import com.nuvio.app.foldable.glass.rememberFoldGlassCalmConnection
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.LocalLaunchCovers
import com.nuvio.app.foldable.motion.arrivesWithFold
import com.nuvio.app.foldable.motion.rememberBackSwipe
import com.nuvio.app.foldable.of
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.bar_more
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MainTabsDestination(
    selectedTab: AppScreenTab,
    initialHomeReady: Boolean,
    rootRouteActive: Boolean,
    useTabletFloatingTabBar: Boolean,
    useNativeNavigation: Boolean,
    useNativeTabBar: Boolean,
    liquidGlassNativeTabBarSupported: Boolean,
    liquidGlassNativeTabBarEnabled: Boolean,
    requests: AppTabRequests,
    state: AppTabState,
    actions: (isTabletLayout: Boolean) -> AppTabActions,
    onBack: () -> Unit,
    onTabSelected: (AppScreenTab) -> Unit,
    onProfileSelected: (NuvioProfile) -> Unit,
    onAddProfileRequested: () -> Unit,
) {
    val backSwipe = rememberBackSwipe(enabled = rootRouteActive, onBack = onBack, key = selectedTab)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTabletLayout = useTabletFloatingTabBar || FoldWidthClass.of(maxWidth) != FoldWidthClass.Compact
        val dockSide = FoldOptions.dockSide
        val bottomDock = isTabletLayout && dockSide == FoldDockSide.Bottom
        val solidDock = FoldOptions.opaqueDock
        val tabActions = remember(actions, isTabletLayout) { actions(isTabletLayout) }
        val useNativeBottomTabs = if (useNativeNavigation) {
            useNativeTabBar
        } else {
            liquidGlassNativeTabBarSupported && liquidGlassNativeTabBarEnabled && initialHomeReady
        }
        val skin = LocalSkin.current.skin
        val skinPlace = if (useNativeBottomTabs || useTabletFloatingTabBar) null else skin.navigation.place(isTabletLayout)
        val showSideDock = skinPlace == null && isTabletLayout && !useTabletFloatingTabBar && !useNativeBottomTabs && !bottomDock
        val dockPadding = if (showSideDock) foldDockContentPadding(dockSide) else null
        val slidingPadding = if (showSideDock) rememberFoldDockSlidingPadding(dockSide, FoldOptions.animateTabs) else null
        // What the tabs leave free for a skin's rail or top bar. Home draws under a top bar itself.
        val skinPadding = when (skinPlace) {
            SkinNavigationPlace.Start -> PaddingValues(start = skinRailWidth())
            SkinNavigationPlace.Top -> if (selectedTab == AppScreenTab.Home) PaddingValues() else PaddingValues(top = SkinTopBarHeight)
            else -> PaddingValues()
        }
        val drawsUnderDock = selectedTab == AppScreenTab.Home || selectedTab == AppScreenTab.Library
        val tabsRouteActive = rootRouteActive
        val navBarScrollState = rememberNuvioNavBarScrollState()
        val density = LocalDensity.current
        var floatingBarHeight by remember { mutableStateOf(0.dp) }
        val navBarHazeState = rememberHazeState()
        // The mini player floats above every page. While another one opens or closes over the tabs it moves and has that page
        // behind it, so it gets the tabs as its backdrop only once they are settled on their own.
        val navigationState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        if (!solidDock && rootRouteActive && navigationState.isAtLeast(Lifecycle.State.RESUMED)) FoldGlassBackdropHost(navBarHazeState)
        val navBarStyleSetting by remember { ThemeSettingsRepository.navBarStyle }.collectAsStateWithLifecycle()
        val navBarGlowEnabled by ThemeSettingsRepository.navBarGlowEnabled.collectAsStateWithLifecycle()
        val barLayout = rememberBarLayout()
        val person = rememberActiveProfile().takeUnless { useNativeNavigation || useNativeBottomTabs }
        val orbCorner = skin.orbCorner(wide = isTabletLayout).takeIf { person != null }
        // A theme's top bar has the orb at its end, and a rail starts with it. There it belongs to the bar and stays.
        val orbInBar = orbCorner?.takeIf { skinPlace == SkinNavigationPlace.Top || (skinPlace == SkinNavigationPlace.Start && it == OrbCorner.TopStart) }
        val orbScroll = remember { CornerOrbScroll() }
        LaunchedEffect(selectedTab) { orbScroll.comeBack() }
        // A page that is sent to its top scrolls by itself, which the orb doesn't notice.
        LaunchedEffect(requests) {
            with(requests) { merge(homeScrollToTopRequests, searchScrollToTopRequests, libraryScrollToTopRequests, liveTvScrollToTopRequests) }
                .collect { orbScroll.comeBack() }
        }
        val mediaSection by MediaRepository.library.collectMappedAsState { it.section }
        var tappedButton by rememberSaveable { mutableStateOf<BarButton?>(null) }
        val currentButton = barLayout.current(selectedTab, mediaSection, tappedButton)
        var barMenuOpen by remember { mutableStateOf(false) }
        var choosingBarButtons by remember { mutableStateOf(false) }
        fun open(button: BarButton) {
            val here = selectedTab == button.tab && (button.section == null || button.section == mediaSection)
            tappedButton = button
            button.section?.let(MediaRepository::show)
            // A tap on the open page's own button goes to its top; one on another section of the same tab only turns to it.
            if (here || selectedTab != button.tab) onTabSelected(button.tab)
        }
        val classicBar = skinPlace == null && !isTabletLayout && !useNativeBottomTabs && navBarStyleSetting == NavBarStyle.CLASSIC
        val buttonItems = barLayout.bar.map { button ->
            FloatingNavigationItem(
                selected = button == currentButton && !barMenuOpen,
                onClick = { open(button) },
                icon = button.icon,
                drawable = button.drawable,
                label = stringResource(button.shortLabel),
                isSearch = button == BarButton.Search,
                content = if (button != BarButton.Settings) null else { onClick ->
                    ProfileSwitcherTab(
                        selected = selectedTab == AppScreenTab.Settings,
                        onClick = onClick,
                        onProfileSelected = onProfileSelected,
                        onAddProfileRequested = onAddProfileRequested,
                        hazeState = navBarHazeState.takeUnless { classicBar },
                        popupBelowAnchor = if (skinPlace != null) skinPlace == SkinNavigationPlace.Top else isTabletLayout && !bottomDock,
                        popupBesideAnchor = showSideDock || skinPlace == SkinNavigationPlace.Start,
                        // The person is in the corner of the page.
                        triggerContent = if (orbCorner == null) null else { selected -> ActiveProfileMiniAvatar(null, emptyList(), selected, size = 26) },
                    )
                },
            )
        }
        val floatingNavigationItems = if (barLayout.menu.isEmpty()) buttonItems else {
            val more = FloatingNavigationItem(
                // Lit while its menu is open, so that a finger that slid onto it leaves the mark right.
                selected = currentButton == null || barMenuOpen,
                onClick = { barMenuOpen = true },
                icon = Icons.Rounded.MoreHoriz,
                label = stringResource(Res.string.bar_more),
            )
            // The profile closes the bar where it did before.
            val place = if (barLayout.bar.last() == BarButton.Settings) buttonItems.lastIndex else buttonItems.size
            buttonItems.take(place) + more + buttonItems.drop(place)
        }
        if (barMenuOpen) {
            BarMenuSheet(
                buttons = barLayout.menu,
                current = barLayout.menu.firstOrNull { it.tab == selectedTab && it.section == mediaSection.takeIf { _ -> selectedTab == AppScreenTab.Media } }
                    .takeIf { currentButton == null },
                onOpen = ::open,
                onChoose = { choosingBarButtons = true },
                onDismiss = { barMenuOpen = false },
            )
        }
        if (choosingBarButtons) BarButtonsSheet(onDismiss = { choosingBarButtons = false })

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (initialHomeReady) 1f else 0f),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                if (classicBar) {
                    NuvioClassicNavigationBar {
                        floatingNavigationItems.forEach { item ->
                            when {
                                item.content != null -> NavItem(selected = item.selected, onClick = item.onClick) { item.content.invoke(item.onClick) }
                                item.icon != null -> NavItem(item.selected, item.onClick, item.icon, contentDescription = item.label)
                                item.drawable != null -> NavItem(item.selected, item.onClick, item.drawable, contentDescription = item.label)
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            // A theme's bar lies over the page, so that the page stays still while the bar gets lower.
            val showSkinBar = skinPlace == SkinNavigationPlace.FloatingBottom || skinPlace == SkinNavigationPlace.Bottom
            val skinBarHeight = if (showSkinBar) skin.navigation.barHeight() else 0.dp
            val showFloatingBottomBar = skinPlace == null && !isTabletLayout && !useNativeBottomTabs && navBarStyleSetting != NavBarStyle.CLASSIC
            val showBottomDock = skinPlace == null && bottomDock && !useNativeBottomTabs
            val bottomOverlay = if (useNativeBottomTabs) 49.dp else if (showFloatingBottomBar || showBottomDock) 72.dp else skinBarHeight
            // The bottom bar's reach from the window bottom, for the mini player: the floating bar as measured, the
            // native tabs as overlaid, the classic bar as the Scaffold's (inset included). A side dock or top bar: 0 dp.
            ReportFoldBottomBarHeightOf {
                when {
                    !rootRouteActive -> 0.dp
                    showFloatingBottomBar || showBottomDock -> floatingBarHeight
                    showSkinBar -> nuvioBottomNavigationBarInsets().asPaddingValues().calculateBottomPadding() + skinBarHeight
                    useNativeBottomTabs -> nuvioBottomNavigationBarInsets().asPaddingValues().calculateBottomPadding()
                        .coerceAtLeast(nuvioPlatformExtraBottomPadding) + bottomOverlay
                    else -> innerPadding.calculateBottomPadding()
                }
            }
            ReportFoldDockInset((dockPadding ?: skinPadding.takeIf { skinPlace == SkinNavigationPlace.Start })?.takeIf { rootRouteActive } ?: PaddingValues())
            val asksForHand = showSideDock && FoldOptions.askForHand && initialHomeReady && rootRouteActive && !LocalLaunchCovers.current()
            // A screen reader must not walk into what the prompt covers.
            val behindPrompt = if (asksForHand) Modifier.clearAndSetSemantics {} else Modifier
            Box(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(
                    LocalNuvioBottomNavigationOverlayPadding provides bottomOverlay,
                    LocalNuvioNavBarScrollState provides navBarScrollState,
                    LocalFoldSideDockShown provides showSideDock,
                    LocalFloatingTopBarShown provides (isTabletLayout && !showSideDock && !bottomDock && skinPlace == null),
                    LocalSkinTopBar provides if (skinPlace == SkinNavigationPlace.Top) SkinTopBarHeight else 0.dp,
                    LocalCornerOrb provides orbCorner.takeIf { orbInBar == null },
                    LocalVerticalBarPadding provides (slidingPadding?.takeIf { drawsUnderDock } ?: LocalVerticalBarPadding.current),
                ) {
                    AppTabHost(
                        selectedTab = selectedTab,
                        requests = requests,
                        state = state,
                        actions = tabActions,
                        // Back from Home asks whether to leave; the page stays.
                        backSwipe = backSwipe.takeIf { selectedTab != AppScreenTab.Home },
                        position = floatingNavigationItems.indexOfFirst { it.selected },
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (solidDock) Modifier else Modifier.hazeSource(state = navBarHazeState))
                            .nestedScroll(rememberFoldGlassCalmConnection())
                            .then(if (selectedTab == AppScreenTab.Home && orbInBar == null) Modifier.nestedScroll(orbScroll) else Modifier)
                            .then(if (navBarStyleSetting == NavBarStyle.ADAPTIVE) Modifier.nestedScroll(navBarScrollState.nestedScrollConnection) else Modifier)
                            .padding(innerPadding)
                            .then(if (skinPlace != null) Modifier.padding(skinPadding) else Modifier)
                            .then(if (slidingPadding != null && !drawsUnderDock) Modifier.padding(slidingPadding) else Modifier)
                            .then(behindPrompt),
                    )
                }

                if (person != null && orbCorner != null && initialHomeReady && (orbInBar != null || selectedTab in OrbTabs)) {
                    val inCard = if (orbInBar == null && selectedTab == AppScreenTab.Home) skin.orbInFirstCard(isTabletLayout) else null
                    CornerOrb(
                        profile = person,
                        corner = orbCorner,
                        scroll = orbScroll,
                        onProfileSelected = onProfileSelected,
                        onAddProfileRequested = onAddProfileRequested,
                        hazeState = navBarHazeState.takeUnless { solidDock },
                        modifier = Modifier
                            // The bar is drawn after the page and must not cover the orb on it.
                            .zIndex(if (orbInBar != null) 1f else 0f)
                            .then(
                                when {
                                    orbInBar == null -> Modifier.padding(if (skinPlace != null) skinPadding else slidingPadding ?: PaddingValues())
                                    skinPlace == SkinNavigationPlace.Start -> Modifier.windowInsetsPadding(railInsets())
                                    else -> Modifier.windowInsetsPadding(topBarSides())
                                },
                            )
                            .then(behindPrompt),
                        inset = inCard?.y ?: if (orbInBar != null) 8.dp else CornerOrbInset,
                        side = inCard?.x ?: when {
                            orbInBar == null -> 10.dp
                            skinPlace == SkinNavigationPlace.Start -> (SkinRailWidth - CornerOrbTouch) / 2
                            else -> 14.dp
                        },
                    )
                }

                if (showSideDock) {
                    FoldDock(
                        items = floatingNavigationItems,
                        side = dockSide,
                        hazeState = navBarHazeState.takeUnless { solidDock },
                        solid = solidDock || navBarStyleSetting == NavBarStyle.CLASSIC,
                        glowEnabled = navBarGlowEnabled,
                        labelsAlways = FoldOptions.fixedLabels,
                        animated = FoldOptions.animateTabs,
                        modifier = behindPrompt.arrivesWithFold(if (dockSide == FoldDockSide.Left) -1 else 1),
                    )
                    val asking = remember { MutableTransitionState(false) }
                    asking.targetState = asksForHand
                    AnimatedVisibility(asking, enter = fadeIn(FoldMotion.fade()), exit = fadeOut(FoldMotion.fade())) {
                        FoldHandPrompt(
                            side = dockSide,
                            onSideChosen = FoldOptions::chooseDockSide,
                            onDone = FoldOptions::finishAskingForHand,
                            hazeState = navBarHazeState.takeUnless { solidDock },
                        )
                    }
                } else if (skinPlace != null) {
                    navBarScrollState.follow(navBarStyleSetting)
                    // A new page starts with the whole bar.
                    LaunchedEffect(selectedTab) { if (navBarStyleSetting == NavBarStyle.ADAPTIVE) navBarScrollState.expand() }
                    val barPlace = Modifier.align(
                        when (skinPlace) {
                            SkinNavigationPlace.FloatingBottom, SkinNavigationPlace.Bottom -> Alignment.BottomCenter
                            SkinNavigationPlace.Top -> Alignment.TopCenter
                            SkinNavigationPlace.Start -> Alignment.CenterStart
                        },
                    )
                    CompositionLocalProvider(LocalOrbInBar provides orbInBar) {
                        SkinNavigation(
                            skin.navigation,
                            floatingNavigationItems,
                            isTabletLayout,
                            navBarHazeState.takeUnless { solidDock },
                            barPlace,
                            scrollState = navBarScrollState,
                        )
                    }
                } else if (isTabletLayout && !useNativeBottomTabs) {
                    val tabletNavBarScrollState = remember { NuvioNavBarScrollState().apply { collapse() } }
                    FloatingNavigationBar(
                        modifier = Modifier.align(if (bottomDock) Alignment.BottomCenter else Alignment.TopCenter).widthIn(max = 460.dp)
                            .then(if (bottomDock) Modifier.onSizeChanged { floatingBarHeight = with(density) { it.height.toDp() } } else Modifier),
                        scrollState = tabletNavBarScrollState,
                        hazeState = navBarHazeState,
                        contentPadding = if (bottomDock) floatingNavigationBarPadding() else PaddingValues(
                            top = WindowInsets.pageTop.asPaddingValues().calculateTopPadding() + 10.dp,
                            bottom = 8.dp,
                        ),
                        compactSize = true,
                        items = floatingNavigationItems,
                        glowEnabled = navBarGlowEnabled,
                    )
                }

                if (showFloatingBottomBar) {
                    navBarScrollState.follow(navBarStyleSetting)
                    FloatingNavigationBar(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .onSizeChanged { floatingBarHeight = with(density) { it.height.toDp() } },
                        scrollState = navBarScrollState,
                        hazeState = navBarHazeState,
                        items = floatingNavigationItems,
                        glowEnabled = navBarGlowEnabled,
                    )
                }
            }
        }
        // Over the tabs too, which a bottom bar draws above the page.
        SkinSwitcher(active = rootRouteActive && initialHomeReady) {
            if (selectedTab != AppScreenTab.Home) onTabSelected(AppScreenTab.Home)
        }
    }
}

/** The tabs with the person in the corner of the page. */
internal val OrbTabs = setOf(AppScreenTab.Home, AppScreenTab.Library, AppScreenTab.Search, AppScreenTab.LiveTv)

@Composable
private fun rememberActiveProfile(): NuvioProfile? {
    val profile by ProfileRepository.state.collectMappedAsState { it.activeProfile }
    return profile
}

/** Settings can keep the names of a bottom bar always or never. */
private fun NuvioNavBarScrollState.follow(style: NavBarStyle) = when (style) {
    NavBarStyle.EXPANDED, NavBarStyle.CLASSIC -> expand()
    NavBarStyle.COMPACT -> collapse()
    NavBarStyle.ADAPTIVE -> Unit
}
