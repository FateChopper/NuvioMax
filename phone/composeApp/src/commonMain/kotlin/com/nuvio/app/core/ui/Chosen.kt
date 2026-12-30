package com.nuvio.app.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.FoldMotion

/** The fill of something that is chosen or not. One turns into the other, and only by drawing. */
@Composable
internal fun Modifier.chosenFill(
    chosen: Boolean,
    color: Color,
    off: Color = color.copy(alpha = 0f),
    shape: Shape = RectangleShape,
): Modifier {
    val fill = animateColorAsState(if (chosen) color else off, FoldMotion.fade())
    return drawBehind {
        if (shape === RectangleShape) drawRect(fill.value)
        else drawOutline(shape.createOutline(size, layoutDirection, this), fill.value)
    }
}

/** The tick at the end of a chosen row. It pops up where the choice went to. */
@Composable
internal fun RowScope.ChosenTick(chosen: Boolean) =
    AnimatedVisibility(
        chosen,
        enter = fadeIn(FoldMotion.fade()) + scaleIn(FoldMotion.letGo(), initialScale = 0.4f),
        exit = fadeOut(FoldMotion.press()) + scaleOut(FoldMotion.press(), targetScale = 0.6f),
    ) {
        Icon(Icons.Rounded.Check, null, Modifier.size(MaterialTheme.nuvio.icons.md), MaterialTheme.nuvio.colors.accent)
    }
