package com.nuvio.app.foldable.motion

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w300dp-h300dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MovingItemsTest {
    @get:Rule
    val compose = createComposeRule()

    private val loading = mutableStateOf(true)

    @Test
    fun `what was loaded fades in over its placeholder`() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box(Modifier.size(300.dp).background(Color.Black)) {
                LazyColumn {
                    if (loading.value) {
                        movingItems(2, key = { "placeholder_$it" }) { Row(Color.Red) }
                    } else {
                        movingItems(listOf("a", "b"), key = { it }) { Row(Color.Blue) }
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(100)
        assertEquals(1f, pixel().red, "what a list starts with is there at once")
        compose.runOnIdle { loading.value = false }
        val seen = List(60) {
            compose.mainClock.advanceTimeByFrame()
            pixel()
        }
        assertTrue(seen.count { it.blue in 0.05f..0.95f } >= 2, "it comes softly: ${seen.map { it.blue }}")
        assertTrue(seen.count { it.red in 0.05f..0.95f } >= 2, "it goes softly: ${seen.map { it.red }}")
        assertEquals(Color.Blue, seen.last())
    }

    @Test
    fun `a tile keeps the width of its column`() {
        compose.setContent {
            LazyVerticalGrid(GridCells.Fixed(3), Modifier.size(300.dp)) {
                movingItems(listOf(1, 2, 3), key = { it }) { Box(Modifier.height(20.dp).testTag("tile $it")) }
            }
        }
        assertEquals(100.dp, compose.onNodeWithTag("tile 2").getUnclippedBoundsInRoot().width)
    }

    @androidx.compose.runtime.Composable
    private fun Row(color: Color) = Box(Modifier.fillMaxWidth().height(80.dp).background(color))

    private fun pixel() = compose.onRoot().captureToImage().toPixelMap()[150, 20]
}
