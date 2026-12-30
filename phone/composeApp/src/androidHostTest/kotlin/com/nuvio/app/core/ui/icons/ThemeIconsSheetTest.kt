package com.nuvio.app.core.ui.icons

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinChoice
import com.nuvio.app.features.themestore.Skins
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertTrue

/** Every icon in the four sets on one picture each, for the eye. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w720dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeIconsSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private fun sheet(set: IconSet) {
        val skin = Skins.all.first { it.pages.icons == set }
        val shown = Regex("""Icons\.(AutoMirrored\.)?(?:Rounded|Filled|Default|Sharp)\.(\w+)""")
        val names = File("src/commonMain/kotlin").walk().filter { it.extension == "kt" && it.name != "MaterialIcons.kt" }
            .flatMap { file -> shown.findAll(file.readText()).map { it.groupValues[1] + it.groupValues[2] } }.toSortedSet()
        val drawn = names.mapNotNull { it.substringAfter('.').let(::drawingOf) }.distinct()
        val others = names.filter { drawingOf(it.substringAfter('.')) == null }.mapNotNull { materialIcon(it, set) }
        assertTrue(others.size > 90)
        compose.setContent {
            CompositionLocalProvider(LocalSkin provides SkinChoice(skin, null)) {
                Column(Modifier.background(Color(0xFF15161C)).padding(16.dp)) {
                    Text(set.name, color = Color.White)
                    val own = listOf(AppIcons.Search, AppIcons.Library, AppIcons.Play, AppIcons.Pause, AppIcons.Subtitles, AppIcons.Audio, AppIcons.Streams, AppIcons.Episodes)
                    FlowRow {
                        own.forEach { Icon(it, null, Modifier.padding(8.dp).size(28.dp), Color.White) }
                        drawn.mapNotNull { named(it, set) }.forEach { Icon(it, null, Modifier.padding(8.dp).size(28.dp), Color.White) }
                    }
                    FlowRow { (own + drawn.mapNotNull { named(it, set) }).forEach { Icon(it, null, Modifier.padding(6.dp).size(16.dp), Color(0xFF9FD0FF)) } }
                    FlowRow { others.forEach { Icon(it, null, Modifier.padding(8.dp).size(28.dp), Color(0xFFFFD98A)) } }
                }
            }
        }
        val out = File("build/fold-screens").apply { mkdirs() }
        File(out, "icons-${set.name.lowercase()}.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun named(name: String, set: IconSet) = themed(androidx.compose.ui.graphics.vector.ImageVector.Builder("Nuvio.$name", 24.dp, 24.dp, 24f, 24f).build(), set)

    @Test fun line() = sheet(IconSet.Line)

    @Test fun filled() = sheet(IconSet.Filled)

    @Test fun soft() = sheet(IconSet.Soft)

    @Test fun sharp() = sheet(IconSet.Sharp)
}
