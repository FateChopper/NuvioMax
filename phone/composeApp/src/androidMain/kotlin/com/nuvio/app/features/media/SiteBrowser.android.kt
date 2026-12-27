package com.nuvio.app.features.media

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.player.AndroidPlayerNowPlayingController
import com.nuvio.app.features.player.PlayerNowPlayingInfo
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import java.io.ByteArrayInputStream

@Composable
internal actual fun SiteBrowser(state: SiteBrowserState, modifier: Modifier) {
    var generation by remember { mutableIntStateOf(0) }
    // The system may end the page's process to free memory. The page then needs a new view.
    key(generation) { SitePage(state, modifier, onGone = { generation++ }) }
}

@Composable
private fun SitePage(state: SiteBrowserState, modifier: Modifier, onGone: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val fullscreen = remember(activity) { VideoFullscreen(activity, state) }
    val page = remember {
        // Android's WebView is an app of its own, which can be missing, or away for a moment while it is updated.
        runCatching { WebView(context) }.getOrNull()?.apply {
            setUp()
            webChromeClient = PageChrome(state, fullscreen)
            webViewClient = PageLinks(state, onGone)
            if (state.blockAds) blockAds(state.site)
            loadUrl(state.url)
        }
    }
    if (page == null) {
        LaunchedEffect(Unit) {
            state.loading = false
            state.failed = true
            state.onReload = {
                state.failed = false
                state.loading = true
                onGone()
            }
        }
        return
    }
    DisposableEffect(page) {
        state.onBack = {
            state.failed = false
            page.goBack()
        }
        state.onReload = {
            state.failed = false
            page.reload()
        }
        onDispose {
            state.onBack = {}
            state.onReload = {}
            fullscreen.leave()
        }
    }
    LifecycleResumeEffect(page) {
        page.onResume()
        onPauseOrDispose { page.onPause() }
    }
    AndroidView(factory = { page }, modifier = modifier, onRelease = WebView::destroy)
    PlatformBackHandler(enabled = state.canGoBack && !state.fullscreen, onBack = state::back)
    PlatformBackHandler(enabled = state.fullscreen, onBack = fullscreen::leave)
}

@SuppressLint("AddJavascriptInterface") // It hears a few numbers and does nothing else.
@Composable
internal actual fun SongVideo(state: SongVideoState, blockAds: Boolean, goesOn: Boolean, modifier: Modifier) {
    // A dead renderer cannot be reused. The existing retry button will create a fresh view.
    if (state.failed) return
    val context = LocalContext.current
    val activity = LocalActivity.current
    val site = remember { SiteBrowserState(VideoSite.YouTube, YouTube.Home, blockAds) }
    val fullscreen = remember(activity) { VideoFullscreen(activity, site) }
    val background = remember { SongBackground(context) }
    val page = remember {
        runCatching { SongPage(context) }.getOrNull()?.apply {
            setUp()
            settings.mediaPlaybackRequiresUserGesture = false
            setBackgroundColor(android.graphics.Color.BLACK)
            webChromeClient = PageChrome(site, fullscreen)
            webViewClient = PlayerLinks(site) {
                if (active) {
                    active = false
                    background.page = null
                    background.close()
                    state.onPlayerLost()
                }
            }
            val events = PlayerEvents(
                onState = { code, positionMs, durationMs ->
                    post {
                        if (!active) return@post
                        background.onState(code, positionMs, durationMs)
                        if (code == Ended) state.onEnded()
                    }
                },
                onRefused = { post { if (active) state.onRefused() } },
            )
            addJavascriptInterface(events, "nuvio")
            if (blockAds) blockAds(VideoSite.YouTube)
            // YouTube wants to know which app its player is in, and goes by this address.
            loadDataWithBaseURL("https://${context.packageName.lowercase()}/", playerPage(state.videoId.orEmpty()), "text/html", "utf-8", null)
        }
    }
    if (page == null) {
        LaunchedEffect(Unit) { state.onPlayerLost() }
        return
    }
    DisposableEffect(page) {
        background.page = page
        state.show = { id ->
            page.evaluateJavascript("play('$id')", null)
            background.onSong(state.song)
        }
        state.videoId?.let { background.onSong(state.song) }
        onDispose {
            page.active = false
            state.show = {}
            background.page = null
            background.close()
            fullscreen.leave()
        }
    }
    LaunchedEffect(page, goesOn) {
        if (!page.active) return@LaunchedEffect
        page.goesOn = goesOn
        background.allow(goesOn)
        // The page would otherwise be the first to go when memory is short.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            page.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, !goesOn)
        }
    }
    LifecycleResumeEffect(page) {
        if (page.active) page.onResume()
        onPauseOrDispose { if (page.active && !page.goesOn) page.onPause() }
    }
    // Between two songs there is nothing to hear, and the last one must not go on.
    LaunchedEffect(page, state.videoId == null) { if (page.active && state.videoId == null) page.evaluateJavascript("hush()", null) }
    AndroidView(factory = { page }, modifier = modifier, onRelease = WebView::destroy)
    PlatformBackHandler(enabled = site.fullscreen, onBack = fullscreen::leave)
}

/** A page that is not told when nobody sees it, while [goesOn]. */
private class SongPage(context: Context) : WebView(context) {
    // Checked on the main thread, including callbacks already posted by the JS bridge.
    var active = true
    var goesOn = false

    override fun onWindowVisibilityChanged(visibility: Int) = super.onWindowVisibilityChanged(if (goesOn) View.VISIBLE else visibility)
}

/** Keeps the app awake for a song with the screen off, with the system's media notification to pause it. */
private class SongBackground(private val context: Context) {
    var page: WebView? = null
    private var allowed = false
    private var song: AudioTrack? = null
    private var controller: AndroidPlayerNowPlayingController? = null
    private var awake: PowerManager.WakeLock? = null

    fun allow(allowed: Boolean) {
        this.allowed = allowed
        if (allowed) song?.let(::onSong) else close()
    }

    fun onSong(song: AudioTrack) {
        this.song = song
        if (!allowed) return
        val controller = controller ?: AndroidPlayerNowPlayingController(
            context,
            AndroidPlayerNowPlayingController.PlaybackControls(
                play = { run("player.playVideo()") },
                pause = { run("player.pauseVideo()") },
                seekTo = { run("player.seekTo(${it / 1000}, true)") },
                seekBy = { run("player.seekTo(player.getCurrentTime() + ${it / 1000}, true)") },
            ),
        ).also { controller = it }
        controller.updateMetadata(PlayerNowPlayingInfo(song.title, song.artist, song.artworkUrl))
    }

    fun onState(code: Int, positionMs: Long, durationMs: Long) {
        val controller = controller ?: return
        // Between two songs it still counts as playing, so that the phone stays awake for the next.
        val playing = code != Paused
        controller.syncPlayback(PlayerPlaybackSnapshot(isLoading = code != Playing && playing, isPlaying = playing, durationMs = durationMs, positionMs = positionMs))
        if (playing) stayAwake() else sleep()
    }

    fun close() {
        sleep()
        controller?.release()
        controller = null
    }

    private fun run(script: String) {
        page?.evaluateJavascript("if (ready) $script", null)
    }

    /** For a while only, and longer with each song. */
    @SuppressLint("WakelockTimeout")
    private fun stayAwake() {
        val lock = awake ?: context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nuvio:song").apply { setReferenceCounted(false) }.also { awake = it }
        lock.acquire(AwakeMs)
    }

    private fun sleep() {
        awake?.takeIf { it.isHeld }?.release()
    }

    private companion object {
        const val AwakeMs = 60 * 60_000L
    }
}

/** The numbers YouTube gives to what its player does. */
private const val Ended = 0
private const val Playing = 1
private const val Paused = 2

private class PlayerEvents(private val onState: (code: Int, positionMs: Long, durationMs: Long) -> Unit, private val onRefused: () -> Unit) {
    @JavascriptInterface
    fun state(code: Int, position: Double, duration: Double) = onState(code, (position * 1000).toLong(), (duration * 1000).toLong())

    @JavascriptInterface
    fun error(@Suppress("UNUSED_PARAMETER") code: Int) = onRefused()
}

/** YouTube's player for other pages, as https://developers.google.com/youtube/iframe_api_reference describes it. */
private fun playerPage(videoId: String) = """
<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>html,body,#player{margin:0;width:100%;height:100%;background:#000;overflow:hidden;border:0}</style></head><body><div id="player"></div><script>
var player, ready = false, broken = false, wanted = '$videoId';
function play(id) { wanted = id; if (ready) player.loadVideoById(id); else if (broken) nuvio.error(0); else if (window.YT && YT.Player) make(); }
function hush() { wanted = ''; if (ready) player.stopVideo(); }
function onYouTubeIframeAPIReady() { make(); }
function make() {
  if (player || !wanted) return;
  player = new YT.Player('player', { width: '100%', height: '100%', videoId: wanted,
    playerVars: { autoplay: 1, playsinline: 1, rel: 0, origin: location.origin },
    events: {
      onReady: function () { ready = true; if (!wanted) return; if (player.getVideoData().video_id !== wanted) player.loadVideoById(wanted); else player.playVideo(); },
      onStateChange: function (event) { nuvio.state(event.data, player.getCurrentTime() || 0, player.getDuration() || 0); },
      onError: function (event) { nuvio.error(event.data); }
    } });
}
</script><script src="https://www.youtube.com/iframe_api" onerror="broken = true; nuvio.error(0)"></script></body></html>
"""

/** The player stays where it is. A link that is tapped in it opens in the browser, or in YouTube's app. */
private class PlayerLinks(private val state: SiteBrowserState, private val onGone: () -> Unit) : WebViewClient() {
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onGone()
        return true
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame) return false
        if (request.hasGesture() && request.url.scheme == "https") {
            val link = android.net.Uri.parse(YouTube.plain(request.url.toString()))
            runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, link).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        return true
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (!state.blockAds || !SiteAds.isAd(request.url.host, request.url.path)) return null
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }
}

@SuppressLint("SetJavaScriptEnabled") // These sites are nothing without it, and no other site is opened here.
private fun WebView.setUp() {
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
}

/** The page's own code should find the script of [SiteAds] already there. An old WebView gets it a little later, from [PageLinks]. */
private fun WebView.blockAds(site: VideoSite) {
    val script = SiteAds.script(site) ?: return
    if (runsScriptsFirst()) WebViewCompat.addDocumentStartJavaScript(this, script, site.origins)
}

private fun runsScriptsFirst() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

private class PageLinks(private val state: SiteBrowserState, private val onGone: () -> Unit) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        if (YouTube.isMusic(url)) {
            view.loadUrl(YouTube.plain(url))
            return true
        }
        if (state.site.staysInApp(url)) return false
        // Only what the user tapped leaves the app, never what a page opens by itself.
        if (request.hasGesture() && request.url.scheme in setOf("http", "https")) {
            runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        return true
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        state.loading = true
        if (state.blockAds && !runsScriptsFirst()) SiteAds.script(state.site)?.let { view.evaluateJavascript(it, null) }
    }

    /** Called off the main thread. An ad gets an empty answer, so that the page does not wait for one. */
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (!state.blockAds || request.isForMainFrame || !SiteAds.isAd(request.url.host, request.url.path)) return null
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    override fun onPageFinished(view: WebView, url: String) {
        state.loading = false
    }

    /** Also called when the site moves on without loading a page. */
    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        state.url = url
        state.canGoBack = view.canGoBack()
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        state.failed = true
        state.loading = false
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onGone()
        return true
    }
}

private class PageChrome(private val state: SiteBrowserState, private val fullscreen: VideoFullscreen) : WebChromeClient() {
    override fun onReceivedTitle(view: WebView, title: String?) {
        state.title = state.site.title(title.orEmpty())
    }

    override fun onShowCustomView(view: View, callback: CustomViewCallback) = fullscreen.enter(view, callback)

    override fun onHideCustomView() = fullscreen.leave()
}

/** Puts a video over the whole window, as its button on the page asks. */
private class VideoFullscreen(private val activity: Activity?, private val state: SiteBrowserState) {
    private var video: View? = null
    private var callback: WebChromeClient.CustomViewCallback? = null

    /** What it was before the video, while this has changed it. */
    private var orientation: Int? = null

    fun enter(view: View, callback: WebChromeClient.CustomViewCallback) {
        val window = activity?.window
        if (window == null || video != null) return callback.onCustomViewHidden()
        video = view
        this.callback = callback
        view.keepScreenOn = true
        view.setBackgroundColor(android.graphics.Color.BLACK)
        (window.decorView as FrameLayout).addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        WindowCompat.getInsetsController(window, window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        // A phone lies on its side for a video. An open fold has room for one either way.
        if (activity.resources.configuration.smallestScreenWidthDp < 600) {
            orientation = activity.requestedOrientation
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        state.fullscreen = true
    }

    fun leave() {
        val view = video ?: return
        video = null
        (view.parent as? ViewGroup)?.removeView(view)
        activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars()) }
        orientation?.let { activity?.requestedOrientation = it }
        orientation = null
        state.fullscreen = false
        callback?.onCustomViewHidden()
        callback = null
    }
}
