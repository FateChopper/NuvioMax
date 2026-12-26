package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerButtonTest {
    private fun action(name: String, button: PlayerButton? = null) = PlayerControlAction(name, onClick = {}, button = button)

    private val actions = listOf(
        action("private"),
        action("subtitles", PlayerButton.Subtitles),
        action("audio", PlayerButton.Audio),
        action("speed", PlayerButton.Speed),
    )

    @Test
    fun `nothing stored means the usual order`() {
        assertEquals(PlayerButton.entries.toList(), PlayerButton.order(emptyList()))
        assertEquals(actions, actions.inOrder(PlayerButton.order(emptyList())))
    }

    @Test
    fun `the chosen buttons come first and marks stay in front`() {
        val order = PlayerButton.order(listOf("Speed", "Audio"))
        assertEquals(listOf("private", "speed", "audio", "subtitles"), actions.inOrder(order).map { it.description })
    }

    @Test
    fun `an order from another version keeps every button once`() {
        val order = PlayerButton.order(listOf("Gone", "Speed", "Speed"))
        assertEquals(PlayerButton.Speed, order.first())
        assertEquals(PlayerButton.entries.toSet(), order.toSet())
        assertEquals(PlayerButton.entries.size, order.size)
    }
}
