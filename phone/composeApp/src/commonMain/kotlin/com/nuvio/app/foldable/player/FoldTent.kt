package com.nuvio.app.foldable.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.features.livetv.rememberLiveTvClock
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_tent_left
import org.jetbrains.compose.resources.stringResource

/** Whether the phone stands like a tent: half open, with the app on the cover screen. */
val LocalTent = compositionLocalOf { false }

/**
 * Whether a hinge at [degrees] makes a tent. One that already [stands] is left a little later, so that a hinge near the
 * limit doesn't flicker. Closed, the phone lies in a hand or on a table.
 */
internal fun standsAsTent(stands: Boolean, degrees: Float): Boolean =
    if (stands) degrees in 15f..165f else degrees in 25f..150f

/** What is left to watch, in minutes, and when it ends, for a video at [positionMs] that goes on at [now]. */
internal class TentTime(positionMs: Long, durationMs: Long, speed: Float, now: Long) {
    private val leftMs = ((durationMs - positionMs).coerceAtLeast(0) / speed.coerceAtLeast(0.1f)).toLong()
    val minutesLeft: Int = ((leftMs + 59_999) / 60_000).toInt()
    val endsAt: Long = now + leftMs
}

/** Larger controls while the phone stands as a tent, where it is watched from further away. */
@Composable
internal fun TentReach(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val larger = remember(density) { Density(density.density * TentScale, density.fontScale) }
    CompositionLocalProvider(LocalDensity provides if (LocalTent.current) larger else density, content = content)
}

/** A paused video in a tent: a clock to look at from across the room, with what is on and when it would end. */
@Composable
internal fun TentClock(
    title: String,
    episode: String?,
    positionMs: Long,
    durationMs: Long,
    speed: Float,
    keepAwake: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val now by produceState(WatchProgressClock.nowEpochMs()) {
        while (true) {
            delay(ClockEveryMs)
            value = WatchProgressClock.nowEpochMs()
        }
    }
    val awake by produceState(true) {
        delay(AwakeForMs)
        value = false
    }
    val clock = rememberLiveTvClock()
    val time = remember(positionMs, durationMs, speed, now) { TentTime(positionMs, durationMs, speed, now) }
    // A step aside each minute, because a still picture wears an OLED screen.
    val step = (now / 60_000 % DriftSteps.size).toInt()
    val drift by animateFloatAsState(DriftSteps[step], tween(4_000), label = "tentClockDrift")
    BoxWithConstraints(
        modifier = modifier.background(Color.Black.copy(alpha = 0.82f)).then(if (keepAwake && awake) Modifier.keepScreenOn() else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val digits = with(LocalDensity.current) { minOf(maxHeight * 0.36f, maxWidth * 0.20f).toSp() }
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 720.dp)
                .graphicsLayer {
                    translationX = drift * 12.dp.toPx()
                    translationY = drift * -8.dp.toPx()
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = clock(now),
                color = Color.White,
                fontSize = digits,
                lineHeight = digits * 1.05f,
                letterSpacing = (-1).sp,
                fontWeight = FontWeight.Light,
                maxLines = 1,
            )
            Text(
                text = listOfNotNull(title, episode).joinToString("  ·  "),
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (time.minutesLeft > 0) {
                Text(
                    text = stringResource(Res.string.player_tent_left, time.minutesLeft, clock(time.endsAt)),
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

internal const val TentScale = 1.15f
private const val ClockEveryMs = 5_000L
private const val AwakeForMs = 30 * 60_000L
private val DriftSteps = floatArrayOf(0f, 1f, 0.4f, -0.6f, -1f, -0.3f)
