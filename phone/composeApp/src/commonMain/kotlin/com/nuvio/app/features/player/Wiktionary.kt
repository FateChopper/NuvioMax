package com.nuvio.app.features.player

import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What a word means in one [language], as one kind of word ([kind], such as "Verb"). */
internal data class WordMeaning(val language: String, val code: String, val kind: String, val senses: List<Sense>) {
    /** [baseWord] is what this is a form of: "run" for "ran". */
    data class Sense(val text: String, val example: String?, val baseWord: String?)
}

/** English meanings of the words of any language, from the free dictionary at en.wiktionary.org. */
internal class Wiktionary(private val fetch: suspend (url: String) -> RawHttpResponse = ::get) {
    private val known = LinkedHashMap<Pair<String, String?>, List<WordMeaning>>()

    /**
     * The meanings of [word], those in [language] first; empty when there are none. A line starts with a capital, and some
     * subtitles shout, so the small letters are tried first, but not in German, where they mean another word.
     */
    suspend fun look(word: String, language: String?): List<WordMeaning> {
        known[word to language]?.let { return it }
        val spellings = listOf(word.lowercase(), word, word.lowercase().replaceFirstChar(Char::uppercase)).distinct()
            .let { if (language == "de" && word.first().isUpperCase()) it.sortedByDescending { spelling -> spelling == word } else it }
        var other = emptyList<WordMeaning>()
        for (spelling in spellings) {
            val meanings = ask(spelling)
            if (meanings.isEmpty()) continue
            if (language == null || meanings.any { it.code == language }) return keep(word to language, meanings.sortedByDescending { it.code == language })
            if (other.isEmpty()) other = meanings
        }
        return keep(word to language, other)
    }

    private fun keep(key: Pair<String, String?>, meanings: List<WordMeaning>): List<WordMeaning> {
        known[key] = meanings
        if (known.size > Kept) known.remove(known.keys.first())
        return meanings
    }

    private suspend fun ask(word: String): List<WordMeaning> {
        val answer = fetch("https://en.wiktionary.org/api/rest_v1/page/definition/${word.encodeURLPathPart()}")
        if (answer.status == 404) return emptyList()
        check(answer.status in 200..299) { "Wiktionary answered ${answer.status}" }
        return withContext(Dispatchers.Default) { meanings(answer.body) }
    }

    companion object {
        private const val Kept = 60

        fun meanings(body: String): List<WordMeaning> = (Json.parseToJsonElement(body) as? JsonObject).orEmpty().flatMap { (code, kinds) ->
            (kinds as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { kind ->
                val senses = (kind["definitions"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull(::sense)
                if (senses.isEmpty()) null else WordMeaning(kind.text("language").orEmpty(), code, kind.text("partOfSpeech").orEmpty(), senses)
            }
        }

        private fun sense(from: JsonObject): WordMeaning.Sense? {
            val html = from.text("definition").orEmpty()
            val text = plain(html).ifEmpty { return null }
            val example = (from["parsedExamples"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.text("example") }
            return WordMeaning.Sense(text, example?.let(::plain)?.ifEmpty { null }, BaseWord.find(html)?.groupValues?.get(1)?.let(::plain))
        }

        private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

        private val BaseWord = Regex("""form-of-definition-link.*?<a [^>]*?title="([^"#:]+)"""", RegexOption.DOT_MATCHES_ALL)
        private val Hidden = Regex("""<style.*?</style>""", RegexOption.DOT_MATCHES_ALL)
        private val Tag = Regex("""<[^>]*>""")
        private val Entity = Regex("""&(#x?[0-9a-fA-F]+|[a-z]+);""")
        private val Space = Regex("""\s+""")
        private val Entities = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")

        fun plain(html: String): String = html.replace(Hidden, "").replace(Tag, "").replace(Entity) { match ->
            val name = match.groupValues[1]
            val code = when {
                name.startsWith("#x") -> name.drop(2).toIntOrNull(16)
                name.startsWith("#") -> name.drop(1).toIntOrNull()
                else -> null
            }
            // Beyond the first plane a character is two of Kotlin's; none of those matter to a definition.
            Entities[name] ?: code?.takeIf { it in 1..0xFFFF }?.toChar()?.toString() ?: match.value
        }.replace(Space, " ").trim()
    }
}

private suspend fun get(url: String): RawHttpResponse =
    httpRequestRaw("GET", url, mapOf("Accept" to "application/json", "User-Agent" to "NuvioMax"), "", maxResponseBodyBytes = 2 * 1024 * 1024)
