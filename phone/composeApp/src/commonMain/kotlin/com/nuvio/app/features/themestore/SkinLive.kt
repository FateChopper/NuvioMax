package com.nuvio.app.features.themestore

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.app.FoldOptions
import com.nuvio.app.foldable.glass.currentFoldGlassLensOff
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * What moves by itself in a live theme: a slow clock, how the device is tilted and the last touch. All of it is read only
 * while drawing, in layers of its own, at the screen's full rate ([LivePace]): nothing is composed or measured, and a scroll
 * redraws nothing but itself. It stands still in a preview, behind another page, in battery saver and wherever motion is turned off.
 */
@Stable
internal class SkinLive {
    var seconds by mutableFloatStateOf(StillAt)
        private set

    /** From -1 to 1, away from how the device is usually held. */
    var tiltX by mutableFloatStateOf(0f)
        private set
    var tiltY by mutableFloatStateOf(0f)
        private set

    /** The device is getting warm, so every other frame has to do. */
    var warm = false

    /** False in battery saver and with the system's animations off. */
    var deviceAllows by mutableStateOf(false)

    private var restX = Float.NaN
    private var restY = 0f
    private var aimX = 0f
    private var aimY = 0f

    /** Where the page was last touched, in the window, and when. */
    var touched = Offset.Zero
        private set
    private var touchedAt by mutableFloatStateOf(-10f)

    val untouched: Float get() = seconds - touchedAt

    /** How far the wave from the last touch has come, from 0 to 1. It keeps the clock's pace, so a scroll never waits for it. */
    val ripple: Float get() = (untouched / RippleSeconds).coerceIn(0f, 1f)

    /** Held by whoever keeps the clock, so that a page and the bar over it share one. */
    val clock = Mutex()

    /** Gravity along the screen in m/s². The way the device is held for a while becomes level. */
    fun onGravity(x: Float, y: Float) {
        if (restX.isNaN()) {
            restX = x
            restY = y
        }
        restX += (x - restX) * 0.015f
        restY += (y - restY) * 0.015f
        aimX = ((x - restX) / 3.5f).coerceIn(-1f, 1f)
        aimY = ((y - restY) / 3.5f).coerceIn(-1f, 1f)
    }

    fun step(by: Float) {
        seconds += by
        val follow = 1f - exp(-5.3f * by)
        val x = tiltX + (aimX - tiltX) * follow
        val y = tiltY + (aimY - tiltY) * follow
        // A device on a table keeps its layers as they are.
        if (kotlin.math.abs(x - tiltX) > 0.0002f) tiltX = x
        if (kotlin.math.abs(y - tiltY) > 0.0002f) tiltY = y
    }

    /** Counts the touches, for a clock that sleeps until the next one. */
    val touches = MutableStateFlow(0)

    fun touch(at: Offset) {
        touched = at
        touchedAt = seconds
        wake()
    }

    private var usedAt = 0f

    /** Seconds since the last touch or since a page came to the front. */
    val idle: Float get() = seconds - usedAt

    fun wake() {
        usedAt = seconds
        touches.value++
    }

    /** The clock stopped: without it the wave of the last touch would stand still on the page. */
    fun settle() {
        touchedAt = seconds - 10f
    }

    /** Between -1 and 1, once every [period] seconds. */
    fun wave(period: Float, phase: Float = 0f): Float = sin((seconds / period * 2 * PI).toFloat() + phase)

    companion object {
        const val StillAt = 6f
        const val RippleSeconds = 1.5f

        /** The one that pages, headers and bars share, so that they are one picture. */
        val shared = SkinLive()
    }
}

/** The movement of the theme on screen; it stands still where nothing provides one. */
internal val LocalSkinLive = staticCompositionLocalOf { SkinLive() }

/**
 * How often the light moves. Every frame the screen shows, while the page is in use; every other one after [restAfter] seconds
 * without a touch, and for a while after frames came late, so that a scroll always has the whole frame to itself.
 */
internal class LivePace(private val restAfter: Float) {
    private var usual = 0f
    private var frames = 0
    private var late = 0
    private var easeFor = 0f
    private var skipped = false

    /** Whether to move in this frame, [frame] seconds after the last one, [untouched] seconds after the last touch. */
    fun moves(frame: Float, untouched: Float, reduced: Boolean = false): Boolean {
        // What a frame takes on this screen, which may change its rate at any time.
        usual = if (usual == 0f || frame < usual) frame else usual + (frame - usual) * 0.02f
        if (frame > usual * 1.6f) late++
        if (++frames == Watched) {
            if (late > Watched / 8) easeFor = EaseSeconds
            frames = 0
            late = 0
        }
        easeFor -= frame
        skipped = !skipped && (reduced || easeFor > 0f || untouched > restAfter)
        return !skipped
    }

    private companion object {
        const val Watched = 120
        const val EaseSeconds = 10f
    }
}

/** Seconds without a touch after which everything stands still until the next one, so that a page left open lets the phone rest. */
private const val SleepAfter = 600f

/**
 * Calls [frame] for each frame of the screen until it answers false. Straight from the screen where that can be had: Compose's own
 * clock does its bookkeeping for a new composition each time, and all that this changes is drawn, never composed. As one snapshot, so that nothing has to be posted
 * for a change to be seen.
 */
private suspend fun everyFrame(frame: (Long) -> Boolean) {
    // Tests keep the time themselves.
    if (currentCoroutineContext()[InfiniteAnimationPolicy] == null && everyScreenFrame { now -> Snapshot.withMutableSnapshot { frame(now) } }) return
    while (withInfiniteAnimationFrameNanos(frame)) Unit
}

/** Calls [frame] for each frame of the screen until it answers false. Returns false at once where the system has no such clock. */
internal expect suspend fun everyScreenFrame(frame: (Long) -> Boolean): Boolean

/** The clock of what moves on this page, running with [on] while the page is in front. It slows down [restAfter] seconds after a touch. */
@Composable
internal fun rememberSkinLive(on: Boolean, tilts: Boolean = true, restAfter: Float = 120f): SkinLive {
    val still = remember { SkinLive() }
    val wanted = on && FoldOptions.animateTabs && !LocalSkinPreview.current
    if (!wanted) return still
    val live = SkinLive.shared
    FollowDevice(live, tilts)
    val owner = LocalLifecycleOwner.current
    val moving = live.deviceAllows
    LaunchedEffect(owner, moving, restAfter) {
        if (moving) {
            owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                live.wake()
                live.clock.withLock {
                    try {
                        val pace = LivePace(restAfter)
                        var last = 0L
                        var due = 0f
                        while (true) {
                            everyFrame { now ->
                                // A page that was away goes on where it was.
                                val frame = if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, 0.1f)
                                last = now
                                due += frame
                                val moves = due > 0f && pace.moves(frame, live.idle, live.warm || currentFoldGlassLensOff())
                                if (moves) {
                                    live.step(due)
                                    due = 0f
                                }
                                live.idle <= SleepAfter
                            }
                            val seen = live.touches.value
                            live.touches.first { it != seen }
                            last = 0L
                        }
                    } finally {
                        live.settle()
                    }
                }
            }
        }
    }
    return live
}

/** Tells [live] of every touch on the page. It only watches. */
internal fun Modifier.feelsTouch(live: SkinLive): Modifier {
    var origin = Offset.Zero
    return onGloballyPositioned { origin = it.boundsInRoot().topLeft }.pointerInput(live) {
        awaitEachGesture {
            val at = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
            // Without its clock the wave would never pass.
            if (live.clock.isLocked) live.touch(origin + at)
        }
    }
}

/** Keeps [SkinLive.deviceAllows] and, with [tilts], its gravity up to date while the page is in front. */
@Composable
internal expect fun FollowDevice(live: SkinLive, tilts: Boolean)

/** Floats in place, each [index] in its own time; nearer things ([depth]) follow the tilt further and all give way to a touch. */
internal fun Modifier.floats(live: SkinLive, index: Int, reach: Dp = 4.dp, depth: Float = 1f): Modifier {
    val place = arrayOf(Rect.Zero)
    return onGloballyPositioned { place[0] = it.boundsInRoot() }.graphicsLayer {
        val far = reach.toPx()
        val time = live.seconds
        var x = sin(time * 0.62f + index * 1.9f) * far * 0.6f + live.tiltX * depth * 12.dp.toPx()
        var y = sin(time * 0.81f + index * 2.7f) * far - live.tiltY * depth * 12.dp.toPx()
        val ripple = live.ripple
        if (ripple < 1f) {
            val away = place[0].center - live.touched
            val distance = away.getDistance()
            if (distance > 1f) {
                val since = ripple * SkinLive.RippleSeconds
                val push = 16.dp.toPx() * exp(-2.6f * since) * sin(11f * since) * exp(-distance / 260.dp.toPx()) * (1f - ripple)
                x += away.x / distance * push
                y += away.y / distance * push
            }
        }
        translationX = x
        translationY = y
    }
}

/** Gives way under a finger and wobbles when let go. */
@Composable
internal fun Modifier.jelly(): Modifier {
    if (!FoldOptions.animateTabs || LocalSkinPreview.current) return this
    val press = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    return this
        .graphicsLayer {
            scaleX = 1f - 0.07f * press.value
            scaleY = 1f - 0.13f * press.value
        }
        // Only watches: the click and the page's own scrolling go on as they were.
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                scope.launch { press.animateTo(1f, spring(0.6f, 900f)) }
                waitForUpOrCancellation(PointerEventPass.Final)
                scope.launch { press.animateTo(0f, spring(0.2f, 380f)) }
            }
        }
}

/** Every few seconds a light passes over a button in the theme's colour. */
internal fun Modifier.gleams(live: SkinLive): Modifier = graphicsLayer().drawWithContent {
    drawContent()
    val part = live.seconds % GleamEvery / GleamSeconds
    // It is gone before the page falls asleep.
    val light = 0.34f * (SleepAfter - 1f - live.idle).coerceIn(0f, 1f)
    if (part >= 1f || light == 0f) return@drawWithContent
    val half = size.height * 0.8f
    val x = -half * 2 + (size.width + half * 4) * part
    drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = light), Color.Transparent), Offset(x - half, 0f), Offset(x + half, size.height * 0.6f)))
}

private const val GleamEvery = 7f
private const val GleamSeconds = 1.1f

/** A large picture that [drifts] inside its own frame. */
internal fun Modifier.alive(live: SkinLive): Modifier = clipToBounds().drifts(live)

/** How much larger than its frame a picture that [drifts] is, at the least and at the most. */
internal const val DriftZoom = 1.12f

/**
 * A picture that is never quite still: it wanders and comes slowly closer and back, and leans with the device. It is larger
 * than its frame, so no edge shows.
 */
internal fun Modifier.drifts(live: SkinLive): Modifier = graphicsLayer {
    val near = DriftZoom + 0.02f * live.wave(23f)
    scaleX = near
    scaleY = near
    translationX = size.width * driftX(live)
    translationY = size.height * driftY(live)
}

/** Shares of the frame. Together they stay under half of what the picture is larger by. */
internal fun driftX(live: SkinLive): Float = 0.026f * live.wave(17f) + 0.008f * live.wave(7f, 1f) + 0.014f * live.tiltX
internal fun driftY(live: SkinLive): Float = 0.024f * live.wave(21f, 1.6f) + 0.006f * live.wave(9f) - 0.014f * live.tiltY

/** The edge of the chosen tile, which keeps passing from [color] towards [other] and back. */
internal fun Modifier.glows(live: SkinLive, color: Color, other: Color, shown: () -> Float): Modifier = graphicsLayer().drawBehind {
    val alpha = shown()
    if (alpha <= 0f) return@drawBehind
    val line = 4.dp.toPx()
    drawRoundRect(
        androidx.compose.ui.graphics.lerp(color, other, 0.25f + 0.25f * live.wave(1.6f, -PI.toFloat() / 2)),
        Offset(line / 2, line / 2),
        androidx.compose.ui.geometry.Size(size.width - line, size.height - line),
        androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()),
        Stroke(line),
        alpha = alpha,
    )
}

/** The soft light of [softLights] behind a light Home. */
internal fun Modifier.liveLight(live: SkinLive, color: Color, other: Color): Modifier = graphicsLayer().drawBehind { softLights(live, color, other, size, strength = 0.30f) }
