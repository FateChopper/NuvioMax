package com.nuvio.app.features.themestore

import com.nuvio.app.core.ui.chosenFill
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioPosterWatchedOverlay
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.features.collection.builtin.BuiltInCollectionSource
import com.nuvio.app.features.collection.builtin.FocusAlignment
import com.nuvio.app.features.collection.builtin.FolderName
import com.nuvio.app.features.library.LocalLibraryMembershipLookup
import com.nuvio.app.features.watching.application.WatchingState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_resume
import nuvio.composeapp.generated.resources.compose_settings_page_continue_watching
import nuvio.composeapp.generated.resources.home_view_all
import nuvio.composeapp.generated.resources.home_view_details
import nuvio.composeapp.generated.resources.upcoming_section_title
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

// Tiles, and the ways to choose a shelf of them, for every Home that is made of tiles.

@Composable
internal fun rememberTileGroups(state: SkinHomeState): List<SkinTileGroup> {
    val resume = stringResource(Res.string.compose_settings_page_continue_watching)
    val upcoming = stringResource(Res.string.upcoming_section_title)
    val all = stringResource(Res.string.home_view_all)
    val live by BuiltInCollectionSource.tiles.collectAsState()
    LaunchedEffect(state.shelves) {
        state.shelves.filterIsInstance<SkinFolders>().flatMap { it.collection.folders }.forEach(BuiltInCollectionSource::want)
    }
    return remember(state, resume, upcoming, all, live) { state.tileGroups(resume, upcoming, all, live) }
}

/** The art, marks and clicks of a tile; its frame is the skin's own. Without [named] the skin writes a folder's name itself. */
@Composable
internal fun TileFace(tile: SkinTile, state: SkinHomeState, modifier: Modifier, corner: Dp, named: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.clip(RoundedCornerShape(corner)).background(colors.surfaceVariant)
            .posterCardClickable(tile.open, tile.menu, zoomImageUrl = tile.art, zoomCornerRadius = corner),
    ) {
        if (tile.opensAll) {
            Column(
                Modifier.fillMaxSize().padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Icon(Icons.Rounded.Apps, null, Modifier.size(30.dp), colors.primary)
                Text(tile.title, color = colors.onSurface, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
            }
        } else {
            SkinArt(
                tile.art,
                tile.title,
                Modifier.fillMaxSize().then(if (tile.blurred) Modifier.blur(18.dp) else Modifier),
                tile.fallbackArt,
                tile.picture?.let { FocusAlignment(it.focus) } ?: BiasAlignment(0f, -0.85f),
            )
        }
        if (named && tile.isFolder && tile.art != null) {
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                    .padding(start = 8.dp, end = 8.dp, top = 22.dp, bottom = 8.dp),
            ) {
                FolderName(tile.picture, Modifier.fillMaxWidth(0.8f).height(26.dp)) {
                    Text(
                        tile.title,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        tile.progress?.let { SkinProgress(it, Modifier.align(Alignment.BottomStart).fillMaxWidth()) }
        tile.meta?.let { meta ->
            NuvioPosterWatchedOverlay(
                isWatched = WatchingState.isPosterWatched(state.watchedKeys, meta, state.fullyWatchedKeys),
                isInLibrary = LocalLibraryMembershipLookup.current.contains(meta.id, meta.type),
            )
        }
    }
}

/** The names of the shelves as words in a row; the chosen one is bright. */
@Composable
internal fun WordTabs(groups: List<SkinTileGroup>, chosen: Int, margin: Dp, line: Boolean, onChoose: (Int) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(chosen) {
        if (list.layoutInfo.visibleItemsInfo.none { it.index == chosen && it.offset >= 0 }) list.animateScrollToItem(chosen)
    }
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), list, PaddingValues(horizontal = margin - 10.dp)) {
        itemsIndexed(groups, key = { _, group -> group.key }) { index, group ->
            val on = index == chosen
            Box(
                Modifier.heightIn(min = 48.dp).selectable(on, role = Role.Tab) { onChoose(index) }.padding(horizontal = 10.dp).drawBehind {
                    if (on && line) drawRect(Color.White, Offset(size.width / 2 - 14.dp.toPx(), size.height - 8.dp.toPx()), Size(28.dp.toPx(), 3.dp.toPx()))
                },
                Alignment.Center,
            ) {
                Text(
                    group.title.replace(" - ", " "),
                    color = if (on) Color.White else Color(0xFFD2D2D8),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Normal),
                    maxLines = 1,
                )
            }
        }
    }
}

/** The big picture of a tile, or its [poster]; nothing for the one that opens the rest of a catalog. */
@Composable
internal fun TileBackdrop(tile: SkinTile, modifier: Modifier, poster: Boolean = false) {
    if (tile.opensAll) {
        Box(modifier, Alignment.Center) { Icon(Icons.Rounded.Apps, null, Modifier.size(72.dp), Color.White.copy(alpha = 0.4f)) }
    } else {
        SkinArt(
            if (poster) tile.art ?: tile.wideArt else tile.wideArt ?: tile.art,
            tile.title,
            modifier.then(if (tile.blurred) Modifier.blur(24.dp) else Modifier),
            if (poster) tile.fallbackArt else tile.art ?: tile.fallbackArt,
            BiasAlignment(0.1f, if (poster) -1f else -0.3f),
            describe = false,
        )
    }
}

/** What [tile] opens, in words. */
@Composable
internal fun SkinTile.openLabel() = stringResource(
    when {
        opensAll -> Res.string.home_view_all
        meta == null && progress != null -> Res.string.action_resume
        else -> Res.string.home_view_details
    },
)

/** The names of shelves in a row; the chosen one is filled. */
@Composable
internal fun ShelfChips(names: List<String>, chosen: Int, margin: Dp, modifier: Modifier = Modifier, onChoose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val row = rememberLazyListState((chosen - 1).coerceAtLeast(0))
    // Only when it is not in sight already, so that the first one is still there to go back to.
    LaunchedEffect(chosen) {
        val page = row.layoutInfo
        if (page.visibleItemsInfo.none { it.index == chosen && it.offset >= 0 && it.offset + it.size <= page.viewportEndOffset }) row.animateScrollToItem((chosen - 1).coerceAtLeast(0))
    }
    LazyRow(modifier.selectableGroup(), row, PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(names, key = { index, name -> "$index$name" }) { index, name ->
            val on = index == chosen
            Box(
                Modifier.height(48.dp).padding(vertical = 5.dp).sinks().clip(CircleShape).chosenFill(on, colors.primary, off = colors.surfaceVariant)
                    .selectable(on, role = Role.Tab) { onChoose(index) }.padding(horizontal = 16.dp),
                Alignment.Center,
            ) {
                Text(name.replace(" - ", " "), color = if (on) colors.onPrimary else colors.onSurface, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            }
        }
    }
}
