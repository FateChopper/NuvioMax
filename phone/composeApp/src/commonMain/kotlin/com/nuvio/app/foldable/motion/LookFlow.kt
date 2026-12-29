package com.nuvio.app.foldable.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.hypot

/**
 * Dresses [content] in [look]. Another look spreads over the screen from where the finger last was: a still of the old one
 * lies on top and opens up. Colours, corners and layouts change together that way, and the page is composed only once.
 *
 * [flows] is false for a change that has to follow the finger, such as a colour on its slider: that one shows at once.
 */
@Composable
internal fun <T> LookFlow(look: T, flows: (T, T) -> Boolean = { _, _ -> true }, content: @Composable (T) -> Unit) {
    var shown by remember { mutableStateOf(look) }
    val wanted by rememberUpdatedState(look)
    val layer = rememberGraphicsLayer()
    val density = LocalDensity.current
    val still = remember { OldLook() }
    LaunchedEffect(Unit) {
        var opening: Job? = null
        snapshotFlow { wanted }.collect { next ->
            if (next == shown) return@collect
            val moves = videos == 0 && flows(shown, next) && currentCoroutineContext()[MotionDurationScale]?.scaleFactor != 0f
            val picture = if (moves) still.take(layer, density) else null
            opening?.cancel()
            still.picture = picture
            still.opened.snapTo(0f)
            shown = wanted
            if (picture != null) opening = launch {
                // The first frame of a new look takes longest. Nothing moves until it is there.
                repeat(2) { withFrameNanos { } }
                still.opened.animateTo(1f, FoldMotion.travel())
                still.picture = null
            }
        }
    }
    Box(
        Modifier
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) event.changes.firstOrNull()?.let { still.from = it.position }
                    }
                }
            }
            .drawWithContent { with(still) { draw(layer) } },
        propagateMinConstraints = true,
    ) { content(if (look == shown || flows(shown, look)) shown else look) }
}

/** While this is on screen, a new look shows at once: a video isn't in the still, and taking one would hold it up. */
@Composable
internal fun NoStillOfVideo() = DisposableEffect(Unit) {
    videos++
    onDispose { videos-- }
}

private var videos = 0

private class OldLook {
    var picture by mutableStateOf<ImageBitmap?>(null)
    val opened = Animatable(0f)
    var from = Offset.Unspecified
    private var recording by mutableStateOf(false)
    private var recorded = false

    /** What is on screen now, or null where it cannot be had in time. */
    suspend fun take(layer: GraphicsLayer, density: Density): ImageBitmap? = try {
        recorded = false
        recording = true
        withTimeoutOrNull(TakeMillis) {
            while (!recorded) withFrameNanos { }
            layer.toImageBitmap()
        }
    } catch (stop: CancellationException) {
        throw stop
    } catch (_: Throwable) {
        // Also where there is no memory left for it: the look then changes at once.
        null
    } finally {
        recording = false
        // Otherwise the layer would keep the whole old page, with its pictures, until the next look.
        if (recorded) layer.record(density, LayoutDirection.Ltr, IntSize(1, 1)) { }
    }

    fun ContentDrawScope.draw(layer: GraphicsLayer) {
        if (recording) {
            layer.record { this@draw.drawContent() }
            recorded = true
            drawLayer(layer)
        } else {
            drawContent()
        }
        val old = picture ?: return
        // The window has another size since: the phone was folded.
        if (old.width != size.width.toInt() || old.height != size.height.toInt()) return
        val middle = if (from.isSpecified) from else size.toRect().center
        val radius = size.toRect().farthestFrom(middle) / (1f - SoftEdge) * opened.value
        drawIntoCanvas { canvas ->
            canvas.saveLayer(size.toRect(), Paint())
            canvas.drawImage(old, Offset.Zero, Paint())
            if (radius > 0f) {
                drawCircle(
                    Brush.radialGradient(0f to Color.Black, 1f - SoftEdge to Color.Black, 1f to Color.Transparent, center = middle, radius = radius),
                    radius, middle, blendMode = BlendMode.DstOut,
                )
            }
            canvas.restore()
        }
    }
}

private fun Rect.farthestFrom(point: Offset): Float =
    hypot(maxOf(point.x - left, right - point.x), maxOf(point.y - top, bottom - point.y))

/** How much of the opening is its soft edge. */
private const val SoftEdge = 0.3f
private const val TakeMillis = 250L
