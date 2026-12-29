package com.nuvio.app.features.aisearch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest

class PhoneAiTitleFinderTest {
    private fun line(title: String) = "$title | 2001 | movie\n"

    private suspend fun titles(answer: String) = FakePhoneAi(answer = { answer }).suggestTitles("a mood").toList().map { it.title }

    @Test
    fun anAnswerThatBeginsAgainGoesOnWhereItStopped() = runTest {
        val before = line("One") + line("Two") + line("Three")
        val answer = before + "Fo\n$ANSWER_BEGINS_AGAIN\n" + before + line("Four") + line("Five")
        assertEquals(listOf("One", "Two", "Three", "Four", "Five"), titles(answer))
    }

    @Test
    fun anAnswerThatRepeatsItselfIsStopped() = runTest {
        assertEquals(listOf("One", "Two"), titles(line("One") + line("Two") + line("One") + line("Two") + line("Three")))
    }
}
