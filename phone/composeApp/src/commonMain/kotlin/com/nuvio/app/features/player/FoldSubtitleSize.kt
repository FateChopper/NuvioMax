package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.foldable.SubtitleSizeByClass
import com.nuvio.app.foldable.rememberSubtitleSizeClass

/**
 * The user's "Size on this screen" multiplier for the current window, PIP when [inPip].
 * Snapshot-observable: a player reading it recomposes when the user steps the size.
 */
@Composable
internal fun subtitleClassScale(inPip: Boolean): Float = SubtitleSizeByClass.scale(rememberSubtitleSizeClass(inPip))

/** The subtitle size the player draws: the user's font size [baseSp] times the window's [classScale]. */
internal fun effectiveSubtitleSizeSp(baseSp: Int, classScale: Float): Float = baseSp * classScale

private const val LineShareOfPicture = 0.0475f
private const val SmallestLineSp = 16f
private const val LargestLineSp = 32f

/**
 * What suits a window of this size, as a multiple of the user's font size. Lines are the same part of the picture on
 * every screen, but never too small to read on a phone held upright, and no larger than a tablet near the eyes needs.
 * With [tabletop] the picture has the upper half.
 */
internal fun automaticSubtitleScale(widthDp: Float, heightDp: Float, tabletop: Boolean): Float {
    if (widthDp <= 0f || heightDp <= 0f) return 1f
    val picture = minOf(if (tabletop) heightDp / 2f else heightDp, widthDp * 9f / 16f)
    return (picture * LineShareOfPicture).coerceIn(SmallestLineSp, LargestLineSp) / SubtitleStyleState.DEFAULT.fontSizeSp
}

/** [automaticSubtitleScale] of the app window. PiP shows the film smaller as a whole, so [inPip] keeps the last one. */
@Composable
internal fun rememberAutomaticSubtitleScale(inPip: Boolean): Float {
    val size = LocalWindowInfo.current.containerSize
    val tabletop = LocalFold.current != null
    val now = with(LocalDensity.current) { automaticSubtitleScale(size.width.toDp().value, size.height.toDp().value, tabletop) }
    val outsidePip = remember { floatArrayOf(1f) }
    if (!inPip) outsidePip[0] = now
    return outsidePip[0]
}

/**
 * Remembers what was last applied to a subtitle view, so the style is set again only when the view, the style,
 * the PiP video height or the window's size changes.
 */
internal class SubtitleStyleGuard {
    private var view: Any? = null
    private var applied: List<Any?>? = null

    fun shouldApply(
        view: Any, style: SubtitleStyleState, pipVideoHeightPx: Float?, classScale: Float, automaticScale: Float = 1f,
    ): Boolean {
        val next = listOf(style, pipVideoHeightPx, classScale, automaticScale)
        if (this.view === view && applied == next) return false
        this.view = view
        applied = next
        return true
    }
}

/**
 * [StyledSubtitleOverlay] in the size that suits the window, times the user's "Size on this screen" for it.
 * [scale] is the engine's PiP/short-window scale, capped as before; the user's scale applies after the cap.
 */
@Composable
internal fun FoldStyledSubtitleOverlay(
    cues: StyledSubtitleCues,
    style: SubtitleStyleState,
    scale: Float = 1f,
    inPip: Boolean = false,
    modifier: Modifier = Modifier,
) = StyledSubtitleOverlay(
    cues, style, modifier, scale = scale, userScale = subtitleClassScale(inPip) * rememberAutomaticSubtitleScale(inPip),
)

/** The libass font scale ExoPlayer applies: the ASS style's own scale times the window's size multiplier. */
internal fun assFontScale(assScale: Double, classScale: Float): Float = (assScale * classScale).toFloat()
