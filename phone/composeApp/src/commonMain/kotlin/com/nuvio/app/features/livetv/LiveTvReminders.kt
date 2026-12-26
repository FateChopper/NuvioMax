package com.nuvio.app.features.livetv

import kotlinx.serialization.Serializable

/** A programme that the user wants to hear about before it starts. Holds no link, so it can wait in an alarm. */
@Serializable
internal data class LiveTvReminder(
    val channelId: String,
    val channelName: String,
    val title: String,
    val startMs: Long,
) {
    /** One channel can only start one programme at a time. */
    val key: String get() = "$channelId@$startMs"

    /** The notification comes a little early, so there is time to sit down. */
    val alertMs: Long get() = startMs - LiveTvReminderLeadMs
}

internal const val LiveTvReminderLeadMs = 2L * 60 * 1000

/** Adds [reminder], or takes it away when it is there. Those that are over go too. */
internal fun List<LiveTvReminder>.toggled(reminder: LiveTvReminder, nowMs: Long): List<LiveTvReminder> {
    val coming = filter { it.startMs > nowMs }
    return if (coming.any { it.key == reminder.key }) {
        coming.filterNot { it.key == reminder.key }
    } else {
        (coming + reminder).sortedBy(LiveTvReminder::startMs)
    }
}

/** The system alarm behind each reminder. */
internal expect object LiveTvReminderAlarms {
    val supported: Boolean

    /** Asks for the notification permission when it is missing. False when the user keeps it off. */
    suspend fun allowed(): Boolean

    fun set(reminder: LiveTvReminder)

    fun cancel(reminder: LiveTvReminder)
}
