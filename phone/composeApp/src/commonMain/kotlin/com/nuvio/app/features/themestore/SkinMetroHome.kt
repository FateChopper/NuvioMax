package com.nuvio.app.features.themestore

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.FoldOptions
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_view_all
import org.jetbrains.compose.resources.stringResource

private val MetroGap = 10.dp

/** The flat colours the tiles turn over to, all of them dark enough for white words. */
private val MetroHues = listOf(Color(0xFF0050EF), Color(0xFF00713A), Color(0xFFA20025), Color(0xFF6A00FF), Color(0xFF9A4200), Color(0xFF006C7A), Color(0xFFB0006A))

/** A tile's place in a block that is four small tiles wide: [x], [y], and how many small tiles it is wide and high. */
internal class MetroPlace(val x: Int, val y: Int, val wide: Int, val high: Int)

/** One block of tiles without a gap in it. */
internal enum class MetroBlock(val rows: Int, vararg val places: MetroPlace) {
    Wide(2, MetroPlace(0, 0, 4, 2)),
    Pair(2, MetroPlace(0, 0, 2, 2), MetroPlace(2, 0, 2, 2)),
    Five(2, MetroPlace(0, 0, 2, 2), MetroPlace(2, 0, 1, 1), MetroPlace(3, 0, 1, 1), MetroPlace(2, 1, 1, 1), MetroPlace(3, 1, 1, 1)),
    FiveTurned(2, MetroPlace(2, 0, 2, 2), MetroPlace(0, 0, 1, 1), MetroPlace(1, 0, 1, 1), MetroPlace(0, 1, 1, 1), MetroPlace(1, 1, 1, 1)),
}

/**
 * Cuts [count] titles into as few blocks as fill whole rows of [across], so that no row has a hole in it: fives, then pairs,
 * then wide ones. Fives lie between the others and point both ways.
 */
internal fun metroBlocks(count: Int, across: Int): List<MetroBlock> {
    val (fives, pairs, wides) = (0..count / 5).flatMap { fives -> (0..(count - fives * 5) / 2).map { pairs -> Triple(fives, pairs, count - fives * 5 - pairs * 2) } }
        .filter { (fives, pairs, wides) -> (fives + pairs + wides) % across == 0 }
        .minByOrNull { (fives, pairs, wides) -> (fives + pairs + wides) * 10 + wides * 6 } ?: Triple(0, 0, count)
    val others = List(pairs) { MetroBlock.Pair } + List(wides) { MetroBlock.Wide }
    return buildList {
        for (index in 0 until maxOf(fives, others.size)) {
            others.getOrNull(index)?.let(::add)
            if (index < fives) add(if (index % 2 == 0) MetroBlock.Five else MetroBlock.FiveTurned)
        }
    }
}

/** Large plain words and flat tiles that turn over by themselves. Every tile leans away from the finger that presses it. */
@Composable
internal fun MetroHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val groups = rememberTileGroups(state)
    val lead = remember(state) { state.heroes.take(3).map(state::tile) }
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(MaterialTheme.colorScheme.background)) {
        val width = maxWidth
        val top = skinTopInset() + 6.dp
        val bottom = skinBottomInset()
        val margin = if (width < 600.dp) 16.dp else 28.dp
        val wall: @Composable (Dp, Int, Boolean, Dp) -> Unit = { room, columns, whole, start ->
            // Blocks lie side by side on a wide page, with the crease between two of them.
            val gutter = if (columns > 1) margin * 2 else 0.dp
            val block = (room - margin * 2 - gutter * (columns - 1)) / columns
            LazyColumn(Modifier.fillMaxSize(), scroll.list, PaddingValues(start = margin, end = margin, top = start, bottom = bottom), verticalArrangement = Arrangement.spacedBy(MetroGap)) {
                if (whole && lead.isNotEmpty()) {
                    item("lead", "lead") {
                        Row(horizontalArrangement = Arrangement.spacedBy(gutter)) {
                            val shown = lead.take(columns)
                            shown.forEachIndexed { index, tile -> MetroTile(tile, state, (room - margin * 2 - gutter * (shown.size - 1)) / shown.size, (block - MetroGap) / 2, index, lead = true) }
                        }
                    }
                }
                groups.forEachIndexed { number, group ->
                    val tiles = group.tiles.filter { !it.opensAll }.let { all -> if (all.size > 12 && group.tiles.last().opensAll) all.take(if (columns > 1) 14 else 12) else all }
                    if (tiles.isEmpty()) return@forEachIndexed
                    item("${group.key}_title", "title") { MetroHeading(group) }
                    // What each block holds, then the blocks two by two on a wide page.
                    var from = 0
                    val blocks = metroBlocks(tiles.size, columns).map { kind -> kind to tiles.subList(from, from + kind.places.size).also { from += kind.places.size } }
                    blocks.chunked(columns).forEachIndexed { row, pair ->
                        item("${group.key}_$row", "tiles") {
                            Row(horizontalArrangement = Arrangement.spacedBy(gutter)) {
                                val seed = number * 7 + row * 3
                                // One or two titles alone are as wide as the page, but no higher than the others.
                                if (pair.size < columns) pair.flatMap { it.second }.let { few -> few.forEachIndexed { index, tile -> MetroTile(tile, state, (room - margin * 2 - gutter * (few.size - 1)) / few.size, (block - MetroGap) / 2, seed + index) } }
                                else pair.forEachIndexed { column, (kind, titles) -> MetroTiles(kind, titles, state, block, seed + column) }
                            }
                        }
                    }
                }
            }
        }
        if (posture == SkinPosture.Flat || lead.isEmpty()) {
            wall(width, (width / 400.dp).toInt().coerceIn(1, 3), true, top)
        } else {
            val book = posture == SkinPosture.Book
            SkinPanes(
                posture,
                width / 2,
                lead = {
                    BoxWithConstraints(Modifier.fillMaxSize().padding(start = margin, end = margin, top = top, bottom = if (book) bottom else 12.dp)) {
                        val room = maxWidth
                        if (book) {
                            val shown = lead.take((maxHeight / (room / 2)).toInt().coerceIn(1, lead.size))
                            Column(verticalArrangement = Arrangement.spacedBy(MetroGap)) {
                                val high = (this@BoxWithConstraints.maxHeight - MetroGap * (shown.size - 1)) / shown.size
                                shown.forEachIndexed { index, tile -> MetroTile(tile, state, room, high, index, lead = true) }
                            }
                        } else {
                            MetroTile(lead.first(), state, room, maxHeight, 0, lead = true)
                        }
                    }
                },
                rest = { wall(if (book) width / 2 else width, if (book) 1 else 2, false, if (book) top else 4.dp) },
            )
        }
    }
}

/** The name of a shelf in large plain letters, with an arrow in a ring where there is more. */
@Composable
private fun MetroHeading(group: SkinTileGroup) {
    val colors = MaterialTheme.colorScheme
    val open = group.tiles.lastOrNull { it.opensAll }?.open
    val all = stringResource(Res.string.home_view_all)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = all, onClick = open)).padding(top = 10.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Text(
            group.title.replace(" - ", " ").lowercase(),
            Modifier.weight(1f, fill = false).semantics { heading() },
            color = colors.onBackground,
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 36.sp, lineHeight = 42.sp, fontWeight = FontWeight.Normal, letterSpacing = (-1).sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (open != null) {
            Box(Modifier.size(28.dp).border(2.dp, colors.onBackground, CircleShape), Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(17.dp), colors.onBackground)
            }
        }
    }
}

@Composable
private fun MetroTiles(kind: MetroBlock, tiles: List<SkinTile>, state: SkinHomeState, width: Dp, seed: Int) {
    val unit = (width - MetroGap * 3) / 4
    Box(Modifier.size(width, unit * kind.rows + MetroGap * (kind.rows - 1))) {
        kind.places.forEachIndexed { index, place ->
            val tile = tiles.getOrNull(index) ?: return@forEachIndexed
            Box(Modifier.padding(start = (unit + MetroGap) * place.x, top = (unit + MetroGap) * place.y)) {
                MetroTile(tile, state, unit * place.wide + MetroGap * (place.wide - 1), unit * place.high + MetroGap * (place.high - 1), seed + index, small = place.wide == 1)
            }
        }
    }
}

/** One flat tile. All but the small ones turn over now and then. */
@Composable
private fun MetroTile(tile: SkinTile, state: SkinHomeState, width: Dp, height: Dp, seed: Int, small: Boolean = false, lead: Boolean = false) {
    val back: (@Composable () -> Unit)? = if (small || !tile.hasStory) null else { { TileStory(tile, 0.dp, if (lead) 4 else 3, MetroHues[seed.mod(MetroHues.size)], Color.White) } }
    Box(Modifier.size(width, height)) {
        TurningTile(tile, state, seed, small, lead, back)
        // It stays where it is while the tile turns.
        if (lead) tile.meta?.let { SkinSaveButton(it, Modifier.align(Alignment.TopEnd), fill = Color(0xB3000000)) }
    }
}

@Composable
private fun TurningTile(tile: SkinTile, state: SkinHomeState, seed: Int, small: Boolean, lead: Boolean, back: (@Composable () -> Unit)?) {
    LiveTile(seed.mod(7), Modifier.fillMaxSize().leansAway(), back) {
        Box(Modifier.fillMaxSize()) {
            val face = remember(tile) { if (small) tile else tile.wide() }
            TileFace(face, state, Modifier.fillMaxSize().then(if (small) Modifier.semantics { contentDescription = tile.title } else Modifier), 0.dp)
            if (!small) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().skinScrim(Color(0xCC000000), 0f).padding(start = 10.dp, end = 10.dp, top = 26.dp, bottom = 9.dp)) {
                    Text(
                        tile.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = if (lead) 24.sp else 16.sp, lineHeight = if (lead) 28.sp else 20.sp, fontWeight = FontWeight.Normal),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Leans back on the side where a finger presses it. */
@Composable
internal fun Modifier.leansAway(): Modifier {
    if (!FoldOptions.animateTabs || LocalSkinPreview.current) return this
    val press = remember { Animatable(0f) }
    val at = remember { arrayOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    return this
        .graphicsLayer {
            cameraDistance = 10f * density
            rotationX = -at[0].y * 11f * press.value
            rotationY = at[0].x * 11f * press.value
            scaleX = 1f - 0.03f * press.value
            scaleY = scaleX
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                at[0] = Offset(down.position.x / size.width * 2f - 1f, down.position.y / size.height * 2f - 1f)
                scope.launch { press.animateTo(1f, spring(0.9f, 900f)) }
                waitForUpOrCancellation(PointerEventPass.Final)
                scope.launch { press.animateTo(0f, spring(0.6f, 420f)) }
            }
        }
}
