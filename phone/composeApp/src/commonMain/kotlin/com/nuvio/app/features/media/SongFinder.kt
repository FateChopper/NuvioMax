package com.nuvio.app.features.media

import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.supports
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds

/** Finds where a song of the catalogue plays: in the user's own cloud, with one of their addons, or on YouTube. */
internal object SongFinder {
    private var cloudSongs: Pair<CloudLibraryUiState, List<AudioTrack>>? = null

    /** The same song in the cloud, as far as the cloud's list is loaded. */
    fun inCloud(song: AudioTrack): AudioTrack? {
        val cloud = CloudLibraryRepository.uiState.value
        val songs = cloudSongs?.takeIf { it.first === cloud }?.second ?: cloud.songs().also { cloudSongs = cloud to it }
        val wanted = Wanted(song)
        return songs.firstOrNull(wanted::matches)
    }

    fun inCloud(url: String): AudioTrack? = song(url)?.let(::inCloud)

    /** Whether asking takes a moment, because the cloud's list is not there yet or an addon has to answer. */
    fun mustAsk(song: AudioTrack): Boolean = inCloud(song) == null && (cloudIsLoading() || songAddons().isNotEmpty())

    /** The song as a player of sound can play it; null when only YouTube is left. */
    suspend fun sound(song: AudioTrack): AudioTrack? {
        if (cloudIsLoading()) {
            CloudLibraryRepository.ensureLoaded()
            withTimeoutOrNull(Patience) { CloudLibraryRepository.uiState.first { it.isLoaded && !it.isRefreshing } }
        }
        return inCloud(song) ?: withAddon(song)
    }

    /** Where the song at [url] plays now. */
    suspend fun link(url: String): String {
        val found = song(url)?.let { sound(it) } ?: throw TrackUnavailable("Not in the cloud, and no addon has it")
        return when {
            found.url.startsWith("${CloudAudio.Scheme}://") -> CloudAudio.link(found.url)
            found.url.startsWith("${EclipseAddons.Scheme}://") -> MediaCatalog.addons.link(found.url)
            else -> found.url
        }
    }

    /** Videos of the song, the likeliest first. */
    suspend fun videos(song: AudioTrack): List<String> = bestVideos(song, MediaCatalog.youTube("${song.artist} ${song.title}".trim()))

    private suspend fun withAddon(song: AudioTrack): AudioTrack? {
        val wanted = Wanted(song)
        return songAddons().firstNotNullOfOrNull { addon ->
            try {
                withTimeoutOrNull(Patience) { MediaCatalog.search(addon, "${song.artist} ${song.title}".trim()) }?.firstOrNull()?.songs?.firstOrNull(wanted::matches)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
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
    private val title = words(song.title)
    private val artist = words(song.artist)
    private val durationMs = song.durationMs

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

private val Notes = Regex("[(\\[](?:feat|ft|featuring|with|prod|explicit|clean|official|lyric|audio|hd|hq|from |bonus|deluxe|album version|single version|radio edit)[^)\\]]*[)\\]]|[(\\[][^)\\]]*(?:remaster|anniversary|deluxe|edition)[^)\\]]*[)\\]]| - [^-]*remaster[^-]*$")
private val Featured = Regex("\\s(?:feat\\.?|ft\\.?|featuring)\\s.*$")
private val NoWord = Regex("[^\\p{L}\\p{N}]+")
private val Plain = "àáâãäåèéêëìíîïòóôõöùúûüçñýÿάέήίόύώϊϋΐΰς".zip("aaaaaaeeeeiiiiooooouuuucnyyαεηιουωιυιυσ").toMap()

/** Of [found], first what is as long as the song and is not another version of it. */
internal fun bestVideos(song: AudioTrack, found: List<AudioTrack>): List<String> {
    val own = words(song.title)
    return found.withIndex().sortedBy { (place, video) ->
        val apart = if (song.durationMs > 0) abs(video.durationMs - song.durationMs) else 0
        val length = if (apart <= 4_000) 0 else if (apart <= 20_000) 10 else 25
        val title = words(video.title)
        val other = if (title.any { it in OtherVersions && it !in own }) 30 else 0
        val named = if (title.containsAll(own)) 0 else 40
        place + length + other + named
    }.mapNotNull { it.value.youTubeId }.take(MostVideos)
}

private val OtherVersions = setOf("live", "cover", "karaoke", "instrumental", "remix", "reaction", "slowed", "sped", "tutorial", "nightcore", "8d", "loop", "hour")
private const val MostVideos = 4
