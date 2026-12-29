package com.nuvio.app.features.themestore

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * A tile that turns over by itself to show its [back], and after a while back again; each [index] in its own time. A turn that
 * has begun always ends, so no tile is ever left standing on its edge. It keeps to its front wherever motion is turned off and
 * once the page has not been touched for a while. [front] keeps every click.
 */
@Composable
internal fun LiveTile(index: Int, modifier: Modifier = Modifier, back: (@Composable () -> Unit)?, front: @Composable () -> Unit) {
    val live = LocalSkinLive.current
    val turn = remember { Animatable(0f) }
    val moving = back != null && live.deviceAllows
    LaunchedEffect(moving, index) {
        if (!moving) return@LaunchedEffect turn.snapTo(0f)
        delay(2_600L + index * 1_700L % 9_100L)
        while (true) {
            if (live.idle < TurnsFor) {
                turn.animateTo(1f, Turn)
                delay(4_200)
                turn.animateTo(0f, Turn)
            }
            delay(7_000L + index * 900L % 4_000L)
        }
    }
    Box(modifier) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                cameraDistance = 14f * density
                val hidden = turn.value >= 0.5f
                // Behind the back it lies flat again, so that a finger still finds it.
                rotationX = if (hidden) 0f else turn.value * 180f
                alpha = if (hidden) 0f else 1f
            },
        ) { front() }
        if (moving) {
            Box(
                Modifier.fillMaxSize().clearAndSetSemantics {}.graphicsLayer {
                    cameraDistance = 14f * density
                    rotationX = (turn.value - 1f) * 180f
                    alpha = if (turn.value >= 0.5f) 1f else 0f
                },
            ) { back?.invoke() }
        }
    }
}

private const val TurnsFor = 60f
private val Turn = spring<Float>(dampingRatio = 0.78f, stiffness = 90f)

/** The back of a tile in the theme's colour: what the title is about, in as much room as there is. */
@Composable
internal fun TileStory(tile: SkinTile, corner: Dp, lines: Int, fill: Color = MaterialTheme.colorScheme.primary, ink: Color = MaterialTheme.colorScheme.onPrimary) {
    Column(Modifier.fillMaxSize().background(fill, RoundedCornerShape(corner)).padding(12.dp), Arrangement.spacedBy(4.dp)) {
        Text(tile.title, color = ink, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
        tile.detail?.let { Text(it, color = ink, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        tile.about?.let { Text(it, color = ink, style = MaterialTheme.typography.bodyMedium, maxLines = lines, overflow = TextOverflow.Ellipsis) }
    }
}

/** Only a title with something to say has a back. */
internal val SkinTile.hasStory: Boolean get() = !opensAll && !blurred && about != null
