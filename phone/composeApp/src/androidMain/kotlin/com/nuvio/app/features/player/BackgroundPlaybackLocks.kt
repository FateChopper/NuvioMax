package com.nuvio.app.features.player

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager

/** Keeps the processor and Wi-Fi awake for libmpv while it plays with the screen off, as ExoPlayer does by itself. */
internal class BackgroundPlaybackLocks(context: Context) {
    private val app = context.applicationContext
    private val processor by lazy {
        (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NuvioMax:playback").apply { setReferenceCounted(false) }
    }

    @Suppress("DEPRECATION")
    private val wifi by lazy {
        (app.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "NuvioMax:playback").apply { setReferenceCounted(false) }
    }
    private var held = false

    fun hold(hold: Boolean) {
        if (hold == held) return
        held = hold
        if (hold) {
            processor.acquire(LongestMs)
            wifi.acquire()
        } else {
            if (processor.isHeld) processor.release()
            wifi.release()
        }
    }

    private companion object {
        /** Longer than any film; only there so that a mistake cannot keep the phone awake for days. */
        const val LongestMs = 6 * 60 * 60_000L
    }
}
