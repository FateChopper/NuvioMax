package com.nuvio.app.features.themestore

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.foldable.glass.FoldGlassTokens
import androidx.compose.material3.MaterialTheme

/** The corner of a dialog, a menu or a sheet in this theme: glass keeps the app's own. */
internal val Skin.menuCorner: Dp
    get() = when {
        glass -> FoldGlassTokens.E3.cornerRadius
        pages.menu == SkinMenu.Column -> cardCorner.coerceAtMost(8.dp)
        else -> (cardCorner * 1.3f).coerceAtMost(FoldGlassTokens.E3.cornerRadius)
    }

/** A column reaches the edges of the screen, as on a console; the other sheets float a little above them. */
internal val Skin.menuFillsWidth: Boolean get() = pages.menu == SkinMenu.Column

/** The corner of one row in a menu, never rounder than what it stands in. */
internal val Skin.menuRowCorner: Dp get() = minOf(buttonCorner, 24.dp, menuCorner)

/** Whether every row has a face of its own, instead of a line between groups. */
internal val Skin.menuRowsHaveFaces: Boolean get() = pages.menu != SkinMenu.Side

/** The corner of a console's tiles, which are large: never rounder than the theme's cards. */
internal val Skin.tileCorner: Dp get() = minOf(buttonCorner, cardCorner)

/** The room between two rows. */
internal val Skin.menuRowGap: Dp get() = if (menuRowsHaveFaces) 6.dp else 0.dp

/** A row of a menu in the theme's shape and, where it has one, on its face. */
@Composable
internal fun Modifier.menuRow(): Modifier {
    val skin = LocalSkin.current.skin
    val face = if (skin.menuRowsHaveFaces) MaterialTheme.nuvio.colors.surfaceCard else Color.Transparent
    return clip(RoundedCornerShape(skin.menuRowCorner)).background(face)
}
