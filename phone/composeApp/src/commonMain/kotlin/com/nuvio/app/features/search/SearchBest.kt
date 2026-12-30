package com.nuvio.app.features.search

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.IconButton
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.aisearch.comparableTitle
import com.nuvio.app.features.browse.BrowseHit
import com.nuvio.app.features.browse.BrowseHits
import com.nuvio.app.features.browse.BrowseLook
import com.nuvio.app.features.browse.BrowsePreview
import com.nuvio.app.features.browse.BrowsePreviewActions
import com.nuvio.app.features.browse.BrowseSide
import com.nuvio.app.features.browse.BrowseTiles
import com.nuvio.app.features.browse.PreviewPlace
import com.nuvio.app.features.browse.browseDetail
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.themestore.CinemaMark
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinArt
import com.nuvio.app.features.themestore.SkinButton
import com.nuvio.app.features.themestore.cinemaShade
import com.nuvio.app.features.themestore.cinematic
import com.nuvio.app.features.themestore.heroArt
import com.nuvio.app.foldable.hasVerticalHinge
import com.nuvio.app.foldable.motion.movingItem
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_continue
import nuvio.composeapp.generated.resources.browse_more
import nuvio.composeapp.generated.resources.hero_mark_unwatched
import nuvio.composeapp.generated.resources.hero_mark_watched
import nuvio.composeapp.generated.resources.home_view_details
import org.jetbrains.compose.resources.stringResource

/** The popular titles, a shelf for each catalog that brought some. Its "View all" chooses the catalog. */
internal fun popularShelves(state: DiscoverUiState, nameOf: (DiscoverCatalogOption) -> String, onCatalog: (key: String) -> Unit): List<BrowseHits> {
    val titles = state.items.groupBy { state.catalogOf[it.titleKey()] }
    return state.catalogOptions.mapNotNull { catalog ->
        titles[catalog.key]?.let { items ->
            BrowseHits(catalog.key, nameOf(catalog), items.map(BrowseHit::Title), onViewAll = { onCatalog(catalog.key) })
        }
    }
}

/** The title that the words name, if the first of the [hits] is one, or the only one there is once all have answered. It stands above the others, large. */
internal fun bestMatch(query: String, hits: List<BrowseHit>, isComplete: Boolean): MetaPreview? {
    val asked = query.comparableTitle()
    val first = (hits.firstOrNull() as? BrowseHit.Title)?.item
    return first?.takeIf { asked.isNotEmpty() && (isComplete && hits.size == 1 || it.name.comparableTitle().startsWith(asked)) }
}

/** [isWide]: the words stand beside the picture. */
internal fun LazyListScope.bestMatchCard(item: MetaPreview, look: BrowseLook, tiles: BrowseTiles, actions: BrowsePreviewActions, isWide: Boolean) =
    movingItem(key = "best_match") {
        // Keep the existing split preview when a hinge separates the artwork from the actions.
        if (LocalSkin.current.skin.cinematic && !hasVerticalHinge() && item.heroArt().let { it.first != null || it.second != null }) {
            CinemaMatch(item, tiles, actions, isWide)
        } else BrowsePreview(
            item = item,
            begun = tiles.begun[item],
            isWatched = tiles.isWatched(item),
            related = emptyList(),
            card = look.card,
            actions = actions,
            modifier = BrowseSide.padding(bottom = 8.dp),
            place = if (isWide) PreviewPlace.AboveHinge else PreviewPlace.AmongRows,
        )
    }

@Composable
private fun CinemaMatch(item: MetaPreview, tiles: BrowseTiles, actions: BrowsePreviewActions, wide: Boolean) {
    val begun = tiles.begun[item]
    val resume = actions.onContinue.takeIf { begun != null }
    val watched = tiles.isWatched(item)
    val (art, backup) = item.heroArt()
    Box(
        Modifier.fillMaxWidth().heightIn(min = if (wide) 248.dp else 276.dp)
            .combinedClickable(role = Role.Button, onLongClick = actions.onMenu?.let { menu -> { menu(item) } }) { actions.onOpen(item) },
    ) {
        SkinArt(art, item.name, Modifier.matchParentSize(), backup, describe = false)
        Box(Modifier.matchParentSize().cinemaShade(wide))
        Column(
            Modifier.align(Alignment.BottomStart).widthIn(max = 440.dp).fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = if (wide) 28.dp else 112.dp, bottom = 16.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CinemaMark(28.dp)
                Text(
                    item.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                    color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            browseDetail(item, begun).takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (wide) item.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                SkinButton(
                    stringResource(if (resume == null) Res.string.home_view_details else Res.string.action_continue),
                    { if (resume != null && begun != null) resume(begun) else actions.onOpen(item) },
                    Modifier.weight(1f), if (resume == null) Icons.Rounded.Info else Icons.Rounded.PlayArrow, Color.White, Color.Black,
                )
                IconButton(onClick = { actions.onWatched(item) }) {
                    Icon(
                        Icons.Rounded.Check, stringResource(if (watched) Res.string.hero_mark_unwatched else Res.string.hero_mark_watched),
                        tint = if (watched) MaterialTheme.colorScheme.primary else Color.White,
                    )
                }
                actions.onMenu?.let { menu ->
                    IconButton(onClick = { menu(item) }) {
                        Icon(Icons.Rounded.MoreHoriz, stringResource(Res.string.browse_more), tint = Color.White)
                    }
                }
            }
        }
    }
}
