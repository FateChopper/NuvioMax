package com.nuvio.app.features.themestore

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.profiles.besideCornerOrb
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import com.nuvio.app.core.ui.MovingPages
import com.nuvio.app.core.ui.rememberMovingPages
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.foldable.glass.FoldPageArt
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val CrossCell = 92.dp
private val CrossStrip = 104.dp
private val CrossRow = 84.dp

/** Shelves lie in a row and their titles hang below the one in front: a cross on the theme's wave. */
@Composable
internal fun CrossHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val palette = LocalSkin.current.palette ?: return
    val groups = rememberTileGroups(state)
    if (groups.isEmpty()) return
    val shelves = rememberMovingPages { groups.size }
    val scope = rememberCoroutineScope()
    val lists = remember { mutableStateMapOf<Int, LazyListState>() }
    val group = groups[shelves.currentPage.coerceAtMost(groups.lastIndex)]
    val list = lists[shelves.currentPage]
    val front by remember(group, list) { derivedStateOf { group.tiles[(list?.inFront() ?: 0).coerceAtMost(group.tiles.lastIndex)] } }
    SideEffect {
        scroll.toTop = {
            val current = lists[shelves.currentPage]
            if (current == null || current.firstVisibleItemIndex == 0) shelves.animateScrollToPage(0) else current.animateScrollToItem(0)
        }
    }
    FoldPageArt { front.wideArt ?: front.art }
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd)))) {
        val width = maxWidth
        val height = maxHeight
        val top = skinTopInset()
        val bottom = skinBottomInset() - 12.dp
        val cross: @Composable (Modifier, Dp) -> Unit = { modifier, room ->
            // The arm that hangs down stands a little in from the start.
            val anchor = if (room < 420.dp) 66.dp else 92.dp
            Column(modifier) {
                ShelfStrip(groups, shelves, anchor) { scope.launch { shelves.animateScrollToPage(it) } }
                HorizontalPager(shelves.here(), Modifier.fillMaxWidth().weight(1f), beyondViewportPageCount = 1) { page ->
                    groups.getOrNull(page)?.let { shown ->
                        val rows = rememberLazyListState()
                        LaunchedEffect(page, rows) { lists[page] = rows }
                        HangingTitles(shown, rows, state, anchor)
                    }
                }
            }
        }
        when {
            posture == SkinPosture.Book -> SkinPanes(
                posture,
                width / 2,
                lead = { CrossPreview(front, Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = top + 16.dp, bottom = bottom)) },
                rest = { Box(Modifier.fillMaxSize().padding(top = top + 8.dp, bottom = bottom)) { cross(Modifier.fillMaxSize(), width / 2) } },
            )
            posture == SkinPosture.Tabletop -> SkinPanes(
                posture,
                width / 2,
                lead = { CrossBackdrop(front, Modifier.fillMaxSize(), whole = true) },
                rest = {
                    Row(Modifier.fillMaxSize().padding(bottom = bottom)) {
                        cross(Modifier.weight(1f).fillMaxHeight(), width / 2)
                        CrossWords(front, Modifier.weight(1f).padding(start = 12.dp, end = 28.dp, top = 24.dp), 4)
                    }
                },
            )
            width >= 600.dp -> Row(Modifier.fillMaxSize().padding(top = top + 8.dp, bottom = bottom)) {
                cross(Modifier.weight(1f).fillMaxHeight(), width / 2)
                CrossPreview(front, Modifier.weight(1f).fillMaxHeight().padding(start = 20.dp, end = 28.dp, top = 8.dp), across = height < 520.dp)
            }
            else -> Box(Modifier.fillMaxSize()) {
                CrossBackdrop(front, Modifier.fillMaxWidth().height(height * 0.46f))
                Column(Modifier.fillMaxSize().padding(top = top, bottom = bottom)) {
                    Row(Modifier.fillMaxWidth().besideCornerOrb().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.End) {
                        SkinClock(MaterialTheme.typography.titleMedium, Color.White)
                    }
                    Box(Modifier.height((height * 0.10f).coerceAtMost(90.dp)))
                    cross(Modifier.weight(1f), width)
                    CrossButtons(front, Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
                }
            }
        }
    }
}

/** The row at the crossing: the first one that is more than half in sight. */
private fun LazyListState.inFront(): Int {
    val first = layoutInfo.visibleItemsInfo.firstOrNull() ?: return firstVisibleItemIndex
    return firstVisibleItemIndex + if (firstVisibleItemScrollOffset > first.size / 2) 1 else 0
}

private fun SkinTileGroup.icon(): ImageVector = when {
    key == "resume" -> Icons.Rounded.History
    key == "upcoming" -> Icons.Rounded.Event
    else -> when (tiles.first().meta?.type) {
        null -> Icons.Rounded.Folder
        "movie" -> Icons.Rounded.Movie
        "series" -> Icons.Rounded.Tv
        else -> Icons.Rounded.Apps
    }
}

/** The arm that lies: an icon for each shelf, moving with the pages so that the current one is always at [anchor]. */
@Composable
private fun ShelfStrip(groups: List<SkinTileGroup>, pager: MovingPages, anchor: Dp, onChoose: (Int) -> Unit) {
    val live = LocalSkinLive.current
    Box(Modifier.fillMaxWidth().height(CrossStrip).selectableGroup()) {
        val current = pager.currentPage
        for (index in (current - 2).coerceAtLeast(0)..(current + 9).coerceAtMost(groups.lastIndex)) {
            val group = groups[index]
            val on = index == current
            Column(
                Modifier.offset {
                    val from = index - (pager.currentPage + pager.currentPageOffsetFraction)
                    // Room on both sides of the current one, for its name.
                    IntOffset((anchor.toPx() + (from + from.coerceIn(-0.5f, 0.5f) * 0.5f - 0.5f) * CrossCell.toPx()).roundToInt(), 0)
                }.width(CrossCell).fillMaxHeight().selectable(on, role = Role.Tab) { onChoose(index) },
                Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                Icon(
                    group.icon(),
                    null,
                    Modifier.size(52.dp).graphicsLayer {
                        val near = 1f - abs(index - (pager.currentPage + pager.currentPageOffsetFraction)).coerceAtMost(1f)
                        scaleX = 0.66f + 0.34f * near
                        scaleY = scaleX
                        alpha = 0.62f + 0.38f * near
                    }.drawBehind {
                        if (on && size.minDimension > 0f) drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.34f + 0.12f * live.wave(3.2f)), Color.Transparent)), size.width * 0.9f)
                    },
                    Color.White,
                )
                Text(
                    group.title.replace(" - ", " "),
                    color = if (on) Color.White else Color(0xFFD5DEEE),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Normal),
                    textAlign = TextAlign.Center,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The arm that hangs: titles below each other, the first one large. A tap opens any of them. */
@Composable
private fun HangingTitles(group: SkinTileGroup, list: LazyListState, state: SkinHomeState, anchor: Dp) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val front by remember(list) { derivedStateOf { list.inFront() } }
    LazyColumn(
        Modifier.fillMaxSize(),
        list,
        // The last one can come up to the crossing too.
        PaddingValues(bottom = (maxHeight - CrossRow).coerceAtLeast(0.dp)),
        flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start),
    ) {
        itemsIndexed(group.tiles, key = { _, tile -> tile.key }) { index, tile ->
            val near by animateFloatAsState(if (index == front) 1f else 0f, spring(0.8f, 500f), label = "cross")
            Row(
                Modifier.fillMaxWidth().height(CrossRow).posterCardClickable(tile.open, tile.menu, zoomImageUrl = null, zoomCornerRadius = 0.dp).padding(start = anchor - 50.dp, end = 16.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(112.dp, 66.dp).graphicsLayer {
                        val size = 0.74f + 0.26f * near
                        scaleX = size
                        scaleY = size
                        alpha = 0.72f + 0.28f * near
                        transformOrigin = TransformOrigin.Center
                    },
                ) { TileFace(remember(tile) { tile.wide() }, state, Modifier.fillMaxSize(), 6.dp, named = false) }
                Column(Modifier.weight(1f)) {
                    Text(tile.title, color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (index == front) FontWeight.Bold else FontWeight.Normal), maxLines = if (index == front) 1 else 2, overflow = TextOverflow.Ellipsis)
                    if (index == front) tile.detail?.let { Text(it, color = Color(0xFFD5DEEE), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

/** The art of the title at the crossing, melting into the wave. */
@Composable
private fun CrossBackdrop(tile: SkinTile, modifier: Modifier, whole: Boolean = false) {
    val live = LocalSkinLive.current
    Crossfade(
        tile,
        modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            drawRect(if (whole) Brush.verticalGradient(0f to Color.Black, 0.7f to Color.Black, 1f to Color.Transparent) else Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.60f), 0.30f to Color.Black.copy(alpha = 0.40f), 0.44f to Color.Black.copy(alpha = 0.20f), 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        },
        tween(500),
        label = "backdrop",
    ) { shown -> if (!shown.opensAll) TileBackdrop(shown, Modifier.fillMaxSize().drifts(live)) }
}

@Composable
private fun CrossButtons(tile: SkinTile, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        tile.open?.let { SkinButton(tile.openLabel(), it, Modifier.weight(1f, fill = false).width(220.dp), fill = Color.White, ink = Color(0xFF0B1430)) }
        tile.meta?.let { SkinSaveButton(it, fill = Color(0x66000000)) }
    }
}

/** What is at the crossing, in full, on the half that the cross leaves free. */
@Composable
private fun CrossPreview(tile: SkinTile, modifier: Modifier, across: Boolean = false) {
    val live = LocalSkinLive.current
    val art: @Composable (Modifier) -> Unit = { size ->
        Crossfade(tile, size.clip(RoundedCornerShape(LocalSkin.current.skin.cardCorner)), tween(350), label = "preview") { TileBackdrop(it, Modifier.fillMaxSize().drifts(live)) }
    }
    if (across) {
        Row(modifier, Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
            art(Modifier.weight(1.1f).aspectRatio(16f / 9f))
            CrossWords(tile, Modifier.weight(1f), 3)
        }
    } else {
        Column(modifier, Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
            Row(Modifier.fillMaxWidth(), Arrangement.End) { SkinClock(MaterialTheme.typography.titleLarge, Color.White) }
            art(Modifier.fillMaxWidth().aspectRatio(16f / 10f))
            CrossWords(tile, Modifier.fillMaxWidth(), 5)
        }
    }
}

@Composable
private fun CrossWords(tile: SkinTile, modifier: Modifier, lines: Int) {
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Text(tile.title, color = Color.White, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
        tile.detail?.let { Text(it, color = Color(0xFFD5DEEE), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        tile.about?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = lines, overflow = TextOverflow.Ellipsis) }
        CrossButtons(tile, Modifier.padding(top = 6.dp))
    }
}
