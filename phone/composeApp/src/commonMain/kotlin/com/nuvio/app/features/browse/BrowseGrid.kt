package com.nuvio.app.features.browse

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.features.home.components.foldPosterGridColumns
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinCard
import com.nuvio.app.features.themestore.SkinHomeKind
import com.nuvio.app.foldable.HingeSpan
import com.nuvio.app.foldable.end
import com.nuvio.app.foldable.rememberHingeSpan
import kotlin.math.roundToInt

/** From here on a page has room for two halves. */
internal val BrowseHalvesFrom = 600.dp

/** Large letters take a column away from here on. */
private const val LargeLetters = 1.3f

private val FoldClearance = 14.dp

/** At each side of a page. */
internal val BrowseMargin = 16.dp

/** How many cards of this shape stand beside each other on a page [width] wide, which [page] is placed on. */
@Composable
internal fun SkinCard.columns(width: Dp, page: HingeSpan): Int {
    val density = LocalDensity.current
    val columns = browseColumns(this, posters = foldPosterGridColumns(width), isOpen = width >= BrowseHalvesFrom, hasLargeLetters = density.fontScale >= LargeLetters)
    val gap = browseGap
    val filling by remember(page, width, density, columns, gap) {
        derivedStateOf {
            with(density) {
                val side = BrowseMargin.roundToPx()
                val fold = with(page) { verticalIn(width.roundToPx()) }
                fillingColumns(columns, width.roundToPx() - 2 * side, gap.roundToPx(), fold?.let { it.first - side until it.end - side }?.withClearance(this))
            }
        }
    }
    return filling
}

/** One column more where a menu at the side makes the page behind the fold the wider one, if it then holds more of the pictures. */
internal fun fillingColumns(columns: Int, width: Int, gap: Int, fold: IntRange?): Int {
    if (fold == null) return columns
    fun filled(count: Int) = browseCells(width, count, gap, fold).width * count
    return if (filled(columns + 1) > filled(columns)) columns + 1 else columns
}

/** Clear of the fold on each side. The end is where the first card behind it may start. */
private fun IntRange.withClearance(density: Density): IntRange = with(density) { (first - FoldClearance.roundToPx())..(end + FoldClearance.roundToPx()) }

/** [posters] fit there, in the size the person chose for them. */
internal fun browseColumns(card: SkinCard, posters: Int, isOpen: Boolean, hasLargeLetters: Boolean): Int {
    // Posters have made room for large letters already.
    val less = if (hasLargeLetters) 1 else 0
    val columns = when (card) {
        SkinCard.Poster, SkinCard.Tape -> posters
        SkinCard.Square, SkinCard.Round, SkinCard.Free -> (posters * 2 / 3f).roundToInt().coerceAtLeast(2) - less
        SkinCard.Wide -> (posters / 3f).roundToInt() - less
    }.coerceAtLeast(1)
    return if (isOpen) (columns + columns % 2).coerceAtLeast(2) else columns
}

/** The side of an open page behind the fold, where a list leaves room for its preview. */
@Composable
internal fun Modifier.besideList(): Modifier =
    fillMaxSize().padding(LocalVerticalBarPadding.current).sideOfFold(rememberHingeSpan(), isBehind = true).padding(start = 14.dp, end = 16.dp)

/** One side of the page: up to the fold, or the one [isBehind] it. Without a fold it is half the page. [hinge] may be shared by all rows of a list. */
internal fun Modifier.sideOfFold(hinge: HingeSpan, isBehind: Boolean = false): Modifier =
    fillMaxWidth().then(hinge.sharedRowModifier).layout { measurable, constraints ->
        val page = constraints.maxWidth
        val fold = with(hinge) { verticalIn(page) } ?: (page / 2 until page / 2)
        val isLeft = isBehind != (layoutDirection == LayoutDirection.Ltr)
        val width = if (isLeft) fold.first else page - fold.end
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(page, placeable.height) { placeable.place(if (isLeft) 0 else page - width, 0) }
    }

/** On a shelf, for posters [posterWidth] wide. */
internal fun SkinCard.shelfWidth(posterWidth: Int): Dp = when (this) {
    SkinCard.Poster, SkinCard.Tape, SkinCard.Free -> posterWidth.dp
    SkinCard.Square, SkinCard.Round -> (posterWidth * 1.25f).dp
    SkinCard.Wide -> (posterWidth * 1.9f).dp
}

/** Between two cards. TikTok's theme shows a wall of pictures. */
internal val browseGap: Dp
    @Composable get() = if (LocalSkin.current.skin.home == SkinHomeKind.Swipe) 2.dp else 12.dp

/** A row of [columns] equally wide cells that leaves the fold free, bent or flat. [hinge] is shared by all rows of a grid. */
@Composable
internal fun BrowseGridRow(columns: Int, gap: Dp, hinge: HingeSpan, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.fillMaxWidth().then(hinge.sharedRowModifier)) { measurables, constraints ->
        val width = constraints.maxWidth
        val fold = with(hinge) { verticalIn(width) }
        val space = gap.roundToPx()
        val cells = browseCells(width, columns, space, fold?.withClearance(this))
        val placeables = measurables.take(columns).mapIndexed { index, cell ->
            // Cells count from the physical left, so with Arabic the first one stands on the right.
            val place = cells.starts[if (layoutDirection == LayoutDirection.Ltr) index else columns - 1 - index]
            place to cell.measure(constraints.copy(minWidth = cells.width, maxWidth = cells.width, minHeight = 0))
        }
        layout(width, placeables.maxOfOrNull { it.second.height } ?: 0) {
            placeables.forEach { (x, placeable) -> placeable.place(x, 0) }
        }
    }
}

internal class BrowseCells(val starts: List<Int>, val width: Int)

/** [columns] cells in [width] px, [gap] apart, none of them on the [fold], whose end is where the first one behind it may start. All are as wide as the narrower side allows, and the last one ends where the page does. */
internal fun browseCells(width: Int, columns: Int, gap: Int, fold: IntRange?): BrowseCells {
    fun fitting(room: Int, count: Int) = ((room - (count - 1) * gap) / count).coerceAtLeast(0)
    if (fold == null || columns < 2 || fold.first <= 0 || fold.last >= width) {
        val cell = fitting(width, columns)
        return BrowseCells(List(columns) { it * (cell + gap) }, cell)
    }
    val before = (columns * (fold.first + fold.last) / 2f / width).roundToInt().coerceIn(1, columns - 1)
    val cell = minOf(fitting(fold.first, before), fitting(width - fold.last, columns - before))
    val left = List(before) { it * (cell + gap) }
    return BrowseCells(left + List(columns - before) { width - cell - (columns - before - 1 - it) * (cell + gap) }, cell)
}
