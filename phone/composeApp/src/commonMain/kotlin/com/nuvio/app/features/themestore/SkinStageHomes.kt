package com.nuvio.app.features.themestore

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.posterCardClickable
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_resume
import nuvio.composeapp.generated.resources.fold_hero_more
import nuvio.composeapp.generated.resources.home_view_all
import nuvio.composeapp.generated.resources.home_view_details
import org.jetbrains.compose.resources.stringResource

/** The names of the shelves as words in a row; the chosen one is bright. */
@Composable
internal fun WordTabs(groups: List<SkinTileGroup>, chosen: Int, margin: Dp, line: Boolean, onChoose: (Int) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(chosen) {
        if (list.layoutInfo.visibleItemsInfo.none { it.index == chosen && it.offset >= 0 }) list.animateScrollToItem(chosen)
    }
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), list, PaddingValues(horizontal = margin - 10.dp)) {
        itemsIndexed(groups, key = { _, group -> group.key }) { index, group ->
            val on = index == chosen
            Box(
                Modifier.heightIn(min = 48.dp).selectable(on, role = Role.Tab) { onChoose(index) }.padding(horizontal = 10.dp).drawBehind {
                    if (on && line) drawRect(Color.White, Offset(size.width / 2 - 14.dp.toPx(), size.height - 8.dp.toPx()), Size(28.dp.toPx(), 3.dp.toPx()))
                },
                Alignment.Center,
            ) {
                Text(
                    group.title.replace(" - ", " "),
                    color = if (on) Color.White else Color(0xFFD2D2D8),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Normal),
                    maxLines = 1,
                )
            }
        }
    }
}

/** The big picture of a tile, or its [poster]; nothing for the one that opens the rest of a catalog. */
@Composable
internal fun TileBackdrop(tile: SkinTile, modifier: Modifier, poster: Boolean = false) {
    if (tile.opensAll) {
        Box(modifier, Alignment.Center) { Icon(Icons.Rounded.Apps, null, Modifier.size(72.dp), Color.White.copy(alpha = 0.4f)) }
    } else {
        SkinArt(
            if (poster) tile.art ?: tile.wideArt else tile.wideArt ?: tile.art,
            tile.title,
            modifier.then(if (tile.blurred) Modifier.blur(24.dp) else Modifier),
            if (poster) tile.fallbackArt else tile.art ?: tile.fallbackArt,
            BiasAlignment(0.1f, if (poster) -1f else -0.3f),
            describe = false,
        )
    }
}

/** What [tile] opens, in words. */
@Composable
internal fun SkinTile.openLabel() = stringResource(
    when {
        opensAll -> Res.string.home_view_all
        meta == null && progress != null -> Res.string.action_resume
        else -> Res.string.home_view_details
    },
)

// Spotlight

/** One title fills the screen. The rest wait as small squares above it, and a swipe or a tap brings the next one in. */
@Composable
internal fun SpotlightHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val palette = LocalSkin.current.palette ?: return
    val groups = rememberTileGroups(state)
    if (groups.isEmpty()) return
    var chosenGroup by rememberSaveable { mutableIntStateOf(0) }
    val index = chosenGroup.coerceIn(0, groups.lastIndex)
    val group = groups[index]
    val pager = key(group.key) { rememberPagerState { group.tiles.size } }
    val scope = rememberCoroutineScope()
    SideEffect { scroll.toTop = { if (pager.currentPage == 0) chosenGroup = 0 else pager.animateScrollToPage(0) } }
    val current = group.tiles[pager.currentPage.coerceAtMost(group.tiles.lastIndex)]
    val choose: (Int) -> Unit = { page -> scope.launch { pager.animateScrollToPage(page) } }
    val live = LocalSkinLive.current
    val art: @Composable (Boolean) -> Unit = { shaded ->
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            // On a tall page the picture keeps to the top, or little of it would be left.
            group.tiles.getOrNull(page)?.let { BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) { TileBackdrop(it, Modifier.fillMaxWidth().height(minOf(maxHeight, maxWidth * 1.45f)).drifts(live)) } }
        }
        Box(Modifier.fillMaxSize().liveMotes(live, Color.White))
        val base = palette.background
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to base.copy(alpha = if (shaded) 0.82f else 0.4f), 0.30f to base.copy(alpha = if (shaded) 0.34f else 0f),
                    0.42f to base.copy(alpha = 0.08f), 0.66f to base.copy(alpha = 0.92f), 0.69f to base, 1f to base,
                ),
            ),
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.card, palette.background)))) {
        val width = maxWidth
        val height = maxHeight
        val top = skinTopInset() + 6.dp
        val bottom = skinBottomInset() - 8.dp
        val margin = if (width < 600.dp) 20.dp else 32.dp
        when (posture) {
            SkinPosture.Flat -> {
                art(true)
                Column(Modifier.fillMaxSize().padding(top = top, bottom = bottom)) {
                    WordTabs(groups, index, margin, line = false) { chosenGroup = it }
                    SpotlightRow(group, pager, state, margin, if (width < 600.dp) 60.dp else 74.dp, choose)
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.padding(horizontal = margin), Arrangement.spacedBy(margin + 12.dp), Alignment.Bottom) {
                        SpotlightWords(current, Modifier.weight(1f), tall = height > 560.dp)
                        if (width >= 600.dp && height > 560.dp) {
                            Box(Modifier.weight(1f)) { groups.getOrNull(index + 1)?.let { next -> UpNext(next, state) { chosenGroup = index + 1 } } }
                        }
                    }
                }
            }
            SkinPosture.Book -> SkinPanes(
                posture,
                width / 2,
                lead = {
                    Box(Modifier.fillMaxSize()) {
                        art(false)
                        SpotlightWords(current, Modifier.align(Alignment.BottomStart).padding(start = 24.dp, end = 24.dp, bottom = bottom), tall = true)
                    }
                },
                rest = {
                    Column(Modifier.fillMaxSize().skinPage(palette.background).padding(top = top)) {
                        WordTabs(groups, index, 20.dp, line = false) { chosenGroup = it }
                        ChooserGrid(group, pager.currentPage, state, 3, bottom, square = true, Modifier.weight(1f), choose)
                    }
                },
            )
            SkinPosture.Tabletop -> SkinPanes(
                posture,
                width / 2,
                lead = { Box(Modifier.fillMaxSize()) { art(false) } },
                rest = {
                    Column(Modifier.fillMaxSize().skinPage(palette.background).padding(top = 8.dp, bottom = bottom)) {
                        WordTabs(groups, index, margin, line = false) { chosenGroup = it }
                        SpotlightRow(group, pager, state, margin, 60.dp, choose)
                        SpotlightWords(current, Modifier.padding(horizontal = margin, vertical = 8.dp), tall = false)
                    }
                },
            )
        }
    }
}

/** The next shelf as a stack of cards, for the half of a wide page that the words leave free. Its heading brings the whole shelf. */
@Composable
private fun UpNext(group: SkinTileGroup, state: SkinHomeState, onAll: () -> Unit) {
    val tiles = group.tiles.filter { !it.opensAll }.take(3)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SkinHeading(group.title, size = 18, action = stringResource(Res.string.home_view_all), onClick = onAll)
        tiles.forEach { tile ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xB3222630)).posterCardClickable(tile.open, tile.menu, zoomImageUrl = null, zoomCornerRadius = 14.dp).padding(8.dp),
                Arrangement.spacedBy(14.dp),
                Alignment.CenterVertically,
            ) {
                Box(Modifier.width(112.dp).aspectRatio(16f / 9f)) { TileFace(tile.wide(), state, Modifier.fillMaxSize(), 8.dp) }
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(tile.title, color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    tile.detail?.let { Text(it, color = Color(0xFFDCE3EE), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

/** The small squares; the chosen one is larger and has a bright edge. A second tap on it opens it. */
@Composable
private fun SpotlightRow(group: SkinTileGroup, pager: PagerState, state: SkinHomeState, margin: Dp, side: Dp, onChoose: (Int) -> Unit) {
    val large = side * 1.4f
    val list = rememberLazyListState()
    val current = pager.currentPage
    LaunchedEffect(current, group.key) { list.animateScrollToItem((current - 1).coerceAtLeast(0)) }
    LazyRow(
        Modifier.fillMaxWidth().height(large + 10.dp).selectableGroup(),
        list,
        PaddingValues(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(group.tiles, key = { _, tile -> tile.key }) { index, tile ->
            val on = index == current
            val size by animateDpAsState(if (on) large else side, spring(0.8f, 500f), label = "spotlight")
            Chooser(tile, on, state, Modifier.size(size), 12.dp) { onChoose(index) }
        }
    }
}

/** A picture that chooses its title, and opens it once it is chosen. */
@Composable
private fun Chooser(tile: SkinTile, on: Boolean, state: SkinHomeState, modifier: Modifier, corner: Dp, onChoose: () -> Unit) {
    val shape = RoundedCornerShape(corner)
    val choosing = SkinTile(
        tile.key, tile.title, tile.detail, tile.about, tile.art, tile.fallbackArt, tile.wideArt, tile.blurred, tile.progress, tile.opensAll, tile.meta,
        open = { if (on) tile.open?.invoke() else onChoose() }, menu = tile.menu,
    )
    Box(modifier.border(if (on) 2.5.dp else 0.dp, if (on) Color.White else Color.Transparent, shape).padding(if (on) 5.dp else 0.dp)) {
        TileFace(choosing, state, Modifier.fillMaxSize(), if (on) corner - 4.dp else corner)
    }
}

@Composable
private fun SpotlightWords(tile: SkinTile, modifier: Modifier, tall: Boolean) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            tile.title,
            color = Color.White,
            style = MaterialTheme.typography.displaySmall.copy(fontSize = if (tall) 34.sp else 26.sp, lineHeight = if (tall) 38.sp else 30.sp, fontWeight = FontWeight.Bold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        tile.detail?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (tall) tile.about?.let { Text(it, color = Color(0xFFDCE3EE), style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        tile.progress?.let { SkinProgress(it, Modifier.fillMaxWidth().clip(CircleShape)) }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            tile.open?.let { SkinButton(tile.openLabel(), it, Modifier.weight(1f, fill = false).widthIn(min = 190.dp), fill = Color.White, ink = Color(0xFF0A0A0C)) }
            tile.meta?.let { SkinSaveButton(it, fill = Color(0xCC30353F)) }
            tile.menu?.let { MenuButton(tile, it, Color(0xCC30353F)) }
        }
    }
}

@Composable
private fun MenuButton(tile: SkinTile, open: () -> Unit, fill: Color) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(fill).clickable(role = Role.Button, onClick = open), Alignment.Center) {
        Icon(Icons.Rounded.MoreVert, stringResource(Res.string.fold_hero_more, tile.title), tint = Color.White)
    }
}

/** All titles of a shelf as pictures to choose from, for the half of the screen that the big picture leaves. */
@Composable
private fun ChooserGrid(group: SkinTileGroup, current: Int, state: SkinHomeState, columns: Int, bottom: Dp, square: Boolean, modifier: Modifier, onChoose: (Int) -> Unit) {
    LazyVerticalGrid(
        GridCells.Fixed(columns),
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(group.tiles, key = { _, tile -> tile.key }) { index, tile ->
            Chooser(tile, index == current, state, Modifier.fillMaxWidth().aspectRatio(if (square) 1f else 2f / 3f), 12.dp) { onChoose(index) }
        }
    }
}

// Swipe

/** One title to a page: swipe up for the next, with everything to do with it at the thumb. */
@Composable
internal fun SwipeHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val groups = rememberTileGroups(state)
    if (groups.isEmpty()) return
    var chosenGroup by rememberSaveable { mutableIntStateOf(0) }
    val index = chosenGroup.coerceIn(0, groups.lastIndex)
    val group = groups[index]
    val pager = key(group.key) { rememberPagerState { group.tiles.size } }
    val scope = rememberCoroutineScope()
    SideEffect { scroll.toTop = { if (pager.currentPage == 0) chosenGroup = 0 else pager.animateScrollToPage(0) } }
    val pages: @Composable (Dp, Dp, Dp) -> Unit = { top, bottom, tabs ->
        VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            group.tiles.getOrNull(page)?.let { SwipePage(it, top, bottom, tabs) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(MaterialTheme.colorScheme.background)) {
        val width = maxWidth
        val top = skinTopInset()
        val bottom = skinBottomInset()
        val tabs: @Composable (Dp) -> Unit = { margin -> WordTabs(groups, index, margin, line = true) { chosenGroup = it } }
        val choose: (Int) -> Unit = { page -> scope.launch { pager.scrollToPage(page) } }
        if (posture == SkinPosture.Flat && width < 600.dp) {
            pages(top, bottom - 12.dp, top + 48.dp)
            Box(Modifier.fillMaxWidth().padding(top = top)) { tabs(16.dp) }
        } else {
            val list: @Composable (Modifier, Int, Dp) -> Unit = { modifier, columns, start ->
                Column(modifier.padding(top = start)) {
                    tabs(18.dp)
                    ChooserGrid(group, pager.currentPage, state, columns, bottom, square = false, Modifier.weight(1f), choose)
                }
            }
            when (posture) {
                SkinPosture.Tabletop -> SkinPanes(posture, width / 2, { pages(top, 12.dp, 0.dp) }, { list(Modifier.fillMaxSize(), 6, 0.dp) })
                SkinPosture.Book -> SkinPanes(posture, width / 2, { pages(top, bottom, 0.dp) }, { list(Modifier.fillMaxSize(), 3, top + 4.dp) })
                SkinPosture.Flat -> Row {
                    Box(Modifier.weight(1f).fillMaxHeight().padding(12.dp).clip(RoundedCornerShape(LocalSkin.current.skin.cardCorner))) { pages(0.dp, 14.dp, 0.dp) }
                    list(Modifier.weight(1f).fillMaxHeight(), if (width >= 1000.dp) 4 else 3, top + 4.dp)
                }
            }
        }
    }
}

@Composable
private fun SwipePage(tile: SkinTile, top: Dp, bottom: Dp, tabs: Dp) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(
        Modifier.fillMaxSize().background(colors.surface).posterCardClickable(tile.open, tile.menu, zoomImageUrl = null, zoomCornerRadius = 0.dp),
    ) {
        val width = maxWidth
        val height = maxHeight
        val tall = height > 520.dp
        // A tall page shows the poster as large as fits above the words.
        val picture = if (tall && height > width) minOf(width * 1.95f, height - bottom - 176.dp) else height
        // The tabs at the top keep their contrast over a white poster.
        val shade = if (tabs > 0.dp) (tabs / picture).coerceIn(0f, 0.4f) else 0f
        Box(Modifier.fillMaxWidth().height(picture)) {
            TileBackdrop(tile, Modifier.fillMaxSize(), poster = picture < height)
            Box(
                Modifier.fillMaxSize().background(
                    if (picture < height) Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.62f), shade to Color.Black.copy(alpha = 0.62f), shade + 0.2f to Color.Transparent, 0.86f to Color.Transparent, 1f to colors.surface)
                    else Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.62f), shade to Color.Black.copy(alpha = 0.62f), shade + 0.15f to Color.Transparent, 0.6f to Color.Transparent, 0.8f to Color.Black.copy(alpha = 0.72f), 1f to Color.Black.copy(alpha = 0.92f)),
                ),
            )
        }
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.dp, end = 10.dp, bottom = bottom, top = top),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tile.title, color = Color.White, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                tile.detail?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                tile.about?.let { Text(it, color = Color(0xFFE6E6EA), style = MaterialTheme.typography.bodyMedium, maxLines = if (tall) 2 else 1, overflow = TextOverflow.Ellipsis) }
                tile.open?.let { SkinButton(tile.openLabel(), it, Modifier.fillMaxWidth().padding(top = 4.dp), Icons.Rounded.PlayArrow.takeIf { !tile.opensAll }) }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tall && !tile.opensAll && width > height) {
                    Box(
                        Modifier.size(52.dp).border(2.dp, Color.White, CircleShape).padding(2.dp).clip(CircleShape)
                            .clickable(enabled = tile.open != null, role = Role.Button) { tile.open?.invoke() }.semantics { contentDescription = tile.title },
                    ) { SkinArt(tile.art, tile.title, Modifier.fillMaxSize(), tile.fallbackArt, BiasAlignment(0f, -0.5f), describe = false) }
                }
                tile.meta?.let { SkinSaveButton(it, fill = Color(0x99202024), shape = CircleShape) }
                tile.menu?.let { MenuButton(tile, it, Color(0x99202024)) }
            }
        }
        tile.progress?.let { SkinProgress(it, Modifier.align(Alignment.BottomStart).fillMaxWidth()) }
    }
}
