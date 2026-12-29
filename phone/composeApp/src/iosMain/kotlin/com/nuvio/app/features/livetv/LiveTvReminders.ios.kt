package com.nuvio.app.features.livetv

/** Live TV isn't offered on iOS yet, so neither are its reminders. */
internal actual object LiveTvReminderAlarms {
    actual val supported: Boolean = false

    actual suspend fun allowed(): Boolean = false

    actual fun set(reminder: LiveTvReminder) = Unit

    actual fun cancel(reminder: LiveTvReminder) = Unit
}
