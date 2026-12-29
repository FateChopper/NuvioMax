package com.nuvio.app.foldable

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvio

/**
 * What a page shows while it has nothing in it yet: a small fan of empty posters with [icon] on the front one, what will
 * be here, and the way to fill it. In the middle of the page, or of its first half while the screen is bent.
 */
@Composable
internal fun FoldEmptyPage(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    val tokens = MaterialTheme.nuvio
    Box(modifier.endBeforeVerticalHinge(halfOpenedOnly = true).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .semantics { isTraversalGroup = true }
                .padding(horizontal = 24.dp, vertical = 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.padding(bottom = 28.dp), contentAlignment = Alignment.Center) {
                EmptyPoster(-52.dp, -10f)
                EmptyPoster(52.dp, 10f)
                EmptyPoster(0.dp, 0f, icon)
            }
            Text(title, style = MaterialTheme.typography.titleLarge, color = tokens.colors.textPrimary, textAlign = TextAlign.Center)
            message?.let {
                Text(
                    text = it,
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
            actionLabel?.let { NuvioPrimaryButton(text = it, modifier = Modifier.padding(top = 24.dp), onClick = onAction) }
        }
    }
}

@Composable
private fun EmptyPoster(x: Dp, tilt: Float, icon: ImageVector? = null) {
    val light = MaterialTheme.nuvio.colors.textPrimary
    val shape = RoundedCornerShape(16.dp)
    val side = icon == null
    Box(
        modifier = Modifier
            .offset(x = x, y = if (side) 10.dp else 0.dp)
            .rotate(tilt)
            .size(width = if (side) 80.dp else 96.dp, height = if (side) 120.dp else 144.dp)
            .background(Brush.verticalGradient(listOf(light.copy(alpha = 0.14f), light.copy(alpha = 0.03f))), shape)
            .border(1.dp, Brush.verticalGradient(listOf(light.copy(alpha = 0.45f), light.copy(alpha = 0.08f))), shape),
        contentAlignment = Alignment.Center,
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = light, modifier = Modifier.size(32.dp)) }
    }
}
