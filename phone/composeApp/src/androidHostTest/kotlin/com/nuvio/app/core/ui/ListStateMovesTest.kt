@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nuvio.app.core.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.layout.PrefetchRequest
import androidx.compose.foundation.lazy.layout.PrefetchRequestScope
import androidx.compose.foundation.lazy.layout.PrefetchScheduler
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import com.nuvio.app.AppScreenTab
import com.nuvio.app.RootTabHost
import com.nuvio.app.foldable.hinge.rememberMovable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Method
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ListStateMovesTest {
    @Composable
    private fun Rows(state: LazyListState, rows: Int = 40) = LazyColumn(Modifier.fillMaxSize(), state) {
        items(rows) { row -> LazyRow(Modifier.fillMaxWidth().height(200.dp)) { items(20) { Text("$row $it") } } }
    }

    /** Robolectric makes no rows ready ahead by itself, so the test does it, a little at a time. */
    private class ByHand : PrefetchScheduler {
        private val waiting = ArrayDeque<PrefetchRequest>()
        override fun schedulePrefetch(prefetchRequest: PrefetchRequest) { waiting += prefetchRequest }
        var ran = 0
        fun step(nanos: Long) {
            val next = waiting.firstOrNull() ?: return
            ran++
            var left = 2
            if (!with(next) { object : PrefetchRequestScope { override fun availableTimeNanos() = if (left-- > 0) nanos else 0L }.execute() }) waiting.removeFirst()
        }
    }

    /** Kotlin puts an empty "…$annotations" beside it, and Java names the two in any order. */
    private fun Method.isGetter(of: String) = name.startsWith("get$of") && !name.endsWith("annotations")

    /** Hands what makes the rows of this state's list ready to the test, and moves the list so that it starts anew. */
    private fun ScrollableState.use(scheduler: PrefetchScheduler) {
        val prefetch = generateSequence<Class<*>>(javaClass) { it.superclass }.flatMap { it.declaredMethods.asSequence() }.first { it.isGetter("PrefetchState") }.apply { isAccessible = true }.invoke(this)
        val requests = prefetch.javaClass.methods.first { it.isGetter("PrefetchHandleProvider") }.invoke(prefetch) ?: return
        val executor = requests.javaClass.getDeclaredField("executor").apply { isAccessible = true }
        executor.set(requests, scheduler)
        repeat(4) { dispatchRawDelta(if (canScrollForward) 60f else -60f) }
    }

    private fun moves(steps: Int, parked: Boolean, page: @Composable (short: Boolean) -> () -> ScrollableState) = runAndroidComposeUiTest<ComponentActivity> {
        var other by mutableStateOf(false)
        var tab by mutableStateOf(AppScreenTab.Home)
        val byHand = ByHand()
        lateinit var state: () -> ScrollableState
        setContent {
            LookaheadScope {
                RootTabHost(tab) { shown ->
                    if (shown == AppScreenTab.Home) {
                        state = page(other)
                    } else {
                        Text("Settings")
                    }
                }
            }
        }
        repeat(4) {
            waitForIdle()
            runOnUiThread { state().use(byHand) }
            waitForIdle()
            repeat(steps) { runOnUiThread { byHand.step(1_000_000_000L) } }
            if (parked) { runOnUiThread { tab = AppScreenTab.Settings }; waitForIdle() }
            runOnUiThread { other = !other }
            waitForIdle()
            runOnUiThread { tab = AppScreenTab.Home }
        }
        waitForIdle()
        check(steps == 0 || byHand.ran > 0) { "nothing was made ready ahead" }
    }

    private fun every(parked: Boolean, page: @Composable (short: Boolean) -> () -> ScrollableState) {
        val lost = (0..12).mapNotNull { steps -> runCatching { moves(steps, parked, page) }.exceptionOrNull()?.let { "$steps: " + generateSequence(it) { e -> e.cause }.last() } }
        check(lost.isEmpty()) { lost.joinToString("\n") }
    }

    /** One of two pages, each with a list of its own that [list] draws with the state of both. */
    @Composable
    private fun Either(short: Boolean, list: @Composable (Int) -> Unit) = if (short) {
        Box(Modifier.fillMaxSize()) { BoxWithConstraints(Modifier.fillMaxSize()) { list(3) } }
    } else {
        BoxWithConstraints(Modifier.fillMaxSize()) { rememberMovable { list(40) }() }
    }

    private val shelves: @Composable (Boolean) -> () -> ScrollableState = { short ->
        val state = rememberShelfState()
        Either(short) { Rows(state, it) }
        ({ state })
    }

    private val posters: @Composable (Boolean) -> () -> ScrollableState = { short ->
        val state = rememberPosterGridState()
        Either(short) { count -> LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), state) { items(count * 3) { Text("$it", Modifier.height(200.dp)) } } }
        ({ state })
    }

    /** A row of large titles, of which the short page has fewer and shows them smaller. */
    private val titles: @Composable (Boolean) -> () -> ScrollableState = { short ->
        val count = rememberUpdatedState(if (short) 3 else 40)
        val pages = rememberMovingPages { count.value }
        val shown = remember { arrayOfNulls<PagerState>(1) }
        Either(short) {
            val state = pages.here().also { shown[0] = it }
            HorizontalPager(state, Modifier.fillMaxSize(), PaddingValues(horizontal = if (short) 90.dp else 0.dp), beyondViewportPageCount = 1) { page -> Text("$page") }
        }
        ({ shown[0]!! })
    }

    @Test fun `rows on screen go to another list`() = every(parked = false, shelves)
    @Test fun `rows behind another tab go to another list`() = every(parked = true, shelves)
    @Test fun `a page of posters goes to another grid`() = every(parked = false, posters)
    @Test fun `another row of large titles starts at the page the last one was at`() = runAndroidComposeUiTest<ComponentActivity> {
        var short by mutableStateOf(false)
        lateinit var pages: MovingPages
        setContent {
            pages = rememberMovingPages { 9 }
            Either(short) { HorizontalPager(pages.here(), Modifier.fillMaxSize()) { Text("page $it") } }
        }
        waitForIdle()
        runOnUiThread { runBlocking { withTimeout(5_000) { pages.scrollToPage(4) } } }
        waitForIdle()
        for (next in listOf(true, false)) {
            runOnUiThread { short = next }
            waitForIdle()
            onNodeWithText("page 4").assertIsDisplayed()
            assertEquals(4, pages.currentPage)
        }
    }
    @Test fun `large titles on screen go to another row`() = every(parked = false, titles)
    @Test fun `large titles behind another tab go to another row`() = every(parked = true, titles)
}
