package com.nuvio.app.features.media

import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.supports
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds

/** Somewhere a song could be was not reached, so nobody knows whether it plays. */
internal class NotAsked : Exception()

/** Finds where a song of the catalogue plays: in the user's own cloud, with one of their addons, or free on the web. */
internal object SongFinder {
    private class CloudSongs(val cloud: CloudLibraryUiState, val lossless: Boolean, songs: List<AudioTrack>) {
        val byName: Map<List<String>, List<AudioTrack>> = songs.flatMap { song -> Wanted(song).names.map { it to song } }.groupBy({ it.first }, { it.second })

        /** Every row of a list asks for its song each time it shows. */
        @Volatile
        var answers = emptyMap<String, AudioTrack?>()
    }

    @Volatile
    private var cloudSongs: CloudSongs? = null

    /** The same song in the cloud, as far as the cloud's list is loaded. */
    fun inCloud(song: AudioTrack): AudioTrack? {
        val cloud = CloudLibraryRepository.uiState.value
        val lossless = MediaRepository.library.value.lossless
        val known = cloudSongs?.takeIf { it.cloud === cloud && it.lossless == lossless } ?: CloudSongs(cloud, lossless, cloud.songs()).also { cloudSongs = it }
        val answers = known.answers
        if (song.url in answers) return answers[song.url]
        val wanted = Wanted(song)
        return wanted.names.flatMap { known.byName[it].orEmpty() }.filter(wanted::matches).best(lossless)
            // The screen, the player and the downloads all ask, each on a thread of its own.
            .also { known.answers = known.answers + (song.url to it) }
    }

    /** Of the same song as a small file and as a lossless one, the one the user prefers. */
    private fun List<AudioTrack>.best(lossless: Boolean): AudioTrack? = firstOrNull { it.lossless == lossless } ?: firstOrNull()

    fun inCloud(url: String): AudioTrack? = song(url)?.let(::inCloud)

    /** The song as a player of sound can play it; null when nobody has it, as far as they could be asked. */
    suspend fun sound(song: AudioTrack): AudioTrack? = find(song, everywhere = true) {}

    /** As [sound], but throws [NotAsked] when it wasn't found and not all of them could be asked. */
    suspend fun soundForSure(song: AudioTrack): AudioTrack? {
        var missed = false
        return find(song, everywhere = false) { missed = true } ?: if (missed) throw NotAsked() else null
    }

    /** Asks the one source that [soundForSure] leaves out, as it only answers now and then. */
    suspend fun onOpenverse(song: AudioTrack): AudioTrack? {
        if (song.artist.isBlank()) return null
        val answer = try {
            withTimeoutOrNull(Patience) { MediaCatalog.openverseSongs(freeQuery(song)) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        return (answer ?: throw NotAsked()).best(song)
    }

    private fun freeQuery(song: AudioTrack) = "${withoutNotes(song.artist)} ${withoutNotes(song.title)}"

    private fun List<AudioTrack>.best(song: AudioTrack): AudioTrack? = filter(Wanted(song)::matches).best(MediaRepository.library.value.lossless)

    private suspend fun find(song: AudioTrack, everywhere: Boolean, onMissed: () -> Unit): AudioTrack? {
        if (cloudIsLoading()) {
            CloudLibraryRepository.ensureLoaded()
            withTimeoutOrNull(Patience) { CloudLibraryRepository.uiState.first { it.isLoaded && !it.isRefreshing } } ?: onMissed()
        }
        return inCloud(song) ?: coroutineScope {
            // Asked at the same time, so that a song nobody has does not wait for both.
            val free = async { freely(song, everywhere, onMissed) }
            withAddon(song, onMissed)?.also { free.cancel() } ?: free.await()
        }
    }

    /** Where the song at [url] plays now. */
    suspend fun link(url: String): String {
        val found = song(url)?.let { sound(it) } ?: throw TrackUnavailable("Nobody has it")
        return when {
            found.url.startsWith("${CloudAudio.Scheme}://") -> CloudAudio.link(found.url)
            found.url.startsWith("${EclipseAddons.Scheme}://") -> MediaCatalog.addons.link(found.url)
            else -> found.url
        }
    }

    private suspend fun withAddon(song: AudioTrack, onMissed: () -> Unit): AudioTrack? {
        val wanted = Wanted(song)
        return songAddons().firstNotNullOfOrNull { addon ->
            try {
                val answer = withTimeoutOrNull(Patience) { MediaCatalog.search(addon, "${song.artist} ${song.title}".trim()) }
                if (answer == null) onMissed()
                answer?.firstOrNull()?.songs?.firstOrNull(wanted::matches)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onMissed()
                null
            }
        }
    }

    /** Its maker lets anyone play it. */
    private suspend fun freely(song: AudioTrack, everywhere: Boolean, onMissed: () -> Unit): AudioTrack? = try {
        // Without a maker, any song of that name would do.
        if (song.artist.isBlank()) null
        else {
            val query = freeQuery(song)
            // A slow source is left out, not the answers of the others.
            val answer = if (everywhere) MediaCatalog.freeSongs(query, Patience, onMissed) else MediaCatalog.openSongs(query, Patience, onMissed)
            answer.best(song)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        onMissed()
        null
    }

    private fun songAddons() = MediaRepository.library.value.addons.filter { !it.books }

    private fun cloudIsLoading(): Boolean {
        val settings = DebridSettingsRepository.snapshot()
        val connected = settings.cloudLibraryEnabled && DebridProviders.configuredServices(settings).any { it.provider.supports(DebridProviderCapability.CloudLibrary) }
        return connected && !CloudLibraryRepository.uiState.value.isLoaded
    }

    private fun song(url: String): AudioTrack? {
        val (title, artist, length) = url.removePrefix("$CatalogSongScheme://").split('/').map { it.decodeURLPart() }.takeIf { it.size == 3 } ?: return null
        return AudioTrack("", title, artist, url, durationMs = length.toLongOrNull() ?: 0)
    }

    private val Patience = 6.seconds
}

/** Names are written in many ways, so only the words count: "Slow Tide (feat. Juno) [2019 Remaster]" is "slow tide". */
internal class Wanted(song: AudioTrack) {
    val title = words(song.title)
    private val artist = words(song.artist)
    private val durationMs = song.durationMs

    /** What [matches] has at least one of in common: the title, or all words when a file is named after both. */
    val names: List<List<String>> get() = setOf(title, (title + artist).distinct().sorted()).toList()

    fun matches(other: AudioTrack): Boolean {
        val otherTitle = words(other.title)
        val otherArtist = words(other.artist)
        if (title.isEmpty()) return false
        // A live version, or the one from a film, tends to differ by more.
        if (durationMs > 0 && other.durationMs > 0 && abs(durationMs - other.durationMs) > MostApartMs) return false
        val sameArtist = artist.isEmpty() || otherArtist.isNotEmpty() && (artist.containsAll(otherArtist) || otherArtist.containsAll(artist))
        if (sameArtist && title == otherTitle) return true
        // Files are often named after both, with nothing to tell which is which.
        return artist.isNotEmpty() && (otherTitle + otherArtist).toSet() == (title + artist).toSet()
    }

    private companion object {
        const val MostApartMs = 15_000L
    }
}

/** The words of a name in small letters, without accents and what is only a note on it. */
internal fun words(name: String): List<String> = name.lowercase().replace(Notes, " ").replace(Featured, " ").replace("&", " ").replace("'", "").replace("’", "")
    .map { Plain[it] ?: it }.joinToString("").split(NoWord).filter { it.isNotEmpty() && it != "and" && it != "the" }.ifEmpty { listOf(name.trim().lowercase()).filter(String::isNotEmpty) }

/** The name as it is looked for: "Slow Tide (feat. Juno) [2019 Remaster]" is "Slow Tide". */
internal fun withoutNotes(name: String): String = name.replace(Notes, " ").replace(Featured, " ").trim().ifEmpty { name }

private val Notes = Regex("[(\\[](?:feat|ft|featuring|with|prod|explicit|clean|official|lyric|audio|hd|hq|from |bonus|deluxe|album version|single version|radio edit)[^)\\]]*[)\\]]|[(\\[][^)\\]]*(?:remaster|anniversary|deluxe|edition)[^)\\]]*[)\\]]| - [^-]*remaster[^-]*$")
private val Featured = Regex("\\s(?:feat\\.?|ft\\.?|featuring)\\s.*$")
private val NoWord = Regex("[^\\p{L}\\p{N}]+")
private val Plain = "àáâãäåèéêëìíîïòóôõöùúûüçñýÿάέήίόύώϊϋΐΰς".zip("aaaaaaeeeeiiiiooooouuuucnyyαεηιουωιυιυσ").toMap()
