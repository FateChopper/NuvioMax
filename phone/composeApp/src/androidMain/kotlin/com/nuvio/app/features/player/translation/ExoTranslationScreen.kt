@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player.translation

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.text.CuesWithTiming
import com.nuvio.app.features.autosync.AutoSyncPlayerController
import com.nuvio.app.features.autosync.EmbeddedSubtitleCueStore
import com.nuvio.app.features.player.PlayerEngineController
import com.nuvio.app.features.player.PlayerSubtitleRtlFix
import com.nuvio.app.features.player.SidecarSubtitleController
import com.nuvio.app.features.player.SubtitleSyncCue
import com.nuvio.app.features.player.loadSubtitleText
import com.nuvio.app.features.player.parseSidecarTimedCuesRobust
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val OPEN_MS = 15_000L
private val TEXT_TRACKS = setOf(
    MimeTypes.TEXT_SSA,
    MimeTypes.APPLICATION_SUBRIP,
    MimeTypes.TEXT_VTT,
    MimeTypes.APPLICATION_MP4VTT,
    MimeTypes.APPLICATION_TX3G,
    MimeTypes.APPLICATION_TTML,
)

/**
 * Media3 loads all text tracks of a file along with its pictures, so [EmbeddedSubtitleCueStore] has them well before they
 * are due. The [sidecar] shows them and add-on files alike, and puts in the translations as it draws.
 */
internal class ExoTranslationScreen(
    private val player: ExoPlayer,
    private val sidecar: SidecarSubtitleController,
    private val sourceUrl: String,
    private val inner: PlayerEngineController,
    private val autoSync: AutoSyncPlayerController,
    private val usesLibass: () -> Boolean,
) : TranslationScreen {
    private var source: TranslationSource? = null

    /** The sidecar's name for lines that are given to it here. Null when it loads a file, with AutoSync. */
    private var ownKey: String? = null
    private var given = 0
    private val trackLines = LinkedHashMap<SubtitleSyncCue, CuesWithTiming>()
    private var read: List<CuesWithTiming> = emptyList()
    private var lines = TranslationLines.NONE

    override val positionMs: Long get() = player.currentPosition

    override val tracks: List<TranslationSource.Track>
        get() = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
            .flatMap { group -> (0 until group.length).map(group::getTrackFormat) }
            .filter { (it.codecs ?: it.sampleMimeType) in TEXT_TRACKS || it.sampleMimeType in TEXT_TRACKS }
            .filter { it.selectionFlags and C.SELECTION_FLAG_FORCED == 0 && "nuvio_addon_subtitle" !in it.id.orEmpty() }
            .map { TranslationSource.Track(it.language, it.label) }
            .distinct()

    override val isGrowing: Boolean get() = source is TranslationSource.Track

    override suspend fun open(source: TranslationSource): Boolean {
        close()
        this.source = source
        when (source) {
            is TranslationSource.Track -> showOwn(emptyList())
            is TranslationSource.File -> {
                if (sidecar.canAttachAddonSubtitleViaSidecar(source.url, usesLibass())) {
                    autoSync.setSubtitleUriWithSelectedAutoSync(source.url)
                    val isRead = withTimeoutOrNull(OPEN_MS) {
                        while (sidecar.isShowing(source.url) && sidecar.sidecarTimedCues.isEmpty()) delay(50)
                        sidecar.isShowing(source.url)
                    }
                    if (isRead != true) return false
                } else {
                    // libass would draw this one, and it can't be told to draw something else.
                    val cues = try {
                        val text = withContext(Dispatchers.IO) { loadSubtitleText(source.url, source.headers) }
                        withContext(Dispatchers.Default) { parseSidecarTimedCuesRobust(text, source.url).cues }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        return false
                    }
                    if (cues.isEmpty()) return false
                    showOwn(cues)
                }
            }
        }
        return true
    }

    private fun SidecarSubtitleController.isShowing(url: String) = activeSidecarSubtitleKey == url

    private fun showOwn(cues: List<CuesWithTiming>) {
        inner.selectSubtitleTrack(-1)
        val key = "nuvio-translation-lines:${++given}"
        ownKey = key
        sidecar.showTimedCues(key, cues)
    }

    override suspend fun lines(): TranslationLines {
        val source = source as? TranslationSource.Track
        if (source != null) {
            val loaded = withContext(Dispatchers.Default) {
                EmbeddedSubtitleCueStore.lines(sourceUrl, source.language, source.name).filter { it.text.isNotBlank() }
            }
            val key = ownKey
            // They only become more, so that a line keeps its translation.
            if (key != null && loaded.size > trackLines.size) {
                for (line in loaded) {
                    trackLines.getOrPut(line) {
                        val cue = PlayerSubtitleRtlFix.fixCueText(Cue.Builder().setText(line.text).build())
                        CuesWithTiming(listOf(cue), line.startTimeMs * 1_000, (line.endTimeMs - line.startTimeMs) * 1_000)
                    }
                }
                sidecar.showTimedCues(key, trackLines.values.sortedBy { it.startTimeUs })
            }
        }
        if (sidecar.sidecarTimedCues !== read) {
            read = sidecar.sidecarTimedCues
            lines = read(read)
        }
        return lines
    }

    private fun read(entries: List<CuesWithTiming>): TranslationLines {
        val keys = ArrayList<Any>(entries.size)
        val cues = ArrayList<SubtitleSyncCue>(entries.size)
        for (entry in entries) {
            val startMs = entry.startTimeUs / 1_000
            val endMs = if (entry.durationUs == C.TIME_UNSET) startMs + 5_000 else startMs + entry.durationUs / 1_000
            for (cue in entry.cues) {
                val text = cue.text?.toString()?.withoutDirectionMarks()?.takeIf { it.isNotBlank() } ?: continue
                keys += cue
                cues += SubtitleSyncCue(startMs, endMs, text)
            }
        }
        return TranslationLines(keys, cues)
    }

    override suspend fun show(translations: Translations, isNew: Boolean) {
        if (!isNew) return
        sidecar.translate = { cue -> translations[cue]?.let(cue::saying) ?: cue }
        sidecar.refresh()
    }

    override fun close() {
        source = null
        ownKey = null
        trackLines.clear()
        read = emptyList()
        lines = TranslationLines.NONE
        sidecar.translate = null
    }
}

private fun Cue.saying(text: String): Cue {
    val original = this.text as? Spanned
    val isItalic = original != null && original.getSpans(0, original.length, StyleSpan::class.java).any {
        it.style and Typeface.ITALIC != 0 && original.getSpanEnd(it) - original.getSpanStart(it) >= original.trim().length
    }
    val shown: CharSequence = if (!isItalic) text else SpannableString(text).apply {
        setSpan(StyleSpan(Typeface.ITALIC), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    return PlayerSubtitleRtlFix.fixCueText(buildUpon().setText(shown).build())
}
