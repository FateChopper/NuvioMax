package com.nuvio.app.features.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The catalogues, with what they answered lately, so going back and forth asks nothing twice. */
internal object MediaCatalog {
    var archive = ArchiveCatalog()
    var audius = AudiusCatalog()
    var addons = EclipseAddons()
    var youTube = YouTubeSongs()
    private val answers = LinkedHashMap<String, Pair<TimeMark, List<*>>>()

    suspend fun songs(query: String, genre: String?): List<AudioTrack> = remembered("songs|$genre|$query") {
        if (query.isBlank()) audius.trending(genre) else audius.search(query)
    }

    suspend fun youTube(words: String): List<AudioTrack> = remembered("youtube|$words") { youTube.search(words) }

    suspend fun concerts(query: String): List<AudioCollection> = remembered("concerts|$query") { archive.concerts(query) }

    suspend fun books(query: String, subject: String?): List<AudioCollection> =
        remembered("books|$subject|$query") { archive.books(query, subject) }

    /** The settings are part of what is asked, so a change of them asks anew. */
    suspend fun search(addon: MusicAddon, words: String): List<AddonResults> = remembered("addon|$addon|$words") { listOf(addons.search(addon, words)) }

    suspend fun shelf(addon: MusicAddon, shelf: AddonShelf): List<AddonResults> = remembered("shelf|$addon|${shelf.id}") { listOf(addons.shelf(addon, shelf)) }

    suspend fun tracks(collection: AudioCollection): List<AudioTrack> = if (collection.id.startsWith(CloudAudio.IdPrefix)) {
        CloudAudio.tracks(collection.id)
    } else remembered("tracks|${collection.id}") {
        if (collection.id.startsWith(EclipseAddons.IdPrefix)) addons.tracks(collection) else archive.tracks(collection)
    }

    fun forget() = answers.clear()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> remembered(key: String, load: suspend () -> List<T>): List<T> {
        answers[key]?.let { (time, answer) -> if (time.elapsedNow() < 30.minutes) return answer as List<T> }
        val answer = load()
        answers.remove(key)
        answers[key] = TimeSource.Monotonic.markNow() to answer
        if (answers.size > MaxAnswers) answers.remove(answers.keys.first())
        return answer
    }

    private const val MaxAnswers = 40
}

internal sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val items: List<T>) : Load<T>
    data class Failed(val retry: () -> Unit) : Load<Nothing>
}

/** What [load] gives for [key]. With [settle], it waits until [key] has stood still, as when it is being typed. */
@Composable
internal fun <T> rememberLoad(key: Any?, settle: Boolean = false, load: suspend () -> List<T>): Load<T> {
    var attempt by remember(key) { mutableIntStateOf(0) }
    var result by remember(key) { mutableStateOf<Load<T>>(Load.Loading) }
    LaunchedEffect(key, attempt) {
        if (settle) delay(TypingMs)
        result = try {
            Load.Ready(load())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Load.Failed {
                result = Load.Loading
                attempt++
            }
        }
    }
    return result
}

private const val TypingMs = 450L
