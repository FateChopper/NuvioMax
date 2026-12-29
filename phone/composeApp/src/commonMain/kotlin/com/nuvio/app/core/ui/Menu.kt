package com.nuvio.app.core.ui

import com.nuvio.app.foldable.motion.menuFrameRate
import androidx.compose.foundation.shape.RoundedCornerShape
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.menuCorner
import com.nuvio.app.features.themestore.menuRowCorner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.nuvio.app.foldable.glass.FoldSheetGlass
import com.nuvio.app.foldable.motion.sinks

private val MenuMinWidth = 180.dp

@Composable
fun Menu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(NuvioTokens.Space.none, NuvioTokens.Space.s6),
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.menuFrameRate(expanded).widthIn(min = MenuMinWidth),
        offset = offset,
        shape = RectangleShape,
        containerColor = Color.Transparent,
        shadowElevation = NuvioTokens.Space.none,
    ) {
        FoldSheetGlass(cornerRadius = minOf(NuvioTokens.Space.s20, LocalSkin.current.skin.menuCorner)) {
            Column(Modifier.fillMaxWidth().padding(vertical = NuvioTokens.Space.s8), content = content)
        }
    }
}

@Composable
fun MenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = NuvioTokens.Space.s8)
            .sinks()
            .clip(RoundedCornerShape(LocalSkin.current.skin.menuRowCorner))
            .chosenFill(selected, tokens.colors.accent.copy(alpha = tokens.opacity.hover))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(NuvioTokens.Space.s12),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.SemiBold else null,
            color = if (enabled) tokens.colors.textPrimary else tokens.colors.textDisabled,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ChosenTick(selected)
    }
}
