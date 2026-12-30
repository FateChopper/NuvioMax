//! Puts what was found from everywhere into one list, and narrows it.

use crate::titles::Title;

#[derive(Debug, Clone, Copy, Default, PartialEq)]
pub enum Order {
    #[default]
    Best,
    Newest,
    Rating,
}

/// What the viewer narrows the results to. None for everything.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Filters {
    pub kind: Option<String>,
    pub genre: Option<String>,
    pub years: Option<(i32, i32)>,
    pub order: Order,
}

impl Filters {
    pub fn is_on(&self) -> bool {
        *self != Self::default()
    }
}

/// All results as one list, whatever kind they are and wherever they are from: first those with that name, then what
/// the AI came up with, then what else was found, and last what is about the same thing.
pub fn mixed(query: &str, found: &[Vec<Title>], ai: &[Title], alike: &[Title]) -> Vec<Title> {
    let wanted = plain(query);
    let words: Vec<&str> = wanted.split(' ').collect();
    let rank = |title: &Title| {
        let name = plain(&title.name);
        if wanted.is_empty() {
            None
        } else if name == wanted {
            Some(0)
        } else if name.starts_with(&wanted) {
            Some(1)
        } else {
            words.iter().all(|word| name.split(' ').any(|part| part.starts_with(word))).then_some(2)
        }
    };
    let (mut named, others): (Vec<_>, Vec<_>) =
        in_turn(found).into_iter().map(|title| (rank(&title), title)).partition(|(rank, _)| rank.is_some());
    named.sort_by_key(|(rank, _)| *rank);
    let title = |(_, title)| title;
    let all = named.into_iter().map(title).chain(ai.iter().cloned());
    without_copies(all.chain(others.into_iter().map(title)).chain(alike.iter().cloned()))
}

/// The first of each list, then the second of each, and so on.
pub fn in_turn<T: Clone>(lists: &[Vec<T>]) -> Vec<T> {
    let longest = lists.iter().map(Vec::len).max().unwrap_or(0);
    (0..longest).flat_map(|at| lists.iter().filter_map(move |list| list.get(at))).cloned().collect()
}

/// The same film often comes from several add-ons, each with an id of its own kind.
pub fn without_copies(titles: impl IntoIterator<Item = Title>) -> Vec<Title> {
    let mut left: Vec<Title> = Vec::new();
    let mut ids = std::collections::HashSet::new();
    let mut sources = std::collections::HashMap::new();
    for title in titles {
        // TMDB counts films and series separately, so one number can be both.
        if !ids.insert((title.id.clone(), title.kind == "movie")) {
            continue;
        }
        if let Some(year) = year(&title.year) {
            let source = id_kind(&title.id);
            let first = sources.entry((plain(&title.name), year, title.kind == "movie")).or_insert(source.clone());
            // Two titles from one source that share name and year are two titles.
            if *first != source {
                continue;
            }
        }
        left.push(title);
    }
    left
}

/// "tt" for IMDb's numbers, "tmdb" for "tmdb:603", and so on.
fn id_kind(id: &str) -> String {
    match id.split_once(':') {
        Some((kind, _)) => kind.to_owned(),
        None => id.chars().take_while(|letter| letter.is_alphabetic()).collect(),
    }
}

pub fn narrowed(titles: Vec<Title>, filters: &Filters, genres_of: impl Fn(&Title) -> Vec<String>) -> Vec<Title> {
    let genre = filters.genre.as_deref().map(plain_genre);
    let mut left = titles;
    left.retain(|title| {
        filters.kind.as_ref().is_none_or(|kind| *kind == title.kind)
            && genre.as_ref().is_none_or(|genre| genres_of(title).iter().any(|own| plain_genre(own) == *genre))
            && filters.years.is_none_or(|(from, to)| year(&title.year).is_some_and(|year| (from..=to).contains(&year)))
    });
    let rating = |title: &Title| (title.rating.parse().unwrap_or(0f32) * 10.0) as i32;
    match filters.order {
        Order::Best => {}
        Order::Newest => left.sort_by_key(|title| std::cmp::Reverse(year(&title.year))),
        Order::Rating => left.sort_by_key(|title| std::cmp::Reverse(rating(title))),
    }
    left
}

/// Each source has its own words for some of them.
pub fn plain_genre(name: &str) -> String {
    match name.trim().to_lowercase().as_str() {
        "sci-fi" | "scifi" => "science fiction".into(),
        "sport" => "sports".into(),
        name => name.into(),
    }
}

/// Whether `asked` names the genre, also as "thrillers" or "comedies".
pub fn is_genre(genre: &str, asked: &str) -> bool {
    let (genre, asked) = (plain_genre(genre), plain_genre(asked));
    let several = genre.strip_suffix('y').map_or_else(|| format!("{genre}s"), |stem| format!("{stem}ies"));
    genre == asked || several == asked
}

/// The genres, the most frequent first. Some sources filter by year with them, which is no genre.
pub fn genres(lists: impl IntoIterator<Item = Vec<String>>) -> Vec<String> {
    let mut counts: Vec<(String, String, usize)> = Vec::new();
    for name in lists.into_iter().flatten() {
        if name.trim().is_empty() || name.contains(|letter: char| letter.is_ascii_digit()) {
            continue;
        }
        let own = plain_genre(&name);
        match counts.iter_mut().find(|(known, ..)| *known == own) {
            Some((.., count)) => *count += 1,
            None => counts.push((own, name, 1)),
        }
    }
    counts.sort_by_key(|(.., count)| std::cmp::Reverse(*count));
    counts.into_iter().map(|(_, name, _)| name).collect()
}

/// This year, last year, and the decades that the titles are from.
pub fn years(titles: &[Title], this_year: i32) -> Vec<(i32, i32)> {
    let all: Vec<i32> = titles.iter().filter_map(|title| year(&title.year)).collect();
    let recent = [this_year, this_year - 1].into_iter().filter(|year| all.contains(year)).map(|year| (year, year));
    let mut decades: Vec<i32> = all.iter().map(|year| year / 10 * 10).collect();
    decades.sort_unstable_by(|a, b| b.cmp(a));
    decades.dedup();
    recent.chain(decades.into_iter().map(|decade| (decade, decade + 9))).collect()
}

/// In small letters, without punctuation or a leading article, so that small differences in spelling don't matter.
pub fn plain(name: &str) -> String {
    let name = name.to_lowercase().replace('&', " and ").replace(['\'', '’'], "");
    let words: Vec<&str> =
        name.split(|letter: char| !letter.is_alphanumeric()).filter(|word| !word.is_empty()).collect();
    match words[..] {
        ["the" | "a" | "an", ref rest @ ..] if !rest.is_empty() => rest.join(" "),
        _ => words.join(" "),
    }
}

/// The first year in a text.
pub fn year(text: &str) -> Option<i32> {
    text.split(|letter: char| !letter.is_alphanumeric())
        .filter(|word| word.len() == 4 && ["18", "19", "20"].iter().any(|start| word.starts_with(start)))
        .find_map(|word| word.parse().ok())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn title(id: &str, kind: &str, name: &str, year: &str) -> Title {
        Title { id: id.into(), kind: kind.into(), name: name.into(), year: year.into(), ..Title::default() }
    }

    fn names(titles: &[Title]) -> Vec<&str> {
        titles.iter().map(|title| title.name.as_str()).collect()
    }

    #[test]
    fn names_that_match_come_first_whatever_their_kind() {
        let film = |name: &str| title(name, "movie", name, "2020");
        let series = |name: &str| title(name, "series", name, "2020");
        let found = [
            vec![film("Something Dark"), film("The Dark Knight"), film("Unrelated")],
            vec![series("Dark"), series("Dark Matter")],
        ];
        let all = mixed("dark", &found, &[film("From the AI")], &[film("Alike")]);
        let wanted = ["Dark", "The Dark Knight", "Dark Matter", "Something Dark", "From the AI", "Unrelated", "Alike"];
        assert_eq!(names(&all), wanted);
    }

    #[test]
    fn a_title_from_several_sources_shows_once() {
        let same = [title("tt1160419", "movie", "Dune", "2021"), title("tmdb:438631", "movie", "Dune", "2021")];
        assert_eq!(without_copies(same).len(), 1);
        let different = [
            title("tt0087182", "movie", "Dune", "1984"),
            title("tt1160419", "movie", "Dune", "2021"),
            title("tmdb:603", "movie", "The Matrix", "1999"),
            title("tmdb:603", "series", "Another", "1999"),
            title("tmdb:1", "series", "Dune", "2021"),
            title("tt99", "movie", "Dune", "2021"),
        ];
        assert_eq!(without_copies(different.clone()), different);
    }

    #[test]
    fn filters_narrow_and_sort() {
        let with = |mut title: Title, genre: &str, rating: &str| {
            (title.genres, title.rating) = (vec![genre.into()], rating.into());
            title
        };
        let titles = vec![
            with(title("a", "movie", "A", "1994"), "Sci-Fi", "7.0"),
            with(title("b", "series", "B", "2026-"), "Science Fiction", "8.0"),
            with(title("c", "movie", "C", "2026"), "Drama", ""),
        ];
        let shown =
            |filters: Filters| names(&narrowed(titles.clone(), &filters, |title| title.genres.clone())).concat();
        assert_eq!(shown(Filters { genre: Some("Sci-Fi".into()), ..Filters::default() }), "AB");
        assert_eq!(shown(Filters { kind: Some("movie".into()), ..Filters::default() }), "AC");
        assert_eq!(shown(Filters { years: Some((1990, 1999)), ..Filters::default() }), "A");
        assert_eq!(shown(Filters { order: Order::Newest, ..Filters::default() }), "BCA");
        assert_eq!(shown(Filters { order: Order::Rating, ..Filters::default() }), "BAC");
        assert_eq!(years(&titles, 2026), [(2026, 2026), (2020, 2029), (1990, 1999)]);
        assert_eq!(genres(titles.iter().map(|title| title.genres.clone())), ["Sci-Fi", "Drama"]);
        assert_eq!(plain("The Lord’s & Ladies!"), "lords and ladies");
        assert_eq!(plain("The"), "the");
    }
}
