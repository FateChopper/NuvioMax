package com.nuvio.app.features.livetv

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.FoldPosture
import com.nuvio.app.core.ui.LocalFoldPosture
import com.nuvio.app.foldable.HingeSpan
import com.nuvio.app.foldable.end
import com.nuvio.app.foldable.rememberHingeSpan

/** Phones decode four small pictures at once, and more than that no longer fits an unfolded screen. */
internal const val MaxWallTiles = 4

/**
 * How many columns show [count] pictures of 16:9 at their largest. A screen that is [bentAcross] or [bentDown] needs an
 * even number of columns or rows, so no picture lies over the bend.
 */
internal fun wallColumns(count: Int, width: Int, height: Int, bentAcross: Boolean = false, bentDown: Boolean = false): Int =
    (1..count.coerceAtLeast(1)).filter { columns ->
        val rows = (count + columns - 1) / columns
        count < 2 || ((!bentAcross || columns % 2 == 0) && (!bentDown || rows % 2 == 0))
    }.maxBy { columns ->
        val rows = (count + columns - 1) / columns
        minOf(width.toFloat() / columns, height.toFloat() / rows * 16 / 9)
    }

/** [size] in [parts] with [gap] between them. An even number of parts splits at the [hinge] when one crosses. */
internal fun wallParts(size: Int, parts: Int, gap: Int, hinge: IntRange?): List<IntRange> {
    if (hinge != null && parts > 1 && parts % 2 == 0) {
        val first = wallParts(minOf(hinge.first, size), parts / 2, gap, null)
        val second = wallParts((size - hinge.end).coerceAtLeast(0), parts / 2, gap, null)
        return first + second.map { it.first + hinge.end until it.end + hinge.end }
    }
    val room = (size - gap * (parts - 1)).coerceAtLeast(0)
    return List(parts) { part ->
        val start = room * part / parts + gap * part
        start until start + room * (part + 1) / parts - room * part / parts
    }
}

/** The tiles in a grid clear of the hinge. The last row's tiles share its width, so three tiles leave no hole. */
@Composable
internal fun LiveTvWallGrid(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val hinge: HingeSpan = rememberHingeSpan()
    val bend = LocalFoldPosture.current?.takeIf { it.isHalfOpened }?.orientation
    val window = LocalWindowInfo.current
    Layout(content, modifier.then(hinge.modifier)) { tiles, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val gap = 4.dp.roundToPx()
        val across = with(hinge) { verticalIn(width, window.containerSize.width) }
        val down = with(hinge) { horizontalIn(height) }
        val bentAcross = across != null && bend == FoldPosture.Orientation.Vertical
        val columns = wallColumns(tiles.size, width, height, bentAcross, down != null && bend == FoldPosture.Orientation.Horizontal)
        val rows = tiles.chunked(columns)
        val heights = wallParts(height, rows.size.coerceAtLeast(1), gap, down)
        val placed = rows.flatMapIndexed { row, inRow ->
            val widths = wallParts(width, if (bentAcross) columns else inRow.size, gap, across)
            inRow.mapIndexed { column, tile ->
                val x = widths[column]
                val y = heights[row]
                Triple(tile.measure(Constraints.fixed(x.end - x.first, y.end - y.first)), x.first, y.first)
            }
        }
        layout(width, height) { placed.forEach { (tile, x, y) -> tile.place(x, y) } }
    }
}

internal enum class WallTileState { Loading, Playing, Failed }

/**
 * The picture of [channel], which has a link that plays now, fitted into the tile. All tiles play, and only the one
 * with [sound] is heard. Its [attempt] changes to start it again after it failed.
 */
@Composable
internal expect fun LiveTvWallPicture(
    channel: LiveTvChannel,
    attempt: Int,
    sound: Boolean,
    playing: Boolean,
    onState: (WallTileState) -> Unit,
    modifier: Modifier = Modifier,
)

/** Stops the wall while a call or another app has the sound, and when headphones come off. */
@Composable
internal expect fun LiveTvWallAudio(playing: Boolean, onPlayingChange: (Boolean) -> Unit)
