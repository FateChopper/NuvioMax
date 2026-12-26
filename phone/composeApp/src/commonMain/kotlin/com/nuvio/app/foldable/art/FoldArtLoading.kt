package com.nuvio.app.foldable.art

import coil3.network.HttpException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import coil3.Image
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.maxBitmapSize
import coil3.size.Dimension
import coil3.size.Size
import kotlinx.coroutines.flow.first

/** The longest side of a decoded picture. */
private const val MaxSide = 3840

/** Widths are rounded up to this, so a card that is a little wider after a fold keeps the picture it has. */
private const val WidthStep = 256

/** A hero asks again once it has grown by this much. */
private const val GrowthStep = 64

/** The loader's part of sharp art: up to 4K, and while a picture loads in another size, the one in memory shows. */
internal fun ImageLoader.Builder.foldArt(context: PlatformContext): ImageLoader.Builder = this
    .memoryCache { FoldArtMemory(context) }
    .maxBitmapSize(Size(MaxSide, MaxSide))
    .placeholder { request ->
        (request.data as? String)?.let { foldArtInMemory(request.context, it, request.memoryCacheKeyExtras) }
    }

/** The picture at [url] in memory, the largest file first: each is kept under its own address. */
internal fun foldArtInMemory(context: PlatformContext, url: String, extras: Map<String, String> = emptyMap()): Image? {
    val memory = SingletonImageLoader.get(context).memoryCache ?: return null
    return foldArtFiles(url).firstNotNullOfOrNull { memory[MemoryCache.Key(it, extras)] }?.image
}

/**
 * Asks for pictures at the size they are drawn: rounded up to [WidthStep], and from the larger files of TMDB and Metahub
 * (Cinemeta's pictures) where the one at the address is smaller. If the larger file cannot be had, the next one is loaded.
 */
internal class FoldArtInterceptor : Interceptor {
    /** Addresses the server has no file at, so a card that comes back does not ask again. */
    private val missing = MutableStateFlow(emptySet<String>())

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val width = (chain.size.width as? Dimension.Pixels)?.px ?: return chain.proceed()
        val height = (chain.size.height as? Dimension.Pixels)?.px ?: return chain.proceed()
        val sized = chain.withSize(foldArtSize(width, height))
        val url = chain.request.data as? String ?: return sized.proceed()
        for (larger in foldArtUrls(url, width, height)) {
            if (larger == url) break
            if (larger in missing.value) continue
            val request = chain.request.newBuilder().data(larger).apply {
                // A key of the request's own names the smaller file.
                chain.request.memoryCacheKey?.let { memoryCacheKey("$it|$larger") }
                chain.request.diskCacheKey?.let { diskCacheKey(larger) }
            }.build()
            val result = sized.withRequest(request).proceed()
            if (result !is ErrorResult) return result
            if (result.isMissing()) missing.update { (if (it.size < MaxMissing) it else emptySet()) + larger }
        }
        return sized.proceed()
    }
}

private const val MaxMissing = 2_000

/** The server answered that there is no such file; a timeout or a phone without a connection says nothing about it. */
private fun ErrorResult.isMissing(): Boolean = (throwable as? HttpException)?.response?.code in setOf(404, 410)

internal fun foldArtSize(width: Int, height: Int): Size {
    if (width < WidthStep) return Size(width, height)
    val step = (width + WidthStep - 1) / WidthStep * WidthStep / width.toFloat()
    val scale = minOf(step, MaxSide / maxOf(width, height).toFloat())
    return Size((width * scale).roundToInt(), (height * scale).roundToInt())
}

private val TmdbImage = Regex("""(https://image\.tmdb\.org/t/p/)w(\d+)(/.+)""")
private const val TmdbMedium = 780

/** TMDB's smallest file that fills [width] x [height] px, never a smaller one than at [url]. Other providers' addresses stay. */
internal fun foldArtUrl(url: String, width: Int, height: Int): String {
    val (host, size, path) = TmdbImage.matchEntire(url)?.destructured ?: return url
    val offered = size.toInt()
    // The app asks for posters by w500 or less and for backdrops by w1280; the picture has to cover the box both ways.
    val aspect = if (offered > TmdbMedium) 16f / 9 else 2f / 3
    val needed = maxOf(width.toFloat(), height * aspect)
    return when {
        needed <= offered -> url
        needed <= TmdbMedium -> "${host}w$TmdbMedium$path"
        else -> "${host}original$path"
    }
}

private val MetahubImage = Regex("""(https://(?:images|live)\.metahub\.space/(poster|background)/)(small|medium|large|big)(/.+)""")

/** Metahub's files, smallest first, with the box width in px each is sharp in. Its posters end at large, its backdrops at big. */
private fun metahubSizes(kind: String): List<Pair<String, Int>> =
    if (kind == "poster") listOf("small" to 200, "medium" to 400, "large" to Int.MAX_VALUE)
    else listOf("small" to 400, "medium" to 900, "big" to Int.MAX_VALUE)

private fun metahubUrls(url: String, needed: Float): List<String>? {
    val (host, kind, size, path) = MetahubImage.matchEntire(url)?.destructured ?: return null
    val sizes = metahubSizes(kind)
    val offered = sizes.indexOfFirst { it.first == size }
    if (offered < 0) return null
    val wanted = sizes.indexOfFirst { it.second >= needed }
    return (maxOf(wanted, offered) downTo offered).map { "$host${sizes[it].first}$path" }
}

/** The files to try for [url] in a box of [width] x [height] px, the best first and [url] itself last. */
internal fun foldArtUrls(url: String, width: Int, height: Int): List<String> {
    val aspect = if ("/background/" in url) 16f / 9 else 2f / 3
    return metahubUrls(url, maxOf(width.toFloat(), height * aspect)) ?: listOf(foldArtUrl(url, width, height), url).distinct()
}

/** The addresses [foldArtUrls] may load [url] from, the largest file first. */
private fun foldArtFiles(url: String): List<String> {
    metahubUrls(url, Float.MAX_VALUE)?.let { return it }
    val (host, _, path) = TmdbImage.matchEntire(url)?.destructured ?: return listOf(url)
    return listOf("${host}original$path", "${host}w$TmdbMedium$path", url).distinct()
}

/** The box a hero's art fills, enlarged by [zoom] when it is drawn. */
@Stable
internal class FoldArtBox(private val zoom: Float) {
    private var largest by mutableStateOf(IntSize.Zero)
    private var growths by mutableIntStateOf(0)

    /** Coil sizes a picture once, for its first box. */
    @Composable
    fun request(url: String?): ImageRequest {
        val context = LocalPlatformContext.current
        return remember(url, context, growths) {
            ImageRequest.Builder(context).data(url).size {
                val box = snapshotFlow { largest }.first { it != IntSize.Zero }
                Size((box.width * zoom).toInt(), (box.height * zoom).toInt())
            }.build()
        }
    }

    /** On the picture: once its box has grown by more than a step, as on unfolding, it is asked for again, sharper. */
    fun Modifier.measured(): Modifier = onSizeChanged {
        if (largest != IntSize.Zero && it.width <= largest.width + GrowthStep && it.height <= largest.height + GrowthStep) return@onSizeChanged
        if (largest != IntSize.Zero) growths++
        largest = it
    }
}
