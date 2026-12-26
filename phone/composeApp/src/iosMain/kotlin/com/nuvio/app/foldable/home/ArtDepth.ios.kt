package com.nuvio.app.foldable.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.nuvio.app.features.themestore.SkinLive

@Composable
internal actual fun Modifier.seenWithDepth(live: SkinLive, light: FoldArtLight?, placement: Alignment, zoom: Float): Modifier = this
