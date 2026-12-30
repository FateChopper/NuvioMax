//! What sport a programme of the TV guide shows, and which game: the two sides that play, whether the guide calls it
//! live, and whether it is only a repeat or people talking.
//!
//! The phone app has the same rules in `LiveSports.kt`.

use std::sync::LazyLock;

use crate::live::Programme;
use crate::topics::{Finder, plain};

/// The order is that of the bits in [`Kinds`]. When a text names several, the first one counts.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum Kind {
    American,
    Football,
    Basketball,
    Tennis,
    Motor,
    Baseball,
    Hockey,
    Cricket,
    Rugby,
    Golf,
    Fighting,
    Cycling,
    Athletics,
    Handball,
    Volleyball,
    Winter,
    Horses,
    Darts,
    Other,
}

/// Several sports at once.
pub type Kinds = u32;

impl Kind {
    pub const ALL: [Self; 19] = [
        Self::American,
        Self::Football,
        Self::Basketball,
        Self::Tennis,
        Self::Motor,
        Self::Baseball,
        Self::Hockey,
        Self::Cricket,
        Self::Rugby,
        Self::Golf,
        Self::Fighting,
        Self::Cycling,
        Self::Athletics,
        Self::Handball,
        Self::Volleyball,
        Self::Winter,
        Self::Horses,
        Self::Darts,
        Self::Other,
    ];

    const fn bit(self) -> Kinds {
        1 << self as u32
    }
}

const WORDS: [(Kind, &str); 18] = [
    (Kind::American, "nfl ncaaf superbowl super_bowl american_football college_football redzone cfl"),
    (
        Kind::Football,
        "football futbol* fussball* fodbold* fotball* fotboll* fotbal* voetbal* soccer calcio futebol* ποδοσφ* \
         футбол* fudbal* nogomet* pilka_nozna jalkapallo* labdarug* bong_da bundesliga laliga la_liga liga_1 ligue_1 \
         ligue_2 premier_league serie_a serie_b champions_league europa_league conference_league uefa fifa efl fa_cup \
         carabao_cup eredivisie mls copa_* libertadores coppa_*",
    ),
    (
        Kind::Basketball,
        "basket* nba wnba ncaab euroleague* baloncesto basquet* pallacanestro koszykow* kosarka* μπασκετ баскетбол*",
    ),
    (Kind::Tennis, "tennis tenis atp wta wimbledon roland_garros τενις теннис* теніс*"),
    (
        Kind::Motor,
        "motogp moto2 moto3 motorsport* motor_sport motorsports f1 f2 formula_1 formula_one formel_1 formule_1 \
         formula_e nascar indycar wrc rally rallye superbike* grand_prix dakar motocross supercars μηχανοκινητ* \
         автоспорт*",
    ),
    (Kind::Baseball, "baseball mlb beisbol* бейсбол*"),
    (Kind::Hockey, "hockey nhl khl eishockey ishockey hokej* jaakiekko* хоккей* хокей*"),
    (Kind::Cricket, "cricket ipl t20 big_bash test_match क्रिकेट"),
    (Kind::Rugby, "rugby* rygbi rugbai six_nations nrl top_14"),
    (Kind::Golf, "golf* pga ryder_cup"),
    (
        Kind::Fighting,
        "boxing boxen boxe boxeo ufc mma wwe aew wrestling kickbox* judo karate πυγμαχ* бокс* fight_night",
    ),
    (
        Kind::Cycling,
        "cycling tour_de_france giro_d_italia vuelta radsport ciclismo cyclisme wielrennen ποδηλασ* велоспорт*",
    ),
    (Kind::Athletics, "athletics leichtathletik atletismo athletisme atletica marathon diamond_league"),
    (Kind::Handball, "handball* handbal handboll haandbold handbold balonmano pallamano χαντμπολ гандбол*"),
    (Kind::Volleyball, "volley* voleibol voleybol pallavolo siatkow* βολει волейбол*"),
    (
        Kind::Winter,
        "ski skiing biathlon* skispr* snowboard* bobsleigh curling figure_skating wintersport* winter_sport* \
         eiskunstlauf",
    ),
    (
        Kind::Horses,
        "horse_racing racing_from itv_racing stv_racing racing_tv hippique* pferderennen galopp* equestrian* \
         show_jumping dressage",
    ),
    (Kind::Darts, "darts snooker billard* billiard*"),
];

/// Languages that don't put spaces between words.
const PARTS: [(Kind, &str); 5] = [
    (Kind::Football, "足球 サッカー 축구 ฟุตบอล"),
    (Kind::Basketball, "篮球 籃球 バスケ 농구"),
    (Kind::Tennis, "网球 網球 テニス 테니스"),
    (Kind::Baseball, "棒球 野球 야구"),
    (Kind::Volleyball, "排球 バレーボール 배구"),
];

/// The guide says that it happens now.
const LIVE: &str = "live en_direct direkt en_vivo en_directo ao_vivo in_diretta diretta canli na_zywo ζωντανα \
                    μεταδοση_απευθειας прямой_эфир прямая_трансляция наживо مباشر beo";

/// It was played before, or people only talk about it.
const OVER: &str = "highlight* repeat replay* rerun revisited classic_match* classic_game* classic_fight* \
                    classic_moment* archive* best_of greatest funniest played_yesterday a_look_back review pre_match \
                    prematch post_match postmatch preview* magazine* interview* podcast documentary phone_in talk_in \
                    news wiederholung zusammenfassung* rueckblick ruckblick wdh resumen* resume resumes rediffusion \
                    repeticion differita sintesi samenvatting* herhaling powtorka skrot* στιγμιοτυπα επαναληψη обзор \
                    повтор ozet* tekrar melhores_momentos reprise";

/// How some guides mark a repeat behind the title. Greek ones write an epsilon.
const REPEATS: [&str; 4] = ["(R)", "(Rpt)", "(Ε)", "(E)"];

/// No team is called this.
const NO_TEAMS: &str = "live hd uhd 4k sport sports coverage commentary match game stage etappe etape round runde day \
                        tag week part episode folge final finals semi quarter qualifying practice race racing grand \
                        prix open masters cup championship* tour series season league liga ligue show studio today \
                        tonight monday tuesday wednesday thursday friday saturday sunday matchday spieltag group \
                        gruppe the_best women men";

fn finder(words: &'static str) -> Finder {
    let mut finder = Finder::default();
    finder.add(words, 1);
    finder
}

static SPORTS: LazyLock<Finder> = LazyLock::new(|| {
    let mut finder = Finder::default();
    WORDS.iter().for_each(|(kind, words)| finder.add(words, kind.bit()));
    for (kind, parts) in &PARTS {
        parts.split(' ').for_each(|part| finder.anywhere(part, kind.bit()));
    }
    finder
});
static LIVE_WORDS: LazyLock<Finder> = LazyLock::new(|| {
    let mut finder = finder(LIVE);
    finder.anywhere("直播", 1);
    finder.anywhere("生中継", 1);
    finder
});
static OVER_WORDS: LazyLock<Finder> = LazyLock::new(|| finder(OVER));
static NO_TEAM: LazyLock<Finder> = LazyLock::new(|| finder(NO_TEAMS));

/// The sports that a text names.
pub fn of(text: &str) -> Kinds {
    of_plain(&plain(text))
}

fn of_plain(plain: &str) -> Kinds {
    if plain.contains("boxing day") { SPORTS.find(&plain.replace("boxing day", "")) } else { SPORTS.find(plain) }
}

/// What a programme of a sports channel, or one about sport, shows.
#[derive(Debug, Clone, PartialEq)]
pub struct Show {
    pub kind: Kind,
    /// The game, or the programme's own title.
    pub title: String,
    /// The programme's title when the game was only in its description.
    pub caption: Option<String>,
    pub game: bool,
    /// Only when the guide says so.
    pub live: bool,
    /// The same for all that show the same.
    pub key: String,
}

/// Whether a programme of a channel for everything, about which the guide says nothing, is sport after all: "Live: NFL"
/// and "Hockey: City v Rovers". Only a look at the title, as there are tens of thousands of them.
pub fn by_title(programme: &Programme) -> bool {
    let title = &programme.title;
    let small = title.to_lowercase();
    (programme.live
        || small.contains("live")
        || title.contains(" v ")
        || small.contains(" vs")
        || title.contains(" @ "))
        && of(title) != 0
}

/// None when it isn't sport that happens now: a repeat, the highlights, or news.
pub fn show(programme: &Programme, channel: &str) -> Option<Show> {
    let (title, episode) = (&programme.title, &programme.episode);
    // What a programme is about is said at once.
    let about = programme.about.char_indices().nth(ABOUT).map_or(&*programme.about, |(end, _)| &programme.about[..end]);
    let (words, more) = (plain(title), plain(episode));
    if programme.repeat || REPEATS.iter().any(|sign| title.contains(sign)) {
        return None;
    }
    // Many a description says "after the highlights", so only how it begins counts.
    let start = plain(&about.split(' ').take(4).collect::<Vec<_>>().join(" "));
    if [&words, &more, &start].iter().any(|text| OVER_WORDS.find(text) != 0) {
        return None;
    }
    let shown = sides_in(title, true).or_else(|| sides_in(episode, true));
    let sides = shown.or_else(|| {
        // Guides cut a long title and go on in the description: "Detroit Lions..." and "@ Chicago Bears."
        let cut = title.ends_with("...") || title.ends_with('…');
        if cut {
            sides_in(&format!("{} {about}", title.trim_end_matches(['.', '…'])), false)
        } else {
            sides_in(about, false)
        }
    });
    let told = plain(about);
    let kinds = [of_plain(&words), of_plain(&more), programme.sports]
        .into_iter()
        .find(|kinds| *kinds != 0)
        .or_else(|| Some(of_plain(&told)).filter(|kinds| *kinds != 0))
        .unwrap_or_else(|| of(channel));
    Some(Show {
        kind: Kind::ALL.into_iter().find(|kind| kinds & kind.bit() != 0).unwrap_or(Kind::Other),
        title: sides.as_ref().map_or_else(|| title.clone(), Sides::title),
        caption: sides
            .as_ref()
            .filter(|sides| !(title.contains(&sides.home) && title.contains(&sides.away)))
            .map(|_| title.clone()),
        game: sides.is_some(),
        live: programme.live || [&words, &more, &told].iter().any(|text| LIVE_WORDS.find(text) != 0),
        key: sides.as_ref().map_or_else(|| event_key(title, &words), Sides::key),
    })
}

/// The same for "Live: Night Race", "Night Race (live)" and "NIGHT RACE".
fn event_key(title: &str, words: &str) -> String {
    let key = words.split(' ').filter(|word| !["live", "hd"].contains(word)).collect::<Vec<_>>().join(" ");
    if key.is_empty() { title.to_owned() } else { key }
}

/// Two sides, as the guide writes them.
#[derive(Debug, Clone, PartialEq)]
struct Sides {
    home: String,
    between: String,
    away: String,
}

impl Sides {
    fn title(&self) -> String {
        format!("{} {} {}", self.home, self.between, self.away)
    }

    /// The same for "Man Utd v Arsenal FC" and "Arsenal - Manchester United".
    fn key(&self) -> String {
        let side = |side: &str| {
            let plain = plain(side);
            let words = |all: bool| {
                let words = plain.split(' ').filter(|word| {
                    all || !["fc", "afc", "cf", "sc", "ac", "fk", "bc", "the", "live", "hd"].contains(word)
                });
                let long = words.map(|word| match word {
                    "man" => "manchester",
                    "utd" => "united",
                    other => other,
                });
                long.collect::<Vec<_>>().join(" ")
            };
            Some(words(false)).filter(|name| !name.is_empty()).unwrap_or_else(|| words(true))
        };
        let mut sides = [side(&self.home), side(&self.away)];
        sides.sort_unstable();
        sides.join("|")
    }
}

const BETWEEN: [&str; 7] = ["v", "v.", "vs", "vs.", "VS", "Vs", "@"];
/// These stand between two names too, but between much else as well.
const MAYBE_BETWEEN: [&str; 5] = ["-", "–", "—", "at", "x"];
const IN_NAMES: [&str; 13] = ["de", "da", "do", "del", "di", "du", "la", "le", "el", "&", "von", "van", "ve"];
const SHORT: [&str; 4] = ["St.", "1.", "F.C.", "A.C."];
const IN_NAME: usize = 5;
/// So many letters of a description are looked at.
const ABOUT: usize = 220;

fn in_name(word: &str) -> bool {
    let first = word.chars().find(|letter| letter.is_alphanumeric());
    IN_NAMES.contains(&word) || first.is_some_and(|first| first.is_numeric() || !first.is_lowercase())
}

/// Whether the name ends with this word.
fn ends_name(word: &str) -> bool {
    word.ends_with(['.', ',', ':', ';', '!', '?', ')']) && !SHORT.contains(&word)
}

fn is_noise(word: &str) -> bool {
    let plain = plain(word);
    plain.is_empty() || NO_TEAM.find(&plain) != 0 || SPORTS.find(&plain) != 0
}

/// The two sides of the one game in a text. None when there is none, or when there are several, as then the programme
/// is about none of them. In a sentence only "v" and its like count.
fn sides_in(text: &str, title: bool) -> Option<Sides> {
    let words: Vec<&str> = text.split(' ').filter(|word| !word.is_empty()).collect();
    if words.len() < 3 {
        return None;
    }
    let mut found: Option<Sides> = None;
    for at in 1..words.len() - 1 {
        if !BETWEEN.contains(&words[at]) {
            continue;
        }
        let Some(sides) = sides_at(&words, at) else { continue };
        if found.as_ref().is_some_and(|found| found.key() != sides.key()) {
            return None;
        }
        found.get_or_insert(sides);
    }
    if found.is_some() || !title {
        return found;
    }
    let mut maybe = (0..words.len()).filter(|at| MAYBE_BETWEEN.contains(&words[*at]));
    let (Some(at), None) = (maybe.next(), maybe.next()) else { return None };
    if at == 0 || at == words.len() - 1 {
        return None;
    }
    let sides = sides_at(&words, at)?;
    // "Football - Premier League" and "Tour of the Alps - Stage 5" are no games.
    let team = |side: &String| {
        let plain = plain(side);
        side.chars().any(char::is_alphabetic) && NO_TEAM.find(&plain) == 0 && SPORTS.find(&plain) == 0
    };
    // Nothing else may stand around them.
    let theirs = sides.home.split(' ').count() + sides.away.split(' ').count();
    let alone = words.len() == 1 + theirs || words.iter().any(|word| word.ends_with(':'));
    (team(&sides.home) && team(&sides.away) && alone).then_some(sides)
}

fn sides_at(words: &[&str], between: usize) -> Option<Sides> {
    let mut home: Vec<&str> = Vec::new();
    for word in words[..between].iter().rev().take(IN_NAME) {
        if !home.is_empty() && ends_name(word) {
            break;
        }
        if let Some(word) = word.strip_prefix('(') {
            home.push(word);
            break;
        }
        if !in_name(word) {
            break;
        }
        home.push(word.trim_end_matches(['.', ',', ':', ';']));
    }
    while home.last().is_some_and(|word| IN_NAMES.contains(word) || home.len() > 1 && is_noise(word)) {
        home.pop();
    }
    home.reverse();

    let mut away: Vec<&str> = Vec::new();
    for word in words[between + 1..].iter().take(IN_NAME) {
        if word.starts_with('(') || !in_name(word) {
            break;
        }
        let short = SHORT.contains(word);
        away.push(if short { word } else { word.trim_end_matches(['.', ',', ':', ';', '!', '?', ')']) });
        if ends_name(word) {
            break;
        }
    }
    let womens = |word: &str| ["women", "men"].iter().any(|known| known.eq_ignore_ascii_case(word));
    while away.last().is_some_and(|word| IN_NAMES.contains(word) || away.len() > 1 && is_noise(word) && !womens(word)) {
        away.pop();
    }
    if home.is_empty() || away.is_empty() {
        return None;
    }
    let between = words[between].trim_end_matches('.').to_lowercase();
    Some(Sides { home: home.join(" "), between, away: away.join(" ") })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn programme(title: &str, episode: &str, about: &str) -> Programme {
        Programme { title: title.into(), episode: episode.into(), about: about.into(), ..Programme::default() }
    }

    fn shown(title: &str, episode: &str, about: &str) -> Option<Show> {
        show(&programme(title, episode, about), "Arena")
    }

    #[test]
    fn a_game_is_in_the_title_the_episode_or_the_description() {
        for (title, episode, about, game) in [
            ("City v Rovers", "", "", "City v Rovers"),
            ("LIVE: Premier League: City vs. Rovers", "", "", "City vs Rovers"),
            ("Live NFL Northport Bears @ Lakeside Lions", "", "", "Northport Bears @ Lakeside Lions"),
            ("Bayern - Dortmund", "", "", "Bayern - Dortmund"),
            ("Α' Εθνική: Ολυμπιακός - ΑΕΚ", "", "", "Ολυμπιακός - ΑΕΚ"),
            ("NBA Basketball", "Northport Kings at Lakeside Giants", "", "Northport Kings at Lakeside Giants"),
            (
                "Premier League Football",
                "",
                "Live football commentary of City v Harbour Town in the Premier League with updates.",
                "City v Harbour Town",
            ),
            (
                "Big Bash League",
                "",
                "Live ball-by-ball commentary from ABC Sport of Perth Heat v Sydney Rain in the Big Bash League.",
                "Perth Heat v Sydney Rain",
            ),
            (
                "Live: NFL on 5: Lakeside Lions...",
                "",
                "@ Northport Bears. Join the team at the stadium.",
                "Lakeside Lions @ Northport Bears",
            ),
            (
                "Rugby Live",
                "",
                "(Live coverage of Sharks v Lions in the United Championship. Kick-off is at 15:00.)",
                "Sharks v Lions",
            ),
            ("England Women v Germany Women", "", "", "England Women v Germany Women"),
            ("Harbour v Orbit Final", "", "", "Harbour v Orbit"),
            ("World Baseball Classic: Japan v Cuba", "", "", "Japan v Cuba"),
        ] {
            let shown = shown(title, episode, about).unwrap();
            assert_eq!((shown.title.as_str(), shown.game), (game, true), "{title}");
        }
    }

    #[test]
    fn what_is_no_game_keeps_its_title() {
        for (title, about) in [
            ("Tour of the Alps - Stage 5", ""),
            ("Football - Premier League", ""),
            ("Racing at Ascot", ""),
            ("The Masters", ""),
            ("Night Race", ""),
            ("NHL Winter Classic", ""),
            ("Spring Classics Cycling", ""),
            // About none of the three.
            ("Sportsound", "Live commentary of City v Rovers. Harbour v Orbit and Pine v Lakers Town."),
            ("Darts", "He is up v the best of them."),
        ] {
            let shown = shown(title, "", about).unwrap();
            assert_eq!((shown.title.as_str(), shown.game), (title, false));
        }
    }

    #[test]
    fn repeats_and_talk_are_left_out() {
        for title in [
            "Football Highlights",
            "City v Rovers (Repeat)",
            "Sports News",
            "Zusammenfassung: City - Rovers",
            "Matchday: Pre-match",
            "Arsenal v Chelsea - Rückblick",
            "Handball: Kiel - Flensburg (Wdh.)",
            "Ποδόσφαιρο: ΑΕΚ - ΠΑΟΚ (Ε)",
            "City v Rovers (R)",
        ] {
            assert_eq!(shown(title, "", ""), None, "{title}");
        }
        assert_eq!(shown("Match of the Week", "", "Highlights of City v Rovers."), None);
        assert_eq!(show(&Programme { repeat: true, ..programme("City v Rovers", "", "") }, ""), None);
        let after = "Live from the harbour, with the highlights of the other games.";
        assert!(shown("City v Rovers", "", after).is_some());
    }

    #[test]
    fn live_is_only_what_the_guide_calls_live() {
        assert!(show(&Programme { live: true, ..programme("City v Rovers", "", "") }, "").unwrap().live);
        for (title, about) in [
            ("City v Rovers, live", ""),
            ("Football", "Live coverage of City v Rovers."),
            ("Fußball direkt: Bayern - Dortmund", ""),
        ] {
            assert!(shown(title, "", about).unwrap().live, "{title}");
        }
        assert!(!shown("City v Rovers", "", "City meet Rovers at home.").unwrap().live);
    }

    #[test]
    fn the_sport_comes_from_the_title_then_the_rest_then_the_channel() {
        let kind = |title, about, channel| show(&programme(title, "", about), channel).unwrap().kind;
        assert_eq!(kind("NFL Football", "", ""), Kind::American);
        assert_eq!(kind("Boxing Day Football", "", ""), Kind::Football);
        assert_eq!(kind("City v Rovers", "Live cricket.", ""), Kind::Cricket);
        assert_eq!(kind("Quarter-final", "", "Tennis One"), Kind::Tennis);
        assert_eq!(kind("City v Rovers", "", ""), Kind::Other);
        for (words, kind) in [
            ("Ποδόσφαιρο", Kind::Football),
            ("Fußball", Kind::Football),
            ("Formula 1", Kind::Motor),
            ("Μπάσκετ", Kind::Basketball),
            ("Eishockey", Kind::Hockey),
            ("サッカー", Kind::Football),
            ("Baloncesto", Kind::Basketball),
        ] {
            assert_eq!(of(words), kind.bit(), "{words}");
        }
    }

    #[test]
    fn one_game_has_one_key() {
        let key = |title| shown(title, "", "").unwrap().key;
        assert_eq!(key("Man Utd v Rovers FC"), key("Football: Rovers - Manchester United"));
        assert_eq!(key("Live: Night Race"), key("NIGHT RACE"));
        assert_ne!(key("Harbour v Orbit"), key("Harbour v Rovers"));
    }
}
