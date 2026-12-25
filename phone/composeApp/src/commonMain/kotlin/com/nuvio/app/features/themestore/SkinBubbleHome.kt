package com.nuvio.app.features.themestore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.foldable.glass.FoldPageArt
import kotlinx.coroutines.launch

/** How many bubbles lie in each row of a page, and how large they are. On a wide page neighbours are staggered instead of rows. */
private class BubbleGrid(val across: Int, val side: Dp, val rowHeight: Dp, val wide: Boolean) {
    fun inRow(row: Int): Int = if (wide || row % 2 == 1) across else across - 1
    fun on(rows: Int): Int = (0 until rows).sumOf(::inRow)
}

/** A screen of bubbles: those of [group] from [from] on. The first screen has the live card above them. */
private class BubblePage(val group: SkinTileGroup, val groupIndex: Int, val from: Int, val rows: Int, val first: Boolean)

/**
 * Bubbles on moving water. Every title is a round button that floats, wobbles when touched and leans with the device; the
 * water takes the colours of the title in front. Pages turn up and down, and a tab brings each shelf at once.
 */
@Composable
internal fun BubbleHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val palette = LocalSkin.current.palette ?: return
    val live = LocalSkinLive.current
    val groups = rememberTileGroups(state)
    if (groups.isEmpty()) return
    val cards = remember(state, groups) {
        (state.resume.map { resumed -> groups.first().tiles.first { it.key == com.nuvio.app.features.watchprogress.continueWatchingItemKey(resumed) } } + state.heroes.map(state::tile))
            .ifEmpty { groups.first().tiles.filter { !it.opensAll } }.distinctBy { it.title }.take(8)
    }
    val card = rememberPagerState { cards.size }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd)))) {
        val width = maxWidth
        val height = maxHeight
        val top = skinTopInset()
        val bottom = skinBottomInset() - 16.dp
        val split = posture != SkinPosture.Flat && cards.isNotEmpty()
        val bubbles: @Composable (Dp, Dp, Dp, Dp) -> Unit = { room, tall, start, end ->
            val wide = room >= 600.dp
            val margin = if (wide) 28.dp else 18.dp
            val grid = remember(room) {
                val across = ((room - margin * 2) / if (wide) 116.dp else 88.dp).toInt().coerceIn(3, 10).let { if (wide) it / 2 * 2 else it }
                val side = minOf((room - margin * 2) / across - 12.dp, if (wide) 96.dp else 84.dp)
                BubbleGrid(across, side, side + 47.dp, wide)
            }
            val free = tall - start - end - 52.dp - 10.dp - if (wide) grid.rowHeight * 0.28f else 0.dp
            val cardHeight = if (split || cards.isEmpty()) 0.dp else minOf(if (wide) 300.dp else 232.dp, free - grid.rowHeight).coerceAtLeast(0.dp).let { if (it < 130.dp) 0.dp else it }
            val rows = (free / grid.rowHeight).toInt().coerceAtLeast(1)
            val firstRows = ((free - cardHeight - if (cardHeight > 0.dp) 10.dp else 0.dp) / grid.rowHeight).toInt().coerceAtLeast(1)
            val pages = remember(groups, grid, rows, firstRows) {
                buildList {
                    groups.forEachIndexed { index, group ->
                        var from = 0
                        while (from < group.tiles.size) {
                            val here = if (isEmpty()) firstRows else rows
                            add(BubblePage(group, index, from, here, first = isEmpty()))
                            from += grid.on(here)
                        }
                    }
                }
            }
            val pager = rememberPagerState { pages.size }
            SideEffect { scroll.toTop = { pager.animateScrollToPage(0) } }
            val page = pages[pager.currentPage.coerceAtMost(pages.lastIndex)]
            val front = if (page.first) cards.getOrNull(card.currentPage) else page.group.tiles.getOrNull(page.from)
            FoldPageArt { front?.let { it.wideArt ?: it.art } }
            Column(Modifier.fillMaxSize().padding(top = start)) {
                Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        WordTabs(groups, page.groupIndex, margin, line = true) { chosen ->
                            scope.launch { pager.animateScrollToPage(pages.indexOfFirst { it.groupIndex == chosen }.coerceAtLeast(0)) }
                        }
                    }
                    SkinClock(MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), Color.White, Modifier.padding(start = 10.dp, end = margin))
                }
                Box(Modifier.weight(1f)) {
                    VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { index ->
                        val shown = pages.getOrNull(index) ?: return@VerticalPager
                        Column(Modifier.fillMaxSize().padding(top = if (shown.first && cardHeight > 0.dp) 0.dp else 10.dp, bottom = end), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (shown.first && cardHeight > 0.dp) {
                                LiveCards(cards, card, Modifier.fillMaxWidth().height(cardHeight), margin)
                                Spacer(Modifier.height(20.dp))
                            }
                            BubbleRows(shown, grid, state, live)
                        }
                    }
                    PageBeads(pager, Modifier.align(Alignment.CenterStart).padding(start = 5.dp, bottom = end))
                }
            }
        }
        if (split) {
            val book = posture == SkinPosture.Book
            SkinPanes(
                posture,
                width / 2,
                lead = { LiveCards(cards, card, Modifier.fillMaxSize().padding(top = top + 8.dp, bottom = if (book) bottom else 14.dp), 18.dp) },
                rest = { if (book) bubbles(width / 2, height, top, bottom) else bubbles(width, height / 2, 0.dp, bottom) },
            )
        } else {
            bubbles(width, height, top, bottom)
        }
    }
}

@Composable
private fun BubbleRows(page: BubblePage, grid: BubbleGrid, state: SkinHomeState, live: SkinLive) {
    var from = page.from
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        repeat(page.rows) { row ->
            val count = grid.inRow(row)
            val first = from
            Row(Modifier.height(grid.rowHeight), horizontalArrangement = Arrangement.spacedBy(if (grid.wide) 18.dp else 12.dp)) {
                repeat(count) { column ->
                    val at = first + column
                    val tile = page.group.tiles.getOrNull(at)
                    val lower = if (grid.wide && column % 2 == 1) grid.rowHeight * 0.28f else 0.dp
                    // A row that is not full keeps its places, so bubbles never change size or jump.
                    if (tile == null) Spacer(Modifier.width(grid.side)) else TitleBubble(tile, state, grid.side, at, live, Modifier.offset(y = lower))
                }
            }
            from += count
        }
    }
}

/** A title as a round, glossy button with its name below. A ring shows how much of it is watched. */
@Composable
private fun TitleBubble(tile: SkinTile, state: SkinHomeState, side: Dp, index: Int, live: SkinLive, modifier: Modifier) {
    val face = remember(tile) {
        SkinTile(tile.key, tile.title, tile.detail, tile.about, tile.wideArt ?: tile.art, tile.art ?: tile.fallbackArt, tile.wideArt, tile.blurred, null, tile.opensAll, tile.meta, tile.open, tile.menu)
    }
    val ring = MaterialTheme.colorScheme.primary
    Column(modifier.width(side), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
        Box(
            Modifier.size(side).floats(live, index, depth = 0.55f + (index * 7 % 5) * 0.16f).jelly()
                .drawBehind { drawCircle(Color.Black.copy(alpha = 0.22f), size.width / 2, center + Offset(0f, 4.dp.toPx())) }.glossy(live),
        ) {
            if (tile.opensAll) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0x66FFFFFF)).posterCardClickable(tile.open, null, zoomImageUrl = null, zoomCornerRadius = side / 2).semantics { contentDescription = tile.title }, Alignment.Center) {
                    Icon(Icons.Rounded.Apps, null, Modifier.size(side * 0.42f), Color.White)
                }
            } else {
                TileFace(face, state, Modifier.fillMaxSize(), side / 2)
            }
            tile.progress?.let { done ->
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        val line = 4.dp.toPx()
                        val area = Size(size.width - line, size.height - line)
                        drawArc(Color.Black.copy(alpha = 0.5f), 0f, 360f, false, Offset(line / 2, line / 2), area, style = Stroke(line))
                        drawArc(ring, -90f, 360f * done, false, Offset(line / 2, line / 2), area, style = Stroke(line, cap = StrokeCap.Round))
                    },
                )
            }
        }
        Text(
            tile.title,
            Modifier.requiredWidth(side + 8.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, shadow = LabelShadow),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val LabelShadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 5f)

/** The gloss of a glass ball over its content; it slides a little as the device is tilted. */
internal fun Modifier.glossy(live: SkinLive): Modifier = drawWithContent {
    drawContent()
    val lean = Offset(-live.tiltX, live.tiltY) * (size.width * 0.07f)
    drawOval(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.50f), Color.White.copy(alpha = 0.03f)), 0f, size.height * 0.5f),
        Offset(size.width * 0.16f, size.height * 0.045f) + lean,
        Size(size.width * 0.68f, size.height * 0.42f),
    )
    drawCircle(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.70f), Color.White.copy(alpha = 0.10f))), size.width / 2 - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
}

/** What to carry on with, then what is new: one card to a title, with a large bubble that starts it. */
@Composable
private fun LiveCards(cards: List<SkinTile>, pager: PagerState, modifier: Modifier, margin: Dp) {
    HorizontalPager(pager, modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = margin), pageSpacing = 12.dp) { page ->
        cards.getOrNull(page)?.let { LiveCard(it, Modifier.fillMaxSize()) }
    }
}

/** A card whose upper corner is turned over. */
private val PeeledCard = GenericShape { size, direction ->
    val fold = size.minDimension.coerceAtMost(900f) * 0.17f
    val round = CornerRadius(fold * 0.8f)
    addPath(
        Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, round, round, round, round))
        }.let { card ->
            val corner = Path().apply {
                val x = if (direction == LayoutDirection.Ltr) size.width else 0f
                val inwards = if (direction == LayoutDirection.Ltr) -fold else fold
                moveTo(x, 0f)
                lineTo(x + inwards, 0f)
                lineTo(x, fold)
                close()
            }
            Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, card, corner)
        },
    )
}

@Composable
private fun LiveCard(tile: SkinTile, modifier: Modifier) {
    val live = LocalSkinLive.current
    val open = tile.open
    BoxWithConstraints(
        modifier.clip(PeeledCard).background(MaterialTheme.colorScheme.surface).drawWithContent {
            drawContent()
            // The turned corner.
            val fold = size.minDimension.coerceAtMost(900f) * 0.17f
            val x = if (layoutDirection == LayoutDirection.Ltr) size.width else 0f
            val inwards = if (layoutDirection == LayoutDirection.Ltr) -fold else fold
            val corner = Path().apply {
                moveTo(x + inwards, 0f)
                quadraticTo(x + inwards * 0.92f, fold * 0.92f, x, fold)
                lineTo(x + inwards, 0f)
                close()
            }
            drawPath(corner, Brush.linearGradient(listOf(Color.White, Color(0xFFB9C6DA)), Offset(x, 0f), Offset(x + inwards, fold)))
        }.clickable(enabled = open != null, role = Role.Button) { open?.invoke() },
    ) {
        val tall = maxHeight > 330.dp
        val start = if (tall) 92.dp else 76.dp
        TileBackdrop(tile, Modifier.fillMaxSize().alive(live))
        Box(Modifier.fillMaxSize().skinScrim(Color.Black.copy(alpha = 0.82f), 0.25f))
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 18.dp, end = 16.dp, bottom = 16.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Text(tile.title, color = Color.White, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                tile.detail?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color(0xFFE3EAF5), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (tall) tile.about?.let { Text(it, color = Color(0xFFE3EAF5), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                tile.progress?.let { SkinProgress(it, Modifier.padding(top = 4.dp).fillMaxWidth().clip(CircleShape)) }
            }
            tile.meta?.let { Box(Modifier.floats(live, 3, 2.dp, 0.3f)) { SkinSaveButton(it, fill = Color(0x8830405C), shape = CircleShape) } }
            if (open != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier.size(start).floats(live, 1, 3.dp, 0.6f).jelly()
                            .drawBehind { drawCircle(Color.White.copy(alpha = 0.16f + 0.10f * live.wave(2.6f)), size.width * (0.55f + 0.04f * live.wave(2.6f))) }
                            .glossy(live).clip(CircleShape).background(MaterialTheme.colorScheme.primary).border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                            .clickable(role = Role.Button, onClick = open),
                        Alignment.Center,
                    ) { Icon(Icons.Rounded.PlayArrow, tile.openLabel(), Modifier.size(start * 0.54f), MaterialTheme.colorScheme.onPrimary) }
                }
            }
        }
    }
}

/** Which page this is, as beads down the edge. */
@Composable
private fun PageBeads(pager: PagerState, modifier: Modifier) {
    val count = pager.pageCount
    if (count !in 2..16) return
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        repeat(count) { page ->
            val on = page == pager.currentPage
            Box(Modifier.size(7.dp).background(Color.White.copy(alpha = if (on) 1f else 0.38f), CircleShape))
        }
    }
}
