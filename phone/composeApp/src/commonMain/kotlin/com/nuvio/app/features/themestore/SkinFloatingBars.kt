package com.nuvio.app.features.themestore

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.NuvioNavBarScrollState
import com.nuvio.app.foldable.glass.FoldGlassSurface
import com.nuvio.app.foldable.glass.FoldGlassTokens
import com.nuvio.app.foldable.motion.FoldMotion
import dev.chrisbanes.haze.HazeState

// Bars that float over the page.

/** Liquid Glass: a floating capsule, with search in a bubble of its own. */
@Composable
internal fun SplitCapsule(items: List<FloatingNavigationItem>, scrollState: NuvioNavBarScrollState?, hazeState: HazeState?, modifier: Modifier) {
    val search = items.firstOrNull { it.isSearch }
    val bar = items.filter { it !== search }.let { Bar(it, rememberSkinBarMotion(it, scrollState)) }
    val height = { bar.motion.height(64.dp, 52.dp) }
    val shown = tabInk(bar.items.any { it.selected }, Color.White.copy(alpha = 0.24f), Color.Transparent)
    val tabs = rememberCentredTabs(0.dp)
    Row(
        modifier.floatingBar()
            .widthIn(max = 460.dp).fillMaxWidth().sidesOf { 4.dp + (if (bar.items.size > 4) 14.dp else 30.dp) * (1f - bar.motion.labels) }
            .then(tabs.stepAside(inset = 5.dp)).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FoldGlassSurface(FoldGlassTokens.E2, hazeState, Modifier.weight(1f).heightOf(height)) {
            Row(Modifier.fillMaxSize().padding(5.dp).skinBar(bar.motion, bar.items) { cell -> drawRoundRect(shown, cell.topLeft, cell.size, CornerRadius(cell.height / 2)) }, tabs) {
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

/** Open Air: a pane of milky glass in front of the page; the current tab is a brighter place in it. */
@Composable
internal fun OrnamentBar(bar: Bar, modifier: Modifier) {
    Row(
        modifier.floatingBar().widthIn(max = 400.dp).fillMaxWidth().sidesOf { if (bar.items.size > 5) 4.dp else 8.dp + 30.dp * (1f - bar.motion.labels) }.heightOf { bar.motion.height(60.dp, 50.dp) }
            .shadow(14.dp, CircleShape).background(OrnamentGround, CircleShape).border(1.dp, PaneEdge, CircleShape).padding(6.dp).selectableGroup()
            .skinBar(bar.motion, bar.items) { cell -> if (bar.marksTab) drawRoundRect(Color(0x47FFFFFF), cell.topLeft, cell.size, CornerRadius(cell.height / 2)) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        bar.items.forEachIndexed { index, item ->
            Column(with(bar) { Modifier.weight(1f).fillMaxHeight().cell(index).clip(CircleShape).tab(item) }, Arrangement.Center, Alignment.CenterHorizontally) {
                TabIcon(item, Color.White, 23.dp, with(bar) { Modifier.lifts(index) })
                if (item.content == null) TabLabel(item.label, Color.White, bar.on(index), { bar.motion.labels })
            }
        }
    }
}

@Composable
internal fun OrnamentColumn(bar: Bar, modifier: Modifier) {
    val live = LocalSkinLive.current
    Box(modifier.fillMaxHeight().windowInsetsPadding(railInsets()).belowBarOrb().width(SkinRailWidth), Alignment.Center) {
        Column(
            Modifier.graphicsLayer {
                cameraDistance = 10f * density
                rotationY = 14f + live.tiltX * 6f
            }.shadow(14.dp, RoundedCornerShape(36.dp)).background(OrnamentGround, RoundedCornerShape(36.dp)).border(1.dp, PaneEdge, RoundedCornerShape(36.dp)).padding(7.dp).width(58.dp).selectableGroup()
                .skinBar(bar.motion, bar.items, Orientation.Vertical) { cell -> if (bar.marksTab) drawRoundRect(Color(0x47FFFFFF), cell.topLeft, cell.size, CornerRadius(cell.width / 2)) },
            Arrangement.spacedBy(railGap(bar, 8.dp)),
            Alignment.CenterHorizontally,
        ) {
            bar.items.forEachIndexed { index, item ->
                Box(with(bar) { Modifier.weight(1f, fill = false).size(58.dp).cell(index).clip(CircleShape).tab(item) }, Alignment.Center) { TabIcon(item, Color.White, 26.dp) }
            }
        }
    }
}

private val CapsuleGround = Color(0xE61B1B1D)

/** Screening: a small dark capsule. Only the current tab says its name, on a white pill that stretches to fit it. */
@Composable
internal fun Capsule(bar: Bar, modifier: Modifier) {
    val many = bar.items.size > 5
    Row(
        modifier.floatingBar().widthIn(max = 420.dp).fillMaxWidth().sidesOf { if (many) 2.dp else 10.dp + 26.dp * (1f - bar.motion.labels) }.heightOf { bar.motion.height(60.dp, 50.dp) }
            .shadow(12.dp, CircleShape).background(CapsuleGround, CircleShape).border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape).padding(5.dp).selectableGroup()
            .skinBar(bar.motion, bar.items) { cell -> if (bar.marksTab) drawRoundRect(Color(0xFFF5F5F7), cell.topLeft, cell.size, CornerRadius(cell.height / 2)) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        bar.items.forEachIndexed { index, item ->
            val on = bar.on(index) && item.content == null
            val share by animateFloatAsState(if (on) { if (many) 1.5f else 1.9f } else 1f, FoldMotion.travel(), label = "skin_capsule")
            val ink = tabInk(on, Color(0xFF0B0B0C), Color(0xFFF5F5F7))
            Row(
                with(bar) { Modifier.weight(share).fillMaxHeight().cell(index).clip(CircleShape).tab(item) },
                Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                Alignment.CenterVertically,
            ) {
                TabIcon(item, ink, 23.dp)
                if (on) TabWord(item, ink, 14)
            }
        }
    }
}

/** Screening unfolded: the capsule stands upright beside the page. */
@Composable
internal fun CapsuleColumn(bar: Bar, modifier: Modifier) {
    Box(modifier.fillMaxHeight().windowInsetsPadding(railInsets()).belowBarOrb().width(SkinRailWidth), Alignment.Center) {
        Column(
            Modifier.shadow(12.dp, CircleShape).background(CapsuleGround, CircleShape).border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape).padding(6.dp).width(52.dp).selectableGroup()
                .skinBar(bar.motion, bar.items, Orientation.Vertical) { cell -> if (bar.marksTab) drawRoundRect(Color(0xFFF5F5F7), cell.topLeft, cell.size, CornerRadius(cell.width / 2)) },
            Arrangement.spacedBy(railGap(bar, 8.dp)),
            Alignment.CenterHorizontally,
        ) {
            bar.items.forEachIndexed { index, item ->
                Box(with(bar) { Modifier.weight(1f, fill = false).size(52.dp).cell(index).clip(CircleShape).tab(item) }, Alignment.Center) {
                    TabIcon(item, tabInk(bar.on(index) && item.content == null, Color(0xFF0B0B0C), Color(0xFFF5F5F7)), 24.dp)
                }
            }
        }
    }
}

/** Tonal: a floating toolbar with search as the button beside it; upright at the start of a wide page. */
@Composable
internal fun Toolbar(items: List<FloatingNavigationItem>, wide: Boolean, scrollState: NuvioNavBarScrollState?, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val search = items.firstOrNull { it.isSearch }
    val bar = items.filter { it !== search }.let { Bar(it, rememberSkinBarMotion(it, scrollState)) }
    val pill = tabInk(bar.items.any { it.selected && it.content == null }, colors.primary, Color.Transparent)
    val button: @Composable (Modifier) -> Unit = { side ->
        if (search != null) {
            // The square turns round while its page is open.
            val corner by animateFloatAsState(if (search.selected) 0.5f else 0.32f, FoldMotion.travel(), label = "skin_tonal_search")
            val shape = RoundedCornerShape(percent = (corner * 100).toInt())
            Box(
                side.shadow(6.dp, shape).background(tabInk(search.selected, colors.primary, colors.secondary), shape).clip(shape).tab(search),
                Alignment.Center,
            ) { TabIcon(search, tabInk(search.selected, colors.onPrimary, colors.onSecondary), 26.dp) }
        }
    }
    val tabs: @Composable (Modifier) -> Unit = { cell ->
        bar.items.forEachIndexed { index, item ->
            Box(with(bar) { cell.cell(index).clip(CircleShape).tab(item) }, Alignment.Center) {
                TabIcon(item, tabInk(bar.on(index) && item.content == null, colors.onPrimary, colors.onSurface), 24.dp, with(bar) { Modifier.lifts(index) })
            }
        }
    }
    if (wide) {
        Column(
            modifier.fillMaxHeight().windowInsetsPadding(railInsets()).belowBarOrb().width(SkinRailWidth),
            Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            button(Modifier.size(60.dp))
            Column(
                Modifier.shadow(4.dp, CircleShape).background(colors.surfaceVariant, CircleShape).padding(7.dp).width(50.dp).selectableGroup()
                    .skinBar(bar.motion, bar.items, Orientation.Vertical) { drawRoundRect(pill, it.topLeft, it.size, CornerRadius(it.width / 2)) },
                Arrangement.spacedBy(railGap(bar, 8.dp)),
                Alignment.CenterHorizontally,
            ) { tabs(Modifier.weight(1f, fill = false).size(50.dp, 58.dp)) }
        }
    } else {
        val height = { bar.motion.height(64.dp, 54.dp) }
        Row(
            modifier.floatingBar().padding(horizontal = 8.dp),
            Arrangement.spacedBy(10.dp),
            Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f, fill = false).heightOf(height).shadow(6.dp, CircleShape).background(colors.surfaceVariant, CircleShape).padding(7.dp).selectableGroup()
                    .skinBar(bar.motion, bar.items) { drawRoundRect(pill, it.topLeft, it.size, CornerRadius(it.height / 2)) },
            ) { tabs(Modifier.weight(1f, fill = false).width(74.dp).fillMaxHeight()) }
            button(Modifier.squareOf(height))
        }
    }
}
