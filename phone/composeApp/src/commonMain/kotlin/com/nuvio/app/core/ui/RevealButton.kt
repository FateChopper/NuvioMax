package com.nuvio.app.core.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.nuvio.app.core.ui.icons.Icon
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_hide_secret
import nuvio.composeapp.generated.resources.settings_show_secret
import org.jetbrains.compose.resources.stringResource

/** The eye in a password field. */
@Composable
internal fun RevealButton(visible: Boolean, onToggle: () -> Unit) = IconButton(onClick = onToggle) {
    Icon(
        imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
        contentDescription = stringResource(if (visible) Res.string.settings_hide_secret else Res.string.settings_show_secret),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
