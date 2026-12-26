package com.nuvio.app.features.media

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

internal actual object AudioFiles {
    private val web by lazy { OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }
    private val folder: File? get() = AudioEngine.appContext?.let { File(it.filesDir, "audio") }

    actual fun address(name: String): String? = folder?.let { File(it, name) }?.takeIf { it.isFile }?.let { Uri.fromFile(it).toString() }

    actual suspend fun save(name: String, url: String, onProgress: (Float?) -> Unit) = withContext(Dispatchers.IO) {
        val folder = folder ?: throw IOException("No place for files")
        folder.mkdirs()
        val whole = File(folder, name)
        if (whole.isFile) return@withContext
        val part = File(folder, name + PartEnding)
        val have = part.length()
        val request = Request.Builder().url(url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        web.newCall(request).execute().use { answer ->
            // It had come whole when the app was stopped, or is another file by now.
            if (answer.code == 416) {
                part.delete()
                throw IOException("The file has changed")
            }
            if (!answer.isSuccessful) throw IOException("The file's host answered ${answer.code}")
            val type = answer.header("Content-Type").orEmpty()
            if (type.startsWith("text/html")) throw IOException("A page instead of a file")
            val goesOn = answer.code == 206
            var done = if (goesOn) have else 0
            val total = answer.body.contentLength().takeIf { it > 0 }?.plus(done)
            FileOutputStream(part, goesOn).use { out ->
                val buffer = ByteArray(64 * 1024)
                val input = answer.body.byteStream()
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    done += read
                    onProgress(total?.let { done.toFloat() / it })
                }
            }
            if (total != null && done < total) throw IOException("The file ended early")
            if (!part.renameTo(whole)) throw IOException("The file could not be kept")
        }
    }

    actual fun delete(name: String) {
        folder?.let {
            File(it, name).delete()
            File(it, name + PartEnding).delete()
        }
    }

    actual fun deleteAll(prefix: String) {
        folder?.listFiles { file -> file.name.startsWith(prefix) }?.forEach(File::delete)
    }

    private const val PartEnding = ".part"
}
