package com.nuvio.app.foldable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioPlatformExtraTopPadding
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.foldable.glass.foldScreenBackground

/**
 * A page with [start] and [end] beside each other under one [header], each on its own side of the crease. For a page with
 * [roomForTwoPanes]; what scrolls does so by itself, and brings its own space at the bottom.
 */
@Composable
internal fun FoldTwoPanes(
    header: @Composable () -> Unit,
    start: @Composable () -> Unit,
    end: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = modifier
            .fillMaxSize()
            .foldScreenBackground(tokens.colors.background)
            .padding(top = tokens.spacing.screenTop + nuvioPlatformExtraTopPadding)
            .padding(horizontal = tokens.spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.listGap),
    ) {
        header()
        HingeSplit(
            modifier = Modifier.weight(1f),
            start = { Box(Modifier.fillMaxSize().padding(end = PaneGap)) { start() } },
            end = { Box(Modifier.fillMaxSize().padding(start = PaneGap)) { end() } },
            fallbackStartWidth = LocalWindowInfo.current.containerDpSize.width / 2,
        )
    }
}

/** A pane of [FoldTwoPanes] that scrolls as one, for the ones without a long list. */
@Composable
internal fun FoldPaneColumn(content: @Composable ColumnScope.() -> Unit) = Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(foldPanePadding()),
    verticalArrangement = Arrangement.spacedBy(MaterialTheme.nuvio.spacing.listGap),
    content = content,
)

/** The space a pane of [FoldTwoPanes] keeps clear below what it scrolls. */
@Composable
internal fun foldPanePadding() = PaddingValues(bottom = nuvioSafeBottomPadding(MaterialTheme.nuvio.spacing.screenBottom))

private val PaneGap = 16.dp
