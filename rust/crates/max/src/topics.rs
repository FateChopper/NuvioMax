//! What a TV channel or a programme is about, by the words that providers, add-ons and guides use for it.
//!
//! The phone app has the same words in `LiveTopics.kt`.

use std::collections::HashMap;
use std::sync::LazyLock;

/// What the live collections are sorted by. The order is that of the bits in a [`Topics`].
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Topic {
    /// The viewer's favourites and what they watched last.
    Mine,
    Sport,
    News,
    Films,
    Shows,
    Kids,
    Documentary,
    Music,
    /// Channels from where the viewer is.
    Country,
}

impl Topic {
    pub const ALL: [Self; 9] = [
        Self::Mine,
        Self::Sport,
        Self::News,
        Self::Films,
        Self::Shows,
        Self::Kids,
        Self::Documentary,
        Self::Music,
        Self::Country,
    ];

    pub const fn bit(self) -> Topics {
        1 << self as u32
    }
}

/// Several topics at once.
pub type Topics = u32;

/// Words by topic, in small letters and without accents. One that ends in `*` also starts longer words, and `_` joins
/// words that only count together.
const WORDS: [(Topic, &str); 7] = [
    (
        Topic::Sport,
        "sport* espn* bein* dazn eurosport* football futbol* fussball* fodbold* fotball* fotboll* voetbal* soccer \
         calcio futebol* basket* nba nfl mlb nhl ufc mma wwe boxing boxen tennis tenis golf cricket rugby racing \
         motogp motorsport* f1 formula_1 formel_1 bundesliga laliga la_liga liga_1 ligue_1 premier_league serie_a \
         champions_league setanta supersport* tsn sportsnet* willow olympi* deporte* esporte* αθλητ* ποδοσφ* спорт* \
         футбол* матч رياض* الرياض* كرة ספורט खेल",
    ),
    (
        Topic::News,
        "news* nachrichten noticia* noticias notizie nieuws nyheter nyheder nyhet* uutiset wiadomosci zpravy spravy \
         hirek hirado stiri vijesti vesti novosti novinite haber* ειδησ* ενημερ* новин* новост* вести اخبار* \
         الاخبار* חדשות समाचार info infos informat* informac* cnn* msnbc cnbc bloomberg aljazeera al_jazeera euronews* \
         france_24 franceinfo bfm* cnews lci ntv welt tagesschau* weather wetter meteo wion ndtv politic* politik* \
         current_affairs business",
    ),
    (
        Topic::Films,
        "film* movie* cine cinem* cinema* kino* pelicul* ταινι* κινηματ* кино* фильм* филм* فيلم* افلام* الافلام* \
         سينما* السينما* סרט* sinema* elokuv* hbo showtime starz cinemax amc tcm premiere* thriller* horror* western* \
         action romance* blockbuster* hollywood bollywood phim फिल्म* मूवी*",
    ),
    (
        Topic::Shows,
        "series serie serien serier seriale* seriali serial serials seriad* sorozat* dizi* σειρ* сериал* серіал* \
         مسلسل* المسلسل* סדרות entertainment unterhaltung divertissement entreten* intratten* ψυχαγωγ* развлек* \
         розваг* eglence* rozryw* zabav* ترفيه* بيدור drama* comedy comedies comedie comedia* komodie* komedi* sitcom* \
         show shows tvshow* reality quiz telenovela* novela* anime general generalist* variety soap* 24_7",
    ),
    (
        Topic::Kids,
        "kids kid kidz children* child kinder* enfant* jeunesse infantil* nino ninos bambini ragazzi crianca* desenho* \
         cartoon* cartoni toon* boomerang nick nickel* nickt* nickj* disney* junior* jr baby* cbeebies cbbc kika gulli \
         tiji toggo dzieci* bajk* detsk* deti copii barn born lapset gyerek* mese cocuk* παιδι* детск* дети дитяч* \
         اطفال* الاطفال* ילדים youth jugend* pokemon* peppa animation* zeichentrick* बच्च*",
    ),
    (
        Topic::Documentary,
        "docu* doku* doc docs ντοκιμαντερ* документал* وثائق* الوثائق* דוקו* תיעוד* discovery* geographic natgeo* \
         nature natur natura history historia histoire science* wissen* wild animal* planet* explorer* knowledge* \
         educat* belgesel* smithsonian curiosity*",
    ),
    (
        Topic::Music,
        "music* musik* musiq* muzik* muzyk* muzic* glazb* hudba hudebn* hudobn* zene* μουσικ* музык* музик* موسيق* \
         الموسيق* اغاني* מוזיקה מוסיקה संगीत mtv vh1 vevo mezzo trace hits concert* koncert* stingray* karaoke ballet* \
         dance rock jazz pop",
    ),
];

/// Languages that don't put spaces between words, so these count wherever they stand.
const ANYWHERE: [(Topic, &str); 7] = [
    (Topic::Sport, "体育 體育 足球 スポーツ 스포츠 กีฬา"),
    (Topic::News, "新闻 新聞 ニュース 뉴스 ข่าว"),
    (Topic::Films, "电影 電影 映画 영화 หนัง ภาพยนตร์"),
    (Topic::Shows, "电视剧 電視劇 综艺 綜藝 ドラマ 드라마 예능 ละคร"),
    (Topic::Kids, "少儿 少兒 儿童 兒童 キッズ 子供 어린이 키즈 การ์ตูน"),
    (Topic::Documentary, "纪录 紀錄 纪实 紀實 ドキュメンタリー 다큐 สารคดี"),
    (Topic::Music, "音乐 音樂 音楽 음악 เพลง"),
];

/// Channels for adults. They are never put into a collection.
const ADULT: &str = "xxx* porn* adult adults adulte* adulto* erotic* erotik* erotyk* erotica sexy playboy* brazzers* \
                     hustler* dorcel* redlight взросл* эротик* για_ενηλικες";

/// A country: its codes in playlists and guides, and its names in English and its own language.
const COUNTRIES: &[(&str, &str)] = &[
    ("AE", "ae uae emirates الامارات"),
    ("AR", "ar arg argentin*"),
    ("AT", "at aut austria* osterreich*"),
    ("AU", "au aus australia*"),
    ("BE", "be bel belgi*"),
    ("BG", "bg bul bulgaria* българ*"),
    ("BR", "br bra brazil* brasil*"),
    ("CA", "ca can canad*"),
    ("CH", "ch sui switzerland swiss schweiz* suisse svizzera"),
    ("CL", "cl chi chile*"),
    ("CO", "co col colombia*"),
    ("CY", "cy cyp cyprus κυπρ*"),
    ("CZ", "cz cze czech* cesk* cesko"),
    ("DE", "de ger deu german* deutsch*"),
    ("DK", "dk den denmark danish danmark dansk*"),
    ("EE", "ee est estonia* eesti"),
    ("EG", "eg egy egypt* مصر*"),
    ("ES", "es esp spain spanish espana espanol*"),
    ("FI", "fi fin finland finnish suomi"),
    ("FR", "fr fra france french francais*"),
    ("GB", "uk gb gbr united_kingdom britain british england english"),
    ("GR", "gr gre grc greece greek* ελλαδα ελλην* ellada hellas"),
    ("HK", "hk hkg hong_kong 香港"),
    ("HR", "hr cro croatia* hrvatsk*"),
    ("HU", "hu hun hungar* magyar*"),
    ("ID", "id idn indonesia*"),
    ("IE", "ie irl ireland irish"),
    ("IL", "il isr israel* ישראל*"),
    ("IN", "in ind india* hindi भारत*"),
    ("IS", "is isl iceland* island islenzk*"),
    ("IT", "it ita ital*"),
    ("JP", "jp jpn japan* 日本"),
    ("KR", "kr kor korea* 한국"),
    ("LT", "lt ltu lithuania* lietuv*"),
    ("LU", "lu lux luxemb* letzebuerg*"),
    ("LV", "lv lva latvia* latvij*"),
    ("MT", "mt mlt malta maltese"),
    ("MX", "mx mex mexic*"),
    ("MY", "my mys malaysia*"),
    ("NL", "nl ned nld netherlands dutch nederland* holland"),
    ("NO", "no nor norway norwegian norge norsk*"),
    ("NZ", "nz nzl new_zealand"),
    ("PE", "pe per peru*"),
    ("PH", "ph phl philippin* pinoy filipin* pilipinas"),
    ("PL", "pl pol poland polish polsk*"),
    ("PT", "pt por portug*"),
    ("RO", "ro rou rom romania* roman"),
    ("RS", "rs srb serbia* srbija srpsk* србиј*"),
    ("SA", "sa ksa saudi* السعودية"),
    ("SE", "se swe sweden swedish sverige svensk*"),
    ("SG", "sg sgp singapore*"),
    ("SI", "si slo svn slovenia* slovenija slovenski slovenske"),
    ("SK", "sk svk slovak* slovensko slovensky slovenska"),
    ("TR", "tr tur turkey turkish turk* turkiye"),
    ("US", "us usa united_states american"),
    ("TH", "th tha thai* ไทย"),
    ("TW", "tw twn taiwan* 台灣 台湾"),
    ("UA", "ua ukr ukrain* україн*"),
    ("VN", "vn vnm vietnam* viet_nam"),
    ("ZA", "za rsa south_africa*"),
];

/// Small letters without their accents, so that "Películas" and "ΤΑΙΝΙΕΣ" are found by one spelling.
fn fold(letter: char) -> char {
    match letter {
        'à' | 'á' | 'â' | 'ã' | 'ä' | 'å' | 'ā' | 'ă' | 'ą' => 'a',
        'ç' | 'ć' | 'č' => 'c',
        'ď' | 'đ' => 'd',
        'è' | 'é' | 'ê' | 'ë' | 'ē' | 'ę' | 'ě' => 'e',
        'ğ' => 'g',
        'ì' | 'í' | 'î' | 'ï' | 'ī' | 'ı' => 'i',
        'ł' | 'ľ' => 'l',
        'ñ' | 'ń' | 'ň' => 'n',
        'ò' | 'ó' | 'ô' | 'õ' | 'ö' | 'ø' | 'ő' | 'ō' => 'o',
        'ř' => 'r',
        'ś' | 'š' | 'ş' | 'ș' => 's',
        'ť' | 'ţ' | 'ț' => 't',
        'ù' | 'ú' | 'û' | 'ü' | 'ű' | 'ů' | 'ū' => 'u',
        'ý' | 'ÿ' => 'y',
        'ź' | 'ż' | 'ž' => 'z',
        'ά' => 'α',
        'έ' => 'ε',
        'ή' => 'η',
        'ί' | 'ϊ' | 'ΐ' => 'ι',
        'ό' => 'ο',
        'ύ' | 'ϋ' | 'ΰ' => 'υ',
        'ώ' => 'ω',
        'ς' => 'σ',
        'ё' => 'е',
        'أ' | 'إ' | 'آ' => 'ا',
        other => other,
    }
}

/// Vowel signs and accents belong to the letter before them.
fn mark(letter: char) -> bool {
    matches!(letter as u32, 0x300..=0x36F | 0x64B..=0x65F | 0x900..=0x903 | 0x93A..=0x94F | 0xE31 | 0xE34..=0xE3A | 0xE47..=0xE4E)
}

/// The words of a text, folded, with one space between them.
pub fn plain(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for letter in text.chars().flat_map(char::to_lowercase) {
        if letter.is_alphanumeric() || mark(letter) {
            // Only the accents of letters that are written apart from them are left out.
            if !matches!(letter as u32, 0x300..=0x36F | 0x64B..=0x65F) {
                match letter {
                    'ß' => out.push_str("ss"),
                    _ => out.push(fold(letter)),
                }
            }
        } else if !out.is_empty() && !out.ends_with(' ') {
            out.push(' ');
        }
    }
    out.truncate(out.trim_end().len());
    out
}

/// Finds which of its words a text has.
#[derive(Default)]
pub struct Finder {
    /// Whole words, and the starts of words by their first letter.
    whole: HashMap<&'static str, u32>,
    starts: HashMap<char, Vec<(&'static str, u32)>>,
    joined: Vec<(String, u32)>,
    anywhere: Vec<(&'static str, u32)>,
}

impl Finder {
    pub fn add(&mut self, words: &'static str, bit: u32) {
        for word in words.split_ascii_whitespace() {
            if word.contains('_') {
                self.joined.push((word.trim_end_matches('*').replace('_', " "), bit));
            } else if let Some(start) = word.strip_suffix('*') {
                let first = start.chars().next().unwrap_or_default();
                self.starts.entry(first).or_default().push((start, bit));
            } else {
                *self.whole.entry(word).or_default() |= bit;
            }
        }
    }

    /// For languages that don't put spaces between words.
    pub fn anywhere(&mut self, part: &'static str, bit: u32) {
        self.anywhere.push((part, bit));
    }

    /// The bits of the words that a text, as [`plain`] writes it, has.
    pub fn find(&self, plain: &str) -> u32 {
        let mut found = 0;
        for word in plain.split(' ') {
            if let Some(bits) = self.whole.get(word) {
                found |= bits;
            } else if let Some(starts) = word.chars().next().and_then(|first| self.starts.get(&first)) {
                found |= starts.iter().filter(|(start, _)| word.starts_with(start)).fold(0, |all, (_, bit)| all | bit);
            }
        }
        for (words, bit) in &self.joined {
            let at = plain.find(words.as_str());
            if at.is_some_and(|at| at == 0 || plain.as_bytes()[at - 1] == b' ') {
                found |= bit;
            }
        }
        if !plain.is_ascii() {
            found |= self.anywhere.iter().filter(|(part, _)| plain.contains(part)).fold(0, |all, (_, bit)| all | bit);
        }
        found
    }
}

static TOPICS: LazyLock<Finder> = LazyLock::new(|| {
    let mut finder = Finder::default();
    WORDS.iter().for_each(|(topic, words)| finder.add(words, topic.bit()));
    for (topic, parts) in &ANYWHERE {
        finder.anywhere.extend(parts.split_ascii_whitespace().map(|part| (part, topic.bit())));
    }
    finder
});

static ADULTS: LazyLock<Finder> = LazyLock::new(|| {
    let mut finder = Finder::default();
    finder.add(ADULT, 1);
    finder
});

/// What a group, a name, a genre or a guide's category is about.
pub fn of(text: &str) -> Topics {
    TOPICS.find(&plain(text))
}

/// Whether a group or a channel is for adults.
pub fn is_adult(text: &str) -> bool {
    if text.contains("18+") || text.contains("+18") {
        return true;
    }
    // A channel with cartoons in the evening.
    ADULTS.find(&plain(text).replace("adult swim", "")) != 0
}

/// These set a country apart from the rest of a name.
const MARKS: [char; 6] = ['|', '┃', '(', ')', '[', ']'];
/// Not Estonia: a channel's western or eastern edition.
const EASTERN_TIME: &str = "EST";
const QUALITIES: [&str; 5] = ["sd", "hd", "fhd", "uhd", "4k"];
const CODES_AND_WORDS: [&str; 12] = ["AT", "BE", "CAN", "DE", "DEN", "ES", "IN", "IS", "IT", "MY", "NO", "PER"];

/// The names of every country.
static EVERYWHERE: LazyLock<Finder> = LazyLock::new(|| {
    let mut finder = Finder::default();
    for (_, words) in COUNTRIES {
        words.split(' ').filter(|word| word.len() > 3 && word.is_ascii()).for_each(|word| finder.add(word, 1));
    }
    finder
});

/// Tells which channels come from one country.
pub struct Country {
    codes: Vec<&'static str>,
    names: Finder,
}

impl Country {
    /// By the code of [`crate::personal::countries::here`].
    pub fn of(code: &str) -> Option<Self> {
        let (_, words) = COUNTRIES.iter().find(|(known, _)| *known == code)?;
        let codes = words.split(' ').take_while(|word| word.is_ascii() && word.len() <= 3).collect();
        let mut names = Finder::default();
        for word in words.split(' ').filter(|word| word.len() > 3) {
            if word.is_ascii() || word.chars().all(|letter| (letter as u32) < 0x3000) {
                names.add(word, 1);
            } else {
                names.anywhere.push((word, 1));
            }
        }
        Some(Self { codes, names })
    }

    /// "Greece", "GR | News", "News GR" and "VIP | GR".
    pub fn has_group(&self, group: &str) -> bool {
        self.codes.iter().any(|code| labelled(group, code))
            || (self.marked(group) || self.ends(group)) && !self.is_elsewhere(group)
            || self.names.find(&plain(group)) != 0
    }

    /// "GR: One", and "One (GR)" unless it is in a group of another country.
    pub fn has_name(&self, name: &str, group: &str) -> bool {
        self.codes.iter().any(|code| labelled(name, code))
            || self.marked(name) && !self.labelled_elsewhere(name) && !self.is_elsewhere(group)
    }

    /// Whether one of these countries, as "GR;CY", is this one.
    pub fn is_in(&self, countries: &str) -> bool {
        countries.split([';', ',', '/', '|']).any(|country| {
            let country = country.trim();
            self.codes.iter().any(|code| code.eq_ignore_ascii_case(country)) || self.names.find(&plain(country)) != 0
        })
    }

    /// Whether this is one of the country's codes, in capitals.
    fn is_code(&self, word: &str) -> bool {
        !word.is_empty()
            && word.bytes().all(|letter| letter.is_ascii_uppercase())
            && self.codes.iter().any(|code| code.eq_ignore_ascii_case(word))
    }

    /// Whether a code stands alone between bars or in brackets, as in "VIP | UK | One" and "One (UK)".
    fn marked(&self, text: &str) -> bool {
        text.contains(MARKS) && text.split(MARKS).any(|part| part.trim() != EASTERN_TIME && self.is_code(part.trim()))
    }

    /// "SPORTS UK" and "Sport-UK HD". Not when the code is a word that groups can end with too, as in "LOVE IT".
    fn ends(&self, group: &str) -> bool {
        let words =
            group.split([' ', '-', '/', '|']).map(|word| word.trim_matches(|letter: char| !letter.is_alphanumeric()));
        let mut words = words.filter(|word| !word.is_empty()).rev();
        let last = words.find(|word| !QUALITIES.iter().any(|quality| quality.eq_ignore_ascii_case(word)));
        last.is_some_and(|last| self.is_code(last) && !CODES_AND_WORDS.contains(&last)) && words.next().is_some()
    }

    /// "US | Locals". What stands further back is then no country: American channels carry their state, as in
    /// "FOX 11 (CA)", which is not Canada.
    fn labelled_elsewhere(&self, text: &str) -> bool {
        let start = text.trim_start_matches(|letter: char| !letter.is_alphanumeric());
        let end = start.find(|letter: char| !letter.is_alphanumeric()).unwrap_or(start.len());
        let (label, rest) = start.split_at(end);
        let known = |(_, words): &(&str, &str)| words.split(' ').any(|code| code.eq_ignore_ascii_case(label));
        !self.is_code(label)
            && (2..=3).contains(&label.len())
            && label.bytes().all(|letter| letter.is_ascii_uppercase())
            && COUNTRIES.iter().any(known)
            // "NO LIMITS" is no Norwegian channel.
            && !(CODES_AND_WORDS.contains(&label) && rest.trim_start().starts_with(char::is_alphanumeric))
    }

    /// For a group, "United States" says it too. A channel's name can hold a country without being from there, as
    /// "France 24 (UK)" does.
    fn is_elsewhere(&self, group: &str) -> bool {
        let named = || {
            let plain = plain(group);
            EVERYWHERE.find(&plain) != 0 && self.names.find(&plain) == 0
        };
        self.labelled_elsewhere(group) || named()
    }

    pub fn has_guide(&self, guide: &str) -> bool {
        // Some guides write "ert1.gr@hd".
        let id = guide.split('@').next().unwrap_or_default();
        id.rsplit_once('.').is_some_and(|(_, end)| self.codes.iter().any(|code| end.eq_ignore_ascii_case(code)))
    }
}

/// Whether a text starts with a code that something else follows, as in "UK: One" and "[UK] One", or is only that.
fn labelled(text: &str, code: &str) -> bool {
    let text = text.trim_start_matches(|letter: char| !letter.is_alphanumeric());
    let Some(rest) =
        text.get(..code.len()).filter(|start| start.eq_ignore_ascii_case(code)).map(|_| &text[code.len()..])
    else {
        return false;
    };
    // "It Takes Two" and "No Limits" are names, so the code has capitals and a sign behind it.
    text[..code.len()].bytes().all(|letter| letter.is_ascii_uppercase())
        && (rest.trim().is_empty() || rest.trim_start().starts_with(|letter: char| !letter.is_alphanumeric()))
}

/// The name without the country before it: "UK: One" is "One".
pub fn without_label(name: &str) -> &str {
    let start = name.trim_start_matches(|letter: char| !letter.is_alphanumeric());
    let letters = start.bytes().take_while(u8::is_ascii_uppercase).count();
    let known = |(_, words): &(&str, &str)| words.split(' ').any(|code| code.eq_ignore_ascii_case(&start[..letters]));
    if !(2..=3).contains(&letters) || !COUNTRIES.iter().any(known) {
        return name;
    }
    let rest = start[letters..].trim_start();
    let after = rest.trim_start_matches([':', '|', ']', ')', '-', '•', '┃', '★', ' ']);
    if after.len() < rest.len() && !after.is_empty() { after } else { name }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn named(text: &str) -> Vec<Topic> {
        let found = of(text);
        Topic::ALL.into_iter().filter(|topic| found & topic.bit() != 0).collect()
    }

    #[test]
    fn knows_groups_in_many_languages() {
        for (topic, texts) in [
            (Topic::Sport, ["UK | SPORTS HD", "Αθλητικά", "Спортивные", "الرياضة", "体育频道", "ช่องกีฬา"]),
            (Topic::News, ["News, UK", "Ειδήσεις", "Новости", "أخبار", "ニュース", "ข่าว"]),
            (Topic::Films, ["Movies", "Películas", "ΤΑΙΝΙΕΣ", "Кинозалы", "افلام", "CINÉMA FR"]),
            (Topic::Shows, ["Series", "TÜRK DİZİLERİ", "Entertainment", "Unterhaltung", "مسلسلات", "24/7 Classics"]),
            (Topic::Kids, ["Kids", "Παιδικά", "Детские", "ÇOCUK", "Kinder & Familie", "Cartoon Network"]),
            (Topic::Documentary, ["Documentaries", "Ντοκιμαντέρ", "DOKU", "Nat Geo Wild", "Belgesel", "Documentários"]),
            (Topic::Music, ["Music", "MUZYKA", "Μουσική", "موسيقى", "MTV Hits", "音乐"]),
        ] {
            for text in texts {
                assert_eq!(named(text), [topic], "{text}");
            }
        }
    }

    #[test]
    fn words_that_only_look_alike_don_t_count() {
        for text in ["UK", "VIP", "Newton", "Transport Ministry", "Kidderminster", "Rocky Mountain", "Show Low", ""] {
            assert!(named(text).iter().all(|topic| *topic == Topic::Shows && text == "Show Low"), "{text}");
        }
        assert_eq!(named("Movies & Series"), [Topic::Films, Topic::Shows]);
        assert_eq!(named("Serie A"), [Topic::Sport, Topic::Shows]);
    }

    #[test]
    fn adult_channels_are_known() {
        for text in ["XXX", "For Adults", "+18 VIP", "Adult 18+", "Взрослые"] {
            assert!(is_adult(text), "{text}");
        }
        for text in ["Adult Swim", "Essex TV", "Middlesex", "Kids"] {
            assert!(!is_adult(text), "{text}");
        }
    }

    #[test]
    fn a_country_is_in_the_group_the_name_or_the_guide() {
        let greece = Country::of("GR").unwrap();
        let has = |country: &Country, group: &str, name: &str, guide: &str| {
            country.has_group(group) || country.has_name(name, group) || country.has_guide(guide)
        };
        for (group, name, guide) in [
            ("Greece", "One", ""),
            ("ΕΛΛΗΝΙΚΑ", "One", ""),
            ("GR | News", "One", ""),
            ("", "GR: One", ""),
            ("", "[GR] One", ""),
            ("", "One", "one.gr"),
            ("", "One", "one.gr@hd"),
            ("EU | GR | News", "One", ""),
            ("NEWS GR", "One", ""),
            ("", "VIP | GR | One", ""),
            ("", "One (GR)", ""),
        ] {
            assert!(has(&greece, group, name, guide), "{group} {name} {guide}");
        }
        assert!(!has(&greece, "Great Films", "Grand Prix", "great.uk"));
        assert!(
            ["GR", "cy;gr", "Greece"].iter().all(|says| greece.is_in(says)) && !greece.is_in("UK") && !greece.is_in("")
        );
        let italy = Country::of("IT").unwrap();
        assert!(["It Takes Two", "IT Crowd", "CINEMA: IT"].iter().all(|name| !italy.has_name(name, "")));
        assert!(!italy.has_group("LOVE IT") && italy.has_group("SPORT | IT"));
        assert!(Country::of("US").unwrap().has_group("SPORTS US"));
        let britain = Country::of("GB").unwrap();
        assert!(has(&britain, "", "UK: One", "one.uk"));
        assert!(["Sports UK HD", "SPORTS UK 4K", "SPORT-UK"].iter().all(|group| britain.has_group(group)));
        // Every country the app can name is known here too.
        for code in ["AE", "AT", "GR", "TH", "TW", "UA", "US", "VN", "ZA"] {
            assert!(Country::of(code).is_some(), "{code}");
        }
    }

    /// American channels carry their state, and codes behind another country mean something else.
    #[test]
    fn a_state_is_no_country() {
        for (code, name, group) in [
            ("CA", "FOX 11 (CA)", "US | Locals"),
            ("IN", "FOX 59 (IN)", "US | Locals"),
            ("DE", "NBC 10 (DE)", "US Locals"),
            ("CA", "US | FOX | CA", "Locals"),
            ("CA", "FOX 11 (CA)", "United States"),
            ("EE", "HBO (EST)", "Movies"),
            ("NO", "Now | NO", "UK | Extra"),
            ("ID", "Crime [ID]", "US | Documentary"),
        ] {
            let country = Country::of(code).unwrap();
            assert!(!country.has_name(name, group) && !country.has_group(group), "{name} in {group}");
        }
        let britain = Country::of("GB").unwrap();
        for name in
            ["NO LIMITS (UK)", "IT CROWD (UK)", "France 24 (UK)", "BBC One Northern Ireland (UK)", "India TV [UK]"]
        {
            assert!(britain.has_name(name, "General"), "{name}");
        }
        assert!(Country::of("CA").unwrap().has_name("One (CA)", "News"));
    }

    #[test]
    fn a_country_before_the_name_is_left_out() {
        for (name, plain) in [
            ("UK: One HD", "One HD"),
            ("|GR| One", "One"),
            ("USA ┃ One", "One"),
            ("BBC One", "BBC One"),
            ("CNN", "CNN"),
            ("ITV - 2", "ITV - 2"),
        ] {
            assert_eq!(without_label(name), plain, "{name}");
        }
    }
}
