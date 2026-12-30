package com.nuvio.app.features.themestore

import androidx.compose.foundation.layout.heightIn
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.profiles.besideCornerOrb
import com.nuvio.app.features.profiles.cornerOrbRow
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.foldable.glass.FoldPageArt
import com.nuvio.app.foldable.home.HomePreviewFront
import com.nuvio.app.foldable.motion.FoldMotion
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.fold_hero_more
import nuvio.composeapp.generated.resources.home_view_all
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

// Marquee

/** Titles side by side as tall strips; the one that is tapped opens up and the others make room. */
@Composable
internal fun StripsHome(state: SkinHomeState, posture: SkinPosture, list: LazyListState) {
    val palette = LocalSkin.current.palette ?: return
    val titles = resumeTitles()
    val viewAll = stringResource(Res.string.home_view_all)
    Box(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd)))) {
        SkinFeed(
            state,
            posture,
            list,
            gap = 18.dp,
            heroHeight = { width, height -> if (width >= 600.dp) minOf(height * 0.66f, 600.dp) else height * 0.70f },
            hero = if (state.heroes.isEmpty()) null else { room ->
                Strips(state, room.modifier.padding(start = 10.dp, end = 10.dp, top = skinTopInset() + 8.dp, bottom = if (room.pane) 14.dp else 0.dp), if (room.wide) 6 else 4)
            },
        ) { width ->
            val margin = skinMargin(width)
            val narrow = width < 600.dp
            skinResume(state, margin, if (narrow) 230.dp else 270.dp, titles) { SkinHeading(it, Modifier.padding(horizontal = margin), 23) }
            state.shelves.forEachIndexed { index, shelf ->
                item(shelf.key, "shelf") {
                    Column {
                        SkinHeading(shelf.title, Modifier.padding(horizontal = margin), 23, viewAll, state.openAll(shelf))
                        SkinShelfRow(shelf, state, rememberSkinPosters(if (index == 0) (if (narrow) 164.dp else 180.dp) else if (narrow) 118.dp else 134.dp), margin)
                    }
                }
            }
        }
    }
}

@Composable
private fun Strips(state: SkinHomeState, modifier: Modifier, count: Int) = BoxWithConstraints(modifier) {
    val strips = remember(state, count) { state.heroes.distinctBy { it.stableKey() }.take(count) }
    var open by rememberSaveable { mutableIntStateOf(0) }
    val chosen = open.coerceAtMost(strips.lastIndex)
    val front by rememberUpdatedState(strips.getOrNull(chosen))
    HomePreviewFront { front }
    FoldPageArt { front?.let { it.heroArt().first ?: it.poster } }
    val gap = 6.dp
    val closed = 48.dp
    val opened = maxWidth - (closed + gap) * strips.lastIndex
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(gap)) {
        strips.forEachIndexed { index, item ->
            // How far this strip is open.
            val part by animateFloatAsState(if (index == chosen) 1f else 0f, FoldMotion.travel(), label = "skin_strip")
            Strip(item, state, { part }, opened, Modifier.width(closed + (opened - closed) * part)) { open = index }
        }
    }
}

@Composable
private fun Strip(item: MetaPreview, state: SkinHomeState, part: () -> Float, opened: Dp, modifier: Modifier, choose: () -> Unit) {
    val palette = LocalSkin.current.palette ?: return
    val shape = RoundedCornerShape(22.dp)
    val (art, backup) = item.heroArt()
    val isOpen = part() > 0.5f
    Box(
        modifier.fillMaxHeight().clip(shape).then(
            if (isOpen) state.heroClick(item).border(1.5.dp, Brush.linearGradient(listOf(palette.accent, palette.accentAlt)), shape)
            else Modifier.clickable(role = Role.Button, onClick = choose).semantics { contentDescription = item.name },
        ),
        Alignment.Center,
    ) {
        // Always as large as the open strip, so that the picture stands still while its frame moves.
        SkinArt(art, item.name, Modifier.fillMaxHeight().requiredWidth(opened).alive(LocalSkinLive.current), backup, BiasAlignment(0f, -0.4f), describe = isOpen, preview = item)
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - part() }.background(palette.background.copy(alpha = 0.42f)))
        Text(
            item.name,
            Modifier.requiredWidth(260.dp).graphicsLayer {
                rotationZ = -90f
                alpha = 1f - (part() * 3f).coerceAtMost(1f)
            }.clearAndSetSemantics {},
            color = Color.White,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (isOpen) Column(
            Modifier.align(Alignment.BottomCenter).requiredWidth(opened).graphicsLayer { alpha = (part() * 2f - 1f).coerceIn(0f, 1f) }
                .skinScrim(palette.background, 0f).padding(start = 18.dp, end = 18.dp, top = 90.dp, bottom = 18.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            SkinTitleArt(item, MaterialTheme.typography.displayLarge.copy(fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold), height = 80.dp)
            item.factLine()?.let { Text(it, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            SkinDetailsButton(item, state)
        }
        // In the corner: an open strip of a phone is too narrow for two buttons side by side.
        if (isOpen) SkinSaveButton(item, Modifier.align(Alignment.TopEnd).padding(10.dp).graphicsLayer { alpha = (part() * 2f - 1f).coerceIn(0f, 1f) }, fill = Color.Black.copy(alpha = 0.5f))
    }
}

// Greenroom

/** A deck of large cards: the top one slides off and the next is already under it. */
@Composable
internal fun DeckHome(everything: SkinHomeState, posture: SkinPosture, list: LazyListState) {
    val (state, filters) = rememberKindFilter(everything)
    val palette = LocalSkin.current.palette ?: return
    val titles = resumeTitles()
    val viewAll = stringResource(Res.string.home_view_all)
    val pager = rememberHeroPager(state)
    Box(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd)))) {
        SkinFeed(
            state,
            posture,
            list,
            gap = 18.dp,
            heroHeight = { width, height -> if (width >= 600.dp) minOf(height * 0.60f, 540.dp) else minOf(height * 0.66f, width * 1.42f) },
            hero = if (state.heroes.isEmpty()) null else { room ->
                val margin = skinMargin(room.width)
                Column(room.modifier.padding(top = skinTopInset() + 6.dp, bottom = if (room.pane) 20.dp else 0.dp), Arrangement.spacedBy(6.dp)) {
                    // The orb stands above the cards, whose edges lie one behind the other.
                    Box(Modifier.heightIn(min = cornerOrbRow())) { filters(Modifier.besideCornerOrb().padding(horizontal = margin)) }
                    HorizontalPager(
                        pager.here(),
                        Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(start = margin, end = margin + 34.dp),
                        beyondViewportPageCount = 2,
                        key = { state.heroes[it].stableKey() },
                    ) { page ->
                        val item = state.heroes[page]
                        DeckCard(
                            item,
                            state,
                            // The cards underneath are only a promise: a screen reader finds the one on top.
                            Modifier.zIndex(-page.toFloat()).then(if (page == pager.currentPage) Modifier else Modifier.clearAndSetSemantics {}).graphicsLayer {
                                val under = (page - pager.currentPage) - pager.currentPageOffsetFraction
                                if (under > 0f) {
                                    // Held back below the card on top, each a little smaller and further out.
                                    val depth = under.coerceAtMost(3f)
                                    transformOrigin = TransformOrigin(1f, 0.5f)
                                    translationX = -under * size.width + depth * 15.dp.toPx()
                                    val scale = 1f - 0.07f * depth
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = (3f - under).coerceIn(0f, 1f)
                                } else {
                                    rotationZ = under * 7f
                                }
                            },
                        )
                    }
                }
            },
        ) { width ->
            val margin = skinMargin(width)
            val narrow = width < 600.dp
            if (state.heroes.isEmpty()) item("filters", "filters") { filters(Modifier.besideCornerOrb().padding(horizontal = margin)) }
            skinResume(state, margin, if (narrow) 250.dp else 290.dp, titles) { SkinHeading(it, Modifier.padding(horizontal = margin), 21) }
            state.shelves.forEachIndexed { index, shelf ->
                item(shelf.key, "shelf") {
                    Column {
                        SkinHeading(shelf.title, Modifier.padding(horizontal = margin), 21, viewAll, state.openAll(shelf))
                        SkinShelfRow(shelf, state, rememberSkinPosters(if (index % 3 == 0) (if (narrow) 150.dp else 164.dp) else if (narrow) 114.dp else 130.dp, landscape = index % 3 == 0), margin)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckCard(item: MetaPreview, state: SkinHomeState, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    val shape = RoundedCornerShape(24.dp)
    val (art, backup) = item.heroArt()
    Box(modifier.fillMaxSize().clip(shape).background(palette.surface).border(1.dp, palette.accent.copy(alpha = 0.45f), shape).then(state.heroClick(item))) {
        SkinArt(art, item.name, Modifier.fillMaxSize().alive(LocalSkinLive.current), backup, BiasAlignment(0f, -0.4f), preview = item)
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().skinScrim(palette.background, 0f).padding(start = 18.dp, end = 18.dp, top = 90.dp, bottom = 18.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            SkinTitleArt(item, MaterialTheme.typography.displayLarge.copy(fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold), height = 80.dp)
            item.factLine()?.let { Text(it, color = palette.accent, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            item.description?.let { Text(it, Modifier.widthIn(max = 460.dp), Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkinDetailsButton(item, state, icon = Icons.Rounded.PlayArrow)
                SkinSaveButton(item, fill = Color.White.copy(alpha = 0.22f))
            }
        }
    }
}

// Uploads

/** An endless feed of large previews, with a row of tall ones and the user's shelves between them. */
@Composable
internal fun FeedHome(everything: SkinHomeState, posture: SkinPosture, list: LazyListState) {
    val (state, filters) = rememberKindFilter(everything, onPage = true)
    val palette = LocalSkin.current.palette ?: return
    val titles = resumeTitles()
    val viewAll = stringResource(Res.string.home_view_all)
    // On a bent screen the first ones have the other half to themselves.
    val lead = remember(state, posture) { if (posture == SkinPosture.Flat) emptyList() else state.heroes.distinctBy { it.stableKey() }.take(if (posture == SkinPosture.Book) 3 else 1) }
    val previews = remember(state, lead) { state.heroes.distinctBy { it.stableKey() }.drop(lead.size) }
    Box(Modifier.fillMaxSize().skinPage(palette.background)) {
        SkinFeed(
            state,
            posture,
            list,
            gap = 16.dp,
            heroHeight = { _, height -> height },
            hero = if (lead.isEmpty()) null else { room ->
                LazyColumn(
                    room.modifier,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = skinTopInset() + 10.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { items(lead, key = { it.stableKey() }) { FeedCard(it, state, 14.dp, Modifier.widthIn(max = 620.dp)) } }
            },
        ) { width ->
            val narrow = width < 600.dp
            val margin = if (narrow) 12.dp else 24.dp
            val columns = if (narrow) 1 else if (width < 1000.dp) 2 else 3
            val rows = previews.chunked(columns)
            fun preview(index: Int) = rows.getOrNull(index)?.let { row ->
                item("preview_$index", "preview") {
                    // On a phone the pictures go from edge to edge.
                    Row(if (narrow) Modifier else Modifier.padding(horizontal = margin), Arrangement.spacedBy(16.dp)) {
                        row.forEach { FeedCard(it, state, if (narrow) 0.dp else 14.dp, Modifier.weight(1f)) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            item("filters", "filters") { Box(Modifier.heightIn(min = cornerOrbRow() + 4.dp)) { filters(Modifier.besideCornerOrb(44.dp).padding(horizontal = margin)) } }
            preview(0)
            skinResume(state, margin, if (narrow) 210.dp else 240.dp, titles) { SkinHeading(it, Modifier.padding(horizontal = margin)) }
            val tall = state.shelves.firstOrNull { it is SkinTitles }
            state.shelves.forEachIndexed { index, shelf ->
                item(shelf.key, if (shelf === tall) "tall" else "shelf") {
                    Column {
                        SkinHeading(shelf.title, Modifier.padding(horizontal = margin), action = viewAll, onClick = state.openAll(shelf))
                        if (shelf === tall && shelf is SkinTitles) TallRow(shelf, state, margin, if (narrow) 158.dp else 180.dp)
                        else SkinShelfRow(shelf, state, rememberSkinPosters(if (narrow) 112.dp else 128.dp), margin)
                    }
                }
                preview(index + 1)
            }
            for (index in state.shelves.size + 1..rows.lastIndex) preview(index)
        }
    }
}

@Composable
private fun FeedCard(item: MetaPreview, state: SkinHomeState, corner: Dp, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.then(state.heroClick(item)), Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(corner)).background(colors.surfaceVariant)) {
            SkinArt(item.banner ?: item.landscapePoster, item.name, Modifier.fillMaxSize(), item.poster, BiasAlignment(0f, -0.3f))
            item.runtime?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color(0xD9000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
        Row(Modifier.padding(horizontal = if (corner == 0.dp) 12.dp else 0.dp), Arrangement.spacedBy(12.dp)) {
            SkinArt(item.poster, item.name, Modifier.size(40.dp).clip(CircleShape), item.banner, BiasAlignment(0f, -0.4f), describe = false)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(item.name, color = colors.onBackground, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                item.factLine()?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            SkinSaveButton(item, fill = Color.Transparent, ink = colors.onBackground, shape = CircleShape)
            state.onTitleMenu?.let { more ->
                Box(Modifier.size(width = 32.dp, height = 48.dp).sinks().clip(CircleShape).clickable(role = Role.Button) { more(item) }, Alignment.Center) {
                    Icon(Icons.Rounded.MoreVert, stringResource(Res.string.fold_hero_more, item.name), tint = colors.onBackground)
                }
            }
        }
    }
}

/** Tall previews. */
@Composable
private fun TallRow(shelf: SkinTitles, state: SkinHomeState, margin: Dp, width: Dp) {
    val tiles = remember(shelf, state) { shelf.items.map(state::tile).distinctBy { it.key } }
    LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(tiles, key = { it.key }, contentType = { "tall" }) { tile ->
            // A poster has its name on it already.
            TileFace(tile, state, Modifier.width(width).aspectRatio(9f / 15f).semantics { contentDescription = tile.title }, 14.dp)
        }
    }
}
