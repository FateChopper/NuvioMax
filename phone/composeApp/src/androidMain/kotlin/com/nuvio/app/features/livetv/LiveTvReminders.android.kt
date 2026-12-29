package com.nuvio.app.features.livetv

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.nuvio.app.R
import com.nuvio.app.core.deeplink.buildLiveTvDeepLinkUrl
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationPlatform
import com.nuvio.app.features.settings.AppIconPlatform
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_reminder_channel
import nuvio.composeapp.generated.resources.live_tv_reminder_text
import org.jetbrains.compose.resources.getString
import java.util.Date

internal actual object LiveTvReminderAlarms {
    private var appContext: Context? = null

    actual val supported: Boolean = true

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual suspend fun allowed(): Boolean = EpisodeReleaseNotificationPlatform.requestAuthorization()

    /**
     * Not an exact alarm, which needs a permission of its own: the system may bring this one a few minutes late
     * while the phone sleeps, and on time while it is in use.
     */
    actual fun set(reminder: LiveTvReminder) {
        val context = appContext ?: return
        context.getSystemService(AlarmManager::class.java)
            ?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.alertMs, alarm(context, reminder))
    }

    actual fun cancel(reminder: LiveTvReminder) {
        val context = appContext ?: return
        context.getSystemService(AlarmManager::class.java)?.cancel(alarm(context, reminder))
    }

    private fun alarm(context: Context, reminder: LiveTvReminder): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, LiveTvReminderReceiver::class.java).setData(Uri.fromParts("live-tv-reminder", reminder.key, null)),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Shows a reminder when its alarm goes off, and sets the alarms again after a restart, which clears them. */
class LiveTvReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        FoldProfileStorage.initialize(context.applicationContext)
        LiveTvReminderAlarms.initialize(context)
        val now = System.currentTimeMillis()
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            LiveTvRepository.storedReminders().filter { it.startMs > now }.forEach(LiveTvReminderAlarms::set)
            return
        }
        // One that is no longer stored was removed, or belongs to a profile or account that is gone.
        val key = intent.data?.schemeSpecificPart ?: return
        val reminder = LiveTvRepository.storedReminders().firstOrNull { it.key == key } ?: return
        val done = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                show(context.applicationContext, reminder)
            } finally {
                done.finish()
            }
        }
    }

    private suspend fun show(context: Context, reminder: LiveTvReminder) {
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(ChannelId, getString(Res.string.live_tv_reminder_channel), NotificationManager.IMPORTANCE_HIGH),
            )
        }
        val open = PendingIntent.getActivity(
            context,
            reminder.key.hashCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse(buildLiveTvDeepLinkUrl(reminder.channelId)))
                .setComponent(AppIconPlatform.currentLauncherComponent(context))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val start = DateFormat.getTimeFormat(context).format(Date(reminder.startMs))
        val notification = NotificationCompat.Builder(context, ChannelId)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(reminder.title)
            .setContentText(getString(Res.string.live_tv_reminder_text, start, reminder.channelName))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            notifications.notify(reminder.key.hashCode(), notification)
        } catch (_: SecurityException) {
            // The permission went away after the reminder was set.
        }
    }

    private companion object {
        const val ChannelId = "live_tv_reminders"
    }
}
