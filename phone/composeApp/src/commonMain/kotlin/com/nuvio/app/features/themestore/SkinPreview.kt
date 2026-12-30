package com.nuvio.app.features.themestore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.LocalBottomInsetsConsumed
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.core.ui.LocalFoldPosture
import com.nuvio.app.core.ui.LocalPosterCardStyle
import com.nuvio.app.core.ui.LocalPosterSources
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.canOpenCatalog
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.foldable.glass.FoldGlassSurface
import com.nuvio.app.foldable.glass.FoldGlassTokens
import com.nuvio.app.foldable.glass.FoldPageGlass
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_nav_home
import nuvio.composeapp.generated.resources.compose_nav_library
import nuvio.composeapp.generated.resources.compose_nav_profile
import nuvio.composeapp.generated.resources.compose_nav_search
import org.jetbrains.compose.resources.stringResource

/** The two screens of a foldable, as the store shows them. */
internal val CoverScreen = DpSize(360.dp, 760.dp)
internal val OpenScreen = DpSize(840.dp, 900.dp)

/** The user's own rows for the previews, or made-up ones while there are none. */
@Composable
internal fun rememberPreviewHome(): SkinHomeState {
    val home by HomeRepository.uiState.collectAsStateWithLifecycle()
    return remember(home) {
        if (home.sections.all { it.items.isEmpty() }) return@remember SampleHome
        val sections = home.sections.filter { it.items.isNotEmpty() }.take(6)
        previewState(
            heroes = home.heroItems.ifEmpty { sections.first().items }.take(PreviewHeroes),
            shelves = sections.withDuplicateSafeLazyKeys { it.key }.map { (section, key) ->
                SkinTitles("catalog:$key", section, section.items, section.canOpenCatalog(PreviewRow))
            },
        )
    }
}

private const val PreviewRow = 12
private const val PreviewHeroes = 5

/**
 * This Home as [skin]'s preview shows it: every theme starts at another title, so that the store is not the same few
 * posters over and over, and the rows leave the big titles for last. Made-up titles stay as they are: few have wide art.
 */
internal fun SkinHomeState.previewOf(skin: Skin): SkinHomeState {
    if (this === SampleHome) return this
    val turn = Skins.all.indexOf(skin).coerceAtLeast(0)
    val titles = shelves.filterIsInstance<SkinTitles>()
    val wide = (heroes.asSequence() + titles.asSequence().flatMap { it.items })
        .distinctBy { it.stableKey() }
        .filter { it.banner != null }
        .toList()
    val big = wide.ifEmpty { heroes }.previewItems(turn, PreviewHeroes)
    val taken = big.mapTo(mutableSetOf()) { it.stableKey() }
    return previewState(
        heroes = big,
        shelves = titles.map { shelf ->
            SkinTitles(shelf.key, shelf.section, shelf.items.previewItems(turn, PreviewRow, taken), shelf.opensAll)
        },
    )
}

/** Walk the row from a different place for each theme, saving featured titles for any unfilled slots. */
private fun List<MetaPreview>.previewItems(turn: Int, limit: Int, featured: Set<String> = emptySet()): List<MetaPreview> {
    if (size < 2) return this
    // A coprime step visits every starting place before it repeats.
    val step = generateSequence(PreviewHeroes) { it + 1 }.first { gcd(it, size) == 1 }
    val from = turn * step % size
    val result = ArrayList<MetaPreview>(minOf(size, limit))
    val deferred = ArrayList<MetaPreview>(featured.size)
    for (offset in indices) {
        val item = this[(from + offset) % size]
        if (featured.isNotEmpty() && item.stableKey() in featured) {
            deferred += item
        } else {
            result += item
            if (result.size == limit) return result
        }
    }
    result.addAll(deferred.take(limit - result.size))
    return result
}

private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

/** [choice] on a small [screen]: the theme's real Home and navigation, drawn small. Nothing in it can be tapped or read out. */
@Composable
internal fun SkinPreview(choice: SkinChoice, screen: DpSize, state: SkinHomeState, modifier: Modifier = Modifier) {
    val theme by ThemeSettingsRepository.selectedTheme.collectAsStateWithLifecycle()
    val amoled by ThemeSettingsRepository.amoledEnabled.collectAsStateWithLifecycle()
    val custom by ThemeSettingsRepository.customThemeColors.collectAsStateWithLifecycle()
    BoxWithConstraints(
        modifier.aspectRatio(screen.width / screen.height).clearAndSetSemantics {}.focusProperties { canFocus = false },
    ) {
        // In a collapsing frame a scaled grid cell and its spacing can both round to zero pixels.
        if (!constraints.hasBoundedWidth || minOf(constraints.maxWidth, constraints.maxHeight) < 16) return@BoxWithConstraints
        val density = LocalDensity.current.density * (maxWidth / screen.width)
        CompositionLocalProvider(
            LocalDensity provides Density(density, 1f),
            LocalSkinPreview provides true,
            LocalScreenActive provides false,
            LocalSaveableStateRegistry provides null,
            LocalBottomInsetsConsumed provides true,
            LocalFold provides null,
            LocalFoldPosture provides null,
            LocalPosterSources provides null,
            LocalPosterCardStyle provides null,
            LocalVerticalBarPadding provides PaddingValues(),
        ) {
            NuvioTheme(choice, theme, amoled, custom) {
                // The screen's own size, whatever rounding the frame had.
                Box(Modifier.size(screen).background(MaterialTheme.colorScheme.background)) { PreviewScreen(choice.skin, screen.width >= 600.dp, state) }
            }
        }
        // Taps go to the card, not to what is in the picture.
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial) }
        })
    }
}

@Composable
private fun PreviewScreen(skin: Skin, wide: Boolean, state: SkinHomeState) {
    val labels = listOf(
        stringResource(Res.string.compose_nav_home), stringResource(Res.string.compose_nav_search),
        stringResource(Res.string.compose_nav_library), stringResource(Res.string.compose_nav_profile),
    )
    val items = remember(labels) {
        listOf(Icons.Filled.Home, Icons.Rounded.Search, Icons.Rounded.VideoLibrary, Icons.Rounded.Person).zip(labels)
            .mapIndexed { index, (icon, label) -> FloatingNavigationItem(label, index == 0, {}, icon, isSearch = index == 1) }
    }
    val place = skin.navigation.place(wide)
    val list = rememberLazyListState()
    val scroll = remember(list) { SkinHomeScroll(list) }
    CompositionLocalProvider(LocalSkinTopBar provides if (place == SkinNavigationPlace.Top) SkinTopBarHeight else 0.dp) {
        Column {
            Box(Modifier.weight(1f)) {
                FoldPageGlass {
                    if (skin.home == SkinHomeKind.Nuvio) {
                        NuvioPreviewHome(state, wide)
                    } else {
                        SkinHome(state, scroll, Modifier.padding(start = if (place == SkinNavigationPlace.Start) skinRailWidth() else 0.dp), SkinPosture.Flat)
                    }
                }
                val floating = when (place) {
                    null -> null
                    SkinNavigationPlace.Top -> Alignment.TopCenter
                    SkinNavigationPlace.Start -> Alignment.CenterStart
                    SkinNavigationPlace.FloatingBottom -> Alignment.BottomCenter
                    SkinNavigationPlace.Bottom -> null
                }
                if (floating != null) SkinNavigation(skin.navigation, items, wide, null, Modifier.align(floating))
                if (place == null) PreviewDock(items, wide, Modifier.align(if (wide) Alignment.CenterStart else Alignment.BottomCenter))
            }
            if (place == SkinNavigationPlace.Bottom) SkinNavigation(skin.navigation, items, wide, null)
        }
    }
}

/** The app's own Home in outline: its hero, then its shelves. */
@Composable
private fun NuvioPreviewHome(state: SkinHomeState, wide: Boolean) {
    val base = MaterialTheme.colorScheme.background
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        state.heroes.firstOrNull()?.let { hero ->
            Box(Modifier.fillMaxWidth().height(if (wide) 420.dp else 440.dp)) {
                SkinArt(hero.banner, hero.name, Modifier.fillMaxSize(), hero.poster)
                Box(Modifier.fillMaxSize().skinScrim(base, 0.4f))
                Column(
                    Modifier.align(Alignment.BottomStart).padding(start = if (wide) 110.dp else 20.dp, end = 20.dp).widthIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SkinTitleArt(hero, MaterialTheme.typography.displayLarge)
                    SkinDetailsButton(hero, state, fill = Color.White, ink = Color(0xFF0C0A12))
                }
            }
        }
        val margin = if (wide) 110.dp else 20.dp
        state.shelves.take(3).forEach { shelf ->
            Column {
                SkinHeading(shelf.title, Modifier.padding(horizontal = margin))
                SkinShelfRow(shelf, state, rememberSkinPosters(if (wide) 130.dp else 116.dp), margin)
            }
        }
    }
}

@Composable
private fun PreviewDock(items: List<FloatingNavigationItem>, wide: Boolean, modifier: Modifier) {
    FoldGlassSurface(FoldGlassTokens.E2, null, modifier.padding(if (wide) 18.dp else 22.dp)) {
        val icons: @Composable () -> Unit = {
            items.forEach { item ->
                Box(Modifier.size(54.dp).clip(CircleShape).background(if (item.selected) Color.White.copy(alpha = 0.22f) else Color.Transparent), Alignment.Center) {
                    item.icon?.let { Icon(it, null, tint = Color.White) }
                }
            }
        }
        if (wide) Column(Modifier.padding(5.dp), Arrangement.spacedBy(6.dp)) { icons() } else Row(Modifier.padding(5.dp), Arrangement.spacedBy(6.dp)) { icons() }
    }
}
