package com.nuvio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadsScreen
import com.nuvio.app.features.downloads.OnlyDownloads
import com.nuvio.app.navigation.AppRoute
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.DownloadShowRoute
import com.nuvio.app.navigation.DownloadsRoute
import com.nuvio.app.navigation.NuvioNavigator
import com.nuvio.app.navigation.PlayerRoute

@Composable
internal fun DownloadsDestination(
    route: DownloadsRoute,
    navController: NuvioNavigator,
    useNativeNavigation: Boolean,
    onOpenDownload: (DownloadItem) -> Unit,
    showsDetails: Boolean = true,
) {
    val onBack = rememberGuardedPopBackStack(navController, route)
    DownloadsScreen(
        onBack = onBack,
        onOpenDownload = onOpenDownload,
        onOpenDetails = if (showsDetails) navController::openDownloadDetails else null,
        onNavigateToShow = if (useNativeNavigation) {
            { showId, title -> navController.navigate(DownloadShowRoute(showId, title)) { launchSingleTop = true } }
        } else {
            null
        },
    )
}

@Composable
internal fun DownloadShowDestination(
    route: DownloadShowRoute,
    navController: NuvioNavigator,
    onOpenDownload: (DownloadItem) -> Unit,
    showsDetails: Boolean = true,
) {
    val onBack = rememberGuardedPopBackStack(navController, route)
    DownloadsScreen(
        onBack = onBack,
        onOpenDownload = onOpenDownload,
        onOpenDetails = if (showsDetails) navController::openDownloadDetails else null,
        initialShowId = route.showId,
        onBackFromShow = onBack,
    )
}

internal fun NuvioNavigator.openDownloadDetails(item: DownloadItem) {
    navigate(
        DetailRoute(
            type = item.parentMetaType,
            id = item.parentMetaId,
            title = item.title,
        ),
    ) { launchSingleTop = true }
}

/** The downloads, one show's downloads, and what plays them. */
internal val AppRoute.isAboutDownloads: Boolean
    get() = this is DownloadsRoute || this is DownloadShowRoute || this is PlayerRoute

/** Opens the downloads, lets nothing else be played meanwhile, and calls [onLeave] once they are gone. */
@Composable
internal fun OnlyTheDownloads(navController: NuvioNavigator, title: String, onLeave: () -> Unit) {
    var opened by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(Unit) {
        OnlyDownloads.active = true
        onDispose { OnlyDownloads.active = false }
    }
    val shown = navController.currentRoute?.isAboutDownloads == true
    LaunchedEffect(shown) {
        when {
            shown -> Unit
            opened -> onLeave()
            else -> {
                opened = true
                navController.navigate(DownloadsRoute(title))
            }
        }
    }
}

/** In place of the tabs while only the downloads may be seen, so that a back swipe shows nothing of them either. */
@Composable
internal fun NothingUnderTheDownloads() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.nuvio.colors.background))
}
