package com.nuvio.app.features.journal

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioPlatformExtraTopPadding
import com.nuvio.app.core.ui.pageTop
import com.nuvio.app.core.ui.withVerticalBar
import com.nuvio.app.foldable.HingeClearance
import com.nuvio.app.foldable.HingeSplit
import com.nuvio.app.foldable.glass.foldScreenBackground
import com.nuvio.app.foldable.hasVerticalHinge
import com.nuvio.app.navigation.nativeNavigationBarVisible

private val TwoPaneWidth = 600.dp

/** A page with a title. The unfolded screen shows [side] and [main] beside each other, with the fold between them. */
@Composable
internal fun JournalPage(
    title: String,
    onBack: () -> Unit,
    side: @Composable (Modifier) -> Unit,
    main: @Composable (Modifier) -> Unit,
    single: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val native = nativeNavigationBarVisible()
    // The header leaves room for the clock itself.
    val top = if (native) {
        WindowInsets.pageTop.asPaddingValues().calculateTopPadding()
    } else {
        tokens.spacing.screenTop + nuvioPlatformExtraTopPadding
    }
    Column(
        modifier
            .fillMaxSize()
            .foldScreenBackground(tokens.colors.background)
            .padding(top = top)
            .padding(PaddingValues().withVerticalBar()),
    ) {
        if (!native) {
            NuvioScreenHeader(
                title = title,
                modifier = Modifier.padding(horizontal = tokens.spacing.screenHorizontal),
                onBack = onBack,
            )
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            if (maxWidth >= TwoPaneWidth || hasVerticalHinge()) {
                HingeSplit(
                    fallbackStartWidth = maxWidth * 0.44f,
                    start = { Box(Modifier.fillMaxSize().padding(end = HingeClearance)) { side(Modifier.fillMaxSize()) } },
                    end = { Box(Modifier.fillMaxSize().padding(start = HingeClearance)) { main(Modifier.fillMaxSize()) } },
                )
            } else {
                single(Modifier.fillMaxSize())
            }
        }
    }
}
