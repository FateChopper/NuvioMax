package com.nuvio.app.foldable.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.traverseAncestors
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.Feel
import com.nuvio.app.core.ui.LocalHaptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * How everything in the app answers a finger, unless it says otherwise: it goes in by the same few dp whatever its size,
 * light gathers where it was touched, it springs back, and the fingertip feels a click. It only draws, and as a node
 * factory it costs nothing until the first touch or focus.
 *
 * Whatever comes before the click in a chain of modifiers, such as a background, stays where it is. Put [sinks] first
 * to take it along.
 */
internal object Touch : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = TouchNode(interactionSource, lit = true)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = -3
}

/** The same for a picture: no light over it, and an outline that shows on any of them while a keyboard has it in focus. */
internal object PressScale : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = TouchNode(interactionSource, lit = false)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = -1
}

/** Only felt: for what moves by itself under the finger, such as the dock, or lies over a moving picture. */
internal object Still : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = StillNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = -5
}

private class StillNode(private val source: InteractionSource) : Modifier.Node(), CompositionLocalConsumerModifierNode {
    override fun onAttach() {
        coroutineScope.launch { presses(source, { null }) { Feel.Tap } }
    }
}

/** Everything from here on, background included, goes in when the click further along this chain is pressed, and is felt as [feel]. */
internal fun Modifier.sinks(feel: Feel = Feel.Tap): Modifier = this then SinkElement(null, feel)

/** Everything from here on goes in while [source] is pressed, and is felt as [feel]. For Material's controls. */
internal fun Modifier.pressScale(source: InteractionSource, feel: Feel = Feel.Tap): Modifier = this then SinkElement(source, feel)

private data class SinkElement(private val source: InteractionSource?, private val feel: Feel) : ModifierNodeElement<SinkNode>() {
    override fun create() = SinkNode(source, feel)
    override fun update(node: SinkNode) = node.update(source, feel)
    override fun InspectorInfo.inspectableProperties() {
        name = "sinks"
    }
}

/** How far something is in, and what moves it. */
private class Sink(private val scope: () -> CoroutineScope) {
    private val depth = Animatable(0f)
    private var going: Job? = null
    private var held = false

    fun press() {
        held = true
        going = scope().launch { if (moves) depth.animateTo(1f, FoldMotion.press()) }
    }

    /** Springs back, though never before it was all the way in: a quick tap has to be seen too. */
    fun release() {
        held = false
        val arriving = going
        scope().launch {
            arriving?.join()
            if (!held) depth.animateTo(0f, FoldMotion.letGo())
        }
    }

    /** The finger went on to scroll, so nothing was pressed after all. */
    fun cancel() {
        held = false
        scope().launch { depth.animateTo(0f, FoldMotion.settle()) }
    }

    fun ContentDrawScope.drawSunk() {
        val by = PressDepth.toPx() * depth.value
        if (by == 0f || size.minDimension <= 0f) drawContent()
        else scale((1f - by / size.maxDimension).coerceAtLeast(MinScale)) { this@drawSunk.drawContent() }
    }

    /** With the system's animations off it stays where it is, instead of jumping in and out. */
    private val moves get() = scope().coroutineContext[MotionDurationScale]?.scaleFactor != 0f
}

private object SinkKey

private class SinkNode(var source: InteractionSource?, var feel: Feel) :
    Modifier.Node(), DrawModifierNode, TraversableNode, CompositionLocalConsumerModifierNode {
    override val traverseKey: Any get() = SinkKey
    val sink = Sink { coroutineScope }
    private var following: Job? = null

    override fun onAttach() = follow()

    fun update(source: InteractionSource?, feel: Feel) {
        this.feel = feel
        if (source == this.source) return
        this.source = source
        follow()
    }

    private fun follow() {
        following?.cancel()
        val source = source ?: return
        following = coroutineScope.launch { presses(source, { sink }) { feel } }
    }

    override fun ContentDrawScope.draw() = with(sink) { drawSunk() }
}

/** Follows the presses of [source] with a sink, and plays [feel], if any, for a tap that nothing else has answered. */
private suspend fun CompositionLocalConsumerModifierNode.presses(
    source: InteractionSource,
    sink: () -> Sink?,
    onPress: (Offset?) -> Unit = {},
    feel: () -> Feel?,
) {
    val down = mutableListOf<PressInteraction.Press>()
    var playedBefore = 0
    source.interactions.collect { interaction ->
        when (interaction) {
            is PressInteraction.Press -> {
                playedBefore = currentValueOf(LocalHaptics).played
                down += interaction
                sink()?.press()
                onPress(interaction.pressPosition)
            }
            is PressInteraction.Release -> {
                down -= interaction.press
                if (down.isNotEmpty()) return@collect
                sink()?.release()
                onPress(null)
                // The click has run by now. If it was felt as something else, that was the answer.
                val haptics = currentValueOf(LocalHaptics)
                if (haptics.played == playedBefore) feel()?.let(haptics::play)
            }
            is PressInteraction.Cancel -> {
                down -= interaction.press
                if (down.isNotEmpty()) return@collect
                sink()?.cancel()
                onPress(null)
            }
        }
    }
}

private class TouchNode(private val source: InteractionSource, private val lit: Boolean) :
    DelegatingNode(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val own = Sink { coroutineScope }
    private var pressed: Sink? = null
    private var feel: Feel? = Feel.Tap
    private val light = Animatable(0f)
    private val resting = Animatable(0f)
    private var finger = Offset.Unspecified
    private var focused = false
    private var hovered = false

    override fun onAttach() {
        coroutineScope.launch {
            presses(source, ::sink, { if (lit) shine(it) }) { feel }
        }
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                    is HoverInteraction.Enter -> hovered = true
                    is HoverInteraction.Exit -> hovered = false
                    else -> return@collect
                }
                launch { resting.animateTo(if (focused) FocusLight else if (hovered && lit) HoverLight else 0f, FoldMotion.fade()) }
            }
        }
    }

    override fun onDetach() {
        // The click can be switched off under the finger, while what it pressed in stays.
        pressed?.takeIf { it !== own }?.cancel()
        pressed = null
        focused = false
        hovered = false
    }

    /** The one of this same element that takes its background along, or this. Null when that one follows the press, and is felt, by itself. */
    private fun sink(): Sink? {
        val parent = requireLayoutCoordinates().parentLayoutCoordinates
        var found: Sink? = own
        feel = Feel.Tap
        traverseAncestors(SinkKey) { outer ->
            outer as SinkNode
            when {
                outer.source == source -> {
                    found = null
                    feel = null
                }
                found === own && outer.source == null && outer.requireLayoutCoordinates().parentLayoutCoordinates == parent -> {
                    found = outer.sink
                    feel = outer.feel
                }
            }
            found != null
        }
        return found.also { pressed = it }
    }

    private fun shine(at: Offset?) {
        if (at != null) finger = at
        coroutineScope.launch { light.animateTo(if (at != null) 1f else 0f, if (at != null) FoldMotion.press() else FoldMotion.fade()) }
    }

    override fun ContentDrawScope.draw() {
        with(own) { drawSunk() }
        val resting = resting.value // Read in any case, so that it is drawn again when focus comes.
        if (lit) {
            val color = currentValueOf(LocalContentColor)
            if (resting > 0f) drawRect(color, alpha = resting)
            if (light.value > 0f && finger.isSpecified) {
                val glow = Brush.radialGradient(listOf(color, color.copy(alpha = 0.45f)), finger, size.maxDimension.coerceIn(1f, GlowReach.toPx()))
                drawRect(glow, alpha = light.value * PressLight)
            }
        } else if (focused) {
            outline(Color.Black, OutlineWidth * 2)
            outline(Color.White, OutlineWidth)
        }
    }

    /** Along the inside of the edge, where a clip cannot cut it off. */
    private fun ContentDrawScope.outline(color: Color, width: Dp) {
        val stroke = width.toPx()
        drawRoundRect(
            color,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(OutlineRadius.toPx()),
            style = Stroke(stroke),
        )
    }
}

private val PressDepth = 8.dp
private const val MinScale = 0.92f

private const val PressLight = 0.14f
private const val FocusLight = 0.12f
private const val HoverLight = 0.06f
private val GlowReach = 180.dp

/** White, with as much black inside it, so that it shows on any poster. */
private val OutlineWidth = 2.dp
private val OutlineRadius = 20.dp
