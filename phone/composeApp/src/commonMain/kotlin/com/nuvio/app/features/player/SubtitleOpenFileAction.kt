package com.nuvio.app.features.player

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvio
import kotlin.math.max
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.subtitle_open_file
import org.jetbrains.compose.resources.stringResource

/**
 * In the Languages rail's title line: opens the system picker for an SRT/VTT/ASS file (FoldSubtitleFile.kt). Out of
 * the list, it is in view before any scroll on short windows and never under the list's end fade. A light
 * pill on the dark glass ([NuvioColorTokens.controlFillOnGlass], ≥ 3:1 against the panel, WCAG 1.4.11) under a dark
 * label ([NuvioColorTokens.controlInkOnGlass], ≥ 4.5:1): a white label cannot hold 4.5:1 on a fill light enough for 3:1.
 */
@Composable
internal fun SubtitleOpenFileAction(onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .outsetTouchTarget(shape = shape, onClick = onClick)
            .background(MaterialTheme.nuvio.colors.controlFillOnGlass, shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.FolderOpen,
            contentDescription = null,
            tint = MaterialTheme.nuvio.colors.controlInkOnGlass,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = stringResource(Res.string.subtitle_open_file),
            modifier = Modifier.weight(1f, fill = false),
            color = MaterialTheme.nuvio.colors.controlInkOnGlass,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A clickable whose hit area (and semantics/touch bounds) is at least [minSize] square while it still takes only its
 * visual size in layout: the ~28 dp Open file pill gets a 48 dp target without pushing the rail
 * titles out of level. The outer layout reports the pill's size and centres the larger target over it; the ripple
 * stays inside [shape].
 */
@Composable
private fun Modifier.outsetTouchTarget(
    shape: Shape,
    minSize: Dp = 48.dp,
    onClick: () -> Unit,
): Modifier {
    val visualSize = remember { IntArray(2) }
    val interactionSource = remember { MutableInteractionSource() }
    val indication = LocalIndication.current
    return this
        .layout { measurable, constraints ->
            val target = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity))
            val (width, height) = visualSize
            layout(width, height) { target.place((width - target.width) / 2, (height - target.height) / 2) }
        }
        .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick)
        .layout { measurable, constraints ->
            val visual = measurable.measure(constraints)
            visualSize[0] = visual.width
            visualSize[1] = visual.height
            val width = max(visual.width, minSize.roundToPx())
            val height = max(visual.height, minSize.roundToPx())
            layout(width, height) { visual.place((width - visual.width) / 2, (height - visual.height) / 2) }
        }
        .clip(shape)
        .indication(interactionSource, indication)
}
