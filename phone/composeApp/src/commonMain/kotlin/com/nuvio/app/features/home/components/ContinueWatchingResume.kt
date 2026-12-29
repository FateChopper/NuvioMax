package com.nuvio.app.features.home.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.foldable.motion.rememberWatchedLine
import kotlin.math.round
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun foldTimecode(position: Long, duration: Long): String? {
    // Only show a precise clock when the provider supplied a real offset.
    if (position < 1000L || (duration > 0L && position >= duration)) return null
    val seconds = position / 1000L
    val hours = seconds / 3600L
    if (hours > 99L) return null
    val minutes = seconds / 60L % 60L
    val tail = (seconds % 60L).toString().padStart(2, '0')
    return if (hours == 0L) "$minutes:$tail"
        else "$hours:${minutes.toString().padStart(2, '0')}:$tail"
}

internal data class FoldResume(val fraction: Float, val minutesLeft: Long?)

private fun foldResume(
    nextUp: Boolean, position: Long, duration: Long, fraction: Float, resumeFraction: Float?,
): FoldResume {
    if (nextUp) return FoldResume(0f, null)
    val point = when {
        duration > 0L && position > 0L -> position.coerceAtMost(duration)
        else -> null
    }
    val played = when {
        point != null -> point.toDouble() / duration
        resumeFraction != null && resumeFraction.isFinite() && resumeFraction > 0f -> resumeFraction.toDouble()
        fraction.isFinite() -> fraction.toDouble()
        else -> 0.0
    }.coerceIn(0.0, 1.0)
    if (duration <= 0L || played <= 0.0) return FoldResume(played.toFloat(), null)
    val elapsed = point ?: round(duration * played).toLong().coerceIn(0L, duration)
    val left = duration - elapsed
    // Round up partial minutes and avoid overflow at Long.MAX_VALUE.
    return FoldResume(played.toFloat(), if (left == 0L) 0L else 1L + (left - 1L) / 60_000L)
}

internal val FoldInk = Color(0xFF080D14)
private val FoldMint = Color(0xFF85F5D3)

@Composable
internal fun FoldClock(time: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.clip(RoundedCornerShape(50))
            .background(FoldInk.copy(alpha = 0.86f))
            .padding(start = 5.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(Icons.Rounded.PlayArrow, null,
            modifier = Modifier.size(15.dp), tint = FoldMint)
        Text(text = time, color = Color.White, fontSize = 12.sp, lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun FoldTimeline(progress: Float, modifier: Modifier, height: Dp,
    trackColor: Color, ink: Color = FoldMint) {
    val watched by rememberWatchedLine(progress)
    // Paint all three parts in one draw, without a layer per segment.
    Canvas(modifier.height(maxOf(height, 6.dp))) {
        val r = minOf(size.height / 2f, size.width / 2f)
        if (r > 0f) {
            val rtl = layoutDirection == LayoutDirection.Rtl
            val start = if (rtl) size.width - r else r
            val end = size.width - start
            val y = size.height / 2f
            val marker = Offset(start + (end - start) * watched.coerceIn(0f, 1f), y)
            val cap = StrokeCap.Round
            drawLine(trackColor, Offset(start,y), Offset(end,y), r, cap)
            drawLine(ink, Offset(start,y), marker, r, cap)
            drawCircle(ink, r, marker)
        }
    }
}

internal fun ContinueWatchingItem.foldResumeInfo() = foldResume(
    isNextUp, resumePositionMs, durationMs, progressFraction, resumeProgressFraction,
)

@Composable
internal fun FoldResume.label(): String {
    val minutes = minutesLeft ?: return stringResource(
        Res.string.home_continue_watching_watched,
        "${continueWatchingProgressPercent(fraction)}%",
    )
    return when {
        minutes == 0L -> stringResource(Res.string.episodes_cd_watched)
        minutes >= 60L -> stringResource(Res.string.home_continue_watching_hours_minutes_left, minutes / 60L, minutes % 60L)
        else -> stringResource(Res.string.home_continue_watching_minutes_left, minutes)
    }
}

@Composable
internal fun foldEpisodeLabel(code: String, started: Boolean): String =
    if (started) stringResource(Res.string.action_resume_episode, code) else code
