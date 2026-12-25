package com.nuvio.app.features.journal

import com.nuvio.app.features.details.parseRuntimeMinutes
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlin.random.Random

internal enum class PickKind { Any, Film, Series }

internal data class PickFilters(
    val kind: PickKind = PickKind.Any,
    val genre: String? = null,
    /** The time there is. For a series that is one episode. */
    val minutes: Int? = null,
    val libraryOnly: Boolean = false,
)

/** Everything the picker may offer: saved titles first, then what Home shows. Nothing already watched. */
internal data class PickPool(val library: List<MetaPreview>, val home: List<MetaPreview>) {
    fun matching(filters: PickFilters): List<MetaPreview> {
        val pool = if (filters.libraryOnly) library else library + home
        return pool.filter { it.fits(filters) }.distinctBy(MetaPreview::stableKey)
    }

    /** The genres worth a chip: the ones that most titles share. */
    fun genres(limit: Int = 12): List<String> = (library + home)
        .distinctBy(MetaPreview::stableKey)
        .flatMap { it.genres.distinct() }
        .groupingBy { it }
        .eachCount()
        .entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(limit)
        .map { it.key }
}

internal val PickMinutes = listOf(30, 60, 95, 125)

internal fun MetaPreview.minutes(): Int? = runtime?.let(::parseRuntimeMinutes)?.takeIf { it > 0 }

private fun MetaPreview.fits(filters: PickFilters): Boolean {
    if (filters.kind == PickKind.Film && type != "movie") return false
    if (filters.kind == PickKind.Series && type != "series") return false
    if (filters.genre != null && genres.none { it.equals(filters.genre, ignoreCase = true) }) return false
    if (filters.minutes != null && (minutes() ?: return false) > filters.minutes) return false
    return true
}

internal fun pickPool(library: List<MetaPreview>, home: List<MetaPreview>, watched: Set<String>): PickPool {
    fun List<MetaPreview>.open() =
        filter { (it.type == "movie" || it.type == "series") && it.stableKey() !in watched }.distinctBy(MetaPreview::stableKey)
    return PickPool(library.open(), home.open())
}

/**
 * One title out of [candidates], with better rated ones a little more likely. Titles in [shown] come back
 * only once everything has been offered.
 */
internal fun pickNext(candidates: List<MetaPreview>, shown: List<String>, random: Random = Random): MetaPreview? {
    if (candidates.isEmpty()) return null
    val fresh = candidates.filter { it.stableKey() !in shown }
        .ifEmpty { candidates.filter { it.stableKey() != shown.lastOrNull() } }
        .ifEmpty { candidates }
    val weights = fresh.map(::pickWeight)
    var at = random.nextDouble() * weights.sum()
    for ((index, weight) in weights.withIndex()) {
        at -= weight
        if (at < 0) return fresh[index]
    }
    return fresh.last()
}

/** From 1 for a weak title to 5 for a 9 or better. A title without a rating counts as a 6.5. */
private fun pickWeight(title: MetaPreview): Double {
    val rating = title.imdbRating?.toDoubleOrNull()?.takeIf { it in 1.0..10.0 } ?: 6.5
    return (rating - 4.0).coerceIn(1.0, 5.0)
}
