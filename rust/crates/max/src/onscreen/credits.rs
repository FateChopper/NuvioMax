//! Who plays in a title or speaks in it: from TMDB with the viewer's key, else from Wikidata, which also knows the
//! voices of other languages, and at last what the add-on says.

use reqwest::Client;
use serde_json::Value;

use crate::sources::body;
use crate::titles::{Person, Title, text};
use crate::tmdb;

const WIKIDATA: &str = match option_env!("NUVIO_MAX_WIKIDATA") {
    Some(address) => address,
    None => "https://query.wikidata.org/sparql",
};
/// Wikimedia wants to know which app asks.
const NAME: &str = concat!("NuvioMax/", env!("CARGO_PKG_VERSION"), " (https://github.com/fatechopper/NuvioMax)");
const LIMIT: usize = 4 << 20;
const MOST: usize = 30;

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Actor {
    pub name: String,
    pub role: String,
    pub photo: Option<String>,
    /// Other photos, to know the face better.
    pub more: Vec<String>,
    /// TMDB's number, for more photos.
    pub number: Option<i64>,
    /// Only heard, so never in the picture.
    pub voice: bool,
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Cast {
    pub actors: Vec<Actor>,
    /// Drawn, so that nobody of the cast can be seen.
    pub drawn: bool,
    /// These voices belong to another language than the one that is heard.
    pub other_language: bool,
}

/// What is asked for.
#[derive(Debug, Clone, Default)]
pub struct Wanted {
    pub title: Title,
    /// Season and number.
    pub episode: Option<(i64, i64)>,
    pub key: String,
    /// What the add-on says.
    pub known: Vec<Person>,
    /// The short code of the language that is heard, or nothing when the video doesn't say.
    pub language: String,
}

/// For the lists and the photos. Wikimedia turns down apps that don't say where they come from.
pub fn client() -> Client {
    crate::sources::client_as(NAME)
}

pub async fn find(client: &Client, wanted: &Wanted) -> Cast {
    let named = ["animation", "anime"];
    let drawn = crate::upscale::is_anime(&wanted.title)
        || wanted.title.genres.iter().any(|genre| named.contains(&genre.to_lowercase().as_str()));
    let (first, second) = tokio::join!(
        async {
            if wanted.key.is_empty() {
                return Vec::new();
            }
            tmdb::cast(client, &wanted.key, &wanted.title, wanted.episode).await.unwrap_or_default()
        },
        async {
            // With TMDB's list, only the voices of dubs are missing.
            if !wanted.key.is_empty() && !drawn {
                return Vec::new();
            }
            wikidata(client, &wanted.title).await.unwrap_or_default()
        }
    );
    let second = if first.is_empty() && second.is_empty() && !wanted.key.is_empty() {
        wikidata(client, &wanted.title).await.unwrap_or_default()
    } else {
        second
    };
    choose(first, second, &wanted.known, drawn, &wanted.language)
}

/// Someone from Wikidata, and the language of the voice where it says one.
type Heard = (Actor, Option<String>);

fn choose(tmdb: Vec<Actor>, wikidata: Vec<Heard>, known: &[Person], drawn: bool, language: &str) -> Cast {
    let speaks = |tongue: &Option<String>| tongue.as_deref() == Some(language);
    let mostly_voices = |actors: &mut dyn Iterator<Item = bool>| {
        let voices: Vec<bool> = actors.take(8).collect();
        !voices.is_empty() && voices.iter().filter(|voice| **voice).count() * 2 > voices.len()
    };
    let drawn = drawn
        || if tmdb.is_empty() {
            mostly_voices(&mut wikidata.iter().map(|(actor, _)| actor.voice))
        } else {
            mostly_voices(&mut tmdb.iter().map(|actor| actor.voice))
        };
    let addon = known.iter().map(|person| {
        let (role, voice) = role(&person.role);
        Actor { name: person.name.clone(), role, photo: person.photo.clone(), voice, ..Actor::default() }
    });
    let mut other_language = false;
    let mut actors = if drawn && wikidata.iter().filter(|(_, tongue)| speaks(tongue)).count() > 1 {
        wikidata.into_iter().filter(|(_, tongue)| speaks(tongue)).map(|(actor, _)| actor).collect()
    } else if !tmdb.is_empty() {
        tmdb
    } else if !wikidata.is_empty() {
        // One language, or viewers would see several people for each character.
        let count = |tongue: &Option<String>| wikidata.iter().filter(|(_, other)| other == tongue).count();
        let main = wikidata.iter().map(|(_, tongue)| tongue).max_by_key(|tongue| count(tongue)).cloned().flatten();
        other_language = drawn && !language.is_empty() && main.as_deref().is_some_and(|main| main != language);
        let fits = |tongue: &Option<String>| !drawn || *tongue == main || tongue.is_none();
        wikidata.iter().filter(|(_, tongue)| fits(tongue)).map(|(actor, _)| actor.clone()).collect()
    } else {
        addon.clone().collect()
    };
    // Wikidata has no order of its own, and the add-on often has.
    if let Some(order) =
        (!known.is_empty()).then(|| known.iter().map(|person| person.name.to_lowercase()).collect::<Vec<_>>())
    {
        let place =
            |actor: &Actor| order.iter().position(|name| *name == actor.name.to_lowercase()).unwrap_or(usize::MAX);
        actors.sort_by_key(place);
    }
    for actor in &mut actors {
        if let Some(more) = addon.clone().find(|more| more.name.eq_ignore_ascii_case(&actor.name)) {
            actor.photo = actor.photo.take().or(more.photo);
            if actor.role.is_empty() {
                actor.role = more.role;
            }
        }
        actor.voice |= drawn;
    }
    let mut actors = once_each(actors);
    actors.truncate(MOST);
    Cast { actors, drawn, other_language }
}

/// Wikidata has a line for each photo and each part of someone.
fn once_each(actors: Vec<Actor>) -> Vec<Actor> {
    let mut kept: Vec<Actor> = Vec::new();
    for actor in actors {
        let Some(same) = kept.iter_mut().find(|other| other.name.to_lowercase() == actor.name.to_lowercase()) else {
            kept.push(actor);
            continue;
        };
        match actor.photo {
            Some(photo) if same.photo.is_none() => same.photo = Some(photo),
            Some(photo) if same.photo.as_ref() != Some(&photo) && !same.more.contains(&photo) => same.more.push(photo),
            _ => {}
        }
    }
    kept
}

/// A role without the notes in brackets, and whether they say that it is a voice.
pub fn role(text: &str) -> (String, bool) {
    let (mut role, mut voice) = (String::new(), false);
    for (index, part) in text.split('(').enumerate() {
        let (note, rest) = if index == 0 { ("", part) } else { part.split_once(')').unwrap_or((part, "")) };
        let low = note.to_lowercase();
        voice |= low.contains("voice");
        if index > 0 && !["voice", "uncredited", "archive footage", "credit"].iter().any(|word| low.contains(word)) {
            role.push_str(&format!("({note})"));
        }
        role.push_str(rest);
    }
    (role.split_whitespace().collect::<Vec<_>>().join(" "), voice)
}

/// The property under which Wikidata keeps the ids that a title starts with, and the id there.
fn property(title: &Title) -> Option<(&'static str, String)> {
    let mut parts = title.id.split(':');
    let start = parts.next()?;
    let number =
        || title.id.split(':').nth(1).filter(|id| !id.is_empty() && id.bytes().all(|byte| byte.is_ascii_digit()));
    let (property, id) = match start {
        "tmdb" => (if title.is_series() { "P4983" } else { "P4947" }, number()?),
        "mal" => ("P4086", number()?),
        "anilist" => ("P8729", number()?),
        "kitsu" => ("P11495", number()?),
        id if id.starts_with("tt") && id.len() > 2 && id.bytes().skip(2).all(|byte| byte.is_ascii_digit()) => {
            ("P345", id)
        }
        _ => return None,
    };
    Some((property, id.to_owned()))
}

async fn wikidata(client: &Client, title: &Title) -> Option<Vec<Heard>> {
    let (property, id) = property(title)?;
    // Cast members and voice actors, with their picture, their part, and how many Wikipedias know them.
    let question = format!(
        r#"SELECT ?nameLabel ?image ?partLabel ?named ?voice ?tongue ?known WHERE {{
 ?title wdt:{property} "{id}".
 {{ ?title p:P161 ?s. ?s ps:P161 ?name. }} UNION {{ ?title p:P725 ?s. ?s ps:P725 ?name. BIND(1 AS ?voice) }}
 OPTIONAL {{ ?name wdt:P18 ?image }}
 OPTIONAL {{ ?name wikibase:sitelinks ?known }}
 OPTIONAL {{ ?s pq:P453 ?part }}
 OPTIONAL {{ ?s pq:P4633 ?named }}
 OPTIONAL {{ ?s pq:P407/wdt:P218 ?tongue }}
 SERVICE wikibase:label {{ bd:serviceParam wikibase:language "en,mul". }}
}} LIMIT 400"#
    );
    let mut address = reqwest::Url::parse(WIKIDATA).ok()?;
    address.query_pairs_mut().append_pair("query", &question);
    let answer = client
        .get(address)
        .header("Accept", "application/sparql-results+json")
        .send()
        .await
        .ok()?
        .error_for_status()
        .ok()?;
    Some(read(&serde_json::from_slice(&body(answer, LIMIT).await.ok()?).ok()?))
}

fn read(answer: &Value) -> Vec<Heard> {
    let rows = answer.pointer("/results/bindings").and_then(Value::as_array).into_iter().flatten();
    let mut found: Vec<(i64, Heard)> = rows
        .filter_map(|row| {
            let value = |name: &str| text(row.get(name)?, &["value"]);
            // Someone without a name in English is called by the number.
            let name = value("nameLabel").filter(|name| {
                !name
                    .strip_prefix('Q')
                    .is_some_and(|rest| !rest.is_empty() && rest.bytes().all(|byte| byte.is_ascii_digit()))
            })?;
            let actor = Actor {
                name,
                role: value("partLabel").or_else(|| value("named")).unwrap_or_default(),
                photo: value("image").and_then(|image| commons(&image)),
                voice: value("voice").is_some(),
                ..Actor::default()
            };
            let known = value("known").and_then(|count| count.parse().ok()).unwrap_or(0);
            Some((known, (actor, value("tongue"))))
        })
        .collect();
    found.sort_by_key(|(known, _)| std::cmp::Reverse(*known));
    found.into_iter().map(|(_, person)| person).collect()
}

/// A small copy of a picture on Wikimedia Commons.
fn commons(image: &str) -> Option<String> {
    let (_, name) = image.split_once("://commons.wikimedia.org/wiki/Special:FilePath/")?;
    let kind = name.rsplit('.').next()?.to_lowercase();
    // The copies of other kinds can't be read here.
    ["jpg", "jpeg", "png", "webp"]
        .contains(&kind.as_str())
        .then(|| format!("https://commons.wikimedia.org/wiki/Special:FilePath/{name}?width=330"))
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;

    fn actor(name: &str, voice: bool) -> Actor {
        Actor { name: name.into(), voice, ..Actor::default() }
    }

    fn names(cast: &Cast) -> Vec<&str> {
        cast.actors.iter().map(|actor| actor.name.as_str()).collect()
    }

    #[test]
    fn notes_leave_the_role() {
        assert_eq!(role("Woody (voice)"), ("Woody".into(), true));
        assert_eq!(role("Bus Driver (uncredited)"), ("Bus Driver".into(), false));
        assert_eq!(role("Eren (Child) (English voice)"), ("Eren (Child)".into(), true));
        assert_eq!(role("Broken (voice"), ("Broken".into(), true));
        assert_eq!(role(""), (String::new(), false));
    }

    #[test]
    fn ids_become_questions_only_when_they_are_ids() {
        let of = |id: &str, kind: &str| property(&Title { id: id.into(), kind: kind.into(), ..Title::default() });
        assert_eq!(of("tt0056923", "movie"), Some(("P345", "tt0056923".into())));
        assert_eq!(of("tmdb:12", "series"), Some(("P4983", "12".into())));
        assert_eq!(of("kitsu:7442", "series"), Some(("P11495", "7442".into())));
        assert_eq!(of("tt1\" } #", "movie"), None);
        assert_eq!(of("tmdb:1 }", "movie"), None);
        assert_eq!(of("yt:abc", "movie"), None);
    }

    #[test]
    fn reads_what_wikidata_answers() {
        let value = |text: &str| json!({ "type": "literal", "value": text });
        let answer = json!({ "results": { "bindings": [
            { "nameLabel": value("Ned Glass"), "known": value("14"),
              "image": value("http://commons.wikimedia.org/wiki/Special:FilePath/Ned%20Glass.jpg") },
            { "nameLabel": value("Yuki Kaji"), "partLabel": value("Eren"), "named": value("x"), "voice": value("1"),
              "tongue": value("ja"), "known": value("23"), "image": value("http://commons.wikimedia.org/wiki/Special:FilePath/a.svg") },
            { "nameLabel": value("Q1234") },
        ] } });
        let people = read(&answer);
        assert_eq!(people.len(), 2);
        assert_eq!(
            (people[0].0.role.as_str(), people[0].1.as_deref(), &people[0].0.photo),
            ("Eren", Some("ja"), &None)
        );
        let photo = "https://commons.wikimedia.org/wiki/Special:FilePath/Ned%20Glass.jpg?width=330";
        assert_eq!(people[1].0.photo.as_deref(), Some(photo));
    }

    #[test]
    fn a_dub_has_its_own_voices() {
        let voices = || {
            ["ja", "ja", "ja", "en", "en"]
                .iter()
                .enumerate()
                .map(|(index, tongue)| (actor(&format!("{tongue}{index}"), true), Some((*tongue).to_owned())))
                .collect::<Vec<_>>()
        };
        let tmdb = vec![actor("original", true)];
        assert_eq!(names(&choose(tmdb.clone(), voices(), &[], true, "en")), ["en3", "en4"]);
        assert_eq!(names(&choose(tmdb, voices(), &[], true, "de")), ["original"]);
        let other = choose(Vec::new(), voices(), &[], true, "de");
        assert_eq!((names(&other), other.other_language), (vec!["ja0", "ja1", "ja2"], true));
        assert!(!choose(Vec::new(), voices(), &[], true, "").other_language);
    }

    #[test]
    fn someone_with_two_photos_is_there_once() {
        let photo = |name: &str| Actor { name: "A".into(), photo: Some(name.into()), ..Actor::default() };
        let found = once_each(vec![photo("1"), actor("B", false), photo("2"), photo("1"), photo("2")]);
        assert_eq!((found.len(), found[0].photo.as_deref(), &found[0].more), (2, Some("1"), &vec!["2".to_owned()]));
    }

    #[test]
    fn a_cast_of_voices_is_drawn() {
        let cast = choose(vec![actor("A", true), actor("B", true), actor("C", false)], Vec::new(), &[], false, "");
        assert!(cast.drawn && cast.actors.iter().all(|actor| actor.voice));
        let cast = choose(vec![actor("A", false), actor("B", true)], Vec::new(), &[], false, "");
        assert!(!cast.drawn && cast.actors[1].voice);
    }

    #[test]
    fn the_add_on_fills_gaps_and_gives_the_order() {
        let person = |name: &str, role: &str| Person { name: name.into(), role: role.into(), photo: Some("p".into()) };
        let known = [person("Second", "Two (voice)"), person("First", "One")];
        let found = vec![(actor("Extra", false), None), (actor("First", false), None), (actor("Second", false), None)];
        let cast = choose(Vec::new(), found, &known, false, "");
        assert_eq!(names(&cast), ["Second", "First", "Extra"]);
        assert_eq!((cast.actors[1].role.as_str(), cast.actors[1].photo.as_deref()), ("One", Some("p")));
        assert_eq!(names(&choose(Vec::new(), Vec::new(), &known, false, "")), ["Second", "First"]);
    }
}
