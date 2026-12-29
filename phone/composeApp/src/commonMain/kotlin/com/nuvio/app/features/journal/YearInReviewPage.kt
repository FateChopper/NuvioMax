package com.nuvio.app.features.journal

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.FilterChip
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.calendar.rememberDateText
import com.nuvio.app.foldable.glass.FoldPageArt
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.journal_episode_count
import nuvio.composeapp.generated.resources.journal_episodes
import nuvio.composeapp.generated.resources.journal_films
import nuvio.composeapp.generated.resources.journal_series
import nuvio.composeapp.generated.resources.journal_year_busiest
import nuvio.composeapp.generated.resources.journal_year_choose
import nuvio.composeapp.generated.resources.journal_year_days
import nuvio.composeapp.generated.resources.journal_year_first
import nuvio.composeapp.generated.resources.journal_year_last
import nuvio.composeapp.generated.resources.journal_year_streak
import nuvio.composeapp.generated.resources.journal_year_title
import nuvio.composeapp.generated.resources.journal_year_top
import org.jetbrains.compose.resources.stringResource

/** The years to look back on. */
@Composable
internal fun YearChoice(years: List<Int>, onYear: (Int) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.nuvio.colors.surfaceCard)
            .padding(16.dp),
        Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(Res.string.journal_year_choose),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.nuvio.colors.textSecondary,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            years.forEach { year -> FilterChip(selected = false, onClick = { onYear(year) }, label = { Text(year.toString()) }) }
        }
    }
}

@Composable
internal fun YearPage(review: YearInReview, modifier: Modifier, onBack: () -> Unit, onOpen: (JournalEntry) -> Unit) {
    val spacing = MaterialTheme.nuvio.spacing
    val padding = PaddingValues(
        start = spacing.screenHorizontal,
        end = spacing.screenHorizontal,
        top = 12.dp,
        bottom = nuvioSafeBottomPadding(spacing.screenBottom),
    )
    FoldPageArt { (review.topSeries.firstOrNull()?.entry ?: review.last)?.poster }
    JournalPage(
        title = stringResource(Res.string.journal_year_title, review.year.toString()),
        onBack = onBack,
        modifier = modifier,
        side = { side -> Column(side.verticalScroll(rememberScrollState()).padding(padding), Arrangement.spacedBy(16.dp)) { YearTotals(review) } },
        main = { main -> Column(main.verticalScroll(rememberScrollState()).padding(padding)) { YearTitles(review, onOpen) } },
        single = { single ->
            Column(single.verticalScroll(rememberScrollState()).padding(padding), Arrangement.spacedBy(16.dp)) {
                YearTotals(review)
                Column { YearTitles(review, onOpen) }
            }
        },
    )
}

@Composable
private fun YearTotals(review: YearInReview) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Total(stringResource(Res.string.journal_films), review.films, Modifier.weight(1f))
        Total(stringResource(Res.string.journal_episodes), review.episodes, Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Total(stringResource(Res.string.journal_series), review.series, Modifier.weight(1f))
        Total(stringResource(Res.string.journal_year_days), review.days, Modifier.weight(1f))
    }
    Row { Total(stringResource(Res.string.journal_year_streak), review.longestStreak, Modifier.weight(1f)) }
    review.busiestDay?.let { day ->
        Row {
            Total(
                label = stringResource(Res.string.journal_year_busiest, rememberDateText(day.epochDay, "MMMMd")),
                value = day.entries.sumOf { it.episodes.size },
                modifier = Modifier.weight(1f),
            )
        }
    }
    MonthChart(review.months)
}

@Composable
private fun YearTitles(review: YearInReview, onOpen: (JournalEntry) -> Unit) {
    if (review.topSeries.isNotEmpty()) {
        Heading(stringResource(Res.string.journal_year_top))
        review.topSeries.forEach { (entry, episodes) ->
            TitleRow(entry, stringResource(Res.string.journal_episode_count, episodes)) { onOpen(entry) }
        }
    }
    review.first?.let {
        Heading(stringResource(Res.string.journal_year_first))
        TitleRow(it) { onOpen(it) }
    }
    review.last?.takeIf { it != review.first }?.let {
        Heading(stringResource(Res.string.journal_year_last))
        TitleRow(it) { onOpen(it) }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.nuvio.colors.textSecondary,
    )
}
