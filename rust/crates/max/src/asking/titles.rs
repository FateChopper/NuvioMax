//! What to ask for AI search, and what the answers mean.

use crate::finding::mix::{in_turn, plain, without_copies, year};
use crate::sources::CatalogRequest;
use crate::titles::Title;

const MOST_IDEAS: usize = 10;
const MOST_PICKS: usize = 6;
const LONGEST_ABOUT: usize = 110;

/// The examples matter: without them a small model invents its own form, and misses films that it does know. So does
/// the title in front: when it has to say "movie" or "series" first, it goes on with one of that kind.
pub const INSTRUCTIONS: &str = "\
You know films and TV series well. The user types into a search field: the name of a title, a person, or a \
description of a plot, a mood or a scene. First work out which famous title they most likely mean, and put it first. \
Then add other well-known titles that fit. Give 6 to 10 different titles, never the same one twice. Use the original \
release's English title. Write only lines in this form:
title | year | type
type is movie or series. If the user asks for new releases, write only: none

Example:
Request: astronaut left behind on another planet
The Martian | 2015 | movie
Interstellar | 2014 | movie
Lost in Space | 2018 | series
Gravity | 2013 | movie
Request: keanu reeves action
John Wick | 2014 | movie
The Matrix | 1999 | movie
Speed | 1994 | movie";

pub const PICK_INSTRUCTIONS: &str = "\
You recommend films and TV series that just came out. You get a request and a numbered list of new titles. Pick up to \
6 titles from the list that clearly fit the request, best first. Leave out weak fits. Write only lines in this form:
number | title
Copy the number and the title from the list. If none fit, write only: none

Example:
7 | Winter Lights";

/// The model knows far more titles when it is asked in English.
pub const IN_ENGLISH: &str = "\
Translate the request about films or TV series into English. Write only the translation, nothing else. If it is in \
English already, repeat it.";

/// A title the model came up with.
#[derive(Debug, Clone, PartialEq)]
pub struct Idea {
    pub title: String,
    pub year: i32,
    pub series: bool,
}

pub fn question(request: &str) -> String {
    format!("Request: {request}")
}

/// The model doesn't need to know these titles: each comes with its genres and description.
pub fn pick_question(request: &str, titles: &[Title]) -> String {
    let list: Vec<String> = titles
        .iter()
        .enumerate()
        .map(|(at, title)| {
            let kind = if title.kind == "movie" { "movie" } else { "series" };
            let about: String = title.overview.split_whitespace().collect::<Vec<_>>().join(" ");
            let about: String = about.chars().take(LONGEST_ABOUT).collect();
            let genres = title.genres.iter().take(3).cloned().collect::<Vec<_>>().join(", ");
            let year = year(&title.year).map(|year| format!("{year}, ")).unwrap_or_default();
            format!("{}. {} ({year}{kind}) {genres}. {about}", at + 1, title.name)
        })
        .collect();
    format!("Request: {request}\n\nNew titles:\n{}", list.join("\n"))
}

/// Takes the lines of an answer, until there are enough of them or the model repeats itself. Small ones do that
/// without end.
pub struct Lines<T> {
    rest: String,
    seen: Vec<T>,
    most: usize,
    repeats: usize,
}

impl Lines<(String, i32, bool)> {
    pub fn ideas() -> Self {
        Self::new(MOST_IDEAS)
    }
}

impl Lines<String> {
    pub fn picks() -> Self {
        Self::new(MOST_PICKS)
    }
}

impl<T: PartialEq> Lines<T> {
    fn new(most: usize) -> Self {
        Self { rest: String::new(), seen: Vec::new(), most, repeats: 0 }
    }

    /// Hands every line that is complete to `read`, and what it makes of it to `tell`, once each. False when that is
    /// enough.
    pub fn add<R>(
        &mut self,
        piece: &str,
        read: impl Fn(&str) -> Option<R>,
        key: impl Fn(&R) -> T,
        mut tell: impl FnMut(R),
    ) -> bool {
        self.rest += piece;
        while let Some((line, rest)) = self.rest.split_once('\n') {
            let (found, rest) = (read(line), rest.to_owned());
            self.rest = rest;
            let Some(found) = found else { continue };
            let key = key(&found);
            if self.seen.contains(&key) {
                self.repeats += 1;
            } else {
                self.seen.push(key);
                tell(found);
            }
            if self.seen.len() == self.most || self.repeats == 2 {
                return false;
            }
        }
        true
    }
}

pub fn idea_key(idea: &Idea) -> (String, i32, bool) {
    (plain(&idea.title), idea.year, idea.series)
}

/// Reads "title | year | type", or with the type in front. None for a line without that form, such as an introduction.
pub fn idea(line: &str) -> Option<Idea> {
    let line = line.replace("**", "");
    let fields: Vec<&str> = unlisted(line.trim()).trim().trim_matches('|').split('|').map(str::trim).collect();
    let kind = |field: &str| match field.to_lowercase().as_str() {
        "movie" | "film" => Some(false),
        "series" | "tv series" | "show" | "tv show" => Some(true),
        _ => None,
    };
    let (title, date, series) = match fields[..] {
        [title, date, series, ..] if kind(series).is_some() => (title, date, kind(series)?),
        [series, title, date, ..] => (title, date, kind(series)?),
        _ => return None,
    };
    let (title, year) = (title.trim_matches(['"', '“', '”']), year(date)?);
    (!title.is_empty()).then(|| Idea { title: title.to_owned(), year, series })
}

/// Without the "- " or "1. " in front.
fn unlisted(line: &str) -> &str {
    let digits = line.trim_start_matches(|letter: char| letter.is_ascii_digit());
    let rest =
        if digits.len() < line.len() { digits.strip_prefix(['.', ')']) } else { line.strip_prefix(['-', '*', '•']) };
    rest.filter(|rest| rest.starts_with(char::is_whitespace)).unwrap_or(line)
}

/// Reads "number | title". The title wins over the number, which small models sometimes get wrong.
pub fn pick(line: &str, titles: &[Title]) -> Option<Title> {
    let line = line.replace("**", "");
    let (number, rest) = line.split_once('|')?;
    if !number.contains(|letter: char| letter.is_ascii_digit()) {
        return None;
    }
    let named = plain(rest.trim().trim_matches('|').split('|').next()?);
    titles.iter().find(|title| plain(&title.name) == named).cloned()
}

/// The title among those an add-on found that is this idea. None when only similar ones came back.
pub fn best_match(idea: &Idea, found: &[Title]) -> Option<Title> {
    let wanted = plain(&idea.title);
    if wanted.is_empty() {
        return None;
    }
    let off = |title: &Title| year(&title.year).map_or(0, |year| (year - idea.year).abs());
    // The same name says much, and a small model is often a little off on years.
    let named: Vec<&Title> = found.iter().filter(|title| plain(&title.name) == wanted).collect();
    let same = named.iter().copied().filter(|title| off(title) <= 3).min_by_key(|title| off(title));
    // Sometimes it is far off. Then the name has to be the only one like it.
    let only = || match named[..] {
        [title] if (title.kind != "movie") == idea.series => Some(title),
        _ => None,
    };
    // Catalogs often add or drop a subtitle ("Part One"). Only trust that when the year is known to match.
    let near = || {
        found.iter().find(|title| {
            let name = plain(&title.name);
            year(&title.year).is_some()
                && off(title) <= 1
                && (name.starts_with(&format!("{wanted} ")) || wanted.starts_with(&format!("{name} ")))
        })
    };
    same.or_else(near).or_else(only).cloned()
}

fn holds_titles(kind: &str) -> bool {
    matches!(kind, "movie" | "series" | "anime")
}

/// Where to look an idea up. The model mixes up films and series, so the other kind is worth a look too.
pub fn places(catalogs: &[CatalogRequest], series: bool) -> Vec<CatalogRequest> {
    let mut places: Vec<_> = catalogs.iter().filter(|catalog| holds_titles(&catalog.kind)).cloned().collect();
    places.sort_by_key(|catalog| (catalog.kind != "movie") != series);
    places
}

/// The model's likeliest title stays first, in case one certain title was meant. Then new and known ones take turns.
pub fn found(known: Vec<Title>, new: Vec<Title>) -> Vec<Title> {
    without_copies(in_turn(&[known, new]))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn title(name: &str, year: &str) -> Title {
        Title {
            id: format!("{name}{year}"),
            kind: "movie".into(),
            name: name.into(),
            year: year.into(),
            ..Title::default()
        }
    }

    #[test]
    fn a_line_is_read_in_any_dress() {
        let martian = Some(Idea { title: "The Martian".into(), year: 2015, series: false });
        for line in [
            "The Martian | 2015 | movie",
            "movie | The Martian | 2015 | Alone on Mars.",
            "1. **“The Martian”** | (2015) | Film |",
            "- movie|The Martian|2015",
        ] {
            assert_eq!(idea(line), martian, "{line}");
        }
        assert_eq!(idea("Film | 1965 | movie |").map(|idea| idea.title), Some("Film".into()));
        assert!(idea("| Lost | 2004-2010 | TV show |").is_some_and(|idea| idea.series && idea.year == 2004));
        for line in ["none", "Here are some titles:", " | 2015 | movie", "Lost | soon | movie", ""] {
            assert_eq!(idea(line), None, "{line}");
        }
    }

    #[test]
    fn a_pick_goes_by_its_name() {
        let titles = [title("Winter Lights", "2026"), title("The Heist", "2026")];
        let name = |line| pick(line, &titles).map(|title| title.name);
        assert_eq!(name("1 | Heist"), Some("The Heist".into()));
        assert_eq!(name("**2.** | The Heist | Clever."), Some("The Heist".into()));
        assert_eq!(name("1 | Something else"), None);
        assert_eq!(name("none"), None);
    }

    #[test]
    fn an_answer_ends_when_it_repeats_itself() {
        let mut lines = Lines::ideas();
        let mut names = Vec::new();
        let mut add = |piece: &str| lines.add(piece, idea, idea_key, |idea| names.push(idea.title));
        assert!(add("movie | Alien | 1979 | Spa"));
        assert!(add("ce.\nmovie | Aliens | 1986 | More.\nnonsense\n"));
        assert!(add("movie | Alien | 1979 | Again.\n"));
        assert!(!add("movie | alien | 1979 | Again.\nmovie | Alien 3 | 1992 | No.\n"));
        assert_eq!(names, ["Alien", "Aliens"]);
    }

    #[test]
    fn the_right_title_is_found_among_similar_ones() {
        let idea = |title: &str, year| Idea { title: title.into(), year, series: false };
        let found = [title("Dune", "1984"), title("Dune: Part One", "2021"), title("Dune Drifter", "2020")];
        let name = |idea: Idea| best_match(&idea, &found).map(|title| title.year);
        assert_eq!(name(idea("Dune", 2021)), Some("2021".into()));
        assert_eq!(name(idea("The Dune", 1985)), Some("1984".into()));
        assert_eq!(name(idea("Dune", 2005)), Some("1984".into()));
        assert_eq!(best_match(&Idea { series: true, ..idea("Dune", 2005) }, &found), None);
        let both = [title("Dune", "1984"), title("Dune", "2021")];
        assert_eq!(best_match(&idea("Dune", 2005), &both), None);
        // Without a year only the same name will do.
        assert!(best_match(&idea("Heat", 1995), &[title("Heat", "")]).is_some());
        assert!(best_match(&idea("Heat", 1995), &[title("Heat Wave", "")]).is_none());
    }

    #[test]
    fn known_and_new_titles_take_turns() {
        let all = found(["a", "b", "c"].map(|n| title(n, "2026")).into(), ["d", "a"].map(|n| title(n, "2026")).into());
        assert_eq!(all.iter().map(|title| title.name.as_str()).collect::<Vec<_>>(), ["a", "d", "b", "c"]);
    }
}
