package com.nuvio.app.features.themestore

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.profiles.besideCornerOrb
import com.nuvio.app.core.ui.chosenFill
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import com.nuvio.app.core.ui.MovingPages
import com.nuvio.app.core.ui.rememberMovingPages
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.nuvio.app.foldable.glass.FoldPageArt
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.skin_next_row
import nuvio.composeapp.generated.resources.skin_previous_row
import nuvio.composeapp.generated.resources.skin_wheel_menu
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sign
import com.nuvio.app.foldable.motion.sinks

/** What the wheel and the lists act on: a shelf of covers, or the menu of all shelves. */
private class CoverDeck(
    val groups: List<SkinTileGroup>,
    val index: Int,
    val covers: MovingPages,
    val menu: Boolean,
    val marked: Int,
    val onMark: (Int) -> Unit,
    val onMenu: (Boolean) -> Unit,
    val onShelf: (Int) -> Unit,
    val onCover: (Int) -> Unit,
) {
    val group get() = groups[index]
    val tile get() = tileAt(covers.currentPage)

    /** With enough covers the row goes round without an end. */
    fun tileAt(page: Int) = group.tiles[page.mod(group.tiles.size)]

    /** One notch of the wheel. */
    fun turn(by: Int) {
        if (menu) onMark((marked + by).coerceIn(0, groups.lastIndex))
        else onCover((covers.targetPage + by).coerceIn(0, covers.pageCount - 1))
    }

    fun press() {
        if (menu) onShelf(marked) else tile.open?.invoke()
    }
}

private const val LoopFrom = 7
private const val Rounds = 400

/** Covers that stand in a row and turn to face you one at a time, above a wheel that a thumb turns through them. */
@Composable
internal fun CoverHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val palette = LocalSkin.current.palette ?: return
    val groups = rememberTileGroups(state)
    if (groups.isEmpty()) return
    var chosenGroup by rememberSaveable { mutableIntStateOf(0) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var marked by rememberSaveable { mutableIntStateOf(0) }
    val index = chosenGroup.coerceIn(0, groups.lastIndex)
    val group = groups[index]
    val size = group.tiles.size
    val start = if (size >= LoopFrom) size * Rounds / 2 else 0
    val covers = key(group.key) { rememberMovingPages(start) { if (size >= LoopFrom) size * Rounds else size } }
    val scope = rememberCoroutineScope()
    SideEffect { scroll.toTop = { menu = false; val first = covers.currentPage.let { it - it.mod(size) }; if (covers.currentPage == first) chosenGroup = 0 else covers.animateScrollToPage(first) } }
    val deck = CoverDeck(
        groups, index, covers, menu, marked.coerceIn(0, groups.lastIndex),
        onMark = { marked = it },
        onMenu = { marked = index; menu = it },
        onShelf = { chosenGroup = it; menu = false },
        onCover = { page -> scope.launch { covers.animateScrollToPage(page) } },
    )
    FoldPageArt { deck.tile.let { it.wideArt ?: it.art } }
    BoxWithConstraints(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd)))) {
        val width = maxWidth
        val top = skinTopInset()
        val bottom = skinBottomInset() - 14.dp
        val free = maxHeight - top - bottom
        when {
            posture == SkinPosture.Tabletop -> SkinPanes(
                posture,
                width / 2,
                lead = { Covers(deck, state, Modifier.fillMaxSize().padding(top = top)) },
                rest = {
                    Row(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, bottom = bottom), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                            DeckTitle(deck)
                            if (menu) ShelfMenu(deck, Modifier.fillMaxWidth().weight(1f)) else CoverWords(deck.tile, centred = false, tall = false)
                        }
                        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { Wheel(deck, minOf(maxHeight - 16.dp, maxWidth, 300.dp)) }
                    }
                },
            )
            posture == SkinPosture.Book -> SkinPanes(
                posture,
                width / 2,
                lead = {
                    Column(Modifier.fillMaxSize().padding(top = top, bottom = bottom)) {
                        Covers(deck, state, Modifier.fillMaxWidth().weight(1f))
                        CoverWords(deck.tile, Modifier.padding(horizontal = 24.dp), centred = true, tall = true)
                    }
                },
                rest = {
                    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = top + 8.dp, bottom = bottom), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                        ShelfMenu(deck, Modifier.fillMaxWidth().weight(1f), always = true)
                        Wheel(deck, minOf(free * 0.42f, width / 2 - 56.dp, 290.dp))
                    }
                },
            )
            free < 470.dp -> Row(Modifier.fillMaxSize().padding(top = top, bottom = bottom)) {
                Covers(deck, state, Modifier.weight(1.2f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 20.dp), Arrangement.Center) {
                    DeckTitle(deck)
                    if (menu) ShelfMenu(deck, Modifier.fillMaxWidth().weight(1f)) else CoverWords(deck.tile, centred = false, tall = false)
                }
            }
            width >= 600.dp -> Column(Modifier.fillMaxSize().padding(top = top, bottom = bottom)) {
                DeckTitle(deck, Modifier.padding(horizontal = 28.dp))
                Covers(deck, state, Modifier.fillMaxWidth().weight(1f))
                Row(Modifier.fillMaxWidth().height(minOf(free * 0.38f, 300.dp)).padding(horizontal = 28.dp), Arrangement.spacedBy(40.dp), Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).fillMaxHeight(), Alignment.CenterStart) {
                        if (menu) ShelfMenu(deck, Modifier.fillMaxSize()) else CoverWords(deck.tile, centred = false, tall = true)
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { Wheel(deck, minOf(maxHeight - 8.dp, maxWidth)) }
                }
            }
            else -> Column(Modifier.fillMaxSize().padding(top = top, bottom = bottom), horizontalAlignment = Alignment.CenterHorizontally) {
                DeckTitle(deck, Modifier.padding(horizontal = 20.dp))
                if (menu) {
                    ShelfMenu(deck, Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp, vertical = 8.dp))
                } else {
                    Covers(deck, state, Modifier.fillMaxWidth().weight(1f))
                    CoverWords(deck.tile, Modifier.padding(horizontal = 20.dp), centred = true, tall = false)
                }
                Spacer(Modifier.height(14.dp))
                Wheel(deck, minOf(free * 0.30f, 220.dp))
            }
        }
    }
}

/** The name of the shelf, and which of its covers is in front. */
@Composable
private fun DeckTitle(deck: CoverDeck, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().besideCornerOrb(44.dp).heightIn(min = 52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        SkinClock(MaterialTheme.typography.labelLarge, colors.onSurfaceVariant, Modifier.width(64.dp))
        Text(
            if (deck.menu) stringResource(Res.string.skin_wheel_menu) else deck.group.title.replace(" - ", " "),
            Modifier.weight(1f).semantics { heading() },
            color = colors.onBackground,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (deck.menu) "" else "${deck.covers.currentPage.mod(deck.group.tiles.size) + 1} / ${deck.group.tiles.size}",
            Modifier.width(64.dp),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.End,
            maxLines = 1,
        )
    }
}

/** The covers on a polished floor. The one in front faces you; a tap on another brings it there. */
@Composable
private fun Covers(deck: CoverDeck, state: SkinHomeState, modifier: Modifier) = key(deck.group.key) {
    BoxWithConstraints(modifier) {
        val high = minOf(maxHeight / 1.24f, maxWidth * 0.86f, 460.dp)
        val cover = high * 2f / 3f
        val step = cover * 0.40f
        val pager = deck.covers
        val shown = pager.here()
        HorizontalPager(
            shown,
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = ((maxWidth - step) / 2).coerceAtLeast(0.dp)),
            pageSize = PageSize.Fixed(step),
            beyondViewportPageCount = 2,
            verticalAlignment = Alignment.CenterVertically,
            flingBehavior = PagerDefaults.flingBehavior(shown, PagerSnapDistance.atMost(12)),
        ) { page ->
            val tile = deck.tileAt(page)
            val away = page - pager.currentPage
            Box(
                Modifier.zIndex(-abs(away).toFloat()).fillMaxWidth().wrapContentSize(Alignment.TopCenter, unbounded = true).padding(top = high * 0.04f).graphicsLayer {
                    val from = page - (pager.currentPage + pager.currentPageOffsetFraction)
                    val side = from.coerceIn(-1f, 1f)
                    cameraDistance = 9f * density
                    rotationY = -side * 58f
                    translationX = side * cover.toPx() * 0.36f
                    val near = 1f - 0.20f * abs(side)
                    scaleX = near
                    scaleY = near
                    transformOrigin = TransformOrigin(0.5f, high / (high * 1.20f))
                },
            ) {
                Column {
                    val shown = remember(tile, away == 0) { if (away == 0) tile else tile.choosing { deck.onCover(page) } }
                    // The words on the page name the one in front, unless the menu stands in their place.
                    TileFace(shown, state, Modifier.size(cover, high).shadow(10.dp), 4.dp, named = away != 0 || deck.menu)
                    if (!tile.opensAll) Reflection(tile, cover, high)
                }
            }
        }
    }
}

@Composable
private fun Reflection(tile: SkinTile, cover: Dp, high: Dp) {
    if (tile.blurred) return
    Box(
        Modifier.padding(top = 3.dp).size(cover, high * 0.16f).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent)), blendMode = BlendMode.DstIn)
        }.clip(androidx.compose.ui.graphics.RectangleShape),
    ) {
        SkinArt(
            tile.art,
            tile.title,
            Modifier.wrapContentSize(Alignment.TopCenter, unbounded = true).size(cover, high).graphicsLayer { scaleY = -1f },
            tile.fallbackArt,
            BiasAlignment(0f, -0.85f),
            describe = false,
        )
    }
}

@Composable
private fun CoverWords(tile: SkinTile, modifier: Modifier = Modifier, centred: Boolean, tall: Boolean) {
    val colors = MaterialTheme.colorScheme
    val align = if (centred) TextAlign.Center else TextAlign.Start
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), if (centred) Alignment.CenterHorizontally else Alignment.Start) {
        Text(tile.title, color = colors.onBackground, style = MaterialTheme.typography.titleLarge.copy(fontSize = if (tall) 28.sp else 21.sp, lineHeight = if (tall) 32.sp else 25.sp, fontWeight = FontWeight.Bold), textAlign = align, maxLines = if (tall) 2 else 1, overflow = TextOverflow.Ellipsis)
        tile.detail?.takeIf { it.isNotBlank() }?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (tall) tile.about?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, textAlign = align, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(10.dp)) {
            tile.open?.let { SkinButton(tile.openLabel(), it, Modifier.widthIn(min = 160.dp)) }
            tile.meta?.let { SkinSaveButton(it, fill = colors.surfaceVariant, ink = colors.onSurface) }
        }
    }
}

/** All shelves as a list of words. The marked one is lit; a tap or the middle of the wheel opens it. */
@Composable
private fun ShelfMenu(deck: CoverDeck, modifier: Modifier, always: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val lit = if (deck.menu) deck.marked else deck.index
    val list = rememberLazyListState(lit)
    LaunchedEffect(lit) {
        val page = list.layoutInfo
        val row = page.visibleItemsInfo.firstOrNull { it.index == lit }
        if (row == null || row.offset < 0 || row.offset + row.size > page.viewportEndOffset) list.animateScrollToItem((lit - 2).coerceAtLeast(0))
    }
    LazyColumn(modifier.selectableGroup(), list) {
        itemsIndexed(deck.groups, key = { _, group -> group.key }) { index, group ->
            val on = index == lit && (deck.menu || always)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .sinks()
                    .chosenFill(on, colors.primary, shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).selectable(on, role = Role.Tab) { deck.onShelf(index) }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ink = if (on) colors.onPrimary else colors.onBackground
                Text(group.title.replace(" - ", " "), Modifier.weight(1f), color = ink, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = if (on) colors.onPrimary else colors.onSurfaceVariant)
            }
        }
    }
}

private const val NotchDegrees = 26f

/** The wheel: a thumb going round it turns the covers, one each [NotchDegrees]; its corners and its middle are buttons. */
@Composable
private fun Wheel(deck: CoverDeck, side: Dp) {
    val palette = LocalSkin.current.palette ?: return
    if (side < 130.dp) return
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(deck)
    val ring = if (palette.light) listOf(Color(0xFFFFFFFF), Color(0xFFE4E6EA)) else listOf(Color(0xFF3A3A3D), Color(0xFF232325))
    val ink = if (palette.light) Color(0xFF5B5E66) else Color(0xFFE6E6EA)
    Box(
        Modifier.testTag("wheel").size(side).shadow(8.dp, CircleShape).background(Brush.verticalGradient(ring), CircleShape).border(1.dp, palette.border, CircleShape).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val centre = Offset(size.width / 2f, size.height / 2f)
                val slop = viewConfiguration.touchSlop
                var last = down.position - centre
                if (hypot(last.x, last.y) < size.width * 0.18f) return@awaitEachGesture
                var walked = 0f
                var turned = 0f
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    walked += hypot(change.positionChange().x, change.positionChange().y)
                    val now = change.position - centre
                    var by = (atan2(now.y, now.x) - atan2(last.y, last.x)) * 180f / PI.toFloat()
                    if (by > 180f) by -= 360f
                    if (by < -180f) by += 360f
                    last = now
                    turned += by
                    if (walked < slop) continue
                    // It turns now, so no button under the finger is pressed.
                    change.consume()
                    while (abs(turned) >= NotchDegrees) {
                        val way = sign(turned)
                        turned -= way * NotchDegrees
                        current.turn(way.toInt())
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            }
        },
        Alignment.Center,
    ) {
        val edge = side * 0.02f
        val label = stringResource(Res.string.skin_wheel_menu)
        Box(Modifier.align(Alignment.TopCenter).offset(y = edge).size(side * 0.42f, 48.dp).wheelButton(label) { deck.onMenu(!deck.menu) }, Alignment.Center) {
            Text(label.uppercase(), color = ink, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), maxLines = 1)
        }
        WheelIcon(Icons.Rounded.FastRewind, stringResource(Res.string.skin_previous_row), ink, Modifier.align(Alignment.CenterStart).offset(x = edge)) { deck.onShelf((deck.index - 1).coerceAtLeast(0)) }
        WheelIcon(Icons.Rounded.FastForward, stringResource(Res.string.skin_next_row), ink, Modifier.align(Alignment.CenterEnd).offset(x = -edge)) { deck.onShelf((deck.index + 1).coerceAtMost(deck.groups.lastIndex)) }
        WheelIcon(Icons.Rounded.PlayArrow, if (deck.menu) deck.groups[deck.marked].title else deck.tile.openLabel(), ink, Modifier.align(Alignment.BottomCenter).offset(y = -edge)) { deck.press() }
        val press = remember { MutableInteractionSource() }
        Box(
            Modifier.testTag("wheel_middle").size(side * 0.36f).sinks().background(Brush.verticalGradient(ring.reversed()), CircleShape).border(1.dp, palette.border, CircleShape).clip(CircleShape)
                .clickable(press, androidx.compose.foundation.LocalIndication.current, role = Role.Button) { deck.press() }
                .semantics { contentDescription = if (deck.menu) deck.groups[deck.marked].title else deck.tile.title },
        )
    }
}

@Composable
private fun Modifier.wheelButton(label: String, onClick: () -> Unit): Modifier =
    clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }

@Composable
private fun WheelIcon(icon: ImageVector, label: String, ink: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.size(48.dp).wheelButton(label, onClick), Alignment.Center) { Icon(icon, null, Modifier.size(26.dp), ink) }
}
