package com.nuvio.app.foldable.onscreen

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import coil3.SingletonImageLoader
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.nuvio.app.core.rust.RustEngine
import com.nuvio.app.features.audiosync.asr.AsrModel
import com.nuvio.app.features.audiosync.asr.AsrModelFiles
import com.nuvio.app.features.audiosync.asr.isComplete
import com.nuvio.app.features.audiosync.asr.saveVerified
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Compares faces with the networks in rust/crates/faces. */
internal class AndroidFaceReader(private val context: Context, private val engine: RustEngine) : FaceReader {
    private val folder = File(context.noBackupFilesDir, "faces")
    /** One file and one network, whoever asks. */
    private val turn = Mutex()
    /** The one in memory is ready for so many processor cores, or 0. */
    private var cores = 0
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val file: AsrModelFiles.Asset? by lazy {
        engine.facesFile()?.split(' ')?.let { (name, sha256, bytes) -> AsrModelFiles.Asset(name, bytes.toLong(), sha256) }
    }

    override suspend fun prepare(): Boolean = withContext(Dispatchers.IO) {
        val file = file ?: return@withContext false
        turn.withLock {
            if (AsrModelFiles.isComplete(folder, listOf(file))) return@withLock true
            // It is a nicety, so nobody pays for it.
            if (!AsrModel.isUnmetered(context)) return@withLock false
            try {
                val connection = URL("$Place${file.name}").openConnection() as HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                try {
                    connection.inputStream.use { AsrModelFiles.saveVerified(it, folder, file) { ensureActive() } }
                } finally {
                    connection.disconnect()
                }
                true
            } catch (_: IOException) {
                false
            }
        }
    }

    /** The network, for [wanted] cores: few while a film plays, more while it is paused. */
    private suspend fun <T> withFaces(wanted: Int, work: () -> T?): T? = withContext(Dispatchers.Default) {
        turn.withLock {
            val file = file ?: return@withLock null
            if (cores != wanted) {
                if (!AsrModelFiles.isComplete(folder, listOf(file))) return@withLock null
                cores = if (engine.loadFaces(File(folder, file.name).path, wanted)) wanted else 0
            }
            if (cores == 0) null else work()
        }
    }

    override suspend fun learn(photo: String): FloatArray? {
        val request = photoRequest(context, photo).newBuilder().allowHardware(false).size(LearningSize).build()
        val picture = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
        val pixels = picture.rgba()
        return withFaces(LearningCores) { engine.learnFace(pixels, picture.width, picture.height) }
    }

    override suspend fun find(picture: FilmPicture, cast: List<List<FloatArray>>): List<Int> {
        val owners = cast.flatMapIndexed { at, faces -> faces.map { at } }.toIntArray()
        if (owners.isEmpty()) return emptyList()
        val faces = cast.flatten()
        val all = FloatArray(faces.sumOf { it.size })
        faces.fold(0) { at, face -> face.copyInto(all, at); at + face.size }
        val found = withFaces(LookingCores) { with(picture) { engine.findFaces(rgba, width, height, pq, all, owners) } }
        return found?.toList().orEmpty()
    }

    override fun rest() {
        background.launch {
            turn.withLock {
                if (cores != 0) engine.unloadFaces()
                cores = 0
            }
        }
    }

    private companion object {
        /** Where the app's other models are too. */
        const val Place = "https://fatechopper.github.io/NuvioMax/site/models/"
        const val LearningCores = 2
        const val LookingCores = 4
        const val LearningSize = 330
    }
}

/** Copies are at most this wide. More makes no face clearer. */
private const val WidestCopy = 1280f

/** A copy of what this shows, a SurfaceView or a TextureView. Null for a protected video. */
internal suspend fun View.copyFilm(pq: Boolean, surface: Surface? = (this as? SurfaceView)?.holder?.surface): FilmPicture? {
    if (width <= 0 || height <= 0) return null
    val scale = minOf(1f, WidestCopy / maxOf(width, height))
    val copy = Bitmap.createBitmap((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val there = if (this is TextureView) {
        isAvailable.also { if (it) getBitmap(copy) }
    } else {
        surface?.isValid == true && surface.copyTo(copy)
    }
    return if (there) withContext(Dispatchers.Default) { FilmPicture(copy.rgba(), copy.width, copy.height, pq) } else null
}

private suspend fun Surface.copyTo(copy: Bitmap): Boolean = suspendCancellableCoroutine { answer ->
    try {
        PixelCopy.request(this, copy, { answer.resume(it == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
    } catch (_: IllegalArgumentException) {
        // The surface went away in this moment.
        answer.resume(false)
    }
}

private fun Bitmap.rgba(): ByteArray {
    val plain = if (config == Bitmap.Config.ARGB_8888) this else copy(Bitmap.Config.ARGB_8888, false)
    return ByteArray(plain.byteCount).also { plain.copyPixelsToBuffer(ByteBuffer.wrap(it)) }
}
