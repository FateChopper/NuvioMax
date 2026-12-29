package com.nuvio.app.foldable.onscreen

import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.tmdb.TmdbMetadataService
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Someone who plays in a title or speaks in it. The same rules as `credits.rs` of the TV and desktop app. */
internal data class Actor(
    val name: String,
    val role: String = "",
    val photo: String? = null,
    /** Other photos, to know the face better. */
    val more: List<String> = emptyList(),
    /** TMDB's number, for more photos. */
    val tmdbId: Int? = null,
    /** Only heard, so never in the picture. */
    val voice: Boolean = false,
    /** The short code of the language of the voice, where Wikidata says one. */
    val language: String? = null,
)

internal data class TitleCast(
    val actors: List<Actor> = emptyList(),
    /** Drawn, so that nobody of the cast can be seen. */
    val drawn: Boolean = false,
    /** These voices belong to another language than the one that is heard. */
    val otherLanguage: Boolean = false,
)

/** What a cast is looked up for. */
internal data class CastQuestion(
    val id: String,
    val type: String,
    val imdbId: String?,
    val season: Int?,
    val episode: Int?,
    /** Known to be drawn from its genres or its id. */
    val drawn: Boolean,
    /** What the page of the title says. */
    val known: List<MetaPerson>,
)

/** What the sources answered. The language can change while the title plays, so it is chosen from this each time. */
internal class CastSources(val question: CastQuestion, val tmdb: List<Actor>, val wikidata: List<Actor>) {
    fun choose(language: String): TitleCast = chooseCast(tmdb, wikidata, question.known, question.drawn, language)

    companion object {
        suspend fun find(question: CastQuestion): CastSources = coroutineScope {
            val tmdb = async { quietly { with(question) { TmdbMetadataService.cast(id, type, imdbId, season, episode) } } }
            // With TMDB's list, only the voices of dubs are missing.
            val drawn = async { if (question.drawn) quietly { askWikidata(question) } else null }
            val first = tmdb.await()
            CastSources(question, first, drawn.await() ?: if (first.isEmpty()) quietly { askWikidata(question) } else emptyList())
        }

        private suspend fun quietly(ask: suspend () -> List<Actor>): List<Actor> = try {
            ask()
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (_: Exception) {
            emptyList()
        }
    }
}

private const val MostActors = 30

internal fun chooseCast(tmdb: List<Actor>, wikidata: List<Actor>, known: List<MetaPerson>, drawn: Boolean, language: String): TitleCast {
    fun mostlyVoices(actors: List<Actor>) = actors.take(8).let { first -> first.count(Actor::voice) * 2 > first.size }
    val isDrawn = drawn || mostlyVoices(tmdb.ifEmpty { wikidata })
    val spoken = wikidata.filter { it.language == language }
    var otherLanguage = false
    val chosen = when {
        isDrawn && spoken.size > 1 -> spoken
        tmdb.isNotEmpty() -> tmdb
        wikidata.isNotEmpty() && isDrawn -> {
            // One language, or there would be several people for each character.
            val main = wikidata.groupingBy(Actor::language).eachCount().maxByOrNull { it.value }?.key
            otherLanguage = language.isNotEmpty() && main != null && main != language
            wikidata.filter { it.language == main || it.language == null }
        }
        else -> wikidata
    }
    val page = known.map { person ->
        val (role, voice) = readRole(person.role.orEmpty())
        Actor(person.name, role, person.photo, tmdbId = person.tmdbId, voice = voice)
    }
    // Wikidata has no order of its own, and the page often has.
    val order = page.withIndex().associate { (at, actor) -> actor.name.lowercase() to at }
    val byName = page.associateBy { it.name.lowercase() }
    val actors = onceEach(chosen.ifEmpty { page })
        .sortedBy { order[it.name.lowercase()] ?: Int.MAX_VALUE }
        .take(MostActors)
        .map { actor ->
            val more = byName[actor.name.lowercase()]
            actor.copy(
                photo = actor.photo ?: more?.photo,
                role = actor.role.ifEmpty { more?.role.orEmpty() },
                tmdbId = actor.tmdbId ?: more?.tmdbId,
                voice = actor.voice || isDrawn,
            )
        }
    return TitleCast(actors, isDrawn, otherLanguage)
}

/** Wikidata has a line for each photo and each part of someone. */
internal fun onceEach(actors: List<Actor>): List<Actor> = actors.groupBy { it.name.lowercase() }.values.map { lines ->
    val photos = lines.mapNotNull(Actor::photo).distinct()
    lines.first().copy(photo = photos.firstOrNull(), more = photos.drop(1))
}

private val Note = Regex("""\(([^()]*)\)?""")
private val DroppedNotes = listOf("voice", "uncredited", "archive footage", "credit")

/** A role without the notes in brackets, and whether they say that it is a voice. */
internal fun readRole(text: String): Pair<String, Boolean> {
    var voice = false
    val role = Note.replace(text) { note ->
        val words = note.groupValues[1].lowercase()
        if ("voice" in words) voice = true
        if (DroppedNotes.any { it in words }) "" else note.value
    }
    return role.split(' ').filter(String::isNotBlank).joinToString(" ") to voice
}

/** The property under which Wikidata keeps ids like that of the title, and the id there. */
internal fun wikidataId(id: String, type: String, imdbId: String?): Pair<String, String>? {
    fun number(text: String) = text.substringBefore(':').takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }
    val imdb = listOfNotNull(id, imdbId).map { it.substringBefore(':') }
        .firstOrNull { it.startsWith("tt") && number(it.drop(2)) != null }
    if (imdb != null) return "P345" to imdb
    val rest = number(id.substringAfter(':', "")) ?: return null
    return when (id.substringBefore(':')) {
        "tmdb" -> (if (type == "movie") "P4947" else "P4983") to rest
        "mal" -> "P4086" to rest
        "anilist" -> "P8729" to rest
        "kitsu" -> "P11495" to rest
        else -> null
    }
}

/** Wikimedia turns down apps that don't say where they come from. */
internal const val WikimediaAgent = "NuvioMax (https://github.com/fatechopper/NuvioMax)"

private suspend fun askWikidata(question: CastQuestion): List<Actor> {
    val (property, id) = wikidataId(question.id, question.type, question.imdbId) ?: return emptyList()
    // Cast members and voice actors, with their picture, their part, and how many Wikipedias know them.
    val query = """
        SELECT ?nameLabel ?image ?partLabel ?named ?voice ?tongue ?known WHERE {
         ?title wdt:$property "$id".
         { ?title p:P161 ?s. ?s ps:P161 ?name. } UNION { ?title p:P725 ?s. ?s ps:P725 ?name. BIND(1 AS ?voice) }
         OPTIONAL { ?name wdt:P18 ?image }
         OPTIONAL { ?name wikibase:sitelinks ?known }
         OPTIONAL { ?s pq:P453 ?part }
         OPTIONAL { ?s pq:P4633 ?named }
         OPTIONAL { ?s pq:P407/wdt:P218 ?tongue }
         SERVICE wikibase:label { bd:serviceParam wikibase:language "en,mul". }
        } LIMIT 400
    """.trimIndent()
    val answer = httpRequestRaw(
        method = "GET",
        url = "https://query.wikidata.org/sparql?query=${query.encodeURLParameter()}",
        headers = mapOf("Accept" to "application/sparql-results+json", "User-Agent" to WikimediaAgent),
        body = "",
        maxResponseBodyBytes = 4 * 1024 * 1024,
    )
    return if (answer.status == 200) readWikidata(answer.body) else emptyList()
}

private val NumberName = Regex("""Q\d+""")

internal fun readWikidata(answer: String): List<Actor> {
    val rows = Json.parseToJsonElement(answer).jsonObject["results"]?.jsonObject?.get("bindings")?.jsonArray.orEmpty()
    fun JsonObject.value(name: String) = this[name]?.jsonObject?.get("value")?.jsonPrimitive?.content?.trim()?.takeIf(String::isNotEmpty)
    return rows.map { it.jsonObject }
        .sortedByDescending { it.value("known")?.toIntOrNull() ?: 0 }
        .mapNotNull { row ->
            // Someone without a name in English is called by the number.
            val name = row.value("nameLabel")?.takeUnless(NumberName::matches) ?: return@mapNotNull null
            Actor(
                name = name,
                role = row.value("partLabel") ?: row.value("named").orEmpty(),
                photo = row.value("image")?.let(::commonsPhoto),
                voice = row.value("voice") != null,
                language = row.value("tongue"),
            )
        }
}

private const val CommonsPath = "://commons.wikimedia.org/wiki/Special:FilePath/"

/** A small copy of a picture on Wikimedia Commons. */
private fun commonsPhoto(image: String): String? {
    val name = image.substringAfter(CommonsPath, "").ifEmpty { return null }
    // The copies of other kinds can't be read here.
    if (name.substringAfterLast('.').lowercase() !in setOf("jpg", "jpeg", "png", "webp")) return null
    return "https$CommonsPath$name?width=330"
}

internal fun isOnCommons(url: String): Boolean = CommonsPath in url

/** "de" for "ger", "deu" or "de-AT". */
internal fun shortLanguage(code: String?): String {
    val start = code.orEmpty().lowercase().substringBefore('-').substringBefore('_').trim()
    return if (start.length == 2) start else ThreeLetters[start].orEmpty()
}

/** The languages with dubs, in both of their longer codes. */
private val ThreeLetters: Map<String, String> = (
    "ara ar,ben bn,bul bg,cat ca,ces cs,cze cs,chi zh,zho zh,dan da,deu de,ger de,dut nl,nld nl,ell el,gre el,eng en,est et," +
        "fil tl,fin fi,fra fr,fre fr,heb he,hin hi,hrv hr,hun hu,ind id,ita it,jpn ja,kor ko,lav lv,lit lt,may ms,msa ms,nob nb," +
        "nor no,per fa,fas fa,pol pl,por pt,ron ro,rum ro,rus ru,slk sk,slo sk,slv sl,spa es,srp sr,swe sv,tam ta,tel te,tha th," +
        "tur tr,ukr uk,urd ur,vie vi"
    ).split(',').associate { it.substringBefore(' ') to it.substringAfter(' ') }
