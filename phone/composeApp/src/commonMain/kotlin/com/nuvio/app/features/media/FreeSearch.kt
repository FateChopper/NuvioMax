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
    val merged = if (onCopies != null) mergeRecordings(sources.flatten(), wantLossless, onCopies)
        else mergeTitles(sources, wantLossless)
    val unique = merged.distinctBy { it.id }
    val asked = words(query)
    if (asked.isEmpty() || unique.size < 2) return unique
    // A stable two-way partition computes the score once, including for a large local collection.
    val (direct, partial) = unique.partition { (words(it.title) + words(it.artist)).containsAll(asked) }
    return direct + partial
}

/** Split conflicting metadata before picking a quality winner. A bare cloud filename cannot
 * absorb two editions, even when it arrives first or outranks both. Keep provider order.
 */
private fun mergeRecordings(
    tracks: List<AudioTrack>,
    preferQuality: Boolean,
    onCopies: (AudioTrack, List<AudioTrack>) -> Unit,
): List<AudioTrack> {
    val slots = tracks.toMutableList<AudioTrack?>()
    val names = mutableMapOf<Pair<String, String>, MutableList<Int>>()
    for ((i, track) in tracks.withIndex()) {
        val name = Recording(track).nameKey ?: continue
        names.getOrPut(name) { mutableListOf() }.add(i)
    }

    fun keep(indices: List<Int>) {
        val copies = indices.sorted().map(tracks::get)
        val best = if (preferQuality) copies.maxBy(AudioTrack::qualityRank) else copies.first()
        for (i in indices) slots[i] = null
        slots[indices.min()] = best
        // Also replace any earlier partial cache entry when a late result splits the group.
        onCopies(best, copies)
    }

    for (indices in names.values) {
        if (indices.size == 1) continue
        val range = RecordingRange()
        for (i in indices) range.include(tracks[i])
        if (!range.ambiguous) {
            keep(indices)
            continue
        }
        val groups = if (range.differentCodes) indices.groupBy { recordingCode(tracks[it].isrc) }.values else listOf(indices)
        for (group in groups) {
            val sorted = group.sortedBy { tracks[it].durationMs }
            var start = 0
            for (end in 1 until sorted.size) {
                val first = tracks[sorted[start]].durationMs
                val next = tracks[sorted[end]].durationMs
                if (range.differentLengths && (first <= 0 && next > 0 || next - first > DurationToleranceMs)) {
                    keep(sorted.subList(start, end))
                    start = end
                }
            }
            keep(sorted.subList(start, sorted.size))
        }
    }
    return slots.filterNotNull()
}

private fun mergeTitles(sources: List<List<AudioTrack>>, wantLossless: Boolean): List<AudioTrack> {
    val merged = mutableListOf<AudioTrack>()
    val byTitle = HashMap<List<String>, MutableList<Pair<Wanted, Int>>>()
    for (source in sources) for (song in source) {
        val wanted = Wanted(song)
        val same = byTitle.getOrPut(wanted.title) { mutableListOf() }
        val place = same.firstOrNull { (other, _) -> other.matches(song) }?.second
        when {
            place == null -> {
                same += wanted to merged.size
                merged += song
            }
            wantLossless && song.qualityRank() > merged[place].qualityRank() -> merged[place] = song
        }
    }
    return merged
}

private typealias AlbumKey = Pair<List<String>, Set<String>>
private fun AudioCollection.albumKey(): AlbumKey = words(title) to words(creator).toSet()

/** Keep distinct releases from one source. Only match albums from earlier sources. */
internal fun mergedAlbums(sources: List<List<AudioCollection>>, wantLossless: Boolean = true): List<AudioCollection> {
    val merged = mutableListOf<AudioCollection>()
    val previous = mutableMapOf<AlbumKey, Int>()
    for (albums in sources) {
        val added = mutableMapOf<AlbumKey, Int>()
        for (album in albums) {
            val key = album.albumKey()
            val place = previous[key]
            if (place == null) {
                added[key] = merged.size
                merged += album
            } else if (wantLossless && album.lossless && !merged[place].lossless) {
                merged[place] = album
            }
        }
        previous.putAll(added)
    }
    return merged.distinctBy { it.id }
}

/** Compare catalogue-only albums with the playable list once per search, without merging it for each hit. */
internal fun unlistedAlbums(playable: List<AudioCollection>, catalog: List<AudioCollection>): List<AudioCollection> {
    if (playable.isEmpty() || catalog.isEmpty()) return catalog
    val ids = playable.mapTo(hashSetOf()) { it.id }
    val keys = playable.mapTo(hashSetOf()) { it.albumKey() }
    return catalog.filterNot { it.id in ids || it.albumKey() in keys }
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
