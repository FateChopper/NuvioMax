package com.nuvio.app.features.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.accentBrush
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.themePalette
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.player.foldGlassOverVideo
import com.nuvio.app.foldable.player.foldPlayerGlass
import kotlin.math.PI
import kotlin.math.abs
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_brightness
import nuvio.composeapp.generated.resources.compose_player_volume
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun PlayerGestureOverlay(
    currentFeedback: GestureFeedbackState?,
    renderedFeedback: GestureFeedbackState?,
    useLegacyLayout: Boolean,
    horizontalSafePadding: Dp,
    horizontalPadding: Dp,
) {
    AnimatedVisibility(
        visible = currentFeedback != null,
        enter = fadeIn(FoldMotion.fade()),
        exit = fadeOut(FoldMotion.fade()),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (useLegacyLayout) {
                renderedFeedback?.let { feedback ->
                    GestureFeedbackPill(
                        feedback = feedback,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .windowInsetsPadding(WindowInsets.safeContent.only(WindowInsetsSides.Top))
                            .padding(horizontal = horizontalSafePadding)
                            .padding(top = 40.dp),
                    )
                }
            } else {
                (currentFeedback ?: renderedFeedback)?.let { feedback ->
                    PlayerGestureFeedback(
                        feedback = feedback,
                        horizontalSafePadding = horizontalSafePadding,
                        horizontalPadding = horizontalPadding,
                    )
                }
            }
        }
    }
}

@Composable
private fun AnimatedVisibilityScope.PlayerGestureFeedback(
    feedback: GestureFeedbackState,
    horizontalSafePadding: Dp,
    horizontalPadding: Dp,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.fillMaxSize()) {
            // Another kind of sign takes over from this one; the same kind counts on in its place.
            val latest = remember { mutableMapOf<GestureSign, GestureFeedbackState>() }
            latest[feedback.sign()] = feedback
            Crossfade(feedback.sign(), Modifier.fillMaxSize(), FoldMotion.fade(), label = "gestureSign") { sign ->
                latest[sign]?.let { Sign(it, horizontalSafePadding, horizontalPadding) }
            }
        }
    }
}

private enum class GestureSign { WaveBack, WaveForward, Brightness, Volume, Words }

private fun GestureFeedbackState.sign() = when {
    motion == GestureFeedbackMotion.Wave -> if (icon == GestureFeedbackIcon.SeekForward) GestureSign.WaveForward else GestureSign.WaveBack
    icon == GestureFeedbackIcon.Brightness -> GestureSign.Brightness
    icon == GestureFeedbackIcon.Volume || icon == GestureFeedbackIcon.VolumeMuted -> GestureSign.Volume
    else -> GestureSign.Words
}

@Composable
private fun AnimatedVisibilityScope.Sign(feedback: GestureFeedbackState, horizontalSafePadding: Dp, horizontalPadding: Dp) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (feedback.motion == GestureFeedbackMotion.Wave) {
            val forward = feedback.icon == GestureFeedbackIcon.SeekForward
            SeekWave(
                feedback, forward,
                Modifier.align(if (forward) Alignment.CenterEnd else Alignment.CenterStart).fillMaxHeight().fillMaxWidth(WaveShare),
            )
            return@BoxWithConstraints
        }
        when (feedback.icon) {
            GestureFeedbackIcon.Brightness, GestureFeedbackIcon.Volume, GestureFeedbackIcon.VolumeMuted -> {
                val isBrightness = feedback.icon == GestureFeedbackIcon.Brightness
                val description = stringResource(
                    if (isBrightness) Res.string.compose_player_brightness else Res.string.compose_player_volume,
                )
                val level = feedback.level?.coerceIn(0f, 1f) ?: 0f
                val trackHeight = minOf(maxHeight / 4, 104.dp)
                val animatedLevel = animateFloatAsState(level, FoldMotion.settle(), label = "playerGestureLevel")
                val percent = (level * 100f).roundToInt()
                Column(
                    modifier = Modifier
                        .align(if (isBrightness) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = horizontalSafePadding + 8.dp)
                        .animateEnterExit(
                            slideInHorizontally(FoldMotion.lively()) { if (isBrightness) -it else it },
                            slideOutHorizontally(FoldMotion.back()) { if (isBrightness) -it else it },
                        )
                        .foldPlayerGlass(foldGlassOverVideo())
                        .width(48.dp)
                        .padding(vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = percent.toString(),
                        color = Color.White,
                        style = MaterialTheme.nuvioTypeScale.bodySm.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .semantics {
                                contentDescription = description
                                progressBarRangeInfo = ProgressBarRangeInfo(level, 0f..1f)
                            }
                            .width(6.dp)
                            .height(trackHeight)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White.copy(alpha = 0.3f)),
                    ) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .fillMaxHeight()
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(0.5f, 1f)
                                    scaleY = animatedLevel.value.coerceIn(0f, 1f)
                                }
                                .background(MaterialTheme.themePalette.accentBrush()),
                        )
                    }
                }
            }
            GestureFeedbackIcon.Speed, GestureFeedbackIcon.SeekForward, GestureFeedbackIcon.SeekBackward -> {
                val message = feedback.messageRes?.let { stringResource(it, *feedback.messageArgs.toTypedArray()) }
                    ?: feedback.message.orEmpty()
                val secondaryMessage = feedback.secondaryMessageRes?.let {
                    stringResource(it, *feedback.secondaryMessageArgs.toTypedArray())
                } ?: feedback.secondaryMessage
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(WindowInsets.safeContent.only(WindowInsetsSides.Top))
                        .padding(horizontal = horizontalSafePadding + horizontalPadding)
                        .padding(top = 16.dp)
                        .animateEnterExit(scaleIn(FoldMotion.lively(), 0.8f), scaleOut(FoldMotion.fade(), 0.9f))
                        .foldPlayerGlass(foldGlassOverVideo())
                        .padding(horizontal = 22.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (feedback.motion == GestureFeedbackMotion.Running) RunningArrows()
                    Text(
                        text = message,
                        color = Color.White,
                        style = MaterialTheme.nuvioTypeScale.bodyLg.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    secondaryMessage?.let {
                        Text(
                            text = it,
                            color = feedback.secondaryMessageColor ?: Color.White,
                            style = MaterialTheme.nuvioTypeScale.bodyMd.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** A double tap's skip: light swells in from the side that was tapped, arrows run through it, and the seconds add up. */
@Composable
private fun SeekWave(feedback: GestureFeedbackState, forward: Boolean, modifier: Modifier) {
    val wave = remember(forward) { Animatable(0f) }
    LaunchedEffect(feedback) {
        wave.snapTo(0f)
        wave.animateTo(1f, tween(WaveMillis, easing = LinearEasing))
    }
    Column(
        modifier.drawBehind {
            val swell = 1f - (1f - wave.value) * (1f - wave.value)
            // A circle whose middle lies past the edge of the screen, so that its near side is a soft bow.
            val radius = size.height * (0.72f + 0.16f * swell)
            val center = Offset(if (forward) radius else size.width - radius, size.height / 2)
            drawCircle(Color.White, radius, center, alpha = 0.16f * (1f - 0.45f * swell))
        },
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Arrows(forward, 3, { wave.value * 1.4f })
        Text(
            text = feedback.messageRes?.let { stringResource(it, *feedback.messageArgs.toTypedArray()) } ?: feedback.message.orEmpty(),
            modifier = Modifier.padding(top = 10.dp).graphicsLayer {
                val beat = 1f + 0.14f * sin(PI.toFloat() * (wave.value * 2.5f).coerceIn(0f, 1f))
                scaleX = beat
                scaleY = beat
            },
            color = Color.White,
            style = MaterialTheme.nuvioTypeScale.titleMd.copy(fontWeight = FontWeight.Bold, shadow = WaveShadow),
        )
    }
}

/** Two arrows that keep running while a finger holds the film at speed. */
@Composable
private fun RunningArrows() {
    val run = rememberInfiniteTransition(label = "speed").animateFloat(
        0f, 1.4f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "speedArrows",
    )
    Arrows(forward = true, 2, run::value, Modifier.graphicsLayer {
        scaleX = 0.7f
        scaleY = 0.7f
    })
}

/** [count] arrows that light up one after the other as [phase] goes from 0 to 1.4. */
@Composable
private fun Arrows(forward: Boolean, count: Int, phase: () -> Float, modifier: Modifier = Modifier) {
    val path = remember { Path() }
    Canvas(modifier.size(16.dp * count, 24.dp)) {
        val step = 16.dp.toPx()
        repeat(count) { index ->
            val lit = (1f - abs(phase() - (index + 1f) / count) * 2f).coerceIn(0f, 1f)
            val place = if (forward) index else count - 1 - index
            path.rewind()
            val left = step * place + step * 0.3f
            val tip = left + step * 0.45f
            path.moveTo(if (forward) left else tip, size.height * 0.2f)
            path.lineTo(if (forward) tip else left, size.height / 2)
            path.lineTo(if (forward) left else tip, size.height * 0.8f)
            drawPath(path, Color.White, alpha = 0.35f + 0.65f * lit, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

private const val WaveShare = 0.36f
private const val WaveMillis = 620

/** The number lies on the bare film. */
private val WaveShadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 12f)
