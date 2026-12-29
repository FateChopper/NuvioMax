package com.nuvio.app

import com.nuvio.app.foldable.LocalOpening
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.foldable.OpeningTrouble
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.player.PlayerStreamsRepository
import com.nuvio.app.foldable.motion.openingWith
import com.nuvio.app.features.themestore.FirstThemePage
import com.nuvio.app.features.themestore.SkinDarkPage
import com.nuvio.app.features.themestore.underFirstTheme
import com.nuvio.app.foldable.glass.foldScreenBackground
import com.nuvio.app.foldable.glass.FoldPageGlass
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.auth.DeviceSessionRegistration
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.sync.SyncManager
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.NativeProfileSwitcherController
import com.nuvio.app.core.ui.NativeTabBridge
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.auth.AuthScreen
import com.nuvio.app.features.membership.MemberAccessRepository
import com.nuvio.app.features.profiles.AvatarRepository
import com.nuvio.app.features.profiles.RememberedStartup
import com.nuvio.app.features.profiles.rememberedStartup
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileEditScreen
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSelectionScreen
import com.nuvio.app.features.profiles.profileAvatarImageUrl
import com.nuvio.app.features.profiles.SwitchedAvatar
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.rememberPreloadedWordmark
import com.nuvio.app.foldable.guestSkipsProfileGate
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.LocalLaunchCovers
import com.nuvio.app.foldable.motion.LocalProfileSwitch
import com.nuvio.app.foldable.motion.ProfileSwitch
import com.nuvio.app.foldable.motion.recedeWithBack
import com.nuvio.app.foldable.motion.rememberBackSwipe
import com.nuvio.app.navigation.AppRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class AppGateScreen {
    Loading,
    Auth,
    ProfileSelection,
    ProfileEdit,
    Main,
}

@Composable
internal fun AppGate(
    initialTab: AppScreenTab,
    initialRoute: AppRoute,
    useNativeNavigation: Boolean,
    useNativeTabBar: Boolean,
    useTabletFloatingTabBar: Boolean,
    ownsAppRuntime: Boolean,
    bypassAppGate: Boolean,
    renderMainContent: Boolean,
    onNavigate: ((AppRoute, launchSingleTop: Boolean) -> Unit)?,
    onGoBack: (() -> Unit)?,
    onReplace: ((AppRoute) -> Unit)?,
    onActivate: ((AppScreenTab) -> Unit)?,
    onAppReady: ((Boolean) -> Unit)?,
    onMainContentMountChanged: ((Boolean) -> Unit)?,
    onMainContentVisibleChanged: ((Boolean) -> Unit)?,
    onTabTitles: ((home: String, search: String, library: String, profile: String, switchProfile: String, addProfile: String) -> Unit)?,
    nativeProfileSwitcherController: NativeProfileSwitcherController?,
    appGateController: AppGateController?,
) {
    rememberPreloadedWordmark(launchWordmarkIcon)
    if (bypassAppGate) {
        MainAppContent(
            initialTab = initialTab,
            initialRoute = initialRoute,
            useNativeNavigation = useNativeNavigation,
            useNativeTabBar = useNativeTabBar,
            useTabletFloatingTabBar = useTabletFloatingTabBar,
            ownsAppRuntime = ownsAppRuntime,
            onNavigate = onNavigate,
            onGoBack = onGoBack,
            onReplace = onReplace,
            onActivate = onActivate,
            onTabTitles = onTabTitles,
            appGateController = appGateController,
            onRootContentReady = appGateController?.let { controller ->
                controller::reportMainContentReady
            },
            onSwitchProfile = appGateController?.let { controller ->
                controller::requestProfileSelection
            } ?: {},
        )
        return
    }

    LaunchedEffect(Unit) {
        if (!ownsAppRuntime) return@LaunchedEffect
        AuthRepository.initialize()
    }

    LaunchedEffect(Unit) {
        if (!ownsAppRuntime) return@LaunchedEffect
        NetworkStatusRepository.ensureStarted()
        MemberAccessRepository.ensureStarted()
        ProfileRepository.loadCachedProfiles()
        AvatarRepository.fetchAvatars()
    }

    val authState by AuthRepository.state.collectAsStateWithLifecycle()
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileAvatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    val networkStatusUiState by remember {
        NetworkStatusRepository.uiState
    }.collectAsStateWithLifecycle()

    LaunchedEffect(authState) {
        if (!ownsAppRuntime) return@LaunchedEffect
        DeviceSessionRegistration.registerIfAuthenticated(force = true)
    }

    LaunchedEffect(
        profileState.activeProfile?.profileIndex,
        profileState.activeProfile?.name,
        profileState.activeProfile?.avatarColorHex,
        profileState.activeProfile?.avatarId,
        profileState.activeProfile?.avatarUrl,
        profileAvatars,
    ) {
        val activeProfile = profileState.activeProfile
        val avatarItem = activeProfile?.avatarId?.let { avatarId ->
            profileAvatars.find { it.id == avatarId }
        }
        NativeTabBridge.publishProfileTabIcon(
            name = activeProfile?.name,
            avatarColorHex = activeProfile?.avatarColorHex,
            avatarImageUrl = activeProfile?.let { profileAvatarImageUrl(it, avatarItem) },
            avatarBackgroundColorHex = avatarItem?.bgColor,
        )
    }

    var gateScreen by rememberSaveable { mutableStateOf(AppGateScreen.Loading.name) }
    var editingProfile by remember { mutableStateOf<NuvioProfile?>(null) }
    var startupUnlockProfileIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var autoSkipProfileSelection by rememberSaveable { mutableStateOf(false) }
    var profileSelectionLoading by rememberSaveable { mutableStateOf(false) }
    var pendingProfileIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var chosenProfileIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    val profileSwitch = remember { ProfileSwitch() }
    var switchedFrom by remember { mutableStateOf<Rect?>(null) }
    var profilePreload by remember { mutableStateOf<Job?>(null) }
    var skipProfileSelectionEnterAnimation by remember { mutableStateOf(false) }
    var mainContentStarted by rememberSaveable { mutableStateOf(false) }
    var renderedContentReady by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val externalMainContentReady = if (!renderMainContent && appGateController != null) {
        val ready by appGateController.mainContentReady.collectAsStateWithLifecycle()
        ready
    } else {
        false
    }

    fun startProfileSelection(profileIndex: Int) {
        pendingProfileIndex = profileIndex
        ThemeSettingsRepository.applyProfileTheme(profileIndex)
        profilePreload = scope.launch { ProfileRepository.preload(profileIndex) }
    }

    fun reportAppReady(ready: Boolean) {
        appGateController?.reportAppReady(ready)
        onAppReady?.invoke(ready)
    }

    LaunchedEffect(gateScreen, onAppReady) {
        if (gateScreen != AppGateScreen.Main.name) {
            reportAppReady(false)
        }
    }

    LaunchedEffect(gateScreen, renderMainContent, onMainContentMountChanged) {
        if (renderMainContent) return@LaunchedEffect
        when (gateScreen) {
            AppGateScreen.Main.name -> {
                mainContentStarted = true
                onMainContentMountChanged?.invoke(true)
            }
            AppGateScreen.Loading.name,
            AppGateScreen.Auth.name,
            -> {
                mainContentStarted = false
                appGateController?.reportMainContentReady(false)
                onMainContentMountChanged?.invoke(false)
            }
            else -> onMainContentMountChanged?.invoke(mainContentStarted)
        }
    }

    LaunchedEffect(appGateController, renderMainContent) {
        if (renderMainContent) return@LaunchedEffect
        appGateController?.profileSelectionRequests?.collect {
            autoSkipProfileSelection = false
            chosenProfileIndex = null
            profileSelectionLoading = false
            skipProfileSelectionEnterAnimation = true
            gateScreen = AppGateScreen.ProfileSelection.name
        }
    }

    LaunchedEffect(nativeProfileSwitcherController, appGateController, renderMainContent) {
        if (renderMainContent || appGateController == null) return@LaunchedEffect
        nativeProfileSwitcherController?.requestedManageProfiles?.collect {
            appGateController.requestProfileSelection()
        }
    }

    LaunchedEffect(nativeProfileSwitcherController, appGateController, renderMainContent) {
        if (renderMainContent || appGateController == null) return@LaunchedEffect
        nativeProfileSwitcherController?.selectedProfileIndices?.collect { profileIndex ->
            if (profileIndex == ProfileRepository.state.value.activeProfile?.profileIndex) return@collect
            val profile = ProfileRepository.state.value.profiles
                .firstOrNull { it.profileIndex == profileIndex }
                ?: return@collect
            autoSkipProfileSelection = false
            profileSelectionLoading = true
            skipProfileSelectionEnterAnimation = true
            startProfileSelection(profile.profileIndex)
        }
    }

    LaunchedEffect(externalMainContentReady, renderMainContent) {
        if (!renderMainContent && externalMainContentReady) {
            profileSelectionLoading = false
        }
    }

    LaunchedEffect(
        renderMainContent,
        gateScreen,
        externalMainContentReady,
        onMainContentVisibleChanged,
    ) {
        if (!renderMainContent) {
            onMainContentVisibleChanged?.invoke(
                gateScreen == AppGateScreen.Main.name && externalMainContentReady,
            )
        }
    }

    fun selectProfile(profile: NuvioProfile, sync: Boolean) {
        if (!renderMainContent) {
            appGateController?.beginContentReload()
        }
        ProfileRepository.selectProfile(profile.profileIndex)
        if (sync) {
            SyncManager.pullAllForProfile(profile.profileIndex)
        }
    }

    fun completeProfileSelection() {
        val profileIndex = pendingProfileIndex ?: return
        scope.launch {
            profilePreload?.join()
            if (pendingProfileIndex != profileIndex) return@launch
            pendingProfileIndex = null
            profilePreload = null
            val profile = ProfileRepository.state.value.profiles
                .firstOrNull { it.profileIndex == profileIndex }
            if (profile == null) {
                ThemeSettingsRepository.onProfileChanged()
                profileSelectionLoading = false
                chosenProfileIndex = null
                return@launch
            }
            selectProfile(profile, sync = authState is AuthState.Authenticated)
            gateScreen = AppGateScreen.Main.name
            // Home was there all along when the profile was changed from the dock.
            if (renderedContentReady) profileSelectionLoading = false
            if (!renderMainContent) {
                onActivate?.invoke(AppScreenTab.Home)
            }
        }
    }

    fun handleRememberedStartup(profiles: List<NuvioProfile>, sync: Boolean): Boolean {
        val state = ProfileRepository.state.value
        when (val startup = rememberedStartup(
            profiles, state.rememberLastProfileEnabled && !(profiles.size == 1 && state.askWhoIsWatching),
            state.hasEverSelectedProfile, ProfileRepository.activeProfileId,
        )) {
            RememberedStartup.None -> {
                startupUnlockProfileIndex = null
                return false
            }
            is RememberedStartup.Enter -> {
                startupUnlockProfileIndex = null
                selectProfile(startup.profile, sync)
                gateScreen = AppGateScreen.Main.name
                autoSkipProfileSelection = false
            }
            is RememberedStartup.Unlock -> {
                startupUnlockProfileIndex = startup.profile.profileIndex
                autoSkipProfileSelection = true
                gateScreen = AppGateScreen.ProfileSelection.name
            }
        }
        return true
    }

    var guestProfileJob by remember { mutableStateOf<Job?>(null) }

    fun enterProfileGate(profiles: List<NuvioProfile>, syncOnEnter: Boolean) {
        if (guestProfileJob?.isActive == true) return
        profileSelectionLoading = false
        if (pendingProfileIndex == null) chosenProfileIndex = null
        if (profiles.isEmpty()) {
            if (guestSkipsProfileGate(authState, ServerConfigurationRepository.active.value)) {
                // Without an account server a guest goes straight to Home with a default local profile; never flash
                // "Who's watching?". With one (Alpha's public config) the gate below is Alpha's, unchanged.
                gateScreen = AppGateScreen.Loading.name
                guestProfileJob = scope.launch {
                    val guestProfile = runCatching { ProfileRepository.ensureGuestDefaultProfile() }.getOrNull()
                    ensureActive()
                    if (gateScreen != AppGateScreen.Loading.name) return@launch
                    if (guestProfile != null) {
                        selectProfile(guestProfile, sync = false)
                        gateScreen = AppGateScreen.Main.name
                    } else {
                        autoSkipProfileSelection = true
                        gateScreen = AppGateScreen.ProfileSelection.name
                    }
                }
                return
            }
            autoSkipProfileSelection = true
            gateScreen = AppGateScreen.ProfileSelection.name
            return
        }

        if (handleRememberedStartup(profiles, syncOnEnter)) return

        autoSkipProfileSelection = true
        if (profiles.size == 1) {
            val onlyProfile = profiles.first()
            if (onlyProfile.pinEnabled || ProfileRepository.state.value.askWhoIsWatching) {
                gateScreen = AppGateScreen.ProfileSelection.name
                return
            }
            selectProfile(onlyProfile, sync = syncOnEnter)
            gateScreen = AppGateScreen.Main.name
            autoSkipProfileSelection = false
        } else {
            gateScreen = AppGateScreen.ProfileSelection.name
        }
    }

    // The downloads were opened without knowing whose device this is. Once the people are known, it asks as on every start.
    var openedForDownloads by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(authState, networkStatusUiState.condition, profileState.profiles) {
        val cachedProfiles = profileState.profiles
        val hasCachedProfileAccess =
            cachedProfiles.isNotEmpty() &&
                authState !is AuthState.Authenticated
        val allowCachedProfileAccess =
            hasCachedProfileAccess &&
                (
                    networkStatusUiState.condition != NetworkCondition.Online ||
                        gateScreen != AppGateScreen.Auth.name
                )

        when (authState) {
            is AuthState.Loading -> {
                if (openedForDownloads) {
                    // An old sign-in is still being renewed. A film from the downloads plays on until it is known who this is.
                } else if (hasCachedProfileAccess) {
                    enterProfileGate(cachedProfiles, syncOnEnter = false)
                } else {
                    gateScreen = AppGateScreen.Loading.name
                }
            }
            is AuthState.Unauthenticated -> {
                openedForDownloads = false
                if (allowCachedProfileAccess) {
                    enterProfileGate(cachedProfiles, syncOnEnter = false)
                } else {
                    ProfileRepository.clearInMemory()
                    profileSelectionLoading = false
                    gateScreen = AppGateScreen.Auth.name
                }
            }
            is AuthState.Authenticated -> {
                val authenticatedState = authState as AuthState.Authenticated
                ProfileRepository.ensureLoaded(authenticatedState.userId)
                if (gateScreen == AppGateScreen.Loading.name || gateScreen == AppGateScreen.Auth.name) {
                    enterProfileGate(ProfileRepository.state.value.profiles, syncOnEnter = true)
                }
            }
        }
    }

    LaunchedEffect((authState as? AuthState.Authenticated)?.userId) {
        val authenticatedState = authState as? AuthState.Authenticated ?: return@LaunchedEffect
        ProfileRepository.ensureLoaded(authenticatedState.userId)
        ProfileRepository.pullProfiles()
    }

    LaunchedEffect(
        gateScreen,
        autoSkipProfileSelection,
        profileState.profiles,
        profileState.hasEverSelectedProfile,
        profileState.rememberLastProfileEnabled,
        profileState.activeProfile?.profileIndex,
        profileState.activeProfile?.pinEnabled,
    ) {
        if (
            autoSkipProfileSelection &&
            gateScreen == AppGateScreen.ProfileSelection.name
        ) {
            if (handleRememberedStartup(profileState.profiles, sync = true)) return@LaunchedEffect

            if (profileState.profiles.size != 1) return@LaunchedEffect

            val onlyProfile = profileState.profiles.first()
            if (onlyProfile.pinEnabled || profileState.askWhoIsWatching) return@LaunchedEffect

            selectProfile(onlyProfile, sync = true)
            gateScreen = AppGateScreen.Main.name
            autoSkipProfileSelection = false
        }
    }

    val outOfReach = networkStatusUiState.condition == NetworkCondition.NoInternet || networkStatusUiState.condition == NetworkCondition.ServersUnreachable
    val account = authState as? AuthState.Authenticated
    // Someone who is signed in, on a device that knows none of their profiles yet and can't ask for them.
    val nothingSaved = outOfReach && profileState.profiles.isEmpty() &&
        (authState is AuthState.Loading || account != null && !account.isAnonymous) &&
        (gateScreen == AppGateScreen.Loading.name || gateScreen == AppGateScreen.ProfileSelection.name && autoSkipProfileSelection)
    LaunchedEffect(networkStatusUiState.condition, account?.userId) {
        // It goes on by itself once the network is back.
        if (ownsAppRuntime && account != null && networkStatusUiState.condition == NetworkCondition.Online && profileState.profiles.isEmpty()) ProfileRepository.pullProfiles()
    }
    LaunchedEffect(openedForDownloads, profileState.profiles, account?.userId) {
        if (!openedForDownloads || account == null || profileState.profiles.isEmpty()) return@LaunchedEffect
        // A film that plays goes on to its end; nothing but the downloads can be seen until then.
        PlayerStreamsRepository.openPlayers.first { it == 0 }
        openedForDownloads = false
        enterProfileGate(profileState.profiles, syncOnEnter = true)
    }
    val downloads by DownloadsRepository.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(nothingSaved) { if (nothingSaved) DownloadsRepository.ensureLoaded() }
    val trouble = if (!nothingSaved) null else OpeningTrouble(
        serversOnly = networkStatusUiState.condition == NetworkCondition.ServersUnreachable,
        onOpenDownloads = if (downloads.items.none { it.status == DownloadStatus.Completed }) null else {
            {
                ProfileRepository.selectProfile(ProfileRepository.activeProfileId)
                autoSkipProfileSelection = false
                openedForDownloads = true
                gateScreen = AppGateScreen.Main.name
            }
        },
        onTryAgain = { NetworkStatusRepository.requestRefresh(force = true) },
    )

    val mainContentReady = if (renderMainContent) renderedContentReady else externalMainContentReady
    val launchScreenVisible = when (gateScreen) {
        AppGateScreen.Loading.name, AppGateScreen.ProfileSelection.name -> true
        AppGateScreen.Main.name -> profileSelectionLoading || !mainContentReady
        else -> false
    }
    val launchScreenState = remember {
        MutableTransitionState(launchScreenVisible)
    }
    launchScreenState.targetState = launchScreenVisible
    val launchCovers = remember { { launchScreenState.currentState || launchScreenState.targetState } }
    var launchScreenShowsProfiles by remember { mutableStateOf(false) }
    if (launchScreenVisible) {
        launchScreenShowsProfiles =
            chosenProfileIndex != null ||
                gateScreen == AppGateScreen.ProfileSelection.name && !profileSelectionLoading && !nothingSaved
    }

    LaunchedEffect(
        renderMainContent,
        gateScreen,
        externalMainContentReady,
        profileSelectionLoading,
        launchScreenState.currentState,
        launchScreenState.isIdle,
        onAppReady,
    ) {
        if (launchScreenState.isIdle && !launchScreenState.currentState) {
            chosenProfileIndex = null
            switchedFrom = null
        }
        if (renderMainContent) return@LaunchedEffect
        val launchScreenHidden = launchScreenState.isIdle && !launchScreenState.currentState
        reportAppReady(
            gateScreen == AppGateScreen.Main.name &&
                externalMainContentReady &&
                !profileSelectionLoading &&
                launchScreenHidden,
        )
    }

    val showAuth = gateScreen == AppGateScreen.Auth.name
    val fromLink = LocalOpening.current.fromLink
    var openingSkipped by remember { mutableStateOf(fromLink) }
    // Not when the picker is left without a choice.
    val opensHome = chosenProfileIndex != null || !launchScreenShowsProfiles && !showAuth
    val homeOpens = launchScreenState.currentState && !launchScreenState.targetState && opensHome
    PlatformBackHandler(enabled = homeOpens && !openingSkipped) { openingSkipped = true }
    Box(
        modifier = Modifier.fillMaxSize().onTouch { if (homeOpens) openingSkipped = true },
    ) {
        AnimatedContent(
            targetState = gateScreen,
            modifier = Modifier.underFirstTheme(gateScreen == AppGateScreen.Main.name).openingWith(profileSwitch),
            label = "app_gate",
            transitionSpec = {
                val enter = if (targetState == AppGateScreen.Main.name) {
                    EnterTransition.None
                } else {
                    fadeIn(FoldMotion.fade()) + scaleIn(FoldMotion.travel(), FoldMotion.RecedeScale)
                }
                enter.togetherWith(fadeOut(FoldMotion.fade()))
            },
        ) { currentGate ->
            when (currentGate) {
                AppGateScreen.Loading.name,
                AppGateScreen.ProfileSelection.name,
                -> SkinDarkPage {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.nuvio.colors.background),
                    )
                }
                AppGateScreen.Auth.name -> SkinDarkPage {
                    FoldPageGlass {
                        AuthScreen(
                            modifier = Modifier
                                .fillMaxSize()
                                .foldScreenBackground(MaterialTheme.nuvio.colors.background)
                                .padding(LocalVerticalBarPadding.current),
                        )
                    }
                }
                AppGateScreen.ProfileEdit.name -> SkinDarkPage {
                    val backSwipe = rememberBackSwipe(
                        enabled = gateScreen == AppGateScreen.ProfileEdit.name,
                        onBack = { gateScreen = AppGateScreen.ProfileSelection.name },
                    )
                    FoldPageGlass {
                        ProfileEditScreen(
                            profile = editingProfile,
                            onBack = { gateScreen = AppGateScreen.ProfileSelection.name },
                            onSaved = { gateScreen = AppGateScreen.ProfileSelection.name },
                            modifier = Modifier.fillMaxSize().recedeWithBack(backSwipe),
                        )
                    }
                }
                AppGateScreen.Main.name -> {
                    if (renderMainContent) CompositionLocalProvider(LocalLaunchCovers provides launchCovers, LocalProfileSwitch provides profileSwitch) {
                        DisposableEffect(Unit) {
                            onDispose { renderedContentReady = false }
                        }
                        // It stays as it is while it fades out. For anyone it knows later, the app starts anew.
                        var onlyDownloads by remember { mutableStateOf(openedForDownloads) }
                        if (gateScreen == AppGateScreen.Main.name) onlyDownloads = openedForDownloads
                        key(onlyDownloads) { MainAppContent(
                            initialTab = initialTab,
                            initialRoute = initialRoute,
                            useNativeNavigation = useNativeNavigation,
                            useNativeTabBar = useNativeTabBar,
                            useTabletFloatingTabBar = useTabletFloatingTabBar,
                            ownsAppRuntime = ownsAppRuntime,
                            onLeaveDownloads = if (!onlyDownloads) null else {
                                {
                                    openedForDownloads = false
                                    autoSkipProfileSelection = true
                                    gateScreen = if (account == null) AppGateScreen.Loading.name else AppGateScreen.ProfileSelection.name
                                }
                            },
                            onNavigate = onNavigate,
                            onGoBack = onGoBack,
                            onReplace = onReplace,
                            onActivate = onActivate,
                            onTabTitles = onTabTitles,
                            appGateController = appGateController,
                            onRootContentReady = { ready ->
                                renderedContentReady = ready
                                if (ready && pendingProfileIndex == null) {
                                    profileSelectionLoading = false
                                }
                                onAppReady?.invoke(
                                    ready && gateScreen == AppGateScreen.Main.name,
                                )
                            },
                            onSwitchProfile = {
                                autoSkipProfileSelection = false
                                profileSelectionLoading = false
                                chosenProfileIndex = null
                                skipProfileSelectionEnterAnimation = false
                                gateScreen = AppGateScreen.ProfileSelection.name
                            },
                            onProfileChosen = { profile ->
                                skipProfileSelectionEnterAnimation = false
                                switchedFrom = profileSwitch.chosenAt
                                profileSelectionLoading = true
                                chosenProfileIndex = profile.profileIndex
                                startProfileSelection(profile.profileIndex)
                            },
                        ) }
                    }
                }
            }
        }

        if (renderMainContent && gateScreen == AppGateScreen.Main.name) FirstThemePage()

        androidx.compose.animation.AnimatedVisibility(
            visibleState = launchScreenState,
            enter = if (skipProfileSelectionEnterAnimation) {
                EnterTransition.None
            } else {
                fadeIn(FoldMotion.fade())
            },
            exit = if (showAuth) fadeOut(FoldMotion.fade()) else ExitTransition.None,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(NuvioTokens.Z.dialog),
        ) {
            val leaving = transition.animateFloat({ FoldMotion.reveal() }, label = "launch_leaving") {
                if (it == EnterExitState.PostExit) 1f else 0f
            }
            // Home opens from the chosen orb or the logo; a touch, which is Home's already, ends the movement.
            if (opensHome) DisposableEffect(Unit) {
                profileSwitch.opening = { if (openingSkipped) 1f else leaving.value }
                onDispose {
                    profileSwitch.opening = null
                    openingSkipped = false
                }
            }
            LaunchScreen(
                profile = pendingProfileIndex
                    ?.let { index -> profileState.profiles.firstOrNull { it.profileIndex == index } }
                    ?: profileState.activeProfile
                    ?: profileState.profiles.firstOrNull(),
                backdropVisible = !showAuth && launchScreenShowsProfiles,
                showProfiles = launchScreenShowsProfiles,
                onLoadingShown = ::completeProfileSelection,
                profileChosen = chosenProfileIndex != null,
                switching = switchedFrom != null,
                leaving = { if (openingSkipped) 1f else leaving.value },
                corner = profileSwitch::cornerBounds,
                trouble = trouble,
                modifier = Modifier.fillMaxSize(),
            ) {
                switchedFrom?.let { from ->
                    profileState.profiles.firstOrNull { it.profileIndex == chosenProfileIndex }?.let { SwitchedAvatar(it, from) }
                    return@LaunchScreen
                }
                val onBack: (() -> Unit)? = if (!autoSkipProfileSelection) {
                    {
                        skipProfileSelectionEnterAnimation = false
                        gateScreen = AppGateScreen.Main.name
                    }
                } else {
                    null
                }
                val backSwipe = rememberBackSwipe(
                    enabled = onBack != null && gateScreen == AppGateScreen.ProfileSelection.name && !profileSelectionLoading,
                    onBack = { onBack?.invoke() },
                )
                ProfileSelectionScreen(
                    onProfileSelected = { profile ->
                        if (
                            !profileSelectionLoading && chosenProfileIndex == null &&
                            (autoSkipProfileSelection || profile.profileIndex != ProfileRepository.state.value.activeProfile?.profileIndex)
                        ) {
                            profileSelectionLoading = true
                            skipProfileSelectionEnterAnimation = false
                            startupUnlockProfileIndex = null
                            chosenProfileIndex = profile.profileIndex
                            startProfileSelection(profile.profileIndex)
                        }
                    },
                    onEditProfile = { profile ->
                        editingProfile = profile
                        skipProfileSelectionEnterAnimation = false
                        gateScreen = AppGateScreen.ProfileEdit.name
                    },
                    onAddProfile = {
                        editingProfile = null
                        skipProfileSelectionEnterAnimation = false
                        gateScreen = AppGateScreen.ProfileEdit.name
                    },
                    startupUnlockProfileIndex = startupUnlockProfileIndex,
                    chosenProfileIndex = chosenProfileIndex,
                    // The picker is still there, unseen, while Home opens over it.
                    interactionEnabled = !profileSelectionLoading && chosenProfileIndex == null,
                    onBack = onBack,
                    activeProfileIndex = if (autoSkipProfileSelection) null else profileState.activeProfile?.profileIndex,
                    modifier = Modifier.fillMaxSize().recedeWithBack(backSwipe),
                )
            }
        }
    }
}
