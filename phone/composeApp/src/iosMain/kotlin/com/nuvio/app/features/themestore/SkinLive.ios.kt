package com.nuvio.app.features.themestore

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

@Composable
internal actual fun FollowDevice(live: SkinLive, tilts: Boolean) {
    LaunchedEffect(live) { live.deviceAllows = !UIAccessibilityIsReduceMotionEnabled() }
}

internal actual suspend fun everyScreenFrame(frame: (Long) -> Boolean): Boolean = false
