package com.nuvio.app.features.player

import com.nuvio.app.core.rust.rustEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Subtitles in languages that a title has none in, translated on this device from one that it has.
 *
 * A translation is listed as an [AddonSubtitle] with a made-up url, so it is chosen, shown as chosen and turned off
 * like any other. A player that can translate ([TranslatingPlayerController]) recognizes the url.
 */
internal object SubtitleTranslation {
    sealed interface Status {
        /** The files for the language, which are kept, are on their way. */
        data class Downloading(val percent: Int) : Status
        data object Working : Status

        /** The title has no subtitles in text that can be translated to it. */
        data object NoSource : Status
        data object NoDownload : Status
        data object Failed : Status
    }

    private const val URL = "nuvio-translation:"
    private var save: (Boolean) -> Unit = {}

    private val _isAutomatic = MutableStateFlow(true)

    /** Whether the preferred language is translated without being asked when a title doesn't have it. */
    val isAutomatic: StateFlow<Boolean> = _isAutomatic.asStateFlow()

    private val _status = MutableStateFlow<Status?>(null)

    /** Of the translation that is chosen now. */
    val status: StateFlow<Status?> = _status.asStateFlow()

    /** The languages that can be translated to, by the codes of [AvailableLanguageOptions]. */
    val languages: List<String> by lazy {
        AvailableLanguageOptions.filter { engineCode(it.code) != null }
            .map { subtitleLanguageKey(it.code) }
            .distinct()
    }

    fun installPersistence(load: () -> Boolean?, save: (Boolean) -> Unit) {
        this.save = save
        _isAutomatic.value = load() ?: true
    }

    fun setAutomatic(isAutomatic: Boolean) {
        _isAutomatic.value = isAutomatic
        save(isAutomatic)
    }

    fun publish(status: Status?) {
        _status.value = status
    }

    /** The translation engine's own code for a language. Null when it doesn't know the language. */
    fun engineCode(language: String?): String? =
        language?.takeIf { it.isNotBlank() }?.let { rustEngine?.translationLanguage(it, "") }

    fun subtitle(language: String): AddonSubtitle =
        AddonSubtitle(id = URL + language, url = URL + language, language = language, display = "", addonName = URL)

    /** The language of a translation, null for the url of anything else. */
    fun languageOf(url: String?): String? = url?.takeIf { it.startsWith(URL) }?.removePrefix(URL)

    /**
     * Translations to list for the languages that a title has no subtitles in. Of variants that are listed as one
     * language, such as both ways to write Chinese, the [preferred] one is meant.
     */
    fun missing(
        tracks: List<SubtitleTrack>,
        addons: List<AddonSubtitle>,
        preferred: List<String> = emptyList(),
    ): List<AddonSubtitle> {
        val there = tracks.mapNotNullTo(HashSet()) { engineCode(it.language) }
        addons.mapNotNullTo(there) { engineCode(it.language) }
        return languages.map { key -> preferred.firstOrNull { subtitleLanguageKey(it) == key } ?: key }
            .filter { engineCode(it) !in there }.map(::subtitle)
    }
}

internal val AddonSubtitle.isTranslation: Boolean get() = SubtitleTranslation.languageOf(url) != null

/** A player that shows the translations of [SubtitleTranslation] when it is given their url. */
internal interface TranslatingPlayerController {
    /**
     * Whether what is playing has subtitles that can be translated to [language]. With [withoutAsking], also whether
     * the files for it are here already or can be downloaded at no cost.
     */
    fun canTranslateTo(language: String, withoutAsking: Boolean = false): Boolean
}

private const val LINES_AT_ONCE = 24
private const val LINES_IN_A_HURRY = 6
private const val HURRY_MS = 4_000L

/**
 * The indexes of the lines to translate next: those from [positionMs] on first, then what was skipped before it.
 *
 * Lines that are [growing] may stop in the middle of a sentence, which can't be translated well. That sentence waits for
 * its end unless it is about to be shown.
 */
internal fun nextLines(
    lines: List<SubtitleSyncCue>,
    isDone: (Int) -> Boolean,
    positionMs: Long,
    growing: Boolean,
): IntRange {
    val ahead = lines.indices.firstOrNull { !isDone(it) && lines[it].endTimeMs > positionMs }
    val first = ahead ?: lines.indices.firstOrNull { !isDone(it) } ?: return IntRange.EMPTY
    val isUrgent = ahead != null && lines[first].startTimeMs - positionMs <= HURRY_MS
    val most = if (isUrgent) LINES_IN_A_HURRY else LINES_AT_ONCE
    var last = first
    while (last + 1 < lines.size && last + 1 - first < most && !isDone(last + 1)) last++
    if (last < lines.lastIndex || !growing) return first..last
    val end = (last downTo first).firstOrNull { endsSentence(lines[it].text) }
    return when {
        end != null -> first..end
        isUrgent -> first..last
        else -> IntRange.EMPTY
    }
}

/** A better model translates this far ahead again. Later lines wait, because the film may be stopped before. */
private const val AGAIN_MS = 600_000L

/** Few at once, so that new lines never wait long. */
private const val LINES_AGAIN = 8

/** What is about to be read stays as it is. */
private const val TOO_SOON_MS = 3_000L

/**
 * The indexes of the lines to translate again next, with a better model. It goes on when half of [AGAIN_MS] is left, so
 * that it doesn't take one line after the other.
 */
internal fun nextLinesAgain(lines: List<SubtitleSyncCue>, isGood: (Int) -> Boolean, positionMs: Long): IntRange {
    val first = lines.indices.firstOrNull { lines[it].startTimeMs > positionMs + TOO_SOON_MS && !isGood(it) }
    if (first == null || lines[first].startTimeMs > positionMs + AGAIN_MS / 2) return IntRange.EMPTY
    var last = first
    while (last + 1 < lines.size && last + 1 - first < LINES_AGAIN && !isGood(last + 1) &&
        lines[last + 1].startTimeMs < positionMs + AGAIN_MS
    ) last++
    return first..((last downTo first).firstOrNull { endsSentence(lines[it].text) } ?: last)
}

private fun endsSentence(text: String): Boolean =
    text.trimEnd { it.isWhitespace() || it in "\"'”’»)]♪" }.lastOrNull()?.let { it in ".!?…。！？؟।۔;" } == true
