package com.nuvio.app.features.player.translation

import android.content.Context
import com.nuvio.app.features.audiosync.asr.AsrModel
import com.nuvio.app.features.audiosync.asr.AsrModelFiles
import com.nuvio.app.features.audiosync.asr.saveVerified
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What stays free on the phone beside a larger model. */
private const val SPARE_BYTES = 1L shl 30

/** For a download that nobody waits for, so that the film has the rest of the line. */
private const val SLOW_BYTES_PER_SECOND = 2_000_000L

/** Goes on when the film ends, for the next one. */
private val laterScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private var later: Job? = null

/** The translation models. Each language takes two or three files, or more for a larger one, which are kept once they are here. */
internal class TranslationModels(private val context: Context) {
    /** Not backed up, because they can be downloaded again. */
    val folder = File(context.noBackupFilesDir, "translation")

    val isDownloadFree: Boolean get() = AsrModel.isUnmetered(context)

    private class Model(val url: String, val file: AsrModelFiles.Asset)

    /** Reads the lines of `RustEngine.translationFiles`. */
    private fun read(files: String): List<Model> = files.lines().map { line ->
        val (url, sha256, bytes) = line.split(' ')
        Model(url, AsrModelFiles.Asset(name = sha256, size = bytes.toLong(), sha256 = sha256))
    }

    private fun missing(files: String): List<Model> =
        read(files).filterNot { File(folder, it.file.name).length() == it.file.size }

    fun areHere(files: String): Boolean = missing(files).isEmpty()

    private val tooSlow = File(folder, "larger-is-too-slow")

    /** Changes with each version of the app. */
    private val version: String
        get() = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()

    /** Whether the better model was too slow here. A later version may be faster, and tries again. */
    fun wasTooSlow(): Boolean = runCatching { tooSlow.readText() == version }.getOrDefault(false)

    fun rememberTooSlow() {
        runCatching {
            folder.mkdirs()
            tooSlow.writeText(version)
        }
    }

    /** Downloads those that are missing in the background, as long as that is free. What fails is tried again next time. */
    fun downloadLater(files: String) {
        if (later?.isActive == true || !isDownloadFree) return
        later = laterScope.launch {
            val bytes = missing(files).sumOf { it.file.size }
            if (bytes == 0L || context.noBackupFilesDir.usableSpace < bytes + SPARE_BYTES) return@launch
            var last = 0
            try {
                download(files, SLOW_BYTES_PER_SECOND) { percent ->
                    if (percent != last && !isDownloadFree) throw IOException("The Wi-Fi is gone")
                    last = percent
                }
            } catch (_: IOException) {
                // The small model goes on.
            } catch (_: IllegalStateException) {
                // There is no folder for it. The small model goes on.
            }
        }
    }

    /** Downloads those that are missing. Throws an [IOException] when one can't be had. */
    suspend fun download(files: String, bytesPerSecond: Long = Long.MAX_VALUE, onPercent: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val missing = missing(files)
        val total = missing.sumOf { it.file.size }
        var before = 0L
        val began = System.nanoTime()
        for (model in missing) {
            val connection = URL(model.url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            try {
                connection.inputStream.use { input ->
                    AsrModelFiles.saveVerified(input, folder, model.file) { bytes ->
                        ensureActive()
                        onPercent(((before + bytes) * 100 / total).toInt())
                        val dueMs = (before + bytes) * 1_000 / bytesPerSecond
                        val earlyMs = dueMs - (System.nanoTime() - began) / 1_000_000
                        if (earlyMs > 0) Thread.sleep(earlyMs)
                    }
                }
            } finally {
                connection.disconnect()
            }
            before += model.file.size
        }
    }
}
