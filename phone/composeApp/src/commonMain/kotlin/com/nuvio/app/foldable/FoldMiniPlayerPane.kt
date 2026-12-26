package com.nuvio.app.foldable

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalScreenActive
import kotlin.math.roundToInt

/** The narrowest the card gets to stay in a [foldMiniPlayerEndPane]. */
internal val FoldMiniPlayerMinWidth = 280.dp

/**
 * Bottom-end of the host. Book: inside the end pane. Tabletop: wholly below the hinge. Each is [HingeClearance] clear.
 * Flat/cover: no change. With a [foldMiniPlayerEndPane] in composition, the card also starts at or after that pane's
 * start (never narrower than [FoldMiniPlayerMinWidth]). The layout takes the host's whole size (it takes no touches)
 * to see where the hinge crosses it.
 */
@Composable
internal fun Modifier.foldMiniPlayerPane(): Modifier {
    val hinge = rememberHingeSpan(halfOpenedOnly = true)
    val hostX = remember { mutableFloatStateOf(0f) }
    return then(hinge.modifier).onPlaced { hostX.floatValue = it.positionInRoot().x }.layout { measurable, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val clearance = HingeClearance.roundToPx()
        val vertical = with(hinge) { verticalIn(width) }
        val horizontal = with(hinge) { horizontalIn(height) }
        val paneWidth = when {
            vertical == null -> width
            layoutDirection == LayoutDirection.Ltr -> width - vertical.end - clearance
            else -> vertical.first - clearance
        }
        val paneHeight = if (horizontal == null) height else height - horizontal.end - clearance
        val endPaneWidth = endPaneStart.floatValue.takeUnless { it.isNaN() }?.let { start ->
            val room = if (layoutDirection == LayoutDirection.Ltr) hostX.floatValue + width - start else start - hostX.floatValue
            maxOf(room.roundToInt(), FoldMiniPlayerMinWidth.roundToPx())
        } ?: width
        val placeable = measurable.measure(
            Constraints(maxWidth = minOf(paneWidth, endPaneWidth).coerceAtLeast(0), maxHeight = paneHeight.coerceAtLeast(0)),
        )
        layout(width, height) { placeable.placeRelative(width - placeable.width, height - placeable.height) }
    }
}

/** The window (root) px of the start edge of the pane [foldMiniPlayerEndPane] marks; NaN while none is shown. */
private val endPaneStart = mutableFloatStateOf(Float.NaN)

/** The pane that last published [endPaneStart]; only it clears the start, so a pane leaving late keeps a newer one's. */
private var endPaneOwner: EndPaneNode? = null

/**
 * Marks the pane the docked card belongs to. While a pane carrying this modifier is in composition, the card's start
 * stays at or after that pane's start (window coordinates), and its width shrinks to fit (never below 280 dp).
 * A pane on a tab kept composed in the background ([LocalScreenActive] false) does not count.
 */
internal fun Modifier.foldMiniPlayerEndPane(): Modifier = this then EndPaneElement

private data object EndPaneElement : ModifierNodeElement<EndPaneNode>() {
    override fun create() = EndPaneNode()
    override fun update(node: EndPaneNode) = Unit
}

private class EndPaneNode :
    Modifier.Node(), LayoutAwareModifierNode, CompositionLocalConsumerModifierNode, ObserverModifierNode {
    private var start = Float.NaN
    private var screenActive = true

    override fun onAttach() = onObservedReadsChanged()

    override fun onObservedReadsChanged() {
        observeReads { screenActive = currentValueOf(LocalScreenActive) }
        publish()
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        val left = coordinates.positionInRoot().x
        start = if (requireLayoutDirection() == LayoutDirection.Ltr) left else left + coordinates.size.width
        publish()
    }

    override fun onDetach() = clear()

    private fun publish() {
        if (!screenActive) return clear()
        endPaneOwner = this
        endPaneStart.floatValue = start
    }

    private fun clear() {
        if (endPaneOwner !== this) return
        endPaneOwner = null
        endPaneStart.floatValue = Float.NaN
    }
}
