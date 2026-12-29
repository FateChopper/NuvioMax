package com.nuvio.app.foldable.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalScreenActive

/**
 * The line that shows how much of a title was watched. It fills when it is first seen, and after watching it goes on from
 * where it was. Scrolled away and back, it is where it was. Read it only while drawing.
 */
@Composable
internal fun rememberWatchedLine(progress: Float): State<Float> {
    val active = LocalScreenActive.current
    var seen by rememberSaveable { mutableFloatStateOf(0f) }
    val shown = remember { Animatable(seen) }
    LaunchedEffect(progress, active) {
        if (!active || shown.value == progress) return@LaunchedEffect
        seen = progress
        shown.animateTo(progress, tween(FillMillis, OnceArrivedMillis, FastOutSlowInEasing))
    }
    return shown.asState()
}

/** When a series has gone on to another [episode], also while the player was open, its card comes in from the end side. */
@Composable
internal fun Modifier.arrivesWithEpisode(episode: String): Modifier {
    val active = LocalScreenActive.current
    var seen by rememberSaveable { mutableStateOf(episode) }
    val away = remember(episode) { Animatable(if (seen == episode) 0f else 1f) }
    LaunchedEffect(away, active) {
        if (!active || seen == episode) return@LaunchedEffect
        away.animateTo(0f, tween(ArriveMillis, OnceArrivedMillis, FastOutSlowInEasing))
        seen = episode
    }
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    return graphicsLayer {
        translationX = sign * EpisodeStep.toPx() * away.value
        alpha = 1f - away.value
    }
}

/** The page itself comes in first. */
private const val OnceArrivedMillis = 180
private const val FillMillis = 720
private const val ArriveMillis = 380
private val EpisodeStep = 56.dp
