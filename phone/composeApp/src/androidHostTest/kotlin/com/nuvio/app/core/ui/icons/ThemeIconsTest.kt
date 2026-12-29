package com.nuvio.app.core.ui.icons

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ThemeIconsTest {
    @Test
    fun `every icon that a page shows has a drawing in all four sets`() {
        val shown = Regex("""Icons\.(AutoMirrored\.)?(?:Rounded|Filled|Outlined|Default|Sharp)\.(\w+)""")
        val names = listOf("commonMain", "androidMain", "fullCommonMain").flatMap { File("src/$it/kotlin").walk().filter { file -> file.extension == "kt" && file.name != "MaterialIcons.kt" } }
            .flatMap { file -> shown.findAll(file.readText()).map { it.groupValues[1] + it.groupValues[2] } }
            .toSet()
        assertTrue(names.size > 100, "Found only ${names.size}")
        val missing = names.filter { name -> drawingOf(name.substringAfter('.')) == null && IconSet.entries.any { materialIcon(name, it) == null } }
        assertEquals(emptyList(), missing, "Add them to materialIcon or drawingOf")
    }

    @Test
    fun `the app's own icons have a drawing in every set`() {
        val own = listOf(AppIcons.Search, AppIcons.Library, AppIcons.Play, AppIcons.Pause, AppIcons.Subtitles, AppIcons.Audio, AppIcons.Streams, AppIcons.Episodes)
        own.forEach { icon ->
            val drawn = IconSet.entries.map { themed(icon, it) }
            assertEquals(listOf(icon.name), drawn.map { it.name }.distinct())
            assertTrue(drawn.toSet().size > 1, "${icon.name} looks the same in every set")
        }
    }

    @Test
    fun `what turns round in Arabic still does`() {
        IconSet.entries.forEach {
            assertTrue(themed(Icons.AutoMirrored.Rounded.ArrowBack, it).autoMirror)
            assertEquals(false, themed(Icons.Rounded.Home, it).autoMirror)
        }
    }

    @Test
    fun `a chosen tab is filled and a star that isn't chosen stays open`() {
        assertEquals("Nuvio.home_fill", themed(Icons.Rounded.Home, IconSet.Sharp, chosen = true).name)
        assertEquals("Nuvio.home", themed(Icons.Rounded.Home, IconSet.Sharp, chosen = false).name)
        assertEquals("Nuvio.live_fill", themed(Icons.Rounded.LiveTv, IconSet.Soft, chosen = true).name)
        IconSet.entries.forEach { assertNotEquals(themed(Icons.Rounded.Star, it).root.toString(), themed(Icons.Rounded.StarBorder, it).root.toString()) }
    }
}
