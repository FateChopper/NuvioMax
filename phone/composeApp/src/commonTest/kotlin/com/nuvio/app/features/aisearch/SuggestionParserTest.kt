package com.nuvio.app.features.aisearch

import kotlin.test.Test
import kotlin.test.assertEquals

class SuggestionParserTest {
    private fun parse(answer: String) = answer.lines().mapNotNull(::parseSuggestion)

    @Test
    fun readsTheAskedForForm() = assertEquals(
        listOf(AiSuggestion("Groundhog Day", 1993, false), AiSuggestion("Russian Doll", 2019, true)),
        parse("Groundhog Day | 1993 | movie\nRussian Doll | 2019 | series"),
    )

    @Test
    fun forgivesWhatSmallModelsAdd() {
        val answer = """
            Here are some titles:
            1. **“Primer”** | (2004) | Movie
            | Dark | 2017–2020 | TV Series |
            - 1917 | 2019 | film
            Unfinished | 2001
            No Year | soon | movie
            Dune | 1965 | book
        """.trimIndent()
        assertEquals(listOf("Primer" to 2004, "Dark" to 2017, "1917" to 2019), parse(answer).map { it.title to it.year })
    }

    @Test
    fun hasNothingForAnOffTopicRequest() = assertEquals(emptyList(), parse("none"))
}
