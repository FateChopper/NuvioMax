package com.nuvio.app.features.player.upscale

import java.io.File
import com.nuvio.app.features.player.models.AppModels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpscaleStepsTest {
    private val frame = TextureSize(1280, 720)

    private fun steps(model: UpscaleModel) =
        buildUpscaleSteps(parseShaderHooks(File(AppModels.folder, model.fileName).readText()), frame)

    @Test
    fun `every shipped model doubles the frame and ends on the player's own target`() {
        AppModels.upscaling.all.forEach { model ->
            val plan = steps(model)
            assertEquals(TextureSize(2560, 1440), plan.outputSize, model.label)
            assertEquals(UpscaleStep.OUTPUT_SLOT, plan.steps.last().slot, model.label)
            assertEquals(1, plan.steps.count { it.slot == UpscaleStep.OUTPUT_SLOT }, model.label)
        }
    }

    @Test
    fun `no step reads the texture it writes, or one that was never written`() {
        AppModels.upscaling.all.forEach { model ->
            val written = mutableSetOf(UpscaleStep.FRAME_SLOT)
            steps(model).steps.forEach { step ->
                assertFalse(step.slot in step.inputs.values, model.label)
                assertTrue(written.containsAll(step.inputs.values), model.label)
                written += step.slot
            }
        }
    }

    @Test
    fun `the memory each model is budgeted for covers its textures and the output`() {
        val used = AppModels.upscaling.all.associate { model ->
            val plan = steps(model)
            val halfFloats = plan.slotSizes.sumOf { it.width * it.height * 8 }
            val output = plan.outputSize.width * plan.outputSize.height * 4
            model.id to (halfFloats + output) / (frame.width * frame.height)
        }
        assertEquals(used, AppModels.upscaling.all.associate { it.id to it.bytesPerPixel })
    }

    private fun hooks(file: String) = parseShaderHooks(File(AppModels.folder, file).readText())

    /** Every chain of the highest quality, with FSR for a screen of three times the frame's size. */
    private val maximum = (AppModels.upscaling.maximumFilm + AppModels.upscaling.maximumAnime + listOf(emptyList())).associateWith { models ->
        val fsr = FsrSteps(TextureSize(3840, 2160), hooks("fsr-upscale.glsl").single(), hooks("fsr-sharpen.glsl").single())
        buildUpscaleSteps(models.map { hooks(it.fileName) }, frame, fsr)
    }

    @Test
    fun `the maximum fills the screen, or stays at what two models made`() {
        maximum.forEach { (models, plan) ->
            val size = if (models.size == 2) TextureSize(5120, 2880) else TextureSize(3840, 2160)
            assertEquals(size, plan.outputSize, "$models")
            assertEquals(1, plan.steps.count { it.slot == UpscaleStep.OUTPUT_SLOT })
            assertTrue(plan.steps.none { it.slot in it.inputs.values })
            assertTrue("SHARPNESS" in plan.steps.last().source)
        }
    }

    @Test
    fun `FSR's textures fit what is counted for them`() {
        val plan = maximum.getValue(emptyList())
        val made = plan.outputSize.width * plan.outputSize.height
        assertTrue(plan.slotSizes.sumOf { it.width * it.height * 8 } + made * 4 <= made * 16)
    }

    @Test
    fun `an HDR film goes in as light, through the models as PQ, and out as light`() {
        val fsr = FsrSteps(TextureSize(3840, 2160), hooks("fsr-upscale.glsl").single(), hooks("fsr-sharpen.glsl").single())
        val plans = AppModels.upscaling.all.map { buildUpscaleSteps(hooks(it.fileName), frame, hdr = true) } +
            AppModels.upscaling.maximumFilm.map { models -> buildUpscaleSteps(models.map { hooks(it.fileName) }, frame, fsr, hdr = true) }
        plans.forEach { plan ->
            assertTrue("= vec4(signal(" in plan.steps.first().source)
            assertTrue("= vec4(shown(" in plan.steps.last().source)
            assertTrue(plan.steps.drop(1).none { "= vec4(signal(" in it.source })
            // Only the first and the last see the light.
            assertTrue(plan.steps.drop(1).dropLast(1).none { UpscaleStep.FRAME_SLOT in it.inputs.values })
            assertTrue(plan.steps.dropLast(1).none { "= vec4(shown(" in it.source })
        }
    }

    @Test
    fun `sharpness is written into the shader`() {
        val shader = File(AppModels.folder, "fsr-sharpen.glsl").readText()
        assertTrue("#define SHARPNESS 0.40\n" in sharpened(shader, 40))
        assertTrue("#define SHARPNESS 1.00\n" in sharpened(shader, 100))
    }

    @Test
    fun `no model needs compute shaders, which mpv cannot run on macOS or OpenGL ES`() {
        AppModels.upscaling.all.forEach { model ->
            assertFalse("//!COMPUTE" in File(AppModels.folder, model.fileName).readText(), model.label)
        }
    }

    @Test
    fun `sizes in reverse Polish notation follow earlier textures`() {
        val hooks = parseShaderHooks(
            """
            // A license comment.
            //!DESC first
            //!HOOK LUMA
            //!BIND LUMA
            //!SAVE wide
            //!WIDTH LUMA.w 3 *
            vec4 hook() { return LUMA_tex(LUMA_pos); }
            //!DESC second
            //!HOOK LUMA
            //!BIND wide
            //!WIDTH wide.w 3 / 2 *
            //!HEIGHT LUMA.h 2.0 *
            vec4 hook() { return wide_tex(wide_pos); }
            """.trimIndent(),
        )
        assertEquals(listOf("wide", null), hooks.map { it.save })
        val sizes = mapOf("LUMA" to TextureSize(100, 50), "wide" to TextureSize(300, 50))
        assertEquals(TextureSize(300, 50), hooks[0].outputSize(sizes))
        assertEquals(TextureSize(200, 100), hooks[1].outputSize(sizes))
    }
}
