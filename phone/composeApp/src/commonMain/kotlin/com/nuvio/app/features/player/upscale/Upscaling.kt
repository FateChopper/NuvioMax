package com.nuvio.app.features.player.upscale

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How much of each frame's time the upscaler may use; the rest is battery, heat and headroom. */
enum class UpscaleMode(internal val frameShare: Float) {
    Off(0f),
    Saver(0.15f),
    Auto(0.35f),
    Best(0.6f),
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
)

/** The models to choose from, best first. */
data class UpscaleModels(val film: List<UpscaleModel>, val anime: List<UpscaleModel>) {
    val all: List<UpscaleModel> get() = (film + anime).distinct()
}

/** What this device can do, measured once by running every model on its GPU. */
data class UpscaleDevice(
    /** Milliseconds per million video pixels. A model this GPU cannot run is missing. */
    val speeds: Map<UpscaleModel, Float>,
    val memoryBytes: Long,
    val models: UpscaleModels,
)

data class UpscaleVideo(
    val width: Int,
    val height: Int,
    /** Zero when unknown. */
    val frameRate: Float,
    val hdr: Boolean,
)

sealed interface UpscaleChoice {
    data class Use(val model: UpscaleModel) : UpscaleChoice
    /** The video already fills the screen at close to its own size, so there is nothing to add. */
    data object SharpEnough : UpscaleChoice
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
    /** Models that dropped frames during this title. */
    val tooSlow: Set<UpscaleModel> = emptySet(),
) {
    fun choose(video: UpscaleVideo): UpscaleChoice {
        if (video.hdr) return UpscaleChoice.Hdr
        if (video.width <= 0 || video.height <= 0) return UpscaleChoice.SharpEnough
        val scale = minOf(outputWidth.toFloat() / video.width, outputHeight.toFloat() / video.height)
        if (scale <= MIN_SCALE) return UpscaleChoice.SharpEnough
        val pixels = video.width.toLong() * video.height
        val frameMs = 1000f / (video.frameRate.takeIf { it > 0f } ?: DEFAULT_FRAME_RATE)
        val model = (if (anime) device.models.anime else device.models.film).firstOrNull { model ->
            val speed = device.speeds[model]
            speed != null && model !in tooSlow &&
                speed * pixels / 1_000_000f <= frameMs * mode.frameShare &&
                model.bytesPerPixel * pixels <= device.memoryBytes
        }
        return model?.let(UpscaleChoice::Use) ?: UpscaleChoice.TooSlow
    }

    private companion object {
        /** The models double the picture, which only shows when it is stretched by more than this. */
        const val MIN_SCALE = 1.3f
        const val DEFAULT_FRAME_RATE = 30f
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
    private var onTurnedOn: () -> Unit = {}
    private var storedMotion = lazyOf(mutableStateOf(false))
    private var saveMotion: (Boolean) -> Unit = {}

    /** Pictures filled in between the frames of a film. */
    val smoothMotion: Boolean get() = storedMotion.value.value

    /** [savedMode] is read when something first asks for the mode, not at the app's start. */
    fun attach(
        savedMode: () -> String?,
        savedMotion: () -> Boolean = { false },
        saveMotion: (Boolean) -> Unit = {},
        onTurnedOn: () -> Unit = {},
        save: (String) -> Unit,
    ) {
        this.onTurnedOn = onTurnedOn
        this.save = save
        this.saveMotion = saveMotion
        storedMotion = lazy { mutableStateOf(savedMotion()) }
        stored = lazy { mutableStateOf(savedMode().let { saved -> UpscaleMode.entries.firstOrNull { it.name == saved } } ?: UpscaleMode.Off) }
        available = true
    }

    fun change(mode: UpscaleMode) {
        stored.value.value = mode
        save(mode.name)
        if (mode != UpscaleMode.Off) onTurnedOn()
    }

    fun changeSmoothMotion(on: Boolean) {
        storedMotion.value.value = on
        saveMotion(on)
        if (on) onTurnedOn()
    }
}
