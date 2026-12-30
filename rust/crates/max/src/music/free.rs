//! Places where makers share their music and readings with everyone, without an account and without adverts:
//! Openverse, Open.audio and Wolne Lektury. The Internet Archive and Audius are in `catalogue`.

use anyhow::{Context, Result};
use reqwest::Client;
use serde_json::Value;
use tokio::sync::OnceCell;

use super::catalogue::{address, ask, rows, text};
use super::song::{Album, Entry, Group, Kind, Song, Sound};
use crate::debrid::form;

/// What a file is called that holds the sound as it was recorded.
const WHOLE: [&str; 2] = ["flac", "wav"];
/// Commons holds many single words read aloud, which are shorter than any song.
const SHORTEST_SONG: f64 = 45.0;
pub const WOLNE: &str = "wolne:";

pub fn is_whole(kind: &str) -> bool {
    WHOLE.iter().any(|whole| kind.eq_ignore_ascii_case(whole))
}

/// Names on Commons are written for a web page.
fn plain(name: &str) -> String {
    name.replace("&quot;", "\"").replace("&#39;", "'").replace("&#039;", "'").replace("&amp;", "&")
}

fn web(value: &Value) -> Option<String> {
    text(value).filter(|url| url.starts_with("https://"))
}

fn openverse(answer: &Value) -> Vec<Song> {
    let read = |row: &Value| {
        let (source, kind) = (text(&row["source"])?, text(&row["filetype"]).unwrap_or_default());
        let seconds = row["duration"].as_f64().unwrap_or(0.0) / 1000.0;
        let is_music = match row["category"].as_str() {
            Some(category) => category == "music",
            None => source == "wikimedia_audio" && seconds >= SHORTEST_SONG,
        };
        // Freesound, the third source, has noises. Nothing here plays notes without instruments.
        let known = ["jamendo", "wikimedia_audio"].contains(&source.as_str());
        if !is_music || !known || ["mid", "midi"].contains(&kind.to_ascii_lowercase().as_str()) {
            return None;
        }
        Some(Song {
            id: format!("openverse:{}", text(&row["id"])?),
            title: plain(&text(&row["title"])?),
            artist: plain(&text(&row["creator"]).unwrap_or_default()),
            art: web(&row["thumbnail"]),
            seconds,
            sound: Sound::Link(web(&row["url"])?),
            lossless: is_whole(&kind),
            shared: true,
            ..Song::default()
        })
    };
    rows(&answer["results"]).filter_map(read).collect()
}

/// What is openly licensed on Jamendo and Wikimedia Commons. It answers an address only a few times a minute, so it is
/// asked for what somebody looks for or plays, and never for a whole list.
pub async fn openverse_songs(client: &Client, words: &str) -> Result<Vec<Song>> {
    let query = form(&[("q", words.to_owned())]);
    Ok(openverse(&ask(client, "api.openverse.org", &format!("v1/audio/?{query}")).await?))
}

fn open_audio(answer: &Value) -> Vec<Song> {
    let read = |row: &Value| {
        // Without a licence nobody has said that it may be shared.
        text(&row["license"])?;
        if row["content_category"] == "podcast" {
            return None;
        }
        let file = rows(&row["uploads"]).next()?;
        let credit = |part: &Value| {
            let field = |name: &str| part[name].as_str().unwrap_or_default().to_owned();
            field("credit") + &field("joinphrase")
        };
        let path = text(&row["listen_url"])?;
        Some(Song {
            id: format!("openaudio:{}", text(&row["id"])?),
            title: text(&row["title"])?,
            artist: rows(&row["artist_credit"]).map(credit).collect::<String>().trim().to_owned(),
            art: web(&row["cover"]["urls"]["original"]),
            seconds: file["duration"].as_f64().unwrap_or(0.0),
            sound: Sound::Link(address("open.audio", path.strip_prefix('/')?)),
            lossless: file["extension"].as_str().is_some_and(is_whole),
            shared: true,
            ..Song::default()
        })
    };
    rows(&answer["results"]).filter_map(read).collect()
}

/// Music that its makers share under an open licence.
pub async fn open_audio_songs(client: &Client, words: &str) -> Result<Vec<Song>> {
    let query = form(&[("q", words.to_owned()), ("playable", "true".to_owned()), ("page_size", "50".to_owned())]);
    Ok(open_audio(&ask(client, "open.audio", &format!("api/v2/tracks/?{query}")).await?))
}

fn wolne_list(answer: &Value) -> Vec<Album> {
    let read = |row: &Value| {
        Some(Album {
            id: format!("{WOLNE}{}", text(&row["slug"])?),
            group: Group::Book,
            title: text(&row["title"])?,
            artist: text(&row["author"]).unwrap_or_default(),
            art: web(&row["simple_thumb"]),
            lossless: false,
        })
    };
    rows(answer).filter_map(read).collect()
}

/// Classics read by actors, in Polish. The site sends its whole list or nothing, so it is asked once.
pub async fn wolne_books(client: &Client) -> Result<&'static [Album]> {
    static ALL: OnceCell<Vec<Album>> = OnceCell::const_new();
    let books =
        ALL.get_or_try_init(async || anyhow::Ok(wolne_list(&ask(client, "wolnelektury.pl", "api/audiobooks/").await?)));
    Ok(books.await?)
}

fn wolne_parts(answer: &Value, book: &Album) -> Vec<Song> {
    let parts = rows(&answer["media"]).filter(|part| part["type"] == "mp3").enumerate();
    let read = |(at, part): (usize, &Value)| {
        let name = text(&part["name"])?;
        // "01. Jules Verne, The Island, The storm": the book itself stands above the list.
        let title = name.split_once(&format!("{}, ", book.title)).map_or(name.as_str(), |(_, title)| title);
        Some(Song {
            id: format!("{}/{}", book.id, at + 1),
            kind: Kind::Spoken,
            title: title.trim().to_owned(),
            artist: text(&part["artist"]).unwrap_or_else(|| book.artist.clone()),
            album: book.title.clone(),
            art: book.art.clone(),
            sound: Sound::Link(web(&part["url"])?),
            shared: true,
            ..Song::default()
        })
    };
    parts.filter_map(read).collect()
}

pub async fn wolne_chapters(client: &Client, book: &Album) -> Result<Vec<Song>> {
    let slug = book.id.strip_prefix(WOLNE).context("Nobody knows this list any more")?;
    let slug = percent_encoding::utf8_percent_encode(slug, percent_encoding::NON_ALPHANUMERIC).to_string();
    let answer = ask(client, "wolnelektury.pl", &format!("api/books/{}/", slug.replace("%2D", "-"))).await?;
    Ok(wolne_parts(&answer, book))
}

/// The songs among some entries.
pub fn songs_in(entries: Vec<Entry>) -> Vec<Song> {
    entries.into_iter().filter_map(|entry| if let Entry::Song(song) = entry { Some(song) } else { None }).collect()
}

pub fn albums_in(entries: Vec<Entry>) -> Vec<Album> {
    entries.into_iter().filter_map(|entry| if let Entry::Album(album) = entry { Some(album) } else { None }).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn openverse_gives_music_and_no_noises() {
        let songs = openverse(&json!({ "results": [
            { "id": "1", "title": "Balade &amp; nocturne", "creator": "Daniel H", "source": "jamendo",
              "category": "music", "filetype": "mp32", "duration": 240000, "url": "https://a.test/?id=1" },
            { "id": "2", "title": "Prelude", "creator": "F. Chopin", "source": "wikimedia_audio", "category": null,
              "filetype": "flac", "duration": 252471, "url": "https://a.test/2.flac" },
            { "id": "3", "title": "En-uk-night", "source": "wikimedia_audio", "category": null, "filetype": "ogg",
              "duration": 1200, "url": "https://a.test/3.ogg" },
            { "id": "4", "title": "Rain", "source": "freesound", "category": "sound_effect", "filetype": "mp3",
              "duration": 90000, "url": "https://a.test/4.mp3" },
        ] }));
        let read: Vec<_> = songs.iter().map(|song| (song.title.as_str(), song.lossless, song.shared)).collect();
        assert_eq!(read, [("Balade & nocturne", false, true), ("Prelude", true, true)]);
    }

    #[test]
    fn open_audio_gives_only_what_has_a_licence() {
        let songs = open_audio(&json!({ "results": [
            { "id": 7, "title": "Night", "license": "cc-by-4.0", "content_category": "music",
              "listen_url": "/api/v2/listen/x/", "uploads": [{ "duration": 375, "extension": "flac" }],
              "artist_credit": [{ "credit": "Mira", "joinphrase": " & " }, { "credit": "Juno", "joinphrase": "" }] },
            { "id": 8, "title": "No licence", "license": null, "listen_url": "/x", "uploads": [{ "duration": 1 }] },
            { "id": 9, "title": "Talk", "license": "cc-by-4.0", "content_category": "podcast", "listen_url": "/x",
              "uploads": [{ "duration": 1 }] },
        ] }));
        assert_eq!(songs.len(), 1);
        assert_eq!((songs[0].artist.as_str(), songs[0].seconds, songs[0].lossless), ("Mira & Juno", 375.0, true));
        assert_eq!(songs[0].sound, Sound::Link(address("open.audio", "api/v2/listen/x/")));
    }

    #[test]
    fn polish_books_have_their_chapters() {
        let list = json!([{ "slug": "wyspa", "title": "Wyspa", "author": "J. Verne", "simple_thumb": "https://w/t" }]);
        let book = &wolne_list(&list)[0];
        assert_eq!((book.id.as_str(), book.artist.as_str()), ("wolne:wyspa", "J. Verne"));
        let parts = wolne_parts(
            &json!({ "media": [
                { "type": "daisy", "name": "x", "url": "https://w/x.zip" },
                { "type": "mp3", "name": "01. J. Verne, Wyspa, Burza", "artist": "A. Reader", "url": "https://w/1.mp3" },
            ] }),
            book,
        );
        assert_eq!((parts.len(), parts[0].title.as_str(), parts[0].artist.as_str()), (1, "Burza", "A. Reader"));
        assert_eq!(parts[0].kind, Kind::Spoken);
    }
}
