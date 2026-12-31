//! Lists of music that need no account: Apple's charts and search, Audius, the Internet Archive and Radio Browser.
//!
//! Apple only says what exists, so its songs have to be found elsewhere. The other three play what they list.

use std::collections::BTreeMap;

use anyhow::{Context, Result, bail};
use reqwest::Client;
use serde_json::Value;

use super::free::{self, is_whole};
use super::song::{Album, Entry, Group, Kind, Song, Sound};
use crate::debrid::{form, number};
use crate::sources::fetch;

const LARGEST: usize = 8 * 1024 * 1024;
/// The name Audius and the stations see.
const NAME: &str = "NuvioMax";
/// Volunteers run these, so one of them can be away.
const RADIO: [&str; 3] = ["all.api.radio-browser.info", "de1.api.radio-browser.info", "fi1.api.radio-browser.info"];
/// Apple's numbers for the genres.
pub const GENRES: [(&str, u32); 8] = [
    ("Pop", 14),
    ("Hip-hop", 18),
    ("Rock", 21),
    ("R&B", 15),
    ("Electronic", 7),
    ("House", 1048),
    ("Jazz", 11),
    ("Classical", 5),
];
/// Albums of the Internet Archive that may be shared: by small labels and the Free Music Archive under a licence that
/// says so, by Jamendo, and the classics that Musopen set free.
const FREE_ALBUMS: &str = "(((collection:netlabels OR collection:freemusicarchive) AND licenseurl:*creativecommons*) \
    OR collection:jamendo-albums OR collection:musopen OR identifier:MusopenCollectionAsFlac)";
/// Recordings of concerts, by bands that allow it.
const CONCERTS: &str = "collection:etree";
const LOSSLESS: [&str; 3] = ["Flac", "24bit Flac", "WAVE"];
const SMALL: [&str; 5] = ["VBR MP3", "128Kbps MP3", "MP3", "64Kbps MP3", "Ogg Vorbis"];
pub const STATIONS: [&str; 7] = ["news", "jazz", "classical", "rock", "electronic", "80s", "lofi"];

/// A list on a page of Music.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum List {
    TopSongs,
    TopAlbums,
    DiscoverAlbums {
        lossless: bool,
    },
    DiscoverSongs {
        lossless: bool,
    },
    /// The place in [`GENRES`].
    Genre(usize),
    /// Free to hear: the songs of the week, albums and recordings of concerts.
    FreeSongs,
    FreeAlbums {
        lossless: bool,
    },
    Concerts {
        lossless: bool,
    },
    Podcasts,
    Books,
    FreeBooks,
    Stations,
    /// The place in [`STATIONS`].
    StationsOf(usize),
}

/// An address, or the same one at the pretend services of a test build.
pub fn address(host: &str, path: &str) -> String {
    match option_env!("NUVIO_MAX_MUSIC") {
        Some(base) => format!("{base}/{host}/{path}"),
        None => format!("https://{host}/{path}"),
    }
}

pub async fn ask(client: &Client, host: &str, path: &str) -> Result<Value> {
    let body = fetch(client, &address(host, path), LARGEST).await?;
    serde_json::from_slice(&body).context("The server's answer can't be read")
}

pub fn text(value: &Value) -> Option<String> {
    let text = value.as_str().map(str::to_owned).or_else(|| number(value).map(|number| number.to_string()))?;
    let text = text.trim();
    (!text.is_empty()).then(|| text.to_owned())
}

pub fn rows(value: &Value) -> impl Iterator<Item = &Value> {
    value.as_array().into_iter().flatten()
}

/// Apple's covers come in any size.
fn cover(url: &Value) -> Option<String> {
    let url = url.as_str().filter(|url| url.starts_with("http"))?;
    let (folder, name) = url.rsplit_once('/')?;
    let sized = name.split_once('x').is_some_and(|(width, _)| width.parse::<u32>().is_ok());
    let end = name.rsplit('.').next().unwrap_or("jpg");
    Some(if sized { format!("{folder}/600x600bb.{end}") } else { url.to_owned() })
}

fn apple_song(id: String, title: String, artist: String, art: Option<String>) -> Song {
    Song { id: format!("apple:song:{id}"), title, artist, art, ..Song::default() }
}

fn apple_album(group: Group, id: &str, title: String, artist: String, art: Option<String>) -> Album {
    let kind = match group {
        Group::Artist => "artist",
        Group::Podcast => "podcast",
        Group::Book => "book",
        Group::Album | Group::Playlist => "album",
    };
    Album { id: format!("apple:{kind}:{id}"), group, title, artist, art, lossless: false }
}

/// `most-played` and `top`.
fn chart(answer: &Value, group: Option<Group>) -> Vec<Entry> {
    let read = |row: &Value| {
        let (id, title) = (text(&row["id"])?, text(&row["name"])?);
        let (artist, art) = (text(&row["artistName"]).unwrap_or_default(), cover(&row["artworkUrl100"]));
        Some(match group {
            None => Entry::Song(apple_song(id, title, artist, art)),
            Some(group) => Entry::Album(apple_album(group, &id, title, artist, art)),
        })
    };
    rows(&answer["feed"]["results"]).filter_map(read).collect()
}

/// The chart of a genre, an older feed with everything in labels.
fn genre(answer: &Value) -> Vec<Entry> {
    let entry = &answer["feed"]["entry"];
    // A single song is no list.
    let list =
        if entry.is_object() { std::slice::from_ref(entry) } else { entry.as_array().map_or(&[][..], |list| list) };
    let read = |row: &Value| {
        let art = rows(&row["im:image"]).last().and_then(|image| cover(&image["label"]));
        Some(Entry::Song(apple_song(
            text(&row["id"]["attributes"]["im:id"])?,
            text(&row["im:name"]["label"])?,
            text(&row["im:artist"]["label"]).unwrap_or_default(),
            art,
        )))
    };
    list.iter().filter_map(read).collect()
}

/// Any of the rows that Apple's search and look-up send.
fn found(row: &Value) -> Option<Entry> {
    let field = |name: &str| text(&row[name]);
    let art = cover(&row["artworkUrl100"]).or_else(|| cover(&row["artworkUrl600"]));
    let artist = field("artistName").unwrap_or_default();
    let album = |group, id: &str, name: &str| {
        Some(Entry::Album(apple_album(group, &field(id)?, field(name)?, artist.clone(), art.clone())))
    };
    match (row["wrapperType"].as_str().unwrap_or_default(), row["kind"].as_str().unwrap_or_default()) {
        ("track", "podcast") => album(Group::Podcast, "collectionId", "collectionName"),
        ("track", "song") => {
            let mut song = apple_song(field("trackId")?, field("trackName")?, artist, art);
            song.album = field("collectionName").unwrap_or_default();
            song.seconds = row["trackTimeMillis"].as_f64().unwrap_or(0.0) / 1000.0;
            Some(Entry::Song(song))
        }
        ("collection", _) => album(Group::Album, "collectionId", "collectionName"),
        ("audiobook", _) => album(Group::Book, "collectionId", "collectionName"),
        ("artist", _) => album(Group::Artist, "artistId", "artistName"),
        _ => None,
    }
}

fn audius(answer: &Value) -> Vec<Entry> {
    let read = |row: &Value| {
        if row["is_streamable"] == false || row["access"]["stream"] == false {
            return None;
        }
        let id = text(&row["id"])?;
        let sound = address("api.audius.co", &format!("v1/tracks/{id}/stream?app_name={NAME}"));
        Some(Entry::Song(Song {
            id: format!("audius:{id}"),
            title: text(&row["title"])?,
            artist: text(&row["user"]["name"]).unwrap_or_default(),
            art: text(&row["artwork"]["480x480"]).or_else(|| text(&row["artwork"]["150x150"])),
            seconds: row["duration"].as_f64().unwrap_or(0.0),
            sound: Sound::Link(sound),
            shared: row["is_downloadable"] == true,
            ..Song::default()
        }))
    };
    rows(&answer["data"]).filter_map(read).collect()
}

fn archive(answer: &Value, group: Group) -> Vec<Entry> {
    let first = |value: &Value| text(value).or_else(|| text(&value[0]));
    let read = |row: &Value| {
        let id = text(&row["identifier"])?;
        let mut title = first(&row["title"])?;
        let artist = first(&row["creator"]).unwrap_or_else(|| {
            // Jamendo's albums name their maker in the title only.
            let named = title.split_once(" - ").filter(|_| group == Group::Album);
            let (artist, album) = named.map_or(("", title.as_str()), |(artist, album)| (artist.trim(), album.trim()));
            let artist = artist.to_owned();
            title = album.to_owned();
            artist
        });
        // "Artist - Album" says the artist twice.
        let short = title.strip_prefix(&artist).map(|rest| rest.trim_start_matches([' ', '-', ':'])).unwrap_or(&title);
        let title = if short.is_empty() || artist.is_empty() { title.clone() } else { short.to_owned() };
        let art = Some(address("archive.org", &format!("services/img/{id}")));
        let lossless = rows(&row["format"]).any(|format| LOSSLESS.iter().any(|known| format == *known));
        Some(Entry::Album(Album { id: format!("archive:{id}"), group, title, artist, art, lossless }))
    };
    rows(&answer["response"]["docs"]).filter_map(read).collect()
}

/// The recordings of an item, each in one of its formats: as it was recorded where `whole` asks for that, else small.
fn recordings(answer: &Value, album: &Album, whole: bool) -> Vec<Song> {
    let by_size: Vec<&str> = SMALL.iter().chain(&LOSSLESS).copied().collect();
    let by_wish: Vec<&str> = if whole { LOSSLESS.iter().chain(&SMALL).copied().collect() } else { by_size.clone() };
    let rank = |file: &Value, formats: &[&str]| formats.iter().position(|format| file["format"] == *format);
    let item = album.id.trim_start_matches("archive:");
    // The files of one recording are named after the one they were made from.
    let mut versions: BTreeMap<String, Vec<(String, &Value)>> = BTreeMap::new();
    for file in rows(&answer["result"]).chain(rows(&answer["files"])) {
        if rank(file, &by_size).is_none() || file["private"] == "true" {
            continue;
        }
        let Some(name) = text(&file["name"]) else { continue };
        let from = text(&file["original"]).unwrap_or_else(|| name.clone());
        let bare = from.rsplit_once('.').map_or(from.as_str(), |(bare, _)| bare).to_owned();
        versions.entry(bare).or_default().push((name, file));
    }
    let mut songs: Vec<(u64, String, usize, Song)> = Vec::new();
    for files in versions.values() {
        let of_any = |field: &str| files.iter().find_map(|(_, file)| text(&file[field]));
        let best = |formats: &[&str]| files.iter().min_by_key(|(_, file)| rank(file, formats));
        let (Some((name, file)), Some((small, _))) = (best(&by_wish), best(&by_size)) else { continue };
        // "3", "03/12" or nothing.
        let digits: String = of_any("track").unwrap_or_default().chars().take_while(char::is_ascii_digit).collect();
        let path = percent_encoding::utf8_percent_encode(name, percent_encoding::NON_ALPHANUMERIC).to_string();
        let path = path.replace("%2F", "/").replace("%2E", ".");
        let length = text(&file["length"]).or_else(|| of_any("length")).unwrap_or_default();
        let seconds = length.split(':').try_fold(0.0, |sum, part| Some(sum * 60.0 + part.parse::<f64>().ok()?));
        let title = of_any("title").unwrap_or_else(|| super::cloud::track(name.rsplit('/').next().unwrap_or(name)).1);
        let format = rank(file, &by_wish).unwrap_or(usize::MAX);
        let song = Song {
            // The same whichever file plays, so that a saved song stays saved.
            id: format!("{}/{small}", album.id),
            kind: if album.group == Group::Book { Kind::Spoken } else { Kind::Song },
            title,
            artist: album.artist.clone(),
            album: album.title.clone(),
            art: album.art.clone(),
            seconds: seconds.unwrap_or(0.0),
            sound: Sound::Link(address("archive.org", &format!("download/{item}/{path}"))),
            lossless: LOSSLESS.iter().any(|lossless| file["format"] == *lossless),
            shared: true,
            ..Song::default()
        };
        songs.push((digits.parse().unwrap_or(u64::MAX), small.clone(), format, song));
    }
    // Some makers send a folder with each format, and every song is in both.
    let twice: Vec<bool> = songs
        .iter()
        .map(|(track, _, format, song)| {
            songs.iter().any(|(other_track, _, better, other)| {
                *track != u64::MAX && track == other_track && better < format && song.title == other.title
            })
        })
        .collect();
    let mut twice = twice.into_iter();
    songs.retain(|_| !twice.next().unwrap_or_default());
    songs.sort_by(|a, b| (a.0, &a.1).cmp(&(b.0, &b.1)));
    songs.into_iter().map(|(.., song)| song).collect()
}

fn stations(answer: &Value) -> Vec<Entry> {
    let read = |row: &Value| {
        let link = text(&row["url_resolved"]).filter(|url| url.starts_with("https://"))?;
        let quality = number(&row["bitrate"]).filter(|rate| *rate > 0).map(|rate| format!("{rate} kbps"));
        let place = text(&row["country"]);
        Some(Entry::Song(Song {
            id: format!("radio:{}", text(&row["stationuuid"])?),
            kind: Kind::Station,
            title: text(&row["name"])?,
            artist: place.into_iter().chain(quality).collect::<Vec<_>>().join(" · "),
            lossless: text(&row["codec"]).is_some_and(|codec| is_whole(&codec)),
            art: text(&row["favicon"]).filter(|url| url.starts_with("https://")),
            sound: Sound::Link(link),
            ..Song::default()
        }))
    };
    let mut seen = std::collections::HashSet::new();
    let name = |entry: &Entry| match entry {
        Entry::Song(song) => song.title.to_lowercase(),
        Entry::Link(link) => link.title.to_lowercase(),
        _ => String::new(),
    };
    rows(answer).filter_map(read).filter(|entry| seen.insert(name(entry))).collect()
}

async fn radio(client: &Client, wanted: &[(&'static str, String)]) -> Result<Vec<Entry>> {
    let mut query = vec![
        ("limit", "60".to_owned()),
        ("hidebroken", "true".to_owned()),
        ("is_https", "true".to_owned()),
        ("order", "clickcount".to_owned()),
        ("reverse", "true".to_owned()),
    ];
    query.extend(wanted.iter().cloned());
    let path = format!("json/stations/search?{}", form(&query));
    for host in RADIO {
        if let Ok(answer) = ask(client, host, &path).await {
            return Ok(stations(&answer));
        }
    }
    bail!("The list of stations can't be reached")
}

async fn search_archive(client: &Client, query: &str, sort: &str, group: Group) -> Result<Vec<Entry>> {
    let query = form(&[
        ("q", query.to_owned()),
        ("fl[]", "identifier,title,creator,format".to_owned()),
        ("sort[]", sort.to_owned()),
        ("rows", "40".to_owned()),
        ("output", "json".to_owned()),
    ]);
    Ok(archive(&ask(client, "archive.org", &format!("advancedsearch.php?{query}")).await?, group))
}

/// Leaves out what is only a folder of others, and the few in formats that nothing here plays.
fn playable(what: &str, lossless: bool) -> String {
    let small = if lossless { "" } else { " OR format:\"VBR MP3\" OR format:\"Ogg Vorbis\"" };
    format!("{what} AND (format:Flac OR format:\"24bit Flac\"{small})")
}

/// What somebody typed, without what the Archive would read as a command.
fn quiet(words: &str) -> String {
    let words = words.replace(|letter: char| !letter.is_alphanumeric() && letter != '\'', " ");
    words.split_whitespace().map(str::to_lowercase).collect::<Vec<_>>().join(" AND ")
}

/// Everything with all of these words in its title or its maker's name. Descriptions name too much else.
fn about(words: &str) -> String {
    const SMALL_WORDS: [&str; 7] = ["the", "a", "an", "and", "of", "in", "or"];
    let quiet = quiet(words);
    let all: Vec<&str> = quiet.split(" AND ").collect();
    let telling: Vec<&str> = all.iter().copied().filter(|word| !SMALL_WORDS.contains(word)).collect();
    let asked = if telling.is_empty() { all } else { telling };
    // The star finds "Alice's" for "alice". The Archive can't look for one after an apostrophe.
    let star = |word: &str| if word.chars().count() > 2 && !word.contains('\'') { "*" } else { "" };
    let named = |word: &str| format!("(title:{word}{0} OR creator:{word}{0})", star(word));
    asked.into_iter().map(named).collect::<Vec<_>>().join(" AND ")
}

/// Songs from the albums that this artist gives away, first from the one that the song is said to be on.
pub async fn archive_songs(client: &Client, song: &Song, whole: bool) -> Result<Vec<Song>> {
    const MOST: usize = 4;
    if song.artist.trim().is_empty() {
        return Ok(Vec::new());
    }
    let query =
        playable(&format!("{FREE_ALBUMS} AND {}", about(super::find::without_notes(&song.artist).trim())), false);
    let mut albums = free::albums_in(search_archive(client, &query, "downloads desc", Group::Album).await?);
    let named = super::find::words(&song.album);
    albums.sort_by_key(|album| super::find::words(&album.title) != named);
    let asked = albums.iter().take(MOST).map(|album| songs(client, album, whole));
    Ok(futures_util::future::join_all(asked).await.into_iter().flat_map(Result::unwrap_or_default).collect())
}

/// Albums and concerts that may be shared.
pub async fn archive_albums(client: &Client, words: &str, lossless: bool) -> Result<Vec<Album>> {
    let query = playable(&format!("({FREE_ALBUMS} OR {CONCERTS}) AND {}", about(words)), lossless);
    Ok(free::albums_in(search_archive(client, &query, "downloads desc", Group::Album).await?))
}

/// Books read by volunteers.
pub async fn archive_books(client: &Client, words: &str) -> Result<Vec<Album>> {
    let query = format!("collection:librivoxaudio AND mediatype:audio AND {}", about(words));
    Ok(free::albums_in(search_archive(client, &query, "downloads desc", Group::Book).await?))
}

/// Songs that their artists give away on Audius.
pub async fn audius_songs(client: &Client, words: &str) -> Result<Vec<Song>> {
    let query = form(&[("query", words.to_owned()), ("app_name", NAME.to_owned())]);
    Ok(free::songs_in(audius(&ask(client, "api.audius.co", &format!("v1/tracks/search?{query}")).await?)))
}

/// Stations with these words in their name.
pub async fn stations_named(client: &Client, words: &str) -> Result<Vec<Entry>> {
    radio(client, &[("name", words.to_owned())]).await
}

pub async fn list(client: &Client, list: List) -> Result<Vec<Entry>> {
    const CHARTS: &str = "rss.marketingtools.apple.com";
    let chart_of =
        async |path: &str, group| Ok(chart(&ask(client, CHARTS, &format!("api/v2/us/{path}")).await?, group));
    match list {
        List::TopSongs => chart_of("music/most-played/50/songs.json", None).await,
        List::TopAlbums => chart_of("music/most-played/50/albums.json", Some(Group::Album)).await,
        List::Podcasts => chart_of("podcasts/top/50/podcasts.json", Some(Group::Podcast)).await,
        List::Books => chart_of("audio-books/top/50/audio-books.json", Some(Group::Book)).await,
        List::Genre(at) => {
            let path = format!("us/rss/topsongs/limit=50/genre={}/json", GENRES[at].1);
            Ok(genre(&ask(client, "itunes.apple.com", &path).await?))
        }
        List::DiscoverAlbums { lossless } => {
            Ok(super::discover::albums(client, "", lossless).await?.into_iter().map(Entry::Album).collect())
        }
        List::DiscoverSongs { lossless } => {
            Ok(super::discover::songs(client, "", lossless).await?.into_iter().map(Entry::Song).collect())
        }
        List::FreeSongs => {
            Ok(audius(&ask(client, "api.audius.co", &format!("v1/tracks/trending?time=week&app_name={NAME}")).await?))
        }
        List::FreeAlbums { lossless } => {
            search_archive(client, &playable(FREE_ALBUMS, lossless), "week desc", Group::Album).await
        }
        List::Concerts { lossless } => {
            search_archive(client, &playable(CONCERTS, lossless), "week desc", Group::Album).await
        }
        List::FreeBooks => {
            search_archive(client, "collection:librivoxaudio AND mediatype:audio", "week desc", Group::Book).await
        }
        List::Stations => radio(client, &[]).await,
        List::StationsOf(at) => radio(client, &[("tag", STATIONS[at].to_owned())]).await,
    }
}

/// What Apple's search is asked for, with the names it has for them.
#[derive(Debug, Clone, Copy)]
pub enum Named {
    Songs,
    Albums,
    Artists,
    Podcasts,
    Books,
}

/// What there is by that name, whoever has it.
pub async fn named(client: &Client, words: &str, what: Named) -> Result<Vec<Entry>> {
    let (field, kind, limit) = match what {
        Named::Songs => ("entity", "song", 40),
        Named::Albums => ("entity", "album", 30),
        Named::Artists => ("entity", "musicArtist", 12),
        Named::Podcasts => ("entity", "podcast", 25),
        Named::Books => ("media", "audiobook", 25),
    };
    let query = form(&[
        ("term", words.to_owned()),
        ("country", "us".to_owned()),
        (field, kind.to_owned()),
        ("limit", limit.to_string()),
    ]);
    let answer = ask(client, "itunes.apple.com", &format!("search?{query}")).await?;
    Ok(rows(&answer["results"]).filter_map(found).collect())
}

async fn look_up(client: &Client, id: &str, entity: &str, limit: u32) -> Result<Value> {
    let query = form(&[
        ("id", id.to_owned()),
        ("country", "us".to_owned()),
        ("entity", entity.to_owned()),
        ("limit", limit.to_string()),
    ]);
    ask(client, "itunes.apple.com", &format!("lookup?{query}")).await
}

/// The songs, episodes or chapters of something from these lists.
pub async fn songs(client: &Client, album: &Album, whole: bool) -> Result<Vec<Song>> {
    if album.id.starts_with(super::discover::PREFIX) {
        return super::discover::tracks(client, album, whole).await;
    }
    if album.id.starts_with(free::WOLNE) {
        return free::wolne_chapters(client, album).await;
    }
    if let Some(id) = album.id.strip_prefix("archive:") {
        let answer = ask(client, "archive.org", &format!("metadata/{id}/files")).await?;
        return Ok(recordings(&answer, album, whole));
    }
    let Some((kind, id)) = album.id.strip_prefix("apple:").and_then(|id| id.split_once(':')) else {
        bail!("Nobody knows this list any more")
    };
    if kind == "podcast" {
        let answer = look_up(client, id, "podcast", 1).await?;
        let feed = text(&answer["results"][0]["feedUrl"]).context("This podcast has no public feed")?;
        let feed = fetch(client, &super::feed::secure(&feed), 24 * 1024 * 1024).await?;
        let show = album.clone();
        return Ok(
            tokio::task::spawn_blocking(move || super::feed::episodes(&String::from_utf8_lossy(&feed), &show)).await?
        );
    }
    let answer = look_up(client, id, "song", 200).await?;
    let mut tracks: Vec<&Value> = rows(&answer["results"]).filter(|row| row["wrapperType"] == "track").collect();
    if kind == "album" {
        tracks.sort_by_key(|row| (number(&row["discNumber"]), number(&row["trackNumber"])));
    }
    let songs = tracks.into_iter().filter_map(found);
    Ok(songs.filter_map(|entry| if let Entry::Song(song) = entry { Some(song) } else { None }).collect())
}

/// The albums of an artist, the newest first.
pub async fn albums(client: &Client, artist: &Album) -> Vec<Entry> {
    let Some(id) = artist.id.strip_prefix("apple:artist:") else { return Vec::new() };
    let Ok(answer) = look_up(client, id, "album", 60).await else { return Vec::new() };
    let mut albums: Vec<&Value> = rows(&answer["results"]).filter(|row| row["wrapperType"] == "collection").collect();
    albums.sort_by_key(|row| std::cmp::Reverse(row["releaseDate"].as_str()));
    albums.into_iter().filter_map(found).collect()
}

/// A free reading of a book, if there is one.
pub async fn free_reading(client: &Client, book: &Album) -> Result<Option<Vec<Song>>> {
    let title = super::find::without_subtitle(&book.title);
    let query = format!("collection:librivoxaudio AND mediatype:audio AND title:({})", quiet(title));
    let found = free::albums_in(search_archive(client, &query, "downloads desc", Group::Book).await?);
    let Some(same) = found.into_iter().find(|other| super::find::same_book(book, other)) else { return Ok(None) };
    Ok(Some(songs(client, &same, false).await?).filter(|songs| !songs.is_empty()))
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn covers_are_asked_for_in_a_useful_size() {
        let url = |url: &str| cover(&json!(url)).unwrap();
        assert_eq!(url("https://a.mzstatic.com/x/100x100bb.jpg"), "https://a.mzstatic.com/x/600x600bb.jpg");
        assert_eq!(url("https://a.mzstatic.com/x/170x170bb.png"), "https://a.mzstatic.com/x/600x600bb.png");
        assert_eq!(url("https://host/cover.jpg"), "https://host/cover.jpg");
    }

    #[test]
    fn reads_the_chart_of_a_genre() {
        let one = json!({ "im:name": { "label": "Song" }, "im:artist": { "label": "Someone" },
            "im:image": [{ "label": "https://h/55x55bb.png" }, { "label": "https://h/170x170bb.png" }],
            "id": { "attributes": { "im:id": "7" } } });
        assert_eq!(genre(&json!({ "feed": { "entry": one } })).len(), 1);
        let Entry::Song(song) = &genre(&json!({ "feed": { "entry": [one] } }))[0] else { panic!() };
        assert_eq!((song.id.as_str(), song.artist.as_str(), &song.sound), ("apple:song:7", "Someone", &Sound::Find));
    }

    #[test]
    fn takes_one_format_of_a_recording_and_keeps_its_order() {
        let album = Album { id: "archive:item".into(), title: "Album".into(), ..Album::default() };
        let answer = json!({ "result": [
            { "name": "b two.mp3", "format": "VBR MP3", "title": "Two", "track": "2/9", "length": "3:07" },
            { "name": "a.flac", "format": "Flac", "title": "One" },
            { "name": "10 last.mp3", "format": "VBR MP3", "track": "10" },
            { "name": "a.mp3", "format": "VBR MP3", "title": "One", "track": "1", "length": "61.5" },
        ] });
        let songs = recordings(&answer, &album, false);
        assert_eq!(songs.iter().map(|song| song.title.as_str()).collect::<Vec<_>>(), ["One", "Two", "last"]);
        assert_eq!((songs[0].seconds, songs[1].seconds), (61.5, 187.0));
        assert_eq!(songs[1].sound, Sound::Link(address("archive.org", "download/item/b%20two.mp3")));
        // The lossless file plays where there is one, and the song is still the same one.
        let whole = recordings(&answer, &album, true);
        assert_eq!(whole.iter().map(|song| song.lossless).collect::<Vec<_>>(), [true, false, false]);
        assert_eq!(whole[0].sound, Sound::Link(address("archive.org", "download/item/a.flac")));
        assert_eq!(
            whole.iter().map(|song| &song.id).collect::<Vec<_>>(),
            songs.iter().map(|song| &song.id).collect::<Vec<_>>()
        );
        assert_eq!(whole[0].seconds, 61.5);
    }

    #[test]
    fn a_song_in_two_folders_is_one_song() {
        let album = Album { id: "archive:item".into(), ..Album::default() };
        let file = |name: &str, format: &str, title: &str, track: &str| json!({ "name": name, "format": format, "title": title, "track": track });
        let answer = json!({ "result": [
            file("mp3/01 one.mp3", "VBR MP3", "One", "1"), file("flac/one.flac", "Flac", "One", "1"),
            file("disc2/tuning.flac", "Flac", "Tuning", "1"), file("disc3/tuning.flac", "Flac", "Tuning", "1"),
        ] });
        let songs = recordings(&answer, &album, true);
        assert_eq!(songs.iter().filter(|song| song.title == "One").count(), 1);
        assert_eq!(songs.iter().filter(|song| song.title == "Tuning").count(), 2);
    }

    #[test]
    fn albums_of_the_archive_say_who_made_them_and_whether_they_are_lossless() {
        let albums = free::albums_in(archive(
            &json!({ "response": { "docs": [
            { "identifier": "jamendo-1", "title": "Mira Vale - Night - Day", "format": ["VBR MP3"] },
            { "identifier": "x", "title": "A - B", "creator": "C", "format": ["Flac", "VBR MP3"] },
        ] } }),
            Group::Album,
        ));
        let read: Vec<_> =
            albums.iter().map(|album| (album.artist.as_str(), album.title.as_str(), album.lossless)).collect();
        assert_eq!(read, [("Mira Vale", "Night - Day", false), ("C", "A - B", true)]);
    }

    #[test]
    fn what_was_typed_is_no_command_for_the_archive() {
        assert_eq!(quiet("Don't \"stop\" (OR) night:"), "don't AND stop AND or AND night");
        assert_eq!(
            about("Alice in Wonderland"),
            "(title:alice* OR creator:alice*) AND (title:wonderland* OR creator:wonderland*)"
        );
        assert_eq!(about("Don't of U2"), "(title:don't OR creator:don't) AND (title:u2 OR creator:u2)");
        assert!(!playable(CONCERTS, true).contains("MP3"));
    }

    #[test]
    fn knows_what_the_search_found() {
        let podcast = json!({ "wrapperType": "track", "kind": "podcast", "collectionId": 3, "collectionName": "Show" });
        let Some(Entry::Album(album)) = found(&podcast) else { panic!() };
        assert_eq!((album.id.as_str(), album.group), ("apple:podcast:3", Group::Podcast));
        assert!(found(&json!({ "wrapperType": "track", "kind": "music-video", "trackId": 1 })).is_none());
    }

    #[test]
    fn leaves_out_songs_that_audius_does_not_play() {
        let row = |id: &str, plays: bool| json!({ "id": id, "title": id, "is_streamable": plays, "duration": 5 });
        assert_eq!(audius(&json!({ "data": [row("a", true), row("b", false)] })).len(), 1);
    }
}
