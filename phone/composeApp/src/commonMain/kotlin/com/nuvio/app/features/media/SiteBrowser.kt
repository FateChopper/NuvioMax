package com.nuvio.app.features.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/** What the page shows now, and a way to steer it. */
@Stable
internal class SiteBrowserState(val site: VideoSite, val startUrl: String, val blockAds: Boolean) {
    var url by mutableStateOf(startUrl)
    var title by mutableStateOf("")
    var loading by mutableStateOf(true)
    var failed by mutableStateOf(false)
    var canGoBack by mutableStateOf(false)

    /** A video fills the whole screen. */
    var fullscreen by mutableStateOf(false)

    internal var onBack: () -> Unit = {}
    internal var onReload: () -> Unit = {}

    fun back() = onBack()

    fun reload() = onReload()
}

/** The page itself. It is paused while this screen is not in front. */
@Composable
internal expect fun SiteBrowser(state: SiteBrowserState, modifier: Modifier)
