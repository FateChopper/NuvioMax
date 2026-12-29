package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.App
import com.nuvio.app.features.themestore.SkinRepository
import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.features.updater.AndroidAppUpdaterPlatform
import com.nuvio.app.foldable.FoldProfileStorage
import com.nuvio.app.foldable.screens.FixtureAddon
import com.nuvio.app.foldable.screens.FoldDevice
import com.nuvio.app.foldable.screens.FoldWindow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.absoluteValue
import kotlin.test.assertTrue

/** The saved library on a Z Fold inner screen: book (vertical hinge at x = 420 dp) and tabletop (y = 420 dp). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
class LibraryHingeTest {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun `a flung library row comes to rest with no poster on the hinge`() = library(
        device = FoldDevice.FoldInnerBook,
        layout = LibraryLayoutMode.SHELVES,
    ) { titles ->
        val shown = titles.first { postersOf(it).isNotEmpty() }
        compose.onAllNodesWithContentDescription(shown)[0]
            .performTouchInput { swipeLeft(startX = right, endX = left, durationMillis = 120) }
        advance(SETTLE_MS)

        val onHinge = titles.flatMap(::postersOf).filter { it.left < HINGE && it.right > HINGE }
        assertTrue(onHinge.isEmpty(), "Posters on the hinge: $onHinge")
    }

    @Test
    fun `in tabletop the first grid row starts below the hinge`() = library(
        device = FoldDevice.FoldInnerTabletop,
        layout = LibraryLayoutMode.GRID,
    ) { titles ->
        val firstRowTop = titles.flatMap(::postersOf).minOf { it.top }
        assertTrue(firstRowTop >= HINGE, "The first grid row must start below the hinge, was at $firstRowTop")
    }

    @Test
    fun `beside a bar at the side a list and its preview keep to their halves`() = library(
        device = FoldDevice.FoldInnerBook,
        layout = LibraryLayoutMode.LIST,
        skin = "uploads/Light",
    ) { titles ->
        val parts = (titles + "View details").flatMap { text ->
            val nodes = compose.onAllNodesWithText(text)
            List(nodes.fetchSemanticsNodes().size) { nodes[it].getBoundsInRoot() }
        } + titles.flatMap(::postersOf)
        assertTrue(parts.any { it.right <= HINGE } && parts.any { it.left >= HINGE }, "Both halves are in use: $parts")
        val onHinge = parts.filter { it.left < HINGE && it.right > HINGE }
        assertTrue(onHinge.isEmpty(), "On the hinge: $onHinge")
    }

    @Test
    fun `beside a bar at the side a grid fills the page up to its margin`() = library(
        device = FoldDevice.FoldInnerBook,
        layout = LibraryLayoutMode.GRID,
        skin = "tonal/Light",
    ) { titles ->
        val posters = titles.flatMap(::postersOf)
        assertTrue((posters.maxOf { it.right } - (HINGE * 2 - 16.dp)).value.absoluteValue < 2f, "The last poster must end at the margin: $posters")
        assertTrue(posters.none { it.left < HINGE && it.right > HINGE }, "On the hinge: $posters")
        val first = posters.filter { it.top == posters.minOf { poster -> poster.top } }
        assertTrue(first.count { it.left >= HINGE } > first.count { it.right <= HINGE }, "The wider side holds more: $first")
    }

    private fun postersOf(title: String): List<DpRect> {
        val nodes = compose.onAllNodesWithContentDescription(title)
        return List(nodes.fetchSemanticsNodes().size) { nodes[it].getBoundsInRoot() }
    }

    /** Opens the Library tab on [device] with the fixture titles saved in [layout], then runs [check]. */
    private fun library(device: FoldDevice, layout: LibraryLayoutMode, skin: String? = null, check: FoldWindow.(titles: List<String>) -> Unit) =
        FixtureAddon().use { fixtures ->
            val saved = fixtures.libraryItems()
            saved.forEach(LibraryRepository::save)
            LibraryDisplaySettingsRepository.setLayoutMode(layout)
            FoldProfileStorage.initialize(RuntimeEnvironment.getApplication())
            SkinRepository.apply(Skins.decode(skin))
            try {
                FoldWindow(compose, publisher, device).use {
                    AndroidAppUpdaterPlatform.initialize(RuntimeEnvironment.getApplication())
                    it.show { App(bypassAppGate = true) }
                    it.advance(SETTLE_MS)
                    it.tap(LIBRARY)
                    it.advance(SETTLE_MS)
                    it.check(saved.map(LibraryItem::name))
                }
            } finally {
                LibraryDisplaySettingsRepository.setLayoutMode(null)
                SkinRepository.apply(Skins.decode(null))
                saved.forEach { LibraryRepository.remove(it.id) }
            }
        }

    private companion object {
        val HINGE = 420.dp
        const val LIBRARY = "Library"
        const val SETTLE_MS = 3_000L
    }
}
