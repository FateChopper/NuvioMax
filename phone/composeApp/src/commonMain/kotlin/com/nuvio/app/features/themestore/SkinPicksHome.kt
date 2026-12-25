package com.nuvio.app.features.themestore

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.features.library.LocalLibraryMembershipLookup
import com.nuvio.app.foldable.glass.FoldPageArt
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.skin_picks_skip
import nuvio.composeapp.generated.resources.skin_picks_undo
import org.jetbrains.compose.resources.stringResource

/** The names of shelves in a row; the chosen one is filled. */
@Composable
internal fun ShelfChips(names: List<String>, chosen: Int, margin: Dp, modifier: Modifier = Modifier, onChoose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val row = rememberLazyListState((chosen - 1).coerceAtLeast(0))
    // Only when it is not in sight already, so that the first one is still there to go back to.
    LaunchedEffect(chosen) {
        val page = row.layoutInfo
        if (page.visibleItemsInfo.none { it.index == chosen && it.offset >= 0 && it.offset + it.size <= page.viewportEndOffset }) row.animateScrollToItem((chosen - 1).coerceAtLeast(0))
    }
    LazyRow(modifier.selectableGroup(), row, PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(names, key = { index, name -> "$index$name" }) { index, name ->
            val on = index == chosen
            Box(
                Modifier.height(48.dp).padding(vertical = 5.dp).clip(CircleShape).background(if (on) colors.primary else colors.surfaceVariant)
                    .selectable(on, role = Role.Tab) { onChoose(index) }.padding(horizontal = 16.dp),
                Alignment.Center,
            ) {
                Text(name.replace(" - ", " "), color = if (on) colors.onPrimary else colors.onSurface, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            }
        }
    }
}

/** The card in front and how far a finger has moved it. */
@Stable
private class PickDeck(private val scope: CoroutineScope) {
    val at = Animatable(Offset.Zero, Offset.VectorConverter)
    var width = 1f
    private var leaving: Job? = null

    /** From -1 (skipped) to 1 (saved). */
    val part: Float get() = (at.value.x / (width * 0.34f)).coerceIn(-1f, 1f)

    fun follow(by: Offset) {
        if (leaving?.isActive != true) scope.launch(start = CoroutineStart.UNDISPATCHED) { at.snapTo(at.value + by) }
    }

    /** Let go with [speed]: far or fast enough it leaves to that side, otherwise it swings back. */
    fun letGo(speed: Offset, then: (right: Boolean) -> Unit) {
        val x = at.value.x
        val far = abs(x) > width * 0.30f
        val fast = abs(speed.x) > width * 2.2f && x * speed.x > 0f && abs(x) > width * 0.06f
        if (far || fast) leave(if (far) x > 0f else speed.x > 0f, then) else scope.launch { at.animateTo(Offset.Zero, spring(0.62f, 380f), speed) }
    }

    fun leave(right: Boolean, then: (right: Boolean) -> Unit) {
        if (leaving?.isActive == true) return
        leaving = scope.launch {
            at.animateTo(Offset(width * if (right) 1.7f else -1.7f, at.value.y + width * 0.10f), tween(230))
            then(right)
            at.snapTo(Offset.Zero)
        }
    }

    /** The card that comes back from the side it left to. */
    fun comeBack(right: Boolean) {
        if (leaving?.isActive == true) return
        leaving = scope.launch {
            at.snapTo(Offset(width * if (right) 1.7f else -1.7f, width * 0.10f))
            at.animateTo(Offset.Zero, spring(0.8f, 420f))
        }
    }
}

/** One title at a time on a stack of cards: to the right saves it, to the left goes on, a tap opens it. */
@Composable
internal fun PicksHome(state: SkinHomeState, posture: SkinPosture, scroll: SkinHomeScroll) {
    val palette = LocalSkin.current.palette ?: return
    val groups = rememberTileGroups(state)
    if (groups.isEmpty()) return
    // The first shelf of titles to choose from; what was started is one chip further left.
    var chosen by rememberSaveable { mutableIntStateOf(-1) }
    val index = (if (chosen < 0) groups.indexOfFirst { group -> group.tiles.any { it.meta != null } }.coerceAtLeast(0) else chosen).coerceIn(0, groups.lastIndex)
    val group = groups[index]
    val tiles = group.tiles
    key(group.key) {
        var front by rememberSaveable { mutableIntStateOf(0) }
        // Which titles a swipe has saved, so that going back can take them out again.
        var savedHere by rememberSaveable { mutableStateOf(emptyList<String>()) }
        val at = front.mod(tiles.size)
        val tile = tiles[at]
        val scope = rememberCoroutineScope()
        val deck = remember { PickDeck(scope) }
        val save = LocalSaveTitle.current
        val library = LocalLibraryMembershipLookup.current
        val gone: (Boolean) -> Unit = { right ->
            val meta = tile.meta
            if (right && meta != null && !library.contains(meta.id, meta.type)) {
                save?.invoke(meta)
                savedHere = savedHere + tile.key
            }
            front++
        }
        val back = {
            if (front > 0) {
                front--
                val last = tiles[front.mod(tiles.size)]
                val meta = last.meta
                val wasSaved = last.key in savedHere
                if (wasSaved) {
                    savedHere = savedHere - last.key
                    if (meta != null && library.contains(meta.id, meta.type)) save?.invoke(meta)
                }
                deck.comeBack(wasSaved)
            }
        }
        SideEffect { scroll.toTop = { front = 0 } }
        FoldPageArt { tile.wideArt ?: tile.art }
        BoxWithConstraints(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd)))) {
            val width = maxWidth
            val high = maxHeight
            val top = skinTopInset() + 6.dp
            val bottom = skinBottomInset() - 16.dp
            val margin = skinMargin(width)
            val chips: @Composable (Modifier, Dp) -> Unit = { modifier, side -> ShelfChips(groups.map { it.title }, index, side, modifier) { chosen = it } }
            val cards: @Composable (Modifier) -> Unit = { Cards(tiles, front, deck, it, gone) }
            val keys: @Composable (Modifier) -> Unit = { Keys(tile, front > 0, it, back) { deck.leave(false, gone) } }
            val rest: @Composable (Modifier) -> Unit = { Coming(tiles, at, state, it) { to -> front = to } }
            when {
                posture == SkinPosture.Tabletop -> SkinPanes(
                    posture,
                    width / 2,
                    { cards(Modifier.fillMaxSize().padding(start = margin, end = margin, top = top + 4.dp, bottom = 22.dp)) },
                    {
                        Column(Modifier.fillMaxSize().padding(top = 10.dp, bottom = bottom), Arrangement.spacedBy(8.dp)) {
                            keys(Modifier.fillMaxWidth())
                            chips(Modifier.fillMaxWidth(), margin)
                            rest(Modifier.fillMaxWidth().weight(1f).padding(horizontal = margin))
                        }
                    },
                )
                posture == SkinPosture.Book || width >= 600.dp || high < 480.dp -> SkinPanesOrHalves(
                    posture,
                    width,
                    {
                        Column(Modifier.fillMaxSize().padding(start = margin, end = 20.dp, top = top + 6.dp, bottom = bottom), Arrangement.spacedBy(8.dp)) {
                            cards(Modifier.fillMaxWidth().weight(1f).padding(bottom = 14.dp))
                            keys(Modifier.fillMaxWidth())
                        }
                    },
                    {
                        Column(Modifier.fillMaxSize().padding(top = top, bottom = bottom), Arrangement.spacedBy(10.dp)) {
                            chips(Modifier.fillMaxWidth(), 20.dp)
                            rest(Modifier.fillMaxWidth().weight(1f).padding(start = 20.dp, end = margin))
                        }
                    },
                )
                else -> Column(Modifier.fillMaxSize().padding(top = top, bottom = bottom), Arrangement.spacedBy(6.dp)) {
                    chips(Modifier.fillMaxWidth(), margin)
                    cards(Modifier.fillMaxWidth().weight(1f).padding(start = margin, end = margin, top = 4.dp, bottom = 20.dp))
                    keys(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Two halves of a page, on either side of the hinge if there is a bent one. */
@Composable
internal fun SkinPanesOrHalves(posture: SkinPosture, width: Dp, lead: @Composable () -> Unit, rest: @Composable () -> Unit) {
    if (posture == SkinPosture.Book) SkinPanes(posture, width / 2, lead, rest)
    else Row(Modifier.fillMaxSize()) { Box(Modifier.weight(1f)) { lead() }; Box(Modifier.weight(1f)) { rest() } }
}

/** The stack. The two cards below come nearer while the one in front is moved away. */
@Composable
private fun Cards(tiles: List<SkinTile>, front: Int, deck: PickDeck, modifier: Modifier, gone: (Boolean) -> Unit) {
    val live = LocalSkinLive.current
    val onGone by rememberUpdatedState(gone)
    Box(modifier.testTag("picks").pointerInput(deck) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            deck.width = size.width.toFloat()
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            val first = awaitTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                deck.follow(over)
            } ?: return@awaitEachGesture
            tracker.addPosition(first.uptimeMillis, first.position)
            drag(first.id) { change ->
                tracker.addPosition(change.uptimeMillis, change.position)
                deck.follow(change.positionChange())
                change.consume()
            }
            val speed = tracker.calculateVelocity()
            deck.letGo(Offset(speed.x, speed.y), onGone)
        }
    }) {
        for (below in minOf(2, tiles.lastIndex) downTo 0) {
            val tile = tiles[(front + below).mod(tiles.size)]
            key(front + below) {
                PickCard(
                    tile,
                    (front + below).mod(tiles.size) + 1,
                    tiles.size,
                    below,
                    deck,
                    Modifier.fillMaxSize().graphicsLayer {
                        if (below == 0) {
                            translationX = deck.at.value.x + live.tiltX * 5.dp.toPx()
                            translationY = deck.at.value.y * 0.6f - live.tiltY * 5.dp.toPx()
                            rotationZ = deck.at.value.x / size.width.coerceAtLeast(1f) * 14f
                        } else {
                            val depth = below - abs(deck.part)
                            scaleX = 1f - 0.055f * depth
                            scaleY = scaleX
                            translationY = size.height * 0.0275f * depth + 9.dp.toPx() * depth
                            alpha = (3f - depth).coerceIn(0f, 1f)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun PickCard(tile: SkinTile, number: Int, count: Int, below: Int, deck: PickDeck, modifier: Modifier) {
    val shape = RoundedCornerShape(LocalSkin.current.skin.cardCorner)
    val palette = LocalSkin.current.palette ?: return
    val colors = MaterialTheme.colorScheme
    val live = LocalSkinLive.current
    val clicks = if (below != 0) Modifier else Modifier.clickable(enabled = tile.open != null, onClickLabel = tile.openLabel(), role = Role.Button) { tile.open?.invoke() }
    BoxWithConstraints(modifier.shadow(if (below == 0) 14.dp else 5.dp, shape).clip(shape).background(palette.card).then(clicks)) {
        // A tall card shows the whole poster with the words below it, a wide one the picture with the words on it.
        val tall = maxHeight > maxWidth * 1.3f && tile.art != null
        val picture = minOf(maxWidth * 1.5f, maxHeight * 0.80f)
        val roomy = maxHeight > 330.dp
        val words = maxHeight - picture
        // The words of the card below come up while the one in front leaves.
        val coming = Modifier.graphicsLayer { alpha = if (below == 0) 1f else (abs(deck.part) - (below - 1)).coerceIn(0f, 1f) }
        if (tall) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(palette.surface, palette.card))))
            TileBackdrop(tile, Modifier.fillMaxWidth().height(picture), poster = true)
        } else {
            TileBackdrop(tile, Modifier.fillMaxSize().alive(live))
            Box(coming.fillMaxSize().skinScrim(Color(0xF5000000), 0.30f))
        }
        val ink = if (tall) colors.onSurface else Color.White
        Column(
            if (tall) coming.align(Alignment.BottomStart).fillMaxWidth().height(words).padding(horizontal = 20.dp, vertical = 8.dp)
            else coming.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 18.dp).widthIn(max = 560.dp),
            Arrangement.spacedBy(4.dp, if (tall) Alignment.CenterVertically else Alignment.Bottom),
        ) {
            val size = if (tall) 25 else 30
            Text(tile.title, color = ink, style = MaterialTheme.typography.headlineLarge.copy(fontSize = size.sp, lineHeight = (size + 3).sp, fontWeight = FontWeight.Bold), maxLines = if (tall) 1 else 2, overflow = TextOverflow.Ellipsis)
            tile.detail?.let { Text(it, color = ink, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (roomy) {
                tile.about?.let {
                    Text(it, Modifier.weight(1f, fill = false), color = if (tall) colors.onSurfaceVariant else Color(0xFFE6E3E5), style = MaterialTheme.typography.bodyMedium, maxLines = if (!tall) 3 else if (words < 116.dp) 1 else 2, overflow = TextOverflow.Ellipsis)
                }
            }
            tile.progress?.let { SkinProgress(it, Modifier.fillMaxWidth().padding(top = 4.dp).clip(CircleShape)) }
        }
        if (below == 0) {
            Text(
                "$number / $count",
                Modifier.align(Alignment.TopEnd).padding(14.dp).background(Color(0x99000000), CircleShape).padding(horizontal = 11.dp, vertical = 4.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
            )
            Stamp(Icons.Rounded.Check, Color(0xFF1FA463), Modifier.align(Alignment.TopStart)) { deck.part }
            Stamp(Icons.Rounded.Close, Color(0xFFD9304F), Modifier.align(Alignment.TopEnd)) { -deck.part }
        }
        Box(Modifier.fillMaxSize().border(1.dp, colors.outline.copy(alpha = 0.7f), shape))
    }
}

/** Says what letting go now would do. */
@Composable
private fun Stamp(icon: ImageVector, color: Color, modifier: Modifier, part: () -> Float) = Box(
    modifier.padding(18.dp).graphicsLayer {
        val shown = part().coerceIn(0f, 1f)
        alpha = shown
        scaleX = 0.6f + 0.4f * shown
        scaleY = scaleX
    }.size(76.dp).background(color, CircleShape).border(3.dp, Color.White, CircleShape),
    Alignment.Center,
) { Icon(icon, null, Modifier.size(46.dp), Color.White) }

/** Back, skip, save and open, for the thumb. */
@Composable
private fun Keys(tile: SkinTile, canGoBack: Boolean, modifier: Modifier, onBack: () -> Unit, onSkip: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(modifier, Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        RoundKey(Icons.AutoMirrored.Rounded.Undo, stringResource(Res.string.skin_picks_undo), 52.dp, if (canGoBack) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.45f), canGoBack, onBack)
        RoundKey(Icons.Rounded.Close, stringResource(Res.string.skin_picks_skip), 64.dp, colors.primary, true, onSkip)
        tile.meta?.let {
            Box(Modifier.jelly().shadow(6.dp, CircleShape)) {
                SkinSaveButton(it, Modifier.size(64.dp), fill = colors.primary, ink = colors.onPrimary, shape = CircleShape)
            }
        }
        tile.open?.let { RoundKey(Icons.Rounded.PlayArrow, tile.openLabel(), 52.dp, colors.onSurface, true, it) }
    }
}

@Composable
private fun RoundKey(icon: ImageVector, label: String, size: Dp, ink: Color, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.jelly().size(size).shadow(6.dp, CircleShape).background(colors.surface, CircleShape).border(1.dp, colors.outline, CircleShape).clip(CircleShape)
            .clickable(enabled, role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { Icon(icon, label, Modifier.size(size * 0.5f), ink) }
}

/** Every card of the stack at once; a tap brings one to the front. */
@Composable
private fun Coming(tiles: List<SkinTile>, at: Int, state: SkinHomeState, modifier: Modifier, onFront: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val grid = rememberLazyGridState()
    LaunchedEffect(at) { if (grid.layoutInfo.visibleItemsInfo.none { it.index == at }) grid.animateScrollToItem(at) }
    LazyVerticalGrid(GridCells.Adaptive(104.dp), modifier, grid, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(tiles, key = { _, tile -> tile.key }) { index, tile ->
            val on = index == at
            val shown = remember(tile, on) { if (on) tile else tile.choosing { onFront(index) } }
            TileFace(
                shown,
                state,
                Modifier.fillMaxWidth().aspectRatio(2f / 3f).then(if (on) Modifier.border(3.dp, colors.primary, RoundedCornerShape(14.dp)).padding(6.dp) else Modifier).semantics { contentDescription = tile.title },
                if (on) 9.dp else 14.dp,
            )
        }
    }
}
