package com.nuviomax.tv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import java.nio.ByteBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.json.JSONObject

/** Someone beside the words of [PauseScene]. */
class Someone(val name: String, val role: String, val initials: String, val photo: Bitmap?)

/**
 * Hands the paused picture to `onscreen.rs`, which finds the cast in it, and brings back who was found. Protected
 * films and some TVs give no copy of their picture. Then the names of the cast stand there.
 */
class OnScreen(
    private val film: () -> SurfaceView?,
    private val look: (pixels: ByteArray, width: Int, height: Int, hdr: Boolean) -> Unit,
    private val found: () -> String,
    private val show: (heading: String, people: List<Someone>) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private var copied = NOWHERE
    private var last = ""
    /** Counts the looks, so that a late copy of the one before isn't used. */
    private var turn = 0

    /** Call a few times a second. [paused] says whether the scene is wanted. */
    fun follow(paused: Boolean, position: Long, hdr: Boolean, goOn: () -> Unit) {
        if (!paused) {
            if (copied != NOWHERE) goOn()
            copied = NOWHERE
            return
        }
        if (copied == NOWHERE || abs(position - copied) > 20) {
            copied = position
            turn++
            if (last.isNotEmpty()) show("", emptyList())
            last = ""
            copy(hdr)
            return
        }
        val answer = found()
        if (answer == last) return
        last = answer
        val mine = turn
        worker.execute {
            val (heading, people) = read(answer)
            main.post { if (mine == turn && answer == last) show(heading, people) }
        }
    }

    private fun copy(hdr: Boolean) {
        val nothing = { look(ByteArray(0), 0, 0, false) }
        val from = film()?.takeIf { it.holder.surface.isValid && it.width > 0 && it.height > 0 } ?: return nothing()
        val scale = min(1f, WIDEST / max(from.width, from.height))
        val copy = Bitmap.createBitmap((from.width * scale).toInt().coerceAtLeast(1), (from.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val mine = turn
        try {
            PixelCopy.request(from, copy, { result ->
                when {
                    mine != turn || copied == NOWHERE -> {}
                    result != PixelCopy.SUCCESS -> nothing()
                    else -> worker.execute {
                        val pixels = ByteArray(copy.byteCount)
                        copy.copyPixelsToBuffer(ByteBuffer.wrap(pixels))
                        look(pixels, copy.width, copy.height, hdr)
                    }
                }
            }, main)
        } catch (_: IllegalArgumentException) {
            // The surface went away in this moment.
            nothing()
        }
    }

    private fun read(answer: String): Pair<String, List<Someone>> {
        if (answer.isEmpty()) return "" to emptyList()
        val all = JSONObject(answer)
        return all.optString("heading") to all.optJSONArray("people").objects().map {
            Someone(it.optString("name"), it.optString("role"), it.optString("initials"), runCatching { round(it.optString("photo")) }.getOrNull())
        }
    }

    /** A photo cut to a circle, with the upper part of a tall one, where the face is. */
    private fun round(file: String): Bitmap? {
        if (file.isEmpty()) return null
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file, size)
        val smaller = BitmapFactory.Options().apply { inSampleSize = max(1, min(size.outWidth, size.outHeight) / ACROSS) }
        val photo = BitmapFactory.decodeFile(file, smaller) ?: return null
        val side = min(photo.width, photo.height).toFloat()
        val shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply {
            setTranslate((side - photo.width) / 2, (side - photo.height) * 0.15f)
            postScale(ACROSS / side, ACROSS / side)
        })
        val round = Bitmap.createBitmap(ACROSS, ACROSS, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        Canvas(round).drawCircle(ACROSS / 2f, ACROSS / 2f, ACROSS / 2f, paint)
        return round
    }

    fun close() {
        turn++
        worker.shutdown()
    }

    private companion object {
        const val NOWHERE = Long.MIN_VALUE
        /** Copies are at most this wide. More makes no face clearer. */
        const val WIDEST = 1280f
        /** Photos are this many pixels wide, which is enough for a 4K screen. */
        const val ACROSS = 160
    }
}
