package com.nuviomax.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import kotlin.math.roundToInt

/**
 * Draws the subtitles in it with every pixel of the TV. A 4K TV draws its apps in 1080p and stretches them, except for
 * what is on a surface with a size of its own. Where that doesn't help, or before it is there, they are drawn as usual.
 */
class SharpSubtitles(context: Context) : FrameLayout(context), SurfaceHolder.Callback {
    private val paper = SurfaceView(context).apply {
        visibility = GONE
        // Above the film, and below the controls.
        setZOrderMediaOverlay(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        holder.addCallback(this@SharpSubtitles)
    }
    private var size = 0 to 0
    private var ready = false
    private var due = false
    private val redraw = Runnable {
        due = false
        if (ready) paint()
    }

    init {
        addView(paper, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** There are lines to show. Without any, the surface would only be more work for the TV. */
    fun wake() {
        val pixels = display?.mode?.physicalWidth ?: return
        val scale = pixels / rootView.width.coerceAtLeast(1).toFloat()
        val new = (width * scale).roundToInt() to (height * scale).roundToInt()
        if (scale < 1.1f || new.first <= 0 || new.second <= 0) {
            paper.visibility = GONE
            return
        }
        if (new != size) {
            size = new
            paper.holder.setFixedSize(new.first, new.second)
        }
        paper.visibility = VISIBLE
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        if (paper.visibility == VISIBLE) post(::wake)
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean =
        if (ready && child !== paper) false else super.drawChild(canvas, child, drawingTime)

    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        if (!ready || due || child === paper) return
        due = true
        postOnAnimation(redraw)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (width to height != size) return
        ready = paint()
        invalidate()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        ready = false
        invalidate()
    }

    /** False when the surface can't be drawn on. */
    private fun paint(): Boolean {
        val surface = paper.holder.surface?.takeIf { it.isValid } ?: return false
        val canvas = runCatching { surface.lockHardwareCanvas() }.getOrNull() ?: return false
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        canvas.scale(canvas.width / width.coerceAtLeast(1).toFloat(), canvas.height / height.coerceAtLeast(1).toFloat())
        for (index in 0 until childCount) {
            val lines = getChildAt(index)
            if (lines === paper || lines.visibility != VISIBLE || lines.alpha <= 0f) continue
            val before = canvas.save()
            if (lines.alpha < 1f) canvas.saveLayerAlpha(null, (lines.alpha * 255).roundToInt())
            canvas.translate(lines.left.toFloat(), lines.top.toFloat())
            lines.draw(canvas)
            canvas.restoreToCount(before)
        }
        surface.unlockCanvasAndPost(canvas)
        return true
    }
}
