package com.nuvio.app.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButtonColors
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import com.nuvio.app.foldable.glass.LocalFoldAmbience
import com.nuvio.app.foldable.motion.pressScale
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.Checkbox as MaterialCheckbox
import androidx.compose.material3.FilterChip as MaterialFilterChip
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.IconToggleButton as MaterialIconToggleButton
import androidx.compose.material3.OutlinedButton as MaterialOutlinedButton
import androidx.compose.material3.RadioButton as MaterialRadioButton
import androidx.compose.material3.Switch as MaterialSwitch
import androidx.compose.material3.TextButton as MaterialTextButton

// Material's controls with the app's own touch: they go in under the finger, spring back and click. Use these in place of
// Material's, which only ripple.

/** [onChange] with the click of a lever going up or down. For a row that is a switch or a box to tick as a whole. */
@Composable
internal fun felt(onChange: (Boolean) -> Unit): (Boolean) -> Unit {
    val haptics = LocalHaptics.current
    return { on ->
        haptics.play(if (on) Feel.On else Feel.Off)
        onChange(on)
    }
}

@Composable
internal fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    MaterialButton(
        onClick, modifier.pressScale(press, Feel.Main), enabled, shape, colors,
        border = border, contentPadding = contentPadding, interactionSource = press, content = content,
    )
}

@Composable
internal fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    MaterialOutlinedButton(
        onClick, modifier.pressScale(press), enabled, shape, colors,
        border = border, contentPadding = contentPadding, interactionSource = press, content = content,
    )
}

@Composable
internal fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    MaterialTextButton(
        onClick, modifier.pressScale(press), enabled, shape, colors,
        contentPadding = contentPadding, interactionSource = press, content = content,
    )
}

@Composable
internal fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    MaterialIconButton(onClick, modifier.pressScale(press), enabled, colors, interactionSource = press, content = content)
}

@Composable
internal fun IconToggleButton(checked: Boolean, onCheckedChange: (Boolean) -> Unit, content: @Composable () -> Unit) {
    val press = remember { MutableInteractionSource() }
    MaterialIconToggleButton(checked, felt(onCheckedChange), Modifier.pressScale(press), interactionSource = press, content = content)
}

/** A choice among a few. Looks like [Chip], and can hold icons. */
@Composable
internal fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = if (LocalFoldAmbience.current) CircleShape else RoundedCornerShape(NuvioTokens.Radius.md),
    colors: SelectableChipColors = MaterialTheme.nuvio.colors.let {
        FilterChipDefaults.filterChipColors(
            labelColor = it.textMuted,
            selectedContainerColor = it.overlaySelected,
            selectedLabelColor = it.textPrimary,
            selectedLeadingIconColor = it.textPrimary,
            selectedTrailingIconColor = it.textPrimary,
        )
    },
    border: BorderStroke? = MaterialTheme.nuvio.colors.let {
        BorderStroke(
            width = MaterialTheme.nuvio.borders.thin,
            color = if (selected) it.borderSelected else if (enabled) it.borderStrong else it.borderDefault,
        )
    },
) {
    val press = remember { MutableInteractionSource() }
    MaterialFilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier.pressScale(press),
        enabled = enabled,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = shape,
        colors = colors,
        border = border,
        interactionSource = press,
    )
}

/** Without [onCheckedChange] it only shows the state of the row around it, which then has to be [felt]. */
@Composable
internal fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SwitchColors = MaterialTheme.nuvio.colors.let {
        SwitchDefaults.colors(
            checkedThumbColor = it.onAccent,
            checkedTrackColor = it.accent,
            uncheckedThumbColor = it.textMuted,
            uncheckedTrackColor = it.borderDefault,
        )
    },
) {
    val press = remember { MutableInteractionSource() }
    MaterialSwitch(checked, onCheckedChange?.let { felt(it) }, modifier.pressScale(press), enabled = enabled, colors = colors, interactionSource = press)
}

@Composable
internal fun Checkbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: CheckboxColors = CheckboxDefaults.colors(),
) {
    val press = remember { MutableInteractionSource() }
    MaterialCheckbox(checked, onCheckedChange?.let { felt(it) }, modifier.pressScale(press), enabled, colors, interactionSource = press)
}

@Composable
internal fun RadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: RadioButtonColors = RadioButtonDefaults.colors(),
) {
    val press = remember { MutableInteractionSource() }
    MaterialRadioButton(selected, onClick, modifier.pressScale(press), enabled, colors, interactionSource = press)
}
