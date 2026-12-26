package com.nuvio.app.features.player.models

import android.content.Context
import android.util.Log
import androidx.annotation.WorkerThread
import java.io.File
import java.io.IOException
import java.security.PublicKey
import com.nuvio.app.features.player.upscale.UpscaleModels

private const val TAG = "ModelStore"
private const val ASSETS = "upscale"

/** Models that work together. [folder] is null for those that came with the app. */
internal class ModelSet(val catalogue: ModelCatalogue, val folder: File?) {
    val upscaling: UpscaleModels = catalogue.upscaling(folder?.path)

    @Throws(IOException::class)
    fun motion(context: Context): String = modelText(context, catalogue.motion, folder?.path)
}

/** The bytes of a model's file: from [folder], or from the app itself. */
@Throws(IOException::class)
internal fun modelBytes(context: Context, file: String, folder: String?): ByteArray =
    if (folder != null) File(folder, file).readBytes() else context.assets.open("$ASSETS/$file").use { it.readBytes() }

@Throws(IOException::class)
internal fun modelText(context: Context, file: String, folder: String?): String = modelBytes(context, file, folder).decodeToString()

/**
 * The newest models on this device. Downloaded ones have a folder each, named by number, and are checked again when the app
 * first needs them. Whatever is wrong with them, the ones that came with the app are left.
 */
@WorkerThread
internal object ModelStore {
    private const val SIGNATURE = "catalogue.sig"
    private const val CATALOGUE = "catalogue.json"
    private const val KEY_REJECTED = "rejected"
    private var current: ModelSet? = null

    @Synchronized
    fun current(context: Context, key: PublicKey = ModelsKey): ModelSet =
        current ?: (newestDownloaded(context, key) ?: builtIn(context)).also { current = it }

    fun builtIn(context: Context): ModelSet = ModelSet(ModelCatalogue.parse(modelText(context, CATALOGUE, folder = null)), folder = null)

    /** This device can't run any of [set], so it goes back to the app's own and doesn't load that number again. */
    @Synchronized
    fun reject(context: Context, set: ModelSet): ModelSet {
        Log.w(TAG, "Set ${set.catalogue.number} doesn't work here")
        preferences(context).edit().putInt(KEY_REJECTED, set.catalogue.number).apply()
        return builtIn(context).also { current = it }
    }

    fun wants(context: Context, number: Int): Boolean =
        number > current(context).catalogue.number && number > preferences(context).getInt(KEY_REJECTED, 0)

    /** Keeps [files] and uses them from the next video on. */
    @Synchronized
    @Throws(IOException::class)
    fun add(context: Context, signed: SignedCatalogue, catalogue: ModelCatalogue, files: Map<String, ByteArray>) {
        val folder = File(root(context), catalogue.number.toString())
        val unfinished = File(root(context), "${catalogue.number}.new")
        unfinished.deleteRecursively()
        folder.deleteRecursively()
        if (!unfinished.mkdirs()) throw IOException("No room for the models")
        files.forEach { (name, bytes) -> File(unfinished, name).writeBytes(bytes) }
        File(unfinished, CATALOGUE).writeText(signed.catalogue)
        File(unfinished, SIGNATURE).writeText(signed.signature)
        if (!unfinished.renameTo(folder)) throw IOException("The models can't be put in place")
        current = ModelSet(catalogue, folder)
    }

    private fun newestDownloaded(context: Context, key: PublicKey): ModelSet? {
        val folders = root(context).listFiles().orEmpty()
        val oldest = builtIn(context).catalogue.number
        val rejected = preferences(context).getInt(KEY_REJECTED, 0)
        val newest = folders.mapNotNull { folder -> open(folder, key)?.let { ModelSet(it, folder) } }
            .filter { it.catalogue.number > oldest && it.catalogue.number != rejected }
            .maxByOrNull { it.catalogue.number }
        // Nothing plays yet, so nothing still reads the others.
        folders.filter { it != newest?.folder }.forEach { it.deleteRecursively() }
        return newest
    }

    private fun open(folder: File, key: PublicKey): ModelCatalogue? = try {
        SignedCatalogue(File(folder, CATALOGUE).readText(), File(folder, SIGNATURE).readText()).open(key)?.also { catalogue ->
            catalogue.needed.forEach { catalogue.check(it, File(folder, it).readBytes()) }
        }
    } catch (error: IOException) {
        Log.w(TAG, "Models in ${folder.name} are damaged", error)
        null
    }

    private fun root(context: Context) = File(context.filesDir, "models")

    /** Forgets what is loaded, as a new start of the app does. */
    @Synchronized
    internal fun restart() {
        current = null
    }
}

internal fun preferences(context: Context) = context.getSharedPreferences("player_models", Context.MODE_PRIVATE)
