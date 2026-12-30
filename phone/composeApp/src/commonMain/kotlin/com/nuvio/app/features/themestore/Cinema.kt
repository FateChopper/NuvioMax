package com.nuvio.app.features.themestore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Other themes also use framed details, poster shelves and a line player. Only Binge Night gets this treatment. */
internal val Skin.cinematic: Boolean get() = this == Skins.BingeNight

/** Keep the landscape artwork clear on the far side of the title. In portrait the title sits along the bottom. */
internal fun Modifier.cinemaShade(wide: Boolean) = drawWithCache {
    val black = Color.Black
    val vertical = Brush.verticalGradient(
        0f to black.copy(alpha = 0.68f),
        0.29f to black.copy(alpha = 0.04f),
        0.52f to black.copy(alpha = if (wide) 0.12f else 0.34f),
        0.86f to black.copy(alpha = 0.92f),
        1f to black,
    )
    val side = if (wide) {
        val start = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width
        Brush.horizontalGradient(
            listOf(black.copy(alpha = 0.91f), black.copy(alpha = 0f)),
            startX = start,
            endX = start + (size.width - 2 * start) * 0.78f,
        )
    } else null
    onDrawBehind {
        drawRect(vertical)
        if (side != null) drawRect(side)
    }
}

@Composable
internal fun CinemaMark(height: Dp = 22.dp) {
    Box(Modifier.width(4.dp).height(height).background(MaterialTheme.colorScheme.primary))
}

/** A flat phone still shows part of the row below. A bent screen supplies its own pane height. */
internal fun billboardHeight(width: Dp, height: Dp): Dp = if (width < 600.dp) {
    minOf(width * 1.65f, height * 0.72f).coerceIn(350.dp, 660.dp)
} else {
    (height * 0.62f).coerceIn(290.dp, 620.dp)
}
