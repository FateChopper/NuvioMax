package com.nuvio.app.foldable.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.FoldOptions
import com.nuvio.app.foldable.motion.FoldMotion

/** A prompt moves at the screen's full rate, also over a film that has slowed the screen down to its own. */
@Composable
internal fun Modifier.promptFrameRate(): Modifier {
    val rate = maxOf(FoldOptions.animationRate, FoldOptions.dialogRate)
    return if (rate > 0f && LocalWindowInfo.current.isWindowFocused) preferredFrameRate(rate) else this
}

/** What lies on a prompt comes a moment after the prompt itself, one thing after the other. Only drawing reads it. */
@Stable
internal class PromptArrival {
    private val time = Animatable(0f)

    /** How far the thing at [place] in the row has come, from 0 to 1. */
    fun of(place: Int): Float {
        val left = 1f - ((time.value - place * PartStep) / PartTime).coerceIn(0f, 1f)
        return 1f - left * left * left
    }

    internal suspend fun run() = time.animateTo(1f, tween(ArrivalMillis, easing = LinearEasing))
}

@Composable
internal fun rememberPromptArrival(): PromptArrival {
    val arrival = remember { PromptArrival() }
    LaunchedEffect(arrival) { arrival.run() }
    return arrival
}

/** The thing at [place] rises the last bit into its place. */
internal fun Modifier.promptPart(arrival: PromptArrival, place: Int): Modifier = graphicsLayer {
    val come = arrival.of(place)
    alpha = come
    translationY = PartRise.toPx() * (1f - come)
}

/** A picture on a prompt settles back into its frame. Goes inside the clip. */
internal fun Modifier.promptPicture(arrival: PromptArrival): Modifier = graphicsLayer {
    val scale = 1f + PictureZoom * (1f - arrival.of(1))
    scaleX = scale
    scaleY = scale
}

/** Fills from the start edge while [seconds] counts down to nothing, without a jump from one second to the next. */
@Composable
internal fun Modifier.countdownFill(seconds: Int?): Modifier {
    val fill = remember { Animatable(0f) }
    val from = remember { intArrayOf(0) }
    LaunchedEffect(seconds) {
        if (seconds == null) {
            from[0] = 0
            fill.animateTo(0f, FoldMotion.fade())
            return@LaunchedEffect
        }
        if (seconds > from[0]) from[0] = seconds.coerceAtLeast(1)
        // Where it has to be when this second is over.
        fill.animateTo((from[0] - seconds + 1f).coerceAtMost(from[0].toFloat()) / from[0], tween(1_000, easing = LinearEasing))
    }
    return drawBehind {
        if (fill.value <= 0f) return@drawBehind
        val width = size.width * fill.value
        drawRect(PromptElapsed, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f, 0f), Size(width, size.height))
    }
}

/** What has passed of the time a prompt stays. */
internal val PromptElapsed = Color.White.copy(alpha = 0.10f)

/** Words that give way to others: the new ones come up from below. [kind] tells them apart, so that a number may count in place. */
@Composable
internal fun <T> PromptWords(kind: T, modifier: Modifier = Modifier, words: @Composable (T) -> Unit) = AnimatedContent(
    targetState = kind,
    modifier = modifier,
    transitionSpec = {
        fadeIn(FoldMotion.fade()) + slideInVertically(FoldMotion.settle()) { it / 2 } togetherWith
            fadeOut(FoldMotion.fade()) + slideOutVertically(FoldMotion.settle()) { -it / 2 } using
            SizeTransform(clip = false) { _, _ -> FoldMotion.settle() }
    },
    label = "promptWords",
) { words(it) }

private const val ArrivalMillis = 520

/** Of the whole arrival: how much later each thing starts, and how long it takes. */
private const val PartStep = 0.12f
private const val PartTime = 0.5f
private const val PictureZoom = 0.14f
private val PartRise = 12.dp
