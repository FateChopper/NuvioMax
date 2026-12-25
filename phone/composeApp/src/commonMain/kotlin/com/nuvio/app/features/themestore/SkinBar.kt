package com.nuvio.app.features.themestore

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.dp
import com.nuvio.app.FoldOptions
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.NuvioNavBarScrollState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What moves in a theme's bar, as in the app's own: the mark slides from tab to tab and follows a finger, and [labels] goes
 * from 1 to 0 while the page is scrolled down. Both are only read while measuring and drawing, so neither composes anything.
 */
@Stable
internal class SkinBarMotion(count: Int, selected: Int) {
    private val at = Animatable(selected.coerceAtLeast(0).toFloat())
    private val cells = mutableStateListOf<Rect>().apply { repeat(count) { add(Rect.Zero) } }
    private var folding by mutableStateOf<State<Float>>(mutableFloatStateOf(1f))

    /** Changes with every frame while the names fold: read it while measuring or drawing, never while composing. */
    val labels: Float get() = folding.value

    internal fun foldWith(labels: State<Float>) {
        if (folding !== labels) folding = labels
    }

    private var dragging = false

    /** The tab the mark is on, or nearest to. */
    val current by derivedStateOf { at.value.roundToInt().coerceIn(0, (cells.size - 1).coerceAtLeast(0)) }

    fun Modifier.cell(index: Int): Modifier = onPlaced { cells[index] = it.boundsInParent() }

    /** Grows a little while the mark passes over it. */
    fun Modifier.lifts(index: Int): Modifier = graphicsLayer {
        val near = 1f - abs(at.value - index).coerceAtMost(1f)
        scaleX = 1f + 0.10f * near
        scaleY = scaleX
    }

    fun cellAt(index: Int): Rect = cells.getOrElse(index) { Rect.Zero }

    /** Where the mark is between the tabs it moves over. */
    fun mark(): Rect {
        if (cells.isEmpty()) return Rect.Zero
        val from = at.value.toInt().coerceIn(0, cells.lastIndex)
        val to = (from + 1).coerceAtMost(cells.lastIndex)
        return androidx.compose.ui.geometry.lerp(cells[from], cells[to], (at.value - from).coerceIn(0f, 1f))
    }

    internal suspend fun select(index: Int, animated: Boolean) {
        if (index < 0 || dragging) return
        if (animated) at.animateTo(index.toFloat(), Slide) else at.snapTo(index.toFloat())
    }

    private fun indexAt(place: Float, along: Orientation): Float {
        val centres = cells.map { if (along == Orientation.Horizontal) it.center.x else it.center.y }
        for (index in 0 until centres.lastIndex) {
            val (a, b) = centres[index] to centres[index + 1]
            if (a != b && place in minOf(a, b)..maxOf(a, b)) return index + (place - a) / (b - a)
        }
        return centres.indices.minByOrNull { abs(centres[it] - place) }?.toFloat() ?: 0f
    }

    internal fun Modifier.follows(along: Orientation, items: () -> List<FloatingNavigationItem>): Modifier = pointerInput(this@SkinBarMotion, along) {
        coroutineScope {
            var chosenBefore = 0
            val start = { chosenBefore = current; dragging = true }
            val move = { place: Float -> launch { at.snapTo(indexAt(place, along)) }; Unit }
            val end = {
                dragging = false
                val index = current
                launch { at.animateTo(index.toFloat(), Slide) }
                if (index != chosenBefore) items().getOrNull(index)?.onClick?.invoke()
            }
            val cancel = { dragging = false; launch { at.animateTo(chosenBefore.toFloat(), Slide) }; Unit }
            if (along == Orientation.Horizontal) detectHorizontalDragGestures({ start() }, end, cancel) { change, _ -> change.consume(); move(change.position.x) }
            else detectVerticalDragGestures({ start() }, end, cancel) { change, _ -> change.consume(); move(change.position.y) }
        }
    }

    private companion object {
        val Slide = spring<Float>(dampingRatio = 0.72f, stiffness = 420f)
    }
}

@Composable
internal fun rememberSkinBarMotion(items: List<FloatingNavigationItem>, scrollState: NuvioNavBarScrollState?): SkinBarMotion {
    val selected = items.indexOfFirst { it.selected }
    val animated = FoldOptions.animateTabs
    val motion = remember(items.size) { SkinBarMotion(items.size, selected) }
    LaunchedEffect(motion, selected, animated) { motion.select(selected, animated) }
    val labels = animateFloatAsState(
        if (FoldOptions.simpleDock || FoldOptions.fixedLabels) 1f else scrollState?.labelVisibility ?: 1f,
        tween(if (animated) 200 else 0),
        label = "skin_bar_labels",
    )
    motion.foldWith(labels)
    return motion
}

/** The row or column of tabs: draws [mark] behind them and lets a finger pull it along. */
@Composable
internal fun Modifier.skinBar(
    motion: SkinBarMotion,
    items: List<FloatingNavigationItem>,
    along: Orientation = Orientation.Horizontal,
    mark: DrawScope.(Rect) -> Unit,
): Modifier {
    val current by rememberUpdatedState(items)
    return with(motion) { follows(along) { current } }.drawBehind { motion.mark().takeIf { it.width > 0f }?.let { mark(it) } }
}

/** From [small] without names to [full] with them. */
internal fun SkinBarMotion.height(full: Dp, small: Dp): Dp = small + (full - small) * labels

/** Fixed sizes that are read while measuring. */
internal fun Modifier.heightOf(height: () -> Dp): Modifier = layout { measurable, constraints ->
    val px = constraints.constrainHeight(height().roundToPx())
    val placeable = measurable.measure(constraints.copy(minHeight = px, maxHeight = px))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

internal fun Modifier.squareOf(side: () -> Dp): Modifier = layout { measurable, constraints ->
    val px = side().roundToPx()
    val placeable = measurable.measure(constraints.constrain(Constraints.fixed(px, px)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

internal fun Modifier.sidesOf(side: () -> Dp): Modifier = layout { measurable, constraints ->
    val px = side().roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = -px * 2))
    layout(constraints.constrainWidth(placeable.width + px * 2), placeable.height) { placeable.place(px, 0) }
}

/** Items [gap] apart in the middle, closer as the names fold. */
internal class FoldingGap(private val motion: SkinBarMotion, private val gap: Dp, private val align: Alignment.Vertical = Alignment.CenterVertically) : Arrangement.Vertical {
    override val spacing: Dp get() = gap * motion.labels

    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) =
        with(Arrangement.spacedBy(spacing, align)) { arrange(totalSize, sizes, outPositions) }
}

/** How high the bar of a theme is with its names, without the system's bar below it: what a page leaves free for it. */
internal fun SkinNavigationKind.barHeight(): Dp = when (this) {
    SkinNavigationKind.Dock -> 0.dp
    // 64 dp, and 14 dp below it (floatingNavigationBarPadding).
    SkinNavigationKind.SplitCapsule, SkinNavigationKind.Toolbar -> 78.dp
    SkinNavigationKind.Capsule, SkinNavigationKind.Ornament -> 74.dp
    SkinNavigationKind.HeaderTabs, SkinNavigationKind.PillTabs, SkinNavigationKind.SwipeBar, SkinNavigationKind.Tickets -> 62.dp
    SkinNavigationKind.FadeBar -> 60.dp
    SkinNavigationKind.Frame -> 66.dp
    SkinNavigationKind.Bump -> 76.dp
    SkinNavigationKind.Gloss, SkinNavigationKind.Glow -> 64.dp
    SkinNavigationKind.Pivot, SkinNavigationKind.PinDots -> 58.dp
    SkinNavigationKind.Flames -> 62.dp
    SkinNavigationKind.Keys -> 72.dp
    SkinNavigationKind.Scrubber -> 62.dp
    SkinNavigationKind.Rail -> 64.dp
    SkinNavigationKind.ChannelBar, SkinNavigationKind.Symbols, SkinNavigationKind.Squares -> 66.dp
    SkinNavigationKind.GlossyButtons -> 88.dp
    SkinNavigationKind.Bubbles -> 86.dp
    SkinNavigationKind.RoundButtons -> 92.dp
}
