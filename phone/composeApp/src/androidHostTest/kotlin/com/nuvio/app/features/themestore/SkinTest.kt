package com.nuvio.app.features.themestore

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.nuvio.app.core.storage.AccountDefaultsWipeKeys
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.foldable.FoldProfileStorage
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkinContrastTest {
    @Test
    fun `text and buttons can be read in every version of every theme`() {
        val weak = Skins.all.flatMap { skin ->
            skin.palettes.flatMap { palette ->
                val pages = listOf("background" to palette.background, "far background" to palette.backgroundEnd, "surface" to palette.surface, "card" to palette.card)
                val inks = listOf("ink" to palette.ink, "soft ink" to palette.inkSoft)
                val pairs = pages.flatMap { page -> inks.map { ink -> "${ink.first} on ${page.first}" to contrast(ink.second, page.second) } } +
                    ("button text" to contrast(palette.onAccent, palette.accent))
                pairs.filter { it.second < 4.5f }.map { "${skin.name} ${palette.name}: ${it.first} is ${it.second}:1" }
            }
        }
        assertEquals(emptyList(), weak)
    }

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }
}

class SkinsTest {
    @Test
    fun `every choice is read back as it was stored`() = Skins.all.forEach { skin ->
        (skin.palettes.ifEmpty { listOf(null) }).forEach { palette ->
            val choice = SkinChoice(skin, palette)
            assertEquals(choice, Skins.decode(Skins.encode(choice)))
        }
    }

    @Test
    fun `a theme can be light or dark as the device is`() {
        val auto = Skins.decode("plaza/auto")
        assertEquals(auto, Skins.decode(Skins.encode(auto)))
        assertEquals("Daylight", auto.on(darkDevice = false).palette?.name)
        assertEquals("Night", auto.on(darkDevice = true).palette?.name)
        assertEquals(false, Skins.decode("binge-night/auto").followsDevice, "one version only")
    }

    @Test
    fun `every theme has a name of our own to fall back on`() {
        listOf(true, false).forEach { afterServices ->
            assertEquals(Skins.all.size, Skins.all.map { SkinNames.of(it.id, afterServices) }.toSet().size)
        }
    }

    @Test
    fun `an unknown theme is Nuvio and an unknown version is the first`() {
        assertEquals(Skins.Nuvio, Skins.decode(null).skin)
        assertEquals(Skins.Nuvio, Skins.decode("gone/Blue").skin)
        assertEquals(Skins.Plaza.palettes.first(), Skins.decode("plaza/Gone").palette)
        assertEquals(Skins.Plaza.palettes.first(), Skins.decode("plaza").palette)
    }

    @Test
    fun `no two themes share an id, a Home or a way to navigate`() {
        listOf<(Skin) -> Any>(Skin::id, Skin::name, Skin::home, Skin::navigation).forEach { part ->
            assertEquals(Skins.all.size, Skins.all.map(part).toSet().size)
        }
    }

    @Test
    fun `a light theme has a dark version for title pages`() = Skins.all.flatMap { skin -> skin.palettes.map { SkinChoice(skin, it) } }.forEach {
        assertEquals(false, assertNotNull(it.dark().palette).light)
        assertEquals(it.skin, it.dark().skin)
    }
}

class MetroBlocksTest {
    @Test
    fun `every title has a tile and no row has a hole in it`() {
        for (across in 1..3) for (count in across..40) {
            val blocks = metroBlocks(count, across)
            assertEquals(count, blocks.sumOf { it.places.size }, "$count titles, $across across")
            assertEquals(0, blocks.size % across, "$count titles, $across across")
        }
    }

    @Test
    fun `the tiles of a block fill it once`() = MetroBlock.entries.forEach { block ->
        val filled = block.places.flatMap { place -> (0 until place.wide).flatMap { x -> (0 until place.high).map { y -> place.x + x to place.y + y } } }
        assertEquals(4 * block.rows, filled.size)
        assertEquals(filled.size, filled.toSet().size)
    }
}

class SkinTileGroupsTest {
    private val film = MetaPreview(id = "a", type = "movie", name = "A", releaseInfo = "2024", genres = listOf("Drama", "Crime", "War"))
    private val section = HomeCatalogSection("k", "Films", "", "Addon", CatalogTarget.Addon("url", "movie", "c"), listOf(film))
    private val started = ContinueWatchingItem(
        parentMetaId = "s", parentMetaType = "series", videoId = "s:1:2", title = "S", subtitle = "S1 E2", imageUrl = "still", poster = "poster",
        resumePositionMs = 1, durationMs = 2, progressFraction = 0.5f,
    )

    @Test
    fun `what to resume comes first, and empty rows are left out`() {
        val state = SkinHomeState(
            resume = listOf(started),
            shelves = listOf(SkinFolders("empty", Collection("c", "Empty")), SkinTitles("k", section, listOf(film), opensAll = true)),
            onShelf = {},
        )
        val groups = state.tileGroups("Resume", "Next", "All")
        assertEquals(listOf("Resume", "Films"), groups.map { it.title })
        assertEquals("poster", groups[0].tiles.single().art, "the show's art, not a still that can give the episode away")
        assertEquals(0.5f, groups[0].tiles.single().progress)
        assertEquals(listOf("A", "All"), groups[1].tiles.map { it.title })
        assertEquals("2024  ·  Drama, Crime", groups[1].tiles.first().detail)
        assertTrue(groups[1].tiles.last().opensAll)
    }

    @Test
    fun `duplicate hero and progress entries do not share a key in a pager or row`() {
        val first = started.copy(parentMetaId = "ab", videoId = "c")
        val another = started.copy(parentMetaId = "a", videoId = "bc")
        val episode = first.copy(videoId = "d", seasonNumber = 1, episodeNumber = 3)
        val state = SkinHomeState(
            heroes = listOf(film, film.copy(name = "Other provider"), film.copy(type = "series")),
            resume = listOf(first, first, another, episode),
            upcoming = listOf(episode, episode),
        )
        assertEquals(listOf("movie", "series"), state.heroes.map { it.type })
        assertEquals(listOf(first, another, episode), state.resume)
        assertEquals(listOf(episode), state.upcoming)
        val tiles = state.tileGroups("Resume", "Next", "All").first().tiles
        assertEquals(3, tiles.map { it.key }.distinct().size)
        assertEquals(state.resume.map { it.skinKey() }, tiles.map { it.key })
    }

    @Test
    fun `a catalog shown whole has no tile for the rest`() {
        val state = SkinHomeState(shelves = listOf(SkinTitles("k", section, listOf(film), opensAll = false)), onShelf = {})
        assertEquals(listOf("A"), state.tileGroups("", "", "All").single().tiles.map { it.title })
    }

    @Test
    fun `a title a catalog lists twice gets one tile`() {
        val state = SkinHomeState(shelves = listOf(SkinTitles("k", section, listOf(film, film), opensAll = false)))
        assertEquals(listOf("A"), state.tileGroups("", "", "All").single().tiles.map { it.title })
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SkinRepositoryTest {
    private val preferences = RuntimeEnvironment.getApplication().getSharedPreferences("nuvio_fold_profile", 0)

    @BeforeTest
    fun initialize() = FoldProfileStorage.initialize(RuntimeEnvironment.getApplication())

    @AfterTest
    fun clear() {
        preferences.edit().clear().commit()
        SkinRepository.clearLocalState()
    }

    @Test
    fun `trying themes on stores nothing until one is kept`() {
        val plaza = Skins.decode("plaza")
        SkinRepository.apply(plaza)
        SkinRepository.startTrying()
        SkinRepository.tryOn(Skins.decode("channels"))
        SkinRepository.goBack()
        assertEquals(plaza, SkinRepository.choice.value)
        SkinRepository.startTrying()
        SkinRepository.tryOn(Skins.decode("channels"))
        SkinRepository.load()
        assertEquals(plaza, SkinRepository.choice.value, "a try is over when the profile loads")
        SkinRepository.startTrying()
        SkinRepository.tryOn(Skins.decode("channels"))
        SkinRepository.keep()
        SkinRepository.load()
        assertEquals(Skins.Channels, SkinRepository.choice.value.skin)
    }

    @Test
    fun `a surprise is always another theme and is only tried on`() {
        SkinRepository.apply(Skins.decode("plaza"))
        SkinRepository.startTrying()
        repeat(60) {
            val last = SkinRepository.choice.value.skin
            SkinRepository.tryAny()
            assertTrue(SkinRepository.choice.value.skin != last)
        }
        SkinRepository.goBack()
        assertEquals(Skins.Plaza, SkinRepository.choice.value.skin)
    }

    @Test
    fun `a new profile doesn't get the theme of a deleted one`() {
        val profile = ProfileRepository.activeProfileId
        SkinRepository.apply(Skins.decode("plaza"))
        SkinRepository.forgetProfile(profile)
        SkinRepository.load(profile)
        assertEquals(Skins.Nuvio, SkinRepository.choice.value.skin)
    }

    @Test
    fun `each profile wears its own theme`() {
        val mine = ProfileRepository.activeProfileId
        val black = SkinChoice(Skins.Handheld, Skins.Handheld.palettes.last())
        SkinRepository.apply(black)
        SkinRepository.load(mine + 1)
        assertEquals(Skins.Nuvio, SkinRepository.choice.value.skin)
        SkinRepository.load(mine)
        assertEquals(black, SkinRepository.choice.value)
    }

    @Test
    fun `the first launch asks once on a device, whoever answers`() {
        SkinRepository.load()
        assertTrue(SkinRepository.asksFirst.value)
        SkinRepository.pickFirst(Skins.decode(null))
        SkinRepository.load(ProfileRepository.activeProfileId + 1)
        assertEquals(false, SkinRepository.asksFirst.value)
        assertTrue(preferences.all.keys.all { it in AccountDefaultsWipeKeys.keys(1) })
    }

    @Test
    fun `Nuvio stores nothing, and signing out wipes the rest`() {
        SkinRepository.apply(Skins.decode("plaza"))
        val key = preferences.all.keys.single()
        assertTrue(key in AccountDefaultsWipeKeys.keys(ProfileRepository.activeProfileId), "$key is not wiped on iOS")
        SkinRepository.apply(Skins.decode(null))
        assertNull(preferences.all[key])
    }
}
