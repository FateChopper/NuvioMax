package com.nuvio.app.foldable.hinge

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nuvio.app.foldable.player.standsAsTent
import kotlinx.coroutines.delay

/**
 * Whether the phone stands as a tent: its hinge is half open while the app is on the cover screen, which has no fold of its
 * own. It counts once it has stood for a moment, so opening or closing the phone passes by.
 */
@Composable
internal fun rememberTent(onCover: Boolean): Boolean {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val wanted = onCover && configuration.smallestScreenWidthDp < InnerScreenDp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    var halfOpen by remember { mutableStateOf(false) }
    var stands by remember { mutableStateOf(false) }
    LifecycleResumeEffect(wanted) {
        val manager = if (wanted) context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager else null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                halfOpen = standsAsTent(halfOpen, event.values[0])
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        onPauseOrDispose {
            manager?.unregisterListener(listener)
            halfOpen = false
        }
    }
    LaunchedEffect(halfOpen) {
        if (halfOpen) delay(StandsAfterMs)
        stands = halfOpen
    }
    return stands && configuration.screenWidthDp > configuration.screenHeightDp
}

private const val InnerScreenDp = 600
private const val StandsAfterMs = 800L
