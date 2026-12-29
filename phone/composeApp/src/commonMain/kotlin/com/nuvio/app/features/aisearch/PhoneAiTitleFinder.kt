package com.nuvio.app.features.aisearch

import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.withTimeoutOrNull

/** Generous: without a usable graphics chip, a phone writes about ten words a second, and loads the model first. */
private const val ANSWER_TIMEOUT_MS = 180_000L

private const val MAX_SUGGESTIONS = 10
private const val MAX_PICKS = 6
private const val MAX_DESCRIPTION_LENGTH = 110

/**
 * The examples matter: without them a small model invents its own form, and misses films that it does know. So does
 * the title in front: when it has to say "movie" or "series" first, it goes on with one of that kind.
 */
private val INSTRUCTIONS =
    """
    You know films and TV series well. The user types into a search field: the name of a title, a person, or a description of a plot, a mood or a scene. First work out which famous title they most likely mean, and put it first. Then add other well-known titles that fit. Give 6 to $MAX_SUGGESTIONS different titles, never the same one twice. Use the original release's English title. Write only lines in this form:
    title | year | type
    type is movie or series. If the user asks for new releases, write only: none

    Example:
    Request: astronaut left behind on another planet
    The Martian | 2015 | movie
    Interstellar | 2014 | movie
    Lost in Space | 2018 | series
    Gravity | 2013 | movie
    Request: keanu reeves action
    John Wick | 2014 | movie
    The Matrix | 1999 | movie
    Speed | 1994 | movie
    """.trimIndent()

private val PICK_INSTRUCTIONS =
    """
    You recommend films and TV series that just came out. You get a request and a numbered list of new titles. Pick up to $MAX_PICKS titles from the list that clearly fit the request, best first. Leave out weak fits. Write only lines in this form:
    number | title
    Copy the number and the title from the list. If none fit, write only: none

    Example:
    7 | Winter Lights
    """.trimIndent()

/** Asks for one title per line: a small model keeps to that more reliably than to JSON. */
internal fun PhoneAi.suggestTitles(request: String): Flow<AiSuggestion> =
    parsed(INSTRUCTIONS, "Request: $request", MAX_SUGGESTIONS, ::parseSuggestion) {
        Triple(it.title.comparableTitle(), it.year, it.isSeries)
    }

/** Asks which of [titles] fit. The AI doesn't need to know them: each comes with its genres and description. */
internal fun PhoneAi.pickFrom(titles: List<MetaPreview>, request: String): Flow<MetaPreview> {
    val list = titles.mapIndexed { index, item ->
        val kind = if (item.type == "movie") "movie" else "series"
        val about = item.description.orEmpty().replace(Regex("\\s+"), " ").trim().take(MAX_DESCRIPTION_LENGTH)
        "${index + 1}. ${item.name} (${item.year()}, $kind) ${item.genres.take(3).joinToString(", ")}. $about"
    }
    return parsed(
        PICK_INSTRUCTIONS,
        "Request: $request\n\nNew titles:\n${list.joinToString("\n")}",
        MAX_PICKS,
        parse = { parsePick(it, titles) },
        key = { it },
    )
}

/** A line that [PhoneAi.answer] writes when it begins again, so that the same titles aren't taken for the AI repeating itself. */
internal const val ANSWER_BEGINS_AGAIN = "\u000C"

/**
 * What [parse] makes of each line of the answer, as soon as the line is complete. Stops the AI at [max], and when it
 * starts to repeat itself, which small models do without end.
 */
private fun <T : Any> PhoneAi.parsed(
    instructions: String,
    request: String,
    max: Int,
    parse: (String) -> T?,
    key: (T) -> Any,
): Flow<T> = flow {
    val seen = mutableSetOf<Any>()
    var repeats = 0
    val finished = withTimeoutOrNull(ANSWER_TIMEOUT_MS) {
        answer(instructions, request).lines()
            .transformWhile { line ->
                val item = parse(line)
                when {
                    line == ANSWER_BEGINS_AGAIN -> repeats = -seen.size
                    item == null -> Unit
                    seen.add(key(item)) -> emit(item)
                    else -> repeats++
                }
                seen.size < max && repeats < 2
            }
            .collect { this@flow.emit(it) }
    }
    if (finished == null && seen.isEmpty()) throw AiSearchException(AiSearchProblem.Unavailable)
}

/** The lines of a text that arrives in pieces. */
internal fun Flow<String>.lines(): Flow<String> = flow {
    var rest = ""
    collect { piece ->
        rest += piece
        while ('\n' in rest) {
            emit(rest.substringBefore('\n'))
            rest = rest.substringAfter('\n')
        }
    }
    if (rest.isNotEmpty()) emit(rest)
}

private val pickLine = Regex("""^\W*(\d{1,3})\b[^|]*\|(.*)$""")

/** Reads "number | title". The title wins over the number, which small models sometimes get wrong. */
internal fun parsePick(line: String, titles: List<MetaPreview>): MetaPreview? {
    val (_, rest) = pickLine.find(line.replace("**", "").trim())?.destructured ?: return null
    val named = rest.trim().trim('|').substringBefore('|').comparableTitle()
    return titles.firstOrNull { it.name.comparableTitle() == named }
}

private val listMarker = Regex("""^\s*(?:[-*•]|\d+[.)])\s+""")

/** Reads "title | year | type". Null for a line without that form, such as an introduction. */
internal fun parseSuggestion(line: String): AiSuggestion? {
    val fields = line.replace("**", "").replace(listMarker, "").trim().trim('|').split('|').map(String::trim)
    if (fields.size < 3) return null
    val isSeries = when (fields[2].lowercase()) {
        "movie", "film" -> false
        "series", "tv series", "show", "tv show" -> true
        else -> return null
    }
    val title = fields[0].trim('"', '“', '”').ifEmpty { return null }
    val year = aYear.find(fields[1])?.value?.toInt() ?: return null
    return AiSuggestion(title, year, isSeries)
}
