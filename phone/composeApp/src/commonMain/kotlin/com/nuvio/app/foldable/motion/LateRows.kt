package com.nuvio.app.foldable.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel

/**
 * The rows of a page that come after it has opened, such as a shelf that took longer to load. Unlike [movingItem] this suits
 * rows that reach the edge of the screen, and pages with a picture that stretches with the finger.
 */
internal class LateRows {
    private var isOpen = false
    private var before = emptySet<Any>()
    private var now = mutableSetOf<Any>()
    private val fresh = mutableSetOf<Any>()
    private var hasFirst = false
    private val arrivals = Channel<Unit>(Channel.CONFLATED)

    /** Called by the page, once. A row is late for the few frames in which its page takes it in, and not when it is scrolled to. */
    suspend fun open() {
        frames()
        isOpen = true
        for (arrival in arrivals) {
            frames()
            fresh.clear()
            hasFirst = false
        }
    }

    private suspend fun frames() = repeat(3) { withFrameNanos { } }

    /** The list is about to name all of its rows again. */
    fun begin() {
        before = now
        now = mutableSetOf()
    }

    /** The list has a row [key]. What it did not have the last time is new. */
    fun has(key: Any) {
        now += key
        if (isOpen && key !in before && fresh.add(key)) arrivals.trySend(Unit)
    }

    /** How the row [key] starts. */
    fun next(key: Any): Start {
        if (key !in fresh) return Start.There
        // Were they all without a height at first, the list would make every row it has to fill the screen.
        return if (hasFirst) Start.Clear else Start.Closed.also { hasFirst = true }
    }

    enum class Start { There, Clear, Closed }
}

/** A list with these rows calls [LateRows.begin] first, and names each row with [LateRows.has] or [lateItem]. */
@Composable
internal fun rememberLateRows(): LateRows {
    val rows = remember { LateRows() }
    LaunchedEffect(rows) { rows.open() }
    return rows
}

/** A row that may come late. It puts the modifier it is given on its content. */
internal fun LazyListScope.lateItem(
    rows: LateRows,
    key: Any,
    contentType: Any? = null,
    content: @Composable LazyItemScope.(Modifier) -> Unit,
) {
    rows.has(key)
    item(key, contentType) { content(Modifier.comesLate(rows, key)) }
}

/** Fades the row [key] in where it is new to its page. The first of several also pushes the rows below it down, instead of a jump. */
@Composable
internal fun Modifier.comesLate(rows: LateRows, key: Any): Modifier {
    val start = remember { rows.next(key) }
    if (start == LateRows.Start.There) return this
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, FoldMotion.settle()) }
    return layout { measurable, constraints ->
        val row = measurable.measure(constraints)
        // A list whose first row has no height at all stands at the second.
        val height = if (start == LateRows.Start.Closed) {
            (row.height * shown.value.coerceIn(0f, 1f)).roundToInt().coerceAtLeast(minOf(1, row.height))
        } else {
            row.height
        }
        layout(row.width, height) { row.place(0, 0) }
    }.graphicsLayer {
        alpha = shown.value.coerceIn(0f, 1f)
        // A layer of its own would cut off what reaches past the row.
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

/** Fades in once, when it is first shown, where it is [late] and takes the place of something else. */
@Composable
internal fun Modifier.fadesIn(late: Boolean): Modifier {
    val shown = remember { Animatable(if (late) 0f else 1f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, FoldMotion.fade()) }
    return if (late) graphicsLayer { alpha = shown.value } else this
}
