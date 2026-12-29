package com.nuvio.app.foldable

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * One line of filters over the whole width of a page. It scrolls out over the page's edge, without [fadeScrollEnd]: the
 * layer that needs shows the dock's glass a second time, here. While the device is half open, a chip that would lie on
 * the hinge starts behind it.
 */
@Composable
internal fun ChipRow(modifier: Modifier = Modifier, chips: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val hinge = if (hasVerticalHinge()) rememberHingeSpan(halfOpenedOnly = true) else null
    Layout(
        content = chips,
        modifier = modifier
            .fillMaxWidth()
            .then(hinge?.modifier ?: Modifier)
            .horizontalScroll(scroll)
            .padding(bottom = 4.dp),
    ) { measurables, constraints ->
        val placed = measurables.map { it.measure(Constraints()) }
        val edge = 16.dp.roundToPx()
        // What scrolls is at least as wide as the screen it scrolls in.
        val screen = constraints.minWidth
        val clear = PosterGridHingeGap.roundToPx()
        val fold = hinge?.run { verticalIn(screen) }?.let {
            if (layoutDirection == LayoutDirection.Ltr) (it.first - clear)..(it.end + clear)
            else (screen - it.end - clear)..(screen - it.first + clear)
        }
        val starts = chipStarts(placed.map { it.width }, edge, 8.dp.roundToPx(), fold)
        val end = if (placed.isEmpty()) 0 else starts.last() + placed.last().width + edge
        layout(maxOf(end, screen), placed.maxOfOrNull { it.height } ?: 0) {
            placed.forEachIndexed { index, chip -> chip.placeRelative(starts[index], 0) }
        }
    }
}

/** Where chips of [widths] start, [gap] apart from [edge] on. One that would lie on the [fold] goes behind it. */
internal fun chipStarts(widths: List<Int>, edge: Int, gap: Int, fold: IntRange?): List<Int> {
    var next = edge
    return widths.map { width ->
        val start = if (fold != null && next < fold.last && next + width > fold.first) fold.last else next
        next = start + width + gap
        start
    }
}
