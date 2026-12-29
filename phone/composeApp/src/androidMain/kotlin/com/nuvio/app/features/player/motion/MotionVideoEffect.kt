package com.nuvio.app.features.player.motion

import android.content.Context
import android.opengl.GLES20
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.nuvio.app.features.player.models.ModelSet
import com.nuvio.app.features.player.models.ModelStore
import com.nuvio.app.features.player.models.modelText
import com.nuvio.app.features.player.upscale.UpscaleGlException
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor

private const val TAG = "SmoothMotion"

/** Fills in pictures between the frames of ExoPlayer's video. Both numbers are read for every frame. */
@OptIn(UnstableApi::class)
internal class MotionVideoEffect(
    /** Pictures a second for the viewer. 0 leaves the film as it is. */
    private val rate: () -> Float,
    private val speed: () -> Float,
    /** Told how many there really are, on the player's GL thread. */
    private val onFilled: (Float) -> Unit,
    /** The file of the AI model while it is wanted. */
    private val model: () -> File? = { null },
    /** Told whether that finds how things move, on the same thread. */
    private val onModel: (Boolean) -> Unit = {},
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        MotionShaderProgram(context, rate, speed, useHdr, onFilled, model, onModel)
}

/** With the newest shaders on this device, or those that came with the app when the GPU can't read them. */
@Throws(UpscaleGlException::class)
private fun newestRenderer(context: Context, width: Int, height: Int, hdr: Boolean): MotionRenderer {
    fun renderer(set: ModelSet): MotionRenderer {
        val shaders = MotionShaders.parse(set.motion(context))
        val fitting = if (hdr) requireNotNull(shaders.forHdr()) { "They don't know HDR" } else shaders
        return MotionRenderer(width, height, fitting, hdr)
    }
    val newest = ModelStore.current(context)
    if (newest.folder != null) {
        try {
            return renderer(newest)
        } catch (error: UpscaleGlException) {
            Log.w(TAG, "The newer shaders don't work here", error)
        } catch (error: IllegalArgumentException) {
            Log.w(TAG, "The newer shaders are incomplete", error)
        } catch (error: IOException) {
            Log.w(TAG, "The newer shaders can't be read", error)
        }
    }
    return renderer(ModelStore.builtIn(context))
}

@OptIn(UnstableApi::class)
private class MotionShaderProgram(
    private val context: Context,
    private val rate: () -> Float,
    private val speed: () -> Float,
    /** Then the frames are light, in numbers of sixteen bits. */
    private val hdr: Boolean,
    private val onFilled: (Float) -> Unit,
    private val model: () -> File?,
    private val onModel: (Boolean) -> Unit,
) : GlShaderProgram {
    private var input = object : GlShaderProgram.InputListener {} as GlShaderProgram.InputListener
    private var output = object : GlShaderProgram.OutputListener {} as GlShaderProgram.OutputListener
    private var errors = GlShaderProgram.ErrorListener { }
    private var errorExecutor = Executor(Runnable::run)

    private var renderer: MotionDrawer? = null
    private var cost = MotionCost(0f, 0f)
    private var width = 0
    private var height = 0
    private val free = ArrayDeque<GlTextureInfo>()
    private val used = mutableListOf<GlTextureInfo>()

    /** Those that still need a free texture. The next frame is only asked for after them. */
    private val waiting = ArrayDeque<MotionPicture>()
    private var lastUs = NO_TIME
    private var asked = false
    private var ends = false

    override fun setInputListener(inputListener: GlShaderProgram.InputListener) {
        input = inputListener
        asked = false
        goOn()
    }

    override fun setOutputListener(outputListener: GlShaderProgram.OutputListener) {
        output = outputListener
    }

    override fun setErrorListener(executor: Executor, errorListener: GlShaderProgram.ErrorListener) {
        errorExecutor = executor
        errors = errorListener
    }

    override fun queueInputFrame(glObjectsProvider: GlObjectsProvider, inputTexture: GlTextureInfo, presentationTimeUs: Long) {
        asked = false
        guarded(presentationTimeUs) {
            if (inputTexture.width != width || inputTexture.height != height) configure(glObjectsProvider, inputTexture)
            // It turned out to be too much, beside everything else.
            if (renderer is AiMotionRenderer && model() == null && free.isNotEmpty()) chooseRenderer(inputTexture)
            val renderer = checkNotNull(renderer)
            renderer.add(inputTexture.texId)
            input.onInputFrameProcessed(inputTexture)
            waiting += if (renderer.ready && lastUs != NO_TIME) between(lastUs, presentationTimeUs) else listOf(MotionPicture(presentationTimeUs, 1f))
            lastUs = presentationTimeUs
        }
        goOn()
    }

    private fun between(lastUs: Long, nowUs: Long): List<MotionPicture> {
        val pace = speed()
        val film = 1_000_000f * pace / (nowUs - lastUs).coerceAtLeast(1)
        val now = cost.affordable(rate(), film)
        return motionPictures(lastUs, nowUs, now, pace).also { onFilled(if (it.size == 1 && it[0].between == 1f) 0f else now) }
    }

    /** Draws what waits as long as there is room, then asks for the next frame. */
    private fun goOn() {
        while (waiting.isNotEmpty() && free.isNotEmpty()) {
            val picture = waiting.removeFirst()
            guarded(picture.timeUs) {
                val texture = free.removeFirst()
                used += texture
                val renderer = checkNotNull(renderer)
                if (picture.between > 0.98f) renderer.drawNewest(texture.fboId) else renderer.drawBetween(texture.fboId, picture.between)
                output.onOutputFrameAvailable(texture, picture.timeUs)
            }
        }
        if (waiting.isNotEmpty()) return
        if (ends) {
            ends = false
            output.onCurrentOutputStreamEnded()
        }
        if (asked) return
        asked = true
        input.onReadyToAcceptInputFrame()
    }

    private inline fun guarded(timeUs: Long, block: () -> Unit) {
        val error = try {
            return block()
        } catch (error: UpscaleGlException) {
            error
        } catch (error: GlUtil.GlException) {
            error
        }
        errorExecutor.execute { errors.onError(VideoFrameProcessingException(error, timeUs)) }
    }

    private fun configure(provider: GlObjectsProvider, frame: GlTextureInfo) {
        renderer?.release()
        renderer = null
        (free + used).forEach { it.release() }
        free.clear()
        used.clear()
        waiting.clear()
        width = frame.width
        height = frame.height
        // The player hands pictures to the screen about every 10 ms, and by then the next ones have to be there.
        // Those of HDR take twice the memory.
        repeat(if (rate() <= 100f) 5 else if (hdr) 6 else 8) {
            free += provider.createBuffersForTexture(GlUtil.createTexture(width, height, /* useHighPrecisionColorComponents = */ hdr), width, height)
        }
        chooseRenderer(frame)
    }

    /** Needs a free texture. */
    private fun chooseRenderer(frame: GlTextureInfo) {
        renderer?.release()
        renderer = null
        lastUs = NO_TIME
        val drawer = aiRenderer() ?: newestRenderer(context, width, height, hdr)
        renderer = drawer
        onModel(drawer is AiMotionRenderer)
        cost = measure(drawer, frame.texId, free.first().fboId)
        Log.i(TAG, "$width × $height takes $cost ms" + if (drawer is AiMotionRenderer) " with the AI model" else "")
    }

    /** The one for the AI model, if it is wanted and this GPU is quick enough for it. */
    private fun aiRenderer(): MotionDrawer? {
        val file = model() ?: return null
        return try {
            AiMotionRenderer(width, height, modelText(context, "motion-ai.glsl", folder = null), file, hdr)
        } catch (error: UpscaleGlException) {
            Log.w(TAG, "Going on without the AI model", error)
            null
        } catch (error: IOException) {
            Log.w(TAG, "The AI model can't be read", error)
            null
        }
    }

    /** The first rounds also wake the GPU up and finish its programs, so the best one counts. */
    private fun measure(renderer: MotionDrawer, frame: Int, target: Int): MotionCost {
        fun milliseconds(block: () -> Unit): Float {
            val start = System.nanoTime()
            block()
            GLES20.glFinish()
            return (System.nanoTime() - start) / 1e6f
        }
        val rounds = List(4) {
            val search = milliseconds {
                renderer.add(frame)
                renderer.add(frame)
                renderer.drawBetween(target, 0.4f)
            }
            search to milliseconds { repeat(2) { renderer.drawBetween(target, 0.6f) } } / 2
        }
        renderer.forget()
        val picture = rounds.minOf { it.second }
        return MotionCost(search = (rounds.minOf { it.first } - picture).coerceAtLeast(0f), picture)
    }

    override fun releaseOutputFrame(outputTexture: GlTextureInfo) {
        if (!used.remove(outputTexture)) return
        free += outputTexture
        goOn()
    }

    override fun signalEndOfCurrentInputStream() {
        ends = true
        if (waiting.isEmpty()) {
            ends = false
            output.onCurrentOutputStreamEnded()
        }
    }

    override fun flush() {
        free += used
        used.clear()
        waiting.clear()
        ends = false
        renderer?.forget()
        lastUs = NO_TIME
        input.onFlush()
        asked = false
        goOn()
    }

    override fun release() {
        renderer?.release()
        renderer = null
        try {
            (free + used).forEach { it.release() }
            free.clear()
            used.clear()
            GlUtil.checkGlError()
        } catch (error: GlUtil.GlException) {
            throw VideoFrameProcessingException(error)
        }
    }

    private companion object {
        const val NO_TIME = Long.MIN_VALUE
    }
}
