package com.nuvio.app.features.player.models

import java.io.IOException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.nuvio.app.features.player.upscale.UpscaleModel
import com.nuvio.app.features.player.upscale.UpscaleModels
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Everything about one set of models: those that upscale, best first for film and for anime, and the shaders that fill in
 * pictures. The app comes with one in its assets, and `tools/publish_models.py` makes newer ones.
 */
@Serializable
internal data class ModelCatalogue(
    /** Raised when a set needs something that older apps can't do. */
    val format: Int,
    /** Counts up with every set. */
    val number: Int,
    val models: List<Model>,
    val film: List<String>,
    val anime: List<String>,
    /** For the highest quality. Older sets lack it. */
    val maximum: Maximum? = null,
    /** What the viewer can choose, the strongest first. Older sets lack it. */
    val choices: List<String> = emptyList(),
    val motion: String,
    val files: Map<String, FileFacts>,
) {
    @Serializable
    data class Model(
        val id: String,
        val label: String,
        val file: String,
        /** Bytes of GPU memory per video pixel. */
        val memory: Int,
        val sharpens: Boolean = false,
    )

    /** Best first. Each is one model, or several that run after each other, every one doubling the picture again. */
    @Serializable
    data class Maximum(val film: List<List<String>>, val anime: List<List<String>>)

    @Serializable
    data class FileFacts(val size: Int, val sha256: String)

    /** The files the phone needs. Others in the list are for other devices. */
    val needed: Set<String> get() = models.mapTo(linkedSetOf(motion)) { it.file }

    fun upscaling(folder: String?): UpscaleModels {
        val byId = models.associate {
            it.id to UpscaleModel(it.id, it.label, it.file, it.memory, files.getValue(it.file).sha256, folder, it.sharpens)
        }
        val single = UpscaleModels(film.map(byId::getValue), anime.map(byId::getValue), choices = choices.map(byId::getValue))
        fun chains(lists: List<List<String>>) = lists.map { it.map(byId::getValue) }
        return maximum?.let { single.copy(maximumFilm = chains(it.film), maximumAnime = chains(it.anime)) } ?: single
    }

    /** Throws [IOException] when [bytes] aren't the listed file. */
    fun check(file: String, bytes: ByteArray) {
        val facts = files.getValue(file)
        val sum = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (bytes.size != facts.size || sum != facts.sha256) throw IOException("$file isn't the listed file")
    }

    private fun validated(): ModelCatalogue {
        require(format == FORMAT) { "Made for another version of the app" }
        require(number > 0 && film.isNotEmpty() && anime.isNotEmpty()) { "Incomplete" }
        val ids = models.map { it.id }
        require(ids.distinct() == ids && ids.containsAll(film + anime + choices)) { "Names an unknown model" }
        val chains = maximum?.let { it.film + it.anime }.orEmpty()
        require(ids.containsAll(chains.flatten()) && chains.all { it.size in 1..2 }) { "Runs an unknown model" }
        require(models.all { it.memory in 1..1024 }) { "Unlikely memory use" }
        require(needed.all { it.matches(FileName) && files[it]?.size in 1..LARGEST_FILE }) { "Names an unlikely file" }
        return this
    }

    companion object {
        const val FORMAT = 1
        const val LARGEST_FILE = 4 shl 20
        private val FileName = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,80}\\.glsl")
        private val json = Json { ignoreUnknownKeys = true }

        /** Throws [IllegalArgumentException] for a text this app can't use. */
        fun parse(text: String): ModelCatalogue = json.decodeFromString<ModelCatalogue>(text).validated()
    }
}

/** A catalogue as text, and the project's signature of exactly that text. */
@Serializable
internal data class SignedCatalogue(val catalogue: String, val signature: String) {
    /** Null when it isn't ours or this app can't use it. */
    @OptIn(ExperimentalEncodingApi::class)
    fun open(key: PublicKey = ModelsKey): ModelCatalogue? = runCatching {
        val genuine = Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(catalogue.encodeToByteArray())
            verify(Base64.decode(signature))
        }
        if (genuine) ModelCatalogue.parse(catalogue) else null
    }.getOrNull()
}

/** What the website offers: normally one set, or one for each format while older apps are still about. */
@Serializable
internal data class ModelFeed(val sets: List<SignedCatalogue>) {
    fun newest(key: PublicKey = ModelsKey): Pair<SignedCatalogue, ModelCatalogue>? =
        sets.mapNotNull { signed -> signed.open(key)?.let { signed to it } }.maxByOrNull { it.second.number }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): ModelFeed = json.decodeFromString(text)
    }
}

/** The private half is kept with the project's signing keys. */
@OptIn(ExperimentalEncodingApi::class)
internal val ModelsKey: PublicKey by lazy {
    KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(MODELS_KEY)))
}

private const val MODELS_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEfE2OS/N6KgB+97Pd12nWP5da8v6WnPIo2X3hsgOP7+WTcZPiISMMpw2drjwYobsWlhyRR5CmrqoQXt2XuMqMhg=="
