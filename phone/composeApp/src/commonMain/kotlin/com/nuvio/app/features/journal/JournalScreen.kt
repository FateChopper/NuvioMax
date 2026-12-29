package com.nuvio.app.features.journal

import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.foldable.motion.movingItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import com.nuvio.app.foldable.FoldEmptyPage
import com.nuvio.app.foldable.motion.Still
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.format.formatDateSkeleton
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.calendar.relativeDayLabel
import com.nuvio.app.features.calendar.rememberDateText
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.foldable.glass.FoldPageArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.journal_chart_title
import nuvio.composeapp.generated.resources.journal_chart_value
import nuvio.composeapp.generated.resources.journal_empty_message
import nuvio.composeapp.generated.resources.journal_empty_title
import nuvio.composeapp.generated.resources.journal_episode_count
import nuvio.composeapp.generated.resources.journal_episode_one
import nuvio.composeapp.generated.resources.journal_episode_run
import nuvio.composeapp.generated.resources.journal_episodes
import nuvio.composeapp.generated.resources.journal_film
import nuvio.composeapp.generated.resources.journal_films
import nuvio.composeapp.generated.resources.journal_series
import nuvio.composeapp.generated.resources.journal_streak
import nuvio.composeapp.generated.resources.journal_streak_best
import nuvio.composeapp.generated.resources.journal_title
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.rememberPageStep
import com.nuvio.app.foldable.motion.sinks

private val ChartHeight = 132.dp

@Composable
internal fun JournalScreen(onBack: () -> Unit, onOpen: (JournalEntry) -> Unit) {
    val watched by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val today = remember { isoEpochDay(CurrentDateProvider.todayIsoDate()) }
    val journal by produceState<WatchJournal?>(null, watched.items, today) {
        value = withContext(Dispatchers.Default) {
            watchJournal(watched.items, today, EpisodeReleaseDatePlatform::localIsoDateAtEpochMs)
        }
    }
    JournalContent(journal, today, onBack, onOpen)
}

@Composable
internal fun JournalContent(journal: WatchJournal?, today: Long, onBack: () -> Unit, onOpen: (JournalEntry) -> Unit) {
    val spacing = MaterialTheme.nuvio.spacing
    val shown = journal ?: WatchJournal()
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    val pageStep = rememberPageStep(page = year, order = if (year == null) 0 else 1, backEnabled = year != null) { year = null }
    year?.let { chosen ->
        if (journal != null) YearPage(remember(journal, chosen) { journal.review(chosen) }, pageStep, { year = null }, onOpen)
        return
    }
    val rows = remember(shown) { shown.days.flatMap { day -> listOf(JournalRow.Date(day.epochDay)) + day.entries.map { JournalRow.Title(day.epochDay, it) } } }
    FoldPageArt { shown.days.firstOrNull()?.entries?.firstOrNull()?.poster }
    val list = PaddingValues(
        start = spacing.screenHorizontal,
        end = spacing.screenHorizontal,
        top = 12.dp,
        bottom = nuvioSafeBottomPadding(spacing.screenBottom),
    )
    JournalPage(
        title = stringResource(Res.string.journal_title),
        onBack = onBack,
        modifier = pageStep,
        side = { modifier ->
            Column(modifier.verticalScroll(rememberScrollState()).padding(list), Arrangement.spacedBy(16.dp)) {
                if (journal != null) Summary(shown) { year = it }
            }
        },
        main = { modifier -> LazyColumn(modifier, contentPadding = list) { if (journal != null) history(rows, today, onOpen) } },
        single = { modifier ->
            LazyColumn(modifier, contentPadding = list) {
                if (journal == null) return@LazyColumn
                if (!shown.isEmpty) {
                    movingItem(key = "summary") {
                        Column(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(16.dp)) { Summary(shown) { year = it } }
                    }
                }
                history(rows, today, onOpen)
            }
        },
    )
}

private sealed interface JournalRow {
    data class Date(val epochDay: Long) : JournalRow
    data class Title(val epochDay: Long, val entry: JournalEntry) : JournalRow
}

private fun LazyListScope.history(rows: List<JournalRow>, today: Long, onOpen: (JournalEntry) -> Unit) {
    if (rows.isEmpty()) {
        movingItem(key = "empty") {
            FoldEmptyPage(
                icon = Icons.Rounded.History,
                title = stringResource(Res.string.journal_empty_title),
                message = stringResource(Res.string.journal_empty_message),
            )
        }
        return
    }
    movingItems(
        items = rows,
        key = { row ->
            when (row) {
                is JournalRow.Date -> "day_${row.epochDay}"
                is JournalRow.Title -> "${row.epochDay}_${row.entry.type}_${row.entry.id}"
            }
        },
        contentType = { it is JournalRow.Date },
    ) { row ->
        when (row) {
            is JournalRow.Date -> DateHeading(row.epochDay, today)
            is JournalRow.Title -> TitleRow(row.entry) { onOpen(row.entry) }
        }
    }
}

@Composable
private fun DateHeading(epochDay: Long, today: Long) {
    Text(
        text = relativeDayLabel(epochDay, today) ?: rememberDateText(epochDay, "yMMMMEEEEd"),
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.nuvio.colors.textSecondary,
    )
}

@Composable
internal fun TitleRow(entry: JournalEntry, detail: String = entry.detail(), onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .sinks()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = entry.poster,
            contentDescription = null,
            modifier = Modifier
                .width(46.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceCard),
            contentScale = ContentScale.Crop,
        )
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        }
    }
}

@Composable
private fun JournalEntry.detail(): String {
    val run = episodeRun()
    return when {
        run != null && run.second == run.third -> stringResource(Res.string.journal_episode_one, run.first, run.second)
        run != null -> stringResource(Res.string.journal_episode_run, run.first, run.second, run.third)
        episodes.isNotEmpty() -> stringResource(Res.string.journal_episode_count, episodes.size)
        type == "movie" -> stringResource(Res.string.journal_film)
        else -> stringResource(Res.string.journal_series)
    }
}

@Composable
private fun Summary(journal: WatchJournal, onYear: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Total(stringResource(Res.string.journal_films), journal.films, Modifier.weight(1f))
        Total(stringResource(Res.string.journal_episodes), journal.episodes, Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Total(stringResource(Res.string.journal_series), journal.series, Modifier.weight(1f))
        Total(
            label = stringResource(Res.string.journal_streak),
            value = journal.currentStreak,
            modifier = Modifier.weight(1f),
            note = journal.longestStreak.takeIf { it > journal.currentStreak }?.let { stringResource(Res.string.journal_streak_best, it) },
        )
    }
    if (journal.months.any { it.count > 0 }) MonthChart(journal.months)
    val years = remember(journal) { journal.years() }
    if (years.isNotEmpty()) YearChoice(years, onYear)
}

@Composable
internal fun Total(label: String, value: Int, modifier: Modifier, note: String? = null) {
    val colors = MaterialTheme.nuvio.colors
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceCard)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(value.toString(), style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
            if (note != null) {
                Text(note, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        }
    }
}

/** One bar a month in the accent colour. Tapping a month names its count, which starts on the newest one with any. */
@Composable
internal fun MonthChart(months: List<JournalMonth>) {
    val colors = MaterialTheme.nuvio.colors
    val locale = Locale.current.toLanguageTag()
    var selected by remember(months.size) { mutableIntStateOf(months.indexOfLast { it.count > 0 }.coerceAtLeast(0)) }
    val most = remember(months) { months.maxOf(JournalMonth::count).coerceAtLeast(1) }
    val names = remember(months, locale) { months.map { formatDateSkeleton(it.isoDate, locale, "yMMMM") } }
    val shorts = remember(months, locale) { months.map { formatDateSkeleton(it.isoDate, locale, "MMMMM") } }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceCard)
            .padding(16.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text(stringResource(Res.string.journal_chart_title), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
            Text(
                stringResource(Res.string.journal_chart_value, names[selected], months[selected].count),
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
        }
        Row(Modifier.fillMaxWidth().height(ChartHeight), Arrangement.spacedBy(2.dp)) {
            months.forEachIndexed { index, month ->
                val value = stringResource(Res.string.journal_chart_value, names[index], month.count)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(remember { MutableInteractionSource() }, indication = Still) { selected = index }
                        .clearAndSetSemantics { contentDescription = value },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.BottomCenter) {
                        Box(
                            Modifier
                                .widthIn(max = 18.dp)
                                .fillMaxWidth(0.72f)
                                .fillMaxHeight(if (month.count == 0) 0.012f else (month.count.toFloat() / most).coerceAtLeast(0.04f))
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(if (month.count == 0) colors.textMuted.copy(alpha = 0.4f) else colors.accent.copy(alpha = if (index == selected) 1f else 0.55f)),
                        )
                    }
                    Text(
                        text = shorts[index],
                        modifier = Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (index == selected) colors.textPrimary else colors.textSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
