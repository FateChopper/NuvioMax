package com.nuvio.app.foldable.motion

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/*
 * Rows and tiles that fade in where they are added, fade out where they are taken away and glide where they move to. What a
 * list starts with is there at once, and so is what scrolling brings in. What leaves is quicker, so that the two are hardly
 * seen through each other. Each needs a key that no other row has at another
 * time: without one, a placeholder and the row that takes its place count as the same.
 *
 * [fades] is false for a row that reaches past its item to the edge of the screen: a fading item is cut at its own size.
 * [glides] is false below something that changes its height with the finger: the rows would fall behind it.
 */

internal fun LazyListScope.movingItem(
    key: Any? = null,
    contentType: Any? = null,
    fades: Boolean = true,
    glides: Boolean = true,
    content: @Composable LazyItemScope.() -> Unit,
) = item(key, contentType) { Moving(fades, glides) { content() } }

internal fun LazyListScope.movingItems(
    count: Int,
    key: ((Int) -> Any)? = null,
    contentType: (Int) -> Any? = { null },
    glides: Boolean = true,
    content: @Composable LazyItemScope.(Int) -> Unit,
) = items(count, key, contentType) { index -> Moving(glides = glides) { content(index) } }

internal fun <T> LazyListScope.movingItems(
    items: List<T>,
    key: ((T) -> Any)? = null,
    contentType: (T) -> Any? = { null },
    glides: Boolean = true,
    content: @Composable LazyItemScope.(T) -> Unit,
) = movingItems(items.size, key?.let { { index -> it(items[index]) } }, { contentType(items[it]) }, glides) { content(items[it]) }

internal fun LazyGridScope.movingItem(
    key: Any? = null,
    span: (LazyGridItemSpanScope.() -> GridItemSpan)? = null,
    contentType: Any? = null,
    content: @Composable LazyGridItemScope.() -> Unit,
) = item(key, span, contentType) { Moving { content() } }

internal fun <T> LazyGridScope.movingItems(items: List<T>, key: (T) -> Any, content: @Composable LazyGridItemScope.(T) -> Unit) =
    items(items.size, { key(items[it]) }) { index -> Moving { content(items[index]) } }

// In a column, because a list puts everything in an item one below the other. One that runs sideways puts it side by side:
// there, an item with several parts needs a row of its own.
@Composable
private fun LazyItemScope.Moving(fades: Boolean = true, glides: Boolean = true, content: @Composable () -> Unit) {
    val fade: FiniteAnimationSpec<Float>? = if (fades) FoldMotion.fade() else null
    Column(Modifier.animateItem(fade, if (glides) FoldMotion.settle() else null, if (fades) FoldMotion.press() else null)) { content() }
}

// A grid gives each tile its width, so the box around it passes that on.
@Composable
private fun LazyGridItemScope.Moving(content: @Composable () -> Unit) =
    Box(Modifier.animateItem(FoldMotion.fade(), FoldMotion.settle(), FoldMotion.fade()), propagateMinConstraints = true) { content() }
