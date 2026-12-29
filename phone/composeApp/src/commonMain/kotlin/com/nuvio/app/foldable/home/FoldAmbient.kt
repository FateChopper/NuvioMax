package com.nuvio.app.foldable.home

import androidx.compose.runtime.remember
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.IntSize
import coil3.Image
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.nuvio.app.core.ui.BackdropFocusSampleWidth
import com.nuvio.app.core.ui.BackdropSamples
import com.nuvio.app.core.ui.SampledPixels
import com.nuvio.app.features.themestore.SkinLive
import com.nuvio.app.features.themestore.drifting
import com.nuvio.app.foldable.art.foldArtInMemory
import com.nuvio.app.foldable.glass.foldGlassEncoded
import com.nuvio.app.foldable.glass.foldGlassLuminance
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext

/** The most light allowed behind Home's hero text, where the art still shows through a little. */
internal const val HeroTextLuminance = 0.12f

/** The light of the shade that brings bright art down to that. */
private const val ShadeLuminance = 0.02f
private const val ShadeSteps = 64

private const val Saturation = 1.5f
private const val FadeMillis = 420

/** A list has to rest on a title for this long before its light is made. */
private const val RestMillis = 180L

/** What one title's art lights Home with: [ambient] fills the window, and [shadeBehindText] keeps the text on it readable. */
internal class FoldArtLight(val ambient: ImageBitmap, private val art: SampledPixels) {
    val size = IntSize(art.width, art.height)
    private val shade = foldArtShadeColor(art)

    /** The colours the moving scene takes from it. */
    val tints = artTints(art)

    /** How near each part of it is; see [artDepth]. */
    val depth: ImageBitmap = foldAmbientBitmap(artDepth(art))

    /** What to draw over the art where text covers [region] of it, in fractions of the art, to leave it no brighter than [luminance]. */
    fun shadeBehindText(region: Rect, luminance: Float): Color = shade.copy(alpha = foldArtShade(art, region, luminance))
}

/** The lights made last. An entry is about 280 KB. */
private object FoldArtLights {
    private const val MaxEntries = 12
    private val entries = LinkedHashMap<Pair<String, FoldLightStyle>, FoldArtLight>()

    // A light may come back on the thread that made it, while a page reads another.
    private val lock = SynchronizedObject()

    operator fun get(key: Pair<String, FoldLightStyle>): FoldArtLight? = synchronized(lock) {
        entries.remove(key)?.also { entries[key] = it }
    }

    operator fun set(key: Pair<String, FoldLightStyle>, light: FoldArtLight) = synchronized(lock) {
        entries[key] = light
        if (entries.size > MaxEntries) entries.remove(entries.keys.first())
    }
}

/** Art that cannot be read is taken for grey: it still has to show, and its text to stay readable. */
private val UnreadableArt = SampledPixels(intArrayOf(0xFF808080.toInt()), 1, 1)

/** The light of [image], loaded from [url]: made once per title, off the main thread. Null until then. */
@Composable
internal fun rememberFoldArtLight(url: String?, image: Image?, style: FoldLightStyle): FoldArtLight? {
    val light by produceState(url?.let { FoldArtLights[it to style] }, url, style, image) {
        value = if (url == null || image == null) url?.let { FoldArtLights[it to style] } else foldArtLight(url, image, style)
    }
    return light
}

private suspend fun foldArtLight(url: String, image: Image, style: FoldLightStyle): FoldArtLight =
    FoldArtLights[url to style] ?: withContext(Dispatchers.Default) {
        // Kept from here, so that it isn't measured again when the page was left meanwhile.
        foldArtLight(BackdropSamples.of(url, image) ?: UnreadableArt, style).also { FoldArtLights[url to style] = it }
    }

/** Whether art may be shown: when its [light] is known, or [LongestLightWait] after it has [loaded] on a busy device. */
@Composable
internal fun foldArtMayShow(url: String?, loaded: Boolean, light: FoldArtLight?): Boolean {
    var waited by remember(url) { mutableStateOf(false) }
    if (light == null && loaded) LaunchedEffect(url) {
        delay(LongestLightWait)
        waited = true
    }
    return light != null || waited
}

private const val LongestLightWait = 1_000L

private fun foldArtLight(art: SampledPixels, style: FoldLightStyle) = FoldArtLight(foldAmbientBitmap(foldLightPixels(art, style)), art)

/** The light of a page without art, in the theme's own colour. */
@Composable
internal fun rememberFoldCalmLight(style: FoldLightStyle): ImageBitmap? {
    val light by produceState(FoldArtLights["" to style], style) {
        value = FoldArtLights["" to style]
            ?: withContext(Dispatchers.Default) { foldArtLight(foldVeils(style.accent), style) }.also { FoldArtLights["" to style] = it }
    }
    return light?.ambient
}

internal expect fun foldAmbientBitmap(source: SampledPixels): ImageBitmap

/** The art's own colour, as dark as [ShadeLuminance]. */
internal fun foldArtShadeColor(art: SampledPixels): Color {
    fun mean(shift: Int) = art.pixels.sumOf { it shr shift and 0xFF } / (art.pixels.size * 255f) + 0.01f
    val color = floatArrayOf(mean(16), mean(8), mean(0))
    val grey = color.average().toFloat()
    for (c in 0..2) color[c] = (grey + (color[c] - grey) * Saturation).coerceAtLeast(0f)
    val dim = foldGlassEncoded(ShadeLuminance) / foldGlassEncoded(foldGlassLuminance(color[0], color[1], color[2]))
    return Color((color[0] * dim).coerceAtMost(1f), (color[1] * dim).coerceAtMost(1f), (color[2] * dim).coerceAtMost(1f))
}

/** The share of [foldArtShadeColor] over [art] that brings the brightest 5 % of [region] down to [luminance]. */
internal fun foldArtShade(art: SampledPixels, region: Rect, luminance: Float = HeroTextLuminance): Float {
    val columns = (region.left * art.width).toInt().coerceIn(0, art.width - 1)..(region.right * art.width).toInt().coerceIn(0, art.width - 1)
    val rows = (region.top * art.height).toInt().coerceIn(0, art.height - 1)..(region.bottom * art.height).toInt().coerceIn(0, art.height - 1)
    val light = rows.flatMap { y -> columns.map { x -> Color(art.pixels[y * art.width + x]) } }.sortedBy { it.luminance() }
    val brightest = light[(light.size * 0.95f).toInt().coerceAtMost(light.lastIndex)]
    val shade = foldArtShadeColor(art)
    return (0..ShadeSteps).map { it / ShadeSteps.toFloat() }
        .first { it == 1f || shade.copy(alpha = it).compositeOver(brightest).luminance() <= luminance }
}

/**
 * The light behind a page and the one it is fading to: that of the art that was last shown or scrolled to, else the calm one.
 * Without either yet, the last one stays.
 */
@Stable
internal class FoldAmbientState(calm: ImageBitmap? = null) {
    var calm by mutableStateOf(calm)
    private var hero by mutableStateOf<ImageBitmap?>(null)
    private var shelf by mutableStateOf<ImageBitmap?>(null)
    private var touched by mutableStateOf<ImageBitmap?>(null)
    private var touchedTints: ArtTints? = null

    /** The art of the card that a finger last came down on. */
    var touchedArt by mutableStateOf<String?>(null)
    private var heroTints: ArtTints? = null
    private var shelfTints: ArtTints? = null
    private var restingTints by mutableStateOf<ArtTints?>(null)
    private var arrivingTints by mutableStateOf<ArtTints?>(null)
    private var resting by mutableStateOf(calm)
    private var arriving by mutableStateOf<ImageBitmap?>(null)
    private val progress = Animatable(1f)

    fun show(ambient: ImageBitmap, tints: ArtTints? = null) {
        heroTints = tints
        if (hero !== ambient) showTouched(null)
        hero = ambient
    }

    fun show(light: FoldArtLight) = show(light.ambient, light.tints)

    /** The light of what a list has been scrolled to, in place of the hero's; null brings that back. */
    fun showShelf(ambient: ImageBitmap?, tints: ArtTints? = null) {
        shelfTints = tints
        if (shelf !== ambient) showTouched(null)
        shelf = ambient
    }

    /** The light of the card under a finger, until the page moves on to other art. */
    fun showTouched(light: FoldArtLight?) {
        if (light == null) touchedArt = null
        touchedTints = light?.tints
        touched = light?.ambient
    }

    /** Fades to each new image in turn; a fade that has begun ends before the next one, so nothing jumps. */
    suspend fun follow() = snapshotFlow { touched ?: shelf ?: hero ?: calm }.filterNotNull().collect { next ->
        if (next === resting) return@collect
        progress.snapTo(0f)
        arrivingTints = when {
            next === touched -> touchedTints
            next === shelf -> shelfTints
            next === hero -> heroTints
            else -> null
        }
        arriving = next
        progress.animateTo(1f, tween(FadeMillis))
        resting = next
        restingTints = arrivingTints
        arriving = null
    }

    /** The [theme]'s colour on its way to that of the art in view. */
    fun tinted(theme: Color, second: Boolean, share: Float): Color {
        fun ArtTints?.over() = if (this == null) theme else lerp(theme, if (second) other else accent, share)
        val from = restingTints.over()
        return if (arriving == null) from else lerp(from, arrivingTints.over(), progress.value)
    }

    /** Whether the light in view is the one asked for. */
    val arrived: Boolean get() = resting != null && arriving == null && resting === (touched ?: shelf ?: hero ?: calm)

    /** Whether an image covers everything behind it. */
    val lit: Boolean get() = resting != null

    fun DrawScope.draw(area: Size = size) {
        resting?.let { drawAmbient(it, area, 1f) }
        arriving?.let { drawAmbient(it, area, progress.value) }
    }

    private fun DrawScope.drawAmbient(image: ImageBitmap, area: Size, alpha: Float) =
        drawImage(image, dstSize = IntSize(area.width.toInt() + 1, area.height.toInt() + 1), alpha = alpha)
}

/** The window lit by [state], over [base] until the first art has loaded. */
@Composable
internal fun Modifier.foldAmbientBackground(state: FoldAmbientState, base: Color, live: SkinLive? = null): Modifier {
    LaunchedEffect(state) { state.follow() }
    return foldAmbient(state, base, live)
}

/** Draws [state] as it is, where another element already follows it. With [live] it is never quite still. */
internal fun Modifier.foldAmbient(state: FoldAmbientState, base: Color, live: SkinLive? = null): Modifier =
    if (live == null) drawBehind {
        drawRect(base)
        with(state) { draw() }
    } else graphicsLayer(clip = true).drawBehind {
        drawRect(base)
        drifting(live, size) { with(state) { draw() } }
    }

/** Lights [state] with the art at [url], read as state, for a page without a hero to load it. */
@Composable
internal fun FoldAmbientFromArt(state: FoldAmbientState, url: () -> String?) {
    val context = LocalPlatformContext.current
    val style = rememberFoldLightStyle()
    val current by rememberUpdatedState(url)
    LaunchedEffect(state, style, context) {
        var first = true
        snapshotFlow { current() }.collectLatest { address ->
            if (!first) delay(RestMillis)
            if (address == null) return@collectLatest state.showShelf(null)
            first = false
            context.artLight(address, style)?.let { state.showShelf(it.ambient, it.tints) }
        }
    }
}

/** Lights [state] with the art at [url], read as state, while nothing else on the page does. */
@Composable
internal fun FoldAmbientAtFirst(state: FoldAmbientState, url: () -> String?) {
    val context = LocalPlatformContext.current
    val style = rememberFoldLightStyle()
    val current by rememberUpdatedState(url)
    LaunchedEffect(state, style, context) {
        snapshotFlow { current() }.filterNotNull().collectLatest { address -> context.artLight(address, style)?.let(state::show) }
    }
}

/** Lights [state] with the card that a finger comes down on. */
@Composable
internal fun FoldAmbientFromTouch(state: FoldAmbientState) {
    val context = LocalPlatformContext.current
    val style = rememberFoldLightStyle()
    LaunchedEffect(state, style, context) {
        snapshotFlow { state.touchedArt }.filterNotNull().collectLatest { address ->
            context.artLight(address, style)?.let(state::showTouched)
        }
    }
}

private suspend fun PlatformContext.artLight(url: String, style: FoldLightStyle): FoldArtLight? =
    FoldArtLights[url to style] ?: artwork(url)?.let { foldArtLight(url, it, style) }

/** The picture at [url] as a card already shows it, or else a small one. */
private suspend fun PlatformContext.artwork(url: String): Image? {
    foldArtInMemory(this, url)?.let { return it }
    val request = ImageRequest.Builder(this).data(url).size(BackdropFocusSampleWidth * 2).build()
    return (SingletonImageLoader.get(this).execute(request) as? SuccessResult)?.image
}

/** The art of the item a list is scrolled to: the first that still fills the top of it, by its key. */
internal fun LazyListState.artInView(art: Map<Any, String?>): String? {
    val info = layoutInfo
    val line = info.viewportStartOffset + (info.viewportEndOffset - info.viewportStartOffset) / 4
    return info.visibleItemsInfo.firstOrNull { it.offset + it.size > line && it.key in art }?.let { art[it.key] }
}
