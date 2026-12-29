package com.nuvio.app.features.livetv

/*
 * What a TV channel or a programme is about, by the words that providers, add-ons and guides use for it. The app for TV
 * and computers has the same words in `topics.rs`.
 */

/** What the live collections are sorted by. */
internal enum class LiveTopic {
    /** The viewer's favourites and what they watched last. */
    Mine,
    Sport,
    News,
    Films,
    Shows,
    Kids,
    Documentary,
    Music,

    /** Channels from where the viewer is. */
    Country;

    val bit: Int get() = 1 shl ordinal
}

/**
 * Words by topic, in small letters and without accents. One that ends in `*` also starts longer words, and `_` joins
 * words that only count together.
 */
private val TopicWords: Map<LiveTopic, String> = mapOf(
    LiveTopic.Sport to "sport* espn* bein* dazn eurosport* football futbol* fussball* fodbold* fotball* fotboll* voetbal* soccer " +
        "calcio futebol* basket* nba nfl mlb nhl ufc mma wwe boxing boxen tennis tenis golf cricket rugby racing " +
        "motogp motorsport* f1 formula_1 formel_1 bundesliga laliga la_liga liga_1 ligue_1 premier_league serie_a " +
        "champions_league setanta supersport* tsn sportsnet* willow olympi* deporte* esporte* αθλητ* ποδοσφ* " +
        "спорт* футбол* матч رياض* الرياض* كرة ספורט खेल",
    LiveTopic.News to "news* nachrichten noticia* noticias notizie nieuws nyheter nyheder nyhet* uutiset wiadomosci zpravy " +
        "spravy hirek hirado stiri vijesti vesti novosti novinite haber* ειδησ* ενημερ* новин* новост* вести " +
        "اخبار* الاخبار* חדשות समाचार info infos informat* informac* cnn* msnbc cnbc bloomberg aljazeera " +
        "al_jazeera euronews* france_24 franceinfo bfm* cnews lci ntv welt tagesschau* weather wetter meteo wion " +
        "ndtv politic* politik* current_affairs business",
    LiveTopic.Films to "film* movie* cine cinem* cinema* kino* pelicul* ταινι* κινηματ* кино* фильм* филм* فيلم* افلام* الافلام* " +
        "سينما* السينما* סרט* sinema* elokuv* hbo showtime starz cinemax amc tcm premiere* thriller* horror* " +
        "western* action romance* blockbuster* hollywood bollywood phim फिल्म* मूवी*",
    LiveTopic.Shows to "series serie serien serier seriale* seriali serial serials seriad* sorozat* dizi* σειρ* сериал* серіал* " +
        "مسلسل* المسلسل* סדרות entertainment unterhaltung divertissement entreten* intratten* ψυχαγωγ* развлек* " +
        "розваг* eglence* rozryw* zabav* ترفيه* بيدור drama* comedy comedies comedie comedia* komodie* komedi* " +
        "sitcom* show shows tvshow* reality quiz telenovela* novela* anime general generalist* variety soap* 24_7",
    LiveTopic.Kids to "kids kid kidz children* child kinder* enfant* jeunesse infantil* nino ninos bambini ragazzi crianca* " +
        "desenho* cartoon* cartoni toon* boomerang nick nickel* nickt* nickj* disney* junior* jr baby* cbeebies " +
        "cbbc kika gulli tiji toggo dzieci* bajk* detsk* deti copii barn born lapset gyerek* mese cocuk* παιδι* " +
        "детск* дети дитяч* اطفال* الاطفال* ילדים youth jugend* pokemon* peppa animation* zeichentrick* बच्च*",
    LiveTopic.Documentary to "docu* doku* doc docs ντοκιμαντερ* документал* وثائق* الوثائق* דוקו* תיעוד* discovery* geographic natgeo* " +
        "nature natur natura history historia histoire science* wissen* wild animal* planet* explorer* knowledge* " +
        "educat* belgesel* smithsonian curiosity*",
    LiveTopic.Music to "music* musik* musiq* muzik* muzyk* muzic* glazb* hudba hudebn* hudobn* zene* μουσικ* музык* музик* موسيق* " +
        "الموسيق* اغاني* מוזיקה מוסיקה संगीत mtv vh1 vevo mezzo trace hits concert* koncert* stingray* karaoke " +
        "ballet* dance rock jazz pop",
)

/** Languages that don't put spaces between words, so these count wherever they stand. */
private val TopicParts: Map<LiveTopic, String> = mapOf(
    LiveTopic.Sport to "体育 體育 足球 スポーツ 스포츠 กีฬา",
    LiveTopic.News to "新闻 新聞 ニュース 뉴스 ข่าว",
    LiveTopic.Films to "电影 電影 映画 영화 หนัง ภาพยนตร์",
    LiveTopic.Shows to "电视剧 電視劇 综艺 綜藝 ドラマ 드라마 예능 ละคร",
    LiveTopic.Kids to "少儿 少兒 儿童 兒童 キッズ 子供 어린이 키즈 การ์ตูน",
    LiveTopic.Documentary to "纪录 紀錄 纪实 紀實 ドキュメンタリー 다큐 สารคดี",
    LiveTopic.Music to "音乐 音樂 音楽 음악 เพลง",
)

/** Channels for adults. They are never put into a collection. */
private const val AdultWords = "xxx* porn* adult adults adulte* adulto* erotic* erotik* erotyk* erotica sexy playboy* brazzers* hustler* " +
    "dorcel* redlight взросл* эротик* για_ενηλικες"

/** A country: its codes in playlists and guides, and its names in English and its own language. */
private val CountryWords: Map<String, String> = mapOf(
    "AE" to "ae uae emirates الامارات",
    "AR" to "ar arg argentin*",
    "AT" to "at aut austria* osterreich*",
    "AU" to "au aus australia*",
    "BE" to "be bel belgi*",
    "BG" to "bg bul bulgaria* българ*",
    "BR" to "br bra brazil* brasil*",
    "CA" to "ca can canad*",
    "CH" to "ch sui switzerland swiss schweiz* suisse svizzera",
    "CL" to "cl chi chile*",
    "CO" to "co col colombia*",
    "CY" to "cy cyp cyprus κυπρ*",
    "CZ" to "cz cze czech* cesk* cesko",
    "DE" to "de ger deu german* deutsch*",
    "DK" to "dk den denmark danish danmark dansk*",
    "EE" to "ee est estonia* eesti",
    "EG" to "eg egy egypt* مصر*",
    "ES" to "es esp spain spanish espana espanol*",
    "FI" to "fi fin finland finnish suomi",
    "FR" to "fr fra france french francais*",
    "GB" to "uk gb gbr united_kingdom britain british england english",
    "GR" to "gr gre grc greece greek* ελλαδα ελλην* ellada hellas",
    "HK" to "hk hkg hong_kong 香港",
    "HR" to "hr cro croatia* hrvatsk*",
    "HU" to "hu hun hungar* magyar*",
    "ID" to "id idn indonesia*",
    "IE" to "ie irl ireland irish",
    "IL" to "il isr israel* ישראל*",
    "IN" to "in ind india* hindi भारत*",
    "IS" to "is isl iceland* island islenzk*",
    "IT" to "it ita ital*",
    "JP" to "jp jpn japan* 日本",
    "KR" to "kr kor korea* 한국",
    "LT" to "lt ltu lithuania* lietuv*",
    "LU" to "lu lux luxemb* letzebuerg*",
    "LV" to "lv lva latvia* latvij*",
    "MT" to "mt mlt malta maltese",
    "MX" to "mx mex mexic*",
    "MY" to "my mys malaysia*",
    "NL" to "nl ned nld netherlands dutch nederland* holland",
    "NO" to "no nor norway norwegian norge norsk*",
    "NZ" to "nz nzl new_zealand",
    "PE" to "pe per peru*",
    "PH" to "ph phl philippin* pinoy filipin* pilipinas",
    "PL" to "pl pol poland polish polsk*",
    "PT" to "pt por portug*",
    "RO" to "ro rou rom romania* roman",
    "RS" to "rs srb serbia* srbija srpsk* србиј*",
    "SA" to "sa ksa saudi* السعودية",
    "SE" to "se swe sweden swedish sverige svensk*",
    "SG" to "sg sgp singapore*",
    "SI" to "si slo svn slovenia* slovenija slovenski slovenske",
    "SK" to "sk svk slovak* slovensko slovensky slovenska",
    "TR" to "tr tur turkey turkish turk* turkiye",
    "US" to "us usa united_states american",
    "TH" to "th tha thai* ไทย",
    "TW" to "tw twn taiwan* 台灣 台湾",
    "UA" to "ua ukr ukrain* україн*",
    "VN" to "vn vnm vietnam* viet_nam",
    "ZA" to "za rsa south_africa*",
)

/** Small letters without their accents, so that "Películas" and "ΤΑΙΝΙΕΣ" are found by one spelling. */
internal val PlainLetters: Map<Char, Char> = buildMap {
    fun put(letters: String, plain: Char) = letters.forEach { put(it, plain) }
    put("àáâãäåāăą", 'a')
    put("çćč", 'c')
    put("ďđ", 'd')
    put("èéêëēęě", 'e')
    put("ğ", 'g')
    put("ìíîïīı", 'i')
    put("łľ", 'l')
    put("ñńň", 'n')
    put("òóôõöøőō", 'o')
    put("ř", 'r')
    put("śšşș", 's')
    put("ťţț", 't')
    put("ùúûüűůū", 'u')
    put("ýÿ", 'y')
    put("źżž", 'z')
    put("ά", 'α')
    put("έ", 'ε')
    put("ή", 'η')
    put("ίϊΐ", 'ι')
    put("ό", 'ο')
    put("ύϋΰ", 'υ')
    put("ώ", 'ω')
    put("ς", 'σ')
    put("ё", 'е')
    put("أإآ", 'ا')
}

/** Vowel signs and accents belong to the letter before them. */
private fun Char.isMark(): Boolean = code in 0x900..0x903 || code in 0x93A..0x94F || code == 0xE31 || code in 0xE34..0xE3A || code in 0xE47..0xE4E

/** Accents that are written apart from their letters are left out. */
private fun Char.isLooseAccent(): Boolean = code in 0x300..0x36F || code in 0x64B..0x65F

/** The words of this text, in small letters without accents, with one space between them. */
internal fun String.plainWords(): String = buildString(length) {
    for (letter in this@plainWords.lowercase()) {
        when {
            letter.isLooseAccent() -> Unit
            letter == 'ß' -> append("ss")
            letter.isLetterOrDigit() || letter.isMark() || letter.isSurrogate() -> append(PlainLetters[letter] ?: letter)
            isNotEmpty() && last() != ' ' -> append(' ')
        }
    }
    if (isNotEmpty() && last() == ' ') deleteAt(lastIndex)
}

/** Finds which of its words a text has. */
internal class WordFinder {
    private val whole = HashMap<String, Int>()
    private val starts = HashMap<Char, MutableList<Pair<String, Int>>>()
    private val joined = mutableListOf<Pair<String, Int>>()
    private val anywhere = mutableListOf<Pair<String, Int>>()

    fun add(words: String, bit: Int) = words.split(' ').forEach { word ->
        when {
            '_' in word -> joined += word.trimEnd('*').replace('_', ' ') to bit
            word.endsWith('*') -> starts.getOrPut(word[0], ::mutableListOf) += word.dropLast(1) to bit
            else -> whole[word] = (whole[word] ?: 0) or bit
        }
    }

    fun addAnywhere(part: String, bit: Int) {
        anywhere += part to bit
    }

    fun find(plain: String): Int {
        if (plain.isEmpty()) return 0
        var found = 0
        for (word in plain.splitToSequence(' ')) {
            val bits = whole[word]
            if (bits != null) {
                found = found or bits
            } else {
                word.firstOrNull()?.let(starts::get)?.forEach { (start, bit) -> if (word.startsWith(start)) found = found or bit }
            }
        }
        for ((words, bit) in joined) {
            val at = plain.indexOf(words)
            if (at == 0 || (at > 0 && plain[at - 1] == ' ')) found = found or bit
        }
        if (plain.any { it.code > 0x7F }) {
            for ((part, bit) in anywhere) if (part in plain) found = found or bit
        }
        return found
    }
}

private val Topics by lazy {
    WordFinder().apply {
        TopicWords.forEach { (topic, words) -> add(words, topic.bit) }
        TopicParts.forEach { (topic, parts) -> parts.split(' ').forEach { addAnywhere(it, topic.bit) } }
    }
}

private val Adults by lazy { WordFinder().apply { add(AdultWords, 1) } }

/** What a group, a name, a genre or a guide's category is about, as [LiveTopic.bit]s. */
internal fun liveTopicsOf(text: String): Int = Topics.find(text.plainWords())

/** Whether a group or a channel is for adults. */
internal fun isAdultLiveTv(text: String): Boolean {
    if ("18+" in text || "+18" in text) return true
    // A channel with cartoons in the evening.
    return Adults.find(text.plainWords().replace("adult swim", "")) != 0
}

/** Tells which channels come from one country. */
internal class LiveTvCountry private constructor(words: List<String>) {
    private val codes = words.takeWhile { it.length <= 3 && it.isAscii() }
    private val names = WordFinder().apply {
        words.filter { it.length > 3 || !it.isAscii() }.forEach { word ->
            if (word.all { it.code < 0x3000 }) add(word, 1) else addAnywhere(word, 1)
        }
    }

    private val capitals = codes.mapTo(HashSet()) { it.uppercase() }

    /** By the group ("Greece", "GR | News", "News GR"), the name ("GR: ERT 1"), the guide's id ("ert1.gr") or what the playlist says. */
    fun has(channel: LiveTvChannel): Boolean =
        hasGroup(channel.group) || hasName(channel.name, channel.group) || hasGuide(channel.guideId.orEmpty()) || isIn(channel.country)

    fun hasGroup(group: String): Boolean =
        codes.any { group.isLabelled(it) } || !group.isElsewhere() && (group.isMarked() || endsGroup(group)) || names.find(group.plainWords()) != 0

    fun hasName(name: String, group: String = ""): Boolean =
        codes.any { name.isLabelled(it) } || name.isMarked() && !name.isLabelledElsewhere() && !group.isElsewhere()

    /** Whether one of [countries], as "GR;CY", is this one. */
    fun isIn(countries: String?): Boolean = countries?.split(';', ',', '/', '|')
        ?.any { country -> codes.any { it.equals(country.trim(), ignoreCase = true) } || names.find(country.plainWords()) != 0 } == true

    /** Whether a code stands alone between bars or in brackets, as in "VIP | UK | One" and "One (UK)". */
    private fun String.isMarked(): Boolean = any { it in Marks } &&
        split(*Marks).any { part -> part.trim().let { it != EasternTime && it in capitals } }

    /** "SPORTS UK" and "Sport-UK HD". Not when the code is a word that groups can end with too, as in "LOVE IT". */
    private fun endsGroup(group: String): Boolean {
        val words = group.split(' ', '-', '/', '|').map { word -> word.trim { !it.isLetterOrDigit() } }
        val last = words.indexOfLast { it.isNotEmpty() && it.lowercase() !in QualityWords }
        return last > 0 && words[last] !in CodesThatAreWords && words[last] in capitals
    }

    /**
     * "US | Locals". What stands further back is then no country: American channels carry their state, as in "FOX 11 (CA)",
     * which is not Canada.
     */
    private fun String.isLabelledElsewhere(): Boolean {
        val start = trimStart { !it.isLetterOrDigit() }
        val label = start.takeWhile(Char::isLetterOrDigit)
        if (label in capitals) return false
        val isCode = label.all { it in 'A'..'Z' } && label.lowercase() in CountryCodes
        // "NO LIMITS" is no Norwegian channel.
        return isCode && (label !in CodesThatAreWords || start.drop(label.length).trimStart().firstOrNull()?.isLetterOrDigit() != true)
    }

    /** For a group, "United States" says it too. A channel's name can hold a country without being from there: "France 24 (UK)". */
    private fun String.isElsewhere(): Boolean = isLabelledElsewhere() || plainWords().let { AllCountries.find(it) != 0 && names.find(it) == 0 }

    fun hasGuide(id: String): Boolean {
        val end = id.substringBefore('@').substringAfterLast('.', "") // some guides write "ert1.gr@hd"
        return end.isNotEmpty() && codes.any { it.equals(end, ignoreCase = true) }
    }

    companion object {
        private val Marks = charArrayOf('|', '┃', '(', ')', '[', ']')
        private const val EasternTime = "EST"
        private val QualityWords = setOf("sd", "hd", "fhd", "uhd", "4k")
        private val CodesThatAreWords = setOf("AT", "BE", "CAN", "DE", "DEN", "ES", "IN", "IS", "IT", "MY", "NO", "PER")

        /** The codes of the countries it knows. */
        val codes: Set<String> get() = CountryWords.keys

        fun of(code: String?): LiveTvCountry? = CountryWords[code?.uppercase()]?.let { LiveTvCountry(it.split(' ')) }
    }
}

private fun String.isAscii(): Boolean = all { it.code < 0x80 }

/** Whether this starts with a [code] that something else follows, as in "UK: One" and "[UK] One", or is only that. */
private fun String.isLabelled(code: String): Boolean {
    val text = trimStart { !it.isLetterOrDigit() }
    // "It Takes Two" and "No Limits" are names, so the code has capitals and a sign behind it.
    if (!text.startsWith(code.uppercase())) return false
    val rest = text.drop(code.length).trimStart()
    return rest.isEmpty() || !rest[0].isLetterOrDigit()
}

/** The names of every country. */
private val AllCountries by lazy {
    WordFinder().apply {
        CountryWords.values.forEach { words -> words.split(' ').filter { it.length > 3 && it.isAscii() }.forEach { add(it, 1) } }
    }
}

private val CountryCodes: Set<String> by lazy {
    CountryWords.values.flatMapTo(HashSet()) { words -> words.split(' ').filter { it.length in 2..3 && it.isAscii() } }
}

/** This channel's name without the country before it: "UK: One" is "One". */
internal fun String.withoutCountryLabel(): String {
    val start = trimStart { !it.isLetterOrDigit() }
    val label = start.takeWhile { it in 'A'..'Z' }
    if (label.lowercase() !in CountryCodes) return this
    val rest = start.drop(label.length).trimStart()
    val after = rest.trimStart(':', '|', ']', ')', '-', '•', '┃', '★', ' ')
    return if (after.length < rest.length && after.isNotEmpty()) after else this
}
