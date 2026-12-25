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
    internal var onSongName: (found: (String) -> Unit) -> Unit = { it("") }

    fun back() = onBack()

    fun reload() = onReload()

    /** What to call the page when it is kept. YouTube Music does not name the song in its title, only in its player. */
    fun name(found: (String) -> Unit) {
        val shown = title.ifEmpty { site.label }
        if (YouTube.isMusic(url) && YouTube.videoId(url) != null) onSongName { found(it.trim().ifEmpty { shown }) } else found(shown)
    }
}

/** The page itself. It is paused while this screen is not in front. */
@Composable
internal expect fun SiteBrowser(state: SiteBrowserState, modifier: Modifier)
