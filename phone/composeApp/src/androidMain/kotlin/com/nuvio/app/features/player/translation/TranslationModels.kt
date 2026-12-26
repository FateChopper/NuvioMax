package com.nuvio.app.features.player.translation

import android.content.Context
import com.nuvio.app.features.audiosync.asr.AsrModel
import com.nuvio.app.features.audiosync.asr.AsrModelFiles
import com.nuvio.app.features.audiosync.asr.saveVerified
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Mozilla's translation models. Each language takes two or three files, which are kept once they are here. */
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

    /** Downloads those that are missing. Throws an [java.io.IOException] when one can't be had. */
    suspend fun download(files: String, onPercent: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val missing = missing(files)
        val total = missing.sumOf { it.file.size }
        var before = 0L
        for (model in missing) {
            val connection = URL(model.url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            try {
                connection.inputStream.use { input ->
                    AsrModelFiles.saveVerified(input, folder, model.file) { bytes ->
                        ensureActive()
                        onPercent(((before + bytes) * 100 / total).toInt())
                    }
                }
            } finally {
                connection.disconnect()
            }
            before += model.file.size
        }
    }
}
