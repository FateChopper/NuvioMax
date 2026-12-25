package com.nuvio.app.features.media

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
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
import java.io.ByteArrayInputStream
import kotlinx.serialization.json.Json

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
        // The answer is written as JSON.
        state.onSongName = { found ->
            page.evaluateJavascript(YouTube.SongName) { answer -> found(runCatching { Json.decodeFromString<String>(answer) }.getOrDefault("")) }
        }
        onDispose {
            state.onSongName = { it("") }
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
