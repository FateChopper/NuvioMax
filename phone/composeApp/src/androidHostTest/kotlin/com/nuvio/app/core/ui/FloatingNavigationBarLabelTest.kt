package com.nuvio.app.core.ui

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.jelly.JellyTabLabels
import com.nuvio.app.core.ui.jelly.jellyTabLabels
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h900dp-420dpi")
class FloatingNavigationBarLabelTest {
    @get:Rule
    val compose = createComposeRule()

    private val greek = listOf("Αρχική", "Αναζήτηση", "Βιβλιοθήκη", "Πολυμέσα", "Ζωντανή TV", "Προφίλ")
    private val english = listOf("Home", "Search", "Library", "Media", "Live TV", "Profile")

    @Test
    fun longNamesGetSmallerTogetherInsteadOfBeingCut() {
        lateinit var measurer: TextMeasurer
        lateinit var long: JellyTabLabels
        lateinit var short: JellyTabLabels
        val width = 391.dp
        compose.setContent {
            measurer = rememberTextMeasurer()
            long = jellyTabLabels(greek.items(), compactSize = false, barWidth = width)
            short = jellyTabLabels(english.items(), compactSize = false, barWidth = width)
        }
        compose.waitForIdle()
        assertEquals(13f, short.size.value)
        val cell = with(compose.density) { ((width - 8.dp) / greek.size - 4.dp).toPx() }
        greek.forEach {
            val wide = measurer.measure(it, TextStyle(fontSize = long.size, fontWeight = FontWeight.Bold)).size.width
            assertTrue(wide <= cell, "$it takes $wide of $cell at ${long.size}")
        }
        assertTrue(long.size.value >= 10.5f, "${long.size} is smaller than needed")
    }

    private fun List<String>.items() = map { FloatingNavigationItem(label = it, selected = false, onClick = {}) }
}
