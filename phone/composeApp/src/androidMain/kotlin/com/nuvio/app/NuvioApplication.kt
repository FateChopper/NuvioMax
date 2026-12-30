package com.nuvio.app

import com.nuvio.app.foldable.art.FoldArtInterceptor
import com.nuvio.app.foldable.art.foldArt
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.os.Build
import android.util.Log
import androidx.work.Configuration
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.cachecontrol.CacheControlCacheStrategy
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.nuvio.app.core.crash.AndroidCrashRecord
import com.nuvio.app.core.crash.crashRecord
import com.nuvio.app.core.network.NetworkErrorInterceptor
import com.nuvio.app.core.poster.CustomPosterFallbackInterceptor
import com.nuvio.app.core.rust.AndroidRustEngine
import com.nuvio.app.core.rust.rustEngine
import com.nuvio.app.foldable.onscreen.AndroidFaceReader
import com.nuvio.app.features.aisearch.TitlePool
import com.nuvio.app.foldable.onscreen.faceReader
import com.nuvio.app.features.servers.plex.PlexArtworkInterceptor
import com.nuvio.app.features.servers.silo.SiloArtworkInterceptor
import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.foldable.AppDns
import com.nuvio.app.foldable.LauncherShortcuts
import com.nuvio.app.foldable.ResumeWidget
import com.nuvio.app.foldable.SecureDnsStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.app_brand_name
import okhttp3.Dispatcher
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Custom Application class that implements [SingletonImageLoader.Factory] to guarantee
 * the Coil ImageLoader (with [CustomPosterFallbackInterceptor]) is created before any
 * image request. Without this, Coil's auto-init ContentProvider creates the singleton
 * before MainActivity.onCreate, and interceptors registered later are ignored.
 */
class NuvioApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {

    /** On a phone with nothing free WorkManager can't open its list, and would end the app for it. It tries again at the next start. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setInitializationExceptionHandler { Log.w("NuvioApplication", "WorkManager can't open its list", it) }
            .build()

    override fun onCreate() {
        super.onCreate()
        crashRecord = AndroidCrashRecord(this).also { it.install() }
        rustEngine = AndroidRustEngine.load()
        faceReader = rustEngine?.let { AndroidFaceReader(this, it) }
        SecureDnsStorage.initialize(this)
        LauncherShortcuts.initialize(this)
        ResumeWidget.initialize(this)
        // It takes up again what a stopped app had left. Off the main thread, as it opens a database.
        thread(name = "work-manager") { runCatching { WorkManager.getInstance(this) } }
    }

    // A background download can start the process without ever displaying a poster.
    // Never construct the image loader in response to a request to release memory.
    @Volatile private var artworkLoader: ImageLoader? = null

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) TitlePool.rest()
        val cache = artworkLoader?.memoryCache ?: return
        artworkCacheTarget(level, cache.maxSize)?.let { cache.trimToSize(it) }
    }

    private companion object {
        /** From one server. Nearly all posters come from the same one, and OkHttp's own limit of 5 has a full page wait in line. */
        const val PicturesAtOnce = 20
    }

    private val artworkClient by lazy {
        val lowRam = getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        HttpClient(OkHttp) {
            engine {
                config {
                    dns(AppDns)
                    // Keep OkHttp's smaller default on low-RAM devices during poster-heavy transitions.
                    if (!lowRam) dispatcher(Dispatcher().apply { maxRequestsPerHost = PicturesAtOnce })
                }
                addInterceptor(NetworkErrorInterceptor())
            }
        }
    }

    private val firstScreenStarted = AtomicBoolean()

    /**
     * Makes what the first screen needs on other cores while the activity is still being set up: the client for pictures, of which
     * the first takes long to make, and tables that only hold data (the settings reader, the themes and the texts).
     */
    fun prepareFirstScreen() {
        // Activity recreation reuses the process's client and resource tables.
        if (!firstScreenStarted.compareAndSet(false, true)) return
        thread(name = "artwork-client") { runCatching { artworkClient } }
        thread(name = "first-screen") {
            runCatching {
                Json.parseToJsonElement("""{"":[true]}""")
                Skins.all
                Res.string.app_brand_name
            }
        }
    }

    override fun newImageLoader(context: android.content.Context): ImageLoader {
        return ImageLoader.Builder(context)
            .crossfade(true)
            .foldArt(context)
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .components {
                add(CustomPosterFallbackInterceptor())
                add(PlexArtworkInterceptor())
                add(SiloArtworkInterceptor())
                add(FoldArtInterceptor())
                add(SvgDecoder.Factory())
                add(
                    KtorNetworkFetcherFactory(
                        httpClient = { artworkClient },
                        cacheStrategy = { CacheControlCacheStrategy() },
                    ),
                )
                if (Build.VERSION.SDK_INT >= 28) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
            .also { artworkLoader = it }
    }
}

// UI_HIDDEN alone is not a memory warning. The running levels apply on older Android releases.
@Suppress("DEPRECATION")
internal fun artworkCacheTarget(level: Int, maxSize: Long): Long? = when {
    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
        level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> 0L
    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
        level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> maxSize / 4
    else -> null
}
