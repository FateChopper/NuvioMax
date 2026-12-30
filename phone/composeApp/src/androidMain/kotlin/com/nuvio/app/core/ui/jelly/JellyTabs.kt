package com.nuvio.app.core.ui.jelly

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.visualNavIndex
import com.nuvio.app.foldable.glass.FoldGlassTokens
import com.nuvio.app.foldable.motion.Still
import kotlin.math.abs
import kotlin.math.floor

/** The names under the icons: all of one [size], so that a long one doesn't stand smaller than its neighbours. */
internal class JellyTabLabels(val size: TextUnit, val height: Dp)

private const val SmallestLabel = 9.5f
private val LabelInset = 2.dp
private val JellyRowInset = 4.dp

private fun jellyTabLabelStyle(size: TextUnit, active: Boolean) = TextStyle(
    fontSize = size,
    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
    textAlign = TextAlign.Center,
)

/** As large as the longest name allows in a bar of [barWidth]. */
@Composable
internal fun jellyTabLabels(items: List<FloatingNavigationItem>, compactSize: Boolean, barWidth: Dp): JellyTabLabels {
    val measurer = rememberTextMeasurer(cacheSize = items.size * 2)
    val density = LocalDensity.current
    val names = items.map { it.label }
    return remember(measurer, density, names, compactSize, barWidth) {
        // The bar rounds to whole pixels, so a tab can be a little narrower than this.
        val room = with(density) { ((barWidth - JellyRowInset * 2) / names.size - LabelInset * 2).toPx() } - 2f
        // The pill moves over every tab, so either weight can be drawn at any position.
        fun measure(size: Float) = names.flatMap { name ->
            listOf(false, true).map { measurer.measure(name, jellyTabLabelStyle(size.sp, it), softWrap = false, maxLines = 1).size }
        }
        val largest = if (compactSize) 12f else 13f
        val widest = measure(largest).maxOf { it.width }
        val start = if (widest <= room) largest else floor(largest * room / widest * 2f) / 2f
        val size = generateSequence(start) { it - 0.5f }.takeWhile { it > SmallestLabel }
            .firstOrNull { size -> measure(size).all { it.width <= room } } ?: SmallestLabel
        JellyTabLabels(size.sp, with(density) { measure(size).maxOf { it.height }.toDp() })
    }
}

/** The height a label takes while [labels] of it shows. Read as the bar is laid out, so the tabs don't run again for it. */
private fun Modifier.labelRoom(labelHeight: Dp, labels: () -> Float) = layout { measurable, constraints ->
    val height = constraints.constrainHeight((labelHeight * labels()).roundToPx())
    val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(placeable.width, height) { placeable.place(0, 0) }
}

/** [labels] is how much of the labels shows, from 0 to 1. It changes at every frame while the bar gets lower or higher. */
@Composable
internal fun JellyTabRow(
    items: List<FloatingNavigationItem>,
    names: JellyTabLabels,
    labels: () -> Float,
    motion: JellyMotion,
    active: Boolean,
    iconSize: Dp,
    compactSize: Boolean,
    modifier: Modifier,
) {
    val color = if (active) Color.White else Color.White.copy(alpha = FoldGlassTokens.SecondaryContentAlpha)
    val labelStyle = jellyTabLabelStyle(names.size, active)
    val iconModifier = Modifier.size(iconSize)
    Row(
        modifier = modifier.padding(JellyRowInset).clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            Box(
                Modifier.weight(1f).fillMaxHeight().graphicsLayer {
                    val scale = if (active) motion.frame.contentScale else 1f
                    scaleX = scale
                    scaleY = scale
                },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(iconSize).graphicsLayer { translationY = 2.dp.toPx() * labels() }) {
                        when {
                            item.icon != null -> Icon(item.icon, null, iconModifier, tint = color)
                        }
                    }
                    Box(Modifier.labelRoom(names.height, labels).fillMaxWidth().clipToBounds().graphicsLayer { alpha = labels() }) {
                        Text(
                            text = item.label,
                            color = color,
                            style = labelStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                                .wrapContentHeight(Alignment.Top, unbounded = true)
                                .padding(horizontal = LabelInset),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun JellyTabTargets(
    items: List<FloatingNavigationItem>,
    names: JellyTabLabels,
    labels: () -> Float,
    motion: JellyMotion,
    compactSize: Boolean,
    modifier: Modifier,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // A content slot (the profile tab) takes the same idle and selected colours as JellyTabRow's icons.
    val idle = Color.White.copy(alpha = FoldGlassTokens.SecondaryContentAlpha)
    Row(modifier.padding(horizontal = JellyRowInset).selectableGroup()) {
        items.forEachIndexed { index, item ->
            val visualIndex = visualNavIndex(index, items.size, isRtl)
            val onClick = {
                motion.select(visualIndex)
                item.onClick()
            }
            Box(
                modifier = Modifier.weight(1f).fillMaxHeight()
                    .selectable(
                        selected = item.selected,
                        role = Role.Tab,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = Still,
                        onClick = onClick,
                    )
                    .clearAndSetSemantics {
                        role = Role.Tab
                        selected = item.selected
                        contentDescription = item.label
                        onClick { onClick(); true }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (item.content != null) {
                    Column(
                        modifier = Modifier.graphicsLayer {
                            val frame = motion.frame
                            val coverage = (1f - abs(frame.position - visualIndex)).coerceIn(0f, 1f)
                            val scale = 1f + (frame.contentScale - 1f) * coverage
                            scaleX = scale
                            scaleY = scale
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .then(if (compactSize) Modifier.size(24.dp) else Modifier)
                                .graphicsLayer { translationY = 2.dp.toPx() * labels() },
                        ) {
                            CompositionLocalProvider(LocalContentColor provides if (item.selected) Color.White else idle) {
                                item.content(onClick)
                            }
                        }
                        Spacer(Modifier.labelRoom(names.height, labels))
                    }
                }
            }
        }
    }
}
