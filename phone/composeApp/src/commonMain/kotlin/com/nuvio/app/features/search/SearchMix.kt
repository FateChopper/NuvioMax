package com.nuvio.app.features.search

import com.nuvio.app.features.aisearch.comparableTitle
import com.nuvio.app.features.aisearch.inTurn
import com.nuvio.app.features.aisearch.year
import com.nuvio.app.features.browse.BrowseHit
import com.nuvio.app.features.collection.builtin.FoundFolder
import com.nuvio.app.features.home.MetaPreview

/** The type of the folders of collections among the results. */
internal const val COLLECTION_TYPE = "collection"

internal enum class SearchOrder { Best, Newest, Rating }

/** What the user narrows the results to. Null for everything. */
internal data class SearchFilters(
    val type: String? = null,
    val genre: String? = null,
    val years: IntRange? = null,
    val order: SearchOrder = SearchOrder.Best,
) {
    val isActive get() = this != SearchFilters()
}

/**
 * All results as one list, whatever kind they are and wherever they are from: first those with that name, then what
 * the AI came up with, then what else the add-ons found, and last what is about the same thing.
 */
internal fun mixTitles(
    query: String,
    found: List<List<MetaPreview>>,
    ai: List<MetaPreview>,
    alike: List<MetaPreview>,
): List<MetaPreview> {
    val wanted = query.comparableTitle()
    val words = wanted.split(' ')
    fun rank(item: MetaPreview): Int {
        val name = item.name.comparableTitle()
        return when {
            wanted.isEmpty() -> NOT_NAMED
            name == wanted -> 0
            name.startsWith(wanted) -> 1
            name.split(' ').let { parts -> words.all { word -> parts.any { it.startsWith(word) } } } -> 2
            else -> NOT_NAMED
        }
    }
    val (named, others) = inTurn(found).map { it to rank(it) }.partition { it.second < NOT_NAMED }
    return (named.sortedBy { it.second }.map { it.first } + ai + others.map { it.first } + alike).withoutCopies()
}

private const val NOT_NAMED = 3

/** A film and a series can have the same number at TMDB. */
internal fun MetaPreview.titleKey(): String = titleKey(type, id)

internal fun titleKey(type: String, id: String): String = if (type == "movie") "movie $id" else id

/** The same film often comes from several add-ons, each with an id of its own kind. */
internal fun List<MetaPreview>.withoutCopies(): List<MetaPreview> {
    val ids = mutableSetOf<String>()
    val sources = mutableMapOf<Any, String>()
    return filter { item ->
        if (!ids.add(item.titleKey())) return@filter false
        val year = item.year() ?: return@filter true
        val source = item.id.idKind()
        // Two titles from one source that share name and year are two titles.
        val first = sources.getOrPut(Triple(item.name.comparableTitle(), year, item.type == "movie")) { source }
        first == source
    }
}

/** "tt" for IMDb's numbers, "tmdb" for "tmdb:603", and so on. */
private fun String.idKind(): String = if (':' in this) substringBefore(':') else takeWhile(Char::isLetter)

internal fun List<MetaPreview>.narrowed(filters: SearchFilters, genresOf: (MetaPreview) -> List<String>): List<MetaPreview> {
    val genre = filters.genre?.plainGenre()
    val left = filter { item ->
        (filters.type == null || item.type.equals(filters.type, ignoreCase = true)) &&
            (genre == null || genresOf(item).any { it.plainGenre() == genre }) &&
            (filters.years == null || item.year() in filters.years)
    }
    return when (filters.order) {
        SearchOrder.Best -> left
        SearchOrder.Newest -> left.sortedByDescending { it.year() ?: 0 }
        SearchOrder.Rating -> left.sortedByDescending { it.imdbRating?.toDoubleOrNull() ?: 0.0 }
    }
}

private operator fun IntRange.contains(year: Int?): Boolean = year != null && year in first..last

/** Each source has its own words for some of them. */
internal fun String.plainGenre(): String = when (val name = trim().lowercase()) {
    "sci-fi", "scifi" -> "science fiction"
    "sport" -> "sports"
    else -> name
}

/** Whether [asked] names this genre, also as "thrillers" or "comedies". */
internal fun String.isGenre(asked: String): Boolean {
    val genre = plainGenre()
    val several = if (genre.endsWith('y')) genre.dropLast(1) + "ies" else genre + "s"
    return asked.plainGenre().let { it == genre || it == several }
}

/** The genres, the most frequent first. Some sources filter by year with them, which is no genre. */
internal fun genresIn(lists: Iterable<List<String>>): List<String> =
    lists.asSequence().flatten()
        .filter { name -> name.isNotBlank() && name.none(Char::isDigit) }
        .groupBy(String::plainGenre).values
        .sortedByDescending { it.size }
        .map { it.first() }

/** This year, last year, and the decades that the results are from. */
internal fun yearsIn(items: List<MetaPreview>, thisYear: Int): List<IntRange> {
    val years = items.mapNotNullTo(mutableSetOf()) { it.year() }
    val recent = listOf(thisYear, thisYear - 1).filter(years::contains).map { it..it }
    return recent + years.map { it / 10 * 10 }.distinct().sortedDescending().map { it..it + 9 }
}

/** Collections have a type, but no genre or year. */
internal fun SearchFilters.showsCollections(): Boolean =
    genre == null && years == null && (type == null || type == COLLECTION_TYPE)

/** The collections go in after the best few titles, so that both are in view. */
internal fun withFolders(titles: List<MetaPreview>, folders: List<FoundFolder>): List<BrowseHit> {
    val hits = titles.map(BrowseHit::Title)
    val shown = if (titles.isEmpty()) folders else folders.take(MOST_FOLDERS_AMONG_TITLES)
    return hits.take(TITLES_BEFORE_FOLDERS) + shown.map(BrowseHit::Folder) + hits.drop(TITLES_BEFORE_FOLDERS)
}

/** The same hits, with those that were there [before] still in their places and the others after them. */
internal fun List<BrowseHit>.keepingPlaces(before: List<BrowseHit>): List<BrowseHit> {
    val now = toSet()
    return (before.filter(now::contains) + this).distinct()
}

private const val TITLES_BEFORE_FOLDERS = 3

/** One letter begins the name of half of them. The filter for collections shows the rest. */
private const val MOST_FOLDERS_AMONG_TITLES = 6
