package com.nuvio.app.features.livetv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.SportsBaseball
import androidx.compose.material.icons.rounded.SportsBasketball
import androidx.compose.material.icons.rounded.SportsCricket
import androidx.compose.material.icons.rounded.SportsFootball
import androidx.compose.material.icons.rounded.SportsGolf
import androidx.compose.material.icons.rounded.SportsHandball
import androidx.compose.material.icons.rounded.SportsHockey
import androidx.compose.material.icons.rounded.SportsMma
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.SportsRugby
import androidx.compose.material.icons.rounded.SportsScore
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.SportsTennis
import androidx.compose.material.icons.rounded.SportsVolleyball
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.PosterLandscapeAspectRatio
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_sport_american_football
import nuvio.composeapp.generated.resources.live_sport_athletics
import nuvio.composeapp.generated.resources.live_sport_baseball
import nuvio.composeapp.generated.resources.live_sport_basketball
import nuvio.composeapp.generated.resources.live_sport_cricket
import nuvio.composeapp.generated.resources.live_sport_cycling
import nuvio.composeapp.generated.resources.live_sport_darts
import nuvio.composeapp.generated.resources.live_sport_fighting
import nuvio.composeapp.generated.resources.live_sport_football
import nuvio.composeapp.generated.resources.live_sport_golf
import nuvio.composeapp.generated.resources.live_sport_handball
import nuvio.composeapp.generated.resources.live_sport_horse_racing
import nuvio.composeapp.generated.resources.live_sport_ice_hockey
import nuvio.composeapp.generated.resources.live_sport_motorsport
import nuvio.composeapp.generated.resources.live_sport_other
import nuvio.composeapp.generated.resources.live_sport_rugby
import nuvio.composeapp.generated.resources.live_sport_tennis
import nuvio.composeapp.generated.resources.live_sport_volleyball
import nuvio.composeapp.generated.resources.live_sport_winter
import nuvio.composeapp.generated.resources.live_tv_channels
import nuvio.composeapp.generated.resources.live_tv_later_today
import nuvio.composeapp.generated.resources.live_tv_on_now
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** While something is on, what comes later is only a glance. */
private const val LaterWhileLive = 5

/** More channels than these show the same game only in lists with many copies. The rest is behind a button, so that a game is quick to draw. */
private const val ChannelsAtFirst = 8
private const val ChannelsOfGame = 48

internal val LiveSportKind.title: StringResource
    get() = when (this) {
        LiveSportKind.AmericanFootball -> Res.string.live_sport_american_football
        LiveSportKind.Football -> Res.string.live_sport_football
        LiveSportKind.Basketball -> Res.string.live_sport_basketball
        LiveSportKind.Tennis -> Res.string.live_sport_tennis
        LiveSportKind.Motorsport -> Res.string.live_sport_motorsport
        LiveSportKind.Baseball -> Res.string.live_sport_baseball
        LiveSportKind.IceHockey -> Res.string.live_sport_ice_hockey
        LiveSportKind.Cricket -> Res.string.live_sport_cricket
        LiveSportKind.Rugby -> Res.string.live_sport_rugby
        LiveSportKind.Golf -> Res.string.live_sport_golf
        LiveSportKind.Fighting -> Res.string.live_sport_fighting
        LiveSportKind.Cycling -> Res.string.live_sport_cycling
        LiveSportKind.Athletics -> Res.string.live_sport_athletics
        LiveSportKind.Handball -> Res.string.live_sport_handball
        LiveSportKind.Volleyball -> Res.string.live_sport_volleyball
        LiveSportKind.WinterSports -> Res.string.live_sport_winter
        LiveSportKind.HorseRacing -> Res.string.live_sport_horse_racing
        LiveSportKind.Darts -> Res.string.live_sport_darts
        LiveSportKind.Other -> Res.string.live_sport_other
    }

private val LiveSportKind.icon: ImageVector
    get() = when (this) {
        LiveSportKind.AmericanFootball -> Icons.Rounded.SportsFootball
        LiveSportKind.Football -> Icons.Rounded.SportsSoccer
        LiveSportKind.Basketball -> Icons.Rounded.SportsBasketball
        LiveSportKind.Tennis -> Icons.Rounded.SportsTennis
        LiveSportKind.Motorsport -> Icons.Rounded.SportsMotorsports
        LiveSportKind.Baseball -> Icons.Rounded.SportsBaseball
        LiveSportKind.IceHockey -> Icons.Rounded.SportsHockey
        LiveSportKind.Cricket -> Icons.Rounded.SportsCricket
        LiveSportKind.Rugby -> Icons.Rounded.SportsRugby
        LiveSportKind.Golf -> Icons.Rounded.SportsGolf
        LiveSportKind.Fighting -> Icons.Rounded.SportsMma
        LiveSportKind.Cycling -> Icons.Rounded.DirectionsBike
        LiveSportKind.Athletics -> Icons.Rounded.DirectionsRun
        LiveSportKind.Handball -> Icons.Rounded.SportsHandball
        LiveSportKind.Volleyball -> Icons.Rounded.SportsVolleyball
        LiveSportKind.WinterSports -> Icons.Rounded.AcUnit
        LiveSportKind.HorseRacing -> Icons.Rounded.EmojiEvents
        LiveSportKind.Darts -> Icons.Rounded.GpsFixed
        LiveSportKind.Other -> Icons.Rounded.SportsScore
    }

/** The colour of the grass, the hall, the clay or the ice. */
private val LiveSportKind.hue: Float
    get() = when (this) {
        LiveSportKind.Football -> 145f
        LiveSportKind.AmericanFootball -> 18f
        LiveSportKind.Basketball -> 28f
        LiveSportKind.Tennis -> 72f
        LiveSportKind.Motorsport -> 0f
        LiveSportKind.Baseball -> 215f
        LiveSportKind.IceHockey -> 198f
        LiveSportKind.Cricket -> 95f
        LiveSportKind.Rugby -> 160f
        LiveSportKind.Golf -> 120f
        LiveSportKind.Fighting -> 350f
        LiveSportKind.Cycling -> 48f
        LiveSportKind.Athletics -> 12f
        LiveSportKind.Handball -> 265f
        LiveSportKind.Volleyball -> 235f
        LiveSportKind.WinterSports -> 205f
        LiveSportKind.HorseRacing -> 38f
        LiveSportKind.Darts -> 320f
        LiveSportKind.Other -> 250f
    }

/** The sports that are on now, what comes later, and every sports channel. */
@Composable
internal fun SportsGrid(sport: LiveSport, channels: List<LiveStation>, nowMs: Long, state: LazyGridState, onOpen: (LiveSportKind) -> Unit) {
    val watch = rememberWatch()
    val clock = rememberLiveTvClock()
    val library by LiveTvRepository.state.collectAsStateWithLifecycle()
    val later = remember(sport) { if (sport.live.isEmpty()) sport.soon else sport.later.nearest(LaterWhileLive) }
    StationGrid(state) {
        if (sport.live.isNotEmpty()) {
            heading("now", Res.string.live_tv_on_now)
            items(sport.kinds, key = { (kind) -> "sport_$kind" }, contentType = { "sport" }) { (kind, games) -> SportCard(kind, games, onClick = { onOpen(kind) }) }
        }
        later(later, library, clock)
        // Without a guide there is only this, and the page's own title says it.
        if (sport.live.isNotEmpty() || sport.later.isNotEmpty()) heading("channels", Res.string.live_tv_channels)
        items(channels, key = { it.id }, contentType = { "channel" }) { station -> LiveStationCard(station, nowMs, onClick = { watch(station) }) }
    }
}

/** The games of one sport that are on now, each with the channels that show it, and those to come. */
@Composable
internal fun GamesGrid(sport: LiveSport, kind: LiveSportKind, nowMs: Long) {
    val watch = rememberWatch()
    val clock = rememberLiveTvClock()
    val library by LiveTvRepository.state.collectAsStateWithLifecycle()
    val games = remember(sport, kind) { sport.live.filter { it.kind == kind } }
    val later = remember(sport, kind) { sport.later.filter { it.kind == kind } }
    StationGrid {
        items(games.size, key = { "game_$it" }, span = { GridItemSpan(gameSpan(maxLineSpan)) }, contentType = { "game" }) { index ->
            Game(games[index], nowMs, clock, watch)
        }
        later(later, library, clock)
    }
}

/** Two games beside each other where there is room, so that none lies across the fold. */
private fun gameSpan(columns: Int): Int = if (columns >= 4 && columns % 2 == 0) columns / 2 else columns

/** A game with the channels that show it, in as many columns as fit. */
@Composable
private fun Game(game: LiveEvent, nowMs: Long, clock: (Long) -> String, watch: (LiveStation) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        val columns = (maxWidth / 170.dp).toInt().coerceAtLeast(2)
        var showsAll by rememberSaveable(game.title) { mutableStateOf(false) }
        val more = (game.stations.size.coerceAtMost(ChannelsOfGame) - ChannelsAtFirst).coerceAtLeast(0)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GameHeading(game, clock)
            game.stations.take(if (showsAll) ChannelsOfGame else ChannelsAtFirst).chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { station -> LiveStationCard(station, nowMs, onClick = { watch(station) }, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (more > 0 && !showsAll) TextButton(onClick = { showsAll = true }) { Text("+$more", color = MaterialTheme.nuvio.colors.textPrimary, style = MaterialTheme.typography.titleMedium) }
        }
    }
}

private fun LazyGridScope.heading(key: String, text: StringResource) =
    item(key = "title_$key", span = { GridItemSpan(maxLineSpan) }, contentType = "title") { LiveTvHeading(stringResource(text), Modifier.padding(top = 6.dp)) }

private fun LazyGridScope.later(events: List<LiveEvent>, state: LiveTvUiState, clock: (Long) -> String) {
    if (events.isEmpty()) return
    heading("later", Res.string.live_tv_later_today)
    items(events.size, key = { "later_$it" }, span = { GridItemSpan(maxLineSpan) }, contentType = { "later" }) { index ->
        val event = events[index]
        // An add-on's channel can't be opened by a reminder.
        val station = event.stations.firstOrNull { it.title == null } ?: event.stations.first()
        val reminder = LiveTvReminder(station.id, station.channel.name, event.title, event.startMs)
        ReminderLine(
            reminder, clock, reminded = state.library.reminders.any { it.key == reminder.key },
            detail = event.stations.take(3).joinToString { it.name }, hasBell = station.title == null,
        )
    }
}

@Composable
private fun SportCard(kind: LiveSportKind, games: List<LiveEvent>, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    val shape = RoundedCornerShape(rememberPosterCardStyleUiState().cornerRadiusDp.dp)
    val name = stringResource(kind.title)
    val plate = remember(kind) { Brush.linearGradient(listOf(Color.hsl(kind.hue, 0.58f, 0.36f), Color.hsl((kind.hue + 18f) % 360f, 0.62f, 0.13f))) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(PosterLandscapeAspectRatio)
                .nuvioCardDepth(shape = shape, surface = NuvioCardDepthSurface.Posters)
                .clip(shape)
                .background(plate)
                .semantics { contentDescription = "$name, ${games.size}" }
                .posterCardClickable(onClick, null),
        ) {
            // Larger than the card, as a ball that flies out of the picture.
            Icon(kind.icon, null, Modifier.align(Alignment.CenterEnd).fillMaxHeight(1.25f).aspectRatio(1f).offset(x = 26.dp, y = 12.dp), tint = Color.White.copy(alpha = 0.2f))
            Icon(kind.icon, null, Modifier.align(Alignment.BottomStart).padding(14.dp).fillMaxHeight(0.36f).aspectRatio(1f), tint = Color.White)
            Text(
                "${games.size}",
                Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .background(if (games.any { it.isLive }) LiveTvRed else Color.Black.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(name, Modifier.padding(top = 4.dp), color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(games.first().title, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GameHeading(game: LiveEvent, clock: (Long) -> String) {
    val colors = MaterialTheme.nuvio.colors
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OnAirBadge(game.isLive)
            Text("${clock(game.startMs)} – ${clock(game.endMs)}", color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
        LiveTvHeading(game.title)
        game.caption?.let { Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}
