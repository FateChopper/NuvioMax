package com.nuvio.app.features.player.motion

import android.content.Context
import android.util.Log
import com.nuvio.app.features.player.upscale.UpscaleSettings
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

private const val TAG = "MotionModel"

/** The AI model that finds how things move between two frames: RIFE 4.6, without its last step. Loaded once, when wanted. */
internal object MotionModel {
    const val FILE = "motion-rife-4.6.bin"
    const val SIZE = 10_050_976
    private const val SUM = "7ade253ec8481ca04208923c175f9a8ad37560fc7be58788c615540409c68082"
    private const val PLACE = "https://fatechopper.github.io/NuvioMax/site/models/$FILE"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loading = Mutex()

    /** Null until it is all there. */
    fun file(context: Context): File? = place(context).takeIf { it.length() == SIZE.toLong() }

    private fun place(context: Context) = File(File(context.filesDir, "motion"), FILE)

    /** Loads it, unless it is there or on its way, and tells the settings how that goes. */
    fun load(context: Context) {
        if (file(context) != null) return
        scope.launch {
            if (!loading.tryLock()) return@launch
            try {
                UpscaleSettings.motionAiLoads(percent = 0)
                fetch(place(context)) { UpscaleSettings.motionAiLoads(percent = it) }
                UpscaleSettings.motionAiLoads(percent = null)
            } catch (error: IOException) {
                Log.w(TAG, "The AI for smooth motion didn't arrive", error)
                UpscaleSettings.motionAiLoads(percent = null, failed = true)
            } finally {
                loading.unlock()
            }
        }
    }

    private fun fetch(to: File, tell: (percent: Int) -> Unit) {
        val connection = URL(PLACE).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Answered ${connection.responseCode}")
            connection.inputStream.use { keepMotionModel(it, to, SIZE, SUM, tell) }
        } finally {
            connection.disconnect()
        }
    }
}

/** Puts what [input] gives at [to], once it is whole: [size] bytes with the checksum [sum]. */
@Throws(IOException::class)
internal fun keepMotionModel(input: java.io.InputStream, to: File, size: Int, sum: String, tell: (percent: Int) -> Unit) {
    val unfinished = File(to.path + ".new")
    to.parentFile?.mkdirs()
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        var told = 0
        unfinished.outputStream().use { output ->
            val chunk = ByteArray(64 shl 10)
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                count += read
                if (count > size) throw IOException("It is larger than expected")
                digest.update(chunk, 0, read)
                output.write(chunk, 0, read)
                val percent = (count * 100 / size).toInt()
                if (percent != told) tell(percent)
                told = percent
            }
        }
        val found = digest.digest().joinToString("") { "%02x".format(it) }
        if (count != size.toLong() || found != sum) throw IOException("It is damaged")
        if (!unfinished.renameTo(to)) throw IOException("There is no place for it")
    } finally {
        unfinished.delete()
    }
}
