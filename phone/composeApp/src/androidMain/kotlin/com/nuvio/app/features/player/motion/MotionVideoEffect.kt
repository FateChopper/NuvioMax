package com.nuvio.app.features.player.motion

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.nuvio.app.features.player.models.ModelStore
import com.nuvio.app.features.player.upscale.UpscaleGlException
import java.io.IOException
import java.util.concurrent.Executor
import kotlin.math.roundToInt

private const val TAG = "SmoothMotion"

/** Fills in pictures between the frames of ExoPlayer's video, up to the screen's [refreshRate] and [mostPerFrame]. */
@OptIn(UnstableApi::class)
internal class MotionVideoEffect(
    /** Of the screen, read for every frame, as [speed] is. */
    private val refreshRate: () -> Float,
    private val mostPerFrame: Int,
    /** How fast the film plays, read for every frame. */
    private val speed: () -> Float = { 1f },
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        MotionShaderProgram(context, refreshRate, if (useHdr) 1 else mostPerFrame, useHdr, speed)
}

/**
 * How many pictures one frame becomes: as many as the screen shows meanwhile, so that each stays up equally long. Films
 * often keep their times in whole milliseconds and screens report 119.88 for 120, so a little less still counts as whole.
 */
internal fun motionPicturesPerFrame(frameUs: Long, refreshRate: Float, most: Int, speed: Float = 1f): Int {
    // A jump, a missing frame, or a film that is as quick as the screen already.
    if (frameUs !in ShortestFrameUs..LongestFrameUs) return 1
    return (frameUs / speed.coerceAtLeast(0.1f) * refreshRate.roundToInt() / 1_000_000f + 0.12f).toInt().coerceIn(1, most)
}

private const val ShortestFrameUs = 9_000L
private const val LongestFrameUs = 70_000L

/** With the newest shaders on this device, or those that came with the app when the GPU can't read them. */
@Throws(UpscaleGlException::class)
private fun newestRenderer(context: Context, width: Int, height: Int): MotionRenderer {
    val newest = ModelStore.current(context)
    if (newest.folder != null) {
        try {
            return MotionRenderer(width, height, MotionShaders.parse(newest.motion(context)))
        } catch (error: UpscaleGlException) {
            Log.w(TAG, "The newer shaders don't work here", error)
        } catch (error: IllegalArgumentException) {
            Log.w(TAG, "The newer shaders are incomplete", error)
        } catch (error: IOException) {
            Log.w(TAG, "The newer shaders can't be read", error)
        }
    }
    return MotionRenderer(width, height, MotionShaders.parse(ModelStore.builtIn(context).motion(context)))
}

@OptIn(UnstableApi::class)
private class MotionShaderProgram(
    private val context: Context,
    private val refreshRate: () -> Float,
    private val most: Int,
    private val precise: Boolean,
    private val speed: () -> Float,
) : GlShaderProgram {
    private var input = object : GlShaderProgram.InputListener {} as GlShaderProgram.InputListener
    private var output = object : GlShaderProgram.OutputListener {} as GlShaderProgram.OutputListener
    private var errors = GlShaderProgram.ErrorListener { }
    private var errorExecutor = Executor(Runnable::run)

    private var renderer: MotionRenderer? = null
    private var width = 0
    private var height = 0
    private val free = ArrayDeque<GlTextureInfo>()
    private val used = mutableListOf<GlTextureInfo>()
    private var lastUs = NoTime

    /** Whether the frame before is still being waited for. One at a time is asked for. */
    private var asked = false

    override fun setInputListener(inputListener: GlShaderProgram.InputListener) {
        input = inputListener
        asked = false
        askIfRoom()
    }

    override fun setOutputListener(outputListener: GlShaderProgram.OutputListener) {
        output = outputListener
    }

    override fun setErrorListener(executor: Executor, errorListener: GlShaderProgram.ErrorListener) {
        errorExecutor = executor
        errors = errorListener
    }

    private fun askIfRoom() {
        if (asked || width > 0 && free.size < most) return
        asked = true
        input.onReadyToAcceptInputFrame()
    }

    override fun queueInputFrame(glObjectsProvider: GlObjectsProvider, inputTexture: GlTextureInfo, presentationTimeUs: Long) {
        asked = false
        try {
            if (inputTexture.width != width || inputTexture.height != height) configure(glObjectsProvider, inputTexture)
            val renderer = checkNotNull(renderer)
            renderer.add(inputTexture.texId)
            input.onInputFrameProcessed(inputTexture)
            val frameUs = if (lastUs == NoTime) 0L else presentationTimeUs - lastUs
            val pictures = if (renderer.ready) motionPicturesPerFrame(frameUs, refreshRate(), minOf(most, free.size), speed()) else 1
            for (picture in 1 until pictures) {
                val time = picture / pictures.toFloat()
                emit(lastUs + (frameUs * time).toLong()) { renderer.drawBetween(it, time) }
            }
            emit(presentationTimeUs, renderer::drawNewest)
            lastUs = presentationTimeUs
            askIfRoom()
        } catch (error: UpscaleGlException) {
            fail(VideoFrameProcessingException(error, presentationTimeUs))
        } catch (error: GlUtil.GlException) {
            fail(VideoFrameProcessingException(error, presentationTimeUs))
        }
    }

    private fun fail(error: VideoFrameProcessingException) = errorExecutor.execute { errors.onError(error) }

    private inline fun emit(timeUs: Long, draw: (framebuffer: Int) -> Unit) {
        val texture = free.removeFirst()
        used += texture
        draw(texture.fboId)
        output.onOutputFrameAvailable(texture, timeUs)
    }

    private fun configure(provider: GlObjectsProvider, frame: GlTextureInfo) {
        renderer?.release()
        renderer = null
        (free + used).forEach { it.release() }
        free.clear()
        used.clear()
        width = frame.width
        height = frame.height
        lastUs = NoTime
        renderer = newestRenderer(context, width, height)
        // Those of the next frame are drawn while the player still shows these.
        repeat(most * 2) {
            free += provider.createBuffersForTexture(GlUtil.createTexture(width, height, /* useHighPrecisionColorComponents = */ precise), width, height)
        }
    }

    override fun releaseOutputFrame(outputTexture: GlTextureInfo) {
        if (!used.remove(outputTexture)) return
        free += outputTexture
        askIfRoom()
    }

    override fun signalEndOfCurrentInputStream() = output.onCurrentOutputStreamEnded()

    override fun flush() {
        free += used
        used.clear()
        renderer?.forget()
        lastUs = NoTime
        input.onFlush()
        asked = false
        askIfRoom()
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
        const val NoTime = Long.MIN_VALUE
    }
}
