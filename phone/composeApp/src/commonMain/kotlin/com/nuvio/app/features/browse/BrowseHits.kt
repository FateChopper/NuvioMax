package com.nuvio.app.features.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.collection.builtin.FolderCover
import com.nuvio.app.features.collection.builtin.FoundFolder
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.search.COLLECTION_TYPE
import com.nuvio.app.features.search.titleKey
import com.nuvio.app.features.themestore.SkinBrowse
import com.nuvio.app.features.themestore.SkinCard
import com.nuvio.app.features.themestore.skinProgress
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.foldable.HingeSpan
import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.sinks
import com.nuvio.app.foldable.rememberHingeSpan

/** What a page can show: a title or a folder of a collection. */
internal sealed interface BrowseHit {
    data class Title(val item: MetaPreview) : BrowseHit
    data class Folder(val found: FoundFolder) : BrowseHit
}

private val BrowseHit.key: String
    get() = when (this) {
        is BrowseHit.Title -> item.titleKey()
        is BrowseHit.Folder -> "folder ${found.collection.id} ${found.folder.id}"
    }

internal val BrowseHit.type: String get() = if (this is BrowseHit.Title) item.type else COLLECTION_TYPE

/** What a tap on a title does, and what is known about it already. */
internal class BrowseTiles(
    val watchedKeys: Set<String>,
    val fullyWatchedSeriesKeys: Set<String>,
    val begun: BegunTitles,
    val onPosterClick: ((MetaPreview) -> Unit)?,
    val onPosterLongClick: ((MetaPreview) -> Unit)?,
    val onFolderClick: ((collectionId: String, folderId: String) -> Unit)?,
) {
    fun isWatched(item: MetaPreview) = WatchingState.isPosterWatched(watchedKeys, item, fullyWatchedSeriesKeys)
}

/** The theme's kind and card on a page as wide as this one. [shown] is the title in the preview of a list; the rows end at the fold when [isHalf]. */
internal class BrowseLook(
    val browse: SkinBrowse,
    val card: SkinCard,
    val columns: Int,
    val gap: Dp,
    val hinge: HingeSpan,
    val shelfWidth: Dp,
    val shown: MetaPreview?,
    val isHalf: Boolean,
)

@Composable
internal fun rememberBrowseLook(browse: SkinBrowse, card: SkinCard, width: Dp, page: HingeSpan, shown: MetaPreview?, isHalf: Boolean): BrowseLook {
    val columns = if (browse == SkinBrowse.Grid) card.columns(width, page) else 1
    val gap = browseGap
    val hinge = rememberHingeSpan()
    val shelfWidth = card.shelfWidth(rememberPosterCardStyleUiState().widthDp)
    return remember(browse, card, columns, gap, hinge, shelfWidth, shown, isHalf) { BrowseLook(browse, card, columns, gap, hinge, shelfWidth, shown, isHalf) }
}

/** Titles that belong together, and where more of them are. */
internal class BrowseHits(val key: String, val title: String, val hits: List<BrowseHit>, val onViewAll: (() -> Unit)? = null)

/** [shelves] are the same hits by kind or source, for the themes that show shelves. */
internal fun LazyListScope.browseHits(
    hits: List<BrowseHit>,
    shelves: List<BrowseHits>,
    look: BrowseLook,
    tiles: BrowseTiles,
    onShow: (MetaPreview) -> Unit,
) {
    when (look.browse) {
        SkinBrowse.Grid -> movingItems(count = (hits.size + look.columns - 1) / look.columns, key = { "tiles_$it" }, contentType = { "tiles" }) { row ->
            val first = row * look.columns
            BrowseGridRow(look.columns, look.gap, look.hinge, BrowseSide) {
                hits.subList(first, minOf(first + look.columns, hits.size)).forEach { HitCard(it, look.card, tiles) }
            }
        }
        SkinBrowse.List -> movingItems(hits, key = { "row_${it.key}" }, contentType = { "row" }) { hit -> HitRow(hit, look, tiles, onShow) }
        SkinBrowse.Shelves -> movingItems(shelves, key = { "shelf_${it.key}" }, contentType = { "shelf" }) { shelf ->
            BrowseShelf(shelf.title, shelf.hits, { it.key }, look.shelfWidth, onViewAll = shelf.onViewAll) { hit, cell -> HitCard(hit, look.card, tiles, cell) }
        }
    }
}

@Composable
private fun HitCard(hit: BrowseHit, card: SkinCard, tiles: BrowseTiles, modifier: Modifier = Modifier) {
    when (hit) {
        is BrowseHit.Title -> BrowseCard(
            hit.item, card, modifier,
            progress = tiles.begun[hit.item]?.skinProgress(),
            isWatched = tiles.isWatched(hit.item),
            onClick = tiles.onPosterClick?.let { { it(hit.item) } },
            onLongClick = tiles.onPosterLongClick?.let { { it(hit.item) } },
        )
        is BrowseHit.Folder -> FolderTile(hit.found, card, tiles.onFolderClick, modifier)
    }
}

@Composable
private fun HitRow(hit: BrowseHit, look: BrowseLook, tiles: BrowseTiles, onShow: (MetaPreview) -> Unit) {
    val modifier = if (look.isHalf) Modifier.sideOfFold(look.hinge).padding(start = 8.dp, end = 14.dp) else Modifier.fillMaxWidth().padding(horizontal = 8.dp)
    when (hit) {
        is BrowseHit.Title -> {
            val isShown = hit.item.titleKey() == look.shown?.titleKey()
            BrowseRow(
                hit.item, look.card, tiles.begun[hit.item], tiles.isWatched(hit.item),
                onClick = { if (look.shown == null || isShown) tiles.onPosterClick?.invoke(hit.item) else onShow(hit.item) },
                onMenu = tiles.onPosterLongClick?.let { { it(hit.item) } },
                modifier = modifier,
                isShown = isShown,
                hasMenuButton = look.shown == null,
            )
        }
        is BrowseHit.Folder -> BrowseFolderRow(hit.found, look.card, { tiles.onFolderClick?.invoke(hit.found.collection.id, hit.found.folder.id) }, modifier)
    }
}

/** A folder of a collection as a card, as wide as a title's. */
@Composable
internal fun FolderTile(
    found: FoundFolder,
    card: SkinCard,
    onClick: ((collectionId: String, folderId: String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val title = found.folder.title
    val shape = if (card == SkinCard.Round) CircleShape else RoundedCornerShape(rememberPosterCardStyleUiState().cornerRadiusDp.dp)
    // In a column, because a row stretches its cells to the height of the names beside it.
    Column(modifier) {
        FolderCover(
            folder = found.folder,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(card.ratio)
                .sinks()
                .clip(shape)
                .clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke(found.collection.id, found.folder.id) }
                .semantics { contentDescription = title },
            showTitle = true,
        )
    }
}

internal val BrowseSide = Modifier.padding(horizontal = BrowseMargin)

/** What the list's shown title is about, beside the list or, on a tabletop phone, above the hinge. */
@Composable
internal fun BrowseHitPreview(shown: MetaPreview, hits: List<BrowseHit>, look: BrowseLook, tiles: BrowseTiles, actions: BrowsePreviewActions, modifier: Modifier) {
    BrowsePreview(
        item = shown,
        begun = tiles.begun[shown],
        isWatched = tiles.isWatched(shown),
        related = remember(shown.titleKey(), hits) { relatedTitles(shown, hits.filterIsInstance<BrowseHit.Title>().map { it.item }) },
        card = look.card,
        actions = actions,
        modifier = modifier,
        place = if (look.isHalf) PreviewPlace.Beside else PreviewPlace.AboveHinge,
    )
}
