package com.nuvio.app.features.media

import com.nuvio.app.features.cloud.CloudLibraryRepository
import kotlinx.coroutines.CancellationException

/** Finds a book of the catalogue where it can be heard: in the user's own cloud, with an addon, or read for LibriVox. */
internal object BookFinder {
    /** The book with its chapters; null when nobody here has it. */
    suspend fun chapters(book: AudioCollection): List<AudioTrack> {
        val shelf = CloudLibraryRepository.uiState.value.shelf(AudioKind.Book)
        (shelf as? CloudShelf.Ready)?.collections?.firstOrNull { sameBook(book, it) }?.let { mine -> CloudAudio.tracks(mine.id).takeIf { it.isNotEmpty() }?.let { return it } }
        val title = book.title.withoutSubtitle()
        for (addon in MediaRepository.library.value.addons.filter { it.books }) {
            val found = attempt { MediaCatalog.search(addon, title).first().collections.firstOrNull { sameBook(book, it) }?.let { MediaCatalog.tracks(it) } }
            if (!found.isNullOrEmpty()) return found
        }
        val free = MediaCatalog.books(title, null).firstOrNull { sameBook(book, it) } ?: return emptyList()
        return MediaCatalog.tracks(free)
    }

    private suspend fun <T> attempt(load: suspend () -> T): T? = try {
        load()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

/** The titles agree up to a subtitle, and the author has the same last name. Without an author, only the very same title will do. */
internal fun sameBook(wanted: AudioCollection, other: AudioCollection): Boolean {
    val title = words(wanted.title.withoutSubtitle())
    val otherTitle = words(other.title.withoutSubtitle())
    val author = words(wanted.creator).lastOrNull()
    if (title == otherTitle) return author == null || other.creator.isEmpty() && title.size > 1 || author in words(other.creator)
    // A file named after both: "The Lamp Keeper by E Marsh".
    return author != null && other.creator.isEmpty() && otherTitle.containsAll(title) && author in otherTitle && otherTitle.size <= title.size + 4
}

private fun String.withoutSubtitle() = substringBefore(':').substringBefore(" (").trim().ifEmpty { this }
