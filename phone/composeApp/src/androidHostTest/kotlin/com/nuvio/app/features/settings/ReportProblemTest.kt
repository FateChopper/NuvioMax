package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import android.os.LocaleList
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.core.crash.CrashRecord
import com.nuvio.app.core.crash.crashRecord
import com.nuvio.app.core.ui.NuvioTheme
import io.ktor.http.Url
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportProblemTest {
    @get:Rule
    val compose = createComposeRule()
    private val opened = mutableListOf<String>()
    private val locale = Locale.getDefault()

    @After
    fun restore() {
        crashRecord = null
        Locale.setDefault(locale)
        LocaleList.setDefault(LocaleList(locale))
    }

    @Test
    fun `the address holds what the app knows, and no more`() {
        val url = reportProblemUrl("1.0.0-beta.14 (316)", "OnePlus Open & Co, Android 16", null)
        val form = Url(url)
        assertEquals("problem.yml", form.parameters["template"])
        assertEquals("1.0.0-beta.14 (316)", form.parameters["version"])
        assertEquals("OnePlus Open & Co, Android 16", form.parameters["system"])
        assertNull(form.parameters["crash"])
        assertEquals(3_000, Url(reportProblemUrl("1", "2", "a\nb".repeat(5_000))).parameters["crash"]?.length)
    }

    @Test
    fun `the crash report goes along only when it is switched on`() {
        crashRecord = Crash
        show()
        compose.onNodeWithText("Report a problem").performClick()
        compose.onNodeWithText("Everybody can read the report", substring = true).assertExists()
        compose.onNodeWithText("Open the form").performClick()
        assertNull(Url(opened.single()).parameters["crash"])

        compose.onNodeWithText("Report a problem").performClick()
        compose.onNode(isToggleable()).performClick()
        compose.onNodeWithText("Open the form").performClick()
        assertEquals("the last one", Url(opened.last()).parameters["crash"])
        assertTrue(opened.last().startsWith("https://github.com/FateChopper/NuvioMax/issues/new?"))
    }

    @Test
    fun `it fits in German`() = picture("de", "Problem melden")

    @Test
    fun `it fits in Arabic`() = picture("ar", "الإبلاغ عن مشكلة", LayoutDirection.Rtl)

    private fun picture(language: String, row: String, direction: LayoutDirection = LayoutDirection.Ltr) {
        RuntimeEnvironment.setQualifiers("+$language")
        val chosen = Locale.forLanguageTag(language)
        Locale.setDefault(chosen)
        LocaleList.setDefault(LocaleList(chosen))
        crashRecord = Crash
        show(direction)
        compose.onNodeWithText(row).performClick()
        compose.waitForIdle()
        val picture = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        val file = File("build/fold-screens/report-$language.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr) = compose.setContent {
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        CompositionLocalProvider(LocalUriHandler provides browser, LocalLayoutDirection provides direction) {
            NuvioTheme {
                LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    aboutSettingsContent(false, {}, {}, null, null, showSupportersContributorsPage = false)
                }
            }
        }
    }

    private object Crash : CrashRecord {
        override val isEmpty = false
        override fun share() = Unit
        override fun latest() = "the last one"
    }
}
