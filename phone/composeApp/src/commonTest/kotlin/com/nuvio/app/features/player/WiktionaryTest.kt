package com.nuvio.app.features.player

import com.nuvio.app.features.addons.RawHttpResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WiktionaryTest {
    private val asked = mutableListOf<String>()

    private fun wiktionary(vararg pages: Pair<String, Any>) = Wiktionary { url ->
        val word = url.substringAfterLast('/')
        asked += word
        val page = pages.toMap()[word] ?: 404
        RawHttpResponse(status = page as? Int ?: 200, statusText = "", url = url, body = page as? String ?: "", headers = emptyMap())
    }

    @Test
    fun reads() {
        val meanings = Wiktionary.meanings(Ran)
        assertEquals(listOf("English", "Dutch"), meanings.map { it.language })
        val sense = meanings.first().senses.single()
        assertEquals("simple past of run & go", sense.text)
        assertEquals("run", sense.baseWord)
        assertEquals("She ran home.", sense.example)
        assertNull(meanings.last().senses.single().baseWord)
    }

    @Test
    fun plainText() {
        assertEquals("a \"b\" 'c' <d>", Wiktionary.plain("<style data-x>.a{b}</style><i>a</i>&nbsp;&quot;b&quot;\n &#39;c&#x27; &lt;d&gt;"))
    }

    @Test
    fun spellings() = runTest {
        assertEquals("nl", wiktionary("ran" to Ran).look("Ran", "nl").first().code)
        assertEquals(listOf("ran"), asked)
        asked.clear()
        // What only the small letters of another language have gives way to the word as written.
        assertEquals("fr", wiktionary("ran" to Ran, "Ran" to """{"fr":[{"partOfSpeech":"Noun","language":"French","definitions":[{"definition":"x"}]}]}""").look("Ran", "fr").first().code)
        asked.clear()
        assertEquals("en", wiktionary("ran" to Ran).look("RAN", "fr").first().code)
        assertEquals(listOf("ran", "RAN", "Ran"), asked)
        asked.clear()
        wiktionary("Ran" to Ran.replace("\"nl\"", "\"de\"")).look("Ran", "de")
        assertEquals(listOf("Ran"), asked)
    }

    @Test
    fun nothingAndTrouble() = runTest {
        assertTrue(wiktionary().look("zzyx", "en").isEmpty())
        val down = wiktionary("a" to 500)
        repeat(2) { assertFailsWith<IllegalStateException> { down.look("a", "en") } }
    }

    @Test
    fun remembers() = runTest {
        val dictionary = wiktionary("ran" to Ran)
        repeat(3) { dictionary.look("ran", "en") }
        assertEquals(1, asked.size)
    }

    private companion object {
        const val Ran = """{"en":[{"partOfSpeech":"Verb","language":"English","definitions":[
            {"definition":"<span class=\"form-of-definition use-with-mention\">simple past of <span class=\"form-of-definition-link\"><i><a rel=\"mw:WikiLink\" href=\"/wiki/run#English\" title=\"run\">run</a></i></span></span> &amp; go","parsedExamples":[{"example":"She <b>ran</b> home."}]},
            {"definition":""}]}],
            "nl":[{"partOfSpeech":"Noun","language":"Dutch","definitions":[{"definition":"a <a href=\"/wiki/x\" title=\"x\">thing</a>"}]},{"partOfSpeech":"Verb","language":"Dutch","definitions":[]}]}"""
    }
}
