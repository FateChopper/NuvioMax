package com.nuvio.app.core.crash

import android.app.ActivityManager
import android.app.Application
import android.content.Intent
import android.os.Build
import com.nuvio.app.core.build.AppVersionConfig
import java.io.File
import java.time.Instant

/** Keeps the last errors in a file, and keeps an error in the background from closing the app. */
internal class AndroidCrashRecord(private val app: Application) : CrashRecord {
    private val file = File(app.filesDir, "crashes.txt")

    override val isEmpty get() = file.length() == 0L

    fun install() {
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Its thread goes on to the next piece of work. An Error, such as no memory left, still closes the app.
            val survives = error is Exception && Background.any(thread.name::startsWith)
            runCatching { add(error, survives) }
            if (!survives) system?.uncaughtException(thread, error)
        }
    }

    @Synchronized
    fun add(error: Throwable, survived: Boolean) {
        val told = describeCrash(error)
        val before = if (isEmpty) emptyList() else file.readText().split(Divider)
        // What fails over and over is told once.
        if (before.lastOrNull()?.endsWith(told) == true) return
        val now = "${Instant.now()} ${AppVersionConfig.VERSION_NAME} (${AppVersionConfig.VERSION_CODE})${if (survived) ", the app went on" else ""}\n$told"
        // First beside it: a full phone would leave the file empty.
        val next = File(file.path + ".new")
        next.writeText((before + now).takeLast(Kept).joinToString(Divider))
        next.renameTo(file)
    }

    override fun latest(): String = if (isEmpty) "" else file.readText().substringAfterLast(Divider)

    override fun share() {
        val text = listOf("NUVIO MAX, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}", closings(), if (isEmpty) "" else file.readText())
            .filter(String::isNotBlank).joinToString(Divider)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.take(LongestText))
        app.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Why Android closed the app the last times: this also knows of a crash in the player's own code and of a frozen screen. */
    private fun closings(): String {
        if (Build.VERSION.SDK_INT < 30) return ""
        val manager = app.getSystemService(ActivityManager::class.java) ?: return ""
        return runCatching {
            manager.getHistoricalProcessExitReasons(null, 0, 8).joinToString("\n") { "${Instant.ofEpochMilli(it.timestamp)} closed, reason ${it.reason}, status ${it.status}" }
        }.getOrDefault("")
    }

    private companion object {
        const val Kept = 6
        const val LongestText = 90_000
        const val Divider = "\n\n----\n\n"

        /** Coroutines, network calls, and WorkManager's notes about its work, which it can't write on a full phone. */
        val Background = listOf("DefaultDispatcher-worker", "OkHttp", "WM.task-")
    }
}
