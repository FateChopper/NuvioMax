package com.nuvio.app.features.themestore

import androidx.compose.ui.platform.LocalLayoutDirection
import com.nuvio.app.core.ui.NuvioNavBarScrollState
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.FloatingNavigationItem
import dev.chrisbanes.haze.HazeState

internal fun SkinNavigationKind.place(wide: Boolean): SkinNavigationPlace? = if (wide) this.wide else narrow

/** What a page leaves free for the bar at the bottom. */
internal fun SkinNavigationKind.barHeight(): Dp = high

/** The height of a top bar below the status bar, and the width of a rail beside the cutout. */
internal val SkinTopBarHeight = 64.dp
internal val SkinRailWidth = 88.dp

/** How far a top bar reaches over a Home that draws under it, status bar left out. */
internal val LocalSkinTopBar = staticCompositionLocalOf { 0.dp }

@Composable
internal fun skinRailWidth(): Dp {
    val direction = LocalLayoutDirection.current
    return SkinRailWidth + with(railInsets().asPaddingValues()) { calculateLeftPadding(direction) + calculateRightPadding(direction) }
}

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
        SkinNavigationKind.Capsule -> if (wide) CapsuleColumn(bar, modifier) else Capsule(bar, modifier)
        SkinNavigationKind.Frame -> if (wide) TopFrames(bar, modifier) else FrameBar(bar, modifier)
        SkinNavigationKind.Bump -> if (wide) TopGreens(bar, modifier) else BumpBar(bar, modifier)
        SkinNavigationKind.Scrubber -> if (wide) ScrubberRail(bar, modifier) else ScrubberBar(bar, modifier)
        SkinNavigationKind.Gloss -> if (wide) TopGloss(bar, modifier) else GlossBar(bar, modifier)
        SkinNavigationKind.Glow -> if (wide) TopGlow(bar, modifier) else GlowBar(bar, modifier)
        SkinNavigationKind.Pivot -> if (wide) TopPivot(bar, modifier) else PivotBar(bar, modifier)
        SkinNavigationKind.Keys -> if (wide) TopKeys(bar, modifier) else KeysBar(bar, modifier)
        SkinNavigationKind.Flames -> if (wide) TopFlames(bar, modifier) else FlameBar(bar, modifier)
        SkinNavigationKind.PinDots -> if (wide) TopPins(bar, modifier) else PinBar(bar, modifier)
        SkinNavigationKind.Ornament -> if (wide) OrnamentColumn(bar, modifier) else OrnamentBar(bar, modifier)
        SkinNavigationKind.Toolbar -> Toolbar(items, wide, scrollState, modifier)
    }
}
