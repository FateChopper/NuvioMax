@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player.translation

import android.content.Context
import androidx.media3.common.C
import com.nuvio.app.features.audiosync.MpvAudioSyncHost
import com.nuvio.app.features.autosync.AutoSyncDetails
import com.nuvio.app.features.autosync.AutoSyncPlayerController
import com.nuvio.app.features.autosync.AutoSyncSyncedSubtitle
import com.nuvio.app.features.player.SubtitleSyncCue
import com.nuvio.app.features.player.loadSubtitleText
import com.nuvio.app.features.player.parseSidecarTimedCuesRobust
import java.io.File
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val FILE_PREFIX = "translated_"

/** mpv is told about lines in good time before the next one that it only has in the original. */
private const val AHEAD_MS = 10_000L

/**
 * mpv draws files only, and doesn't show what is in the video before it is due. So this translates add-on files, and
 * gives mpv a new file with more of the translation whenever playback gets near the end of the last.
 */
internal class MpvTranslationScreen(
    private val context: Context,
    private val host: MpvAudioSyncHost,
    private val position: () -> Long,
    private val autoSync: AutoSyncPlayerController,
) : TranslationScreen {
    private var source: TranslationSource.File? = null
    private var lines = TranslationLines.NONE
    private var shownTrack: Int? = null
    private var shownLines = 0
    private var shownTiming: AutoSyncDetails? = null

    /** The first line that is still in the original in what mpv has. */
    private var untilMs = 0L

    override val positionMs: Long get() = position()
    override val tracks: List<TranslationSource.Track> get() = emptyList()
    override val isGrowing: Boolean get() = false

    override suspend fun open(source: TranslationSource): Boolean {
        close()
        if (source !is TranslationSource.File) return false
        val entries = try {
            val text = withContext(Dispatchers.IO) { loadSubtitleText(source.url, source.headers) }
            withContext(Dispatchers.Default) { parseSidecarTimedCuesRobust(text, source.url).cues }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        val cues = entries.mapNotNull { entry ->
            val startMs = entry.startTimeUs / 1_000
            val endMs = if (entry.durationUs == C.TIME_UNSET) startMs + 5_000 else startMs + entry.durationUs / 1_000
            val text = entry.cues.mapNotNull { it.text }.joinToString("\n").withoutDirectionMarks()
            text.takeIf { it.isNotBlank() }?.let { SubtitleSyncCue(startMs, endMs, it) }
        }
        if (cues.isEmpty()) return false
        this.source = source
        lines = TranslationLines(cues, cues)
        autoSync.setSubtitleUriWithSelectedAutoSync(source.url)
        return true
    }

    override suspend fun lines(): TranslationLines = lines

    override suspend fun show(translations: Translations, isNew: Boolean) {
        val source = source ?: return
        val timing = AutoSyncSyncedSubtitle.details.value?.takeIf { it.url == source.url && it.applied }
        val isMore = translations.size > shownLines
        val isDue = shownTrack == null || translations.size == lines.cues.size || position() + AHEAD_MS > untilMs
        if (!(isMore && isDue) && timing == shownTiming) return

        val cues = lines.cues.map { it.copy(text = translations[it] ?: it.text) }
        val next = lines.cues.firstOrNull { it.endTimeMs > position() && it !in translations }
        val path = withContext(Dispatchers.IO) { runCatching { write(source.url, cues.toSrt(timing)) }.getOrNull() } ?: return
        val track = host.replaceAudioSyncSubtitle(
            replacedUrl = source.url,
            path = path,
            title = "AI",
            language = null,
            replaceTrackId = shownTrack,
        ) ?: return
        if (this.source !== source) return
        shownTrack = track
        shownLines = translations.size
        shownTiming = timing
        untilMs = next?.startTimeMs ?: Long.MAX_VALUE
    }

    private fun write(url: String, text: String): String {
        val folder = File(context.cacheDir, "subtitles").also { it.mkdirs() }
        val prefix = "$FILE_PREFIX${Integer.toHexString(url.hashCode())}_"
        val file = File(folder, "$prefix${Integer.toHexString(text.hashCode())}.srt")
        folder.listFiles { other -> other.name.startsWith(FILE_PREFIX) && other != file }?.forEach { it.delete() }
        file.writeText(text)
        return file.path
    }

    override fun close() {
        source = null
        lines = TranslationLines.NONE
        shownTrack = null
        shownLines = 0
        shownTiming = null
        untilMs = 0
    }
}

/** The lines as a file, at the times that AutoSync found for the subtitles they are from. */
internal fun List<SubtitleSyncCue>.toSrt(timing: AutoSyncDetails?): String = buildString {
    this@toSrt.forEachIndexed { index, cue ->
        append(index + 1).append('\n')
        append(srtTime(timing.apply(cue.startTimeMs))).append(" --> ").append(srtTime(timing.apply(cue.endTimeMs))).append('\n')
        append(cue.text.lines().filter { it.isNotBlank() }.joinToString("\n")).append("\n\n")
    }
}

private fun AutoSyncDetails?.apply(ms: Long): Long {
    if (this == null) return ms
    fun at(index: Int) = (ms * segments[index].scale + segments[index].shiftMs).roundToLong()
    val index = segments.indices.lastOrNull { at(it) >= segments[it].fromMediaMs } ?: 0
    return at(index).coerceAtLeast(0)
}

private fun srtTime(ms: Long): String =
    "%02d:%02d:%02d,%03d".format(java.util.Locale.ROOT, ms / 3_600_000, ms / 60_000 % 60, ms / 1_000 % 60, ms % 1_000)
