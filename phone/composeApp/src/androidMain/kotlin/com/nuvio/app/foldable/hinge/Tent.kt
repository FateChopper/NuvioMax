package com.nuvio.app.foldable.hinge

import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import com.nuvio.app.foldable.player.standsAsTent
import kotlinx.coroutines.delay

/**
 * Whether the phone stands as a tent: its hinge is half open while the app is on the cover screen, which has no fold of its
 * own. It counts once it has stood for a moment, so opening or closing the phone passes by.
 */
@Composable
internal fun rememberTent(onCover: Boolean): Boolean {
    val configuration = LocalConfiguration.current
    val wanted = onCover && configuration.smallestScreenWidthDp < InnerScreenDp
    var halfOpen by remember { mutableStateOf(false) }
    var stands by remember { mutableStateOf(false) }
    ReadHingeAngle(
        reader = null,
        wanted = wanted,
        delay = SensorManager.SENSOR_DELAY_NORMAL,
        onAngle = { halfOpen = standsAsTent(halfOpen, it) },
        onStop = { halfOpen = false },
    )
    LaunchedEffect(halfOpen) {
        if (halfOpen) delay(StandsAfterMs)
        stands = halfOpen
    }
    return stands && configuration.screenWidthDp > configuration.screenHeightDp
}

private const val InnerScreenDp = 600
private const val StandsAfterMs = 800L
