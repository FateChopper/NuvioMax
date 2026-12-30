package com.nuvio.app.features.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Asks all [sources] at the same time and waits for each as long as [patience]. One that doesn't answer is left out, after
 * a call of [onMissed]; only when none answers there is an error.
 */
internal suspend fun <T> askAll(vararg sources: suspend () -> List<T>, patience: Duration = 12.seconds, onMissed: () -> Unit = {}): List<List<T>> = coroutineScope {
    val answers = sources.map { source ->
        async {
            try {
                Result.success(withTimeout(patience) { source() })
            } catch (late: TimeoutCancellationException) {
                // A provider timeout is retryable. Cancellation of the whole search still propagates.
                coroutineContext.ensureActive()
                Result.failure(IllegalStateException("Music source timed out", late))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }.awaitAll()
    if (answers.all { it.isFailure }) throw answers.first().exceptionOrNull() ?: IllegalStateException("No source")
    if (answers.any { it.isFailure }) onMissed()
    answers.mapNotNull { it.getOrNull() }
}

/**
 * The songs of all [sources] as one list, each song once. Of a song that several have, the lossless one stays when it is [wantLossless],
 * else the one of the first source. What holds every word of [query] goes first.
 */
internal fun mergedSongs(
    query: String,
    sources: List<List<AudioTrack>>,
    wantLossless: Boolean = true,
    onCopies: ((AudioTrack, List<AudioTrack>) -> Unit)? = null,
): List<AudioTrack> {
    val copies = mutableMapOf<Int, MutableList<AudioTrack>>()
    val merged = mutableListOf<AudioTrack>()
    val byTitle = HashMap<List<String>, MutableList<Pair<Wanted, Int>>>()
    for (source in sources) for (song in source) {
        val wanted = Wanted(song)
        val same = byTitle.getOrPut(wanted.title) { mutableListOf() }
        val place = same.firstOrNull { (other, index) ->
            // The broad match is useful for browsing. Playback needs the exact recording.
            if (onCopies == null) other.matches(song) else Recording(merged[index]).matches(song)
        }?.second
        if (place != null && onCopies != null) copies.getOrPut(place) { mutableListOf(merged[place]) }.add(song)
        when {
            place == null -> {
                same += wanted to merged.size
                merged += song
            }
            wantLossless && song.qualityRank() > merged[place].qualityRank() -> merged[place] = song
        }
    }
    if (onCopies != null) for ((place, alternatives) in copies) onCopies(merged[place], alternatives)
    val asked = words(query)
    return merged.distinctBy { it.id }.sortedBy { song -> if ((words(song.title) + words(song.artist)).containsAll(asked)) 0 else 1 }
}

/** The albums of all [sources] as one list. One that an earlier source has is left out, unless only the later one is lossless. */
internal fun mergedAlbums(sources: List<List<AudioCollection>>, wantLossless: Boolean = true): List<AudioCollection> {
    val merged = mutableListOf<AudioCollection>()
    for (albums in sources) {
        // A concert recorded twice is two concerts to its own source, so only earlier ones count.
        val before = merged.indices.associateBy { merged[it].let { album -> words(album.title) to words(album.creator).toSet() } }
        for (album in albums) {
            val place = before[words(album.title) to words(album.creator).toSet()]
            if (place == null) merged += album else if (wantLossless && album.lossless && !merged[place].lossless) merged[place] = album
        }
    }
    return merged.distinctBy { it.id }
}

/** The books of all [sources] as one list. One that an earlier source has is left out; two readings from one source both stay. */
internal fun mergedBooks(sources: List<List<AudioCollection>>): List<AudioCollection> {
    val merged = mutableListOf<AudioCollection>()
    for (books in sources) {
        val before = merged.toList()
        merged += books.filter { book -> before.none { sameBook(it, book) || sameBook(book, it) } }
    }
    return merged.distinctBy { it.id }
}
