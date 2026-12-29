package com.nuvio.app.foldable.onscreen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.nuvio.app.features.player.PlayerExtrasRepository
import com.nuvio.app.features.player.PlayerScreenRuntime
import com.nuvio.app.features.player.isAnime
import com.nuvio.app.features.tmdb.TmdbMetadataService
import kotlin.concurrent.Volatile
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/** A copy of what the player shows. */
class FilmPicture(
    /** Red, green, blue and one unused byte for each pixel. */
    val rgba: ByteArray,
    val width: Int,
    val height: Int,
    /** Its values are those of an HDR film. */
    val pq: Boolean,
)

/** Compares faces, on this device only. */
internal interface FaceReader {
    /** Gets the network ready, which downloads it once. False when that isn't possible now. */
    suspend fun prepare(): Boolean

    /** What the face in a photo looks like in numbers, or null when it can't be told. */
    suspend fun learn(photo: String): FloatArray?

    /** Who is in the picture, the surest first, as places in [cast], which holds what [learn] said about each. */
    suspend fun find(picture: FilmPicture, cast: List<List<FloatArray>>): List<Int>

    /** Gives back the memory. */
    fun rest()
}

/** Set once when the Android app starts. Where it is null, a pause names the main cast. */
@Volatile
internal var faceReader: FaceReader? = null

/** So many of the first people are learnt from more than one photo, because films show them at another age. */
private const val Leads = 10
private const val MorePhotos = 2

/** Servers of photos refuse whoever asks for many at once. */
private const val AtOnce = 4

/** The start of a video needs the network and the processor for itself. */
private const val AfterMs = 10_000L

/** The player shows the frame it stopped at a moment after it says that it is paused. */
private const val SettlesMs = 300L

/** Who a paused video names. */
internal data class PeopleShown(val kind: Kind, val people: List<Actor>) {
    enum class Kind { OnScreen, Cast, Voices, OriginalVoices }
}

/** The cast of the video that plays, and who of them is in the picture of a pause. */
@Stable
internal class OnScreen(private val reader: () -> FaceReader? = { faceReader }) {
    private var sources by mutableStateOf<CastSources?>(null)

    /** The short code of the language that is heard, or nothing. */
    var language by mutableStateOf("")
    private var faces by mutableStateOf<List<List<FloatArray>>>(emptyList())
    private var picture by mutableStateOf<FilmPicture?>(null)
    private var seen by mutableStateOf<List<Actor>>(emptyList())

    private val cast by derivedStateOf { sources?.choose(language) ?: TitleCast() }

    val shown: PeopleShown? by derivedStateOf {
        when {
            seen.isNotEmpty() -> PeopleShown(PeopleShown.Kind.OnScreen, seen)
            cast.actors.isEmpty() -> null
            !cast.drawn -> PeopleShown(PeopleShown.Kind.Cast, cast.actors)
            cast.otherLanguage -> PeopleShown(PeopleShown.Kind.OriginalVoices, cast.actors)
            else -> PeopleShown(PeopleShown.Kind.Voices, cast.actors)
        }
    }

    fun forget() {
        sources = null
        faces = emptyList()
        goOn()
    }

    fun goOn() {
        picture = null
        seen = emptyList()
    }

    /** Whether a picture of this pause may name someone. Until the cast is known, it may. */
    val wantsPicture: Boolean get() = reader() != null && (sources == null || !cast.drawn && cast.actors.isNotEmpty())

    /** The picture of a pause, or null when the player gives none. */
    fun pause(picture: FilmPicture?) {
        seen = emptyList()
        this.picture = picture
    }

    /** Gets to know the cast and their faces. */
    suspend fun meet(question: CastQuestion) {
        val found = CastSources.find(question)
        sources = found
        val cast = found.choose("")
        val reader = reader()?.takeIf { !cast.drawn && cast.actors.isNotEmpty() } ?: return
        try {
            if (reader.prepare()) learn(reader, cast)
        } finally {
            reader.rest()
        }
    }

    private suspend fun learn(reader: FaceReader, cast: TitleCast) {
        val known = MutableList(cast.actors.size) { emptyList<FloatArray>() }
        suspend fun learnFrom(photos: List<Pair<Int, String>>) {
            for (some in photos.chunked(AtOnce)) {
                val learnt = coroutineScope { some.map { (at, photo) -> async { at to reader.learn(photo) } }.awaitAll() }
                for ((at, face) in learnt) if (face != null) known[at] += face
            }
            faces = known.toList()
        }
        val visible = cast.actors.withIndex().filter { !it.value.voice }
        // Everyone's first photo comes first, so that a pause soon after the start finds someone too.
        learnFrom(visible.mapNotNull { (at, actor) -> actor.photo?.let { at to it } })
        val more = visible.take(Leads).flatMap { (at, actor) ->
            val photos = actor.tmdbId?.let { TmdbMetadataService.photosOf(it) }.orEmpty().ifEmpty { actor.more }
            photos.filter { it != actor.photo }.take(MorePhotos).map { at to it }
        }
        if (more.isNotEmpty()) learnFrom(more)
    }

    /** Looks at each pause, and again once more faces are known. */
    suspend fun look() = snapshotFlow { picture to faces }.collectLatest { (picture, faces) ->
        if (picture == null || faces.isEmpty()) return@collectLatest
        val reader = reader() ?: return@collectLatest
        val actors = cast.actors
        val found = try {
            reader.find(picture, faces).mapNotNull(actors::getOrNull)
        } finally {
            reader.rest()
        }
        if (this.picture === picture && found.isNotEmpty()) seen = found
    }
}

/** Follows the video of this player for the pause scene. */
@Composable
internal fun PlayerScreenRuntime.rememberOnScreen(): OnScreen {
    val onScreen = remember(this) { OnScreen() }
    val on = !isLiveTv && playerSettingsUiState.pauseOverlayEnabled && PlayerExtrasRepository.value.collect().onScreen
    onScreen.language = shortLanguage((audioTracks.firstOrNull { it.index == selectedAudioIndex } ?: audioTracks.firstOrNull { it.isSelected })?.language)
    LaunchedEffect(onScreen, on, parentMetaId, activeSeasonNumber, activeEpisodeNumber) {
        onScreen.forget()
        if (!on) return@LaunchedEffect
        snapshotFlow { playbackSnapshot.let { !it.isLoading && it.durationMs > 0 && (!it.isPlaying || it.positionMs - initialPositionMs > AfterMs) } }.first { it }
        val meta = playerMeta?.takeIf { it.id == parentMetaId }
        val genres = meta?.genres.orEmpty()
        onScreen.meet(
            CastQuestion(
                id = parentMetaId,
                type = parentMetaType,
                imdbId = meta?.imdbId,
                season = activeSeasonNumber.takeIf { isSeries },
                episode = activeEpisodeNumber.takeIf { isSeries },
                drawn = isAnime(parentMetaId, genres, meta?.country) || genres.any { it.equals("animation", ignoreCase = true) },
                known = meta?.cast.orEmpty(),
            ),
        )
    }
    LaunchedEffect(onScreen, on) { if (on) onScreen.look() }
    LaunchedEffect(onScreen, on) {
        if (!on) return@LaunchedEffect
        // Going to another place while it is paused brings other people.
        snapshotFlow { playbackSnapshot.run { if (!isPlaying && !isLoading && durationMs > 0) positionMs else null } }
            .distinctUntilChanged()
            .collectLatest { stoodAt ->
                onScreen.goOn()
                if (stoodAt == null) return@collectLatest
                delay(SettlesMs)
                if (onScreen.wantsPicture) onScreen.pause(playerController?.copyPicture())
            }
    }
    return onScreen
}
