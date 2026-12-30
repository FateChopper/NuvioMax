package com.nuvio.app.foldable

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.window.layout.FoldingFeature.Orientation
import androidx.window.layout.FoldingFeature.State
import androidx.window.testing.layout.FoldingFeature
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.components.TabletDetailHero
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeHeroPlace
import com.nuvio.app.features.home.components.HomeHeroSection
import com.nuvio.app.features.home.components.HomePostureLayout
import com.nuvio.app.foldable.details.FoldHeroTrailer
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A pane that ends at the window's foot keeps what can be tapped above Back, Home and Recents, 48 dp high here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w840dp-h900dp-mdpi")
class PaneAboveSystemButtonsTest {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a title's buttons beside its sections`() {
        showTitle(systemButtons = 48)

        assertTrue(actionsBottom() <= FOOT - 48.dp, "The buttons end at ${actionsBottom()}")
    }

    @Test
    fun `without them the title's buttons stay where they were`() {
        showTitle(systemButtons = 0)

        assertEquals(FOOT - 32.dp, actionsBottom())
    }

    @Test
    fun `the banner's buttons beside Home's rows`() {
        show(State.HALF_OPENED, systemButtons = 48) {
            HomePostureLayout(
                place = HomeHeroPlace.StartPane,
                width = 840.dp,
                hero = { fillPane -> HomeHeroSection(items = Banner, fillPane = fillPane, onItemActions = {}, onItemClick = {}) },
                rows = {},
            )
        }

        val taps = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes()
        assertTrue(taps.isNotEmpty())
        val lowest = taps.maxOf { it.boundsInRoot.bottom }
        assertTrue(lowest <= FOOT.value - 48f, "The lowest button ends at $lowest")
    }

    private fun actionsBottom(): Dp = compose.onNodeWithTag(ACTIONS).getUnclippedBoundsInRoot().bottom

    private fun showTitle(systemButtons: Int) = show(State.FLAT, systemButtons) {
        FoldDetailsLayout(
            onBackdrop = false,
            hero = { modifier ->
                TabletDetailHero(
                    meta = MetaDetails(id = "tt1", type = "movie", name = "Halfway"),
                    showOverview = true,
                    showOverallRatings = false,
                    isMdbListActive = false,
                    horizontalPadding = 32.dp,
                    art = { _, _, _ -> },
                    trailer = FoldHeroTrailer(null, null, false, true, { false }, {}, {}, {}),
                    actions = { Box(Modifier.size(200.dp, 56.dp).testTag(ACTIONS)) },
                    toWindowEnd = true,
                    modifier = modifier,
                )
            },
            fallbackStartWidth = 378.dp,
        ) {}
    }

    private fun show(state: State, systemButtons: Int, content: @Composable () -> Unit) {
        compose.setContent { NuvioTheme { ProvideFoldPosture { Box(Modifier.fillMaxSize()) { content() } } } }
        compose.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, systemButtons)).build()
            ViewCompat.dispatchApplyWindowInsets(compose.activity.window.decorView, insets)
        }
        val feature = FoldingFeature(compose.activity, size = 20, state = state, orientation = Orientation.VERTICAL)
        publisher.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(feature)))
        compose.waitForIdle()
    }

    private companion object {
        const val ACTIONS = "actions"
        val FOOT = 900.dp
        val Banner = List(3) { MetaPreview(id = "hero-$it", type = "movie", name = "Hero $it") }
    }
}
