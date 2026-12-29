package com.nuvio.app.features.livetv

/*
 * Which sport and which game a programme shows, from nothing but the playlist's own guide. The reader in Rust
 * (`live_guide.rs`) keeps the same part of a description as [guideDetail].
 */

/** The sports that live sport is sorted by. The one that is more exact comes first, as "NFL Football" has the words of two. */
internal enum class LiveSportKind {
    AmericanFootball, Football, Basketball, Tennis, Motorsport, Baseball, IceHockey, Cricket, Rugby, Golf, Fighting, Cycling, Athletics,
    Handball, Volleyball, WinterSports, HorseRacing, Darts, Other;

    val bit: Int get() = 1 shl ordinal
}

/** Words by sport, written as those of the topics. */
private val SportWords: Map<LiveSportKind, String> = mapOf(
    LiveSportKind.AmericanFootball to "nfl ncaaf superbowl super_bowl american_football college_football redzone cfl",
    LiveSportKind.Football to "football futbol* fussball* fodbold* fotball* fotboll* fotbal* voetbal* soccer calcio futebol* ποδοσφ* футбол* " +
        "fudbal* nogomet* pilka_nozna jalkapallo* labdarug* bong_da bundesliga laliga la_liga liga_1 ligue_1 ligue_2 premier_league serie_a " +
        "serie_b champions_league europa_league conference_league uefa fifa efl fa_cup carabao_cup eredivisie mls copa_* libertadores coppa_*",
    LiveSportKind.Basketball to "basket* nba wnba ncaab euroleague* baloncesto basquet* pallacanestro koszykow* kosarka* μπασκετ баскетбол*",
    LiveSportKind.Tennis to "tennis tenis atp wta wimbledon roland_garros τενις теннис* теніс*",
    LiveSportKind.Motorsport to "motogp moto2 moto3 motorsport* motor_sport motorsports f1 f2 formula_1 formula_one formel_1 formule_1 formula_e " +
        "nascar indycar wrc rally rallye superbike* grand_prix dakar motocross supercars μηχανοκινητ* автоспорт*",
    LiveSportKind.Baseball to "baseball mlb beisbol* бейсбол*",
    LiveSportKind.IceHockey to "hockey nhl khl eishockey ishockey hokej* jaakiekko* хоккей* хокей*",
    LiveSportKind.Cricket to "cricket ipl t20 big_bash test_match क्रिकेट",
    LiveSportKind.Rugby to "rugby* rygbi rugbai six_nations nrl top_14",
    LiveSportKind.Golf to "golf* pga ryder_cup",
    LiveSportKind.Fighting to "boxing boxen boxe boxeo ufc mma wwe aew wrestling kickbox* judo karate πυγμαχ* бокс* fight_night",
    LiveSportKind.Cycling to "cycling tour_de_france giro_d_italia vuelta radsport ciclismo cyclisme wielrennen ποδηλασ* велоспорт*",
    LiveSportKind.Athletics to "athletics leichtathletik atletismo athletisme atletica marathon diamond_league",
    LiveSportKind.Handball to "handball* handbal handboll haandbold handbold balonmano pallamano χαντμπολ гандбол*",
    LiveSportKind.Volleyball to "volley* voleibol voleybol pallavolo siatkow* βολει волейбол*",
    LiveSportKind.WinterSports to "ski skiing biathlon* skispr* snowboard* bobsleigh curling figure_skating wintersport* winter_sport* eiskunstlauf",
    LiveSportKind.HorseRacing to "horse_racing racing_from itv_racing stv_racing racing_tv hippique* pferderennen galopp* equestrian* show_jumping dressage",
    LiveSportKind.Darts to "darts snooker billard* billiard*",
)

private val SportParts: Map<LiveSportKind, String> = mapOf(
    LiveSportKind.Football to "足球 サッカー 축구 ฟุตบอล",
    LiveSportKind.Basketball to "篮球 籃球 バスケ 농구",
    LiveSportKind.Tennis to "网球 網球 テニス 테니스",
    LiveSportKind.Baseball to "棒球 野球 야구",
    LiveSportKind.Volleyball to "排球 バレーボール 배구",
)

private val Sports by lazy {
    WordFinder().apply {
        SportWords.forEach { (kind, words) -> add(words, kind.bit) }
        SportParts.forEach { (kind, parts) -> parts.split(' ').forEach { addAnywhere(it, kind.bit) } }
    }
}

/** The sports that [text] names, as [LiveSportKind.bit]s. */
internal fun liveSportsOf(text: String): Int = Sports.find(text.plainWords().replace("boxing day", ""))

/** The guide says that it happens now. */
private val LiveWords = WordFinder().apply {
    add("live en_direct direkt en_vivo en_directo ao_vivo in_diretta diretta canli na_zywo ζωντανα μεταδοση_απευθειας прямой_эфир прямая_трансляция наживо مباشر beo", 1)
    addAnywhere("直播", 1)
    addAnywhere("生中継", 1)
}

/** It was played before, or people only talk about it. */
private val OverWords = WordFinder().apply {
    add(
        "highlight* repeat replay* rerun revisited classic_match* classic_game* classic_fight* classic_moment* archive* best_of greatest funniest played_yesterday a_look_back review " +
            "pre_match prematch post_match postmatch preview* magazine* interview* podcast documentary phone_in talk_in news wiederholung zusammenfassung* rueckblick ruckblick wdh " +
            "resumen* resume resumes rediffusion repeticion differita sintesi samenvatting* herhaling powtorka skrot* στιγμιοτυπα επαναληψη " +
            "обзор повтор ozet* tekrar melhores_momentos reprise",
        1,
    )
}

/** How some guides mark a repeat behind the title. Greek ones write an epsilon. */
private val RepeatSign = Regex("""\((R|Rpt|Ε|E)\)""")

/** Between the two parts of [LiveTvProgramme.detail]: the title of the episode, and the description. */
private const val DetailMark = '¦'
private const val DetailLength = 220
private val DetailWords = Regex("""(^|[^\p{L}])(v|vs|live|direct|directo|direkt|diretta|vivo|canl[ıi]|żywo|beo|highlights|repeat|ζωντανά|прям\p{L}*|مباشر)([^\p{L}]|$)|(^| )@ """, RegexOption.IGNORE_CASE)

/**
 * What to keep of a programme's [episode] title and [description] to find its game later. Null when they can't hold one,
 * as there are up to tens of thousands of programmes.
 */
internal fun guideDetail(episode: String?, description: String?, isLive: Boolean, isRepeat: Boolean): String? {
    val about = description?.beginning()?.takeIf(DetailWords::containsMatchIn).orEmpty()
    val marked = listOfNotNull("Live.".takeIf { isLive }, "Repeat.".takeIf { isRepeat }, about.takeIf(String::isNotEmpty)).joinToString(" ")
    val name = episode?.beginning().orEmpty()
    return if (name.isEmpty() && marked.isEmpty()) null else "${name.replace(DetailMark, '|')}$DetailMark$marked"
}

/** Never ends in the middle of an emoji. */
private fun String.beginning(): String = take(DetailLength).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }

/** Two sides, as the guide writes them. */
internal class LiveSides(val home: String, val between: String, val away: String) {
    val title: String get() = "$home $between $away"

    /** The same for "Man Utd v Arsenal FC" and "Arsenal - Manchester United". */
    val key: String get() = listOf(home, away).map(::sideKey).sorted().joinToString("|")

    private fun sideKey(side: String): String {
        val words = side.plainWords().split(' ')
        return words.filter { it !in ClubLetters }.ifEmpty { words }.joinToString(" ") { ShortWords[it] ?: it }
    }

    private companion object {
        val ClubLetters = setOf("fc", "afc", "cf", "sc", "ac", "fk", "bc", "the", "live", "hd")
        val ShortWords = mapOf("man" to "manchester", "utd" to "united")
    }
}

/** What a programme of a sports channel, or one about sport, shows. */
internal class LiveSportShow(
    val kind: LiveSportKind,
    /** The game, or the programme's own title. */
    val title: String,
    /** The programme's title when the game was only in its description. */
    val caption: String?,
    val isGame: Boolean,
    /** Only when the guide says so. */
    val isLive: Boolean,
    /** The same for all that show the same. */
    val key: String,
)

/**
 * Whether a programme of a channel for everything, about which the guide says nothing, is sport after all: "Live: NFL",
 * "Hockey: City v Rovers". Only a look at the title, as there are tens of thousands of them.
 */
internal fun LiveTvProgramme.isSportByTitle(): Boolean =
    (title.contains("live", ignoreCase = true) || title.contains(" v ") || title.contains(" vs", ignoreCase = true) || title.contains(" @ ") || detail?.contains("Live") == true) &&
        liveSportsOf(title) != 0

/** Null when it isn't sport that happens now: a repeat, the highlights, or news. */
internal fun liveSportShowOf(programme: LiveTvProgramme, channel: LiveTvChannel): LiveSportShow? {
    val title = programme.title
    val plain = title.plainWords()
    val episode = programme.detail?.substringBefore(DetailMark).orEmpty()
    val about = programme.detail?.substringAfter(DetailMark).orEmpty()
    if (RepeatSign.containsMatchIn(title) || OverWords.find(plain) != 0 || OverWords.find(episode.plainWords()) != 0) return null
    // Many a description says "after the highlights", so only how it begins counts.
    if (OverWords.find(about.split(' ').take(4).joinToString(" ").plainWords()) != 0) return null
    val shown = sidesIn(title, isTitle = true) ?: sidesIn(episode, isTitle = true)
    // Guides cut a long title and go on in the description: "Detroit Lions..." and "@ Chicago Bears."
    val sides = shown ?: sidesIn(if (title.endsWith("...") || title.endsWith('…')) "${title.trimEnd('.', '…')} $about" else about, isTitle = false)
    val sports = liveSportsOf(title).ifNone { liveSportsOf(episode) }.ifNone { programme.sports }.ifNone { liveSportsOf(about) }.ifNone { liveSportsOf(channel.name) }
    return LiveSportShow(
        kind = LiveSportKind.entries.firstOrNull { sports and it.bit != 0 } ?: LiveSportKind.Other,
        title = sides?.title ?: title,
        caption = title.takeIf { sides != null && !(it.contains(sides.home) && it.contains(sides.away)) },
        isGame = sides != null,
        isLive = LiveWords.find(plain) != 0 || LiveWords.find("$episode $about".plainWords()) != 0,
        key = sides?.key ?: title.eventKey(),
    )
}

private inline fun Int.ifNone(other: () -> Int): Int = if (this != 0) this else other()

/** The same for "Live: Night Race", "Night Race (live)" and "NIGHT RACE". */
private fun String.eventKey(): String = plainWords().split(' ').filter { it != "live" && it != "hd" }.joinToString(" ").ifEmpty { this }

private val Between = setOf("v", "v.", "vs", "vs.", "VS", "Vs", "@")
/** These stand between two names too, but between much else as well. */
private val MaybeBetween = setOf("-", "–", "—", "at", "x")
private val InNames = setOf("de", "da", "do", "del", "di", "du", "la", "le", "el", "&", "von", "van", "ve")
private const val WordsInName = 5

/** No team is called this. Written as plain words. */
private val NotTeams = WordFinder().apply {
    add(
        "live hd uhd 4k sport sports coverage commentary match game stage etappe etape round runde day tag week part episode folge final finals " +
            "semi quarter qualifying practice race racing grand prix open masters cup championship* tour series season league liga ligue show studio " +
            "today tonight monday tuesday wednesday thursday friday saturday sunday matchday spieltag group gruppe the_best women men",
        1,
    )
}

private val Womens = setOf("women", "men")

private fun String.isNameWord(): Boolean = firstOrNull { it.isLetterOrDigit() }?.let { it.isDigit() || !it.isLowerCase() } == true

/** Whether the name ends with this word. */
private fun String.endsName(): Boolean = last() in ".,:;!?)" && this !in Abbreviations
private val Abbreviations = setOf("St.", "1.", "F.C.", "A.C.")

/**
 * The two sides of the one game in [text]. Null when there is none, or when there are several, as then the programme is
 * about none of them. In a sentence only "v" and its like count.
 */
internal fun sidesIn(text: String, isTitle: Boolean): LiveSides? {
    if (text.length < 5 || ' ' !in text) return null
    val words = text.split(' ').filter(String::isNotEmpty)
    var found: LiveSides? = null
    for (index in 1 until words.size - 1) {
        if (words[index] !in Between) continue
        val sides = sidesAt(words, index) ?: continue
        if (found != null && found.key != sides.key) return null
        found = found ?: sides
    }
    if (found != null || !isTitle) return found
    val index = words.indices.singleOrNull { words[it] in MaybeBetween } ?: return null
    if (index == 0 || index == words.lastIndex) return null
    val sides = sidesAt(words, index) ?: return null
    // "Football - Premier League" and "Tour of the Alps - Stage 5" are no games.
    val isGame = listOf(sides.home, sides.away).none { side -> side.plainWords().let { NotTeams.find(it) != 0 || Sports.find(it) != 0 } || side.none(Char::isLetter) }
    // Nothing else may stand around them.
    val rest = words.size - 1 - sides.home.split(' ').size - sides.away.split(' ').size
    return sides.takeIf { isGame && (rest == 0 || words.any { it.endsWith(':') }) }
}

private fun sidesAt(words: List<String>, index: Int): LiveSides? {
    val home = ArrayDeque<String>()
    var at = index - 1
    while (at >= 0 && home.size < WordsInName) {
        val word = words[at]
        if (home.isNotEmpty() && word.endsName()) break
        if (word.startsWith('(')) {
            home.addFirst(word.drop(1))
            break
        }
        if (!word.isNameWord() && word !in InNames) break
        home.addFirst(word.trimEnd('.', ',', ':', ';'))
        at--
    }
    while (home.isNotEmpty() && (home.first() in InNames || home.size > 1 && home.first().isNoise())) home.removeFirst()

    val away = ArrayDeque<String>()
    at = index + 1
    while (at < words.size && away.size < WordsInName) {
        val word = words[at]
        if (word.startsWith('(') || !word.isNameWord() && word !in InNames) break
        away.addLast(if (word in Abbreviations) word else word.trimEnd('.', ',', ':', ';', '!', '?', ')'))
        if (word.endsName()) break
        at++
    }
    while (away.isNotEmpty() && (away.last() in InNames || away.size > 1 && away.last().isNoise() && away.last().lowercase() !in Womens)) away.removeLast()
    if (home.isEmpty() || away.isEmpty()) return null
    return LiveSides(home.joinToString(" "), words[index].trimEnd('.').lowercase(), away.joinToString(" "))
}

private fun String.isNoise(): Boolean = plainWords().let { it.isEmpty() || NotTeams.find(it) != 0 || Sports.find(it) != 0 }
