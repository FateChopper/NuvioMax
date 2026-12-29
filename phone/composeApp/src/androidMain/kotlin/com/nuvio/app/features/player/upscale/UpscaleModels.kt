package com.nuvio.app.features.player.upscale

import android.content.Context
import com.nuvio.app.features.player.models.modelBytes
import com.nuvio.app.features.player.models.modelText
import java.io.File
import java.io.IOException

private const val MODEL_FOLDER = "upscale"

/** The plan as GLSL ES steps for frames of [frameSize]. */
@Throws(IOException::class)
internal fun UpscalePlan.steps(context: Context, frameSize: TextureSize, hdr: Boolean = false): UpscaleSteps {
    fun hooks(file: String, folder: String? = null, change: (String) -> String = { it }) =
        parseShaderHooks(change(modelText(context, file, folder)))
    val fsr = fsr?.let { fsr ->
        FsrSteps(
            target = TextureSize(fsr.width, fsr.height),
            upscale = hooks("fsr-upscale.glsl").single(),
            sharpen = if (fsr.sharpen > 0) hooks("fsr-sharpen.glsl") { sharpened(it, fsr.sharpen) }.single() else null,
        )
    }
    return buildUpscaleSteps(models.map { hooks(it.fileName, it.folder) }, frameSize, fsr, hdr)
}

/** FSR's sharpening with [percent] of its strength. */
internal fun sharpened(shader: String, percent: Int): String =
    shader.replace("#define SHARPNESS 1.0", "#define SHARPNESS ${percent / 100}.${(percent % 100).toString().padStart(2, '0')}")

/** The plan as files in the order they run, for libmpv, which only loads shaders by path. */
@Throws(IOException::class)
internal fun UpscalePlan.files(context: Context): List<File> {
    val models = models.mapIndexed { index, model ->
        when {
            forced && index == 0 -> unpacked(context, model.fileName, "always-${model.fileName}", model.folder, ::atAnySize)
            model.folder != null -> File(model.folder, model.fileName)
            else -> unpacked(context, model.fileName)
        }
    }
    val fsr = fsr ?: return models
    val sharpen = unpacked(context, "fsr-sharpen.glsl", "fsr-sharpen-${fsr.sharpen}.glsl", change = { sharpened(it, fsr.sharpen) })
    return listOf(unpacked(context, "colour.glsl")) + models + unpacked(context, "fsr-upscale.glsl") + sharpen
}

/** The shader without its own limit, which leaves out videos that it would make larger than the screen. */
internal fun atAnySize(shader: String): String = shader.lineSequence().filterNot { it.startsWith("//!WHEN") }.joinToString("\n")

private fun unpacked(context: Context, file: String, name: String = file, folder: String? = null, change: ((String) -> String)? = null): File {
    val unpacked = File(context.filesDir, "$MODEL_FOLDER/$name")
    val bytes = if (change != null) change(modelText(context, file, folder)).encodeToByteArray() else modelBytes(context, file, folder)
    // Rewritten when an app update changes the model.
    if (!unpacked.isFile || !unpacked.readBytes().contentEquals(bytes)) {
        unpacked.parentFile?.mkdirs()
        unpacked.writeBytes(bytes)
    }
    return unpacked
}
