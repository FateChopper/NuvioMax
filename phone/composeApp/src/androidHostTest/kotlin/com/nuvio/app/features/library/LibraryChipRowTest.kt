package com.nuvio.app.features.library

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature.Orientation
import androidx.window.layout.FoldingFeature.State
import androidx.window.testing.layout.FoldingFeature
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.foldable.HingeClearance
import com.nuvio.app.foldable.ProvideFoldPosture
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryChipRowTest {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** The cover: one line that runs on past the edge. */
    @Test
    @Config(qualifiers = "w900dp-h900dp-mdpi")
    fun `on the cover the filters are one line that scrolls`() {
        showControls { Box(Modifier.width(360.dp)) { Controls() } }

        assertOneEvenLine()
        assertEquals(16f, chip(Chips.first()).left, absoluteTolerance = 1f)
        compose.onAllNodes(scrolling).assertCountEquals(1)
        compose.onAllNodes(scrolling)[0].performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> scrollBy(10_000f, 0f) }
        compose.onAllNodes(scrolling).assertCountEquals(0)
        assertEquals(344f, chip(Chips.last()).right, absoluteTolerance = 1f)
    }

    @Test
    @Config(qualifiers = "w900dp-h900dp-mdpi")
    fun `on the inner screen every filter is in view`() {
        showControls { Box(Modifier.width(752.dp)) { Controls() } }

        assertOneEvenLine()
        compose.onAllNodes(scrolling).assertCountEquals(0)
        assertTrue(chip(Chips.last()).right <= 736f)
    }

    /**
     * The Z Fold inner screen (1x density) in book shape, with a 20 dp hinge at x = 410–430 dp, and the controls after
     * the 88 dp rail. No chip comes closer than [HingeClearance] to the hinge.
     */
    @Test
    @Config(qualifiers = "w840dp-h900dp-mdpi")
    fun `in book shape no filter lies on the hinge`() {
        var start by mutableStateOf(0.dp)
        showControls {
            ProvideFoldPosture {
                Box(Modifier.padding(start = start)) { Controls() }
            }
        }
        val hinge = FoldingFeature(compose.activity, size = 20, state = State.HALF_OPENED, orientation = Orientation.VERTICAL)
        publisher.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(hinge)))

        // The steps around the rail's 88 dp change which chip would meet the hinge.
        (80..152 step 8).forEach { inset ->
            start = inset.dp
            compose.waitForIdle()
            Chips.map(::chip).forEach { bounds ->
                val clear = bounds.right <= 410f - HingeClearance.value + 1 || bounds.left >= 430f + HingeClearance.value - 1
                assertTrue(clear, "At $inset, $bounds lies on the hinge")
            }
        }
    }

    private fun assertOneEvenLine() {
        val chips = Chips.map(::chip)
        assertEquals(1, chips.map { it.top }.distinct().size)
        chips.zipWithNext { before, after -> assertEquals(8f, after.left - before.right, absoluteTolerance = 1f) }
    }

    /** Where a chip lies, also when it is scrolled out of view. */
    private fun chip(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().let {
        Rect(it.left.value, it.top.value, it.right.value, it.bottom.value)
    }

    private val scrolling = SemanticsMatcher("can scroll forward") { node ->
        val range = node.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)
        range != null && range.value() < range.maxValue()
    }

    private fun showControls(content: @Composable () -> Unit) = compose.setContent(content)

    @Composable
    private fun Controls() {
        NuvioTheme {
            LibrarySavedControls(
                LibraryFilters(
                    projection = LibraryVerticalProjection(
                        availableSections = listOf("Saved", "Favourites").map { LibrarySection(it, it, emptyList()) },
                        selectedSectionKey = "Saved",
                        availableTypes = listOf("movie", "series"),
                        selectedType = null,
                        entries = emptyList(),
                        availableGenres = listOf(LibraryFilterOption("Drama", 3)),
                        selectedGenre = "Drama",
                        availableYears = listOf(LibraryFilterOption("2024", 2)),
                        selectedYear = "2024",
                    ),
                    sortOptions = LibrarySortOption.entries,
                    sortOption = LibrarySortOption.ADDED_DESC,
                    watched = LibraryWatchedFilter.UNWATCHED,
                    onSection = {},
                    onType = {},
                    onGenre = {},
                    onYear = {},
                    onWatched = {},
                    onSort = {},
                ),
            )
        }
    }

    private companion object {
        val Chips = listOf("Drama", "2024", "Unwatched", "Saved", "Favourites")
    }
}
