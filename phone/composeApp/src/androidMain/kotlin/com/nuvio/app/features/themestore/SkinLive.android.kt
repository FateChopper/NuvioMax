package com.nuvio.app.features.themestore

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Choreographer
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

@Composable
internal actual fun FollowDevice(live: SkinLive, tilts: Boolean) {
    val context = LocalContext.current
    LifecycleResumeEffect(live) {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val check = {
            val animates = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
            live.deviceAllows = animates && power?.isPowerSaveMode != true
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = check()
        }
        check()
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        // A system broadcast: it reaches a not-exported receiver. ContextCompat would add a manifest permission below 33.
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED) else context.registerReceiver(receiver, filter)
        val heat = if (Build.VERSION.SDK_INT >= 29 && power != null) {
            PowerManager.OnThermalStatusChangedListener { live.warm = it >= PowerManager.THERMAL_STATUS_MODERATE }.also(power::addThermalStatusListener)
        } else {
            null
        }
        onPauseOrDispose {
            context.unregisterReceiver(receiver)
            if (Build.VERSION.SDK_INT >= 29) heat?.let { power?.removeThermalStatusListener(it) }
            live.warm = false
        }
    }
    val view = LocalView.current
    val senses = tilts && live.deviceAllows
    LifecycleResumeEffect(live, senses) {
        val manager = if (senses) context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager else null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val (x, y) = event.values
                when (view.display?.rotation) {
                    Surface.ROTATION_90 -> live.onGravity(-y, x)
                    Surface.ROTATION_180 -> live.onGravity(-x, -y)
                    Surface.ROTATION_270 -> live.onGravity(y, -x)
                    else -> live.onGravity(x, y)
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        onPauseOrDispose { manager?.unregisterListener(listener) }
    }
}

internal actual suspend fun everyScreenFrame(frame: (Long) -> Boolean): Boolean = suspendCancellableCoroutine { waiting ->
    val screen = Choreographer.getInstance()
    val callback = object : Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            if (!waiting.isActive) return
            if (frame(now)) screen.postFrameCallback(this) else waiting.resume(true)
        }
    }
    screen.postFrameCallback(callback)
    waiting.invokeOnCancellation { screen.removeFrameCallback(callback) }
}
