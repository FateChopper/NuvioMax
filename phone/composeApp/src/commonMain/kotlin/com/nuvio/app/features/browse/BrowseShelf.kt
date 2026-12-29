package com.nuvio.app.features.browse

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioShelfItemSpacing
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.foldable.rememberHingeAlignedRow

private val ShelfSide = 16.dp

/** One shelf of a page: [entries] in cells [width] wide, none of them on the fold at rest. */
@Composable
internal fun <T> BrowseShelf(
    title: String,
    entries: List<T>,
    key: (T) -> Any,
    width: Dp,
    modifier: Modifier = Modifier,
    onViewAll: (() -> Unit)? = null,
    cell: @Composable (T, Modifier) -> Unit,
) {
    val state = rememberLazyListState()
    val hinge = rememberHingeAlignedRow(state, width, NuvioShelfItemSpacing, ShelfSide)
    NuvioShelfSection(
        title = title,
        entries = entries,
        modifier = modifier,
        headerHorizontalPadding = ShelfSide,
        rowContentPadding = hinge?.contentPaddingFor(entries.size) ?: PaddingValues(horizontal = ShelfSide),
        rowModifier = hinge?.rowModifier ?: Modifier,
        itemSpacing = hinge?.spacing ?: NuvioShelfItemSpacing,
        onViewAllClick = onViewAll,
        key = key,
        animatePlacement = true,
        state = state,
        flingBehavior = hinge?.flingBehavior,
    ) { cell(it, (hinge?.cardModifier ?: Modifier).width(width)) }
}
