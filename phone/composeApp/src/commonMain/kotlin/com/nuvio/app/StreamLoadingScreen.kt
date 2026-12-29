package com.nuvio.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.player.OpeningOverlay
import com.nuvio.app.features.streams.StreamLaunch
import com.nuvio.app.foldable.motion.LocalPlaybackFlight

@Composable
internal fun StreamLoadingScreen(launch: StreamLaunch, onBack: () -> Unit) {
    OpeningOverlay(
        artwork = launch.background ?: launch.poster,
        title = launch.title,
        onBack = onBack,
        horizontalSafePadding = 0.dp,
        flight = LocalPlaybackFlight.current,
    )
}
