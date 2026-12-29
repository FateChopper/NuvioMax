package com.nuvio.app.foldable.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalHaptics
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.FoldMotion
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal val FoldLevelWidth = 52.dp

/** How much longer the capsule gets when it is pulled a whole length past its end. */
private const val PullStretch = 0.24f

/** The screen's brightness or the volume as an upright capsule filled to its level: tap or drag anywhere on it. */
@Composable
internal fun FoldLevelCapsule(
    icon: (Float) -> ImageVector,
    label: String,
    glass: FoldPlayerGlass,
    /** False while the controls are dimmed: the level is not read then. */
    active: Boolean,
    read: () -> Float?,
    write: (Float) -> Float?,
    onInteraction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var level by remember { mutableStateOf(read()) }
    var adjusting by remember { mutableStateOf(false) }
    LaunchedEffect(adjusting, active) {
        if (!active || adjusting) return@LaunchedEffect
        level = read()
        while (true) {
            delay(1000)
            level = read()
        }
    }
    val fraction = level?.coerceIn(0f, 1f) ?: 0f
    val haptics = LocalHaptics.current
    val detents = remember(haptics) { Detents(haptics::play) }
    val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val shown = animateFloatAsState(fraction, if (adjusting) snap() else FoldMotion.settle(), label = "levelShown")
    val update by rememberUpdatedState { value: Float ->
        level = write(value.coerceIn(0f, 1f)) ?: level
        level?.let(detents::level)
        // Past its end the capsule stretches after the finger, less and less.
        val past = value - value.coerceIn(0f, 1f)
        scope.launch { pull.snapTo(past / (1f + abs(past))) }
    }
    val release by rememberUpdatedState {
        adjusting = false
        detents.end()
        scope.launch { pull.animateTo(0f, FoldMotion.lively()) }
    }
    Column(
        modifier.width(FoldLevelWidth)
            .graphicsLayer {
                val stretch = abs(pull.value) * PullStretch
                transformOrigin = TransformOrigin(0.5f, if (pull.value > 0f) 1f else 0f)
                scaleY = 1f + stretch
                scaleX = 1f - stretch / 2
            }
            .foldPlayerGlass(glass)
            .drawBehind {
                // The empty part is sunk rather than the full one lit, so the figure on it stays readable.
                val surface = size.height * (1f - shown.value)
                drawRect(Color.Black.copy(alpha = 0.3f), size = Size(size.width, surface))
                drawLine(Color.White.copy(alpha = if (adjusting) 1f else 0.7f), Offset(0f, surface), Offset(size.width, surface), 2.dp.toPx())
            }
            .pointerInput(Unit) { 
                detectTapGestures {
                    detents.start(-1)
                    update(1f - it.y / size.height)
                    release()
                }
             }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = {
                        adjusting = true
                        level?.let(detents::hold)
                    },
                    onDragEnd = { release() },
                    onDragCancel = { release() },
                ) { change, _ ->
                    change.consume()
                    update(1f - change.position.y / size.height)
                }
            }
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (level != null) {
                    setProgress { value ->
                        val applied = value.takeIf { it.isFinite() }?.let { write(it.coerceIn(0f, 1f)) } ?: return@setProgress false
                        level = applied
                        onInteraction()
                        true
                    }
                }
            }
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FoldTimeText("${(fraction * 100).roundToInt()}%", Modifier.clearAndSetSemantics { })
        Spacer(Modifier.weight(1f))
        Icon(icon(fraction), null, Modifier.size(22.dp), Color.White)
    }
}
