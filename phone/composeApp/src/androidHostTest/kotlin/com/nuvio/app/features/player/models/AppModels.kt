package com.nuvio.app.features.player.models

import com.nuvio.app.features.player.upscale.UpscaleModel
import com.nuvio.app.features.player.upscale.UpscaleModels
import java.io.File

/** What the app comes with. */
internal object AppModels {
    val folder = File("src/androidMain/assets/upscale")
    val catalogueText = File(folder, "catalogue.json").readText()
    val catalogue = ModelCatalogue.parse(catalogueText)
    val upscaling: UpscaleModels = catalogue.upscaling(folder = null)

    fun named(id: String): UpscaleModel = upscaling.all.first { it.id == id }
}
