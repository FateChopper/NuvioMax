package com.nuvio.app.features.themestore

import androidx.compose.foundation.layout.heightIn
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.profiles.LocalCornerOrb
import com.nuvio.app.features.profiles.OrbCorner
import com.nuvio.app.features.profiles.besideCornerOrb
import com.nuvio.app.features.profiles.cornerOrbRow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import com.nuvio.app.core.ui.rememberMovingPages
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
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
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_view_all
import nuvio.composeapp.generated.resources.home_view_details
import nuvio.composeapp.generated.resources.skin_staff_picks
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

/** The big titles of Home, one at a time. */
@Composable
private fun HeroPager(state: SkinHomeState, modifier: Modifier, page: @Composable (MetaPreview) -> Unit) {
    val pager = rememberHeroPager(state)
    // On one line with the orb, which is in the card's corner.
    val dots = if (LocalCornerOrb.current == OrbCorner.TopEnd) Modifier.padding(top = 28.dp, end = 66.dp) else Modifier.padding(12.dp)
    Box(modifier) {
        HorizontalPager(pager.here(), Modifier.fillMaxSize(), pageSpacing = 8.dp) { index -> state.heroes.getOrNull(index)?.let { page(it) } }
        SkinDots(pager, Modifier.align(Alignment.TopEnd).then(dots), on = Color.White, off = Color.White.copy(alpha = 0.45f))
    }
}

// Mosaic

private val MosaicGap = 8.dp

/** A wall of large and small tiles without a gap in it. */
@Composable
internal fun MosaicHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val groups = rememberTileGroups(state)
    val started = groups.firstOrNull { it.key == "resume" }
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(MaterialTheme.colorScheme.background)) {
        val width = maxWidth
        val top = skinTopInset() + 12.dp
        val bottom = skinBottomInset()
        val margin = skinMargin(width) - 4.dp
        val feature: @Composable (Modifier) -> Unit = { modifier -> HeroPager(state, modifier) { FeatureTile(it, state) } }
        val wall: @Composable (Dp, Int, Boolean, Dp) -> Unit = { room, blocks, whole, start ->
            // A block is four small tiles wide, and blocks lie side by side on a wide page, clear of the crease.
            val gutter = if (blocks > 1) margin * 2 else 0.dp
            val block = (room - margin * 2 - gutter * (blocks - 1)) / blocks
            LazyColumn(Modifier.fillMaxSize(), scroll.list, PaddingValues(start = margin, end = margin, top = start, bottom = bottom), verticalArrangement = Arrangement.spacedBy(MosaicGap)) {
                if (whole) {
                    if (blocks > 1 && state.heroes.isNotEmpty()) {
                        item("lead", "lead") {
                            Row(Modifier.height(block / 2 + 0.dp), Arrangement.spacedBy(gutter)) {
                                if (started == null) feature(Modifier.weight(1f).fillMaxHeight())
                                else {
                                    MosaicBlock(started.titles().take(5), state, block, mirrored = false)
                                    feature(Modifier.weight(1f).fillMaxHeight())
                                }
                            }
                        }
                    } else {
                        if (started != null) item("started", "block") { MosaicBlock(started.titles().take(5), state, block, mirrored = false) }
                        if (state.heroes.isNotEmpty()) item("feature", "feature") { feature(Modifier.fillMaxWidth().height(block * 0.72f)) }
                    }
                }
                groups.browse().forEachIndexed { number, group ->
                    item("${group.key}_title", "title") { WallTitle(group) }
                    val rows = group.titles().rows(blocks)
                    items(rows.size, key = { "${group.key}_$it" }, contentType = { "block" }) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(gutter)) {
                            rows[row].forEachIndexed { column, tiles ->
                                val whole = if (rows[row].size == blocks) block else room - margin * 2
                                MosaicBlock(tiles, state, whole, mirrored = (row + column + number) % 2 == 1, height = if (blocks > 1) (block - MosaicGap) / 2 else null)
                            }
                        }
                    }
                }
            }
        }
        if (posture == SkinPosture.Flat || state.heroes.isEmpty()) {
            wall(width, (width / 400.dp).toInt().coerceIn(1, 3), true, top)
        } else {
            SkinPanes(
                posture,
                width / 2,
                lead = {
                    val pane = if (posture == SkinPosture.Book) width / 2 else width
                    if (posture == SkinPosture.Book) {
                        Column(Modifier.fillMaxSize().padding(start = margin, end = margin, top = top, bottom = 16.dp), Arrangement.spacedBy(MosaicGap)) {
                            feature(Modifier.fillMaxWidth().weight(1f))
                            if (started != null) MosaicBlock(started.titles().take(5), state, pane - margin * 2, mirrored = false)
                        }
                    } else feature(Modifier.fillMaxSize().padding(start = margin, end = margin, top = top, bottom = 12.dp))
                },
                rest = { wall(if (posture == SkinPosture.Book) width / 2 else width, if (posture == SkinPosture.Book) 1 else 2, false, if (posture == SkinPosture.Book) top else 8.dp) },
            )
        }
    }
}

/** The tiles of each row, block by block: fives with a pair of wide ones after each, or [across] blocks shared out so that no corner stays empty. */
private fun List<SkinTile>.rows(across: Int): List<List<List<SkinTile>>> = buildList {
    var rest = this@rows
    while (rest.isNotEmpty()) {
        val row = rest.take(if (across > 1) 5 * across else if (this.size % 2 == 0) 5 else 2)
        rest = rest.drop(row.size)
        if (row.size < across) {
            add(listOf(row))
        } else {
            var from = 0
            add(List(across) { index -> (row.size / across + if (index < row.size % across) 1 else 0).let { count -> row.subList(from, from + count).also { from += count } } })
        }
    }
}

@Composable
private fun WallTitle(group: SkinTileGroup) {
    SkinHeading(group.title, Modifier.padding(top = 10.dp), 21, stringResource(Res.string.home_view_all), group.opensAll())
}

/** One to five tiles that fill a rectangle: a large one and what fits beside it. One or two alone are [height] high. */
@Composable
private fun MosaicBlock(tiles: List<SkinTile>, state: SkinHomeState, width: Dp, mirrored: Boolean, height: Dp? = null) {
    val unit = (width - MosaicGap * 3) / 4
    val half = unit * 2 + MosaicGap
    if (tiles.size <= 2) {
        Row(horizontalArrangement = Arrangement.spacedBy(MosaicGap)) {
            tiles.forEach { WallTile(it, state, Modifier.size(if (tiles.size == 1) width else half, height ?: if (tiles.size == 1) half else unit * 1.3f), named = true, wide = true) }
        }
        return
    }
    val large: @Composable () -> Unit = {
        val tile = tiles.first()
        val corner = LocalSkin.current.skin.posterCorner
        LiveTile(tile.key.hashCode().mod(5), Modifier.size(half), if (tile.hasStory) { { TileStory(tile, corner, lines = 5) } } else null) {
            WallTile(tile, state, Modifier.fillMaxSize(), named = true, wide = true)
        }
    }
    val small: @Composable () -> Unit = {
        val rest = tiles.drop(1)
        Column(Modifier.size(half), Arrangement.spacedBy(MosaicGap)) {
            // Two are wide, three are one wide and two square, four are square.
            val rows = when (rest.size) {
                2 -> listOf(rest.take(1), rest.drop(1))
                3 -> listOf(rest.take(1), rest.drop(1))
                else -> listOf(rest.take(2), rest.drop(2))
            }
            rows.forEach { row ->
                Row(Modifier.weight(1f), Arrangement.spacedBy(MosaicGap)) {
                    row.forEach { WallTile(it, state, Modifier.weight(1f).fillMaxHeight(), named = row.size == 1, wide = row.size == 1) }
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(MosaicGap)) {
        if (mirrored) { small(); large() } else { large(); small() }
    }
}

@Composable
private fun WallTile(tile: SkinTile, state: SkinHomeState, modifier: Modifier, named: Boolean, wide: Boolean) {
    Box(modifier) {
        TileFace(if (wide) remember(tile) { tile.wide() } else tile, state, Modifier.fillMaxSize(), LocalSkin.current.skin.posterCorner, named = !named)
        if (named) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().clip(RoundedCornerShape(LocalSkin.current.skin.posterCorner)).skinScrim(Color(0xE6000000), 0f).padding(start = 10.dp, end = 10.dp, top = 22.dp, bottom = 10.dp)) {
                Text(tile.title, color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun FeatureTile(item: MetaPreview, state: SkinHomeState) {
    Box(
        Modifier.fillMaxSize().sinks().clip(RoundedCornerShape(LocalSkin.current.skin.cardCorner)).background(MaterialTheme.colorScheme.surface)
            .clickable(enabled = state.onTitle != null) { state.onTitle?.invoke(item) },
    ) {
        SkinArt(item.banner ?: item.landscapePoster, item.name, Modifier.fillMaxSize().alive(LocalSkinLive.current), item.poster, BiasAlignment(0f, -0.3f), preview = item)
        Box(Modifier.fillMaxSize().skinScrim(Color(0xF0000000), 0.25f))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Text(item.name, color = Color.White, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.factLine()?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkinDetailsButton(item, state)
                SkinSaveButton(item)
            }
        }
    }
}

// Shortcuts

/** Everything started as small shortcuts on top, then square covers and now and then a large card. */
@Composable
internal fun ShortcutsHome(everything: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val (state, filters) = rememberKindFilter(everything)
    val palette = LocalSkin.current.palette ?: return
    val groups = rememberTileGroups(state)
    val quick = remember(groups, state) {
        val started = groups.firstOrNull { it.key == "resume" }?.titles().orEmpty()
        (started + state.heroes.map(state::tile) + groups.browse().flatMap { it.titles() }).distinctBy { it.title }.let { it.take(minOf(8, it.size / 4 * 4).coerceAtLeast(minOf(it.size, 2))) }
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().skinPage(palette.background).drawBehind {
            drawRect(Brush.verticalGradient(listOf(palette.accent.copy(alpha = 0.34f), Color.Transparent), endY = 300.dp.toPx()), size = Size(size.width, 300.dp.toPx()))
        },
    ) {
        val width = maxWidth
        val top = skinTopInset() + 6.dp
        val bottom = skinBottomInset()
        val split = posture != SkinPosture.Flat && state.heroes.isNotEmpty()
        val feed: @Composable (Dp) -> Unit = { room ->
            val margin = 16.dp
            val columns = if (room < 600.dp) 2 else 4
            val cover = if (room < 600.dp) 146.dp else 164.dp
            LazyColumn(
                Modifier.fillMaxSize(),
                scroll.list,
                PaddingValues(top = if (posture == SkinPosture.Tabletop && split) 8.dp else top, bottom = bottom + 64.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item("filters", "filters") { Box(Modifier.heightIn(min = cornerOrbRow())) { filters(Modifier.besideCornerOrb(44.dp).padding(horizontal = margin)) } }
                item("quick", "quick") {
                    Column(Modifier.padding(horizontal = margin), Arrangement.spacedBy(8.dp)) {
                        quick.chunked(columns).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(if (columns == 4) 10.dp else 8.dp)) {
                                row.forEach { Shortcut(it, Modifier.weight(1f)) }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                val cards = state.heroes.chunked(if (room < 600.dp) 1 else 2).let { if (split) it.drop(1) else it }
                groups.browse().forEachIndexed { index, group ->
                    item(group.key, "covers") {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SkinHeading(group.title, Modifier.padding(horizontal = margin), 22, stringResource(Res.string.home_view_all), group.opensAll())
                            LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                items(group.titles(), key = { it.key }, contentType = { "cover" }) { Cover(it, state, cover) }
                            }
                        }
                    }
                    cards.getOrNull(index)?.let { row ->
                        item("card_$index", "card") {
                            Row(Modifier.padding(horizontal = margin), Arrangement.spacedBy(margin * 2)) {
                                row.forEach { MixCard(it, state, Modifier.weight(1f)) }
                                if (room >= 600.dp && row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        if (split) {
            SkinPanes(
                posture,
                width / 2,
                lead = {
                    HeroPager(state, Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = top, bottom = if (posture == SkinPosture.Book) bottom else 12.dp)) { MixPoster(it, state) }
                },
                rest = { feed(if (posture == SkinPosture.Book) width / 2 else width) },
            )
        } else {
            feed(width)
        }
        // The bar of what is playing: there as soon as the shortcuts have scrolled away.
        val away by remember(scroll) { derivedStateOf { scroll.list.firstVisibleItemIndex > 1 } }
        if (posture != SkinPosture.Tabletop) {
            SkinContinueBar(
                state,
                away,
                Modifier.align(if (posture == SkinPosture.Book) Alignment.BottomEnd else Alignment.BottomStart)
                    .padding(start = 8.dp, end = 8.dp, bottom = (bottom - 14.dp).coerceAtLeast(8.dp))
                    .widthIn(max = if (width >= 600.dp) minOf(width / 2 - 24.dp, 420.dp) else width),
            )
        }
    }
}

/** A small picture and a name; what was started shows how far it is. */
@Composable
private fun Shortcut(tile: SkinTile, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.height(56.dp).sinks().clip(RoundedCornerShape(6.dp)).background(colors.surfaceVariant)
            .combinedClickable(enabled = tile.open != null, role = Role.Button, onLongClick = tile.menu) { tile.open?.invoke() },
    ) {
        Row(Modifier.fillMaxSize(), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            SkinArt(tile.wideArt ?: tile.art, tile.title, Modifier.size(56.dp), tile.art ?: tile.fallbackArt, BiasAlignment(0f, -0.45f), describe = false)
            Text(
                tile.title,
                Modifier.weight(1f).padding(end = 8.dp),
                color = colors.onSurface,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        tile.progress?.let { SkinProgress(it, Modifier.align(Alignment.BottomStart).fillMaxWidth()) }
    }
}

@Composable
private fun Cover(tile: SkinTile, state: SkinHomeState, side: Dp) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.width(side), Arrangement.spacedBy(3.dp)) {
        // The name is below, so the cover is the picture without lettering.
        TileFace(remember(tile) { tile.wide() }, state, Modifier.size(side), LocalSkin.current.skin.posterCorner, named = false)
        Text(tile.title, Modifier.padding(top = 5.dp), color = colors.onBackground, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        tile.detail?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** A title with its words beside the picture, a plus and a round button. */
@Composable
private fun MixCard(item: MetaPreview, state: SkinHomeState, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.sinks().clip(RoundedCornerShape(LocalSkin.current.skin.cardCorner)).background(colors.surface).clickable(enabled = state.onTitle != null) { state.onTitle?.invoke(item) },
    ) {
        SkinArt(item.banner ?: item.landscapePoster, item.name, Modifier.size(132.dp, 176.dp), item.poster, BiasAlignment(0f, -0.4f), describe = false)
        Column(Modifier.weight(1f).height(176.dp).padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 10.dp), Arrangement.spacedBy(3.dp)) {
            Text(item.name, color = colors.onSurface, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.factLine()?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            item.description?.let { Text(it, Modifier.padding(top = 2.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                SkinSaveButton(item, fill = colors.surfaceVariant, shape = CircleShape)
                RoundOpen(item, state)
            }
        }
    }
}

@Composable
private fun RoundOpen(item: MetaPreview, state: SkinHomeState) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(Res.string.home_view_details)
    Box(
        Modifier.size(48.dp).sinks().clip(CircleShape).background(colors.primary).clickable(enabled = state.onTitle != null, role = Role.Button) { state.onTitle?.invoke(item) }.semantics { contentDescription = label },
        Alignment.Center,
    ) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(30.dp), colors.onPrimary) }
}

/** The same card grown to a whole pane. */
@Composable
private fun MixPoster(item: MetaPreview, state: SkinHomeState) {
    Box(
        Modifier.fillMaxSize().sinks().clip(RoundedCornerShape(LocalSkin.current.skin.cardCorner)).background(MaterialTheme.colorScheme.surface)
            .clickable(enabled = state.onTitle != null) { state.onTitle?.invoke(item) },
    ) {
        SkinArt(item.banner ?: item.landscapePoster, item.name, Modifier.fillMaxSize().alive(LocalSkinLive.current), item.poster, BiasAlignment(0f, -0.3f), preview = item)
        Box(Modifier.fillMaxSize().skinScrim(MaterialTheme.colorScheme.background, 0.35f))
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp), Arrangement.spacedBy(10.dp), Alignment.Bottom) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Text(item.name, color = Color.White, style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                item.factLine()?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            SkinSaveButton(item, shape = CircleShape)
            RoundOpen(item, state)
        }
    }
}

// Rewind

private val TapeLabel = Color(0xFFF6EFD9)
private val TapeInk = Color(0xFF1B1A17)
private val TapeStripes = listOf(
    listOf(Color(0xFFE4432D), Color(0xFFF2A33A), Color(0xFF3FA39A)),
    listOf(Color(0xFF2D6FB3), Color(0xFF63C1C9), Color(0xFFF2C84B)),
    listOf(Color(0xFF3D8B47), Color(0xFFF2C84B), Color(0xFFE4432D)),
    listOf(Color(0xFF7B3F98), Color(0xFFE0669E), Color(0xFFF2A33A)),
)

/** A video shop: the tape you started on the counter, boxes on shelves and tapes in piles. */
@Composable
internal fun RewindHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val palette = LocalSkin.current.palette ?: return
    val groups = rememberTileGroups(state)
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd)))) {
        val width = maxWidth
        val top = skinTopInset() + 12.dp
        val bottom = skinBottomInset()
        val margin = skinMargin(width)
        val split = posture != SkinPosture.Flat && state.heroes.isNotEmpty()
        val counter: @Composable (Modifier) -> Unit = { modifier -> HeroPager(state, modifier) { CounterDisplay(it, state) } }
        val shop: @Composable (Dp, Dp) -> Unit = { room, start ->
            LazyColumn(Modifier.fillMaxSize(), scroll.list, PaddingValues(top = start, bottom = bottom), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                state.resume.firstOrNull()?.takeIf { !split }?.let { first ->
                    item("tape", "tape") {
                        Row(Modifier.padding(horizontal = margin), Arrangement.spacedBy(margin * 2)) {
                            StartedTape(first, state, Modifier.weight(1f))
                            if (room >= 600.dp) state.resume.getOrNull(1)?.let { StartedTape(it, state, Modifier.weight(1f)) } ?: Spacer(Modifier.weight(1f))
                        }
                    }
                }
                if (!split && state.heroes.isNotEmpty()) item("counter", "counter") { counter(Modifier.padding(horizontal = margin).fillMaxWidth().height(if (room < 600.dp) 252.dp else 330.dp)) }
                // The first tapes lie on the counter already.
                val shelves = groups.filter { it.key == "resume" && it.tiles.size > 1 } + groups.browse()
                shelves.forEachIndexed { index, group ->
                    item(group.key, if (index % 3 == 1) "pile" else "boxes") {
                        Column {
                            SkinHeading(group.title, Modifier.padding(horizontal = margin), 23, stringResource(Res.string.home_view_all), group.opensAll())
                            if (index % 3 == 1) TapePiles(group, room, margin) else BoxShelf(group, state, margin, if (room < 600.dp) 112.dp else 128.dp)
                        }
                    }
                }
            }
        }
        if (split) {
            SkinPanes(
                posture,
                width / 2,
                lead = {
                    Column(Modifier.fillMaxSize().padding(start = margin, end = margin, top = top, bottom = if (posture == SkinPosture.Book) bottom else 12.dp), Arrangement.spacedBy(14.dp)) {
                        counter(Modifier.fillMaxWidth().weight(1f))
                        if (posture == SkinPosture.Book) state.resume.take(2).forEach { StartedTape(it, state, Modifier.fillMaxWidth()) }
                    }
                },
                rest = { shop(if (posture == SkinPosture.Book) width / 2 else width, if (posture == SkinPosture.Book) top else 10.dp) },
            )
        } else {
            shop(width, top)
        }
    }
}

/** A cassette lying flat: stripes, a paper label and [end]. */
@Composable
private fun Cassette(title: String, modifier: Modifier, height: Dp, onClick: (() -> Unit)?, onLongClick: (() -> Unit)?, end: @Composable () -> Unit) {
    val stripes = TapeStripes[(title.hashCode() and Int.MAX_VALUE) % TapeStripes.size]
    Row(
        modifier.height(height).sinks().shadow(3.dp, RoundedCornerShape(5.dp)).clip(RoundedCornerShape(5.dp)).background(Color(0xFF16161A))
            .combinedClickable(enabled = onClick != null, role = Role.Button, onLongClick = onLongClick) { onClick?.invoke() }
            .padding(horizontal = 10.dp, vertical = 5.dp).background(TapeLabel, RoundedCornerShape(2.dp))
            .drawBehind { stripes.forEachIndexed { index, color -> drawRect(color, Offset(index * 7.dp.toPx(), 0f), Size(7.dp.toPx(), size.height)) } }
            .padding(start = 32.dp, end = 10.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), color = TapeInk, style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        end()
    }
}

/** What was watched last, with its reels as full as it is far. A tap goes on. */
@Composable
private fun StartedTape(item: ContinueWatchingItem, state: SkinHomeState, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val seen = item.skinProgress() ?: 0f
    Column(modifier, Arrangement.spacedBy(5.dp)) {
        Cassette(item.title, Modifier.fillMaxWidth(), 66.dp, state.onResume?.let { { it(item) } }, state.onResumeMenu?.let { { it(item) } }) {
            Row(Modifier.background(Color(0xFF16161A), RoundedCornerShape(4.dp)).padding(6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                listOf(1f - seen, seen).forEach { full ->
                    Box(
                        Modifier.size(28.dp).drawBehind {
                            drawCircle(Color(0xFF6B4A35), size.minDimension / 2 * (0.5f + 0.5f * full))
                            drawCircle(Color.White, size.minDimension * 0.16f)
                        },
                    )
                }
            }
            Box(Modifier.size(38.dp).background(colors.primary, CircleShape), Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(26.dp), colors.onPrimary) }
        }
        Text(item.skinDetail(), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A title on show in the shop, under the sign. */
@Composable
private fun CounterDisplay(item: MetaPreview, state: SkinHomeState) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize().sinks().clip(RoundedCornerShape(LocalSkin.current.skin.cardCorner)).background(colors.surface).border(4.dp, colors.primary, RoundedCornerShape(LocalSkin.current.skin.cardCorner))
            .clickable(enabled = state.onTitle != null) { state.onTitle?.invoke(item) },
    ) {
        SkinArt(item.banner ?: item.landscapePoster, item.name, Modifier.fillMaxSize().padding(4.dp), item.poster, BiasAlignment(0f, -0.3f))
        Box(Modifier.fillMaxSize().padding(4.dp).skinScrim(MaterialTheme.colorScheme.background, 0.3f))
        Text(
            stringResource(Res.string.skin_staff_picks),
            Modifier.background(colors.primary, RoundedCornerShape(bottomEnd = 10.dp)).padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 6.dp),
            color = colors.onPrimary,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Text(item.name, color = Color.White, style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.factLine()?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SkinDetailsButton(item, state)
                SkinSaveButton(item, fill = colors.surfaceVariant)
            }
        }
    }
}

/** Boxes standing on a shelf, with a sticker for the rating. */
@Composable
private fun BoxShelf(group: SkinTileGroup, state: SkinHomeState, margin: Dp, width: Dp) {
    val palette = LocalSkin.current.palette ?: return
    Column {
        LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(group.titles(), key = { it.key }, contentType = { "box" }) { tile ->
                Box(Modifier.padding(top = 8.dp)) {
                    Row(Modifier.width(width).aspectRatio(0.62f).shadow(4.dp).background(Color(0xFF101014))) {
                        Spacer(Modifier.width(8.dp))
                        TileFace(tile, state, Modifier.weight(1f).fillMaxHeight(), 0.dp)
                    }
                    if (state.showRatings) tile.meta?.imdbRating?.takeIf { it.isNotBlank() }?.let { rating ->
                        Text(
                            rating,
                            Modifier.align(Alignment.TopEnd).padding(top = 10.dp).rotate(5f).background(palette.accent, RoundedCornerShape(3.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                            color = palette.onAccent,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(12.dp).background(Brush.verticalGradient(listOf(Color(0xFFF4F6FB), Color(0xFFB9C4DE)))))
        Box(Modifier.fillMaxWidth().height(4.dp).background(palette.accent))
    }
}

/** Tapes lying on each other, four to a pile. */
@Composable
private fun TapePiles(group: SkinTileGroup, room: Dp, margin: Dp) {
    val pile = if (room < 600.dp) room - margin * 2 - 28.dp else room / 2 - margin * 1.5f
    LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(margin)) {
        items(group.titles().chunked(4), key = { it.first().key }) { tapes ->
            Column(Modifier.width(pile), Arrangement.spacedBy(5.dp)) {
                tapes.forEach { tile ->
                    Cassette(tile.title, Modifier.fillMaxWidth(), 48.dp, tile.open, tile.menu) {
                        (tile.meta?.releaseInfo ?: tile.detail?.takeIf { tile.meta == null })?.let {
                            Text(it, Modifier.widthIn(max = 120.dp), color = Color(0xFF55503F), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
