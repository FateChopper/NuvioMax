package com.nuvio.app.foldable.hinge

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nuvio.app.FoldOptions

/** Bends [bend] with the hinge's angle sensor, if there is one. It is read only on the open screen, in front, with motion on. */
@Composable
internal fun FollowHingeAngle(bend: FoldBend, hinged: Boolean) = ReadHingeAngle(
    reader = bend,
    wanted = hinged && FoldOptions.motion,
    delay = SensorManager.SENSOR_DELAY_GAME,
    onAngle = bend::onAngle,
    onStop = { bend.onAngle(Float.NaN) },
)

/**
 * Gives [onAngle] the hinge's angle in degrees while it is [wanted] and the app is in front, if the phone has the sensor,
 * and calls [onStop] when that ends. A new [reader] starts anew.
 */
@Composable
internal fun ReadHingeAngle(reader: Any?, wanted: Boolean, delay: Int, onAngle: (Float) -> Unit, onStop: () -> Unit) {
    val context = LocalContext.current
    val reads = wanted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    LifecycleResumeEffect(reader, reads) {
        val manager = if (reads) context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager else null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) = onAngle(event.values[0])
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let { manager.registerListener(listener, it, delay) }
        onPauseOrDispose {
            manager?.unregisterListener(listener)
            onStop()
        }
    }
}
