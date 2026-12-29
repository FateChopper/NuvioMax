package com.nuvio.app.features.search

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.aisearch.comparableTitle
import com.nuvio.app.features.browse.BrowseHit
import com.nuvio.app.features.browse.BrowseHits
import com.nuvio.app.features.browse.BrowseLook
import com.nuvio.app.features.browse.BrowsePreview
import com.nuvio.app.features.browse.BrowsePreviewActions
import com.nuvio.app.features.browse.BrowseSide
import com.nuvio.app.features.browse.BrowseTiles
import com.nuvio.app.features.browse.PreviewPlace
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.foldable.motion.movingItem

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
        BrowsePreview(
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
