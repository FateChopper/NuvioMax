package com.nuvio.app.foldable.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.i18n.localizedEpisodeTitle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.foldable.onscreen.PeopleList
import com.nuvio.app.foldable.onscreen.PeopleShown
import com.nuvio.app.foldable.onscreen.PeopleSize
import com.nuvio.app.foldable.onscreen.peopleThatFit
import com.nuvio.app.features.livetv.rememberLiveTvClock
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_episode_code_full
import nuvio.composeapp.generated.resources.player_tent_left
import org.jetbrains.compose.resources.stringResource

/** What a paused video says about itself. */
internal data class PauseDetails(
    val title: String,
    val logo: String?,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    /** Year, genres and the like. */
    val facts: List<String> = emptyList(),
    val description: String? = null,
)

/** The height of the black bar below a picture of [aspect] that fits a window of [width] by [height]. */
internal fun barBelowPicture(width: Float, height: Float, aspect: Float): Float =
    if (aspect <= 0f) 0f else ((height - width / aspect) / 2).coerceAtLeast(0f)

/**
 * A paused video after a few seconds: what is on, how far along it is and when it would end. An unfolded screen and an
 * upright phone show it in the black below the picture, which stays free; a wide screen shows it over the picture's edge.
 */
@Composable
internal fun PauseScene(
    details: PauseDetails,
    positionMs: Long,
    durationMs: Long,
    speed: Float,
    /** Width by height of the picture when it is shown whole, else 0. */
    pictureAspect: Float,
    sidePadding: Dp,
    modifier: Modifier = Modifier,
    /** Who is in the picture, or null when nobody is known. */
    people: PeopleShown? = null,
) = BoxWithConstraints(modifier) {
    val width = maxWidth
    val height = maxHeight
    val below = barBelowPicture(width.value, height.value, pictureAspect).dp
    if (below >= RoomForDetails) {
        // The black above the picture is as high as that below it.
        if (people != null) {
            PeopleList(
                shown = people,
                rows = peopleThatFit(below - PeopleAbovePicture - 12.dp, PeopleSize.Small),
                size = PeopleSize.Small,
                columns = ((width - sidePadding * 2) / PeopleSize.Small.width).toInt().coerceIn(1, 4),
                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().height(below)
                    .padding(start = sidePadding, end = sidePadding, top = PeopleAbovePicture, bottom = 12.dp)
                    .wrapContentHeight(Alignment.Bottom),
            )
        }
        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().height(below).background(Color.Black)
                .padding(horizontal = sidePadding, vertical = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (width >= SideBySideWidth) {
                Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Heading(details, logoHeight = (below * 0.38f).coerceAtMost(96.dp)) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Description(details, lines = if (below < 180.dp) 2 else 4)
                        TimeLeft(positionMs, durationMs, speed)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Heading(details, logoHeight = (below * 0.24f).coerceAtMost(80.dp))
                    if (below >= 220.dp) Description(details, lines = 4)
                    TimeLeft(positionMs, durationMs, speed)
                }
            }
        }
    } else {
        val short = height < 480.dp
        val size = if (short) PeopleSize.Small else PeopleSize.Large
        val beside = people?.takeIf { width >= (if (short) 420.dp else 560.dp) + size.width + sidePadding * 2 + 24.dp }
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(SideShade)
                drawRect(FootShade)
                if (beside != null) drawRect(PeopleShade)
            },
        ) {
            if (beside != null) {
                val foot = if (short) 24.dp else 48.dp
                PeopleList(
                    shown = beside,
                    rows = peopleThatFit(height - foot * 2, size),
                    size = size,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = sidePadding, vertical = foot).width(size.width),
                )
            }
            Column(
                Modifier.align(Alignment.BottomStart)
                    .padding(horizontal = sidePadding, vertical = if (short) 24.dp else 48.dp)
                    .widthIn(max = if (short) 420.dp else 560.dp),
                verticalArrangement = Arrangement.spacedBy(if (short) 10.dp else 14.dp),
            ) {
                Heading(details, logoHeight = (height * 0.2f).coerceIn(48.dp, 128.dp))
                if (height >= 300.dp) Description(details, lines = if (short) 2 else 3)
                TimeLeft(positionMs, durationMs, speed)
            }
        }
    }
}

@Composable
private fun Heading(details: PauseDetails, logoHeight: Dp) {
    var noLogo by remember(details.logo) { mutableStateOf(details.logo.isNullOrBlank()) }
    val type = MaterialTheme.nuvioTypeScale
    Column(Modifier.entrance(0), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (noLogo) {
            val size = (logoHeight.value * 0.42f).coerceIn(22f, 44f).sp
            Text(
                text = details.title,
                style = type.displayMd.copy(fontSize = size, lineHeight = size * 1.12f, fontWeight = FontWeight.ExtraBold),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            AsyncImage(
                model = details.logo,
                contentDescription = details.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                modifier = Modifier.heightIn(max = logoHeight),
                onError = { noLogo = true },
            )
        }
        val number = if (details.season != null && details.episode != null) {
            stringResource(Res.string.compose_player_episode_code_full, details.season, details.episode)
        } else {
            null
        }
        val name = details.episodeTitle?.takeIf { it.isNotBlank() }?.let { localizedEpisodeTitle(it, details.episode) ?: it }
        val line = listOfNotNull(number, name).ifEmpty { details.facts }.joinToString("  ·  ")
        if (line.isNotEmpty()) {
            Text(line, style = type.titleMd, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Description(details: PauseDetails, lines: Int) {
    val text = details.description?.takeIf { it.isNotBlank() } ?: return
    Text(
        text = text,
        modifier = Modifier.entrance(1),
        style = MaterialTheme.nuvioTypeScale.bodyMd,
        color = Color.White.copy(alpha = 0.78f),
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun TimeLeft(positionMs: Long, durationMs: Long, speed: Float) {
    if (durationMs <= 0L) return
    val now by produceState(WatchProgressClock.nowEpochMs()) {
        while (true) {
            delay(ClockEveryMs)
            value = WatchProgressClock.nowEpochMs()
        }
    }
    val clock = rememberLiveTvClock()
    val time = remember(positionMs, durationMs, speed, now) { TentTime(positionMs, durationMs, speed, now) }
    val accent = MaterialTheme.nuvio.colors.accent
    val played = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    Column(Modifier.entrance(2), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.widthIn(max = 360.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.24f))
                .drawBehind { drawRect(accent, size = Size(size.width * played, size.height)) },
        )
        if (time.minutesLeft > 0) {
            Text(
                text = stringResource(Res.string.player_tent_left, time.minutesLeft, clock(time.endsAt)),
                style = MaterialTheme.nuvioTypeScale.bodyMd,
                color = Color.White.copy(alpha = 0.78f),
            )
        }
    }
}

/** Rises into place and fades in, the later [order] is the later. */
@Composable
private fun Modifier.entrance(order: Int): Modifier {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(EntranceMs, delayMillis = order * EntranceStepMs)) }
    return graphicsLayer {
        alpha = shown.value
        translationY = (1f - shown.value) * 14.dp.toPx()
    }
}

private val RoomForDetails = 132.dp
/** Room for the camera and the time. */
private val PeopleAbovePicture = 28.dp
private val SideBySideWidth = 600.dp
private const val EntranceMs = 520
private const val EntranceStepMs = 110
private const val ClockEveryMs = 5_000L

/** In several steps, because a plain fade to clear shows an edge. */
private val SideShade = Brush.horizontalGradient(
    0f to Color.Black.copy(alpha = 0.78f),
    0.3f to Color.Black.copy(alpha = 0.56f),
    0.55f to Color.Black.copy(alpha = 0.22f),
    0.8f to Color.Black.copy(alpha = 0.05f),
    1f to Color.Transparent,
)
private val PeopleShade = Brush.horizontalGradient(
    0.5f to Color.Transparent,
    0.7f to Color.Black.copy(alpha = 0.3f),
    1f to Color.Black.copy(alpha = 0.66f),
)
private val FootShade = Brush.verticalGradient(0.45f to Color.Transparent, 0.75f to Color.Black.copy(alpha = 0.24f), 1f to Color.Black.copy(alpha = 0.6f))
