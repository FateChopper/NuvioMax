package com.nuvio.app.features.themestore

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.foldable.motion.FoldMotion

// Bars along an edge of the page: at the bottom of a phone, at the top or the side of a wide page.

/** An outline whose colour runs from one accent to the other. */
private fun DrawScope.frame(cell: Rect, inset: Dp, from: Color, to: Color, corner: Dp) {
    val at = cell.topLeft + Offset(inset.toPx(), inset.toPx())
    val size = Size(cell.width - inset.toPx() * 2, cell.height - inset.toPx() * 2)
    drawRoundRect(Brush.linearGradient(listOf(from.copy(alpha = 0.30f), to.copy(alpha = 0.16f)), at, at + Offset(size.width, size.height)), at, size, CornerRadius(corner.toPx()))
    drawRoundRect(Brush.linearGradient(listOf(from, to), at, at + Offset(size.width, size.height)), at, size, CornerRadius(corner.toPx()), style = Stroke(2.dp.toPx()))
}

/** Marquee: the current tab in a lit frame. */
@Composable
internal fun FrameBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(colors.background), 66.dp, mark = { frame(it, 5.dp, colors.primary, colors.secondary, 16.dp) }) { index, item ->
        IconOverName(bar, index, item, colors.onBackground, colors.onSurfaceVariant)
    }
}

@Composable
internal fun TopFrames(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    TopTabs(bar, modifier.topBar(colors.background), 8.dp, mark = { frame(it, 1.dp, colors.primary, colors.secondary, 16.dp) }) { index, item ->
        TabWord(item, tabInk(bar.on(index), colors.onBackground, colors.onSurfaceVariant), 17)
    }
}

/** Green Room: the bar rises around the current tab, whose icon sits in a green ball. */
@Composable
internal fun BumpBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val hump = remember { Path() }
    PhoneBar(bar, modifier, 76.dp, 64.dp, mark = { cell ->
        val top = 14.dp.toPx()
        val half = 46.dp.toPx()
        val x = cell.center.x
        hump.rewind()
        hump.moveTo(0f, top)
        hump.lineTo(x - half, top)
        hump.cubicTo(x - half * 0.55f, top, x - half * 0.50f, 0f, x, 0f)
        hump.cubicTo(x + half * 0.50f, 0f, x + half * 0.55f, top, x + half, top)
        hump.lineTo(size.width, top)
        // Down behind the system's own bar.
        hump.lineTo(size.width, size.height + 200.dp.toPx())
        hump.lineTo(0f, size.height + 200.dp.toPx())
        hump.close()
        drawPath(hump, colors.surface)
        drawCircle(colors.primary, 21.dp.toPx(), Offset(x, 26.dp.toPx()))
    }) { index, item ->
        val on = bar.on(index)
        val ink = tabInk(on, colors.onPrimary, colors.onSurfaceVariant)
        Column(Modifier.fillMaxHeight().padding(top = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val low by animateFloatAsState(if (on) 0f else 9f, FoldMotion.travel(), label = "skin_bump")
            Box(Modifier.offset(y = low.dp).size(42.dp), Alignment.Center) { TabIcon(item, ink) }
            if (item.content == null) Box(Modifier.padding(top = 4.dp)) { TabLabel(item.label, tabInk(on, colors.primary, colors.onSurfaceVariant), on, { bar.motion.labels }) }
        }
    }
}

@Composable
internal fun TopGreens(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    TopTabs(bar, modifier.topBar(colors.background), 6.dp, mark = { pill(it, colors.primary, it.width.toDp(), 42.dp) }) { index, item ->
        val ink = tabInk(bar.on(index), colors.onPrimary, colors.onBackground)
        TabIcon(item, ink, 21.dp)
        TabWord(item, ink, 16)
    }
}

/** Uploads: a timeline along the bar, played as far as the current tab. */
@Composable
internal fun ScrubberBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(colors.background), 62.dp, mark = { cell ->
        val line = 3.dp.toPx()
        drawRect(colors.outline, Offset.Zero, Size(size.width, line))
        drawRect(colors.primary, Offset.Zero, Size(cell.center.x, line))
        drawCircle(colors.primary, 6.5.dp.toPx(), Offset(cell.center.x, line / 2))
    }) { index, item ->
        IconOverName(bar, index, item, colors.onBackground, colors.onSurfaceVariant)
    }
}

@Composable
internal fun ScrubberRail(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    RailColumn(bar, modifier.background(colors.background), 14.dp) { cell ->
        val line = 3.dp.toPx()
        val x = size.width - line
        drawRect(colors.outline, Offset(x, 0f), Size(line, size.height))
        drawRect(colors.primary, Offset(x, 0f), Size(line, cell.center.y))
        drawCircle(colors.primary, 6.5.dp.toPx(), Offset(x + line / 2, cell.center.y))
    }
}

/** Black or silver with a sheen on its upper half, as polished as the covers' floor. */
private fun glossBrush(light: Boolean) =
    if (light) Brush.verticalGradient(0f to Color.White, 0.5f to Color(0xFFE8EBF0), 0.5f to Color(0xFFDADEE5), 1f to Color(0xFFE6E9EE))
    else Brush.verticalGradient(0f to Color(0xFF3B3E45), 0.5f to Color(0xFF1E2025), 0.5f to Color(0xFF111215), 1f to Color(0xFF17181C))

/** Cover Wheel: a polished bar; the current icon is lit from behind. */
@Composable
internal fun GlossBar(bar: Bar, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    PhoneBar(bar, modifier.background(remember(palette) { glossBrush(palette.light) }), 64.dp, mark = { cell ->
        val size = Size(cell.width - 8.dp.toPx(), cell.height - 8.dp.toPx())
        drawRoundRect(palette.accent.copy(alpha = 0.22f), cell.topLeft + Offset(4.dp.toPx(), 4.dp.toPx()), size, CornerRadius(8.dp.toPx()))
        drawRoundRect(palette.accent.copy(alpha = 0.55f), cell.topLeft + Offset(4.dp.toPx(), 4.dp.toPx()), size, CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx()))
    }) { index, item ->
        val on = bar.on(index)
        val ink = tabInk(on, palette.accent, palette.inkSoft)
        TabIcon(item, ink, modifier = with(bar) { Modifier.lifts(index) })
        if (item.content == null) TabLabel(item.label, tabInk(on, palette.ink, palette.inkSoft), on, { bar.motion.labels })
    }
}

@Composable
internal fun TopGloss(bar: Bar, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    TopTabs(bar, modifier.background(remember(palette) { glossBrush(palette.light) }), 6.dp, mark = { pill(it, palette.accent.copy(alpha = 0.26f), it.width.toDp(), 42.dp, 10.dp) }) { index, item ->
        val ink = tabInk(bar.on(index), palette.ink, palette.inkSoft)
        TabIcon(item, ink, 20.dp)
        TabWord(item, ink, 16)
    }
}

/** A light behind the middle of [cell]. */
private fun DrawScope.halo(cell: Rect, color: Color, y: Float, radius: Dp) {
    val centre = Offset(cell.center.x, y)
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.55f), Color.Transparent), centre, radius.toPx()), radius.toPx(), centre)
}

/** Crossbar: bare white symbols; the current one glows. */
@Composable
internal fun GlowBar(bar: Bar, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    PhoneBar(bar, modifier.background(palette.backgroundEnd), 64.dp, mark = { halo(it, palette.accent, it.center.y - (7f * bar.motion.labels).dp.toPx(), 32.dp) }) { index, item ->
        IconOverName(bar, index, item, Color.White, palette.inkSoft, 26.dp)
    }
}

@Composable
internal fun TopGlow(bar: Bar, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    TopTabs(bar, modifier.topBar(palette.background), 14.dp, mark = { halo(it, palette.accent, it.center.y, 40.dp) }) { index, item ->
        val on = bar.on(index)
        val ink = tabInk(on, Color.White, palette.inkSoft)
        TabIcon(item, ink, 24.dp)
        TabWord(item, ink, 16, bold = on)
    }
}

/** Live Tiles: the tabs are only words, in small letters; the current one is bright. */
@Composable
internal fun PivotBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(colors.background), 58.dp, 48.dp, mark = { cell -> drawRect(colors.primary, Offset(cell.left + 14.dp.toPx(), 0f), Size(cell.width - 28.dp.toPx(), 3.dp.toPx())) }) { index, item ->
        val on = bar.on(index)
        val ink = tabInk(on, colors.onBackground, colors.onSurfaceVariant)
        if (item.content != null) TabIcon(item, ink)
        else Text(item.label.lowercase(), color = ink, fontSize = 19.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun TopPivot(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val size = if (LocalWindowInfo.current.containerDpSize.width / bar.items.size < 130.dp) 21.sp else 32.sp
    TopTabs(bar, modifier.background(colors.background), mark = { }) { index, item ->
        Text(item.label.lowercase(), color = tabInk(bar.on(index), colors.onBackground, colors.onSurfaceVariant.copy(alpha = 0.85f)), fontSize = size, fontWeight = FontWeight.Normal, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineMedium)
    }
}

/** A raised key, or one that is held down. */
private fun DrawScope.key(cell: Rect, palette: SkinPalette, down: Boolean, high: Dp) {
    val size = Size(cell.width - 8.dp.toPx(), high.toPx())
    val at = Offset(cell.left + 4.dp.toPx(), cell.center.y - size.height / 2)
    val corner = CornerRadius(14.dp.toPx())
    if (!down) drawRoundRect(palette.border, at + Offset(0f, 2.5.dp.toPx()), size, corner)
    drawRoundRect(if (down) palette.accent else palette.card, if (down) at + Offset(0f, 2.dp.toPx()) else at, size, corner)
}

/** Two Screens: a row of keys; the current one is held down. */
@Composable
internal fun KeysBar(bar: Bar, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    PhoneBar(bar, modifier.background(palette.background), 72.dp, 54.dp, mark = { cell ->
        val high = 44.dp + 16.dp * bar.motion.labels
        for (index in bar.items.indices) key(bar.motion.cellAt(index), palette, down = false, high)
        key(cell, palette, down = true, high)
    }) { index, item ->
        IconOverName(bar, index, item, palette.onAccent, palette.ink)
    }
}

@Composable
internal fun TopKeys(bar: Bar, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    TopTabs(bar, modifier.topBar(palette.background), 4.dp, mark = { key(it, palette, down = true, 42.dp) }) { index, item ->
        val ink = tabInk(bar.on(index), palette.onAccent, palette.ink)
        TabIcon(item, ink, 21.dp)
        TabWord(item, ink, 16)
    }
}

/** From one accent to the other, across [cell]. */
private fun SkinPalette.blaze(cell: Rect) = Brush.linearGradient(listOf(accent, accentAlt), cell.bottomLeft, cell.topRight)

/** Quick Picks: a drop of colour hangs from the edge above the current tab. */
@Composable
internal fun FlameBar(bar: Bar, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    PhoneBar(bar, modifier.background(palette.surface), 62.dp, mark = { cell ->
        val wide = 34.dp.toPx()
        drawRoundRect(palette.blaze(cell), Offset(cell.center.x - wide / 2, -6.dp.toPx()), Size(wide, 11.dp.toPx()), CornerRadius(6.dp.toPx()))
        drawCircle(Brush.radialGradient(listOf(palette.accent.copy(alpha = 0.20f), Color.Transparent), Offset(cell.center.x, 0f), 46.dp.toPx()), 46.dp.toPx(), Offset(cell.center.x, 0f))
    }) { index, item ->
        val on = bar.on(index)
        TabIcon(item, tabInk(on, palette.accent, palette.inkSoft), 25.dp, with(bar) { Modifier.lifts(index) })
        if (item.content == null) TabLabel(item.label, tabInk(on, palette.ink, palette.inkSoft), on, { bar.motion.labels })
    }
}

@Composable
internal fun TopFlames(bar: Bar, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    TopTabs(bar, modifier.topBar(palette.background), 6.dp, mark = { cell ->
        val high = 4.dp.toPx()
        drawRoundRect(palette.blaze(cell), Offset(cell.left + 14.dp.toPx(), cell.bottom - high - 6.dp.toPx()), Size(cell.width - 28.dp.toPx(), high), CornerRadius(high))
    }) { index, item ->
        val on = bar.on(index)
        TabIcon(item, tabInk(on, palette.accent, palette.inkSoft), 22.dp)
        TabWord(item, tabInk(on, palette.ink, palette.inkSoft), 16, bold = on)
    }
}

/** Pinboard: large symbols without names, the current one with a dot under it. */
@Composable
internal fun PinBar(bar: Bar, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    PhoneBar(bar, modifier.background(palette.background), 58.dp, mark = { cell -> if (bar.marksTab) drawCircle(palette.accent, 3.dp.toPx(), Offset(cell.center.x, cell.bottom - 8.dp.toPx())) }) { index, item ->
        TabIcon(item, tabInk(bar.on(index), palette.ink, palette.inkSoft), 28.dp, with(bar) { Modifier.lifts(index) })
    }
}

/** On top, so that the crease of an open phone runs between two columns of pins. */
@Composable
internal fun TopPins(bar: Bar, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    TopTabs(bar, modifier.topBar(palette.background), 6.dp, mark = { pill(it, palette.ink, it.width.toDp(), 46.dp, 23.dp) }) { index, item ->
        val ink = tabInk(bar.on(index), palette.background, palette.ink)
        TabIcon(item, ink, 22.dp)
        TabWord(item, ink, 16)
    }
}

/** A plain bar of icons over their names; the streaming skins' cover screen. */
@Composable
internal fun LabelledBar(bar: Bar, marker: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(if (marker) colors.surface else colors.background), 62.dp, mark = { cell ->
        val width = 36.dp.toPx()
        if (marker) drawRect(colors.primary, Offset(cell.center.x - width / 2, 0f), Size(width, 3.dp.toPx()))
        else pill(cell, colors.onBackground.copy(alpha = 0.13f), 60.dp, size.height.toDp() - 8.dp, 14.dp)
    }) { index, item ->
        IconOverName(bar, index, item, colors.onBackground, colors.onSurfaceVariant)
    }
}

/** Storybook's cover screen: a glowing dot under the current one. */
@Composable
internal fun IconBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(colors.surface), 64.dp, mark = { cell ->
        drawCircle(Brush.radialGradient(listOf(colors.primary.copy(alpha = 0.34f), Color.Transparent), cell.center, 40.dp.toPx()), 40.dp.toPx(), cell.center)
        pill(cell, colors.primary, 18.dp, 4.dp, y = size.height - 6.dp.toPx())
    }) { index, item ->
        IconOverName(bar, index, item, colors.onBackground, colors.onSurfaceVariant)
    }
}

/** Channels on a phone: the current tab's icon in a pill of the accent. */
@Composable
internal fun ChannelBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val named = { (8.5f * bar.motion.labels).dp }
    PhoneBar(bar, modifier.background(colors.surface), 66.dp, mark = { cell -> pill(cell, colors.primary, 56.dp, 30.dp, y = cell.center.y - named().toPx()) }) { index, item ->
        val on = bar.on(index)
        if (item.content != null) return@PhoneBar Box(Modifier.offset { IntOffset(0, -named().roundToPx()) }) { TabIcon(item, tabInk(on, colors.onPrimary, colors.onSurfaceVariant)) }
        Box(Modifier.size(56.dp, 30.dp), Alignment.Center) { TabIcon(item, tabInk(on, colors.onPrimary, colors.onSurfaceVariant), 22.dp, with(bar) { Modifier.lifts(index) }) }
        TabLabel(item.label, tabInk(on, colors.onBackground, colors.onSurfaceVariant), on, { bar.motion.labels })
    }
}

/** Spotlight: white symbols, the current one in a bright circle. */
@Composable
internal fun SymbolBar(bar: Bar, modifier: Modifier) {
    val named = { (8.5f * bar.motion.labels).dp }
    PhoneBar(bar, modifier.background(MaterialTheme.colorScheme.background), 66.dp, mark = { cell -> pill(cell, Color.White, 38.dp, 38.dp, y = cell.center.y - named().toPx()) }) { index, item ->
        val on = bar.on(index)
        if (item.content != null) return@PhoneBar Box(Modifier.offset { IntOffset(0, -named().roundToPx()) }) { TabIcon(item, tabInk(on, Color(0xFF0A0A0C), Color.White)) }
        Box(Modifier.size(38.dp), Alignment.Center) { TabIcon(item, tabInk(on, Color(0xFF0A0A0C), Color(0xFFD5DAE4)), 23.dp, with(bar) { Modifier.lifts(index) }) }
        TabLabel(item.label, tabInk(on, Color.White, Color(0xFFB9C2D3)), on, { bar.motion.labels })
    }
}

/** Mosaic: the current tab is a filled tile. */
@Composable
internal fun SquareBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(colors.background), 66.dp, gap = 2.dp, mark = { cell ->
        val inset = 5.dp.toPx()
        drawRoundRect(colors.primary, cell.topLeft + Offset(inset, inset), Size(cell.width - inset * 2, cell.height - inset * 2), CornerRadius(6.dp.toPx()))
    }) { index, item ->
        IconOverName(bar, index, item, colors.onPrimary, colors.onSurface)
    }
}

/** Swipe: names over a short pair of coloured lines. */
@Composable
internal fun SwipeBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(colors.background), 62.dp, mark = { cell ->
        val (width, height) = 15.dp.toPx() to 3.dp.toPx()
        val y = size.height - 5.dp.toPx()
        drawRect(colors.secondary, Offset(cell.center.x - width - 1.dp.toPx(), y), Size(width, height))
        drawRect(colors.primary, Offset(cell.center.x + 1.dp.toPx(), y), Size(width, height))
    }) { index, item ->
        IconOverName(bar, index, item, colors.onBackground, colors.onSurfaceVariant)
    }
}

/** Mixtape: large symbols on a dark bar, the current one lit from below. */
@Composable
internal fun FadeBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(Brush.verticalGradient(listOf(colors.surface, Color.Black))), 60.dp, gap = 2.dp, mark = { cell ->
        val centre = Offset(cell.center.x, size.height)
        drawCircle(Brush.radialGradient(listOf(colors.primary.copy(alpha = 0.38f), Color.Transparent), centre, 44.dp.toPx()), 44.dp.toPx(), centre)
    }) { index, item ->
        IconOverName(bar, index, item, colors.primary, colors.onSurfaceVariant, 27.dp)
    }
}

/** Binge Night unfolded: words across the top, fading into the billboard behind them. */
@Composable
internal fun HeaderTabs(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    TopTabs(
        bar,
        modifier.background(Brush.verticalGradient(0f to colors.background.copy(alpha = 0.92f), 0.6f to colors.background.copy(alpha = 0.62f), 1f to Color.Transparent)),
        mark = { cell -> pill(cell, colors.primary, 26.dp, 3.dp, y = cell.bottom - 4.dp.toPx()) },
    ) { index, item -> TabWord(item, tabInk(bar.on(index), colors.onBackground, colors.onSurfaceVariant), bold = bar.on(index)) }
}

/** Blue Hour unfolded: a centred pill of words, the current one filled. */
@Composable
internal fun PillTabs(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth().topBar(colors.background)
            .windowInsetsPadding(topBarInsets())
            .height(SkinTopBarHeight)
            .besideBarOrb(centred = true),
        Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.besideHinge(), Alignment.Center) {
        val room = maxWidth / bar.items.size
        val tabs = rememberCentredTabs(2.dp)
        Row(
            tabs.stepAside(inset = 4.dp).clip(CircleShape).background(colors.surface).padding(4.dp).selectableGroup()
                .skinBar(bar.motion, bar.items) { cell -> drawRoundRect(colors.onBackground, cell.topLeft, cell.size, CornerRadius(cell.height / 2)) },
            horizontalArrangement = tabs,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            bar.items.forEachIndexed { index, item ->
                Row(
                    with(bar) { (if (item.content != null) Modifier else Modifier.weight(1f, fill = false)).sizeIn(minWidth = 48.dp, minHeight = 48.dp).cell(index).clip(CircleShape).tab(item).padding(horizontal = if (item.content != null) 12.dp else if (room < 96.dp) 8.dp else 18.dp) },
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val ink = tabInk(bar.on(index), colors.background, colors.onBackground)
                    if (item.content != null || room >= 128.dp) TabIcon(item, ink, 20.dp)
                    if (item.content == null) TabWord(item, ink, if (room < 96.dp) 13 else 16)
                }
            }
        }
        }
    }
}

/** Channels unfolded: words on a solid bar, the current one underlined. */
@Composable
internal fun UnderlinedTabs(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    TopTabs(bar, modifier.topBar(colors.surface), mark = { cell -> drawRect(colors.primary, Offset(cell.left, size.height - 4.dp.toPx()), Size(cell.width, 4.dp.toPx())) }) { index, item ->
        TabWord(item, tabInk(bar.on(index), colors.secondary, colors.onBackground))
    }
}

@Composable
internal fun TopSymbols(bar: Bar, modifier: Modifier) {
    val base = MaterialTheme.colorScheme.background
    TopTabs(
        bar,
        modifier.background(Brush.verticalGradient(listOf(base.copy(alpha = 0.9f), base.copy(alpha = 0.55f), Color.Transparent))),
        6.dp,
        mark = { cell -> pill(cell, Color.White, cell.width.toDp(), 44.dp) },
    ) { index, item ->
        val ink = tabInk(bar.on(index), Color(0xFF0A0A0C), Color(0xFFE6EAF2))
        TabIcon(item, ink)
        TabWord(item, ink, 15)
    }
}

@Composable
internal fun TopSquares(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    TopTabs(bar, modifier.topBar(colors.background), 8.dp, mark = { cell -> pill(cell, colors.primary, cell.width.toDp(), 48.dp, 6.dp) }) { index, item ->
        val ink = tabInk(bar.on(index), colors.onPrimary, colors.onSurface)
        TabIcon(item, ink, 22.dp)
        TabWord(item, ink, 16)
    }
}

/** A ticket with a bite out of each side. */
private fun DrawScope.ticket(cell: Rect, height: Dp, color: Color, behind: Color) {
    val top = cell.center.y - height.toPx() / 2
    drawRect(color, Offset(cell.left, top), Size(cell.width, height.toPx()))
    listOf(cell.left, cell.right).forEach { drawCircle(behind, 5.dp.toPx(), Offset(it, cell.center.y)) }
}

/** Rewind: words, the current one on a yellow ticket. */
@Composable
internal fun Tickets(bar: Bar, wide: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    if (wide) {
        TopTabs(bar, modifier.topBar(colors.background), 6.dp, mark = { ticket(it, 38.dp, colors.primary, colors.background) }) { index, item ->
            TabWord(item, tabInk(bar.on(index), colors.onPrimary, colors.onBackground))
        }
    } else {
        PhoneBar(bar, modifier.background(TicketCounter), 62.dp, 46.dp, mark = { cell ->
            val inset = 6.dp.toPx()
            if (bar.marksTab) ticket(Rect(cell.left + inset, cell.top, cell.right - inset, cell.bottom), bar.motion.height(40.dp, 32.dp), colors.primary, TicketCounter)
        }) { index, item ->
            if (item.content != null) TabIcon(item, colors.onBackground)
            else TabWord(item, tabInk(bar.on(index), colors.onPrimary, colors.onBackground), if (bar.items.size > 5) 14 else 18)
        }
    }
}

private val TicketCounter = Color(0xFF04102E)

/** Storybook unfolded: a column of icons at the start. */
@Composable
internal fun Rail(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    RailColumn(bar, modifier.background(colors.surface.copy(alpha = 0.55f)), 20.dp) { cell ->
        if (bar.marksTab) drawRoundRect(colors.primary.copy(alpha = 0.22f), cell.topLeft, cell.size, CornerRadius(20.dp.toPx()))
    }
}
