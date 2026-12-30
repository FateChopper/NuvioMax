package com.nuvio.app.features.streams

import com.nuvio.app.features.player.DeviceLanguagePreferences
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.resolvePreferredAudioLanguageTargets

internal data class SmartStreamLanguages(
    val codes: Set<String>,
    val multiAudio: Boolean,
)

internal object SmartLanguageReader {
    private val tokenCodes: Map<String, String> = buildMap {
        fun add(code: String, vararg tokens: String) = tokens.forEach { put(it, code) }
        add("en", "eng", "english")
        add("it", "ita", "italian", "italiano")
        add("es", "spa", "spanish", "espanol", "español", "castellano", "latino")
        add("fr", "fre", "fra", "french", "francais", "français", "vff", "vfq", "truefrench")
        add("de", "ger", "deu", "german", "deutsch")
        add("pt", "por", "portuguese", "portugues", "português", "dublado")
        add("id", "ind", "indonesian", "indonesia")
        add("ja", "jpn", "japanese")
        add("ko", "kor", "korean")
        add("zh", "zho", "chinese", "mandarin", "cantonese")
        add("hi", "hin", "hindi")
        add("ru", "rus", "russian")
        add("ar", "ara", "arabic")
        add("tr", "tur", "turkish")
        add("nl", "dut", "nld", "dutch")
        add("pl", "pol", "polish")
        add("sv", "swe", "swedish")
        add("th", "tha", "thai")
        add("vi", "vie", "vietnamese")
        add("ms", "msa", "malay")
        add("ta", "tam", "tamil")
        add("te", "tel", "telugu")
        add("uk", "ukr", "ukrainian")
        add("he", "heb", "hebrew")
        add("cs", "cze", "ces", "czech")
        add("hu", "hun", "hungarian")
        add("el", "gre", "ell", "greek")
        add("da", "dan", "danish")
        add("no", "nor", "norwegian")
        add("fi", "fin", "finnish")
        add("ro", "rum", "ron", "romanian")
    }

    private val flagCodes: Map<String, String> = mapOf(
        "🇬🇧" to "en", "🇺🇸" to "en", "🇮🇹" to "it", "🇪🇸" to "es", "🇲🇽" to "es",
        "🇫🇷" to "fr", "🇩🇪" to "de", "🇵🇹" to "pt", "🇧🇷" to "pt", "🇮🇩" to "id",
        "🇯🇵" to "ja", "🇰🇷" to "ko", "🇨🇳" to "zh", "🇹🇼" to "zh", "🇭🇰" to "zh",
        "🇮🇳" to "hi", "🇷🇺" to "ru", "🇸🇦" to "ar", "🇹🇷" to "tr", "🇳🇱" to "nl",
        "🇵🇱" to "pl", "🇸🇪" to "sv", "🇹🇭" to "th", "🇻🇳" to "vi", "🇲🇾" to "ms",
        "🇺🇦" to "uk", "🇮🇱" to "he", "🇨🇿" to "cs", "🇭🇺" to "hu", "🇬🇷" to "el",
        "🇩🇰" to "da", "🇳🇴" to "no", "🇫🇮" to "fi", "🇷🇴" to "ro",
    )

    /** The year or the episode, which ends the title in the name of a file. */
    private val titleEnd = Regex("(19|20)\\d\\d|s\\d{1,2}(e\\d{1,3})?|\\d{1,2}x\\d{1,3}")

    private val multiTokens = setOf("multi", "dual", "multiaudio", "dualaudio")

    private val articles = setOf("the", "a", "an", "le", "la", "les", "der", "die", "das", "el", "il")

    /**
     * The words of a line without the title at its start: "The French Dispatch 2021" doesn't speak French. A language
     * that ends the title counts: "Dark German S01E01" does speak German, but "The Italian 2005" is only called so.
     */
    private fun withoutTitle(line: String): List<String> {
        val words = line.split(' ').filter { it.isNotBlank() }
        val end = words.withIndex().firstOrNull { (at, word) -> at > 0 && titleEnd.matches(word) }?.index ?: 0
        val last = words.getOrNull(end - 1)
        val saysLanguage = last != null && last.length > 2 && last in tokenCodes && words.take(end - 1).any { it !in articles }
        return words.drop(if (saysLanguage) end - 1 else end)
    }

    /** [lines] are those of [raw], with spaces for everything between the words. */
    fun read(raw: String, lines: List<String>, parsedLanguages: List<String>): SmartStreamLanguages {
        val codes = linkedSetOf<String>()
        parsedLanguages.forEach { language ->
            val key = language.trim().lowercase()
            (tokenCodes[key] ?: key.takeIf { it.length == 2 })?.let(codes::add)
        }
        flagCodes.forEach { (flag, code) -> if (raw.contains(flag)) codes += code }
        lines.flatMap(::withoutTitle).forEach { token -> tokenCodes[token]?.let(codes::add) }
        val multi = lines.any { line -> line.split(' ').any { it in multiTokens } }
        return SmartStreamLanguages(codes = codes, multiAudio = multi)
    }

    fun preferredLanguages(): List<String> {
        val settings = PlayerSettingsRepository.uiState.value
        return resolvePreferredAudioLanguageTargets(
            preferredAudioLanguage = settings.preferredAudioLanguage,
            secondaryPreferredAudioLanguage = settings.secondaryPreferredAudioLanguage,
            deviceLanguages = DeviceLanguagePreferences.preferredLanguageCodes(),
        ).map { it.substringBefore('-') }.distinct()
    }
}
