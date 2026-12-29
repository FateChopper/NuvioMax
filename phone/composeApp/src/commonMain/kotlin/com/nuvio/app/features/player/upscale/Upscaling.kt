package com.nuvio.app.features.player.upscale

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt

/** How much of each frame's time the upscaler may use; the rest is battery, heat and headroom. */
enum class UpscaleMode(internal val frameShare: Float) {
    Off(0f),
    Saver(0.15f),
    Auto(0.35f),
    Best(0.6f),
    /** Also a second model, and AMD's FSR for the rest of the way to the screen. */
    Maximum(0.75f),
}

/** A neural network that doubles the picture. */
data class UpscaleModel(
    val id: String,
    val label: String,
    internal val fileName: String,
    /** Its GPU memory per video pixel. */
    internal val bytesPerPixel: Int,
    /** The file's checksum: the same file is equally fast in every set. */
    internal val sum: String,
    /** Where a model from the website is. Null for one that came with the app. */
    internal val folder: String? = null,
    /** Whether its picture is sharp already, so that FSR has less to do. */
    val sharpens: Boolean = false,
)

/** The models to choose from, best first. */
data class UpscaleModels(
    val film: List<UpscaleModel>,
    val anime: List<UpscaleModel>,
    /** For the highest quality: models that run one after the other. */
    val maximumFilm: List<List<UpscaleModel>> = film.map(::listOf),
    val maximumAnime: List<List<UpscaleModel>> = anime.map(::listOf),
    /** What the viewer can choose, the strongest first. Sets for older apps lack it. */
    val choices: List<UpscaleModel> = emptyList(),
) {
    /** Those that the app picks from by itself. */
    val automatic: List<UpscaleModel> get() = (film + anime + maximumFilm.flatten() + maximumAnime.flatten()).distinct()
    val all: List<UpscaleModel> get() = (automatic + choices).distinct()
}

/** AMD's FSR 1 after the models. */
data class UpscaleFsr(
    /** The size to fill, or zero to stay at what the models made. */
    val width: Int,
    val height: Int,
    /** In percent of what FSR can do. */
    val sharpen: Int,
)

/** What runs for each frame: [models] one after the other, each doubling the picture, and then [fsr]. */
data class UpscalePlan(
    val models: List<UpscaleModel>,
    val fsr: UpscaleFsr? = null,
    /** The viewer chose the first model, so it runs at any size and speed. */
    val forced: Boolean = false,
) {
    /** For people, such as "FSRCNNX 16 + FSR". */
    val label: String get() = (models.map { it.label } + listOfNotNull(fsr?.let { "FSR" })).joinToString(" + ")
}

/** What this device can do, measured once by running every model on its GPU. */
data class UpscaleDevice(
    /** Milliseconds per million video pixels. A model this GPU cannot run is missing. */
    val speeds: Map<UpscaleModel, Float>,
    val memoryBytes: Long,
    val models: UpscaleModels,
    /** Milliseconds that FSR takes per million pixels it makes. Null where it doesn't run. */
    val fsr: Float? = null,
)

data class UpscaleVideo(
    val width: Int,
    val height: Int,
    /** Zero when unknown. */
    val frameRate: Float,
    val hdr: Boolean,
    /** Smooth motion makes some of its pictures, on the same GPU. */
    val filledIn: Boolean = false,
    /** Whether the GPU can work on it without taking the HDR away. */
    val keepsHdr: Boolean = false,
)

sealed interface UpscaleChoice {
    data class Use(val plan: UpscalePlan) : UpscaleChoice
    /** The video already fills the screen at close to its own size, so there is nothing to add. */
    data object SharpEnough : UpscaleChoice
    /** A kind of HDR that this GPU can't read or show. */
    data object Hdr : UpscaleChoice
    data object TooSlow : UpscaleChoice
    /** The device is hot or saving battery. */
    data object Resting : UpscaleChoice
}

/** Everything that decides the model for one title, apart from the video's own format. */
data class UpscaleRequest(
    val mode: UpscaleMode,
    val anime: Boolean,
    val outputWidth: Int,
    val outputHeight: Int,
    val device: UpscaleDevice,
    /** What dropped frames during this title. */
    val tooSlow: Set<UpscalePlan> = emptySet(),
    /** The id of the model that the viewer chose. Empty for the best one that keeps up. */
    val always: String = "",
    /** Smooth motion works on the same GPU. */
    val sharesGpu: Boolean = false,
    /** Whether the film is HDR, which it stays. The player needs another decoder for some. */
    val hdr: Boolean = false,
) {
    fun choose(video: UpscaleVideo): UpscaleChoice {
        if (video.hdr && !video.keepsHdr) return UpscaleChoice.Hdr
        if (video.width <= 0 || video.height <= 0) return UpscaleChoice.SharpEnough
        val scale = minOf(outputWidth.toFloat() / video.width, outputHeight.toFloat() / video.height)
        val chosen = device.models.choices.firstOrNull { it.id == always }
            // One that this GPU can't run, or that would take the memory of everything else, is as good as none.
            ?.takeIf { it in device.speeds && memory(UpscalePlan(listOf(it)), video) / FORCED_MEMORY <= device.memoryBytes }
        if (scale <= (if (mode == UpscaleMode.Maximum || chosen != null) SAME_SIZE else MIN_SCALE)) return UpscaleChoice.SharpEnough
        val frameMs = 1000f / (video.frameRate.takeIf { it > 0f } ?: DEFAULT_FRAME_RATE)
        val share = if (sharesGpu) minOf(mode.frameShare, BESIDE_MOTION) else mode.frameShare
        val slowMs = tooSlow.mapNotNull { milliseconds(it, video) }.minOrNull() ?: Float.MAX_VALUE
        val plans = if (chosen != null) forced(chosen, video, scale) else plans(video, scale)
        val plan = plans.firstOrNull { plan ->
            val ms = milliseconds(plan, video)
            // Something only a little lighter would drop frames as well.
            ms != null && ms <= frameMs * share && ms < slowMs * LIGHTER && memory(plan, video) <= device.memoryBytes
        }
        // The viewer's own choice stays, however long it takes.
        return (plan ?: plans.lastOrNull { it.forced })?.let(UpscaleChoice::Use) ?: UpscaleChoice.TooSlow
    }

    private fun fsr(models: List<UpscaleModel>, video: UpscaleVideo, scale: Float): UpscaleFsr {
        // The brightest edges of HDR would get rims.
        val sharp = anime || video.hdr || models.any { it.sharpens }
        return UpscaleFsr((video.width * scale).roundToInt(), (video.height * scale).roundToInt(), if (sharp) ALREADY_SHARP else 100)
    }

    /** The model that the viewer chose, with a second one where there is something left to do and time for it. */
    private fun forced(model: UpscaleModel, video: UpscaleVideo, scale: Float): List<UpscalePlan> {
        if (mode != UpscaleMode.Maximum) return listOf(UpscalePlan(listOf(model), forced = true))
        val seconds = (if (anime) device.models.maximumAnime else device.models.maximumFilm).mapNotNull { it.getOrNull(1) }.distinct()
        val chains = seconds.filter { scale / 2 > MIN_SCALE }.map { listOf(model, it) } + listOf(listOf(model))
        return chains.map { UpscalePlan(it, fsr(it, video, scale).takeIf { device.fsr != null }, forced = true) }
    }

    /** What makes sense for this video, best first. */
    private fun plans(video: UpscaleVideo, scale: Float): List<UpscalePlan> {
        if (mode != UpscaleMode.Maximum) return (if (anime) device.models.anime else device.models.film).map { UpscalePlan(listOf(it)) }
        // The last model has to have something left to do.
        val chains = (if (anime) device.models.maximumAnime else device.models.maximumFilm)
            .filter { scale / (1 shl (it.size - 1)) > MIN_SCALE }
        return (chains + listOf(emptyList())).map { UpscalePlan(it, fsr(it, video, scale)) } + chains.map { UpscalePlan(it) }
    }

    /** Null when this GPU can't run a part of it. */
    private fun milliseconds(plan: UpscalePlan, video: UpscaleVideo): Float? {
        var pixels = video.width.toLong() * video.height / 1_000_000f
        var ms = 0f
        plan.models.forEach { model ->
            ms += pixels * (device.speeds[model] ?: return null)
            pixels *= 4
        }
        val fsr = plan.fsr ?: return ms
        val made = maxOf(pixels, fsr.width.toLong() * fsr.height / 1_000_000f)
        return ms + made * (device.fsr ?: return null)
    }

    private fun memory(plan: UpscalePlan, video: UpscaleVideo): Long {
        var pixels = video.width.toLong() * video.height
        var most = 0L
        plan.models.forEach { model ->
            most = maxOf(most, model.bytesPerPixel * pixels)
            pixels *= 4
        }
        val fsr = plan.fsr ?: return most
        return most + maxOf(pixels, fsr.width.toLong() * fsr.height) * FSR_BYTES
    }

    private companion object {
        /** The models double the picture, which only shows when it is stretched by more than this. */
        const val MIN_SCALE = 1.3f
        /** Below this, the picture isn't really stretched. */
        const val SAME_SIZE = 1.01f
        const val DEFAULT_FRAME_RATE = 30f
        const val LIGHTER = 0.75f
        /** Of a frame's time, beside smooth motion, which may take half. */
        const val BESIDE_MOTION = 0.4f
        /** For models that sharpen by themselves, as those for anime do. */
        const val ALREADY_SHARP = 40
        /** How much more memory a model gets that the viewer chose. */
        const val FORCED_MEMORY = 2
        /** Its textures, for each pixel it makes. */
        const val FSR_BYTES = 16L
    }
}

/**
 * Notices when a model cannot keep up: two bad spells of dropped frames, not the odd hiccup that
 * starting, seeking or a slow connection causes.
 */
internal class DroppedFrameWatch {
    private var spellStartMs = Long.MIN_VALUE
    private var droppedInSpell = 0
    private var badSpells = 0

    /** Returns true when the current model should be replaced by a lighter one. */
    fun onDropped(count: Int, nowMs: Long): Boolean {
        if (spellStartMs == Long.MIN_VALUE || nowMs - spellStartMs > SPELL_MS) {
            spellStartMs = nowMs
            droppedInSpell = 0
        }
        val wasBad = droppedInSpell >= BAD_SPELL_FRAMES
        droppedInSpell += count
        if (!wasBad && droppedInSpell >= BAD_SPELL_FRAMES) badSpells++
        if (badSpells < BAD_SPELLS) return false
        reset()
        return true
    }

    fun reset() {
        spellStartMs = Long.MIN_VALUE
        droppedInSpell = 0
        badSpells = 0
    }

    private companion object {
        const val SPELL_MS = 5_000L
        const val BAD_SPELL_FRAMES = 12
        const val BAD_SPELLS = 2
    }
}

/** What came of smooth motion for a video. */
sealed interface MotionState {
    /** So many pictures a second, which the AI model works out, or else the app's own search. */
    data class Filled(val rate: Int, val byAi: Boolean) : MotionState

    /** The film has as many pictures as the screen shows. */
    data object Enough : MotionState
    data object Hdr : MotionState
    data object TooLarge : MotionState
    data object TooSlow : MotionState
    data object Resting : MotionState
}

/** Set by the player screen; surfaces without it, such as trailers, are never upscaled. */
internal data class UpscaleContent(val anime: Boolean)

internal val LocalUpscaleContent = compositionLocalOf<UpscaleContent?> { null }

/** The setting belongs to the device, like its speed, not to the signed-in profile. */
internal object UpscaleSettings {
    var available by mutableStateOf(false)
        private set
    private var stored = lazyOf(mutableStateOf(UpscaleMode.Off))
    val mode: UpscaleMode get() = stored.value.value
    private var save: (String) -> Unit = {}
    private var storedModel = lazyOf(mutableStateOf(""))
    private var saveModel: (String) -> Unit = {}

    /** The id of the model that is always used. Empty for the best one that keeps up. */
    val model: String get() = storedModel.value.value

    /** What [model] can be, the strongest first. */
    var models: Lazy<List<UpscaleModel>> = lazyOf(emptyList())
        private set
    private var onTurnedOn: () -> Unit = {}
    private var storedMotion = lazyOf(mutableStateOf(0))
    private var saveMotion: (Int) -> Unit = {}

    /** How many pictures a second a film gets, with those filled in between its frames. 0 leaves it as it is. */
    val motionRate: Int get() = storedMotion.value.value

    private var storedMotionAi = lazyOf(mutableStateOf(false))
    private var saveMotionAi: (Boolean) -> Unit = {}

    /** Whether an AI model, which is loaded for this, works those pictures out. */
    val motionAi: Boolean get() = storedMotionAi.value.value

    /** How much of that model is here while it is on its way. */
    var motionAiPercent by mutableStateOf<Int?>(null)
        private set
    var motionAiFailed by mutableStateOf(false)
        private set

    /** [savedMode] is read when something first asks for the mode, not at the app's start. */
    fun attach(
        savedMode: () -> String?,
        savedMotion: () -> Int = { 0 },
        saveMotion: (Int) -> Unit = {},
        savedMotionAi: () -> Boolean = { false },
        saveMotionAi: (Boolean) -> Unit = {},
        models: () -> List<UpscaleModel> = { emptyList() },
        savedModel: () -> String = { "" },
        saveModel: (String) -> Unit = {},
        onTurnedOn: () -> Unit = {},
        save: (String) -> Unit,
    ) {
        this.onTurnedOn = onTurnedOn
        this.save = save
        this.saveMotion = saveMotion
        this.saveMotionAi = saveMotionAi
        this.saveModel = saveModel
        this.models = lazy(models)
        storedModel = lazy { mutableStateOf(savedModel()) }
        storedMotionAi = lazy { mutableStateOf(savedMotionAi()) }
        storedMotion = lazy { mutableStateOf(savedMotion()) }
        stored = lazy { mutableStateOf(savedMode().let { saved -> UpscaleMode.entries.firstOrNull { it.name == saved } } ?: UpscaleMode.Off) }
        available = true
    }

    fun change(mode: UpscaleMode) {
        stored.value.value = mode
        save(mode.name)
        if (mode != UpscaleMode.Off) onTurnedOn()
    }

    fun changeModel(id: String) {
        storedModel.value.value = id
        saveModel(id)
        // Choosing one is asking for it.
        if (id.isNotEmpty() && mode == UpscaleMode.Off) change(UpscaleMode.Maximum)
    }

    fun changeMotionRate(rate: Int) {
        storedMotion.value.value = rate
        saveMotion(rate)
        if (rate > 0) onTurnedOn()
    }

    fun changeMotionAi(on: Boolean) {
        storedMotionAi.value.value = on
        saveMotionAi(on)
    }

    fun motionAiLoads(percent: Int?, failed: Boolean = false) {
        motionAiPercent = percent
        motionAiFailed = failed
    }

    /** Offered by name. Any other number is the viewer's own. */
    val MotionRates = listOf(60, 120, 240)

    /** What the viewer's own number may be. */
    val OwnMotionRates = 30..500
}
