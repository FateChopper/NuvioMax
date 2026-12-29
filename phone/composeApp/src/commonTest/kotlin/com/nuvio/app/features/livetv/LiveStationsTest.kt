package com.nuvio.app.features.livetv

import com.nuvio.app.features.addons.AddonBehaviorHints
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class LiveStationsTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L

    private fun channel(name: String, group: String = "", guide: String? = null, logo: Boolean = true) =
        LiveTvChannel(name, name, "http://tv.test/$name", guide, "http://tv.test/logo.png".takeIf { logo }, group)

    private fun added(name: String, vararg topics: LiveTopic) =
        AddedChannel(MetaPreview("tv:$name", "tv", name, poster = "http://tv.test/$name.png"), topics.fold(0) { all, topic -> all or topic.bit })

    private fun viewer(favourites: List<String> = emptyList(), recent: List<String> = emptyList(), hour: Int = 20) =
        LiveViewer(recent, favourites, now, hour, isWeekend = false)

    private fun stations(
        listed: List<LiveTvChannel>,
        added: List<AddedChannel> = emptyList(),
        mine: Set<String> = emptySet(),
        guide: LiveTvGuide = LiveTvGuide(),
    ) = LiveStations.of(listed, added, guide, LiveTvCountry.of("GR"), mine)

    @Test
    fun playlistsAndAddonsShareTheTopics() {
        val all = stations(
            listOf(channel("Pitch", "Sports"), channel("Harbour", "News"), channel("Late", "XXX")),
            listOf(added("Arena", LiveTopic.Sport), added("Pitch HD", LiveTopic.Sport), added("GR: Alpha")),
        )
        assertEquals(listOf("Pitch", "tv:Arena"), all.about(LiveTopic.Sport, viewer()).map { it.id }) // Pitch is there once
        assertEquals(listOf("tv:GR: Alpha"), all.about(LiveTopic.Country, viewer()).map { it.id })
        assertEquals("Alpha", all.about(LiveTopic.Country, viewer()).single().name)
        assertEquals(mapOf(LiveTopic.Sport to 2, LiveTopic.Country to 1, LiveTopic.News to 1), all.pick(viewer()).counts)
        assertTrue(all.pick(viewer()).row.none { it.id == "Late" })
    }

    @Test
    fun anAddonThatDoesNotAnswerKeepsItsChannels() {
        val before = listOf(added("Arena", LiveTopic.Sport), added("Alpha"))
        val fresh = listOf(added("Alpha", LiveTopic.News), added("Beta"))
        assertEquals(fresh + before.first(), AddedAnswer(fresh, isWhole = false).after(before))
        assertEquals(fresh, AddedAnswer(fresh, isWhole = true).after(before))
    }

    @Test
    fun whatShowsTheTopicNowComesFirst() {
        val guide = LiveTvGuideBuilder(listOf(channel("A", guide = "a"), channel("B", guide = "b"), channel("C", guide = "c")), now).apply {
            programme("a", "Talk", now - hour, now + hour)
            programme("b", "The match", now - hour, now + hour, listOf("Football"))
            programme("c", "Quiz", now - hour, now + hour)
        }.build()
        val all = stations(listOf(channel("A", "Sports", "a"), channel("B", "General", "b"), channel("C", "General", "c")), guide = guide)
        assertEquals(listOf("B", "A"), all.about(LiveTopic.Sport, viewer()).map { it.id })
        assertEquals("The match", all.about(LiveTopic.Sport, viewer()).first().on(now)?.title)
    }

    @Test
    fun theOwnCountryLeadsATopicAndTheOthersFollow() {
        val listed = listOf(
            channel("Far match", "Sports", "far"), channel("Far", "Sports"), channel("Near", "GR | Sports", logo = false),
            channel("Near match", "GR | Sports", "near"), channel("Mine", "Sports"),
        )
        val guide = LiveTvGuideBuilder(listed, now).apply {
            programme("far", "The match", now - hour, now + hour, listOf("Football"))
            programme("near", "Another match", now - hour, now + hour, listOf("Football"))
        }.build()
        val shown = stations(listed, guide = guide).about(LiveTopic.Sport, viewer(favourites = listOf("Mine"))).map { it.id }
        assertEquals(listOf("Near match", "Mine", "Near", "Far match", "Far"), shown)
    }

    @Test
    fun theRowOnHomeHasTheOwnCountryBeforeTheOthers() {
        val far = List(40) { channel("Far $it", if (it % 2 == 0) "Sports" else "Movies", "far") }
        val guide = LiveTvGuideBuilder(far, now).apply { programme("far", "The match", now - hour, now + hour, listOf("Football")) }.build()
        val row = { near: Int -> stations(far + List(near) { channel("Near $it", if (it % 2 == 0) "GR | Sports" else "GR | Movies") }, guide = guide).pick(viewer()).row.map { it.id } }
        assertEquals(5, row(5).take(5).count { it.startsWith("Near") })
        assertEquals(24, row(5).size) // the others fill what is missing
        assertEquals(24, row(30).count { it.startsWith("Near") })
        assertEquals(24, row(0).size)
    }

    @Test
    fun theViewersOwnLeadTheRowAndOneOfEachTopicFollows() {
        val listed = List(30) { channel("Kick $it", "Sports") } + List(30) { channel("Reel $it", "Movies") } + channel("Mine", "Other")
        val all = stations(listed, mine = setOf("Mine", "Reel 3"))
        val row = all.pick(viewer(favourites = listOf("Mine"), recent = listOf("Reel 3"))).row.map { it.id }
        assertEquals(listOf("Reel 3", "Mine"), row.take(2))
        assertEquals(24, row.size)
        assertEquals(row.distinct(), row)
        assertEquals(11, row.drop(2).count { it.startsWith("Kick") })
        val counts = all.pick(viewer(favourites = listOf("Mine"), recent = listOf("Reel 3"))).counts
        assertEquals(listOf(LiveTopic.Mine, LiveTopic.Films, LiveTopic.Sport), counts.keys.toList()) // films are what they watch
        assertEquals(2, counts[LiveTopic.Mine])
    }

    @Test
    fun theRowChangesDuringTheDayButNotFromMinuteToMinute() {
        val all = stations(List(200) { channel("Kick $it", "Sports") })
        val row = { at: Long -> all.pick(viewer().copy(nowMs = at)).row.map { it.id } }
        assertEquals(row(now), row(now + 60_000))
        assertNotEquals(row(now), row(now + 3 * hour))
    }

    @Test
    fun channelsWithoutATopicAreBetterThanNone() {
        val picked = stations(listOf(channel("One"), channel("Two", logo = false))).pick(viewer())
        assertEquals(listOf("One"), picked.row.map { it.id })
        assertEquals(LiveTvOnHome(), stations(emptyList()).pick(viewer()))
    }

    @Test
    fun addonsAreAskedForWhatTheyHaveAboutATopic() {
        val genre = { required: Boolean, options: List<String> -> AddonExtraProperty("genre", required, options) }
        val addons = listOf(
            addon(
                AddonCatalog("tv", "all", "Channels", listOf(genre(false, listOf("Sports", "Adults", "Region 7", "Greece")))),
                AddonCatalog("tv", "find", "Find", listOf(AddonExtraProperty("search", isRequired = true))),
                AddonCatalog("channel", "news", "News", listOf(genre(true, listOf("A", "B", "C", "D")))),
                AddonCatalog("movie", "top", "Popular"),
            ),
            addon(AddonCatalog("tv", "x", "Channels"), adult = true),
        )
        val asked = addons.liveTvRequests(LiveTvCountry.of("GR")).map { Triple(it.catalogId, it.genre, it.topics) }
        assertEquals(
            listOf(
                Triple("all", null, 0), Triple("all", "Sports", LiveTopic.Sport.bit), Triple("all", "Greece", LiveTopic.Country.bit),
                Triple("news", "A", LiveTopic.News.bit), Triple("news", "B", LiveTopic.News.bit), Triple("news", "C", LiveTopic.News.bit),
            ),
            asked,
        )
    }

    private fun addon(vararg catalogs: AddonCatalog, adult: Boolean = false) = ManagedAddon(
        manifestUrl = "https://example.com/manifest.json",
        manifest = AddonManifest(
            id = "tv.test", name = "TV", description = "", version = "1", resources = emptyList(), types = listOf("tv"),
            catalogs = catalogs.toList(), behaviorHints = AddonBehaviorHints(adult = adult), transportUrl = "https://example.com",
        ),
    )
}
