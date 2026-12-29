package com.nuvio.app.foldable.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.rememberTransition
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * [thing] in a row or, when [upright], in a column: its neighbours make room for it, and close up once it is null. It stays
 * as it was until it has gone, and no longer answers. The gap to a neighbour belongs in [modifier], which grows and shrinks with it. [there] is false for a thing that is new to a row already on screen, so that it moves in.
 */
@Composable
internal fun <T : Any> ComesAndGoes(
    thing: T?,
    modifier: Modifier = Modifier,
    upright: Boolean = false,
    there: Boolean = true,
    content: @Composable (T) -> Unit,
) {
    val last = remember { Last<T>() }
    if (thing != null) last.thing = thing
    val state = remember { MutableTransitionState(there && thing != null) }
    state.targetState = thing != null
    AnimatedVisibility(
        state,
        enter = fadeIn(FoldMotion.fade()) + if (upright) {
            expandVertically(FoldMotion.settle(), Alignment.Top, clip = false)
        } else {
            scaleIn(FoldMotion.lively(), PopScale) + expandHorizontally(FoldMotion.settle(), Alignment.Start, clip = false)
        },
        exit = fadeOut(FoldMotion.press()) + if (upright) {
            shrinkVertically(FoldMotion.settle(), Alignment.Top, clip = false)
        } else {
            scaleOut(FoldMotion.fade(), PopScale) + shrinkHorizontally(FoldMotion.settle(), Alignment.Start, clip = false)
        },
    ) { (thing ?: last.thing)?.let { Box(modifier.silentWhile { !state.targetState }) { content(it) } } }
}

private class Last<T> {
    var thing: T? = null
}

/** One sign turns into another in the same place. */
@Composable
internal fun <T> SignSwap(sign: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) = AnimatedContent(
    targetState = sign,
    modifier = modifier,
    transitionSpec = {
        fadeIn(FoldMotion.fade()) + scaleIn(FoldMotion.lively(), PopScale) togetherWith
            fadeOut(FoldMotion.press()) + scaleOut(FoldMotion.fade(), PopScale) using SizeTransform(clip = false) { _, _ -> FoldMotion.settle() }
    },
    contentAlignment = Alignment.Center,
    label = "signSwap",
) { content(it) }

private const val PopScale = 0.6f

/**
 * One state of a page or card turns into another: placeholder into content, one step into the next. Only another [kind]
 * moves; within a kind the content just changes. What leaves stays as it was and no longer answers.
 *
 * A state that [covers] has a background of its own. It fades in over the one before, which stays whole until then: two
 * pages that look alike would blink if both were half there.
 */
@Composable
internal fun <T> TurnsInto(
    state: T,
    modifier: Modifier = Modifier,
    kind: (T) -> Any? = { it },
    covers: (T) -> Boolean = { false },
    alignment: Alignment = Alignment.TopStart,
    content: @Composable ColumnScope.(T) -> Unit,
) = AnimatedContent(
    targetState = state,
    modifier = modifier.keepsItsStart(),
    transitionSpec = {
        val leaves = if (covers(targetState)) ExitTransition.KeepUntilTransitionsFinished else fadeOut(FoldMotion.press())
        fadeIn(FoldMotion.fade()) togetherWith leaves using SizeTransform(clip = false) { _, _ -> FoldMotion.settle() }
    },
    contentAlignment = alignment,
    contentKey = kind,
    label = "turnsInto",
) { shown ->
    Column(Modifier.silentWhile { transition.targetState != EnterExitState.Visible }) { content(shown) }
}

/** Its size follows a little late. Where its room shrinks faster, it would be put in the middle of it, and so move aside. */
private fun Modifier.keepsItsStart() = layout { measurable, constraints ->
    val content = measurable.measure(constraints)
    layout(content.width, content.height) {
        content.place((content.measuredWidth - content.width) / 2, (content.measuredHeight - content.height) / 2)
    }
}

/**
 * A line of words, or anything else as light, that seldom changes: the old one fades into the new. Until it changes for the
 * first time it costs a list nothing.
 */
@Composable
internal fun <T> WordsTurn(words: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val first = remember { First(words) }
    if (first.thing == null && words != null) {
        // The first words, such as those of a guide that has just loaded, only fade in. They come to many lines at once.
        first.thing = words
        first.isLate = true
    }
    if (words != first.thing) first.isOver = true
    if (!first.isOver) {
        Box(if (first.isLate) modifier.fadesIn(true) else modifier) { content(words) }
        return
    }
    val state = remember { MutableTransitionState(first.thing) }
    state.targetState = words
    rememberTransition(state, "wordsTurn").AnimatedContent(
        modifier = modifier,
        transitionSpec = { fadeIn(FoldMotion.fade()) togetherWith fadeOut(FoldMotion.press()) using SizeTransform(clip = false) { _, _ -> FoldMotion.settle() } },
    ) { content(it) }
}

/** [target], reached gradually when it changes. */
@Composable
internal fun fadingColor(target: Color): Color = animateColorAsState(target, FoldMotion.fade()).value

/** What stands here fades in each time [key] changes, as when the same list shows something else. There at once at first. */
@Composable
internal fun Modifier.fadesInWith(key: Any?): Modifier {
    val first = remember { First(key) }
    if (key != first.thing) first.isOver = true
    val shown = remember(key) { Animatable(if (first.isOver) 0f else 1f) }
    LaunchedEffect(shown) { shown.animateTo(1f, FoldMotion.fade()) }
    return graphicsLayer { alpha = shown.value }
}

private class First<T>(var thing: T) {
    var isOver = false
    var isLate = false
}

/** Takes every touch while [silent], before anything inside of it hears of it. */
private fun Modifier.silentWhile(silent: () -> Boolean) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (silent()) event.changes.forEach { it.consume() }
        }
    }
}

/** [things] below each other: a new one opens its place, and one that is gone closes it before it is forgotten. */
@Composable
internal fun <T : Any> ComingAndGoing(things: List<T>, id: (T) -> Any, content: @Composable (T) -> Unit) {
    val shown = remember { Shown<T>() }
    val ids = shown.update(things, id)
    ids.forEach { one ->
        key(one) {
            val thing = things.firstOrNull { id(it) == one }
            ComesAndGoes(thing, upright = true, there = one in shown.first, content = content)
            if (thing == null) LaunchedEffect(Unit) {
                delay(GoneMillis)
                shown.forget(one)
            }
        }
    }
}

private class Shown<T> {
    private var order = emptyList<Any>()
    private var forgotten by mutableIntStateOf(0)
    var first: Set<Any> = emptySet()
        private set
    private var isNew = true

    /** The new order, with what has just gone still behind the one it stood behind. */
    fun update(things: List<T>, id: (T) -> Any): List<Any> {
        forgotten
        val now = things.map(id)
        if (isNew) first = now.toSet()
        isNew = false
        val all = now.toMutableList()
        order.forEachIndexed { index, one ->
            if (one !in all) all.add(order.take(index).lastOrNull { it in all }?.let { all.indexOf(it) + 1 } ?: 0, one)
        }
        order = all
        return all
    }

    fun forget(one: Any) {
        order = order - one
        first = first - one
        forgotten++
    }
}

private const val GoneMillis = 600L
