package com.nuvio.app.features.details.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.foldable.glass.foldPanel
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

private const val DayMs = 86_400_000L
private const val LongBreakDays = 14
private const val RecapEpisodes = 3

/** The last episodes watched before a long break, oldest first, and where the next one was left. */
internal data class Recap(
    val daysAway: Int,
    val episodes: List<MetaVideo>,
    val stopped: MetaVideo?,
    val stoppedAfterMinutes: Int,
)

/** Null without a long break. Never tells anything of an episode that was not finished. */
internal fun recapOf(
    meta: MetaDetails,
    progress: Map<String, WatchProgressEntry>,
    watchedKeys: Set<String>,
    nextSeason: Int?,
    nextEpisode: Int?,
    nowMs: Long,
): Recap? {
    val last = progress.values.maxOfOrNull { it.lastUpdatedEpochMs } ?: return null
    val days = ((nowMs - last) / DayMs).toInt()
    if (last <= 0 || days < LongBreakDays) return null
    val order = meta.videos
        .filter { (it.season ?: 0) > 0 && it.episode != null }
        .sortedWith(compareBy({ it.season }, { it.episode }))
    val next = order.indexOfFirst { it.season == nextSeason && it.episode == nextEpisode }
    if (next < 0) return null
    val episodes = order.take(next)
        .filter { !it.overview.isNullOrBlank() && it.isWatched(meta.type, meta.id, progress, watchedKeys) }
        .takeLast(RecapEpisodes)
    val left = progress.values
        .firstOrNull { it.seasonNumber == nextSeason && it.episodeNumber == nextEpisode && !it.isEffectivelyCompleted }
    val minutes = ((left?.lastPositionMs ?: 0L) / 60_000L).toInt()
    if (episodes.isEmpty()) return null
    return Recap(days, episodes, order[next].takeIf { minutes > 0 }, minutes)
}

/** What happened before a long break, on the page of a series. */
@Composable
internal fun WhereWasI(
    meta: MetaDetails,
    progress: Map<String, WatchProgressEntry>,
    watchedKeys: Set<String>,
    nextSeason: Int?,
    nextEpisode: Int?,
    modifier: Modifier = Modifier,
) {
    val recap = remember(meta, progress, watchedKeys, nextSeason, nextEpisode) {
        recapOf(meta, progress, watchedKeys, nextSeason, nextEpisode, WatchProgressClock.nowEpochMs())
    } ?: return
    var open by rememberSaveable(meta.id) { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f)
    Column(
        modifier
            .fillMaxWidth()
            .sinks()
            .foldPanel(20.dp)
            .clickable { open = !open }
            .padding(horizontal = 18.dp, vertical = 16.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(Res.string.recap_title), color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        val months = recap.daysAway / 30
        val away = if (months > 0) {
            pluralStringResource(Res.plurals.recap_months_ago, months, months)
        } else {
            pluralStringResource(Res.plurals.recap_days_ago, recap.daysAway, recap.daysAway)
        }
        val stopped = recap.stopped?.let {
            pluralStringResource(Res.plurals.recap_stopped, recap.stoppedAfterMinutes, recap.stoppedAfterMinutes, it.season ?: 0, it.episode ?: 0)
        }
        Text(listOfNotNull(away, stopped).joinToString(" "), color = quiet, style = MaterialTheme.typography.bodyMedium)
        val shown = if (open) recap.episodes else recap.episodes.takeLast(1)
        shown.forEach { video ->
            Text(
                stringResource(Res.string.compose_player_episode_title_format, video.season ?: 0, video.episode ?: 0, video.title),
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                video.overview.orEmpty(),
                color = quiet,
                maxLines = if (open) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!open) Text(stringResource(Res.string.recap_more), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
    }
}
