package com.nuvio.app.foldable.motion

import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.preferredFrameRate
import com.nuvio.app.FoldOptions

/**
 * The same for a menu while it opens and closes: Material moves its window's content as one layer, which asks for nothing,
 * so this draws along with it.
 */
@Composable
internal fun Modifier.menuFrameRate(open: Boolean): Modifier {
    val moves = remember { Animatable(0f) }
    LaunchedEffect(open) {
        val end = if (open) 1f else 0f
        // A closed menu that has just come onto the page has nothing to draw.
        if (moves.value != end) moves.animateTo(end, tween(MenuMillis, easing = LinearEasing))
    }
    return dialogFrameRate().drawBehind { moves.value }
}

/** A little longer than Material takes. */
private const val MenuMillis = 200

/** Asks for the browsing rate whenever a sheet or dialog moves; over a video it asks for nothing. */
@Composable
internal fun Modifier.dialogFrameRate(): Modifier =
    FoldOptions.dialogRate.let { if (it > 0f) preferredFrameRate(it) else this }
