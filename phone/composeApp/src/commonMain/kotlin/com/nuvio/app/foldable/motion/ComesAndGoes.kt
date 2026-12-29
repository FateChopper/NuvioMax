package com.nuvio.app.foldable.motion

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * [thing] in a row or, when [upright], in a column: its neighbours make room for it, and close up once it is null. It stays
 * as it was until it has gone. The gap to a neighbour belongs in [modifier], which grows and shrinks with it. [there] is false for a thing that is new to a row already on screen, so that it moves in.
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
    ) { (thing ?: last.thing)?.let { Box(modifier) { content(it) } } }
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
