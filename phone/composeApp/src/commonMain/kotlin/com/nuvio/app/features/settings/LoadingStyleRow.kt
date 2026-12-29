package com.nuvio.app.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.player.LoadingAnimation
import com.nuvio.app.features.player.LoadingStyle
import com.nuvio.app.features.player.LoadingStyleSettings
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.loading_style
import nuvio.composeapp.generated.resources.loading_style_description
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

/** The loading animations side by side, each moving, on the dark they will be seen on. */
@Composable
internal fun LoadingStyleRow(isTablet: Boolean) {
    val chosen by LoadingStyleSettings.style.collectAsState()
    SettingsChipRow(
        title = stringResource(Res.string.loading_style),
        description = stringResource(Res.string.loading_style_description),
        isTablet = isTablet,
    ) {
        LoadingStyle.entries.forEach { style ->
            val shape = RoundedCornerShape(16.dp)
            val selected = style == chosen
            Column(
                Modifier
                    .width(96.dp)
                    .sinks()
                    .clip(shape)
                    .background(Color(0xFF14161C))
                    .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.12f), shape)
                    .selectable(selected, role = Role.RadioButton) { LoadingStyleSettings.choose(style) }
                    .padding(horizontal = 6.dp, vertical = 12.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterHorizontally,
            ) {
                LoadingAnimation(size = 48.dp, style = style)
                Text(
                    stringResource(style.label),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = if (selected) 1f else 0.78f),
                    textAlign = TextAlign.Center,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
