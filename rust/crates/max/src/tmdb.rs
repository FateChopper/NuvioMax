//! The Movie Database, for people who enter their own key: photos of the cast, similar titles and collections.

use anyhow::{Result, bail};
use reqwest::Client;
use serde_json::Value;

use crate::collections::Marks;
use crate::onscreen::credits::{Actor, role};
use crate::sources::fetch;
use crate::titles::{Details, Person, Title, day, nice_day, text, youtube_id};

const API: &str = match option_env!("NUVIO_MAX_TMDB") {
    Some(address) => address,
    None => "https://api.themoviedb.org/3",
};
const PICTURES: &str = "https://image.tmdb.org/t/p";
const LIMIT: usize = 6 * 1024 * 1024;

/// A list on TMDB that is read page by page.
#[derive(Debug, Clone, PartialEq)]
pub struct List {
    /// `movie` or `tv`.
    pub media: &'static str,
    pub path: String,
    pub filters: Vec<(&'static str, String)>,
}

async fn get(client: &Client, key: &str, path: &str, filters: &[(&'static str, String)]) -> Result<Value> {
    let mut url = reqwest::Url::parse(&format!("{API}{path}"))?;
    url.query_pairs_mut().append_pair("api_key", key).extend_pairs(filters.iter().map(|(name, value)| (*name, value)));
    Ok(serde_json::from_slice(&fetch(client, url.as_str(), LIMIT).await?)?)
}

/// Whether TMDB knows the key.
pub async fn check(client: &Client, key: &str) -> Result<()> {
    if key.is_empty() || !key.bytes().all(|byte| byte.is_ascii_alphanumeric()) {
        bail!("A TMDB key has only letters and numbers. Use the one called API Key, not the longer token");
    }
    match get(client, key, "/configuration", &[]).await {
        Ok(_) => Ok(()),
        Err(error) if error.to_string().contains("401") => bail!("TMDB doesn't know this key"),
        Err(error) => bail!("TMDB couldn't be asked. {error}"),
    }
}

fn picture(path: Option<String>, size: &str) -> Option<String> {
    path.filter(|path| path.starts_with('/')).map(|path| format!("{PICTURES}/{size}{path}"))
}

fn title(entry: &Value, media: &str) -> Option<Title> {
    let date = text(entry, &["release_date", "first_air_date"]).unwrap_or_default();
    let score = entry.get("vote_average").and_then(Value::as_f64).filter(|score| *score > 0.0);
    Some(Title {
        id: format!("tmdb:{}", entry.get("id")?.as_i64()?),
        kind: if media == "tv" { "series" } else { "movie" }.into(),
        name: text(entry, &["title", "name"])?,
        poster: picture(text(entry, &["poster_path"]), "w500"),
        backdrop: picture(text(entry, &["backdrop_path"]), "w1280"),
        overview: text(entry, &["overview"]).unwrap_or_default(),
        year: date.get(..4).unwrap_or_default().to_owned(),
        rating: score.map(|score| format!("{score:.1}")).unwrap_or_default(),
        ..Title::default()
    })
}

/// The films a person directed, in the order that is asked for: at first those that most people voted on.
fn directed(answer: &Value, filters: &[(&'static str, String)]) -> Vec<Title> {
    let asked = |name: &str| filters.iter().find(|(known, _)| *known == name).map(|(_, value)| value.as_str());
    let number = |entry: &Value, name: &str| entry.get(name).and_then(Value::as_f64).unwrap_or(0.0);
    let date = |entry: &Value| text(entry, &["release_date"]).unwrap_or_default();
    let least = asked("vote_count.gte").and_then(|votes| votes.parse().ok()).unwrap_or(0.0);
    let last = asked("primary_release_date.lte");
    let mut films: Vec<&Value> = answer.get("crew").and_then(Value::as_array).into_iter().flatten().collect();
    films.retain(|entry| {
        entry.get("job").and_then(Value::as_str) == Some("Director")
            && number(entry, "vote_count") >= least
            && last.is_none_or(|last| !date(entry).is_empty() && date(entry).as_str() <= last)
    });
    match asked("sort_by") {
        Some("vote_average.desc") => {
            films.sort_by(|a, b| number(b, "vote_average").total_cmp(&number(a, "vote_average")));
        }
        Some(_) => films.sort_by_key(|entry| std::cmp::Reverse(date(entry))),
        None => films.sort_by(|a, b| number(b, "vote_count").total_cmp(&number(a, "vote_count"))),
    }
    films.into_iter().filter_map(|entry| title(entry, "movie")).collect()
}

/// One page, counted from 1. A franchise and a director have everything on their only page.
pub async fn list(client: &Client, key: &str, list: &List, page: usize) -> Result<Vec<Title>> {
    let director = list.path.starts_with("/person/");
    if (director || list.path.starts_with("/collection/")) && page > 1 {
        return Ok(Vec::new());
    }
    if director {
        return Ok(directed(&get(client, key, &list.path, &[]).await?, &list.filters));
    }
    let mut filters = list.filters.clone();
    filters.push(("page", page.to_string()));
    let answer = get(client, key, &list.path, &filters).await?;
    let entries = answer.get("results").or_else(|| answer.get("parts")).and_then(Value::as_array);
    let mut titles: Vec<Title> = entries.into_iter().flatten().filter_map(|entry| title(entry, list.media)).collect();
    if answer.get("parts").is_some() {
        titles.sort_by(|a, b| a.year.is_empty().cmp(&b.year.is_empty()).then(a.year.cmp(&b.year)));
    }
    Ok(titles)
}

/// TMDB's id for a keyword such as "christmas".
pub async fn keyword(client: &Client, key: &str, word: &str) -> Option<i64> {
    let answer = get(client, key, "/search/keyword", &[("query", word.to_owned())]).await.ok()?;
    let found = answer.get("results")?.as_array()?;
    let named = |entry: &&Value| entry.get("name").and_then(Value::as_str).is_some_and(|name| same_word(name, word));
    found.iter().find(named)?.get("id")?.as_i64()
}

/// TMDB adds the short form to some of its words: "artificial intelligence (a.i.)".
/// What the person of this name played in or directed, first what most people know. Nothing when nobody is called so.
pub async fn titles_of(client: &Client, key: &str, name: &str) -> Result<Vec<Title>> {
    const MOST: usize = 40;
    let found = get(client, key, "/search/person", &[("query", name.to_owned())]).await?;
    let people = found.get("results").and_then(Value::as_array).into_iter().flatten().take(5);
    let mut same = people.filter(|person| text(person, &["name"]).is_some_and(|known| is_called(&known, name)));
    let Some(person) = same.next() else { return Ok(Vec::new()) };
    let Some(id) = person.get("id").and_then(Value::as_i64) else { return Ok(Vec::new()) };
    let credits = get(client, key, &format!("/person/{id}/combined_credits"), &[]).await?;
    Ok(played(&credits, text(person, &["known_for_department"]).as_deref() == Some("Directing"), MOST))
}

/// Whether each word that was typed begins a word of the name.
pub fn is_called(name: &str, typed: &str) -> bool {
    let (name, typed) = (name.to_lowercase(), typed.to_lowercase());
    typed.split_whitespace().all(|word| name.split([' ', '-']).any(|part| part.starts_with(word)))
}

fn played(credits: &Value, directs: bool, most: usize) -> Vec<Title> {
    // Every star was in hundreds of news and talk shows.
    const TALK: [i64; 2] = [10763, 10767];
    let is_talk = |entry: &Value| {
        let genres = entry.get("genre_ids").and_then(Value::as_array).into_iter().flatten();
        genres.filter_map(Value::as_i64).any(|genre| TALK.contains(&genre))
    };
    let of = |field: &str| credits.get(field).and_then(Value::as_array).into_iter().flatten();
    let directed = of("crew").filter(|entry| entry.get("job").and_then(Value::as_str) == Some("Director"));
    let mut all: Vec<&Value> = if directs { directed.collect() } else { of("cast").collect() };
    all.retain(|entry| !is_talk(entry));
    all.sort_by_key(|entry| std::cmp::Reverse(entry.get("vote_count").and_then(Value::as_i64)));
    let mut ids = std::collections::HashSet::new();
    let titles = all.into_iter().filter_map(|entry| title(entry, entry.get("media_type")?.as_str()?));
    titles.filter(|title| ids.insert((title.kind.clone(), title.id.clone()))).take(most).collect()
}

pub fn same_word(name: &str, word: &str) -> bool {
    name.strip_prefix(word).is_some_and(|rest| rest.is_empty() || rest.starts_with(" ("))
}

fn media(kind: &str) -> &'static str {
    if kind == "series" { "tv" } else { "movie" }
}

/// The id add-ons know a title by. TMDB's own stays when it has no other.
pub async fn known_id(client: &Client, key: &str, title: &Title) -> String {
    let Some(id) = title.id.strip_prefix("tmdb:") else { return title.id.clone() };
    let path = format!("/{}/{id}/external_ids", media(&title.kind));
    let answer = get(client, key, &path, &[]).await.unwrap_or_default();
    text(&answer, &["imdb_id"]).filter(|id| id.starts_with("tt")).unwrap_or_else(|| title.id.clone())
}

/// TMDB's own number for a title of IMDb's.
pub async fn find(client: &Client, key: &str, imdb: &str, media: &str) -> Result<Option<String>> {
    let imdb = imdb.split(':').next().unwrap_or_default();
    let found = get(client, key, &format!("/find/{imdb}"), &[("external_source", "imdb_id".into())]).await?;
    let first = found.get(if media == "tv" { "tv_results" } else { "movie_results" }).and_then(|list| list.get(0));
    Ok(first.and_then(|entry| entry.get("id")?.as_i64()).map(|id| id.to_string()))
}

/// What people who liked a title also like.
pub async fn recommendations(client: &Client, key: &str, title: &Title) -> Result<Vec<Title>> {
    let media = media(&title.kind);
    let id = match title.id.strip_prefix("tmdb:") {
        Some(id) => Some(id.to_owned()),
        None => find(client, key, &title.id, media).await?,
    };
    let Some(id) = id else { return Ok(Vec::new()) };
    list(client, key, &List { media, path: format!("/{media}/{id}/recommendations"), filters: Vec::new() }, 1).await
}

/// Adds what TMDB knows to a title page: the cast with photos, similar titles, the trailer and more facts.
pub async fn enrich(client: &Client, key: &str, details: &mut Details, tmdb_id: Option<String>) -> Result<()> {
    let media = media(&details.title.kind);
    let id = match tmdb_id {
        Some(id) => id,
        None if details.title.id.starts_with("tt") => {
            let Some(id) = find(client, key, &details.title.id, media).await? else { return Ok(()) };
            id
        }
        None => return Ok(()),
    };
    let more = [
        ("append_to_response", "credits,videos,recommendations,images,keywords,watch/providers".into()),
        ("include_image_language", "en,null".into()),
    ];
    let page = get(client, key, &format!("/{media}/{id}"), &more).await?;
    fill(details, &page, media);
    let country = sys_locale::get_locales().find_map(|locale| country_in(&locale));
    if let Some(services) = country.and_then(|country| streams_on(&page, &country)) {
        details.facts.push(("Streams on".into(), services));
    }
    Ok(())
}

/// The cast of a film or an episode, with its guests.
pub async fn cast(client: &Client, key: &str, title: &Title, episode: Option<(i64, i64)>) -> Result<Vec<Actor>> {
    let media = media(&title.kind);
    let id = match title.id.strip_prefix("tmdb:") {
        Some(id) => Some(id.split(':').next().unwrap_or(id).to_owned()),
        None if title.id.starts_with("tt") => find(client, key, &title.id, media).await?,
        None => None,
    };
    let Some(id) = id else { return Ok(Vec::new()) };
    let whole = format!("/{media}/{id}/credits");
    let Some((season, number)) = episode.filter(|_| media == "tv") else {
        return Ok(actors(&get(client, key, &whole, &[]).await?));
    };
    let path = format!("/tv/{id}/season/{season}/episode/{number}/credits");
    match get(client, key, &path, &[]).await.map(|page| actors(&page)) {
        Ok(found) if !found.is_empty() => Ok(found),
        // Anime is often counted another way here.
        _ => Ok(actors(&get(client, key, &whole, &[]).await?)),
    }
}

fn actors(page: &Value) -> Vec<Actor> {
    let list = |name: &str| page.get(name).and_then(Value::as_array).into_iter().flatten();
    list("cast")
        .chain(list("guest_stars"))
        .filter_map(|person| {
            let (role, voice) = role(&text(person, &["character"]).unwrap_or_default());
            Some(Actor {
                name: text(person, &["name"])?,
                role,
                photo: picture(text(person, &["profile_path"]), "w185"),
                number: person.get("id").and_then(Value::as_i64),
                voice,
                ..Actor::default()
            })
        })
        .collect()
}

/// More photos of someone, the best liked first.
pub async fn photos(client: &Client, key: &str, person: i64) -> Result<Vec<String>> {
    let page = get(client, key, &format!("/person/{person}/images"), &[]).await?;
    let photos = page.get("profiles").and_then(Value::as_array).into_iter().flatten();
    Ok(photos.filter_map(|photo| picture(text(photo, &["file_path"]), "w185")).collect())
}

/// What tells which collections a title is in. Only the first names of the cast count.
fn marks(page: &Value, media: &str) -> Marks {
    let list = |path: &str| page.pointer(path).and_then(Value::as_array).into_iter().flatten();
    let id = |entry: &Value| entry.get("id").and_then(Value::as_i64);
    let ids = |path: &str, most: usize| list(path).filter_map(id).take(most).collect::<Vec<_>>();
    let codes = list("/origin_country").chain(list("/production_countries"));
    let day = text(page, &["release_date", "first_air_date"]).unwrap_or_default();
    Marks {
        series: media == "tv",
        franchise: page.get("belongs_to_collection").and_then(id),
        companies: ids("/production_companies", 12),
        networks: ids("/networks", 6),
        directors: list("/credits/crew")
            .filter(|person| person.get("job").and_then(Value::as_str) == Some("Director"))
            .filter_map(id)
            .collect(),
        cast: ids("/credits/cast", 8),
        genres: ids("/genres", 12),
        words: list("/keywords/keywords")
            .chain(list("/keywords/results"))
            .filter_map(|word| text(word, &["name"]))
            .collect(),
        language: text(page, &["original_language"]).unwrap_or_default(),
        countries: codes
            .filter_map(|code| code.as_str().map(str::to_owned).or_else(|| text(code, &["iso_3166_1"])))
            .collect(),
        year: day.get(..4).and_then(|year| year.parse().ok()).unwrap_or(0),
        names: Vec::new(),
    }
}

/// The country of a locale such as "de-AT" or "zh_Hant_TW.UTF-8".
fn country_in(locale: &str) -> Option<String> {
    let mut parts = locale.split(['.', '@']).next()?.split(['-', '_']).skip(1);
    parts.find(|part| part.len() == 2 && part.bytes().all(|b| b.is_ascii_alphabetic())).map(str::to_uppercase)
}

/// The services that show a title there for a subscription or for free. TMDB has them from JustWatch, which it asks to
/// name. The idea is from Nuviofy (GPL-3.0).
fn streams_on(page: &Value, country: &str) -> Option<String> {
    let here = page.get("watch/providers")?.get("results")?.get(country)?;
    let mut names: Vec<String> = Vec::new();
    for kind in ["flatrate", "free", "ads"] {
        let mut offers: Vec<&Value> = here.get(kind).and_then(Value::as_array).into_iter().flatten().collect();
        offers.sort_by_key(|offer| offer.get("display_priority").and_then(Value::as_i64).unwrap_or(i64::MAX));
        for name in offers.into_iter().filter_map(|offer| text(offer, &["provider_name"])) {
            // "Netflix Standard with Ads" is no other place than "Netflix".
            if !names.iter().any(|known| name.starts_with(known.as_str())) {
                names.push(name);
            }
        }
    }
    names.truncate(4);
    (!names.is_empty()).then(|| format!("{} (JustWatch)", names.join(", ")))
}

fn fill(details: &mut Details, page: &Value, media: &str) {
    let list = |path: &str| page.pointer(path).and_then(Value::as_array).into_iter().flatten();
    let cast: Vec<Person> = list("/credits/cast")
        .take(24)
        .filter_map(|person| {
            Some(Person {
                name: text(person, &["name"])?,
                role: text(person, &["character"]).unwrap_or_default(),
                photo: picture(text(person, &["profile_path"]), "w185"),
            })
        })
        .collect();
    if !cast.is_empty() {
        details.cast = cast;
    }
    details.marks = marks(page, media);
    let similar: Vec<Title> = list("/recommendations/results").filter_map(|entry| title(entry, media)).collect();
    if !similar.is_empty() {
        details.similar = similar;
    }
    let trailer = list("/videos/results")
        .filter(|video| video.get("site").and_then(Value::as_str) == Some("YouTube"))
        .filter(|video| video.get("type").and_then(Value::as_str) == Some("Trailer"))
        .find_map(|video| text(video, &["key"]).filter(|id| youtube_id(id)));
    details.trailer = trailer.or(details.trailer.take());
    let title = &mut details.title;
    title.backdrop = title.backdrop.take().or_else(|| picture(text(page, &["backdrop_path"]), "w1280"));
    title.poster = title.poster.take().or_else(|| picture(text(page, &["poster_path"]), "w500"));
    if title.logo.is_none() {
        title.logo = list("/images/logos")
            .filter_map(|logo| text(logo, &["file_path"]))
            .find(|path| path.ends_with(".png"))
            .and_then(|path| picture(Some(path), "w500"));
    }
    if title.overview.is_empty() {
        title.overview = text(page, &["overview"]).unwrap_or_default();
    }
    if title.genres.is_empty() {
        title.genres = list("/genres").filter_map(|genre| text(genre, &["name"])).collect();
    }
    if title.runtime.is_empty()
        && let Some(minutes) = page.get("runtime").and_then(Value::as_i64).filter(|minutes| *minutes > 0)
    {
        title.runtime = format!("{minutes} min");
    }
    let joined = |path: &str, count: usize| {
        list(path).filter_map(|entry| text(entry, &["name"])).take(count).collect::<Vec<_>>().join(", ")
    };
    let made = list("/credits/crew")
        .filter(|person| person.get("job").and_then(Value::as_str) == Some("Director"))
        .filter_map(|person| text(person, &["name"]))
        .take(3)
        .collect::<Vec<_>>()
        .join(", ");
    let made = if made.is_empty() { joined("/created_by", 3) } else { made };
    let date =
        text(page, &["release_date", "first_air_date"]).as_deref().and_then(day).map(nice_day).unwrap_or_default();
    for (name, value) in [
        (if media == "tv" { "Created by" } else { "Directed by" }, made),
        ("Released", date),
        ("Network", joined("/networks", 2)),
        ("Studio", if media == "tv" { String::new() } else { joined("/production_companies", 2) }),
        ("Status", text(page, &["status"]).unwrap_or_default()),
    ] {
        if !value.is_empty() && !details.facts.iter().any(|(known, _)| known == name) {
            details.facts.push((name.to_owned(), value));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn an_episode_has_guests() {
        let page: Value = serde_json::from_str(
            r#"{"cast":[{"id":7,"name":"A","character":"Hero","profile_path":"/a.jpg"},{"name":""}],
                "guest_stars":[{"id":8,"name":"B","character":"Robot (voice)","profile_path":null}]}"#,
        )
        .unwrap();
        let found = actors(&page);
        assert_eq!(found.len(), 2);
        assert_eq!(
            (found[0].number, found[0].photo.as_deref()),
            (Some(7), Some("https://image.tmdb.org/t/p/w185/a.jpg"))
        );
        assert_eq!((found[1].role.as_str(), found[1].voice), ("Robot", true));
    }

    #[test]
    fn a_page_fills_what_the_add_on_left_out() {
        let page = serde_json::json!({
            "id": 7, "overview": "Story", "runtime": 101, "backdrop_path": "/b.jpg", "release_date": "2024-05-03",
            "genres": [{"id": 18, "name": "Drama"}], "production_companies": [{"id": 3, "name": "Studio"}],
            "belongs_to_collection": {"id": 10}, "keywords": {"keywords": [{"id": 1, "name": "heist"}]},
            "original_language": "ko", "production_countries": [{"iso_3166_1": "KR"}],
            "credits": {"cast": [{"name": "Ada", "character": "Mia", "profile_path": "/a.jpg"}, {"name": "Ren", "profile_path": null}],
                        "crew": [{"id": 5, "name": "Kai", "job": "Director"}, {"name": "Lee", "job": "Editor"}]},
            "videos": {"results": [{"site": "YouTube", "type": "Clip", "key": "aaaaaaaaaaa"}, {"site": "YouTube", "type": "Trailer", "key": "abcdefghijk"}]},
            "recommendations": {"results": [{"id": 8, "title": "Next", "vote_average": 7.25, "release_date": "2020-01-01"}]},
            "images": {"logos": [{"file_path": "/l.svg"}, {"file_path": "/l.png"}]}
        });
        let mut details = Details {
            title: Title { name: "Known".into(), overview: "Mine".into(), ..Title::default() },
            ..Details::default()
        };
        fill(&mut details, &page, "movie");
        assert_eq!(details.cast[0].photo.as_deref(), Some("https://image.tmdb.org/t/p/w185/a.jpg"));
        assert_eq!(details.cast[1].photo, None);
        assert_eq!((details.title.overview.as_str(), details.title.runtime.as_str()), ("Mine", "101 min"));
        assert_eq!(details.title.logo.as_deref(), Some("https://image.tmdb.org/t/p/w500/l.png"));
        assert_eq!(details.trailer.as_deref(), Some("abcdefghijk"));
        assert_eq!((details.similar[0].id.as_str(), details.similar[0].rating.as_str()), ("tmdb:8", "7.2"));
        let marks = &details.marks;
        assert_eq!((marks.franchise, marks.year, marks.language.as_str()), (Some(10), 2024, "ko"));
        assert_eq!((&marks.companies, &marks.directors, &marks.genres), (&vec![3], &vec![5], &vec![18]));
        assert_eq!((&marks.words, &marks.countries), (&vec!["heist".to_owned()], &vec!["KR".to_owned()]));
        assert!(details.facts.contains(&("Directed by".into(), "Kai".into())));
        assert!(details.facts.contains(&("Released".into(), "3 May 2024".into())));
    }

    #[test]
    fn says_where_a_title_streams_in_the_viewers_country() {
        let offer = |name: &str, place: i64| serde_json::json!({"provider_name": name, "display_priority": place});
        let page = serde_json::json!({"watch/providers": {"results": {
            "AT": {"flatrate": [offer("Sky X", 9), offer("Netflix", 1), offer("Netflix Standard with Ads", 2)],
                   "ads": [offer("Pluto TV", 3)], "buy": [offer("Apple TV", 0)]},
            "DE": {"buy": [offer("Apple TV", 0)]}}}});
        assert_eq!(streams_on(&page, "AT").as_deref(), Some("Netflix, Sky X, Pluto TV (JustWatch)"));
        assert_eq!((streams_on(&page, "DE"), streams_on(&page, "FR")), (None, None));
        let countries = ["de-AT", "zh_Hant_TW.UTF-8", "en", "sr-Latn-rs"].map(country_in);
        assert_eq!(countries, [Some("AT".into()), Some("TW".into()), None, Some("RS".into())]);
    }

    #[test]
    fn a_director_has_only_what_they_directed() {
        let film = |id: i64, job: &str, votes: i64, score: f64, day: &str| {
            serde_json::json!({"id": id, "title": format!("Film {id}"), "job": job, "vote_count": votes,
                "vote_average": score, "release_date": day})
        };
        let answer = serde_json::json!({"crew": [
            film(1, "Director", 900, 8.0, "2001-01-01"), film(2, "Producer", 5000, 9.0, "2002-01-01"),
            film(3, "Director", 3000, 7.0, "2010-01-01"), film(4, "Director", 0, 0.0, "2028-01-01")]});
        let ids = |filters: &[(&'static str, String)]| {
            directed(&answer, filters).into_iter().map(|title| title.id).collect::<Vec<_>>()
        };
        assert_eq!(ids(&[]), ["tmdb:3", "tmdb:1", "tmdb:4"]);
        assert_eq!(
            ids(&[("sort_by", "vote_average.desc".into()), ("vote_count.gte", "400".into())]),
            ["tmdb:1", "tmdb:3"]
        );
        assert_eq!(
            ids(&[("sort_by", "date.desc".into()), ("primary_release_date.lte", "2026-12-26".into())]),
            ["tmdb:3", "tmdb:1"]
        );
        assert!(same_word("artificial intelligence (a.i.)", "artificial intelligence"));
        assert!(!same_word("spy thriller", "spy"));
    }

    #[test]
    fn a_person_brings_what_they_played_in() {
        let credits = serde_json::json!({
            "cast": [
                {"id": 1, "media_type": "movie", "title": "Small", "vote_count": 10},
                {"id": 2, "media_type": "tv", "name": "Late Talk", "vote_count": 900, "genre_ids": [10767]},
                {"id": 3, "media_type": "tv", "name": "Big", "vote_count": 500},
                {"id": 3, "media_type": "tv", "name": "Big", "vote_count": 500}],
            "crew": [{"id": 4, "media_type": "movie", "title": "Hers", "vote_count": 5, "job": "Director"}]});
        let names = |directs| played(&credits, directs, 9).into_iter().map(|title| title.name).collect::<Vec<_>>();
        assert_eq!(names(false), ["Big", "Small"]);
        assert_eq!(names(true), ["Hers"]);
        assert!(is_called("Mira Vale-Ruiz", "ruiz mir") && !is_called("Mira Vale", "vale tom"));
    }
}
