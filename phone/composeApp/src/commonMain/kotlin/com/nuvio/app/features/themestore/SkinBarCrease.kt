package com.nuvio.app.features.themestore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.foldable.HingeSpan
import com.nuvio.app.foldable.end
import com.nuvio.app.foldable.rememberHingeSpan

/** This much of a tab is clear at each of its sides, so it may reach that far into the crease. Less than nothing keeps it away. */
private val ClearSide = 6.dp

/** The tabs from the start, and the profile at the far end if it is the last of them. A tab on the crease goes behind it. */
internal class TabsThenProfile(
    override val spacing: Dp,
    private val profileLast: Boolean,
    private val span: HingeSpan? = null,
) : Arrangement.Horizontal {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, layoutDirection: LayoutDirection, outPositions: IntArray) {
        val ltr = layoutDirection == LayoutDirection.Ltr
        val crease = span?.run { verticalIn(totalSize) }?.let { if (ltr) it.first..it.end else totalSize - it.end..totalSize - it.first }
        val starts = tabStarts(totalSize, sizes, spacing.roundToPx(), profileLast, crease, ClearSide.roundToPx())
        starts.forEachIndexed { index, start -> outPositions[index] = if (ltr) start else totalSize - start - sizes[index] }
    }
}

/** Where the tabs begin, counted from the start. They only make room for the [crease] while they still fit in front of the profile. */
internal fun tabStarts(total: Int, sizes: IntArray, spacing: Int, profileLast: Boolean, crease: IntRange?, clear: Int): IntArray {
    fun starts(crease: IntRange?): IntArray {
        var at = 0
        return IntArray(sizes.size) { index ->
            val profile = profileLast && index == sizes.lastIndex
            if (!profile && crease != null && at + clear < crease.last && at + sizes[index] - clear > crease.first) at = crease.last - clear.coerceAtMost(crease.last)
            val start = if (profile) maxOf(at, total - sizes[index]) else at
            at = start + sizes[index] + spacing
            start
        }
    }
    val aside = starts(crease)
    return if (crease != null && aside.last() + sizes.last() > total) starts(null) else aside
}

/** Tabs side by side in the middle of the page, which step aside as one, so that the crease falls between two of them. */
internal class CentredTabs(override val spacing: Dp, private val clear: Dp, private val span: HingeSpan) : Arrangement.Horizontal {
    private var room = 0
    private var starts = IntArray(0)
    private var sizes = IntArray(0)

    override fun Density.arrange(totalSize: Int, sizes: IntArray, layoutDirection: LayoutDirection, outPositions: IntArray) {
        with(Arrangement.spacedBy(spacing)) { arrange(totalSize, sizes, layoutDirection, outPositions) }
        room = totalSize
        starts = outPositions.copyOf()
        this@CentredTabs.sizes = sizes.copyOf()
    }

    /** For the bar as a whole, outside its ground. [inset] is the ground's edge at the start of the tabs. */
    fun stepAside(inset: Dp = 0.dp): Modifier = span.modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            val crease = with(span) { verticalIn(placeable.width) }
            val left = if (layoutDirection == LayoutDirection.Ltr) inset.roundToPx() else placeable.width - inset.roundToPx() - room
            placeable.place(if (crease == null) 0 else stepAside(starts, sizes, crease.first - left..crease.end - left, clear.roundToPx()), 0)
        }
    }
}

/** The shortest way for tabs at [starts] off the [crease]. */
internal fun stepAside(starts: IntArray, sizes: IntArray, crease: IntRange, clear: Int): Int {
    val on = starts.indices.firstOrNull { starts[it] + clear < crease.last && starts[it] + sizes[it] - clear > crease.first } ?: return 0
    val behind = crease.last - clear - starts[on]
    val before = crease.first + clear - (starts[on] + sizes[on])
    return if (behind <= -before) behind else before
}

@Composable
internal fun rememberCentredTabs(spacing: Dp, clear: Dp = ClearSide): CentredTabs {
    val span = rememberHingeSpan()
    return remember(spacing, clear, span) { CentredTabs(spacing, clear, span) }
}
