package com.nuvio.app.features.player.upscale

import android.content.Context
import com.nuvio.app.features.player.models.modelBytes
import com.nuvio.app.features.player.models.modelText
import java.io.File
import java.io.IOException

private const val MODEL_FOLDER = "upscale"

@Throws(IOException::class)
internal fun UpscaleModel.steps(context: Context, frameSize: TextureSize): UpscaleSteps =
    buildUpscaleSteps(parseShaderHooks(modelText(context, fileName, folder)), frameSize)

/** The model as a file, for libmpv, which only loads shaders by path. */
@Throws(IOException::class)
internal fun UpscaleModel.file(context: Context): File {
    if (folder != null) return File(folder, fileName)
    val file = File(context.filesDir, "$MODEL_FOLDER/$fileName")
    val bytes = modelBytes(context, fileName, folder = null)
    // Rewritten when an app update changes the model.
    if (!file.isFile || !file.readBytes().contentEquals(bytes)) {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }
    return file
}
