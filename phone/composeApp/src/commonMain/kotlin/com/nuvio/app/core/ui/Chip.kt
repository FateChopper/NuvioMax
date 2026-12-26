package com.nuvio.app.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.pressScale
import com.nuvio.app.foldable.glass.LocalFoldAmbience
import com.nuvio.app.foldable.glass.foldPanel
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow

@Composable
fun Chip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tokens = MaterialTheme.nuvio
    val glass = LocalFoldAmbience.current
    val press = remember { MutableInteractionSource() }
    val fill by animateColorAsState(tokens.colors.overlaySelected.copy(alpha = if (selected) tokens.colors.overlaySelected.alpha else 0f), FoldMotion.fade())
    Surface(
        selected = selected,
        onClick = onClick,
        interactionSource = press,
        modifier = modifier.pressScale(press),
        enabled = enabled,
        shape = if (glass) CircleShape else RoundedCornerShape(NuvioTokens.Radius.md),
        color = if (glass) Color.Transparent else fill,
        contentColor = when {
            !enabled -> tokens.colors.textDisabled
            selected -> tokens.colors.textPrimary
            else -> tokens.colors.textMuted
        },
        border = if (glass && !selected) null else BorderStroke(
            width = tokens.borders.thin,
            color = when {
                selected -> tokens.colors.borderSelected
                enabled -> tokens.colors.borderStrong
                else -> tokens.colors.borderDefault
            },
        ),
    ) {
        Text(
            text = label,
            // Inside the surface: around it, the glass would be as tall as the touch target.
            modifier = (if (glass) Modifier.foldPanel().background(fill) else Modifier).padding(
                horizontal = NuvioTokens.Space.s12,
                vertical = tokens.components.chipVerticalPadding,
            ),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
