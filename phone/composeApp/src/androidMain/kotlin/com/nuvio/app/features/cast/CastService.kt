package com.nuvio.app.features.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.nuvio.app.core.build.AppFeaturePolicy
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cast_playing_on
import nuvio.composeapp.generated.resources.cast_stop
import nuvio.composeapp.generated.resources.cast_title
import org.jetbrains.compose.resources.getString

/** Keeps the app alive while a TV plays from it, and says so. */
class CastService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ActionStop) {
            CastRepository.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        val shown = runCatching {
            ServiceCompat.startForeground(
                this, NotificationId, notification(intent?.getStringExtra(ExtraName).orEmpty()),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
            )
        }.isSuccess
        running = shown
        // Stopped before it came up.
        if (!shown || CastRepository.target.value == null) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        CastRepository.disconnect()
        super.onTaskRemoved(rootIntent)
    }

    private fun notification(name: String): Notification {
        val (title, stop, channelName) = runBlocking {
            Triple(getString(Res.string.cast_playing_on, name), getString(Res.string.cast_stop), getString(Res.string.cast_title))
        }
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(ChannelId, channelName, NotificationManager.IMPORTANCE_LOW))
        }
        val immutable = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return NotificationCompat.Builder(this, ChannelId)
            .setSmallIcon(com.nuvio.app.R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setContentIntent(packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 0, it, immutable) })
            .addAction(0, stop, PendingIntent.getService(this, 1, Intent(this, CastService::class.java).setAction(ActionStop), immutable))
            .build()
    }

    companion object {
        private const val ActionStop = "com.nuvio.app.cast.STOP"
        private const val ExtraName = "name"
        private const val ChannelId = "nuvio_cast"
        private const val NotificationId = 0x4E56

        fun start(context: Context, name: String) {
            if (!AppFeaturePolicy.mediaPlaybackForegroundServiceEnabled) return
            val intent = Intent(context, CastService::class.java).putExtra(ExtraName, name)
            running = false
            runCatching { if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent) }
        }

        // Android ends the app if a service it was promised goes away before it shows its notification.
        @Volatile private var running = false

        fun stop(context: Context) {
            // On the main thread, where a TV is picked, so that the end of one can't take away the service of the next.
            Handler(Looper.getMainLooper()).post {
                if (running && CastRepository.target.value == null) runCatching { context.stopService(Intent(context, CastService::class.java)) }
            }
        }
    }
}
