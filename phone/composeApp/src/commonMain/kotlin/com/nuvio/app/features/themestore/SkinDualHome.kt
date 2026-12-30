package com.nuvio.app.features.themestore

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.profiles.LocalCornerOrb
import com.nuvio.app.features.profiles.OrbCorner
import com.nuvio.app.features.profiles.besideCornerOrb
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.foldable.glass.FoldPageArt
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.skin_dual_larger
import nuvio.composeapp.generated.resources.skin_dual_smaller
import nuvio.composeapp.generated.resources.skin_next_row
import nuvio.composeapp.generated.resources.skin_previous_row
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

/** Two screens in one frame: above, the chosen title with depth in it; below, everything to choose from, as large as you like. */
@Composable
internal fun DualHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val palette = LocalSkin.current.palette ?: return
    val groups = rememberTileGroups(state)
    if (groups.isEmpty()) return
    var chosenGroup by rememberSaveable { mutableIntStateOf(0) }
    val index = chosenGroup.coerceIn(0, groups.lastIndex)
    val group = groups[index]
    var chosenTile by rememberSaveable(group.key) { mutableIntStateOf(0) }
    val tile = group.tiles[chosenTile.coerceIn(0, group.tiles.lastIndex)]
    FoldPageArt { tile.wideArt ?: tile.art }
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd)))) {
        val width = maxWidth
        val top = skinTopInset() + 8.dp
        val bottom = skinBottomInset() - 14.dp
        val margin = if (width < 600.dp) 12.dp else 24.dp
        // Side by side, the lower screen has the page's corner with the orb in it.
        val stacked = posture == SkinPosture.Tabletop || posture != SkinPosture.Book && maxHeight >= 480.dp
        val upper: @Composable (Modifier) -> Unit = { DepthScreen(tile, stacked, it) }
        val lower: @Composable (Modifier) -> Unit = { modifier ->
            TouchScreen(group, tile, state, scroll, modifier, !stacked, index > 0, index < groups.lastIndex, { chosenGroup = (index + it).coerceIn(0, groups.lastIndex) }, { chosenTile = it }, { chosenGroup = 0 })
        }
        when {
            posture == SkinPosture.Tabletop -> SkinPanes(
                posture,
                width / 2,
                { upper(Modifier.fillMaxSize().padding(start = margin, end = margin, top = top, bottom = 12.dp)) },
                { lower(Modifier.fillMaxSize().padding(start = margin, end = margin, top = 12.dp, bottom = bottom)) },
            )
            posture == SkinPosture.Book || maxHeight < 480.dp -> {
                val lead: @Composable () -> Unit = { upper(Modifier.fillMaxSize().padding(start = margin, end = 12.dp, top = top, bottom = bottom)) }
                val rest: @Composable () -> Unit = { lower(Modifier.fillMaxSize().padding(start = 12.dp, end = margin, top = top, bottom = bottom)) }
                SkinPanesOrHalves(posture, width, lead, rest)
            }
            else -> Column(Modifier.fillMaxSize().padding(start = margin, end = margin, top = top, bottom = bottom), Arrangement.spacedBy(12.dp)) {
                upper(Modifier.fillMaxWidth().weight(if (width < 600.dp) 0.46f else 0.52f))
                lower(Modifier.fillMaxWidth().weight(if (width < 600.dp) 0.54f else 0.48f))
            }
        }
    }
}

/** The frame both screens are set in. */
@Composable
private fun Modifier.bezel(): Modifier {
    val palette = LocalSkin.current.palette ?: return this
    val edge = if (palette.light) listOf(Color.White, Color(0xFFD9DEE4)) else listOf(Color(0xFF3C3E45), Color(0xFF17181C))
    return shadow(8.dp, RoundedCornerShape(24.dp)).background(Brush.verticalGradient(edge), RoundedCornerShape(24.dp)).border(1.dp, palette.border, RoundedCornerShape(24.dp)).padding(7.dp).clip(RoundedCornerShape(18.dp))
}

/** The upper screen. Its layers move apart as the device tilts: the art lies deep, the words stand in front of the glass. */
@Composable
private fun DepthScreen(tile: SkinTile, orbHere: Boolean, modifier: Modifier) {
    val live = LocalSkinLive.current
    BoxWithConstraints(modifier.bezel().background(Color.Black)) {
        val tall = maxHeight > 300.dp
        val wide = maxWidth > 520.dp
        Crossfade(tile, Modifier.fillMaxSize(), tween(320), label = "upper") { shown ->
            TileBackdrop(shown, Modifier.fillMaxSize().graphicsLayer {
                scaleX = 1.10f + 0.02f * live.wave(24f)
                scaleY = scaleX
                translationX = size.width * 0.036f * live.tiltX
                translationY = size.height * (0.010f * live.wave(17f) - 0.030f * live.tiltY)
            })
        }
        Box(Modifier.fillMaxSize().skinScrim(Color(0xF2000000), 0.18f))
        SkinClock(MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), Color.White, Modifier.align(Alignment.TopEnd).then(if (orbHere && LocalCornerOrb.current == OrbCorner.TopEnd) Modifier.padding(top = 12.dp, end = 70.dp) else Modifier.padding(14.dp)).background(Color(0x99000000), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp))
        Column(
            Modifier.align(Alignment.BottomStart).graphicsLayer {
                translationX = -7.dp.toPx() * live.tiltX
                translationY = 5.dp.toPx() * live.tiltY
            }.padding(18.dp).widthIn(max = 560.dp),
            Arrangement.spacedBy(6.dp),
        ) {
            Text(tile.title, color = Color.White, style = MaterialTheme.typography.headlineLarge.copy(fontSize = if (wide) 34.sp else 27.sp, lineHeight = if (wide) 38.sp else 31.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            tile.detail?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (tall) tile.about?.let { Text(it, color = Color(0xFFE3E6EC), style = MaterialTheme.typography.bodyMedium, maxLines = if (wide) 3 else 2, overflow = TextOverflow.Ellipsis) }
            tile.progress?.let { SkinProgress(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(50))) }
            Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp)) {
                tile.open?.let { SkinButton(tile.openLabel(), it, Modifier.widthIn(min = 150.dp)) }
                tile.meta?.let { SkinSaveButton(it, fill = Color(0xCC30343C)) }
            }
        }
    }
}

/** The lower screen: one shelf at a time in rows that run sideways. The first tap on a tile shows it above, the second opens it. */
@Composable
private fun TouchScreen(
    group: SkinTileGroup,
    chosen: SkinTile,
    state: SkinHomeState,
    scroll: SkinHomeScroll,
    modifier: Modifier,
    orbHere: Boolean,
    before: Boolean,
    after: Boolean,
    onShelf: (Int) -> Unit,
    onChoose: (Int) -> Unit,
    onFirst: () -> Unit,
) {
    val palette = LocalSkin.current.palette ?: return
    var rows by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.bezel().background(palette.surface)) {
        Row(Modifier.fillMaxWidth().height(52.dp).background(palette.card).then(if (orbHere) Modifier.besideCornerOrb(56.dp) else Modifier).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Key(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(Res.string.skin_previous_row), before) { onShelf(-1) }
            Text(
                group.title.replace(" - ", " "),
                Modifier.weight(1f).semantics { heading() },
                color = palette.ink,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Key(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(Res.string.skin_next_row), after) { onShelf(1) }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            // Tiles of about a thumb's width to begin with; the two keys make them larger or smaller.
            // A closing pane can be exactly as wide as the padding. Never divide by its remaining width.
            val target = if (maxHeight > maxWidth * 1.4f) ((maxWidth - 24.dp) / 2.1f).coerceAtLeast(64.dp) else 118.dp
            val usual = ((maxHeight - 12.dp) / target).toInt().coerceAtLeast(1)
            val most = ((maxHeight - 12.dp) / 64.dp).toInt().coerceAtLeast(1)
            val count = (usual + rows).coerceIn(1, most)
            val gap = 10.dp
            val side = ((maxHeight - 24.dp - gap * (count - 1)) / count).coerceAtLeast(40.dp)
            key(group.key) {
                val grid = rememberLazyGridState()
                SideEffect { scroll.toTop = { if (grid.firstVisibleItemIndex == 0) onFirst() else grid.animateScrollToItem(0) } }
                LazyHorizontalGrid(
                    GridCells.Fixed(count),
                    Modifier.fillMaxSize(),
                    grid,
                    PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    flingBehavior = rememberSnapFlingBehavior(grid, SnapPosition.Start),
                ) {
                    itemsIndexed(group.tiles, key = { _, tile -> tile.key }) { index, tile -> Slot(tile, tile.key == chosen.key, state, side) { onChoose(index) } }
                }
            }
            Row(Modifier.align(Alignment.BottomEnd).padding(8.dp).shadow(4.dp, RoundedCornerShape(14.dp)).background(palette.card, RoundedCornerShape(14.dp)).border(1.dp, palette.border, RoundedCornerShape(14.dp))) {
                Key(Icons.Rounded.GridView, stringResource(Res.string.skin_dual_larger), count > 1) { rows = count - 1 - usual }
                Key(Icons.Rounded.ViewModule, stringResource(Res.string.skin_dual_smaller), count < most) { rows = count + 1 - usual }
            }
        }
    }
}

@Composable
private fun Key(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalSkin.current.palette ?: return
    Box(Modifier.size(48.dp).sinks().clip(RoundedCornerShape(12.dp)).clickable(enabled, role = Role.Button, onClick = onClick), Alignment.Center) {
        Icon(icon, label, Modifier.size(28.dp), if (enabled) palette.accent else palette.inkSoft.copy(alpha = 0.4f))
    }
}

/** A tile in its slot; the chosen one stands in a lit frame. */
@Composable
private fun Slot(tile: SkinTile, on: Boolean, state: SkinHomeState, side: Dp, onChoose: () -> Unit) {
    val palette = LocalSkin.current.palette ?: return
    val live = LocalSkinLive.current
    val shown = remember(tile, on) { tile.choosing { if (on) tile.open?.invoke() else onChoose() } }
    Box(Modifier.size(side).jelly().glows(live, palette.accent, Color.White) { if (on) 1f else 0f }.padding(7.dp).semantics { selected = on; contentDescription = tile.title }) {
        TileFace(shown, state, Modifier.fillMaxSize().shadow(2.dp, RoundedCornerShape(12.dp)), 12.dp)
    }
}
