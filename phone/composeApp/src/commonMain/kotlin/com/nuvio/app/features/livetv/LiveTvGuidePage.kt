package com.nuvio.app.features.livetv

import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.movingItem
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.player.PageLoading
import com.nuvio.app.foldable.motion.sinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.bar_more
import nuvio.composeapp.generated.resources.live_tv_no_guide
import org.jetbrains.compose.resources.stringResource

private const val HalfHourMs = 30L * 60 * 1000
private const val HalfHours = 24
private val HalfHourWidth = 108.dp
private val NameWidth = 88.dp
private val RowHeight = 68.dp

/** What every channel shows from now on, side by side in time. The rows move together. */
@Composable
internal fun GuidePage(
    state: LiveTvUiState,
    page: LiveTvPage?,
    actions: LiveTvActions,
    list: LazyListState,
    tabletop: Boolean,
    back: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val time = rememberScrollState()
    val startMs = actions.nowMs / HalfHourMs * HalfHourMs
    val rows by produceState<List<LiveStation>?>(null, page?.stations) {
        val stations = page?.stations ?: return@produceState
        value = withContext(Dispatchers.Default) { stations.withGuide(state.viewer(actions.nowMs)) }
    }
    PageAbove(LiveTvPlaceOnPage.Guide, list, tabletop, back, menu) {
        val shown = rows ?: return@PageAbove item(key = "loading") { Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { PageLoading() } }
        if (shown.isEmpty()) return@PageAbove item(key = "none") { PageText(Res.string.live_tv_no_guide) }
        movingItem(key = "times") { Times(startMs, time, actions.clock) }
        movingItems(shown, key = { it.id }, contentType = { "row" }) { GuideRow(it, startMs, time, actions) }
    }
}

@Composable
private fun Times(startMs: Long, time: ScrollState, clock: (Long) -> String) = Row(Modifier.fillMaxWidth()) {
    Box(Modifier.width(NameWidth + 8.dp))
    Row(Modifier.weight(1f).horizontalScroll(time)) {
        repeat(HalfHours) {
            Text(
                clock(startMs + it * HalfHourMs), Modifier.width(HalfHourWidth), color = MaterialTheme.nuvio.colors.textSecondary,
                style = MaterialTheme.typography.labelLarge, maxLines = 1,
            )
        }
    }
}

@Composable
private fun GuideRow(station: LiveStation, startMs: Long, time: ScrollState, actions: LiveTvActions) {
    val colors = MaterialTheme.nuvio.colors
    val now = actions.nowMs
    val source = rememberLogoSource(station.channel, liveTvCorner(13.dp))
    val endMs = startMs + HalfHours * HalfHourMs
    val programmes = remember(station, startMs, now) { station.programmes.filter { it.endMs > now && it.startMs < endMs }.distinctBy { it.startMs } }
    val inView by rememberTimeInView(startMs, time)
    Row(Modifier.fillMaxWidth().height(RowHeight), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Column(
            Modifier.width(NameWidth).sinks().combinedClickable(
                role = Role.Button,
                onLongClickLabel = stringResource(Res.string.bar_more),
                onLongClick = { actions.more(station.channel) },
                onClick = openingFrom(source) { actions.watch(station.channel) },
            ),
            Arrangement.spacedBy(3.dp),
        ) {
            ChannelTile(station, station.on(now), Modifier.size(NameWidth, 46.dp), source)
            Text(station.name, color = colors.textPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(time)) {
            Box(Modifier.width(HalfHourWidth * HalfHours).fillMaxHeight()) {
                programmes.forEach { programme ->
                    if (programme.endMs <= inView.first || programme.startMs >= inView.last) return@forEach
                    val from = widthOf(maxOf(programme.startMs, startMs) - startMs)
                    val until = widthOf(minOf(programme.endMs, endMs) - startMs)
                    GuideBlock(programme, station.channel, actions, Modifier.offset(x = from).width((until - from - 4.dp).coerceAtLeast(4.dp)))
                }
            }
        }
    }
}

/** The part of the guide that can be seen, with an hour more on each side. It changes once for every hour that goes by. */
@Composable
private fun rememberTimeInView(startMs: Long, time: ScrollState): State<LongRange> {
    val hour = with(LocalDensity.current) { (HalfHourWidth * 2).toPx() }
    val widest = LocalWindowInfo.current.containerSize.width
    return remember(startMs, time, hour, widest) {
        val hours = (widest / hour).toInt() + 3
        derivedStateOf {
            val first = startMs + ((time.value / hour).toInt() - 1) * 2 * HalfHourMs
            first..first + hours * 2 * HalfHourMs
        }
    }
}

private fun widthOf(ms: Long): Dp = HalfHourWidth * (ms.toFloat() / HalfHourMs)

/** What is on starts at a tap. For what comes later, the channel's sheet has the bell. */
@Composable
private fun GuideBlock(programme: LiveTvProgramme, channel: LiveTvChannel, actions: LiveTvActions, modifier: Modifier) {
    val colors = MaterialTheme.nuvio.colors
    val isOn = programme.isOn(actions.nowMs)
    Column(
        modifier.fillMaxHeight().sinks().clip(RoundedCornerShape(liveTvCorner(12.dp)))
            .background(if (isOn) colors.surfaceElevated else colors.surfaceCard)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = stringResource(Res.string.bar_more),
                onLongClick = { actions.more(channel) },
                onClick = { if (isOn) actions.watch(channel) else actions.more(channel) },
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        Arrangement.SpaceBetween,
    ) {
        Text(programme.title, color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = if (isOn) 1 else 2, overflow = TextOverflow.Ellipsis)
        if (isOn) {
            Text(actions.clock(programme.startMs), color = colors.textSecondary, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            NuvioProgressBar(programme.progress(actions.nowMs), Modifier.fillMaxWidth(), height = 3.dp)
        }
    }
}
