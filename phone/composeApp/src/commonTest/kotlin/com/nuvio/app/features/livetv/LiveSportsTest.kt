package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveSportsTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L

    private fun channel(name: String = "Arena", group: String = "Sports") = LiveTvChannel(name, name, "http://tv.test/$name", name, null, group)

    private fun show(title: String, episode: String? = null, about: String? = null, isLive: Boolean = false, isRepeat: Boolean = false, channel: String = "Arena") =
        liveSportShowOf(LiveTvProgramme(title, now, now + hour, detail = guideDetail(episode, about, isLive, isRepeat)), channel(channel))

    @Test
    fun aGameIsFoundInTheTitleTheEpisodeOrTheDescription() {
        listOf(
            Triple("City v Rovers", null, null) to "City v Rovers",
            Triple("LIVE: Premier League: City vs. Rovers", null, null) to "City vs Rovers",
            Triple("Live NFL Northport Bears @ Lakeside Lions", null, null) to "Northport Bears @ Lakeside Lions",
            Triple("Bayern - Dortmund", null, null) to "Bayern - Dortmund",
            Triple("Α' Εθνική: Ολυμπιακός - ΑΕΚ", null, null) to "Ολυμπιακός - ΑΕΚ",
            Triple("NBA Basketball", "Northport Kings at Lakeside Giants", null) to "Northport Kings at Lakeside Giants",
            Triple("Premier League Football", null, "Live football commentary of City v Harbour Town in the Premier League with updates.") to "City v Harbour Town",
            Triple("Big Bash League", null, "Live ball-by-ball commentary from ABC Sport of Perth Heat v Sydney Rain in the Big Bash League.") to "Perth Heat v Sydney Rain",
            Triple("Live: NFL on 5: Lakeside Lions...", null, "@ Northport Bears. Join the team at the stadium.") to "Lakeside Lions @ Northport Bears",
            Triple("Rugby Live", null, "(Live coverage of Sharks v Lions in the United Championship. Kick-off is at 15:00.)") to "Sharks v Lions",
        ).forEach { (guide, game) ->
            val shown = assertNotNull(show(guide.first, guide.second, guide.third), "$guide")
            assertEquals(game to true, shown.title to shown.isGame, "$guide")
        }
    }

    @Test
    fun womensTeamsKeepTheirName() {
        assertEquals("England Women v Germany Women", show("England Women v Germany Women")?.title)
        assertEquals("Harbour v Orbit", show("Harbour v Orbit Final")?.title)
    }

    @Test
    fun whatIsNoGameKeepsItsTitle() {
        listOf(
            "Tour of the Alps - Stage 5" to null, "Football - Premier League" to null, "Racing at Ascot" to null, "The Masters" to null, "Night Race" to null,
            "Sportsound" to "Live commentary of City v Rovers. Harbour v Orbit and Pine v Lakers Town.", // about none of the three
            "Darts" to "He is up v the best of them.",
        ).forEach { (title, about) ->
            val shown = assertNotNull(show(title, about = about), title)
            assertEquals(title to false, shown.title to shown.isGame)
        }
    }

    @Test
    fun repeatsAndTalkAreLeftOut() {
        listOf("Football Highlights", "City v Rovers (Repeat)", "Sports News", "Zusammenfassung: City - Rovers", "Matchday: Pre-match").forEach { assertNull(show(it), it) }
        assertNull(show("Match of the Week", about = "Highlights of City v Rovers."))
        assertNull(show("City v Rovers", isRepeat = true))
        assertNotNull(show("City v Rovers", about = "Live from the harbour, with the highlights of the other games."))
        listOf("Arsenal v Chelsea - Rückblick", "Handball: Kiel - Flensburg (Wdh.)", "Ποδόσφαιρο: ΑΕΚ - ΠΑΟΚ (Ε)", "City v Rovers (R)", "Classic Matches: City v Rovers").forEach { assertNull(show(it), it) }
        // These are the names of events.
        listOf("World Baseball Classic: Japan v Cuba", "NHL Winter Classic", "PGA Tour: Harbour Classic", "Spring Classics Cycling").forEach { assertNotNull(show(it), it) }
    }

    @Test
    fun liveIsOnlyWhatTheGuideCallsLive() {
        assertTrue(show("City v Rovers", isLive = true)!!.isLive)
        assertTrue(show("City v Rovers, live")!!.isLive)
        assertTrue(show("Football", about = "Live coverage of City v Rovers.")!!.isLive)
        assertTrue(show("Fußball direkt: Bayern - Dortmund")!!.isLive)
        assertFalse(show("City v Rovers", about = "City meet Rovers at home.")!!.isLive)
    }

    @Test
    fun theSportComesFromTheTitleThenTheRestThenTheChannel() {
        assertEquals(LiveSportKind.AmericanFootball, show("NFL Football")?.kind)
        assertEquals(LiveSportKind.Football, show("Boxing Day Football")?.kind)
        assertEquals(LiveSportKind.Cricket, show("City v Rovers", about = "Live cricket.")?.kind)
        assertEquals(LiveSportKind.Tennis, show("Quarter-final", channel = "Tennis One")?.kind)
        assertEquals(LiveSportKind.Other, show("City v Rovers")?.kind)
        listOf(
            "Ποδόσφαιρο" to LiveSportKind.Football, "Fußball" to LiveSportKind.Football, "Formula 1" to LiveSportKind.Motorsport, "Μπάσκετ" to LiveSportKind.Basketball,
            "Eishockey" to LiveSportKind.IceHockey, "サッカー" to LiveSportKind.Football, "Baloncesto" to LiveSportKind.Basketball,
        ).forEach { (words, kind) -> assertEquals(kind.bit, liveSportsOf(words), words) }
    }

    @Test
    fun channelsThatShowOneGameAreTogether() {
        val listed = listOf(channel("Far", "US | Sports"), channel("Near", "GR | Sports"), channel("Late", "US | Sports"), channel("Race", "US | Motorsport"), channel("Talk", "US | Sports"))
        val guide = LiveTvGuideBuilder(listed, now).apply {
            programme("Far", "Football: Man Utd v Rovers FC", now - hour, now + hour, detail = guideDetail(null, "Live.", false, false))
            programme("Near", "Football", now - hour / 2, now + hour, detail = guideDetail(null, "Live: Rovers v Manchester United in the cup.", false, false))
            programme("Late", "Manchester United v Rovers", now + hour / 2, now + 2 * hour)
            programme("Race", "Formula 1", now - hour, now + hour)
            programme("Talk", "Harbour v Orbit", now + 2 * hour, now + 4 * hour)
        }.build()
        val sport = LiveStations.of(listed, emptyList(), guide, LiveTvCountry.of("GR"), emptySet()).sport(now)
        assertEquals(listOf(LiveSportKind.Football, LiveSportKind.Motorsport), sport.kinds.map { it.first })
        val game = sport.live.first()
        assertEquals("Rovers v Manchester United" to listOf("Near", "Far"), game.title to game.stations.map { it.id })
        assertTrue(game.isLive && game.isGame)
        assertFalse(sport.live.last().isLive)
        assertEquals(listOf("Harbour v Orbit"), sport.later.map { it.title }) // the game that is on isn't also to come
    }

    @Test
    fun whatComesLaterHasTheOwnCountrysAndEverySport() {
        val far = List(200) { channel("Far $it", "US | Sports") }
        val near = channel("Near", "GR | Sports")
        val race = channel("Race", "US | Sports")
        val guide = LiveTvGuideBuilder(far + near + race, now).apply {
            far.forEachIndexed { at, one -> programme(one.id, "Football: City $at v Rovers $at", now + (at + 1) * 60_000L, now + 2 * hour) }
            programme(near.id, "Football: Harbour v Orbit", now + 6 * hour, now + 8 * hour)
            programme(race.id, "Formula 1", now + 7 * hour, now + 9 * hour)
            programme(race.id, "Formula 1: Tomorrow", now + 20 * hour, now + 22 * hour)
        }.build()
        val stations = LiveStations.of(far + near + race, emptyList(), guide, LiveTvCountry.of("GR"), emptySet())
        val sport = stations.sport(now)
        assertEquals(30, sport.later.count { it.kind == LiveSportKind.Football })
        assertEquals(listOf("Harbour v Orbit", "Formula 1"), sport.later.takeLast(2).map { it.title })
        assertEquals(sport.later.map { it.startMs }.sorted(), sport.later.map { it.startMs })
        assertEquals(30 to "Harbour v Orbit", sport.soon.size to sport.soon.last().title)
        assertEquals(listOf("City 0 v Rovers 0", "Harbour v Orbit"), sport.later.nearest(2).map { it.title })
        // The same channels stay for hours, and the programmes that are gone through move on.
        assertEquals(listOf("Formula 1: Tomorrow"), stations.sport(now + 10 * hour).later.map { it.title })
        assertEquals(sport.later.map { it.title }, stations.sport(now).later.map { it.title })
    }

    @Test
    fun aChannelForEverythingShowsSportToo() {
        val listed = listOf(channel("One", "General"), channel("Two", "General"), channel("Three", "General"))
        val guide = LiveTvGuideBuilder(listed, now).apply {
            programme("One", "NHL: Harbour v Orbit", now - hour, now + hour)
            programme("Two", "Kids v Parents", now - hour, now + hour)
            programme("Three", "The Football Academy", now - hour, now + hour)
        }.build()
        assertEquals(listOf("Harbour v Orbit"), LiveStations.of(listed, emptyList(), guide, null, emptySet()).sport(now).live.map { it.title })
    }

    @Test
    fun aSavedGuideKeepsTheGames() {
        val listed = listOf(channel("One"))
        val guide = LiveTvGuideBuilder(listed, now).apply {
            programme("One", "Football", now, now + hour, listOf("Sports", "Football"), guideDetail("The\tcup", "City v Rovers", true, false))
            programme("One", "Quiz", now + hour, now + 2 * hour, detail = guideDetail(null, "Two families play.", false, false))
        }.build()
        val lines = buildList { guide.save(listed, now) { add(it) } }
        val read = assertNotNull(savedLiveTvGuide(lines.asSequence(), listed)).guide.programmesFor(listed[0])
        assertEquals(listOf("The cup¦Live. City v Rovers", null), read.map { it.detail })
        assertEquals(LiveSportKind.Football.bit to LiveTopic.Sport.bit, read[0].sports to read[0].topics)
        // As Rust writes it.
        val rust = lines.first() + "\nc\tone\n$now\t${now + hour}\tCup\tSports, Tennis\t¦Live. A v B"
        assertEquals(LiveSportKind.Tennis.bit, savedLiveTvGuide(rust.lineSequence(), listed)!!.guide.programmesFor(listed[0]).single().sports)
    }
}
