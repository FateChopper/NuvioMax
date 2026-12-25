package com.nuvio.app.features.themestore

import com.nuvio.app.foldable.glass.foldHeaderBackground
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.components.shouldBlurContinueWatchingArtwork
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.continueWatchingItemKey
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_page_continue_watching
import nuvio.composeapp.generated.resources.fold_hero_more
import nuvio.composeapp.generated.resources.home_view_all
import org.jetbrains.compose.resources.stringResource

/**
 * Started titles as circles on top, then one large preview after another under tabs that stay in reach. On a wide page the
 * started titles are a list at the side, beside a stage and rows of previews.
 */
@Composable
internal fun ChannelsHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val groups = rememberTileGroups(state)
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(MaterialTheme.colorScheme.background)) {
        val width = maxWidth
        val top = skinTopInset()
        when {
            posture == SkinPosture.Book -> SkinPanes(
                posture,
                width / 2,
                lead = {
                    Column(Modifier.fillMaxSize().padding(top = top + 12.dp), Arrangement.spacedBy(12.dp)) {
                        if (state.heroes.isNotEmpty()) Stage(state, wide = false, Modifier.padding(horizontal = 16.dp))
                        ChannelList(state, Modifier.weight(1f), top = 0.dp)
                    }
                },
                rest = { ChannelRows(state, groups, scroll, width / 2, columns = 1, stage = false, top = top + 4.dp) },
            )
            posture == SkinPosture.Tabletop -> SkinPanes(
                posture,
                width / 2,
                lead = { Box(Modifier.fillMaxSize().padding(top = top + 8.dp, bottom = 8.dp, start = 16.dp, end = 16.dp), Alignment.Center) { if (state.heroes.isNotEmpty()) Stage(state, wide = true) } },
                rest = { ChannelRows(state, groups, scroll, width, columns = 3, stage = false, top = 8.dp, circles = true) },
            )
            width >= 600.dp -> Row {
                val side = if (state.resume.isEmpty()) 0.dp else if (width >= 1000.dp) 270.dp else 232.dp
                if (side > 0.dp) ChannelList(state, Modifier.width(side).fillMaxHeight().background(MaterialTheme.colorScheme.surface), top + 12.dp)
                Box(Modifier.weight(1f)) {
                    ChannelRows(state, groups, scroll, width - side, columns = ((width - side) / 230.dp).toInt().coerceIn(2, 5), stage = state.heroes.isNotEmpty(), top = top + 12.dp)
                }
            }
            else -> ChannelFeed(state, groups, scroll)
        }
    }
}

/** The page of a phone: circles, tabs and one preview below the other. */
@Composable
private fun ChannelFeed(state: SkinHomeState, groups: List<SkinTileGroup>, scroll: SkinHomeScroll) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // What to resume is in the circles already.
    val tabs = remember(groups) { groups.filter { it.key != "resume" }.sortedBy { it.key == "upcoming" }.ifEmpty { groups } }
    var chosen by rememberSaveable { mutableStateOf("") }
    val group = tabs.firstOrNull { it.key == chosen } ?: tabs.firstOrNull() ?: return
    val list = scroll.list
    val hasCircles = state.resume.isNotEmpty()
    Column {
        // The status bar keeps its own ground while the page scrolls under it.
        Spacer(Modifier.fillMaxWidth().padding(top = skinTopInset()))
        LazyColumn(Modifier.weight(1f), list, PaddingValues(bottom = skinBottomInset())) {
            if (hasCircles) item("circles", "circles") { Circles(state, 16.dp, Modifier.padding(top = 10.dp, bottom = 4.dp)) }
            stickyHeader("tabs", "tabs") {
                ShelfTabs(tabs, group, Modifier.foldHeaderBackground(colors.background)) {
                    chosen = it.key
                    val head = if (hasCircles) 1 else 0
                    scope.launch { if (list.firstVisibleItemIndex >= head) list.scrollToItem(head) }
                }
            }
            items(group.tiles, key = { "${group.key}_${it.key}" }, contentType = { "preview" }) { tile ->
                PreviewCard(tile, state, Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 6.dp))
            }
        }
    }
}

@Composable
private fun ShelfTabs(tabs: List<SkinTileGroup>, chosen: SkinTileGroup, modifier: Modifier, onChoose: (SkinTileGroup) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    LazyRow(modifier.fillMaxWidth().selectableGroup(), list, PaddingValues(horizontal = 6.dp)) {
        itemsIndexed(tabs, key = { _, tab -> tab.key }) { _, tab ->
            val on = tab === chosen
            Box(
                Modifier.heightIn(min = 48.dp).selectable(on, role = Role.Tab) { onChoose(tab) }.padding(horizontal = 10.dp).drawBehind {
                    if (on) drawRect(colors.primary, Offset(0f, size.height - 4.dp.toPx()), Size(size.width, 4.dp.toPx()))
                },
                Alignment.Center,
            ) {
                Text(
                    tab.title.replace(" - ", " "),
                    color = if (on) colors.secondary else colors.onBackground,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
        }
    }
}

/** Started titles in a row; the ring around each shows how far it is, and a tap goes on. */
@Composable
private fun Circles(state: SkinHomeState, margin: Dp, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    LazyRow(modifier, contentPadding = PaddingValues(horizontal = margin - 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(state.resume, key = { continueWatchingItemKey(it) + it.videoId }) { item ->
            Column(
                Modifier.width(80.dp).clip(RoundedCornerShape(12.dp))
                    .combinedClickable(enabled = state.onResume != null, role = Role.Button, onLongClick = state.onResumeMenu?.let { { it(item) } }) { state.onResume?.invoke(item) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Avatar(item, state, 66.dp)
                Text(item.title, Modifier.padding(horizontal = 4.dp), color = colors.onBackground, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Avatar(item: ContinueWatchingItem, state: SkinHomeState, size: Dp) {
    val colors = MaterialTheme.colorScheme
    val progress = item.skinProgress()
    val art = item.skinArt(wide = false)
    Box(
        Modifier.size(size).drawBehind {
            val line = 3.dp.toPx()
            val room = Size(this.size.width - line, this.size.height - line)
            val at = Offset(line / 2, line / 2)
            drawArc(if (progress == null) colors.primary else colors.outline, 0f, 360f, false, at, room, style = Stroke(line))
            if (progress != null) drawArc(colors.primary, -90f, 360f * progress, false, at, room, style = Stroke(line, cap = StrokeCap.Round))
        }.padding(6.dp).clip(CircleShape),
    ) {
        val blurred = item.shouldBlurContinueWatchingArtwork(state.blurUnwatched, true, art)
        SkinArt(art, item.title, Modifier.fillMaxSize().then(if (blurred) Modifier.blur(12.dp) else Modifier), alignment = BiasAlignment(0f, -0.4f), describe = false)
    }
}

/** The side of a wide page: every started title with what is left of it. */
@Composable
private fun ChannelList(state: SkinHomeState, modifier: Modifier, top: Dp) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(modifier, contentPadding = PaddingValues(top = top, bottom = skinBottomInset())) {
        if (state.resume.isNotEmpty()) item("title") {
            Text(
                stringResource(Res.string.compose_settings_page_continue_watching),
                Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { heading() },
                color = colors.onSurface,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        items(state.resume, key = { continueWatchingItemKey(it) + it.videoId }) { item ->
            Row(
                Modifier.fillMaxWidth()
                    .combinedClickable(enabled = state.onResume != null, role = Role.Button, onLongClick = state.onResumeMenu?.let { { it(item) } }) { state.onResume?.invoke(item) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(item, state, 46.dp)
                Column(Modifier.weight(1f)) {
                    Text(item.title, color = colors.onSurface, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.skinDetail(), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The big title of a wide page, with its words beside it. */
@Composable
private fun Stage(state: SkinHomeState, wide: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val pager = rememberPagerState { state.heroes.size }
    val current = state.heroes[pager.currentPage.coerceAtMost(state.heroes.lastIndex)]
    val picture: @Composable (Modifier) -> Unit = { frame ->
        Box(frame.clip(RoundedCornerShape(10.dp)).background(colors.surfaceVariant)) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                val item = state.heroes[page]
                SkinArt(item.banner ?: item.landscapePoster, item.name, Modifier.fillMaxSize().combinedClickable(enabled = state.onTitle != null) { state.onTitle?.invoke(item) }.alive(LocalSkinLive.current), item.poster, BiasAlignment(0f, -0.3f))
            }
        }
    }
    val words: @Composable (Modifier) -> Unit = { frame ->
        Column(frame, Arrangement.spacedBy(8.dp)) {
            Text(current.name, color = colors.onSurface, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Tags(current.genres.take(2) + listOfNotNull(current.releaseInfo))
            if (wide) current.description?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkinDetailsButton(current, state, Modifier.weight(1f, fill = false), Icons.Rounded.PlayArrow)
                SkinSaveButton(current, fill = colors.surfaceVariant, ink = colors.onSurface)
            }
            SkinDots(pager)
        }
    }
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(colors.surface).padding(12.dp)) {
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                picture(Modifier.weight(1.5f).aspectRatio(16f / 9f))
                words(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                picture(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                words(Modifier.fillMaxWidth())
            }
        }
    }
}

/** Every row of Home as a line of previews that slides sideways. */
@Composable
private fun ChannelRows(state: SkinHomeState, groups: List<SkinTileGroup>, scroll: SkinHomeScroll, width: Dp, columns: Int, stage: Boolean, top: Dp, circles: Boolean = false) {
    val margin = 16.dp
    val gap = 12.dp
    // The next preview peeks in, so that a row is seen to go on.
    val card = (width - margin * 2 - gap * columns - 24.dp) / columns
    val viewAll = stringResource(Res.string.home_view_all)
    LazyColumn(Modifier.fillMaxSize(), scroll.list, PaddingValues(top = top, bottom = skinBottomInset()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (circles && state.resume.isNotEmpty()) item("circles", "circles") { Circles(state, margin) }
        if (stage) item("stage", "stage") { Stage(state, wide = true, Modifier.padding(horizontal = margin)) }
        rows(groups.filter { it.key != "resume" }.sortedBy { it.key == "upcoming" }) { group ->
            val opensAll = group.tiles.lastOrNull { it.opensAll }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SkinHeading(group.title, Modifier.padding(horizontal = margin), action = viewAll, onClick = opensAll?.open)
                LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    items(group.tiles.filter { !it.opensAll }, key = { it.key }, contentType = { "preview" }) { PreviewCard(it, state, Modifier.width(card), kinds = 1) }
                }
            }
        }
    }
}

private fun LazyListScope.rows(groups: List<SkinTileGroup>, row: @Composable (SkinTileGroup) -> Unit) = items(groups, key = { it.key }, contentType = { "row" }) { row(it) }

/** A wide picture with the poster, title, kinds and menu under it. */
@Composable
private fun PreviewCard(tile: SkinTile, state: SkinHomeState, modifier: Modifier, kinds: Int = 2) {
    val colors = MaterialTheme.colorScheme
    if (tile.opensAll) {
        SkinButton(tile.title, { tile.open?.invoke() }, modifier.fillMaxWidth(), fill = colors.surfaceVariant, ink = colors.onSurface)
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TileFace(remember(tile) { tile.wide() }, state, Modifier.fillMaxWidth().aspectRatio(16f / 9f), LocalSkin.current.skin.posterCorner)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkinArt(tile.art, tile.title, Modifier.size(34.dp, 46.dp).clip(RoundedCornerShape(5.dp)), tile.fallbackArt, describe = false)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(tile.title, color = colors.onBackground, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = tile.meta
                if (meta != null) Tags(meta.genres.take(kinds) + listOfNotNull(meta.releaseInfo))
                else tile.detail?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            tile.menu?.let { more ->
                Box(Modifier.size(48.dp).clip(CircleShape).combinedClickable(role = Role.Button) { more() }, Alignment.TopEnd) {
                    Icon(Icons.Rounded.MoreVert, stringResource(Res.string.fold_hero_more, tile.title), Modifier.padding(top = 2.dp).size(24.dp), colors.onSurfaceVariant)
                }
            }
        }
    }
}

/** The same tile with its wide picture in front. */
internal fun SkinTile.wide() = SkinTile(
    key, title, detail, about, wideArt ?: art, art ?: fallbackArt, wideArt, blurred, progress, opensAll, meta, open, menu,
)

@Composable
internal fun Tags(tags: List<String>) {
    val colors = MaterialTheme.colorScheme
    if (tags.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tags.forEach { tag ->
            Text(
                tag,
                Modifier.background(colors.surfaceVariant, CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
