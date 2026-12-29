package com.nuvio.app.features.themestore

import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.HingeStack
import com.nuvio.app.foldable.motion.FoldMotion
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.skin_switcher_any
import nuvio.composeapp.generated.resources.skin_switcher_back
import nuvio.composeapp.generated.resources.skin_switcher_hint
import nuvio.composeapp.generated.resources.skin_switcher_keep
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

/** Themes to try on over the user's own Home, which changes behind the panel at each tap. Back puts the old one on again. */
@Composable
internal fun SkinSwitcher(active: Boolean, onShown: () -> Unit) {
    val before by SkinRepository.before.collectAsStateWithLifecycle()
    val shown = before != null && active
    LaunchedEffect(shown) { if (shown) onShown() }
    PlatformBackHandler(enabled = shown, onBack = SkinRepository::goBack)
    AnimatedVisibility(
        shown,
        Modifier.fillMaxSize(),
        enter = slideInVertically(FoldMotion.travel()) { it / 3 } + fadeIn(FoldMotion.fade()),
        exit = slideOutVertically(FoldMotion.travel()) { it / 3 } + fadeOut(FoldMotion.fade()),
    ) {
        if (LocalFold.current != null) {
            HingeStack(Modifier.fillMaxSize(), top = {}, bottom = { Box(Modifier.fillMaxSize(), Alignment.BottomCenter) { SwitcherPanel() } })
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // On an open screen the panel keeps to one half, clear of the crease.
                val wide = maxWidth >= 600.dp
                Box(Modifier.align(if (wide) Alignment.BottomEnd else Alignment.BottomCenter).then(if (wide) Modifier.fillMaxWidth(0.5f).padding(12.dp) else Modifier), Alignment.BottomCenter) {
                    SwitcherPanel()
                }
            }
        }
    }
}

@Composable
private fun SwitcherPanel() {
    val choice by SkinRepository.choice.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    val list = rememberLazyListState(Skins.all.indexOf(choice.skin).coerceAtLeast(0))
    // A theme picked by chance may be far along the row.
    LaunchedEffect(choice.skin) {
        val at = Skins.all.indexOf(choice.skin)
        if (list.layoutInfo.visibleItemsInfo.none { it.index == at && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }) list.animateScrollToItem((at - 1).coerceAtLeast(0))
    }
    Column(
        Modifier.widthIn(max = 560.dp).fillMaxWidth().shadow(18.dp, shape).background(colors.surface, shape).border(1.dp, colors.outline, shape)
            .pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(WindowInsets.navigationBars).padding(vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // A phone on its side has less height than this takes: the choice scrolls, the buttons stay.
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(choice.skin.name, Modifier.semantics { heading() }, color = colors.onSurface, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                    Text(stringResource(Res.string.skin_switcher_hint), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                Box(
                    Modifier.jelly().size(52.dp).clip(CircleShape).background(colors.surfaceVariant).clickable(role = Role.Button, onClick = SkinRepository::tryAny),
                    Alignment.Center,
                ) { Icon(Icons.Rounded.Casino, stringResource(Res.string.skin_switcher_any), Modifier.size(28.dp), colors.onSurface) }
            }
            LazyRow(Modifier.fillMaxWidth().selectableGroup(), list, PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(Skins.all, key = { it.id }) { skin ->
                    Swatch(skin, skin == choice.skin) { if (skin != choice.skin) SkinRepository.tryOn(SkinRepository.before.value?.takeIf { it.skin == skin } ?: Skins.decode(skin.id)) }
                }
            }
            if (choice.skin.palettes.size > 1) SkinVersions(choice, Modifier.padding(horizontal = 20.dp)) { SkinRepository.tryOn(it) }
        }
        Row(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp)) {
            SkinButton(stringResource(Res.string.skin_switcher_keep), SkinRepository::keep, Modifier.weight(1f))
            SkinButton(stringResource(Res.string.skin_switcher_back), SkinRepository::goBack, Modifier.weight(1f), fill = colors.surfaceVariant, ink = colors.onSurface)
        }
    }
}

/** A theme's page and accent colours, with its letters on them. */
@Composable
private fun Swatch(skin: Skin, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val palette = skin.palettes.firstOrNull()
    val face = RoundedCornerShape(16.dp)
    Column(
        Modifier.sinks().clip(RoundedCornerShape(20.dp)).selectable(on, role = Role.RadioButton, onClick = onClick).padding(4.dp).widthIn(max = 84.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(76.dp, 84.dp)
                .border(if (on) 3.dp else 1.dp, if (on) colors.primary else colors.outline, face).padding(if (on) 5.dp else 0.dp).clip(RoundedCornerShape(if (on) 11.dp else 16.dp))
                .background(Brush.verticalGradient(listOf(palette?.background ?: Color(0xFF14121C), palette?.backgroundEnd ?: Color(0xFF14121C)))),
            Alignment.Center,
        ) {
            Text(
                "Aa",
                color = palette?.ink ?: Color.White,
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = skin.typeface.fontFamily() ?: MaterialTheme.typography.titleLarge.fontFamily, fontSize = 26.sp, fontWeight = FontWeight.Bold),
            )
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp).size(30.dp, 5.dp).background(palette?.accent ?: Color.White, RoundedCornerShape(3.dp)))
        }
        Text(
            skin.name,
            color = if (on) colors.onSurface else colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Normal),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
