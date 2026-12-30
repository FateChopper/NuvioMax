package com.nuviomax.tv

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.roundToInt

private const val FADE = 340L

/** The same loading screen as the rest of the app has, over Android's own player. */
class Loading(private val root: View) {
    private val page = root.findViewById<View>(R.id.loading)
    private val art = root.findViewById<ImageView>(R.id.art)
    private val animation = root.findViewById<LoadingAnimation>(R.id.animation)
    private var waiting = false

    /** Whether the page still covers the video. */
    var covers = false
        private set

    fun open(request: JSONObject) {
        val look = request.optJSONObject("loading") ?: JSONObject()
        covers = true
        waiting = false
        page.animate().cancel()
        page.alpha = 1f
        page.visibility = View.VISIBLE
        art.setImageBitmap(BitmapFactory.decodeFile(look.optString("art")))
        art.animate().cancel()
        art.scaleX = 1f
        art.scaleY = 1f
        // It drifts closer, very slowly.
        art.animate().scaleX(1.05f).scaleY(1.05f).setDuration(20_000)
        page.contentDescription = request.optString("title")
        animation.look = look
        // The height is a share of the screen, which is known once it was laid out.
        root.post { if (covers) place(0.285f) }
    }

    /** The first picture is there. */
    fun close() {
        if (!covers) return
        covers = false
        animation.fade(false)
        page.animate().alpha(0f).setDuration(FADE).withEndAction {
            page.visibility = View.GONE
            art.setImageDrawable(null)
        }
    }

    /** The video waits for data. Only the animation shows it. */
    fun wait(on: Boolean) {
        if (covers || waiting == on) return
        waiting = on
        if (on) place(0.17f) else animation.fade(false)
    }

    private fun place(size: Float) {
        val side = (root.height * size).roundToInt()
        animation.layoutParams = FrameLayout.LayoutParams(side, side, Gravity.CENTER)
        animation.fade(true)
    }
}

/** The logo in glass where something small waits: 90 pictures of 144 pixels, three seconds that go round. */
class Waits(context: Context) : View(context) {
    private val part = Rect()
    private val whole = Rect()
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun onDraw(canvas: Canvas) {
        val at = (SystemClock.uptimeMillis() * 30 / 1000 % 90).toInt()
        part.set(at % 10 * 144, at / 10 * 144, at % 10 * 144 + 144, at / 10 * 144 + 144)
        whole.set(0, 0, width, height)
        canvas.drawBitmap(pictures(resources), part, whole, smooth)
        postInvalidateDelayed(16)
    }

    private companion object {
        private var kept: Bitmap? = null
        fun pictures(resources: Resources) =
            kept ?: resources.assets.open("waits.webp").use { BitmapFactory.decodeStream(it) }.also { kept = it }
    }
}

/** Draws `loading.glsl`, which the Rust side sends along. */
class LoadingAnimation(context: Context, attributes: AttributeSet) : GLSurfaceView(context, attributes), GLSurfaceView.Renderer {
    @Volatile var look = JSONObject()

    @Volatile private var wanted = false
    @Volatile private var shown = 0f
    private var program = 0
    private var side = 1
    private var time = 0f
    private var last = 0L
    private val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0) }

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        setRenderer(this)
    }

    fun fade(show: Boolean) {
        wanted = show && look.optInt("kind") > 0
        removeCallbacks(hide)
        if (wanted) visibility = View.VISIBLE else postDelayed(hide, FADE + 60)
    }

    private val hide = Runnable { visibility = View.GONE }

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        shown = 0f
        last = 0
        val made = GLES20.glCreateProgram()
        for ((kind, source) in listOf(
            GLES20.GL_VERTEX_SHADER to "attribute vec2 corner;\nvoid main() { gl_Position = vec4(corner, 0.0, 1.0); }\n",
            GLES20.GL_FRAGMENT_SHADER to "precision highp float;\n#define color gl_FragColor\n" + look.optString("shader"),
        )) {
            val shader = GLES20.glCreateShader(kind)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            GLES20.glAttachShader(made, shader)
            GLES20.glDeleteShader(shader)
        }
        GLES20.glBindAttribLocation(made, 0, "corner")
        GLES20.glLinkProgram(made)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(made, GLES20.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) Log.w("Loading", "This TV can't draw the animation: " + GLES20.glGetProgramInfoLog(made))
        program = if (linked[0] == 0) 0 else made
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        side = height
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(unused: GL10?) {
        val now = System.nanoTime()
        // A slow frame slows it down instead of making it jump.
        val step = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(1f / 12)
        last = now
        time += step
        val by = step * 1000 / FADE
        shown = (if (wanted) shown + by else shown - by).coerceIn(0f, 1f)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (program == 0 || shown <= 0f) return
        GLES20.glUseProgram(program)
        fun at(name: String) = GLES20.glGetUniformLocation(program, name)
        GLES20.glUniform1f(at("uHeight"), side.toFloat())
        GLES20.glUniform1f(at("uUnit"), side * 0.4f)
        GLES20.glUniform2f(at("uCenter"), side / 2f, side / 2f)
        GLES20.glUniform1f(at("uTime"), if (look.optBoolean("still")) 0.9f else time)
        GLES20.glUniform1f(at("uKind"), look.optInt("kind").toFloat())
        GLES20.glUniform1f(at("uShow"), shown * shown * (3 - 2 * shown))
        for ((name, key) in listOf("uA" to "first", "uB" to "second")) {
            val color = look.optInt(key)
            GLES20.glUniform3f(at(name), (color shr 16 and 255) / 255f, (color shr 8 and 255) / 255f, (color and 255) / 255f)
        }
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
}
