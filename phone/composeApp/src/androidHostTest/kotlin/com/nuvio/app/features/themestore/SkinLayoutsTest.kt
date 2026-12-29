package com.nuvio.app.features.themestore

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/** Every theme has the layouts that layouts.json gives it, the file that the TV and the computers read too. */
class SkinLayoutsTest {
    @Test
    fun `every theme has the layouts all systems share`() {
        val file = checkNotNull(javaClass.getResource("/themes/layouts.json")).readText()
        val shared = Json.parseToJsonElement(file).jsonObject.getValue("themes").jsonObject.mapValues { (_, theme) ->
            listOf("title", "menu", "player", "browse", "card", "motion", "icons").map { theme.jsonObject.getValue(it).jsonPrimitive.content }
        }
        val here = Skins.all.associate { skin ->
            val pages = skin.pages
            skin.id to listOf(pages.title, pages.menu, pages.player, pages.browse, pages.card, pages.motion, pages.icons).map { it.name.lowercase() }
        }
        assertEquals(shared, here)
    }
}
