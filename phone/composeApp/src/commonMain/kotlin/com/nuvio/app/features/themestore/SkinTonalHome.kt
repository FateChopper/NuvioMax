package com.nuvio.app.features.themestore

import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.heightIn
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.profiles.besideCornerOrb
import com.nuvio.app.features.profiles.cornerOrbRow
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.foldable.glass.FoldPageArt
import com.nuvio.app.foldable.home.HomePreviewFront
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_view_all
import nuvio.composeapp.generated.resources.skin_for_profile
import org.jetbrains.compose.resources.stringResource

/** A round shape with [bumps] soft bumps around the origin, [radius] at their tops. */
internal fun cookie(bumps: Int, radius: Float, depth: Float = if (bumps <= 5) 0.20f else 0.10f): Path = cookie(bumps, Size(radius * 2, radius * 2), depth, Offset.Zero)

private fun cookie(bumps: Int, size: Size, depth: Float, centre: Offset) = Path().apply {
    val steps = bumps * 20
    for (step in 0 until steps) {
        val angle = 2f * PI.toFloat() * step / steps
        val reach = 1f - depth / 2 + depth / 2 * cos(bumps * angle)
        val x = centre.x + size.width / 2 * reach * sin(angle)
        val y = centre.y - size.height / 2 * reach * cos(angle)
        if (step == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private class CookieShape(private val bumps: Int, private val depth: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(cookie(bumps, size, depth, Offset(size.width / 2, size.height / 2)))
}

private val TonalShapes: List<Shape> = listOf(
    CookieShape(9, 0.10f),
    RoundedCornerShape(percent = 30),
    CookieShape(4, 0.20f),
    CircleShape,
    CookieShape(12, 0.08f),
    RoundedCornerShape(topStartPercent = 50, topEndPercent = 50, bottomStartPercent = 16, bottomEndPercent = 16),
)

/** Big type, a carousel that stretches under the finger, what to carry on with on a coloured card, and titles in playful shapes. */
@Composable
internal fun TonalHome(everything: SkinHomeState, posture: SkinPosture, list: LazyListState) {
    val (state, filters) = rememberKindFilter(everything, onPage = true)
    val palette = LocalSkin.current.palette ?: return
    val (next, coming) = resumeTitles()
    val viewAll = stringResource(Res.string.home_view_all)
    Box(Modifier.fillMaxSize().skinPage(palette.background)) {
        SkinFeed(
            state,
            posture,
            list,
            gap = 20.dp,
            heroHeight = { width, height -> if (width >= 600.dp) minOf(height * 0.62f, 560.dp) else minOf(height * 0.66f, width * 1.42f) },
            hero = if (state.heroes.isEmpty()) null else { room ->
                Column(room.modifier.padding(top = skinTopInset() + 4.dp, bottom = if (room.pane) 20.dp else 0.dp), Arrangement.spacedBy(6.dp)) {
                    Greeting(Modifier.heightIn(min = cornerOrbRow()).wrapContentHeight().besideCornerOrb().padding(horizontal = skinMargin(room.width)))
                    filters(Modifier.padding(horizontal = skinMargin(room.width)))
                    Carousel(state, room, Modifier.weight(1f).padding(top = 4.dp))
                }
            },
        ) { width ->
            val margin = skinMargin(width)
            val narrow = width < 600.dp
            if (state.heroes.isEmpty()) item("filters", "filters") { filters(Modifier.besideCornerOrb().padding(horizontal = margin)) }
            state.resume.firstOrNull()?.let { first ->
                item("resume_$next", "resume") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShelfTitle(next, margin, null, null)
                        CarryOn(first, state, Modifier.padding(horizontal = margin))
                    }
                }
                if (state.resume.size > 1) item("resume_rest", "resumeRest") { SkinResumeRow(state.resume.drop(1), state, margin, if (narrow) 190.dp else 230.dp) }
            }
            if (state.upcoming.isNotEmpty()) item("resume_$coming", "resume") {
                Column {
                    ShelfTitle(coming, margin, null, null)
                    SkinResumeRow(state.upcoming, state, margin, if (narrow) 210.dp else 240.dp)
                }
            }
            val shaped = state.shelves.firstOrNull { it is SkinTitles }
            state.shelves.forEach { shelf ->
                item(shelf.key, if (shelf === shaped) "shaped" else "shelf") {
                    Column {
                        ShelfTitle(shelf.title, margin, viewAll, state.openAll(shelf))
                        if (shelf === shaped && shelf is SkinTitles) ShapedRow(shelf, state, margin, if (narrow) 132.dp else 150.dp)
                        else SkinShelfRow(shelf, state, rememberSkinPosters(if (narrow) 122.dp else 138.dp), margin)
                    }
                }
            }
        }
    }
}

@Composable
private fun Greeting(modifier: Modifier) {
    val profiles by ProfileRepository.state.collectAsStateWithLifecycle()
    val name = profiles.activeProfile?.name?.takeIf { it.isNotBlank() } ?: return
    Text(
        stringResource(Res.string.skin_for_profile, name),
        modifier.semantics { heading() },
        color = MaterialTheme.colorScheme.onBackground,
        style = MaterialTheme.typography.displayLarge.copy(fontSize = 38.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A row's name with a round arrow to the rest of it. */
@Composable
private fun ShelfTitle(title: String, margin: Dp, action: String?, open: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = action, onClick = open)).padding(horizontal = margin).height(52.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Text(
            shelfTitle(title, colors.onSurfaceVariant),
            Modifier.weight(1f, fill = false).semantics { heading() },
            color = colors.onBackground,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (open != null) Box(Modifier.padding(start = 12.dp).size(44.dp, 34.dp).background(colors.surfaceVariant, CircleShape), Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(20.dp), colors.onSurface)
        }
    }
}

/** Material's own carousel: one large card, then smaller ones that grow as they are pulled in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Carousel(state: SkinHomeState, room: HeroRoom, modifier: Modifier) {
    val margin = skinMargin(room.width)
    val carousel = rememberCarouselState { state.heroes.size }
    HomePreviewFront { state.heroes.getOrNull(carousel.currentItem) }
    FoldPageArt { state.heroes.getOrNull(carousel.currentItem)?.let { it.heroArt().first ?: it.poster } }
    HorizontalMultiBrowseCarousel(
        carousel,
        preferredItemWidth = if (room.wide) 420.dp else room.width - margin * 2 - 64.dp,
        modifier = modifier.fillMaxWidth(),
        itemSpacing = 8.dp,
        contentPadding = PaddingValues(horizontal = margin),
    ) { index ->
        val item = state.heroes.getOrNull(index) ?: return@HorizontalMultiBrowseCarousel
        val (art, backup) = item.heroArt()
        Box(Modifier.fillMaxSize().maskClip(RoundedCornerShape(32.dp)).then(state.heroClick(item))) {
            SkinArt(art, item.name, Modifier.fillMaxSize().alive(LocalSkinLive.current), backup, BiasAlignment(0f, -0.4f), preview = item)
            // Words and buttons only on the large card: a narrow one has no room for them, and nothing unseen may be tapped.
            val info = carouselItemDrawInfo
            val part = { if (info.maxSize <= 0f) 1f else info.size / info.maxSize }
            val large by remember(info) { derivedStateOf { part() > 0.7f } }
            if (large) Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().graphicsLayer {
                    alpha = ((part() - 0.7f) / 0.3f).coerceIn(0f, 1f)
                }.skinScrim(Color(0xE6000000), 0f).padding(start = 22.dp, end = 22.dp, top = 80.dp, bottom = 20.dp),
                Arrangement.spacedBy(8.dp),
            ) {
                SkinTitleArt(item, MaterialTheme.typography.displayLarge.copy(fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold), height = 72.dp)
                item.factLine()?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkinDetailsButton(item, state)
                    SkinSaveButton(item, fill = MaterialTheme.colorScheme.secondary, ink = MaterialTheme.colorScheme.onSecondary, shape = RoundedCornerShape(16.dp))
                }
            }
        }
    }
}

/** The last title: its art in a slowly turning shape, and a wave as far as it was watched. */
@Composable
private fun CarryOn(item: ContinueWatchingItem, state: SkinHomeState, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val live = rememberSkinLive(LocalSkin.current.skin.live, tilts = false)
    val shape = remember { CookieShape(9, 0.10f) }
    val open = state.onResume?.let { { it(item) } }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(colors.secondary)
            .posterCardClickable(onClick = open, onLongClick = state.onResumeMenu?.let { { it(item) } }, zoomImageUrl = null, zoomCornerRadius = 32.dp)
            .padding(14.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(112.dp).graphicsLayer {
                rotationZ = (live.seconds * 5f) % 360f
                this.shape = shape
                clip = true
            },
        ) {
            // Turned back, so that only the edge goes round.
            SkinResumeArt(item, state, Modifier.fillMaxSize().graphicsLayer { rotationZ = -((live.seconds * 5f) % 360f); scaleX = 1.42f; scaleY = 1.42f }, 0.dp, progress = false)
        }
        Column(Modifier.weight(1f).widthIn(max = 420.dp), Arrangement.spacedBy(4.dp)) {
            Text(item.title, color = colors.onSecondary, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.subtitle.isNotBlank()) Text(item.subtitle, color = colors.onSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.skinProgress()?.let { WavyProgress(it, live, colors.primary, colors.onSecondary.copy(alpha = 0.24f), Modifier.fillMaxWidth().padding(top = 8.dp)) }
        }
        Box(Modifier.size(56.dp).background(colors.primary, RoundedCornerShape(18.dp)), Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(28.dp), colors.onPrimary) }
    }
}

@Composable
private fun WavyProgress(done: Float, live: SkinLive, color: Color, rest: Color, modifier: Modifier) = Canvas(modifier.height(14.dp)) {
    val line = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
    val edge = line.width / 2
    val end = edge + (size.width - line.width) * done
    val high = 3.dp.toPx()
    val length = 24.dp.toPx()
    val wave = Path()
    var x = edge
    while (x <= end) {
        val y = center.y + high * sin((x / length + live.seconds * 0.5f) * 2f * PI.toFloat())
        if (x == edge) wave.moveTo(x, y) else wave.lineTo(x, y)
        x += 2f
    }
    drawPath(wave, color, style = line)
    val from = end + 10.dp.toPx()
    if (from < size.width - edge) drawLine(rest, Offset(from, center.y), Offset(size.width - edge, center.y), line.width, StrokeCap.Round)
}

/** Titles cut out in a different shape each. */
@Composable
private fun ShapedRow(shelf: SkinTitles, state: SkinHomeState, margin: Dp, side: Dp) {
    val colors = MaterialTheme.colorScheme
    val live = rememberSkinLive(LocalSkin.current.skin.live, tilts = false)
    val tiles = remember(shelf, state) { shelf.items.map(state::tile).distinctBy { it.key } }
    LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(tiles, key = { _, tile -> tile.key }, contentType = { _, _ -> "shaped" }) { index, tile ->
            Column(
                Modifier.width(side).posterCardClickable(onClick = tile.open, onLongClick = tile.menu, zoomImageUrl = tile.art, zoomCornerRadius = 28.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterHorizontally,
            ) {
                SkinArt(
                    // The name is below, so the picture is the one without lettering.
                    tile.wideArt ?: tile.art,
                    tile.title,
                    Modifier.size(side).floats(live, index, 2.dp).clip(TonalShapes[index % TonalShapes.size]).background(colors.surfaceVariant),
                    tile.art ?: tile.fallbackArt,
                    BiasAlignment(0f, -0.4f),
                    describe = false,
                )
                Text(tile.title, color = colors.onBackground, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}
