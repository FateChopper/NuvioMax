package com.nuvio.app.features.livetv

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.SignSwap
import com.nuvio.app.foldable.motion.WordsTurn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.IconButton
import com.nuvio.app.core.ui.PosterLiftSource
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.posterLiftSource
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.foldable.glass.foldPanel
import com.nuvio.app.foldable.motion.sinks
import kotlin.math.abs
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.bar_more
import org.jetbrains.compose.resources.stringResource

/** What the pages of Live TV need to draw a channel and to do something with it. */
internal class LiveTvActions(
    val nowMs: Long,
    val clock: (Long) -> String,
    val guide: LiveTvGuide,
    val stations: LiveStations?,
    val watch: (LiveTvChannel) -> Unit,
    /** Everything else about a channel. */
    val more: (LiveTvChannel) -> Unit,
) {
    fun stationOf(channel: LiveTvChannel): LiveStation =
        stations?.get(channel.id) ?: LiveStation(channel, title = null, topics = 0, programmes = guide.programmesFor(channel))
}

/** The corners of what is on the page, as the theme has them. */
@Composable
internal fun liveTvCorner(atMost: Dp): Dp = LocalSkin.current.skin.cardCorner.coerceAtMost(atMost)

@Composable
internal fun LiveTvHeading(text: String, modifier: Modifier = Modifier, aside: String? = null) {
    val colors = MaterialTheme.nuvio.colors
    val style = MaterialTheme.typography.titleLarge
    // [aside] goes to a line of its own where the two don't fit on one.
    FlowRow(modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(6.dp)) {
        Text(text, color = colors.textPrimary, style = style, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (aside != null) WordsTurn(aside) {
            Text(it, color = colors.textSecondary, style = style, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What stands behind a channel's logo: the colour of what it is about, or for initials one of its own. */
@Composable
internal fun rememberPlate(station: LiveStation, on: LiveTvProgramme?): Brush? = remember(station, on) {
    plateOf(station, on) ?: if (station.channel.logoUrl != null) null else SolidColor(Color.hsl((station.name.hashCode() and 0xFFFF) % 360f, 0.42f, 0.26f))
}

/** The logo of a channel on its plate, which its player grows out of. */
@Composable
internal fun ChannelTile(station: LiveStation, on: LiveTvProgramme?, modifier: Modifier, source: PosterLiftSource? = null) = ChannelLogo(
    station.channel,
    modifier.then(if (source != null) Modifier.posterLiftSource(source) else Modifier).clip(RoundedCornerShape(liveTvCorner(TileCorner))),
    plate = rememberPlate(station, on),
    margin = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
)

/** One line of a list: logo, name and what is on. A tap watches; holding it, or the button a mouse finds here, has the rest. */
@Composable
internal fun ChannelLine(
    channel: LiveTvChannel,
    actions: LiveTvActions,
    modifier: Modifier = Modifier,
    /** Marks these words in the name. */
    query: String = "",
    showNumber: Boolean = false,
    /** Shown instead of the channel's name. */
    title: String? = null,
    /** Shown instead of what is on now. */
    detail: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.nuvio.colors
    val station = remember(channel, actions.stations, actions.guide) { actions.stationOf(channel) }
    val on = remember(station, actions.nowMs) { station.on(actions.nowMs) }
    val source = rememberLogoSource(channel, liveTvCorner(TileCorner))
    val touch = remember { MutableInteractionSource() }
    val hovered by touch.collectIsHoveredAsState()
    Row(
        modifier
            .fillMaxWidth()
            .sinks()
            .clip(RoundedCornerShape(liveTvCorner(TileCorner)))
            .hoverable(touch)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = stringResource(Res.string.bar_more),
                onLongClick = { actions.more(channel) },
                onClick = onClick ?: openingFrom(source) { actions.watch(channel) },
            )
            .heightIn(min = 60.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelTile(station, on, Modifier.size(width = 80.dp, height = 46.dp), source)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            val marked = remember(channel.name, query) { if (query.isBlank()) emptyList() else foundIn(channel.name, query) }
            // An accent like the text's own colour shows nothing, so there the other letters step back.
            val plain = abs(colors.accent.luminance() - colors.textPrimary.luminance()) < 0.2f
            Text(
                text = buildAnnotatedString {
                    append(title ?: channel.name)
                    marked.forEach { addStyle(SpanStyle(color = if (plain) colors.textPrimary else colors.accent, fontWeight = FontWeight.Bold), it.first, it.last + 1) }
                },
                color = if (plain && marked.isNotEmpty()) colors.textSecondary else colors.textPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            WordsTurn(detail ?: on?.title) {
                if (it != null) Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (hovered) {
            IconButton(onClick = { actions.more(channel) }) { Icon(Icons.Rounded.MoreHoriz, stringResource(Res.string.bar_more), tint = colors.textSecondary) }
        } else if (showNumber) {
            channel.number?.let { Text(it, Modifier.padding(end = 4.dp), color = colors.textSecondary, style = MaterialTheme.typography.bodyLarge, maxLines = 1) }
        }
    }
}

/** One of the six ways into the channels. */
@Composable
internal fun WayIn(icon: ImageVector, title: String, count: String, onClick: () -> Unit, modifier: Modifier = Modifier, onAir: Int? = null) {
    val colors = MaterialTheme.nuvio.colors
    val corner = liveTvCorner(18.dp)
    Row(
        modifier.sinks().foldPanel(corner).clip(RoundedCornerShape(corner)).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp).padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(24.dp), tint = colors.textPrimary)
        Column(Modifier.weight(1f)) {
            val style = MaterialTheme.typography.titleMedium.copy(color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
            BasicText(
                title, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 13.sp, maxFontSize = style.fontSize, stepSize = 1.sp),
            )
            WordsTurn(count to onAir) { (words, live) -> if (live == null) CountLine(words) else OnAirLine(words, live) }
        }
    }
}

@Composable
private fun CountLine(count: String, modifier: Modifier = Modifier) =
    Text(count, modifier, MaterialTheme.nuvio.colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** [words] say how many are live; where they don't fit, the number stands alone beside a red dot. */
@Composable
private fun OnAirLine(words: String, onAir: Int) = BoxWithConstraints {
    val style = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    val fits = remember(words, style, constraints.maxWidth) { measurer.measure(words, style, softWrap = false, maxLines = 1).size.width <= constraints.maxWidth }
    if (fits) return@BoxWithConstraints CountLine(words)
    Row(Modifier.clearAndSetSemantics { contentDescription = words }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(LiveRed, CircleShape))
        CountLine(onAir.toString())
    }
}

/** A choice in the sheet of a channel or of the page. */
@Composable
internal fun SheetAction(icon: ImageVector, text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier.fillMaxWidth().sinks().clip(RoundedCornerShape(liveTvCorner(16.dp))).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SignSwap(icon) { Icon(it, contentDescription = null, Modifier.size(24.dp), tint = colors.textPrimary) }
        WordsTurn(text) { Text(it, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

private val TileCorner = 13.dp
