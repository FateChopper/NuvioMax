package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LiveTopicsTest {
    private fun named(text: String) = liveTopicsOf(text).let { bits -> LiveTopic.entries.filter { bits and it.bit != 0 } }

    @Test
    fun knowsGroupsInManyLanguages() {
        mapOf(
            LiveTopic.Sport to listOf("UK | SPORTS HD", "Αθλητικά", "Спортивные", "الرياضة", "体育频道", "ช่องกีฬา"),
            LiveTopic.News to listOf("News, UK", "Ειδήσεις", "Новости", "أخبار", "ニュース", "ข่าว"),
            LiveTopic.Films to listOf("Movies", "Películas", "ΤΑΙΝΙΕΣ", "Кинозалы", "افلام", "CINÉMA FR"),
            LiveTopic.Shows to listOf("Series", "TÜRK DİZİLERİ", "Entertainment", "Unterhaltung", "مسلسلات", "24/7 Classics"),
            LiveTopic.Kids to listOf("Kids", "Παιδικά", "Детские", "ÇOCUK", "Kinder & Familie", "Cartoon Network"),
            LiveTopic.Documentary to listOf("Documentaries", "Ντοκιμαντέρ", "DOKU", "Nat Geo Wild", "Belgesel", "Documentários"),
            LiveTopic.Music to listOf("Music", "MUZYKA", "Μουσική", "موسيقى", "MTV Hits", "音乐"),
        ).forEach { (topic, texts) -> texts.forEach { assertEquals(listOf(topic), named(it), it) } }
    }

    @Test
    fun wordsThatOnlyLookAlikeDoNotCount() {
        listOf("UK", "VIP", "Newton", "Transport Ministry", "Kidderminster", "Rocky Mountain", "").forEach { assertEquals(emptyList(), named(it), it) }
        assertEquals(listOf(LiveTopic.Films, LiveTopic.Shows), named("Movies & Series"))
        assertEquals(listOf(LiveTopic.Sport, LiveTopic.Shows), named("Serie A"))
    }

    @Test
    fun adultChannelsAreKnown() {
        listOf("XXX", "For Adults", "+18 VIP", "Adult 18+", "Взрослые").forEach { assertTrue(isAdultLiveTv(it), it) }
        listOf("Adult Swim", "Essex TV", "Middlesex", "Kids").forEach { assertFalse(isAdultLiveTv(it), it) }
    }

    @Test
    fun aCountryIsInTheGroupTheNameOrTheGuide() {
        fun channel(group: String, name: String, guide: String) = LiveTvChannel("1", name, "", guideId = guide.ifEmpty { null }, group = group)
        val greece = assertNotNull(LiveTvCountry.of("GR"))
        listOf(
            channel("Greece", "One", ""), channel("ΕΛΛΗΝΙΚΑ", "One", ""), channel("GR | News", "One", ""), channel("", "GR: One", ""),
            channel("", "[GR] One", ""), channel("", "One", "one.gr"), channel("", "One", "one.gr@hd"),
            channel("EU | GR | News", "One", ""), channel("NEWS GR", "One", ""), channel("", "VIP | GR | One", ""), channel("", "One (GR)", ""),
        ).forEach { assertTrue(greece.has(it), "$it") }
        assertFalse(greece.has(channel("Great Films", "Grand Prix", "great.uk")))
        listOf("GR", "cy;gr", "Greece").forEach { assertTrue(greece.has(channel("", "One", "").copy(country = it)), it) }
        assertFalse(greece.has(channel("", "One", "").copy(country = "UK")))
        val italy = assertNotNull(LiveTvCountry.of("it"))
        assertFalse(italy.hasName("It Takes Two") || italy.hasName("IT Crowd") || italy.hasName("CINEMA: IT"))
        assertFalse(italy.hasGroup("LOVE IT")) // a word as well
        assertTrue(italy.hasGroup("SPORT | IT"))
        assertTrue(assertNotNull(LiveTvCountry.of("US")).hasGroup("SPORTS US"))
        assertTrue(assertNotNull(LiveTvCountry.of("GB")).has(channel("", "UK: One", "one.uk")))
        assertEquals(null, LiveTvCountry.of(null))
        listOf("Sports UK HD", "SPORTS UK 4K", "SPORT-UK").forEach { assertTrue(assertNotNull(LiveTvCountry.of("GB")).hasGroup(it), it) }
    }

    /** American channels carry their state, and codes behind another country mean something else. */
    @Test
    fun aStateIsNoCountry() {
        listOf(
            Triple("CA", "FOX 11 (CA)", "US | Locals"), Triple("IN", "FOX 59 (IN)", "US | Locals"), Triple("DE", "NBC 10 (DE)", "US Locals"),
            Triple("CA", "US | FOX | CA", "Locals"), Triple("CA", "FOX 11 (CA)", "United States"), Triple("EE", "HBO (EST)", "Movies"), Triple("NO", "Now | NO", "UK | Extra"), Triple("ID", "Crime [ID]", "US | Documentary"),
        ).forEach { (code, name, group) ->
            assertFalse(assertNotNull(LiveTvCountry.of(code)).has(LiveTvChannel("1", name, "", guideId = null, group = group)), "$name in $group")
        }
        // A country in a channel's name says nothing about where it is from.
        listOf("NO LIMITS (UK)", "IT CROWD (UK)", "France 24 (UK)", "BBC One Northern Ireland (UK)", "India TV [UK]").forEach { assertTrue(assertNotNull(LiveTvCountry.of("GB")).hasName(it, "General"), it) }
        assertTrue(assertNotNull(LiveTvCountry.of("CA")).has(LiveTvChannel("1", "One (CA)", "", guideId = null, group = "News")))
    }

    @Test
    fun aCountryBeforeTheNameIsLeftOut() {
        listOf(
            "UK: One HD" to "One HD", "|GR| One" to "One", "USA ┃ One" to "One", "BBC One" to "BBC One", "CNN" to "CNN", "ITV - 2" to "ITV - 2",
        ).forEach { (name, plain) -> assertEquals(plain, name.withoutCountryLabel(), name) }
    }
}
