package com.nuvio.app.features.player.upscale

import android.content.Context
import com.nuvio.app.features.player.models.modelBytes
import com.nuvio.app.features.player.models.modelText
import java.io.File
import java.io.IOException

private const val MODEL_FOLDER = "upscale"

/** The plan as GLSL ES steps for frames of [frameSize]. */
@Throws(IOException::class)
internal fun UpscalePlan.steps(context: Context, frameSize: TextureSize): UpscaleSteps {
    fun hooks(file: String, folder: String? = null, change: (String) -> String = { it }) =
        parseShaderHooks(change(modelText(context, file, folder)))
    return buildUpscaleSteps(models.map { hooks(it.fileName, it.folder) }, frameSize, fsr?.let { fsr ->
        FsrSteps(
            target = TextureSize(fsr.width, fsr.height),
            upscale = hooks("fsr-upscale.glsl").single(),
            sharpen = if (fsr.sharpen > 0) hooks("fsr-sharpen.glsl") { sharpened(it, fsr.sharpen) }.single() else null,
        )
    })
}

/** FSR's sharpening with [percent] of its strength. */
internal fun sharpened(shader: String, percent: Int): String =
    shader.replace("#define SHARPNESS 1.0", "#define SHARPNESS ${percent / 100}.${(percent % 100).toString().padStart(2, '0')}")

/** The plan as files in the order they run, for libmpv, which only loads shaders by path. */
@Throws(IOException::class)
internal fun UpscalePlan.files(context: Context): List<File> {
    val models = models.map { if (it.folder != null) File(it.folder, it.fileName) else unpacked(context, it.fileName) }
    val fsr = fsr ?: return models
    val sharpen = unpacked(context, "fsr-sharpen.glsl", "fsr-sharpen-${fsr.sharpen}.glsl") { sharpened(it, fsr.sharpen) }
    return listOf(unpacked(context, "colour.glsl")) + models + unpacked(context, "fsr-upscale.glsl") + sharpen
}

private fun unpacked(context: Context, asset: String, name: String = asset, change: ((String) -> String)? = null): File {
    val file = File(context.filesDir, "$MODEL_FOLDER/$name")
    val bytes = if (change != null) change(modelText(context, asset, folder = null)).encodeToByteArray() else modelBytes(context, asset, folder = null)
    // Rewritten when an app update changes the model.
    if (!file.isFile || !file.readBytes().contentEquals(bytes)) {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }
    return file
}
