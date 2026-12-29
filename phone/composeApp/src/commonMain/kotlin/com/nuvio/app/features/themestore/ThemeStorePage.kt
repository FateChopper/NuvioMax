package com.nuvio.app.features.themestore

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.movingItem
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.foldable.foldSheetBelowHinge
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collections_tab_all
import nuvio.composeapp.generated.resources.skin_live
import nuvio.composeapp.generated.resources.theme_store_apply
import nuvio.composeapp.generated.resources.theme_store_in_use
import nuvio.composeapp.generated.resources.theme_store_intro
import nuvio.composeapp.generated.resources.theme_store_names
import nuvio.composeapp.generated.resources.skin_follows_device
import nuvio.composeapp.generated.resources.skin_switcher_open
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

/** The kind of themes the store shows, or all of them. It stays while the app runs, so that coming back finds the same page. */
private var shownGroup by mutableStateOf<SkinGroup?>(null)

/** How many themes one item of the page holds: few, as each is a whole Home in small, and a row on a wide page. */
private const val ThemesAtOnce = 4

/** Settings → Look → Theme store: every skin with a live picture of the user's own Home in it. */
internal fun LazyListScope.themeStoreContent(isTablet: Boolean) {
    movingItem("theme_store_intro") {
        Column {
        Text(
            stringResource(Res.string.theme_store_intro),
            Modifier.fillMaxWidth().padding(horizontal = if (isTablet) 4.dp else 2.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        SkinButton(stringResource(Res.string.skin_switcher_open), SkinRepository::startTrying, Modifier.padding(top = 14.dp), Icons.Rounded.Palette)
        }
    }
    movingItem("theme_store_groups") {
        val names = listOf(stringResource(Res.string.collections_tab_all)) + SkinGroup.entries.map { stringResource(it.title) }
        ShelfChips(names, shownGroup?.let { it.ordinal + 1 } ?: 0, 0.dp) { shownGroup = SkinGroup.entries.getOrNull(it - 1) }
    }
    SkinGroup.entries.filter { shownGroup == null || it == shownGroup }.forEach { group ->
        Skins.all.filter { it.group == group }.chunked(ThemesAtOnce).forEachIndexed { index, skins ->
            movingItem("theme_store_${group.name}_$index", contentType = "themes") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (index == 0) {
                        Text(
                            stringResource(group.title),
                            Modifier.padding(top = 8.dp).semantics { heading() },
                            color = MaterialTheme.colorScheme.onBackground,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                    SkinShelf(skins)
                }
            }
        }
    }
    movingItem("theme_store_names", contentType = "note") {
        Text(
            stringResource(Res.string.theme_store_names),
            Modifier.padding(horizontal = if (isTablet) 4.dp else 2.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun SkinShelf(skins: List<Skin>) {
    val state = rememberPreviewHome()
    val inUse by SkinRepository.choice.collectAsStateWithLifecycle()
    var opened by remember { mutableStateOf<Skin?>(null) }
    BoxWithConstraints {
        val gap = 14.dp
        val columns = if (maxWidth < 640.dp) 2 else ThemesAtOnce
        val width = (maxWidth - gap * (columns - 1)) / columns
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            skins.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { skin -> SkinCard(skin, skin == inUse.skin, state, width) { opened = skin } }
                }
            }
        }
    }
    opened?.let { skin -> SkinSheet(skin, inUse, state) { opened = null } }
}

@Composable
private fun SkinCard(skin: Skin, inUse: Boolean, state: SkinHomeState, width: Dp, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.width(width).sinks().clip(shape).clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            SkinPreview(
                remember(skin) { Skins.decode(skin.id) },
                CoverScreen,
                remember(skin, state) { state.previewOf(skin) },
                Modifier.fillMaxWidth().clip(shape).border(if (inUse) 3.dp else 1.dp, if (inUse) colors.primary else colors.outline, shape),
            )
            if (skin.live) LiveTag(Modifier.align(Alignment.TopEnd).padding(9.dp))
        }
        Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(skin.name, color = colors.onBackground, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (inUse) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), colors.primary)
                    Text(stringResource(Res.string.theme_store_in_use), color = colors.primary, style = MaterialTheme.typography.labelLarge)
                }
            } else {
                Text(stringResource(skin.tagline), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** On themes whose Home moves by itself. */
@Composable
private fun LiveTag(modifier: Modifier) = Text(
    stringResource(Res.string.skin_live),
    modifier.background(MaterialTheme.colorScheme.primary, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
    color = MaterialTheme.colorScheme.onPrimary,
    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
    maxLines = 1,
)

/** One skin up close, on the cover and unfolded, with its versions and the button that puts it on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SkinSheet(skin: Skin, inUse: SkinChoice, state: SkinHomeState, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val home = remember(skin, state) { state.previewOf(skin) }
    var choice by remember(skin) { mutableStateOf(if (inUse.skin == skin) inUse else Skins.decode(skin.id)) }
    val close: () -> Unit = { scope.launch { dismissNuvioBottomSheet(sheetState = sheet, onDismiss = onDismiss) } }
    NuvioModalBottomSheet(onDismissRequest = close, modifier = Modifier.foldSheetBelowHinge(), sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) {
                val shapes = CoverScreen.width / CoverScreen.height + OpenScreen.width / OpenScreen.height
                val height = minOf((maxWidth - 12.dp) / shapes, if (LocalFold.current != null) 150.dp else 340.dp)
                val darkDevice = isSystemInDarkTheme()
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(CoverScreen, OpenScreen).forEach { screen ->
                        val shape = RoundedCornerShape(14.dp)
                        SkinPreview(
                            choice.on(darkDevice),
                            screen,
                            home,
                            Modifier.width(height * (screen.width / screen.height)).clip(shape).border(1.dp, MaterialTheme.colorScheme.outline, shape),
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(skin.name, Modifier.semantics { heading() }, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 26.sp, lineHeight = 32.sp))
                Text(stringResource(skin.description), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            }
            if (skin.palettes.size > 1) {
                SkinVersions(choice) { choice = it }
            }
            val on = choice == inUse
            SkinButton(
                stringResource(if (on) Res.string.theme_store_in_use else Res.string.theme_store_apply),
                onClick = {
                    if (!on) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        SkinRepository.apply(choice)
                    }
                    close()
                },
                Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Check.takeIf { on },
                fill = if (on) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary,
                ink = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/** The versions of the chosen theme, and the one that is light or dark as the device is. */
@Composable
internal fun SkinVersions(choice: SkinChoice, modifier: Modifier = Modifier, onChoose: (SkinChoice) -> Unit) {
    if (choice.skin.palettes.size < 2) return
    Row(Modifier.horizontalScroll(rememberScrollState()).then(modifier).selectableGroup(), Arrangement.spacedBy(8.dp)) {
        choice.skin.palettes.forEach { palette ->
            PaletteChip(palette, palette == choice.palette && !choice.followsDevice) { onChoose(SkinChoice(choice.skin, palette)) }
        }
        if (choice.skin.hasDayAndNight) {
            val (day, night) = choice.skin.palettes.partition { it.light }.let { it.first.first() to it.second.first() }
            VersionChip(stringResource(Res.string.skin_follows_device), day.background, night.background, choice.followsDevice) {
                onChoose(SkinChoice(choice.skin, choice.skin.palettes.first(), followsDevice = true))
            }
        }
    }
}

@Composable
private fun PaletteChip(palette: SkinPalette, on: Boolean, onClick: () -> Unit) = VersionChip(palette.name, palette.background, palette.accent, on, onClick)

@Composable
private fun VersionChip(name: String, first: Color, second: Color, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.sinks().clip(CircleShape).border(if (on) 2.dp else 1.dp, if (on) colors.primary else colors.outline, CircleShape)
            .selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(24.dp).background(Brush.linearGradient(0.5f to first, 0.5f to second), CircleShape)
                .border(1.dp, colors.outline, CircleShape),
        )
        Spacer(Modifier.width(10.dp))
        Text(name, color = colors.onSurface, style = MaterialTheme.typography.labelLarge)
    }
}
