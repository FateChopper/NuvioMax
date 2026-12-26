package com.nuvio.app.features.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.foldable.fadingVerticalScroll

internal val LanguageRailWidth = 200.dp
internal val OptionRailWidth = 300.dp
private val StyleRailWidth = 280.dp

private val SubtitleSwatchPitch = SubtitleSwatchSize + SubtitleSwatchGap

/**
 * The narrowest Style rail that keeps every control whole: five whole colour swatches (5 × 32 + 4 × 8 dp), which
 * is wider than a ± stepper (40 + 8 + 84 + 8 + 40 dp). The Font row fills the rail, so its "›" stays inside.
 */
private val StyleRailMinWidth = SubtitleSwatchPitch * 5 - SubtitleSwatchGap
private val SubtitleRailGap = 14.dp
internal val SubtitlePanelSidePadding = 52.dp

/** The size of the player's lock in [PlayerToolbar]. */
private val PlayerToolbarButtonSize = 48.dp

/** How far [PlayerToolbar] sits in from the window's end on short windows: the edge the player's controls keep. */
private val PlayerToolbarEndInset = 20.dp

/** The gap the delay controls keep before the lock. */
private val LockGap = 8.dp

/**
 * How far before the panel's end the title row ends: the player's lock sits over it, [PlayerToolbarEndInset] in from
 * the window's end, which is [SubtitlePanelSidePadding] past the panel's.
 */
internal val LockClearance = PlayerToolbarButtonSize + PlayerToolbarEndInset + LockGap - SubtitlePanelSidePadding

/** Below this panel width (824 dp) the three rails don't fit in a row, so Style goes below the other two. */
internal val SubtitleColumnsStackBelow =
    LanguageRailWidth + OptionRailWidth + StyleRailMinWidth + SubtitleRailGap * 2 + SubtitlePanelSidePadding * 2

/** Below this panel width (618 dp) even Languages and Subtitles don't fit side by side, so all three rails stack. */
internal val SubtitleTwoColumnsBelow = LanguageRailWidth + OptionRailWidth + SubtitleRailGap + SubtitlePanelSidePadding * 2

/** How much of the Style rail (its title) shows below the two side-by-side lists. */
private val StyleTitlePeek = 32.dp

internal enum class SubtitleColumnsLayout {
    /** Languages, Subtitles and Style side by side. */
    ROW,

    /** Languages and Subtitles side by side, Style below them, in one scrolling column. Short landscape windows. */
    STYLE_BELOW,

    /** Every rail full width, one below the other, in one scrolling column. Narrow windows. */
    STACKED,
}

internal fun subtitleColumnsLayout(windowWidth: Dp): SubtitleColumnsLayout = when {
    windowWidth >= SubtitleColumnsStackBelow -> SubtitleColumnsLayout.ROW
    windowWidth >= SubtitleTwoColumnsBelow -> SubtitleColumnsLayout.STYLE_BELOW
    else -> SubtitleColumnsLayout.STACKED
}

/**
 * Narrows a Style rail [width] to end where the next colour swatch would start, so the swatch rows, which scroll
 * sideways, show whole swatches and never a cut one.
 */
internal fun endBeforePartialSwatch(width: Dp): Dp {
    val wholeSwatches = ((width + SubtitleSwatchGap) / SubtitleSwatchPitch).toInt()
    return minOf(width, SubtitleSwatchPitch * wholeSwatches)
}

/** Stacked, a list shows at most this many whole rows and half of the next. */
private const val StackedRailMaxWholeRows = 5
internal val SubtitleListPadding = 8.dp
internal val SubtitleListRowGap = 4.dp
internal val SubtitleListRowVerticalPadding = 8.dp

/**
 * How tall the Languages and Subtitles lists may be. Stacked, each list takes at most half the rail, so the next rail's
 * title peeks in below it, and ends on a half row, which its end fade turns into "scroll for more". With Style below two
 * side-by-side lists, the lists leave room for the Style title to peek, but always show "None" and the next row whole.
 */
internal fun subtitleListMaxHeight(layout: SubtitleColumnsLayout, railMaxHeight: Dp, listRowHeight: Dp): Dp = when (layout) {
    SubtitleColumnsLayout.STACKED -> {
        val wholeRows = ((railMaxHeight / 2 - SubtitleListPadding) / listRowHeight - 0.5f).toInt()
        SubtitleListPadding + listRowHeight * (wholeRows.coerceIn(1, StackedRailMaxWholeRows) + 0.5f)
    }
    SubtitleColumnsLayout.STYLE_BELOW -> {
        val wholeRows = ((railMaxHeight - StyleTitlePeek - SubtitleListPadding) / listRowHeight - 0.5f).toInt()
        SubtitleListPadding + listRowHeight * (wholeRows.coerceAtLeast(2) + 0.5f)
    }
    SubtitleColumnsLayout.ROW -> railMaxHeight
}

/** How wide the Style rail is in a panel whose rails share [maxWidth]. */
internal fun subtitleStyleRailWidth(layout: SubtitleColumnsLayout, maxWidth: Dp): Dp = when (layout) {
    SubtitleColumnsLayout.ROW -> maxWidth - LanguageRailWidth - OptionRailWidth - SubtitleRailGap * 2
    else -> maxWidth
}
    .coerceAtMost(StyleRailWidth)
    .let(::endBeforePartialSwatch)

/** The Languages and Subtitles rails ([lists]) and the [style] rail, placed by [layout]. */
@Composable
internal fun SubtitleColumns(
    layout: SubtitleColumnsLayout,
    style: @Composable () -> Unit,
    lists: @Composable () -> Unit,
) {
    val rowArrangement = Arrangement.spacedBy(SubtitleRailGap)
    when (layout) {
        SubtitleColumnsLayout.ROW -> Row(horizontalArrangement = rowArrangement, verticalAlignment = Alignment.Top) {
            lists()
            style()
        }

        SubtitleColumnsLayout.STYLE_BELOW -> Column(Modifier.fadingVerticalScroll(), verticalArrangement = rowArrangement) {
            Row(horizontalArrangement = rowArrangement, verticalAlignment = Alignment.Top) { lists() }
            style()
        }

        SubtitleColumnsLayout.STACKED -> Column(Modifier.fadingVerticalScroll(), verticalArrangement = rowArrangement) {
            lists()
            style()
        }
    }
}
