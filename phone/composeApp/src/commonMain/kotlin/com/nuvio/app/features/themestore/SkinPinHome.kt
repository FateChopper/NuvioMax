package com.nuvio.app.features.themestore

import com.nuvio.app.features.profiles.besideCornerOrb
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collections_tab_all
import org.jetbrains.compose.resources.stringResource

/** The titles of all shelves in turn, one from each, every title once: a wall that starts with something from everywhere. */
internal fun List<SkinTileGroup>.shuffledTogether(): List<SkinTile> {
    val seen = HashSet<String>()
    return (0 until (maxOfOrNull { it.tiles.size } ?: 0)).flatMap { index -> mapNotNull { it.tiles.getOrNull(index) } }.filter { !it.opensAll && seen.add(it.key) }
}

/** The shapes of pins in the order they come: whole posters between pictures that are wider or square. */
private val PinShapes = listOf(2f / 3f, 1f, 2f / 3f, 4f / 3f, 2f / 3f, 4f / 5f, 4f / 3f)

/** A wall of pins of different heights, a board for each shelf. */
@Composable
internal fun PinHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val palette = LocalSkin.current.palette ?: return
    val groups = rememberTileGroups(state)
    val boards = remember(groups) { groups.shelves() }
    if (groups.isEmpty()) return
    val all = stringResource(Res.string.collections_tab_all)
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    val board = chosen.coerceIn(0, boards.size)
    val pins = remember(boards, board) { if (board == 0) boards.shuffledTogether() else boards[board - 1].tiles }
    val titles = resumeTitles()
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd)))) {
        val width = maxWidth
        val margin = if (width < 600.dp) 10.dp else 24.dp
        val top = skinTopInset() + 4.dp
        val bottom = skinBottomInset()
        key(board) {
            val grid = rememberWallGrid(posture == SkinPosture.Tabletop)
            SideEffect { scroll.toTop = { grid.animateScrollToItem(0) } }
            val wall: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
                    ShelfChips(listOf(all) + boards.map { it.title }, board, margin, Modifier.fillMaxWidth().besideCornerOrb().padding(bottom = 4.dp)) { chosen = it }
                    Wall(pins, state, grid, width, margin, bottom, titles.takeIf { board == 0 })
                }
            }
            if (posture == SkinPosture.Tabletop) {
                // The pin at the top of the wall stands upright on the other half.
                val at by remember(grid, pins, state) { derivedStateOf { (grid.firstVisibleItemIndex - if (board == 0 && state.resume.isNotEmpty()) 1 else 0).coerceIn(0, pins.lastIndex.coerceAtLeast(0)) } }
                SkinPanes(posture, width / 2, { pins.getOrNull(at)?.let { UprightPin(it, Modifier.fillMaxSize().padding(start = margin, end = margin, top = top + 4.dp, bottom = 12.dp)) } }, { wall(Modifier.fillMaxSize().padding(top = 8.dp)) })
            } else {
                wall(Modifier.fillMaxSize().padding(top = top))
            }
        }
    }
}

/** Each of the two walls has a state of its own, as this kind cannot go from one grid to another; the new one starts where the old one was. */
@Composable
private fun rememberWallGrid(tabletop: Boolean): LazyStaggeredGridState {
    val last = remember { arrayOfNulls<LazyStaggeredGridState>(1) }
    return key(tabletop) { rememberLazyStaggeredGridState(last[0]?.firstVisibleItemIndex ?: 0) }.also { last[0] = it }
}

@Composable
private fun Wall(pins: List<SkinTile>, state: SkinHomeState, grid: LazyStaggeredGridState, width: Dp, margin: Dp, bottom: Dp, resumeTitles: Pair<String, String>?) {
    // An even number, so that the crease runs between two columns.
    val columns = if (width < 480.dp) 2 else (width / 150.dp).toInt().coerceAtLeast(2) / 2 * 2
    LazyVerticalStaggeredGrid(
        StaggeredGridCells.Fixed(columns),
        Modifier.fillMaxSize(),
        grid,
        PaddingValues(start = margin, end = margin, top = 4.dp, bottom = bottom),
        verticalItemSpacing = 14.dp,
        horizontalArrangement = Arrangement.spacedBy(if (width < 600.dp) 10.dp else 20.dp),
    ) {
        if (resumeTitles != null && state.resume.isNotEmpty()) {
            item("resume", "resume", StaggeredGridItemSpan.FullLine) {
                Column {
                    SkinHeading(resumeTitles.first, size = 18)
                    SkinResumeRow(state.resume, state, 0.dp, if (width < 600.dp) 176.dp else 220.dp)
                }
            }
        }
        itemsIndexed(pins, key = { _, tile -> tile.key }, contentType = { _, _ -> "pin" }) { index, tile -> Pin(tile, state, index) }
    }
}

/** A picture as it is, a plus on it and its name below. */
@Composable
private fun Pin(tile: SkinTile, state: SkinHomeState, index: Int) {
    val colors = MaterialTheme.colorScheme
    val shape = if (tile.opensAll) 1f else PinShapes[index % PinShapes.size]
    // A poster is shown whole; any other shape gets the picture without lettering.
    val face = remember(tile, shape) { if (shape < 0.7f || tile.opensAll) tile else tile.wide() }
    Column(Modifier.floats(LocalSkinLive.current, index, 1.5.dp, 0.25f + index % 3 * 0.2f), Arrangement.spacedBy(6.dp)) {
        Box(Modifier.jelly()) {
            TileFace(face, state, Modifier.fillMaxWidth().aspectRatio(shape).semantics { contentDescription = tile.title }, LocalSkin.current.skin.posterCorner, named = false)
            tile.meta?.let { SkinSaveButton(it, Modifier.align(Alignment.TopEnd).padding(4.dp), fill = Color(0xB3000000), shape = CircleShape) }
        }
        // A tile without a picture says its name itself.
        if (face.art != null) {
            Column(Modifier.padding(horizontal = 6.dp)) {
                Text(tile.title, color = colors.onBackground, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                tile.detail?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

/** One pin on the upright half of a phone that stands by itself. */
@Composable
private fun UprightPin(tile: SkinTile, modifier: Modifier) {
    val live = LocalSkinLive.current
    Box(modifier.clip(RoundedCornerShape(LocalSkin.current.skin.cardCorner)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Crossfade(tile, Modifier.fillMaxSize(), tween(320), label = "pin") { TileBackdrop(it, Modifier.fillMaxSize().alive(live)) }
        Box(Modifier.fillMaxSize().skinScrim(Color(0xF0000000), 0.2f))
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
            Column(Modifier.weight(1f).widthIn(max = 520.dp), Arrangement.spacedBy(4.dp)) {
                Text(tile.title, color = Color.White, style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                tile.detail?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            tile.open?.let { SkinButton(tile.openLabel(), it) }
            tile.meta?.let { SkinSaveButton(it) }
        }
    }
}
