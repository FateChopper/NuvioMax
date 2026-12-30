package com.nuvio.app.features.player.motion

import android.opengl.GLES20
import android.opengl.GLES30
import androidx.annotation.WorkerThread
import com.nuvio.app.features.player.upscale.UpscaleGlException
import com.nuvio.app.features.player.upscale.checkGl
import com.nuvio.app.features.player.upscale.linkFullFrameProgram
import com.nuvio.app.features.player.upscale.requireHalfFloatTargets
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Fills in pictures with the AI model whose steps are in `motion-ai.glsl`, which explains them. [shaders] is that text, and
 * [model] the file with the model's numbers, which the viewer downloaded.
 *
 * With [hdr] the frames are the light of an HDR film. It sees both frames in a small size: the largest that this GPU gets
 * through in time. When none is, this throws. All calls belong on one thread with a current OpenGL ES 3 context, as with
 * [MotionRenderer].
 */
@WorkerThread
internal class AiMotionRenderer(private val width: Int, private val height: Int, shaders: String, model: File, hdr: Boolean = false) :
    MotionDrawer {
    private class Texture(val id: Int, val width: Int, val height: Int)

    /** Textures that are drawn together, and the size of one tile without the line around it. */
    private inner class Group(val width: Int, val height: Int, tiles: Int, border: Int, count: Int) {
        val stepX = width + 2 * border
        val stepY = height + 2 * border
        val textures = List(count) { texture(stepX * minOf(tiles, 4), stepY * ((tiles + 3) / 4), GLES30.GL_RGBA16F, sized) }
        val framebuffer = IntArray(1).also { GLES20.glGenFramebuffers(1, it, 0) }[0].also(framebuffers::add)

        init {
            val places = IntArray(count) { GLES20.GL_COLOR_ATTACHMENT0 + it }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer)
            textures.forEachIndexed { at, texture ->
                GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, places[at], GLES20.GL_TEXTURE_2D, texture.id, 0)
            }
            GLES30.glDrawBuffers(count, places, 0)
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                throw UpscaleGlException("The AI model can't be drawn here")
            }
            // The lines around the tiles stay empty.
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }

        fun inputs(): Array<Pair<String, Int>> = Array(textures.size) { "IN$it" to textures[it].id }
    }

    /** One layer of the model: how many tiles go in and come out, and where its numbers start. */
    private class Layer(val kind: MotionLayer, val program: Int, val start: Int)

    private class Round(val scale: Int, val input: Group, val half: Group, val others: List<Group>, val wide: Group, val unfolded: Group)

    private val made = mutableListOf<Int>()
    private val sized = mutableListOf<Int>()
    private val framebuffers = mutableListOf<Int>()
    private val programs = mutableListOf<Int>()
    private val places = HashMap<Pair<Int, String>, Int>()
    private val numbers = IntArray(1)
    private val framebuffer = IntArray(1)

    private val small: Int
    private val look: Int
    private val unfold: Int
    private val add: Int
    private val fit: Int
    private val shift: Int
    private val between: Int
    private val copy: Int
    private val layers: List<Layer>

    private var before: Texture
    private var after: Texture
    private var smallWidth = 0
    private var smallHeight = 0
    private lateinit var smallBefore: Texture
    private lateinit var smallAfter: Texture
    private lateinit var rounds: List<Round>
    private lateinit var sums: List<Group>
    private lateinit var moved: Group
    private val whole: Texture
    private var frames = 0
    private var searched = false

    init {
        try {
            requireHalfFloatTargets(needed = true)
            val most = IntArray(2)
            GLES20.glGetIntegerv(GLES30.GL_MAX_UNIFORM_BLOCK_SIZE, most, 0)
            GLES20.glGetIntegerv(GLES30.GL_MAX_DRAW_BUFFERS, most, 1)
            if (most[0] < LARGEST_BLOCK || most[1] < 4) throw UpscaleGlException("The AI model needs a newer GPU")
            val steps = shaders.split("//!STEP ").drop(1).associate { it.substringBefore('\n').trim() to it.substringAfter('\n') }
            fun link(name: String, more: String = ""): Int = linkFullFrameProgram(source(steps[name].orEmpty(), name in COARSE, more)).also(programs::add)
            small = link("Small", if (hdr) "#define HDR\n" else "")
            look = link("Look")
            unfold = link("Unfold")
            add = link("Add")
            fit = link("Fit")
            shift = link("Shift")
            between = link("Between")
            copy = linkFullFrameProgram(COPY).also(programs::add)
            val known = HashMap<Pair<Boolean, Pair<Int, Int>>, Int>()
            var start = 0
            layers = MotionLayer.all.map { layer ->
                val program = known.getOrPut(layer.doubles to (layer.from to layer.stride)) {
                    link(if (layer.doubles) "Wider" else "Layer", "#define TILES ${layer.from}\n#define STRIDE ${layer.stride}\n")
                        .also(::placeBlocks)
                }
                Layer(layer, program, start).also { start += layer.parts * layer.apart }
            }
            takeNumbers(model, start)
            GLES20.glGenFramebuffers(1, framebuffer, 0)
            val format = if (hdr) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
            before = texture(width, height, format, made)
            after = texture(width, height, format, made)
            whole = texture(1, 1, GLES30.GL_RGBA16F, made)
            checkGl("motion model setup")
            chooseSize()
        } catch (error: UpscaleGlException) {
            release()
            throw error
        } catch (error: IOException) {
            release()
            throw UpscaleGlException("The AI model can't be read: ${error.message}")
        }
    }

    private fun source(body: String, coarse: Boolean, more: String): String {
        val exact = if (coarse) "mediump" else "highp"
        val out = if ("OUT(" in body) "#define OUT(n) layout(location = n) out\n" else "out vec4 color;\n"
        return "#version 300 es\nprecision $exact float;\nprecision highp int;\nprecision $exact sampler2D;\n" +
            "in highp vec2 vPos;\n#define at vPos\n$out$more$body"
    }

    private fun placeBlocks(program: Int) = repeat(4) { part ->
        GLES30.glUniformBlockBinding(program, GLES30.glGetUniformBlockIndex(program, "Weights$part"), part)
    }

    /** Brings the model's numbers, each of sixteen bits, to the GPU. */
    private fun takeNumbers(model: File, floats: Int) {
        val file = ByteBuffer.wrap(model.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        if (file.remaining() != MotionLayer.fileNumbers) throw UpscaleGlException("This isn't the AI model")
        val all = ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder())
        val into = all.asFloatBuffer()
        var start = 0
        for (layer in MotionLayer.all) repeat(layer.parts) {
            into.position(start)
            repeat(layer.numbers) { into.put(wholeNumber(file.get().toInt())) }
            start += layer.apart
        }
        GLES20.glGenBuffers(1, numbers, 0)
        GLES20.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, numbers[0])
        GLES20.glBufferData(GLES30.GL_UNIFORM_BUFFER, floats * 4, all, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, 0)
    }

    private fun chooseSize() = keepingTarget {
        for ((width, height) in SIZES) {
            resize(width, height)
            // The first time also finishes the programs, and wakes the GPU up.
            val best = List(4) {
                val start = System.nanoTime()
                search()
                GLES20.glFinish()
                (System.nanoTime() - start) / 1e6f
            }.min()
            if (best <= LONGEST_MS) return@keepingTarget
        }
        throw UpscaleGlException("The AI model is too slow here")
    }

    private fun resize(width: Int, height: Int) {
        freeSized()
        smallWidth = width
        smallHeight = height
        smallBefore = texture(width, height, GLES30.GL_RGBA8, sized)
        smallAfter = texture(width, height, GLES30.GL_RGBA8, sized)
        rounds = MotionLayer.ROUNDS.map { (scale, first, others) ->
            val (w, h) = width / scale to height / scale
            Round(
                scale,
                input = Group(w, h, 1, 1, 4),
                half = Group(w / 2, h / 2, first, 1, 4),
                others = List(2) { Group(w / 4, h / 4, others, 1, 4) },
                wide = Group(w / 2, h / 2, 2, 1, 4),
                unfolded = Group(w, h, 1, 0, 2),
            )
        }
        sums = List(2) { Group(width, height, 1, 0, 2) }
        moved = Group(width, height, 1, 0, 2)
    }

    override val ready: Boolean get() = frames >= 2

    override fun add(texture: Int) = keepingTarget {
        val oldest = before
        before = after
        after = oldest
        val oldestSmall = smallBefore
        smallBefore = smallAfter
        smallAfter = oldestSmall
        aim(after)
        draw(copy, 0, 0, width, height, "FRAME" to texture)
        aim(smallAfter)
        // Without marks for subtitles, which are drawn after all this.
        draw(small, 0, 0, smallWidth, smallHeight, "FRAME" to after.id, "MARKS" to 0)
        frames++
        searched = false
    }

    override fun forget() {
        frames = 0
    }

    override fun drawNewest(target: Int) = keepingTarget {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
        draw(copy, 0, 0, width, height, "FRAME" to after.id)
    }

    override fun drawBetween(target: Int, time: Float) = keepingTarget {
        if (!searched) search()
        searched = true
        moved.aim()
        draw(shift, 0, 0, smallWidth, smallHeight, "MOVES" to sums[0].textures[0].id, "SIDE" to sums[0].textures[1].id, time = time)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
        draw(
            between, 0, 0, width, height, "BEFORE" to before.id, "AFTER" to after.id,
            "MOVES" to moved.textures[0].id, "SIDE" to moved.textures[1].id, "WHOLE" to whole.id, time = time,
        )
    }

    private fun Group.aim() = GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer)

    private fun aim(texture: Texture) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture.id, 0)
    }

    private fun search() {
        val frames = arrayOf("BEFORE" to smallBefore.id, "AFTER" to smallAfter.id)
        rounds.forEachIndexed { at, round ->
            val known = arrayOf("MOVES" to sums[0].textures[0].id, "SIDE" to sums[0].textures[1].id)
            val input = round.input
            input.aim()
            draw(look, 1, 1, input.width, input.height, *frames, *known, scale = round.scale, first = at == 0)
            var same = 0
            for (layer in layers.filter { it.kind.round == at }) {
                val kind = layer.kind
                val from = if (kind.from == 1) input else if (kind.stride == 2 && !kind.doubles) round.half else round.others[same % 2]
                val to = if (kind.doubles) round.wide else if (kind.from == 1) round.half else if (kind.stride == 2) round.others[0] else round.others[++same % 2]
                run(layer, from, to)
            }
            round.unfolded.aim()
            GLES20.glUseProgram(unfold)
            GLES20.glUniform2i(place(unfold, "STEP"), round.wide.stepX, round.wide.stepY)
            draw(unfold, 0, 0, input.width, input.height, *round.wide.inputs())
            sums[1].aim()
            val more = arrayOf("MORE" to round.unfolded.textures[0].id, "MORESIDE" to round.unfolded.textures[1].id)
            draw(add, 0, 0, smallWidth, smallHeight, *known, *more, scale = round.scale, first = at == 0)
            sums = sums.reversed()
        }
        aim(whole)
        draw(fit, 0, 0, 1, 1, *frames, "MOVES" to sums[0].textures[0].id, "MARKS" to 0)
    }

    private fun run(layer: Layer, from: Group, to: Group) {
        val program = layer.program
        to.aim()
        GLES20.glUseProgram(program)
        bind(program, from.inputs())
        GLES20.glUniform2i(place(program, "STEP"), from.stepX, from.stepY)
        repeat(layer.kind.to) { tile ->
            val left = tile % 4 * to.stepX + 1
            val top = tile / 4 * to.stepY + 1
            GLES20.glViewport(left, top, to.width, to.height)
            GLES20.glUniform2i(place(program, "FROM"), left, top)
            GLES20.glUniform1i(place(program, "TILE"), tile)
            repeat(4) { part ->
                val start = layer.start + (tile * 4 + part) * layer.kind.apart
                GLES30.glBindBufferRange(GLES30.GL_UNIFORM_BUFFER, part, numbers[0], start * 4, layer.kind.numbers * 4)
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        }
    }

    private fun draw(
        program: Int, left: Int, top: Int, width: Int, height: Int, vararg inputs: Pair<String, Int>,
        time: Float = 0f, scale: Int = 1, first: Boolean = false,
    ) {
        GLES20.glViewport(left, top, width, height)
        GLES20.glUseProgram(program)
        bind(program, inputs)
        GLES20.glUniform2f(place(program, "SMALL"), smallWidth.toFloat(), smallHeight.toFloat())
        GLES20.glUniform1f(place(program, "TIME"), time)
        GLES20.glUniform1f(place(program, "SCALE"), scale.toFloat())
        GLES20.glUniform1f(place(program, "FIRST"), if (first) 1f else 0f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
    }

    private fun bind(program: Int, inputs: Array<out Pair<String, Int>>) = inputs.forEachIndexed { unit, (name, id) ->
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glUniform1i(place(program, name), unit)
    }

    /** -1, which GL passes over, for what a program doesn't have. */
    private fun place(program: Int, name: String): Int = places.getOrPut(program to name) { GLES20.glGetUniformLocation(program, name) }

    private inline fun keepingTarget(block: () -> Unit) {
        val target = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, target, 0)
        val blend = GLES20.glIsEnabled(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_BLEND)
        try {
            block()
        } finally {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target[0])
            if (blend) GLES20.glEnable(GLES20.GL_BLEND)
        }
        checkGl("motion model")
    }

    private fun texture(width: Int, height: Int, format: Int, list: MutableList<Int>): Texture {
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        list += id[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, 1, format, width, height)
        for (filter in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, filter, GLES20.GL_LINEAR)
        }
        for (wrap in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, wrap, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return Texture(id[0], width, height)
    }

    private fun freeSized() {
        GLES20.glDeleteTextures(sized.size, sized.toIntArray(), 0)
        GLES20.glDeleteFramebuffers(framebuffers.size, framebuffers.toIntArray(), 0)
        sized.clear()
        framebuffers.clear()
    }

    override fun release() {
        freeSized()
        programs.forEach(GLES20::glDeleteProgram)
        GLES20.glDeleteTextures(made.size, made.toIntArray(), 0)
        GLES20.glDeleteFramebuffers(1, framebuffer, 0)
        GLES20.glDeleteBuffers(1, numbers, 0)
    }

    private companion object {
        /** What the model may look at, best first. It needs whole sixteenths. */
        val SIZES = listOf(448 to 256, 320 to 192, 256 to 128)

        /** What it may take for two frames, of the forty between them in a film. */
        const val LONGEST_MS = 10f
        const val LARGEST_BLOCK = 60_000

        /** These get by with less exact numbers, which GPUs work out twice as fast. */
        val COARSE = setOf("Layer", "Wider", "Unfold")
        const val COPY = "#version 300 es\nprecision highp float;\nin vec2 vPos;\nout vec4 color;\nuniform sampler2D FRAME;\n" +
            "void main() { color = vec4(textureLod(FRAME, vPos, 0.0).rgb, 1.0); }\n"
    }
}

/** One layer of the model. Every tile holds sixteen channels: four in each of four textures. */
internal data class MotionLayer(val round: Int, val from: Int, val to: Int, val stride: Int, val doubles: Boolean = false) {
    /** What four channels are worked out with: a number for each that goes in and each spot around, and what is added. */
    val numbers: Int get() = from * 4 * (if (doubles) 16 else 9) * 16 + 4

    /** Parts of a buffer have to begin 256 bytes apart on some GPUs. */
    val apart: Int get() = (numbers + 63) / 64 * 64
    val parts: Int get() = to * 4

    companion object {
        /** The part of the small size each round works on, and the tiles of its first layer and of all others. */
        val ROUNDS = listOf(Triple(4, 6, 12), Triple(2, 4, 8), Triple(1, 3, 6))
        val all: List<MotionLayer> = ROUNDS.flatMapIndexed { round, (_, first, others) ->
            listOf(MotionLayer(round, 1, first, 2), MotionLayer(round, first, others, 2)) +
                List(8) { MotionLayer(round, others, others, 1) } + MotionLayer(round, others, 2, 2, doubles = true)
        }
        val fileNumbers: Int = all.sumOf { it.numbers * it.parts }
    }
}

/** A number that is kept in sixteen bits. */
internal fun wholeNumber(half: Int): Float {
    val sign = if (half and 0x8000 != 0) -1f else 1f
    val power = half shr 10 and 31
    val rest = (half and 1023) / 1024f
    return sign * if (power == 0) rest / 16384f else (1 + rest) * Math.scalb(1f, power - 15)
}
