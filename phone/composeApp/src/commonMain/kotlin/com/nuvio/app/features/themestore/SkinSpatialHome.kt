package com.nuvio.app.features.themestore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.foldable.glass.FoldPageArt
import kotlin.math.abs
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_view_all
import org.jetbrains.compose.resources.stringResource

private val WindowShape = RoundedCornerShape(34.dp)
private val PaneFill = Brush.verticalGradient(listOf(Color(0x3DFFFFFF), Color(0x1FFFFFFF)))
private val PaneEdge = Brush.verticalGradient(listOf(Color(0xA6FFFFFF), Color(0x1FFFFFFF), Color(0x47FFFFFF)))

/** Milky glass with a bright upper edge, for whatever stands in the open. */
internal fun Modifier.openGlass(shape: Shape): Modifier = clip(shape).background(PaneFill).border(1.dp, PaneEdge, shape)

/** Windows that stand in a landscape: a large one that turns with the tilt, its controls on a small one in front of it, and shelves that curve around you. */
@Composable
internal fun SpatialHome(state: SkinHomeState, posture: SkinPosture, list: LazyListState) {
    val palette = LocalSkin.current.palette ?: return
    val titles = resumeTitles()
    val groups = rememberTileGroups(state)
    val viewAll = stringResource(Res.string.home_view_all)
    val pager = rememberHeroPager(state)
    FoldPageArt { state.heroes.getOrNull(pager.currentPage)?.let { it.heroArt().first ?: it.poster } }
    Box(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd)))) {
        SkinFeed(
            state,
            posture,
            list,
            gap = 22.dp,
            heroHeight = { width, height -> if (width < 600.dp) minOf(height * 0.66f, width * 1.42f) else minOf(height * 0.66f, width * 0.66f) },
            hero = if (state.heroes.isEmpty()) null else { room ->
                Box(room.modifier.padding(top = skinTopInset() + 10.dp, bottom = if (room.pane && posture == SkinPosture.Book) skinBottomInset() else 0.dp)) {
                    HorizontalPager(pager, Modifier.fillMaxSize(), key = { state.heroes[it].stableKey() }, contentPadding = PaddingValues(horizontal = if (room.wide) 28.dp else 18.dp), pageSpacing = 14.dp) { page ->
                        SpatialWindow(state.heroes[page], state, room, { page - pager.currentPage - pager.currentPageOffsetFraction })
                    }
                }
            },
        ) { width ->
            val margin = skinMargin(width) + 4.dp
            skinResume(state, margin, if (width < 600.dp) 236.dp else 268.dp, titles) { SkinHeading(it, Modifier.padding(horizontal = margin)) }
            items(groups.filter { it.key != "resume" && it.key != "upcoming" }, key = { it.key }, contentType = { "around" }) { group ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val rest = group.tiles.lastOrNull()?.takeIf { it.opensAll }
                    SkinHeading(group.title, Modifier.padding(horizontal = margin), action = viewAll.takeIf { rest != null }, onClick = rest?.open)
                    AroundYou(group.tiles, state, margin, if (width < 600.dp) 122.dp else 142.dp)
                }
            }
        }
    }
}

/** The large window. Half of its controls hang over its lower edge, nearer than the picture. */
@Composable
private fun SpatialWindow(item: MetaPreview, state: SkinHomeState, room: HeroRoom, from: () -> Float) {
    val live = LocalSkinLive.current
    val (art, backup) = item.heroArt()
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            // The windows beside it stand at an angle, and all of them turn a little with the tilt.
            val side = from().coerceIn(-1f, 1f)
            cameraDistance = 14f * density
            rotationY = -side * 26f + live.tiltX * 5f
            rotationX = live.tiltY * 4f
            val near = 1f - 0.08f * abs(side)
            scaleX = near
            scaleY = near
        },
    ) {
        Box(Modifier.fillMaxSize().padding(bottom = 32.dp).shadow(22.dp, WindowShape).openGlass(WindowShape).padding(7.dp).clip(RoundedCornerShape(27.dp)).then(state.heroClick(item))) {
            SkinArt(art, item.name, Modifier.fillMaxSize().alive(live), backup, BiasTop)
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().skinScrim(Color(0xE6000000), 0f).padding(start = 20.dp, end = 20.dp, top = 90.dp, bottom = 42.dp), Arrangement.spacedBy(6.dp)) {
                SkinTitleArt(item, MaterialTheme.typography.displayLarge.copy(fontSize = if (room.wide) 42.sp else 32.sp, lineHeight = if (room.wide) 46.sp else 36.sp, fontWeight = FontWeight.Bold), height = 72.dp)
                item.factLine()?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (room.height > 420.dp) item.description?.let { Text(it, Modifier.widthIn(max = 560.dp), color = Color(0xFFE8ECF2), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).graphicsLayer {
                // Closer to you than the window behind it.
                translationX = live.tiltX * 10.dp.toPx()
                translationY = -live.tiltY * 8.dp.toPx()
            }.shadow(18.dp, CircleShape).background(OrnamentGround, CircleShape).border(1.dp, PaneEdge, CircleShape).padding(8.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            SkinDetailsButton(item, state, icon = Icons.Rounded.PlayArrow)
            SkinSaveButton(item, fill = Color(0x38FFFFFF), shape = CircleShape)
        }
    }
}

private val BiasTop = androidx.compose.ui.BiasAlignment(0f, -0.4f)
internal val OrnamentGround = Color(0xF0404A5C)

/** A shelf that stands around you: what is at the sides turns to face the middle and comes nearer. */
@Composable
private fun AroundYou(tiles: List<SkinTile>, state: SkinHomeState, margin: Dp, side: Dp) {
    val row = rememberLazyListState()
    val live = LocalSkinLive.current
    val corner = LocalSkin.current.skin.posterCorner
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = margin, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(tiles, key = { _, tile -> tile.key }) { index, tile ->
                Box(
                    Modifier.width(side).graphicsLayer {
                        val page = row.layoutInfo
                        val seen = page.visibleItemsInfo.firstOrNull { it.index == index }
                        val middle = (page.viewportStartOffset + page.viewportEndOffset) / 2f
                        val half = (page.viewportEndOffset - page.viewportStartOffset) / 2f
                        val away = if (seen == null || half <= 0f) 0f else ((seen.offset + seen.size / 2f - middle) / half).coerceIn(-1.3f, 1.3f)
                        cameraDistance = 12f * density
                        rotationY = -away * 24f + live.tiltX * 4f
                        val near = 0.95f + 0.07f * away * away
                        scaleX = near
                        scaleY = near
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                    }.jelly(),
                ) {
                    TileFace(tile, state, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(corner)).lit(live, index).border(1.dp, PaneEdge, RoundedCornerShape(corner)).semantics { contentDescription = tile.title }, corner)
                }
            }
        }
    }
}

/** A soft light that lies on the glass and slides over it as the device is tilted. */
private fun Modifier.lit(live: SkinLive, index: Int): Modifier = drawWithContent {
    drawContent()
    val at = Offset(size.width * (0.3f - 0.5f * live.tiltX + 0.08f * live.wave(9f, index * 1.3f)), 0f)
    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.26f), Color.Transparent), at, size.width * 0.9f))
}
