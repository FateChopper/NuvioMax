package com.nuvio.app.features.themestore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.FloatingNavigationItem
import androidx.compose.ui.graphics.Shape

// Bars of large round buttons.

/** Plaza: big round buttons with a shine, on a shelf along the bottom. */
@Composable
internal fun GlossyButtons(bar: Bar, wide: Boolean, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    val face = if (palette.light) listOf(Color.White, Color(0xFFDDE8EF)) else listOf(Color(0xFF3B5363), palette.surface)
    val side = { bar.motion.height(52.dp, 42.dp) }
    ButtonRow(bar, wide, 88.dp, 54.dp, modifier.background(palette.backgroundEnd), mark = { centre -> drawCircle(palette.accent, side().toPx() / 2 + 3.dp.toPx(), centre) }, side) { index, item ->
        val on = bar.on(index)
        Box(
            Modifier.squareOf(side).shadow(if (on) 1.dp else 4.dp, CircleShape).background(Brush.verticalGradient(face), CircleShape)
                .border(1.dp, palette.border, CircleShape).shine(CircleShape, if (palette.light) 0.9f else 0.16f).clip(CircleShape).tab(item),
            Alignment.Center,
        ) { TabIcon(item, tabInk(on, palette.accent, palette.inkSoft), 26.dp, with(bar) { Modifier.lifts(index) }) }
        TabLabel(item.label, tabInk(on, palette.accent, palette.inkSoft), on, { bar.motion.labels }, 12)
    }
}

/** Bubbles: glass balls that float at the edge of the water. */
@Composable
internal fun BubbleButtons(bar: Bar, wide: Boolean, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    val live = rememberSkinLive(on = true, tilts = false)
    val side = { bar.motion.height(54.dp, 44.dp) }
    ButtonRow(
        bar,
        wide,
        86.dp,
        56.dp,
        modifier.background(Brush.verticalGradient(0f to Color.Transparent, 0.32f to palette.background.copy(alpha = 0.78f), 1f to palette.background.copy(alpha = 0.95f))),
        mark = { centre -> drawCircle(Brush.radialGradient(listOf(palette.accent.copy(alpha = 0.75f), palette.accent.copy(alpha = 0f)), centre, side().toPx() * 0.82f), side().toPx() * 0.82f, centre) },
        side,
    ) { index, item ->
        val on = bar.on(index)
        val fill = tabInk(on, palette.accent, palette.card)
        Box(
            Modifier.squareOf(side).floats(live, index, 2.dp).jelly().glossy(live).clip(CircleShape).background(fill).tab(item),
            Alignment.Center,
        ) { TabIcon(item, tabInk(on, palette.onAccent, Color.White), 25.dp, with(bar) { Modifier.lifts(index) }) }
        TabLabel(item.label, tabInk(on, palette.accent, Color.White), on, { bar.motion.labels }, 12)
    }
}

/** Handheld: flat circles under a hairline, the current one named below it. */
@Composable
internal fun RoundButtons(bar: Bar, wide: Boolean, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    val side = { bar.motion.height(54.dp, 48.dp) }
    ButtonRow(
        bar,
        wide,
        92.dp,
        56.dp,
        modifier.background(palette.background).drawBehind {
            drawRect(palette.inkSoft, Offset(20.dp.toPx(), 0f), Size(size.width - 40.dp.toPx(), 1.dp.toPx()))
        },
        mark = { centre -> drawCircle(palette.accentAlt, side().toPx() / 2, centre) },
        side,
    ) { index, item ->
        val hue = HandheldHues[index % HandheldHues.size].let { if (palette.light) it.first else it.second }
        Box(Modifier.squareOf(side).clip(CircleShape).tab(item).padding(3.dp).background(palette.background, CircleShape).padding(1.dp).background(palette.card, CircleShape), Alignment.Center) {
            TabIcon(item, hue, 22.dp, with(bar) { Modifier.lifts(index) })
        }
        TabLabel(if (bar.on(index)) item.label else "", palette.accent, true, { bar.motion.labels }, 12)
    }
}

/** An icon colour per button, for the white and for the black version. */
private val HandheldHues = listOf(
    Color(0xFFC8102E) to Color(0xFFFF7A85),
    Color(0xFF1F7A36) to Color(0xFF7FDB95),
    Color(0xFFB35300) to Color(0xFFFFB067),
    Color(0xFF2B50D8) to Color(0xFF9DB4FF),
    Color(0xFF5E5E5E) to Color(0xFFD6D6D6),
)

/** Round buttons of [side] in the middle of the bar; [mark] is drawn around the middle of the current one. */
@Composable
private fun ButtonRow(
    bar: Bar,
    wide: Boolean,
    height: Dp,
    small: Dp,
    modifier: Modifier,
    mark: DrawScope.(Offset) -> Unit,
    side: () -> Dp,
    button: @Composable (index: Int, item: FloatingNavigationItem) -> Unit,
) = Box(modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }.bottomBarInsets().heightOf { bar.motion.height(height, small) }, Alignment.Center) {
    // Closer together when many share a phone's width, but always round.
    val gap = if (wide) 26.dp else if (bar.items.size > 5) 0.dp else 10.dp
    val tabs = rememberCentredTabs(gap, clear = -gap / 2)
    Row(
        tabs.stepAside().selectableGroup().skinBar(bar.motion, bar.items) { cell -> mark(Offset(cell.center.x, cell.top + side().toPx() / 2)) },
        horizontalArrangement = tabs,
    ) {
        bar.items.forEachIndexed { index, item ->
            Column(
                with(bar) { Modifier.weight(1f, fill = false).widthIn(min = 56.dp).cell(index) },
                remember(bar.motion) { FoldingGap(bar.motion, 5.dp, Alignment.Top) },
                Alignment.CenterHorizontally,
            ) { button(index, item) }
        }
    }
}

/** A highlight across the top half, as on a polished button. */
internal fun Modifier.shine(shape: Shape, alpha: Float): Modifier = clip(shape).drawBehind {
    drawOval(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = alpha), Color.White.copy(alpha = 0f)), endY = size.height * 0.55f),
        Offset(size.width * 0.06f, -size.height * 0.28f),
        Size(size.width * 0.88f, size.height * 0.80f),
    )
}
