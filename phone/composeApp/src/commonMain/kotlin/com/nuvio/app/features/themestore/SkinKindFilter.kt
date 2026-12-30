package com.nuvio.app.features.themestore

import com.nuvio.app.core.ui.chosenFill
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.MetaPreview
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collections_tab_all
import nuvio.composeapp.generated.resources.media_movies
import nuvio.composeapp.generated.resources.media_series
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

private enum class Kind { All, Series, Movies }

private val SeriesTypes = setOf("series", "show", "tv", "tvshow", "anime")

private fun MetaPreview.kind() = if (type.lowercase() in SeriesTypes) Kind.Series else Kind.Movies

private fun SkinHomeState.only(kind: Kind): SkinHomeState {
    if (kind == Kind.All) return this
    return SkinHomeState(
        heroes = heroes.filter { it.kind() == kind },
        resume = resume.filter { (it.seasonNumber != null || it.parentMetaType.lowercase() in SeriesTypes) == (kind == Kind.Series) },
        upcoming = upcoming.takeIf { kind == Kind.Series }.orEmpty(),
        shelves = shelves.mapNotNull { shelf ->
            when (shelf) {
                is SkinFolders -> shelf
                is SkinTitles -> shelf.items.filter { it.kind() == kind }.takeIf { it.isNotEmpty() }
                    ?.let { SkinTitles(shelf.key, shelf.section, it, shelf.opensAll) }
            }
        },
        blurUnwatched, showRatings, animateGifs, watchedKeys, fullyWatchedKeys, onTitle, onTitleMenu, onResume, onResumeMenu, onFolder, onShelf,
    )
}

/**
 * Home with only series or only films on it, and the chips that choose; no chips where there is one kind. They are white, for a
 * place over art; with [onPage] they stand on the page itself, in the theme's own colours.
 */
@Composable
internal fun rememberKindFilter(everything: SkinHomeState, onPage: Boolean = false): Pair<SkinHomeState, @Composable (Modifier) -> Unit> {
    var kind by rememberSaveable { mutableStateOf(Kind.All) }
    val hasBoth = remember(everything) {
        everything.shelves.filterIsInstance<SkinTitles>().flatMap { it.items }.map { it.kind() }.distinct().size == 2
    }
    val state = remember(everything, kind, hasBoth) { everything.only(if (hasBoth) kind else Kind.All) }
    return Pair(state) { modifier -> if (hasBoth) KindChips(kind, { kind = it }, onPage, modifier) }
}

@Composable
private fun KindChips(kind: Kind, onKind: (Kind) -> Unit, onPage: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val plain = onPage || LocalSkin.current.palette?.light == true
    val (fill, ink) = if (plain) colors.onBackground to colors.background else Color.White to Color.Black
    val (offFill, offInk) = if (plain) colors.surfaceVariant to colors.onSurface else Color.Black.copy(alpha = 0.45f) to Color.White
    val line = if (plain) colors.outline else Color(0xFF9A9A9A)
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Kind.entries.forEach { entry ->
            val on = entry == kind
            Box(
                Modifier.padding(vertical = 6.dp).height(36.dp).sinks().clip(CircleShape).chosenFill(on, fill, off = offFill)
                    .border(1.dp, if (on) fill else line, CircleShape)
                    .selectable(on, role = Role.Tab) { onKind(entry) }.padding(horizontal = 18.dp),
                Alignment.Center,
            ) {
                Text(
                    stringResource(
                        when (entry) {
                            Kind.All -> Res.string.collections_tab_all
                            Kind.Series -> Res.string.media_series
                            Kind.Movies -> Res.string.media_movies
                        },
                    ),
                    color = if (on) ink else offInk,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
