package com.nuvio.app.foldable.screens

import android.app.Application
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.home.personal.PersonalRowsSource
import com.nuvio.app.features.home.personal.isPersonalKey
import com.nuvio.app.features.home.personal.ChartSlot
import com.nuvio.app.features.home.personal.PersonalSlot
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.WatchedRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Home fills itself from what was watched and saved, with only addons and no TMDB key. Writes `personal-*.png`. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalHomeTest(private val device: FoldDevice) {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val watched = WatchedItem("fx-m5", "movie", "Northbound Static", releaseInfo = "2021", markedAtEpochMs = 1_000)
    private val saved = fixtures.libraryItems().filter { it.id == "fx-m6" || it.id == "fx-m2" }

    @After
    fun reset() {
        PersonalRowsSource.stop()
        WatchedRepository.unmarkWatched(watched)
        saved.forEach { LibraryRepository.remove(it.id) }
        AddonRepository.removeAddon(fixtures.genresManifestUrl)
        HomeRepository.setPersonalSections(emptyList())
        HomeCatalogSettingsRepository.clearLocalState()
    }

    @Test
    fun home() = FoldWindow(compose, publisher, device).use { window ->
        initializeAppPlatforms()
        installFixtureAddon()
        runBlocking { AddonRepository.addAddon(fixtures.genresManifestUrl) }
        saved.forEach(LibraryRepository::save)
        WatchedRepository.markWatched(watched)
        window.showApp()
        window.advanceUntil { HomeRepository.personalSections.value.any { it.key == PersonalSlot.BecauseLatest.key } }
        val rows = HomeRepository.personalSections.value.associateBy { it.key }
        assertEquals("Because you watched Northbound Static", rows.getValue(PersonalSlot.BecauseLatest.key).title)
        assertEquals(saved.map { it.id }.toSet(), rows.getValue(PersonalSlot.Watchlist.key).items.map { it.id }.toSet())
        assertTrue(rows.values.none { row -> row.items.any { it.id == watched.id } }, "a watched title is suggested")
        window.scrollTo("Because you watched Northbound Static")
        window.advance(800)
        window.settleImages()
        window.capture("personal-home")
    }

    /** Someone new without a TMDB key: the rows for everyone, filled from the addon, and none of the addon's own. */
    @Test
    fun charts() = FoldWindow(compose, publisher, device).use { window ->
        initializeAppPlatforms()
        installFixtureAddon()
        runBlocking { AddonRepository.addAddon(fixtures.genresManifestUrl) }
        window.showApp()
        window.advanceUntil { HomeRepository.personalSections.value.any { it.key == ChartSlot.Genre.key } }
        window.advanceUntil { HomeRepository.uiState.value.heroItems.isNotEmpty() }
        window.advance(2_000)
        window.settleImages()
        window.capture("personal-charts-top")
        val items = HomeCatalogSettingsRepository.uiState.value.items
        assertTrue(items.isNotEmpty() && items.all { it.isCollection || isPersonalKey(it.key) }, "a row of an addon is on Home")
        window.scrollTo("Popular movies")
        window.advance(800)
        window.settleImages()
        window.capture("personal-charts")
    }

    /** Started with every collection switched off, the big picture shows titles of the rows that are left. */
    @Test
    fun heroWithoutCollections() = FoldWindow(compose, publisher, device).use { window ->
        window.showApp()
        window.advanceUntil { HomeRepository.personalSections.value.isNotEmpty() }
        HomeCatalogSettingsRepository.uiState.value.items.filter { it.isCollection }.forEach { HomeCatalogSettingsRepository.setEnabled(it.key, false) }
        val made = HomeRepository.personalSections.value
        HomeRepository.clear() // as when the app starts the next time
        HomeRepository.setPersonalSections(made)
        HomeRepository.applyCurrentSettings()
        window.advanceUntil { HomeRepository.uiState.value.heroItems.isNotEmpty() }
        val rows = made.flatMap { row -> row.items.map { it.id } }
        assertTrue(HomeRepository.uiState.value.heroItems.all { it.id in rows }, "the big picture shows a title of no row")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun devices() = listOf(FoldDevice.FoldInnerFlat, FoldDevice.FoldCover)
    }
}
