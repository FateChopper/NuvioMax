package com.nuvio.app.features.themestore

import com.nuvio.app.features.profiles.CornerOrbRoom
import com.nuvio.app.features.profiles.LocalOrbInBar
import com.nuvio.app.features.profiles.OrbCorner
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.floatingNavigationBarPadding
import com.nuvio.app.core.ui.nuvioBottomNavigationBarInsets
import com.nuvio.app.foldable.glass.rememberFoldGlassReducedBySystem
import org.jetbrains.compose.resources.painterResource

// What the bars of several themes are made of: tabs, icons, names, and the three kinds of bar that hold them.

@Composable
internal fun railInsets() = skinInsets(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Start))

@Composable
internal fun topBarSides() = skinInsets(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))

/** What a top bar leaves free for the person's orb at one of its ends. A [centred] bar leaves as much on both sides. */
@Composable
internal fun Modifier.besideBarOrb(centred: Boolean = false): Modifier {
    val corner = LocalOrbInBar.current ?: return this
    return padding(
        start = if (centred || corner == OrbCorner.TopStart) CornerOrbRoom else 0.dp,
        end = if (centred || corner != OrbCorner.TopStart) CornerOrbRoom else 0.dp,
    )
}

/** What a rail leaves free above its tabs for the person's orb. */
@Composable
internal fun Modifier.belowBarOrb(): Modifier = if (LocalOrbInBar.current == null) this else padding(top = 60.dp)

@Composable
internal fun topBarInsets() = skinInsets(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))

/** Moves a centred bar into the end pane of a book, so no tab lies in the fold. */
@Composable
internal fun Modifier.besideHinge(): Modifier =
    if (SkinPosture.current() != SkinPosture.Book) this
    else fillMaxWidth().wrapContentWidth(Alignment.End).fillMaxWidth(0.5f).wrapContentWidth(Alignment.CenterHorizontally)

/** The tabs and what moves over them. */
internal class Bar(val items: List<FloatingNavigationItem>, val motion: SkinBarMotion) {
    /** The mark is on it, whether or not its page has opened yet. */
    fun on(index: Int) = index == motion.current && items.any { it.selected }

    /** False while the mark is on the profile picture, behind which most bars draw none. */
    val marksTab: Boolean get() = items.getOrNull(motion.current)?.content == null

    fun Modifier.cell(index: Int) = with(motion) { cell(index) }
    fun Modifier.lifts(index: Int) = with(motion) { lifts(index) }
}

@Composable
internal fun Modifier.tab(item: FloatingNavigationItem): Modifier =
    if (item.content != null) this // The profile picture is a tab of its own, with its long press.
    else selectable(item.selected, role = Role.Tab, onClick = item.onClick).semantics { contentDescription = item.label }

@Composable
internal fun TabIcon(item: FloatingNavigationItem, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val content = item.content
    when {
        content == null && LocalWordsOnly.current -> Unit
        content != null -> CompositionLocalProvider(LocalContentColor provides tint) { content(item.onClick) }
        item.icon != null -> Icon(item.icon, null, modifier.size(size), tint)
        item.drawable != null -> Icon(painterResource(item.drawable), null, modifier.size(size), tint)
    }
}

/** Between the tabs of a column; a phone on its side has no height to spare. */
@Composable
internal fun railGap(bar: Bar, gap: Dp): Dp =
    if (LocalWindowInfo.current.containerDpSize.height < 480.dp && bar.items.size > 3) 4.dp else gap

/** A name under an icon, which folds away with [labels]. */
@Composable
internal fun TabLabel(label: String, color: Color, on: Boolean, labels: () -> Float = { 1f }, size: Int = 11) = Text(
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

/** What a tab of a [PhoneBar] usually is: its icon over its name, both in [on] while the mark is on it. */
@Composable
internal fun IconOverName(bar: Bar, index: Int, item: FloatingNavigationItem, on: Color, off: Color, size: Dp = 24.dp) {
    val current = bar.on(index)
    val ink = tabInk(current, on, off)
    TabIcon(item, ink, size, with(bar) { Modifier.lifts(index) })
    if (item.content == null) TabLabel(item.label, ink, current, { bar.motion.labels })
}

@Composable
internal fun tabInk(selected: Boolean, on: Color, off: Color): Color = animateColorAsState(if (selected) on else off, label = "skin_tab").value

/** Draws a rounded mark around the middle of [cell]. */
internal fun DrawScope.pill(cell: Rect, color: Color, width: Dp, height: Dp, corner: Dp = height / 2, y: Float = cell.center.y) {
    val size = Size(minOf(width.toPx(), cell.width), height.toPx())
    drawRoundRect(color, Offset(cell.center.x - size.width / 2, y - size.height / 2), size, CornerRadius(corner.toPx()))
}

@Composable
internal fun Modifier.floatingBar(): Modifier =
    besideHinge().padding(if (LocalSkinPreview.current) PaddingValues(12.dp) else floatingNavigationBarPadding())

@Composable
internal fun Modifier.bottomBarInsets() = padding(skinInsets(nuvioBottomNavigationBarInsets()).asPaddingValues())

/** A bar along the bottom of a phone. It gets lower without its names, and [mark] slides behind its tabs. */
@Composable
internal fun PhoneBar(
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

/** The ground of a top bar. Over a scene it fades out below the words, so that bar and page are one picture; rows pass under it. */
@Composable
internal fun Modifier.topBar(color: Color): Modifier =
    if (LocalSkin.current.scene == null || rememberFoldGlassReducedBySystem()) background(color)
    else background(Brush.verticalGradient(0f to color.copy(alpha = 0.92f), 0.82f to color.copy(alpha = 0.88f), 1f to Color.Transparent))

/** Set where there is no room for an icon beside each word. */
private val LocalWordsOnly = compositionLocalOf { false }

/** The tabs from the start, and the profile at the far end if it is the last of them. */
private class TabsThenProfile(override val spacing: Dp, private val profileLast: Boolean) : Arrangement.Horizontal {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, layoutDirection: LayoutDirection, outPositions: IntArray) {
        var at = 0
        sizes.forEachIndexed { index, size ->
            val start = if (profileLast && index == sizes.lastIndex) maxOf(at, totalSize - size) else at
            outPositions[index] = if (layoutDirection == LayoutDirection.Ltr) start else totalSize - start - size
            at = start + size + spacing.roundToPx()
        }
    }
}

/** Tabs across the top of a wide page, the profile at the end. [mark] slides behind them. */
@Composable
internal fun TopTabs(bar: Bar, modifier: Modifier, spacing: Dp = 0.dp, mark: DrawScope.(Rect) -> Unit, tab: @Composable (index: Int, item: FloatingNavigationItem) -> Unit) = Row(
    modifier.fillMaxWidth().windowInsetsPadding(topBarInsets()).height(SkinTopBarHeight).besideBarOrb().padding(horizontal = 20.dp).selectableGroup()
        .skinBar(bar.motion, bar.items) { if (bar.marksTab) mark(it) },
    remember(spacing, bar.items.lastOrNull()?.content != null) { TabsThenProfile(spacing, bar.items.lastOrNull()?.content != null) },
    Alignment.CenterVertically,
) {
    val tight = LocalWindowInfo.current.containerDpSize.width / bar.items.size < 125.dp
    bar.items.forEachIndexed { index, item ->
        Row(
            // The profile is measured first, and the words share what is left.
            with(bar) { (if (item.content != null) Modifier else Modifier.weight(1f, fill = false)).heightIn(min = 48.dp).cell(index).tab(item).padding(horizontal = if (tight) 9.dp else 14.dp) },
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            if (item.content != null) TabIcon(item, MaterialTheme.colorScheme.onBackground)
            else CompositionLocalProvider(LocalWordsOnly provides tight) { tab(index, item) }
        }
    }
}

@Composable
internal fun TabWord(item: FloatingNavigationItem, ink: Color, size: Int = 18, bold: Boolean = true) =
    Text(item.label, color = ink, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)

/** Icons over their names down the side of a wide page. [mark] slides behind them, and each answers a touch in a shape of [corner]. */
@Composable
internal fun RailColumn(bar: Bar, modifier: Modifier, corner: Dp, mark: DrawScope.(Rect) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxHeight().windowInsetsPadding(railInsets()).belowBarOrb().width(SkinRailWidth).selectableGroup().skinBar(bar.motion, bar.items, Orientation.Vertical, mark),
        Arrangement.spacedBy(railGap(bar, 14.dp), Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        bar.items.forEachIndexed { index, item ->
            Column(
                with(bar) { Modifier.weight(1f, fill = false).size(72.dp, 64.dp).cell(index).clip(RoundedCornerShape(corner)).tab(item) },
                Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                val ink = tabInk(bar.on(index), colors.onBackground, colors.onSurfaceVariant)
                TabIcon(item, ink, 26.dp, with(bar) { Modifier.lifts(index) })
                if (item.content == null) TabLabel(item.label, ink, bar.on(index))
            }
        }
    }
}
