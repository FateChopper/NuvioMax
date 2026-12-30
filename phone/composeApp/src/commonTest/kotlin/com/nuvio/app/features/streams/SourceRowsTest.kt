package com.nuvio.app.features.streams

import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.features.themestore.compactSources
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class SourceRowsTest {
    private val first = StreamItem(name = "First", sourceName = "Zulu", addonName = "Beta", addonId = "beta")
    private val second = first.copy(name = "Second", sourceName = "alpha")
    private val third = first.copy(name = "Third", sourceName = " ")
    private val fourth = first.copy(name = "Fourth")
    private val group = AddonStreamGroup("Beta", "beta", listOf(first, second, third, fourth))

    @Test
    fun smartRankingIsNeverRegroupedByProvider() {
        assertSame(group.streams, group.sourceRows(keepOrder = true).single().second)
    }

    @Test
    fun groupSourcesAlphabeticallyWithoutChangingTheOrderWithinEachGroup() {
        assertEquals(
            listOf("alpha" to listOf(second), "Beta" to listOf(third), "Zulu" to listOf(first, fourth)),
            group.sourceRows(keepOrder = false),
        )
        assertEquals(emptyList(), group.copy(streams = emptyList()).sourceRows(keepOrder = false))
    }

    @Test
    fun compactLayoutAppliesOnlyToTheSelectedSkins() {
        assertEquals(setOf("liquid-glass", "screening", "binge-night"), Skins.all.filter { it.compactSources }.map { it.id }.toSet())
    }
}
