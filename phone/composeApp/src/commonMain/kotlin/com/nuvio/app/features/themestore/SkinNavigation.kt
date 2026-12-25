package com.nuvio.app.features.themestore

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import com.nuvio.app.core.ui.NuvioNavBarScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.floatingNavigationBarPadding
import com.nuvio.app.core.ui.nuvioBottomNavigationBarInsets
import com.nuvio.app.foldable.glass.rememberFoldGlassReducedBySystem
import com.nuvio.app.foldable.glass.FoldGlassSurface
import com.nuvio.app.foldable.glass.FoldGlassTokens
import dev.chrisbanes.haze.HazeState
import org.jetbrains.compose.resources.painterResource

/** Where a skin's navigation goes in the window. */
internal enum class SkinNavigationPlace { FloatingBottom, Bottom, Top, Start }

internal fun SkinNavigationKind.place(wide: Boolean): SkinNavigationPlace? = when (this) {
    SkinNavigationKind.Dock -> null
    SkinNavigationKind.SplitCapsule, SkinNavigationKind.Bubbles -> SkinNavigationPlace.FloatingBottom
    SkinNavigationKind.HeaderTabs, SkinNavigationKind.PillTabs, SkinNavigationKind.ChannelBar,
    SkinNavigationKind.Symbols, SkinNavigationKind.Squares, SkinNavigationKind.Tickets,
    -> if (wide) SkinNavigationPlace.Top else SkinNavigationPlace.Bottom
    SkinNavigationKind.Rail, SkinNavigationKind.SwipeBar, SkinNavigationKind.FadeBar -> if (wide) SkinNavigationPlace.Start else SkinNavigationPlace.Bottom
    SkinNavigationKind.GlossyButtons, SkinNavigationKind.RoundButtons -> SkinNavigationPlace.Bottom
}

/** The height of a top bar below the status bar, and the width of a rail beside the cutout. */
internal val SkinTopBarHeight = 64.dp
private val SkinRailWidth = 88.dp

/** How far a top bar reaches over a Home that draws under it, status bar left out. */
internal val LocalSkinTopBar = staticCompositionLocalOf { 0.dp }

@Composable
internal fun skinRailWidth(): Dp {
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    return SkinRailWidth + with(railInsets().asPaddingValues()) { calculateLeftPadding(direction) + calculateRightPadding(direction) }
}

@Composable
private fun railInsets() = skinInsets(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Start))

@Composable
private fun topBarInsets() = skinInsets(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))

/** Moves a centred bar into the end pane of a book, so no tab lies in the fold. */
@Composable
private fun Modifier.besideHinge(): Modifier =
    if (SkinPosture.current() != SkinPosture.Book) this
    else fillMaxWidth().wrapContentWidth(Alignment.End).fillMaxWidth(0.5f).wrapContentWidth(Alignment.CenterHorizontally)

/** The tabs of the app as [kind] shows them. [items] are the dock's; [hazeState] is what a glass bar floats over. */
@Composable
internal fun SkinNavigation(
    kind: SkinNavigationKind,
    items: List<FloatingNavigationItem>,
    wide: Boolean,
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    scrollState: NuvioNavBarScrollState? = null,
) {
    if (kind == SkinNavigationKind.Dock || items.isEmpty()) return
    val bar = Bar(items, rememberSkinBarMotion(items, scrollState))
    when (kind) {
        SkinNavigationKind.Dock -> Unit
        SkinNavigationKind.SplitCapsule -> SplitCapsule(items, scrollState, hazeState, modifier)
        SkinNavigationKind.HeaderTabs -> if (wide) HeaderTabs(bar, modifier) else LabelledBar(bar, marker = false, modifier)
        SkinNavigationKind.PillTabs -> if (wide) PillTabs(bar, modifier) else LabelledBar(bar, marker = true, modifier)
        SkinNavigationKind.Rail -> if (wide) Rail(bar, modifier) else IconBar(bar, modifier)
        SkinNavigationKind.GlossyButtons -> GlossyButtons(bar, wide, modifier)
        SkinNavigationKind.RoundButtons -> RoundButtons(bar, wide, modifier)
        SkinNavigationKind.ChannelBar -> if (wide) UnderlinedTabs(bar, modifier) else ChannelBar(bar, modifier)
        SkinNavigationKind.Symbols -> if (wide) TopSymbols(bar, modifier) else SymbolBar(bar, modifier)
        SkinNavigationKind.Squares -> if (wide) TopSquares(bar, modifier) else SquareBar(bar, modifier)
        SkinNavigationKind.SwipeBar -> if (wide) Rail(bar, modifier) else SwipeBar(bar, modifier)
        SkinNavigationKind.FadeBar -> if (wide) Rail(bar, modifier) else FadeBar(bar, modifier)
        SkinNavigationKind.Tickets -> Tickets(bar, wide, modifier)
        SkinNavigationKind.Bubbles -> BubbleButtons(bar, wide, modifier)
    }
}

/** The tabs and what moves over them. */
private class Bar(val items: List<FloatingNavigationItem>, val motion: SkinBarMotion) {
    /** The mark is on it, whether or not its page has opened yet. */
    fun on(index: Int) = index == motion.current && items.any { it.selected }

    fun Modifier.cell(index: Int) = with(motion) { cell(index) }
    fun Modifier.lifts(index: Int) = with(motion) { lifts(index) }
}

@Composable
private fun Modifier.tab(item: FloatingNavigationItem): Modifier =
    if (item.content != null) this // The profile picture is a tab of its own, with its long press.
    else selectable(item.selected, role = Role.Tab, onClick = item.onClick).semantics { contentDescription = item.label }

@Composable
private fun TabIcon(item: FloatingNavigationItem, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val content = item.content
    when {
        content != null -> CompositionLocalProvider(LocalContentColor provides tint) { content(item.onClick) }
        item.icon != null -> Icon(item.icon, null, modifier.size(size), tint)
        item.drawable != null -> Icon(painterResource(item.drawable), null, modifier.size(size), tint)
    }
}

/** A name under an icon, which folds away with [labels]. */
@Composable
private fun TabLabel(label: String, color: Color, on: Boolean, labels: () -> Float = { 1f }, size: Int = 11) = Text(
    label,
    Modifier.heightOf { ((size + 3) * labels()).dp }.graphicsLayer { alpha = (labels() * 2f - 1f).coerceIn(0f, 1f) },
    color = color,
    fontSize = size.sp,
    lineHeight = (size + 3).sp,
    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
    maxLines = 1,
    softWrap = false,
    overflow = TextOverflow.Visible,
    style = MaterialTheme.typography.labelMedium,
)

@Composable
private fun tabInk(selected: Boolean, on: Color, off: Color): Color = animateColorAsState(if (selected) on else off, label = "skin_tab").value

/** Draws a rounded mark around the middle of [cell]. */
private fun DrawScope.pill(cell: Rect, color: Color, width: Dp, height: Dp, corner: Dp = height / 2, y: Float = cell.center.y) {
    val size = Size(minOf(width.toPx(), cell.width), height.toPx())
    drawRoundRect(color, Offset(cell.center.x - size.width / 2, y - size.height / 2), size, CornerRadius(corner.toPx()))
}

/** Liquid Glass: a floating capsule, with search in a bubble of its own. */
@Composable
private fun SplitCapsule(items: List<FloatingNavigationItem>, scrollState: NuvioNavBarScrollState?, hazeState: HazeState?, modifier: Modifier) {
    val search = items.getOrNull(1)
    val bar = items.filter { it !== search }.let { Bar(it, rememberSkinBarMotion(it, scrollState)) }
    val height = { bar.motion.height(64.dp, 52.dp) }
    val shown = tabInk(bar.items.any { it.selected }, Color.White.copy(alpha = 0.24f), Color.Transparent)
    Row(
        modifier.besideHinge().padding(if (LocalSkinPreview.current) androidx.compose.foundation.layout.PaddingValues(12.dp) else floatingNavigationBarPadding())
            .widthIn(max = 460.dp).fillMaxWidth().sidesOf { 4.dp + 30.dp * (1f - bar.motion.labels) }.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FoldGlassSurface(FoldGlassTokens.E2, hazeState, Modifier.weight(1f).heightOf(height)) {
            Row(Modifier.fillMaxSize().padding(5.dp).skinBar(bar.motion, bar.items) { cell -> drawRoundRect(shown, cell.topLeft, cell.size, CornerRadius(cell.height / 2)) }) {
                bar.items.forEachIndexed { index, item ->
                    with(bar) {
                        Column(
                            Modifier.weight(1f).fillMaxHeight().cell(index).clip(CircleShape).tab(item),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            TabIcon(item, Color.White, modifier = Modifier.lifts(index))
                            if (item.content == null) TabLabel(item.label, Color.White, on(index), { bar.motion.labels })
                        }
                    }
                }
            }
        }
        if (search != null) {
            FoldGlassSurface(FoldGlassTokens.E2, hazeState, Modifier.squareOf(height)) {
                val fill = tabInk(search.selected, Color.White.copy(alpha = 0.24f), Color.Transparent)
                Box(Modifier.fillMaxSize().padding(5.dp).clip(CircleShape).background(fill).tab(search), Alignment.Center) {
                    TabIcon(search, Color.White, 26.dp)
                }
            }
        }
    }
}

@Composable
private fun Modifier.bottomBarInsets() = padding(skinInsets(nuvioBottomNavigationBarInsets()).asPaddingValues())

/** A bar along the bottom of a phone. It gets lower without its names, and [mark] slides behind its tabs. */
@Composable
private fun PhoneBar(
    bar: Bar,
    modifier: Modifier,
    height: Dp,
    small: Dp = 50.dp,
    gap: Dp = 3.dp,
    mark: DrawScope.(Rect) -> Unit,
    tab: @Composable (index: Int, item: FloatingNavigationItem) -> Unit,
) {
    // Touches on the bar itself never reach the page below it.
    Row(modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }.bottomBarInsets().heightOf { bar.motion.height(height, small) }.selectableGroup().skinBar(bar.motion, bar.items, mark = mark)) {
        bar.items.forEachIndexed { index, item ->
            Column(
                with(bar) { Modifier.weight(1f).fillMaxHeight().cell(index).tab(item) },
                remember(bar.motion, gap) { FoldingGap(bar.motion, gap) },
                Alignment.CenterHorizontally,
            ) { tab(index, item) }
        }
    }
}

/** A plain bar of icons over their names; the streaming skins' cover screen. */
@Composable
private fun LabelledBar(bar: Bar, marker: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(if (marker) colors.surface else colors.background), 62.dp, mark = { cell ->
        val width = 36.dp.toPx()
        if (marker) drawRect(colors.primary, Offset(cell.center.x - width / 2, 0f), Size(width, 3.dp.toPx()))
        else pill(cell, colors.onBackground.copy(alpha = 0.13f), 60.dp, size.height.toDp() - 8.dp, 14.dp)
    }) { index, item ->
        val on = bar.on(index)
        val ink = tabInk(on, colors.onBackground, colors.onSurfaceVariant)
        TabIcon(item, ink, modifier = with(bar) { Modifier.lifts(index) })
        if (item.content == null) TabLabel(item.label, ink, on, { bar.motion.labels })
    }
}

/** Storybook's cover screen: a glowing dot under the current one. */
@Composable
private fun IconBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(colors.surface), 64.dp, mark = { cell ->
        drawCircle(Brush.radialGradient(listOf(colors.primary.copy(alpha = 0.34f), Color.Transparent), cell.center, 40.dp.toPx()), 40.dp.toPx(), cell.center)
        pill(cell, colors.primary, 18.dp, 4.dp, y = size.height - 6.dp.toPx())
    }) { index, item ->
        val on = bar.on(index)
        val ink = tabInk(on, colors.onBackground, colors.onSurfaceVariant)
        TabIcon(item, ink, modifier = with(bar) { Modifier.lifts(index) })
        if (item.content == null) TabLabel(item.label, ink, on, { bar.motion.labels })
    }
}

/** Channels on a phone: the current tab's icon in a pill of the accent. */
@Composable
private fun ChannelBar(bar: Bar, modifier: Modifier) {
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
private fun SymbolBar(bar: Bar, modifier: Modifier) {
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
private fun SquareBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(colors.background), 66.dp, gap = 2.dp, mark = { cell ->
        val inset = 5.dp.toPx()
        drawRoundRect(colors.primary, cell.topLeft + Offset(inset, inset), Size(cell.width - inset * 2, cell.height - inset * 2), CornerRadius(6.dp.toPx()))
    }) { index, item ->
        val on = bar.on(index)
        val ink = tabInk(on, colors.onPrimary, colors.onSurface)
        TabIcon(item, ink, modifier = with(bar) { Modifier.lifts(index) })
        if (item.content == null) TabLabel(item.label, ink, on, { bar.motion.labels })
    }
}

/** Swipe: names over a short pair of coloured lines. */
@Composable
private fun SwipeBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(colors.background), 62.dp, mark = { cell ->
        val (width, height) = 15.dp.toPx() to 3.dp.toPx()
        val y = size.height - 5.dp.toPx()
        drawRect(colors.secondary, Offset(cell.center.x - width - 1.dp.toPx(), y), Size(width, height))
        drawRect(colors.primary, Offset(cell.center.x + 1.dp.toPx(), y), Size(width, height))
    }) { index, item ->
        val on = bar.on(index)
        val ink = tabInk(on, colors.onBackground, colors.onSurfaceVariant)
        TabIcon(item, ink, modifier = with(bar) { Modifier.lifts(index) })
        if (item.content == null) TabLabel(item.label, ink, on, { bar.motion.labels })
    }
}

/** Mixtape: large symbols on a dark bar, the current one lit from below. */
@Composable
private fun FadeBar(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    PhoneBar(bar, modifier.background(Brush.verticalGradient(listOf(colors.surface, Color.Black))), 60.dp, gap = 2.dp, mark = { cell ->
        val centre = Offset(cell.center.x, size.height)
        drawCircle(Brush.radialGradient(listOf(colors.primary.copy(alpha = 0.38f), Color.Transparent), centre, 44.dp.toPx()), 44.dp.toPx(), centre)
    }) { index, item ->
        val on = bar.on(index)
        val ink = tabInk(on, colors.primary, colors.onSurfaceVariant)
        TabIcon(item, ink, 27.dp, with(bar) { Modifier.lifts(index) })
        if (item.content == null) TabLabel(item.label, ink, on, { bar.motion.labels })
    }
}

/** The ground of a top bar. Over a scene it fades out below the words, so that bar and page are one picture; rows pass under it. */
@Composable
private fun Modifier.topBar(color: Color): Modifier =
    if (LocalSkin.current.scene == null || rememberFoldGlassReducedBySystem()) background(color)
    else background(Brush.verticalGradient(0f to color.copy(alpha = 0.92f), 0.82f to color.copy(alpha = 0.88f), 1f to Color.Transparent))

/** Tabs across the top of a wide page, the profile at the end. [mark] slides behind them. */
@Composable
private fun TopTabs(bar: Bar, modifier: Modifier, spacing: Dp = 0.dp, mark: DrawScope.(Rect) -> Unit, tab: @Composable (index: Int, item: FloatingNavigationItem) -> Unit) = Row(
    modifier.fillMaxWidth().windowInsetsPadding(topBarInsets()).height(SkinTopBarHeight).padding(horizontal = 20.dp).selectableGroup()
        .skinBar(bar.motion, bar.items) { if (bar.items.getOrNull(bar.motion.current)?.content == null) mark(it) },
    Arrangement.spacedBy(spacing),
    Alignment.CenterVertically,
) {
    bar.items.forEachIndexed { index, item ->
        if (item.content != null) Spacer(Modifier.weight(1f))
        Row(
            with(bar) { Modifier.heightIn(min = 48.dp).cell(index).tab(item).padding(horizontal = 14.dp) },
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) { if (item.content != null) TabIcon(item, MaterialTheme.colorScheme.onBackground) else tab(index, item) }
    }
}

@Composable
private fun TabWord(item: FloatingNavigationItem, ink: Color, size: Int = 18, bold: Boolean = true) =
    Text(item.label, color = ink, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 1, softWrap = false, style = MaterialTheme.typography.titleMedium)

/** Binge Night unfolded: words across the top, fading into the billboard behind them. */
@Composable
private fun HeaderTabs(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    TopTabs(
        bar,
        modifier.background(Brush.verticalGradient(0f to colors.background.copy(alpha = 0.92f), 0.6f to colors.background.copy(alpha = 0.62f), 1f to Color.Transparent)),
        mark = { cell -> pill(cell, colors.primary, 26.dp, 3.dp, y = cell.bottom - 4.dp.toPx()) },
    ) { index, item -> TabWord(item, tabInk(bar.on(index), colors.onBackground, colors.onSurfaceVariant), bold = bar.on(index)) }
}

/** Blue Hour unfolded: a centred pill of words, the current one filled. */
@Composable
private fun PillTabs(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth().topBar(colors.background)
            .windowInsetsPadding(topBarInsets())
            .height(SkinTopBarHeight),
        Alignment.Center,
    ) {
        Row(
            Modifier.besideHinge().clip(CircleShape).background(colors.surface).padding(4.dp).selectableGroup()
                .skinBar(bar.motion, bar.items) { cell -> drawRoundRect(colors.onBackground, cell.topLeft, cell.size, CornerRadius(cell.height / 2)) },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            bar.items.forEachIndexed { index, item ->
                Row(
                    with(bar) { Modifier.heightIn(min = 48.dp).cell(index).clip(CircleShape).tab(item).padding(horizontal = if (item.content == null) 18.dp else 12.dp) },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val ink = tabInk(bar.on(index), colors.background, colors.onBackground)
                    TabIcon(item, ink, 20.dp)
                    if (item.content == null) TabWord(item, ink, 16)
                }
            }
        }
    }
}

/** Channels unfolded: words on a solid bar, the current one underlined. */
@Composable
private fun UnderlinedTabs(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    TopTabs(bar, modifier.topBar(colors.surface), mark = { cell -> drawRect(colors.primary, Offset(cell.left, size.height - 4.dp.toPx()), Size(cell.width, 4.dp.toPx())) }) { index, item ->
        TabWord(item, tabInk(bar.on(index), colors.secondary, colors.onBackground))
    }
}

@Composable
private fun TopSymbols(bar: Bar, modifier: Modifier) {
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
private fun TopSquares(bar: Bar, modifier: Modifier) {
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
private fun Tickets(bar: Bar, wide: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    if (wide) {
        TopTabs(bar, modifier.topBar(colors.background), 6.dp, mark = { ticket(it, 38.dp, colors.primary, colors.background) }) { index, item ->
            TabWord(item, tabInk(bar.on(index), colors.onPrimary, colors.onBackground))
        }
    } else {
        PhoneBar(bar, modifier.background(TicketCounter), 62.dp, 46.dp, mark = { cell ->
            val inset = 6.dp.toPx()
            if (bar.items.getOrNull(bar.motion.current)?.content == null) ticket(Rect(cell.left + inset, cell.top, cell.right - inset, cell.bottom), bar.motion.height(40.dp, 32.dp), colors.primary, TicketCounter)
        }) { index, item ->
            if (item.content != null) TabIcon(item, colors.onBackground) else TabWord(item, tabInk(bar.on(index), colors.onPrimary, colors.onBackground))
        }
    }
}

private val TicketCounter = Color(0xFF04102E)

/** Storybook unfolded: a column of icons at the start. */
@Composable
private fun Rail(bar: Bar, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxHeight().background(colors.surface.copy(alpha = 0.55f)).windowInsetsPadding(railInsets())
            .width(SkinRailWidth).selectableGroup().skinBar(bar.motion, bar.items, Orientation.Vertical) { cell ->
                if (bar.items.getOrNull(bar.motion.current)?.content == null) drawRoundRect(colors.primary.copy(alpha = 0.22f), cell.topLeft, cell.size, CornerRadius(20.dp.toPx()))
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        bar.items.forEachIndexed { index, item ->
            Column(
                with(bar) { Modifier.size(72.dp, 64.dp).cell(index).clip(RoundedCornerShape(20.dp)).tab(item) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                val ink = tabInk(bar.on(index), colors.onBackground, colors.onSurfaceVariant)
                TabIcon(item, ink, 26.dp, with(bar) { Modifier.lifts(index) })
                if (item.content == null) TabLabel(item.label, ink, bar.on(index))
            }
        }
    }
}

/** Plaza: big round buttons with a shine, on a shelf along the bottom. */
@Composable
private fun GlossyButtons(bar: Bar, wide: Boolean, modifier: Modifier) {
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
private fun BubbleButtons(bar: Bar, wide: Boolean, modifier: Modifier) {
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
private fun RoundButtons(bar: Bar, wide: Boolean, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    val side = { bar.motion.height(52.dp, 44.dp) }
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
        Box(Modifier.squareOf(side).padding(3.dp).background(palette.background, CircleShape).padding(1.dp).background(palette.card, CircleShape).clip(CircleShape).tab(item), Alignment.Center) {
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
    Row(
        Modifier.selectableGroup().skinBar(bar.motion, bar.items) { cell -> mark(Offset(cell.center.x, cell.top + side().toPx() / 2)) },
        horizontalArrangement = Arrangement.spacedBy(if (wide) 26.dp else 10.dp),
    ) {
        bar.items.forEachIndexed { index, item ->
            Column(
                with(bar) { Modifier.widthIn(min = 56.dp).cell(index) },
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
