package com.nuvio.app.features.settings

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.os.LocaleList
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.FoldOptions
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsStorage
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every language on the cover screen and on the unfolded one: no word is cut, and nothing leaves the screen. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LanguageLayoutTest(private val language: String, private val width: Int) {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        private val before = Locale.getDefault()

        override fun before() {
            RuntimeEnvironment.setQualifiers("$language${if (language in listOf("ar", "he", "ur")) "-ldrtl" else ""}-w${width}dp-h1900dp-mdpi")
            // The qualifiers change the screen but not the language that the texts are read in.
            setLanguage(RuntimeEnvironment.getApplication().resources.configuration.locales[0])
        }

        override fun after() = setLanguage(before)

        private fun setLanguage(locale: Locale) {
            Locale.setDefault(locale)
            LocaleList.setDefault(LocaleList(locale))
        }
    }).around(compose)

    @Test
    fun settingsFit() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_player_settings", Context.MODE_PRIVATE).edit().clear().commit()
        PlayerSettingsStorage.initialize(context)
        PlayerSettingsRepository.clearLocalState()
        ThemeSettingsStorage.initialize(context)
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()
        FoldOptions.attach({ _, default -> default }, { _, _ -> })
        val unfolded = width >= 600
        val pages = listOf(
            page("root") {
                settingsRootContent(unfolded, onPageClick = {}, onSwitchProfileClick = {}, onWatchPartyClick = {}, onLiveTvClick = {})
            },
            page("layout") { layoutSettingsContent(unfolded, false, {}, {}, {}, {}, {}) },
            page("streams") { streamsSettingsContent(unfolded) },
            page("fold") { item { FoldOptionsSettings(unfolded) } },
            page("sorting") { usenetSortingContent(unfolded) },
        ) + SettingsPage.entries.filter { it.name.startsWith("Playback") }.map { page ->
            page(page.name) { playbackSettingsContent(unfolded, page) {} }
        }
        var shown by mutableStateOf(0)
        compose.setContent {
            val direction = if (language in listOf("ar", "he", "ur")) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                NuvioTheme {
                    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { pages[shown].second.invoke(this) }
                }
            }
        }
        val cut = mutableListOf<String>()
        val words = File("src/commonMain/composeResources/values${if (language == "en") "" else "-$language"}").listFiles().orEmpty()
            .firstNotNullOf { Regex("name=\"theme_store_description\">([^<]*)<").find(it.readText())?.groupValues?.get(1) }
        var translated = false
        val seen = mutableMapOf<String, Int>()
        pages.forEachIndexed { index, (name, _) ->
            compose.runOnIdle { shown = index }
            compose.waitForIdle()
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
                .fetchSemanticsNodes().forEach { node ->
                    val layouts = mutableListOf<TextLayoutResult>()
                    node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
                    val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString("").orEmpty()
                    if (text.isNotBlank()) seen[name] = (seen[name] ?: 0) + 1
                    if (text == words) translated = true
                    val layout = layouts.firstOrNull() ?: return@forEach
                    val box = node.boundsInRoot
                    if ((0 until layout.lineCount).any(layout::isLineEllipsized) || layout.didOverflowHeight || box.left < 0f || box.right > width) {
                        cut += "$name: $text"
                    }
                }
            System.getenv("LANGUAGE_PICTURES")?.let { folder ->
                File(folder, "$language-$width-$name.png").outputStream().use {
                    compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it)
                }
            }
        }
        assertTrue(translated, "The pages are not in $language: \"$words\" is not there")
        assertEquals(emptyList(), pages.map { it.first }.filterNot(seen::containsKey), "Pages without a word")
        assertTrue(cut.isEmpty(), "Cut in $language at $width dp:\n" + cut.distinct().joinToString("\n"))
    }

    private fun page(name: String, content: LazyListScope.() -> Unit) = name to content

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} at {1} dp")
        fun all(): List<Array<Any>> = AppLanguage.entries.filter { it != AppLanguage.DEVICE }.map { it.code }.flatMap { code ->
            val folder = when (code) {
                "zh-Hant", "zh-TW" -> "b+zh+Hant"
                "pt-BR" -> "pt-rBR"
                else -> code
            }
            listOf(arrayOf<Any>(folder, 360), arrayOf<Any>(folder, 760))
        }
    }
}
