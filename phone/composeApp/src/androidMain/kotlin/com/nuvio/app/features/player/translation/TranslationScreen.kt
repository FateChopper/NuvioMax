package com.nuvio.app.features.player.translation

import com.nuvio.app.features.player.SubtitleSyncCue
import java.util.IdentityHashMap

/** Subtitles that a translation can be made from. */
internal sealed interface TranslationSource {
    /** As the video or the add-on calls it. */
    val language: String?
    val name: String?

    /** A text track of the video itself. */
    data class Track(override val language: String?, override val name: String?) : TranslationSource

    data class File(
        val url: String,
        override val language: String?,
        override val name: String?,
        val headers: Map<String, String>,
    ) : TranslationSource
}

/** Lines to translate in the order of their times, and for each the object that stands for it. */
internal class TranslationLines(val keys: List<Any>, val cues: List<SubtitleSyncCue>) {
    companion object {
        val NONE = TranslationLines(emptyList(), emptyList())
    }
}

/** The translation of each line, by the object that stands for it. Used on the main thread only. */
internal typealias Translations = IdentityHashMap<Any, String>

/** How one of the players shows a translation in place of the subtitles that it is made from. */
internal interface TranslationScreen {
    val positionMs: Long

    /** The text tracks of the video that can be read ahead of where it plays. */
    val tracks: List<TranslationSource.Track>

    /** Shows [source] as it is and starts to read it. False when it can't be read. */
    suspend fun open(source: TranslationSource): Boolean

    /** What has been read so far. */
    suspend fun lines(): TranslationLines

    /** Whether [lines] become more as the video loads. */
    val isGrowing: Boolean

    /** Shows [translations], and the original for lines without one. Called again and again; [isNew] when there are more. */
    suspend fun show(translations: Translations, isNew: Boolean)

    /** Stops reading. What is on screen is replaced by the caller. */
    fun close()
}

/** Marks for the direction of writing were added for the screen. */
internal fun String.withoutDirectionMarks(): String = filterNot { it in '\u200E'..'\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
