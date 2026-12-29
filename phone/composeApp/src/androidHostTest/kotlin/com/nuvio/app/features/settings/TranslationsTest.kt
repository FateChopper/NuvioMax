package com.nuvio.app.features.settings

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every text of the app exists in every language of the language picker.
 *
 * A new text goes into `values/` in English and into the folder of each language, with the same
 * gaps. A text written straight into the code never gets translated, so it fails here as well.
 */
class TranslationsTest {
    private val resources = File("src/commonMain/composeResources")
    private val languages = AppLanguage.entries
        .filterNot { it == AppLanguage.DEVICE || it == AppLanguage.ENGLISH }
        .map { it.code }
    private val english = texts("values")

    @Test fun `every text the app uses is translated into every language`() {
        val used = usedNames()
        assertTrue(used.size > 3000, "found only ${used.size} used texts, run from the composeApp module")
        val missing = languages.flatMap { code ->
            val translated = texts(folder(code))
            used.filterNot(translated::containsKey).map { "$code: $it" }
        }
        assertEquals(emptyList(), missing.take(SHOWN), "${missing.size} translations are missing")
    }

    @Test fun `translations keep the gaps of the English text`() {
        val wrong = languages.flatMap { code ->
            texts(folder(code)).filter { (name, forms) ->
                val gaps = english[name]?.values?.last()?.gaps() ?: return@filter false
                // A plural may leave its number out, as in "one day".
                if (forms.size > 1) forms.values.any { !gaps.containsAll(it.gaps()) } || forms["other"]?.gaps() != gaps
                else forms.values.single().gaps() != gaps
            }.map { "$code: ${it.key}" }
        }
        assertEquals(emptyList(), wrong.take(SHOWN), "${wrong.size} translations have other gaps")
    }

    /** The resource library only fills %1$d and %1$s. Everything else is shown as it is written. */
    @Test fun `no text holds signs that would be shown`() {
        val wrong = (languages.map(::folder) + "values").flatMap { folder ->
            texts(folder).filter { (_, forms) ->
                forms.values.any { "\\'" in it || "\\\"" in it || DOUBLED_PERCENT.containsMatchIn(it) }
            }.map { "$folder: ${it.key}" }
        }
        assertEquals(emptyList(), wrong.take(SHOWN))
    }

    /** Android names Indonesian and Hebrew `in` and `iw` on some devices. */
    @Test fun `the folders with the old language codes are copies`() {
        assertEquals(texts("values-id"), texts("values-in"))
        assertEquals(texts("values-he"), texts("values-iw"))
    }

    @Test fun `Android offers and names the same languages`() {
        val offered = Regex("android:name=\"([^\"]+)\"")
            .findAll(File("src/androidMain/res/xml/locale_config.xml").readText()).map { it.groupValues[1] }.toSet()
        assertEquals(languages.toSet() + "en", offered)
        val widget = names(File("src/androidMain/res/values/strings.xml")) - "app_name"
        languages.forEach { code ->
            assertEquals(widget, names(File("src/androidMain/res/${folder(code)}/strings_widget.xml")), code)
        }
    }

    @Test fun `no text is written straight into a screen`() {
        val written = sources().flatMap { file ->
            WRITTEN_TEXT.findAll(file.readText()).map { it.groupValues[1] }
                .filter { text -> WORD.containsMatchIn(text.replace(FILLED, "")) && text !in NOT_WORDS }
                .map { "${file.name}: $it" }
        }.toList()
        assertEquals(emptyList(), written.take(SHOWN), "move these into values/ and every language")
    }

    private fun folder(code: String) = when (code) {
        "zh-Hant" -> "values-b+zh+Hant"
        "pt-BR" -> "values-pt-rBR"
        else -> "values-$code"
    }

    private fun usedNames(): Set<String> {
        val words = sources().flatMap { file -> RESOURCE_NAME.findAll(file.readText()).map { it.groupValues[1] } }.toSet()
        return english.keys intersect words
    }

    private fun sources() = listOf("commonMain", "androidMain", "fullCommonMain", "full", "androidFull", "androidPlaystore")
        .asSequence().flatMap { File("src/$it").walkTopDown() }.filter { it.extension == "kt" }

    private fun names(file: File) = elements(file).map { it.getAttribute("name") }.toSet()

    /** Name of each text to its plural forms, or to the one form of a plain text. */
    private fun texts(folder: String): Map<String, Map<String, String>> =
        File(resources, folder).listFiles { file -> file.extension == "xml" }.orEmpty().flatMap(::elements).associate { element ->
            val items = element.getElementsByTagName("item")
            element.getAttribute("name") to if (items.length == 0) mapOf("" to element.textContent) else {
                (0 until items.length).map { items.item(it) as Element }.withIndex()
                    .associate { (index, item) -> item.getAttribute("quantity").ifEmpty { "$index" } to item.textContent }
            }
        }

    private fun elements(file: File): List<Element> {
        val children = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement.childNodes
        return (0 until children.length).mapNotNull { children.item(it) as? Element }
    }

    private fun String.gaps() = GAP.findAll(this).map { it.value }.toSet()

    private companion object {
        const val SHOWN = 40
        val GAP = Regex("%\\d+\\$[ds]")
        val DOUBLED_PERCENT = Regex("%%(?!\\d+\\$)")
        val RESOURCE_NAME = Regex("\\b(?:string|plurals)\\.(\\w+)")
        val WRITTEN_TEXT = Regex("(?:\\bText\\(\\s*|\\b(?:text|title|subtitle|contentDescription|placeholder)\\s*=\\s*)\"((?:[^\"\\\\\\n]|\\\\.)*)\"")
        val FILLED = Regex("\\$\\{[^}]*\\}|\\$\\w+")
        val WORD = Regex("\\p{L}{3,}")
        /** A preview's version, a color, and lists that Simkl names by their status in the app's language. */
        val NOT_WORDS = setOf("Nuvio 9.9.9", "#B75AFF", "Watching", "Plan to watch", "On hold", "Completed", "Dropped")
    }
}
