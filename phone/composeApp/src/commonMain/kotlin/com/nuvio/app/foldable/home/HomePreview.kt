package com.nuvio.app.foldable.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.nuvio.app.FoldOptions
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.components.HeroTrailerPlayerSurface
import com.nuvio.app.features.details.selectHeroTrailer
import com.nuvio.app.features.details.youtubePlaybackUrl
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.MiniPlayerSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long a title stays in front before its trailer is looked for. */
internal const val PreviewRestMs = 2_000L

/** How long Home's banner waits for a trailer to load before it turns anyway. */
internal const val PreviewLoadMs = 8_000L

/** The longest a preview plays before its art comes back. */
internal const val PreviewLongestMs = 60_000L

/** How much of the art has to be on screen for its preview to play. */
private const val PreviewInView = 0.6f

/** Which title previews on Home: one at a time, and once for each visit to it. */
@Stable
internal class HomePreviewTurn {
    /** The title that previews or is about to, or null. Home's banner waits for it before it turns to the next. */
    var playing by mutableStateOf<String?>(null)
        private set
    /** The title a themed Home has in front, or null where it has none. */
    var front by mutableStateOf<String?>(null)
    private val without = mutableSetOf<String>()

    /** False for a title that is known to have no trailer that plays. */
    fun worthTrying(title: String) = title !in without

    fun hasNone(title: String) {
        without += title
        end(title)
    }

    fun begin(title: String) {
        playing = title
    }

    /** Another title may have begun meanwhile, which goes on. */
    fun end(title: String) {
        if (playing == title) playing = null
    }

    companion object {
        val onHome = HomePreviewTurn()
    }
}

/** How much of something [whole] can be seen when [shown] of it is not clipped away. */
internal fun shareInView(whole: Size, shown: Size): Float =
    if (whole.width <= 0f || whole.height <= 0f) 0f else (shown.width * shown.height / (whole.width * whole.height)).coerceIn(0f, 1f)

/** Whether the device leaves room for a preview: no metered network, no battery saver, and nothing else that sounds. */
@Composable
internal expect fun deviceWelcomesPreviews(): Boolean

/**
 * The muted trailer of [item] over its art, once it has been [front] and in view for a moment. Draws nothing before the
 * first frame and after the last, so the art below stays what the page is made of. [placed] moves it as the art moves and
 * [melting] is what becomes of the art's edges.
 */
@Composable
internal fun HomePreview(item: MetaPreview, front: Boolean, melting: Modifier = Modifier, placed: Modifier = Modifier) {
    if (!AppFeaturePolicy.heroTrailerPlaybackSupported || AppFeaturePolicy.trailerPlaybackMode != TrailerPlaybackMode.IN_APP) return
    if (!FoldOptions.previews) return
    var inView by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { inView = it.shareInWindow() >= PreviewInView }.clearAndSetSemantics {}) {
        if (front && inView && LocalScreenActive.current && welcome()) Playing(item, melting, placed)
    }
}

/** Makes the title that [item] answers with the one that previews, for as long as this page shows it. */
@Composable
internal fun HomePreviewFront(item: () -> MetaPreview?) {
    // Several miniature Homes can be visible in the theme store. Only the active page owns playback.
    if (!LocalScreenActive.current) return
    val current by rememberUpdatedState(item)
    LaunchedEffect(Unit) {
        val turn = HomePreviewTurn.onHome
        var last: String? = null
        try {
            snapshotFlow { current()?.stableKey() }.collect {
                last = it
                turn.front = it
            }
        } finally {
            if (turn.front == last) turn.front = null
        }
    }
}

private fun LayoutCoordinates.shareInWindow(): Float = if (isAttached) shareInView(size.toSize(), boundsInWindow().size) else 0f

@Composable
private fun welcome(): Boolean {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val waiting by MiniPlayerSession.item.collectAsState()
    return state.isAtLeast(Lifecycle.State.RESUMED) && waiting == null && deviceWelcomesPreviews()
}

@Composable
private fun Playing(item: MetaPreview, melting: Modifier, placed: Modifier) {
    val turn = HomePreviewTurn.onHome
    val title = item.stableKey()
    var source by remember(title) { mutableStateOf<TrailerPlaybackSource?>(null) }
    var ready by remember(title) { mutableStateOf(false) }
    var over by remember(title) { mutableStateOf(false) }
    LaunchedEffect(title) {
        if (!turn.worthTrying(title)) return@LaunchedEffect
        delay(PreviewRestMs)
        // The banner waits for the trailer to load too, or a slow connection would never get to show one.
        turn.begin(title)
        launch {
            delay(PreviewLoadMs)
            if (!ready) turn.end(title)
        }
        source = trailerOf(item)
        if (source == null) turn.hasNone(title)
    }
    LaunchedEffect(title, ready) {
        if (!ready) return@LaunchedEffect
        turn.begin(title)
        delay(PreviewLongestMs)
        over = true
    }
    DisposableEffect(title, over) {
        if (over) turn.end(title)
        onDispose { turn.end(title) }
    }
    val shown by animateFloatAsState(if (ready && !over) 1f else 0f, FoldMotion.fade())
    val playing = source ?: return
    // Leaves only once its last picture has faded.
    if (over && shown == 0f) return
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown }.then(melting).shadedLow()) {
        HeroTrailerPlayerSurface(
            sourceUrl = playing.videoUrl,
            // Its sound is a stream of its own, and is never fetched.
            sourceAudioUrl = null,
            playWhenReady = !over,
            muted = true,
            modifier = placed.fillMaxSize(),
            onReady = { ready = true },
            onEnded = { over = true },
            onError = {
                over = true
                turn.hasNone(title)
            },
            silent = true,
        )
    }
}

/** A trailer can be bright where its art was dark, so the part under the words is always held back a little. */
private fun Modifier.shadedLow() = drawWithCache {
    val shade = Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))
    onDrawWithContent {
        drawContent()
        drawRect(shade)
    }
}

private suspend fun trailerOf(item: MetaPreview): TrailerPlaybackSource? = try {
    val meta = MetaDetailsRepository.peek(item.type, item.id)?.takeIf { it.trailers.isNotEmpty() } ?: MetaDetailsRepository.fetch(item.type, item.id)
    val trailer = selectHeroTrailer(meta?.trailers.orEmpty().filter { AppFeaturePolicy.youTubeTrailerPlaybackEnabled || it.url != null })
    trailer?.url?.let { TrailerPlaybackSource(videoUrl = it) } ?: trailer?.let { TrailerPlaybackResolver.resolveFromYouTubeUrl(it.youtubePlaybackUrl()) }
} catch (stopped: CancellationException) {
    throw stopped
} catch (_: Exception) {
    null
}
