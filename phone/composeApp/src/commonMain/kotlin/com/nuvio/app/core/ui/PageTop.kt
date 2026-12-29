package com.nuvio.app.core.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** What a page keeps clear at its top: the clock's row, or the camera alone once the bars are hidden. */
internal val WindowInsets.Companion.pageTop: WindowInsets
    @Composable get() = statusBars.union(displayCutout).only(WindowInsetsSides.Top)

@Composable
internal fun Modifier.pageTopPadding(): Modifier = windowInsetsPadding(WindowInsets.pageTop)
