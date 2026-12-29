package com.nuvio.app.foldable.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.lerp
import com.nuvio.app.core.ui.Feel
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.player.LoadingAnimation
import com.nuvio.app.foldable.motion.FoldMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The turn of a skip button's arrow: thrown round by a tap, and swinging back. Taps in a row keep it turning. */
@Stable
internal class SkipTurn(private val scope: CoroutineScope, private val forward: Boolean) {
    private val angle = Animatable(0f)

    /** Read it only while drawing. */
    val degrees get() = angle.value

    fun kick() {
        // With the system's animations off it would only flash.
        if (scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return
        scope.launch {
            angle.animateTo(if (forward) KickDegrees else -KickDegrees, FoldMotion.press())
            angle.animateTo(0f, SwingBack)
        }
    }
}

private const val KickDegrees = 58f
private val SwingBack: FiniteAnimationSpec<Float> = spring(0.55f, 240f)

@Composable
internal fun rememberSkipTurn(forward: Boolean): SkipTurn {
    val scope = rememberCoroutineScope()
    return remember(forward) { SkipTurn(scope, forward) }
}

/** An arrow round a 10 that stands still while the arrow [turn]s. */
@Composable
internal fun SkipIcon(forward: Boolean, turn: SkipTurn, size: Dp, modifier: Modifier = Modifier) {
    val label = stringResource(if (forward) Res.string.compose_player_seek_forward_10 else Res.string.compose_player_seek_back_10)
    Box(modifier.size(size).clearAndSetSemantics { contentDescription = label }, Alignment.Center) {
        Icon(
            Icons.Rounded.Replay, null,
            Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = RingCenter
                scaleX = if (forward) -1f else 1f
                rotationZ = turn.degrees
            },
            Color.White,
        )
        val textSize = with(LocalDensity.current) { (size * 0.29f).toSp() }
        Text(
            "10",
            Modifier.offset(y = size / 24),
            color = Color.White,
            style = MaterialTheme.nuvioTypeScale.labelSm.copy(fontSize = textSize, lineHeight = textSize, fontWeight = FontWeight.Bold),
            softWrap = false,
            maxLines = 1,
        )
    }
}

/** The middle of the arrow's ring, which sits a little low in its box. */
private val RingCenter = TransformOrigin(0.5f, 13f / 24)

/** Two bars that fold into a triangle and back; the loading ring takes their place while [loading]. */
@Composable
internal fun PlayPauseIcon(playing: Boolean, loading: Boolean, size: Dp, modifier: Modifier = Modifier, loadingSize: Dp = size * 1.24f, color: Color = Color.White) =
    Crossfade(loading, modifier, FoldMotion.fade(), label = "playPauseLoading") { waiting ->
        Box(Modifier.size(maxOf(size, loadingSize)), Alignment.Center) {
            if (waiting) LoadingAnimation(size = loadingSize) else PlayPauseShape(playing, color, Modifier.size(size))
        }
    }

@Composable
private fun PlayPauseShape(playing: Boolean, color: Color, modifier: Modifier) {
    val label = stringResource(if (playing) Res.string.compose_action_pause else Res.string.detail_btn_play)
    val bars = animateFloatAsState(if (playing) 1f else 0f, FoldMotion.lively(), label = "playPauseShape")
    val path = remember { Path() }
    Canvas(
        modifier.semantics {
            contentDescription = label
            role = Role.Image
        },
    ) { playPause(path, bars.value.coerceIn(0f, 1f), color) }
}

/** On a grid of 24, like the icons beside it: [bars] is 0 for the triangle and 1 for the bars. */
private fun DrawScope.playPause(path: Path, bars: Float, color: Color) {
    val unit = size.minDimension / 24
    fun half(triangle: FloatArray, bar: FloatArray) {
        path.rewind()
        for (corner in 0 until 4) {
            val x = lerp(triangle[corner * 2], bar[corner * 2], bars) * unit
            val y = lerp(triangle[corner * 2 + 1], bar[corner * 2 + 1], bars) * unit
            if (corner == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color, style = Fill)
        // The outline rounds the corners.
        drawPath(path, color, style = Stroke(CornerWidth * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    half(LeftTriangle, LeftBar)
    half(RightTriangle, RightBar)
}

private const val CornerWidth = 2f
private val LeftTriangle = floatArrayOf(8.2f, 6f, 13.2f, 9.1f, 13.2f, 14.9f, 8.2f, 18f)
private val RightTriangle = floatArrayOf(13f, 9f, 17.8f, 12f, 17.8f, 12f, 13f, 15f)
private val LeftBar = floatArrayOf(7f, 6f, 9f, 6f, 9f, 18f, 7f, 18f)
private val RightBar = floatArrayOf(15f, 6f, 17f, 6f, 17f, 18f, 15f, 18f)

/** Turns a value that slides into clicks: one [Feel.Step] for each step it enters and one [Feel.Edge] where it cannot go on. */
internal class Detents(private val play: (Feel) -> Unit) {
    private var step: Int? = null
    private var atEdge = false

    /** The finger is down at [step]; that alone is not felt. */
    fun start(step: Int, edge: Boolean = false) {
        this.step = step
        atEdge = edge
    }

    fun move(step: Int, edge: Boolean) {
        val before = this.step
        if (before == null) return start(step, edge)
        if (edge && !atEdge) play(Feel.Edge) else if (step != before && !edge) play(Feel.Step)
        start(step, edge)
    }

    fun end() {
        step = null
    }
}

/** The steps of a level from 0 to 1, as many as Android's own volume has. */
internal const val LevelSteps = 15

private fun levelStep(fraction: Float) = (fraction * LevelSteps + 0.5f).toInt()

private fun atEnd(fraction: Float) = fraction <= 0f || fraction >= 1f

/** The finger takes hold of a level at [fraction]. */
internal fun Detents.hold(fraction: Float) = start(levelStep(fraction), atEnd(fraction))

/** What a level at [fraction] feels like after the last one. */
internal fun Detents.level(fraction: Float) = move(levelStep(fraction), atEnd(fraction))
