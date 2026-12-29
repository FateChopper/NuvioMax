package com.nuvio.app.features.media

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal actual suspend fun clearSites(): Boolean {
    val done = CompletableDeferred<Boolean>()
    clear(done::complete)
    return withTimeoutOrNull(MostWaitMs) { done.await() } == true
}

internal actual fun startClearingSites() = clear {}

private fun clear(onDone: (cleared: Boolean) -> Unit) {
    Handler(Looper.getMainLooper()).post {
        // Fails when Android's WebView is missing, or away for a moment while it is updated.
        runCatching {
            WebStorage.getInstance().deleteAllData()
            // The cache is shared by all views, but only a view can clear it.
            AudioEngine.appContext?.let { context ->
                WebView(context).run {
                    clearCache(true)
                    destroy()
                }
            }
            CookieManager.getInstance().run {
                removeAllCookies {
                    flush()
                    onDone(true)
                }
            }
        }.onFailure { error ->
            Log.w("NuvioSites", "Unable to clear the sites' data", error)
            onDone(false)
        }
    }
}

private const val MostWaitMs = 3_000L
