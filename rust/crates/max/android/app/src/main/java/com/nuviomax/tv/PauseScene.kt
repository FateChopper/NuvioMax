package com.nuviomax.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import java.util.Date
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

private const val LEFT = 72f
private const val ROOM = 620f

/** How long a part takes to come, and how much later the next one starts, in milliseconds. */
private const val RISE = 620f
private const val STEP = 110f

/** The people beside the words: how far from the right their column starts, how high one is, and the space between. */
private const val COLUMN = 372f
private const val FACE = 56f
private const val BETWEEN = 12f
private const val ARRIVES = 420f
private const val LATER = 60f

/**
 * What is playing, large enough to be read from the sofa, over the paused picture.
 * The same scene as `PauseScene` in `ui/player.slint`.
 */
class PauseScene(private val controls: Controls) {
    private class Line(val layout: StaticLayout, val color: Int, val gap: Float, val story: Boolean = false)

    private var logo: Bitmap? = null
    private var title = ""
    private var line = ""
    private var about = ""
    private var lines = emptyList<Line>()
    private var laidOut = 0
    private var heading = ""
    private var people = emptyList<Someone>()
    private var since = 0L
    private var shadeLeft: Shader? = null
    private var shadeBottom: Shader? = null
    private var shadePeople: Shader? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()

    fun describe(logo: Bitmap?, title: String, line: String, about: String) {
        this.logo = logo
        this.title = title
        this.line = line
        this.about = about
        laidOut = 0
    }

    fun people(heading: String, people: List<Someone>) {
        // The same people with their photos don't come in again.
        if (heading != this.heading || people.map { it.name } != this.people.map { it.name }) since = SystemClock.uptimeMillis()
        this.heading = heading
        this.people = people
    }

    /** Whether someone is still on the way in. */
    fun arriving(now: Long) = !controls.still && people.isNotEmpty() && now - since < ARRIVES + people.size * LATER

    private fun words(size: Float, font: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font
        textSize = size
    }

    /** Breaking lines is slow, so it happens once for each video and size. */
    private fun layOut(u: Float) {
        fun lay(text: String, size: Float, font: Typeface, most: Int) =
            StaticLayout.Builder.obtain(text, 0, text.length, words(size * u, font), (ROOM * u).toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(most)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        lines = listOfNotNull(
            title.takeIf { logo == null && it.isNotEmpty() }
                ?.let { Line(lay(it, if (it.length > 28) 40f else 56f, controls.bold, 2), Color.WHITE, 10f) },
            line.takeIf(String::isNotEmpty)?.let { Line(lay(it, 21f, controls.bold, 1), Color.WHITE, 12f) },
            about.takeIf(String::isNotEmpty)?.let { Line(lay(it, 18.5f, controls.plain, 4), 0xD6FFFFFF.toInt(), 8f, story = true) },
        )
        val (width, height) = controls.width.toFloat() to controls.height.toFloat()
        shadeLeft = LinearGradient(
            0f, 0f, width, 0f,
            intArrayOf(0xE0000000.toInt(), 0xA8000000.toInt(), 0x4D000000, 0x66000000), floatArrayOf(0f, 0.42f, 0.78f, 1f), Shader.TileMode.CLAMP,
        )
        shadeBottom = LinearGradient(0f, height * 0.54f, 0f, height, 0, 0xA6000000.toInt(), Shader.TileMode.CLAMP)
        // White names have to be read on snow, too.
        shadePeople = LinearGradient(
            width * 0.52f, 0f, width, 0f,
            intArrayOf(0, 0x94000000.toInt(), 0x8C000000.toInt()), floatArrayOf(0f, 0.54f, 1f), Shader.TileMode.CLAMP,
        )
        laidOut = controls.width
    }

    fun draw(canvas: Canvas, alpha: Float) {
        val u = controls.height / 720f
        if (laidOut != controls.width) layOut(u)
        val stage = controls.stage
        paint.color = Color.BLACK
        val beside = when {
            people.isEmpty() -> 0f
            controls.still -> 1f
            else -> ((SystemClock.uptimeMillis() - since) / ARRIVES).coerceIn(0f, 1f)
        }
        for ((shade, share) in listOf(shadeLeft to 1f, shadeBottom to 1f, shadePeople to beside)) {
            paint.shader = shade
            paint.alpha = (255 * alpha * share).toInt()
            canvas.drawRect(0f, 0f, controls.width.toFloat(), controls.height.toFloat(), paint)
        }
        paint.shader = null
        val clock = DateFormat.getTimeFormat(controls.context)
        val now = System.currentTimeMillis()
        val top = words(34 * u, controls.bold).apply {
            color = Color.WHITE
            this.alpha = (255 * alpha).toInt()
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(clock.format(Date(now)), controls.width - LEFT * u, 88 * u, top)

        // From the bottom up, so that a long story pushes the title higher.
        canvas.save()
        canvas.translate(LEFT * u, 0f)
        // The names, the story and the time come one after the other.
        fun part(place: Int) = ((alpha * (RISE + 2 * STEP) - place * STEP) / RISE).coerceIn(0f, 1f)
        fun lift(place: Int) = (1 - part(place)) * 26
        var y = 636f + lift(2)
        if (stage.duration > 0) {
            val left = max(0, stage.duration - stage.position)
            val minutes = ceil(left / 60_000.0).toInt()
            val amount = if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
            val soft = words(16 * u, controls.bold).apply {
                color = 0xD6FFFFFF.toInt()
                this.alpha = (0xD6 * part(2)).toInt()
            }
            val ends = Tongue.say("$amount left, ends at ${clock.format(Date(now + left))} if you continue now")
            canvas.drawText(ends, 0f, y * u, soft)
            y -= 32
            fun bar(share: Float, color: Int) {
                box.set(0f, y * u, ROOM * share * u, (y + 4) * u)
                paint.color = color
                paint.alpha = (paint.alpha * part(2)).toInt()
                canvas.drawRoundRect(box, 2 * u, 2 * u, paint)
            }
            bar(1f, 0x38FFFFFF)
            bar((stage.position.toFloat() / stage.duration).coerceIn(0f, 1f), controls.accent)
            y -= 24
        }
        y -= lift(2)
        for (line in lines.asReversed()) {
            y -= line.layout.height / u
            val place = if (line.story) 1 else 0
            line.layout.paint.color = line.color
            line.layout.paint.alpha = (Color.alpha(line.color) * part(place)).toInt()
            canvas.save()
            canvas.translate(0f, (y + lift(place)) * u)
            line.layout.draw(canvas)
            canvas.restore()
            y -= line.gap
        }
        logo?.let {
            val low = y + lift(0)
            val high = min(140f, 460f * it.height / it.width)
            box.set(0f, (low - high) * u, high * it.width / it.height * u, low * u)
            paint.color = Color.WHITE
            paint.alpha = (255 * part(0)).toInt()
            canvas.drawBitmap(it, null, box, paint)
            y -= high + 14
        }
        val small = words(17 * u, controls.bold).apply {
            color = controls.accent
            this.alpha = (255 * part(0)).toInt()
        }
        canvas.drawText(Tongue.say("Paused"), 0f, (y + lift(0) - 6) * u, small)
        canvas.restore()
        if (people.isNotEmpty()) drawPeople(canvas, u, part(1))
    }

    private fun drawPeople(canvas: Canvas, u: Float, alpha: Float) {
        val left = controls.width / u - COLUMN
        var y = 640f - people.size * FACE - (people.size - 1) * BETWEEN
        val small = words(17 * u, controls.bold).apply {
            color = controls.accent
            this.alpha = (255 * alpha).toInt()
        }
        canvas.drawText(Tongue.say(heading), left * u, (y - 16) * u, small)
        val strong = words(20 * u, controls.bold)
        val soft = words(16.5f * u, controls.plain)
        val short = words(19 * u, controls.bold).apply { textAlign = Paint.Align.CENTER }
        val room = (COLUMN - LEFT - FACE - 16) * u
        val passed = (SystemClock.uptimeMillis() - since).toFloat()
        for ((at, person) in people.withIndex()) {
            val way = if (controls.still) 1f else ((passed - at * LATER) / ARRIVES).coerceIn(0f, 1f)
            // Fast at first, then gently to its place.
            val here = 1 - (1 - way) * (1 - way) * (1 - way)
            val shown = alpha * here
            val x = left + (1 - here) * 24
            box.set(x * u, y * u, (x + FACE) * u, (y + FACE) * u)
            paint.color = 0x2EFFFFFF
            paint.alpha = (0x2E * shown).toInt()
            if (person.photo == null) {
                canvas.drawOval(box, paint)
                short.color = Color.WHITE
                short.alpha = (0xD6 * shown).toInt()
                canvas.drawText(person.initials, box.centerX(), box.centerY() + 7 * u, short)
            } else {
                paint.color = Color.WHITE
                paint.alpha = (255 * shown).toInt()
                canvas.drawBitmap(person.photo, null, box, paint)
            }
            fun say(text: String, font: TextPaint, base: Float, tone: Int) {
                font.color = tone
                font.alpha = (Color.alpha(tone) * shown).toInt()
                val fitting = TextUtils.ellipsize(text, font, room, TextUtils.TruncateAt.END)
                canvas.drawText(fitting, 0, fitting.length, (x + FACE + 16) * u, (y + base) * u, font)
            }
            say(person.name, strong, if (person.role.isEmpty()) 35f else 24f, Color.WHITE)
            if (person.role.isNotEmpty()) say(person.role, soft, 46f, 0xD6FFFFFF.toInt())
            y += FACE + BETWEEN
        }
    }
}
