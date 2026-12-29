package com.nuvio.app.foldable.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import kotlinx.coroutines.launch

/** Pops when [state] changes, such as the bookmark of a title that was just saved. It is still when it first appears. */
internal fun Modifier.popsWith(state: Any?): Modifier = this then PopElement(state)

private data class PopElement(private val state: Any?) : ModifierNodeElement<PopNode>() {
    override fun create() = PopNode(state)
    override fun update(node: PopNode) = node.show(state)
    override fun InspectorInfo.inspectableProperties() {
        name = "popsWith"
        value = state
    }
}

private class PopNode(private var state: Any?) : Modifier.Node(), DrawModifierNode {
    private val pop = Animatable(1f)

    fun show(state: Any?) {
        if (state == this.state) return
        this.state = state
        coroutineScope.launch {
            pop.snapTo(SmallAt)
            pop.animateTo(1f, FoldMotion.letGo())
        }
    }

    override fun ContentDrawScope.draw() {
        if (pop.value == 1f) drawContent() else scale(pop.value) { this@draw.drawContent() }
    }
}

private const val SmallAt = 0.6f
