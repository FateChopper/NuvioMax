package com.nuvio.app.foldable.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

@Composable
internal actual fun deviceWelcomesPreviews(): Boolean {
    val context = LocalContext.current
    var unmetered by remember { mutableStateOf(false) }
    var rested by remember { mutableStateOf(false) }
    var quiet by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        val main = Handler(Looper.getMainLooper())
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val connection = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

        fun checkPower() {
            val animates = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
            rested = animates && power?.isPowerSaveMode != true
        }

        val saver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = checkPower()
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(saver, filter, Context.RECEIVER_NOT_EXPORTED) else context.registerReceiver(saver, filter)
        checkPower()

        // The preview has no sound of its own, so whatever sounds is something else.
        val sounds = if (Build.VERSION.SDK_INT < 26) null else object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                quiet = audio?.isMusicActive != true
            }
        }
        if (Build.VERSION.SDK_INT >= 26) sounds?.let { audio?.registerAudioPlaybackCallback(it, main) }
        quiet = audio?.isMusicActive != true

        val network = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                main.post { unmetered = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) }
            }

            override fun onLost(network: Network) {
                main.post { unmetered = false }
            }
        }
        val watching = try {
            connection?.registerDefaultNetworkCallback(network)
            connection != null
        } catch (_: RuntimeException) {
            // Without the permission, or with too many watchers, there are no previews.
            false
        }
        onPauseOrDispose {
            context.unregisterReceiver(saver)
            if (Build.VERSION.SDK_INT >= 26) sounds?.let { audio?.unregisterAudioPlaybackCallback(it) }
            if (watching) connection?.unregisterNetworkCallback(network)
            unmetered = false
        }
    }
    return unmetered && rested && quiet
}
