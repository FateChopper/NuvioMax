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
        ).forEach { assertTrue(greece.has(it), "$it") }
        assertFalse(greece.has(channel("Great Films", "Grand Prix", "great.uk")))
        val italy = assertNotNull(LiveTvCountry.of("it"))
        assertFalse(italy.hasName("It Takes Two") || italy.hasName("IT Crowd"))
        assertTrue(assertNotNull(LiveTvCountry.of("GB")).has(channel("", "UK: One", "one.uk")))
        assertEquals(null, LiveTvCountry.of(null))
    }

    @Test
    fun aCountryBeforeTheNameIsLeftOut() {
        listOf(
            "UK: One HD" to "One HD", "|GR| One" to "One", "USA ┃ One" to "One", "BBC One" to "BBC One", "CNN" to "CNN", "ITV - 2" to "ITV - 2",
        ).forEach { (name, plain) -> assertEquals(plain, name.withoutCountryLabel(), name) }
    }
}
