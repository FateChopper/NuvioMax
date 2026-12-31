//! Discovery reads only Internet Archive metadata. A verified recording keeps its canonical address
//! in playlists. A TorBox handoff additionally needs the matching file on a current Archive mirror.

use std::collections::{BTreeMap, HashMap, HashSet, VecDeque};
use std::sync::{Arc, LazyLock, Mutex};
use std::time::{Duration, Instant};

use anyhow::{Context, Result, ensure};
use futures_util::future::join_all;
use percent_encoding::{AsciiSet, NON_ALPHANUMERIC, utf8_percent_encode};
use reqwest::Client;
use serde_json::Value;
use tokio::sync::{OnceCell, Semaphore};

use super::catalogue::{address, rows, text};
use super::song::{Album, Group, Kind, Quality, Song, Sound};
use super::web_cache::valid_source;
use crate::debrid::{form, number};
use crate::sources::fetch;

pub const PREFIX: &str = "discover:";
const DOWNLOADS: &str = "https://archive.org/download/";
const COLLECTIONS: [&str; 4] = ["netlabels", "musopen", "freemusicarchive", "jamendo-albums"];
const ITEMS: [&str; 2] = ["MusopenCollectionAsFlac", "OpenGoldbergVariations"];
const LOSSLESS: [&str; 4] = ["Flac", "24bit Flac", "WAVE", "Apple Lossless Audio"];
const FIELDS: &str = "identifier,mediatype,collection,licenseurl,title,creator,runtime,format,access-restricted-item";
const MAX_BYTES: usize = 2 * 1024 * 1024;
static REQUESTS: Semaphore = Semaphore::const_new(3);

/// Simultaneous album and song searches share the index request. Opening a release or
/// checking permissions for its first track reuses the same short-lived metadata.
type Slot<T> = Arc<OnceCell<(Instant, Arc<T>)>>;
struct Answers<T>(Mutex<VecDeque<(String, Slot<T>)>>);

impl<T> Answers<T> {
    async fn get(&self, key: String, load: impl Future<Output = Result<T>>) -> Result<Arc<T>> {
        let slot = {
            let mut entries = self.0.lock().unwrap_or_else(|e| e.into_inner());
            entries.retain(|(_, slot)| slot.get().is_none_or(|(time, _)| time.elapsed() < Duration::from_secs(300)));
            let index = entries.iter().position(|(name, _)| *name == key);
            let (_, slot) = index.and_then(|i| entries.remove(i)).unwrap_or_default();
            entries.push_front((key, Arc::clone(&slot)));
            entries.truncate(8);
            slot
        };
        let (_, value) = slot.get_or_try_init(|| async { load.await.map(|v| (Instant::now(), Arc::new(v))) }).await?;
        Ok(Arc::clone(value))
    }
}

struct Session {
    pages: Answers<Vec<Album>>,
    releases: Answers<Release>,
}

impl Default for Session {
    fn default() -> Self {
        Self { pages: Answers(Mutex::default()), releases: Answers(Mutex::default()) }
    }
}

static SESSION: LazyLock<Mutex<Arc<Session>>> = LazyLock::new(Mutex::default);

fn session() -> Arc<Session> {
    Arc::clone(&SESSION.lock().unwrap_or_else(|e| e.into_inner()))
}

pub fn forget() {
    *SESSION.lock().unwrap_or_else(|e| e.into_inner()) = Arc::default();
}

async fn metadata<T: Send + 'static>(
    client: &Client,
    path: &str,
    parse: impl FnOnce(&Value) -> Result<T> + Send + 'static,
) -> Result<T> {
    let response = tokio::time::timeout(Duration::from_secs(7), async {
        let _permit = REQUESTS.acquire().await?;
        fetch(client, &address("archive.org", path), MAX_BYTES).await
    })
    .await??;
    tokio::task::spawn_blocking(move || parse(&serde_json::from_slice(&response)?)).await?
}

fn terms(query: &str) -> Vec<String> {
    let input = query.chars().take(180).collect::<String>().to_lowercase();
    input.split(|c: char| !c.is_alphanumeric()).filter(|s| !s.is_empty()).take(10).map(str::to_owned).collect()
}

fn query_for(words: &[String], only: bool) -> String {
    let collections = COLLECTIONS.iter().map(|name| format!("collection:{name}"));
    let items = ITEMS.iter().map(|id| format!("identifier:{id}"));
    let sources = collections.chain(items).collect::<Vec<_>>().join(" OR ");
    let mut formats = LOSSLESS.to_vec();
    if !only {
        formats.extend(["MP3", "VBR MP3", "Ogg Vorbis"]);
    }
    let formats = formats.iter().map(|format| format!("format:\"{format}\"")).collect::<Vec<_>>().join(" OR ");
    let mut query = format!(
        "mediatype:audio AND ({sources}) AND licenseurl:*publicdomain* AND NOT access-restricted-item:true AND ({formats})"
    );
    for word in words {
        query.push_str(&format!(
            " AND (title:\"{word}\" OR creator:\"{word}\" OR subject:\"{word}\" OR description:\"{word}\")"
        ));
    }
    form(&[
        ("q", query),
        ("fl[]", FIELDS.to_owned()),
        ("sort[]", if words.is_empty() { "week desc" } else { "downloads desc" }.to_owned()),
        ("rows", "36".to_owned()),
        ("output", "json".to_owned()),
    ])
}

fn identifier(id: &str) -> bool {
    id.len() <= 100
        && id.as_bytes().first().is_some_and(u8::is_ascii_alphanumeric)
        && id.bytes().all(|c| c.is_ascii_alphanumeric() || b"._-".contains(&c))
}

fn one(value: &Value) -> &Value {
    match value.as_array() {
        Some(entries) if entries.len() == 1 => &entries[0],
        Some(_) => &Value::Null,
        None => value,
    }
}

fn contains(value: &Value, options: &[&str]) -> bool {
    let matches = |v: &Value| v.as_str().is_some_and(|s| options.contains(&s));
    matches(value) || rows(value).any(matches)
}

fn allowed_license(item: &Value) -> bool {
    let Some(url) = one(&item["licenseurl"]).as_str() else { return false };
    let url = url.trim().to_ascii_lowercase();
    let Some(path) = url.strip_prefix("https://").or_else(|| url.strip_prefix("http://")) else { return false };
    matches!(
        path.trim_end_matches('/'),
        "creativecommons.org/publicdomain/zero/1.0" | "creativecommons.org/publicdomain/mark/1.0"
    )
}

fn accessible(item: &Value) -> bool {
    const DENIED: [&str; 6] = ["access-restricted-item", "is_dark", "restricted", "private", "nodownload", "noindex"];
    let flag = |v: &Value| {
        let v = one(v);
        v.as_str().map(|s| s.trim().to_ascii_lowercase()).unwrap_or_else(|| v.to_string())
    };
    DENIED.iter().all(|&key| item.get(key).is_none_or(|v| matches!(flag(v).as_str(), "false" | "0" | "no")))
        && item.get("is_downloadable").is_none_or(|v| matches!(flag(v).as_str(), "true" | "1" | "yes"))
        && (item.get("licenseurl").is_none() || allowed_license(item))
}

fn album(item: &Value) -> Option<Album> {
    let id = item["identifier"].as_str().filter(|s| identifier(s))?;
    let curated = ITEMS.contains(&id) || contains(&item["collection"], &COLLECTIONS);
    if !curated || item["mediatype"] != "audio" || !allowed_license(item) || !accessible(item) {
        return None;
    }
    let field = |key: &str| text(&item[key]).or_else(|| rows(&item[key]).find_map(text));
    Some(Album {
        id: format!("{PREFIX}{id}"),
        title: field("title")?,
        artist: field("creator").unwrap_or_default(),
        art: Some(format!("https://archive.org/services/img/{id}")),
        lossless: contains(&item["format"], &LOSSLESS),
        ..Album::default()
    })
}

async fn search(client: &Client, session: &Session, terms: &[String], only: bool) -> Result<Arc<Vec<Album>>> {
    let path = format!("advancedsearch.php?{}", query_for(terms, only));
    session
        .pages
        .get(
            path.clone(),
            metadata(client, &path, move |body| {
                let docs = body["response"]["docs"].as_array().context("The server's answer can't be read")?;
                let mut seen = HashSet::new();
                Ok(docs
                    .iter()
                    .filter_map(album)
                    .filter(|a| (!only || a.lossless) && seen.insert(a.id.clone()))
                    .take(36)
                    .collect())
            }),
        )
        .await
}

pub async fn albums(client: &Client, query: &str, lossless_only: bool) -> Result<Vec<Album>> {
    Ok(search(client, &session(), &terms(query), lossless_only).await?.as_ref().clone())
}

#[derive(Default)]
struct Release {
    mirror: Option<String>,
    tracks: Vec<Recording>,
}

struct Recording {
    best: Song,
    compact: Option<Song>,
}

impl Recording {
    fn select(&self, prefer_lossless: bool) -> &Song {
        if prefer_lossless { &self.best } else { self.compact.as_ref().unwrap_or(&self.best) }
    }
}

fn playable(file: &Value) -> bool {
    let Some(name) = file["name"].as_str() else { return false };
    if name.len() > 900
        || name.contains(['?', '#', '%', '\\'])
        || name.chars().any(char::is_control)
        || name.split('/').any(|p| p.trim().is_empty() || matches!(p, "." | ".."))
        || number(&file["size"]) == Some(0)
        || !accessible(file)
    {
        return false;
    }
    let Some((_, ext)) = name.rsplit_once('.') else { return false };
    matches!(
        (file["format"].as_str().unwrap_or_default(), ext.to_ascii_lowercase().as_str()),
        ("Flac" | "24bit Flac", "flac")
            | ("Apple Lossless Audio", "m4a")
            | ("WAVE", "wav")
            | ("Ogg Vorbis", "ogg" | "oga")
            | ("MP3" | "VBR MP3" | "128Kbps MP3" | "64Kbps MP3", "mp3")
    )
}

fn track(album: &Album, name: &str, source: &Value, file: &Value) -> Option<Song> {
    const ESCAPE: &AsciiSet = &NON_ALPHANUMERIC.remove(b'/').remove(b'.').remove(b'-').remove(b'_').remove(b'~');
    let path = utf8_percent_encode(file["name"].as_str()?, ESCAPE);
    let value = |key: &str| text(&source[key]).or_else(|| text(&file[key]));
    let filename = name.rsplit('/').next()?;
    let title =
        value("title").unwrap_or_else(|| filename.rsplit_once('.').map_or(filename, |(stem, _)| stem).to_owned());
    let artist = value("artist").or_else(|| value("creator")).unwrap_or_else(|| album.artist.clone());
    let length = value("length").unwrap_or_default();
    let seconds = length.split(':').try_fold(0.0, |sum, s| Some(sum * 60.0 + s.parse::<f64>().ok()?));
    let tag = |key: &str, limit| number(&file[key]).filter(|n| *n <= limit).unwrap_or_default() as u32;
    let bit_depth = if file["format"] == "24bit Flac" { 24 } else { tag("bits_per_sample", 64) };
    let sample_rate = tag("sample_rate", 1_536_000);
    let id = format!("{}/{path}", album.id);
    Some(Song {
        sound: Sound::Link(format!("{DOWNLOADS}{}", id.strip_prefix(PREFIX)?)),
        id,
        title,
        artist,
        album: album.title.clone(),
        art: album.art.clone(),
        seconds: seconds.filter(|s| s.is_finite() && *s >= 0.0).unwrap_or_default(),
        lossless: contains(&file["format"], &LOSSLESS),
        shared: true,
        quality: Quality {
            hi_res: bit_depth > 16 || sample_rate > 48_000,
            bit_depth,
            sample_rate,
            kbps: tag("bitrate", 65_535),
        },
        ..Song::default()
    })
}

fn parse_release(id: &str, body: &Value) -> Result<Release> {
    let Some(album) = album(&body["metadata"]) else { return Ok(Release::default()) };
    if !accessible(body) || album.id.strip_prefix(PREFIX) != Some(id) {
        return Ok(Release::default());
    }
    let files = body["files"].as_array().context("The server's answer can't be read")?;
    let by_name: HashMap<_, _> = files.iter().filter_map(|f| Some((f["name"].as_str()?, f))).collect();
    let mut versions = BTreeMap::<&str, Vec<Song>>::new();
    for (&name, file) in &by_name {
        if !playable(file) {
            continue;
        }
        let original = file["original"].as_str().unwrap_or(name);
        let Some(source) = by_name.get(original).filter(|s| accessible(s)) else { continue };
        if let Some(song) = track(&album, original, source, file) {
            versions.entry(original).or_default().push(song);
        }
    }
    let mut ordered = Vec::new();
    let mut numbered = HashSet::new();
    for (name, mut versions) in versions {
        let position = text(&by_name[name]["track"]).and_then(|n| n.split('/').next()?.parse::<u32>().ok());
        if let Some(n) = position {
            numbered.insert(n);
        }
        // The file path is a stable tiebreaker even when mirrors return files in a different order.
        versions.sort_by(|a, b| b.fidelity().cmp(&a.fidelity()).then_with(|| a.id.cmp(&b.id)));
        let mut versions = versions.into_iter();
        let Some(mut best) = versions.next() else { continue };
        let compact = versions.find(|s| !s.lossless && best.lossless);
        if best.seconds == 0.0
            && let Some(small) = compact.as_ref()
        {
            best.seconds = small.seconds;
        }
        ordered.push((position, Recording { best, compact }));
    }
    if numbered.len() == ordered.len() {
        ordered.sort_by_key(|(n, _)| *n);
    }
    let tracks: Vec<_> = ordered.into_iter().map(|(_, track)| track).collect();
    let mirror = ["server", "d1", "d2"].into_iter().find_map(|key| {
        let Sound::Link(canonical) = &tracks.first()?.best.sound else { return None };
        let (_, filename) = canonical.strip_prefix(DOWNLOADS)?.split_once('/')?;
        let base = format!("https://{}{}", body[key].as_str()?, body["dir"].as_str()?);
        valid_source(canonical, Some(&format!("{base}/{filename}"))).then_some(base)
    });
    Ok(Release { mirror, tracks })
}

async fn release(client: &Client, session: &Session, id: &str) -> Result<Arc<Release>> {
    ensure!(identifier(id), "Nobody knows this list any more");
    let path = format!("metadata/{id}");
    let id = id.to_owned();
    session.releases.get(id.clone(), metadata(client, &path, move |body| parse_release(&id, body))).await
}

pub async fn tracks(client: &Client, album: &Album, prefer_lossless: bool) -> Result<Vec<Song>> {
    ensure!(album.group == Group::Album, "Nobody knows this list any more");
    let id = album.id.strip_prefix(PREFIX).context("Nobody knows this list any more")?;
    let release = release(client, &session(), id).await?;
    Ok(release.tracks.iter().map(|r| r.select(prefer_lossless).clone()).collect())
}

fn matches(song: &Song, words: &[String]) -> bool {
    if words.is_empty() {
        return true;
    }
    let label = format!("{} {}", song.title, song.artist).to_lowercase();
    words.iter().all(|word| label.contains(word))
}

pub async fn songs(client: &Client, query: &str, lossless_only: bool) -> Result<Vec<Song>> {
    let owner = session();
    let words = terms(query);
    let albums = search(client, &owner, &words, lossless_only).await?;
    let requests =
        albums.iter().take(3).filter_map(|a| a.id.strip_prefix(PREFIX)).map(|id| release(client, &owner, id));
    let results = join_all(requests).await;
    let mut groups: Vec<_> = results
        .iter()
        .flatten()
        .map(|release| {
            release
                .tracks
                .iter()
                .map(|t| &t.best)
                .filter(|s| (!lossless_only || s.lossless) && matches(s, &words))
                .take(12)
        })
        .collect();
    let mut songs = Vec::new();
    for _ in 0..12 {
        songs.extend(groups.iter_mut().filter_map(Iterator::next).cloned());
    }
    Ok(songs)
}

pub fn can_cache(song: &Song) -> bool {
    let Sound::Link(url) = &song.sound else { return false };
    song.kind == Kind::Song
        && song.shared
        && valid_source(url, None)
        && song.id.strip_prefix(PREFIX).is_some_and(|id| url.strip_prefix(DOWNLOADS) == Some(id))
}

impl Release {
    fn direct(&self, song: &Song, canonical: &str) -> Option<String> {
        let same = |s: &Song| s.id == song.id && s.sound == song.sound;
        if !self.tracks.iter().any(|t| same(&t.best) || t.compact.as_ref().is_some_and(same)) {
            return None;
        }
        let (_, file) = canonical.strip_prefix(DOWNLOADS)?.split_once('/')?;
        let direct = format!("{}/{file}", self.mirror.as_ref()?);
        valid_source(canonical, Some(&direct)).then_some(direct)
    }
}

pub async fn cache_url(client: &Client, song: &Song) -> Option<String> {
    if !can_cache(song) {
        return None;
    }
    let Sound::Link(url) = &song.sound else { return None };
    let (id, _) = url.strip_prefix(DOWNLOADS)?.split_once('/')?;
    release(client, &session(), id).await.ok()?.direct(song, url)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;
    use std::sync::atomic::{AtomicUsize, Ordering};

    fn fixture() -> Value {
        json!({
            "metadata": {
                "identifier":"track-1", "mediatype":"audio", "collection":["netlabels","community"],
                "creator":"Example Artist", "title":"Evening", "format":["24bit Flac", "VBR MP3"],
                "licenseurl":"https://creativecommons.org/publicdomain/zero/1.0/"
            },
            "server":"ia800001.us.archive.org", "dir":"/8/items/track-1",
            "files":[
                {"name":"disc 1/01.flac","track":"1","title":"Evening","format":"24bit Flac"},
                {"name":"disc 1/01.mp3","original":"disc 1/01.flac","format":"VBR MP3","bitrate":"193","length":"3:55"},
                {"name":"02.mp3","title":"Walk","format":"MP3","track":"2","length":"2:21"}
            ]
        })
    }

    #[test]
    fn only_a_listed_recording_on_a_verified_mirror_can_be_cached() {
        let body = fixture();
        let release = parse_release("track-1", &body).unwrap();
        assert_eq!(release.tracks.len(), 2);
        let song = &release.tracks[0].best;
        assert!(can_cache(song));
        assert_eq!(song.seconds, 235.0);
        assert_eq!(song.quality.bit_depth, 24);
        assert_eq!(release.tracks[0].select(false).quality.kbps, 193);
        let canonical = "https://archive.org/download/track-1/disc%201/01.flac";
        assert_eq!(song.sound, Sound::Link(canonical.to_owned()));
        assert_eq!(
            release.direct(song, canonical).unwrap(),
            "https://ia800001.us.archive.org/8/items/track-1/disc%201/01.flac"
        );
        let mut forged = song.clone();
        forged.id = "discover:track-1/unknown.mp3".to_owned();
        assert!(!can_cache(&forged));
        let unknown = "https://archive.org/download/track-1/unknown.mp3";
        forged.sound = Sound::Link(unknown.to_owned());
        assert!(release.direct(&forged, unknown).is_none());
    }

    #[test]
    fn title_and_artist_match_the_recording_even_on_a_self_titled_album() {
        let release = parse_release("track-1", &fixture()).unwrap();
        let words = terms("Example Artist Evening");
        assert!(matches(&release.tracks[0].best, &words));
        assert!(!matches(&release.tracks[1].best, &words));
    }

    #[test]
    fn only_explicit_public_domain_releases_and_open_files_are_allowed() {
        let mut body = fixture();
        for invalid in [
            Value::Null,
            json!("https://example.test/publicdomain/mark/1.0/"),
            json!("https://creativecommons.org/licenses/by/4.0/"),
        ] {
            body["metadata"]["licenseurl"] = invalid;
            assert!(parse_release("track-1", &body).unwrap().tracks.is_empty());
        }
        body["metadata"]["licenseurl"] = json!("http://creativecommons.org/publicdomain/mark/1.0/");
        body["files"][0]["private"] = json!(true);
        let release = parse_release("track-1", &body).unwrap();
        assert_eq!(release.tracks.len(), 1);
        assert_eq!(release.tracks[0].best.title, "Walk");
        body["metadata"]["access-restricted-item"] = json!("true");
        assert!(parse_release("track-1", &body).unwrap().tracks.is_empty());
    }

    #[test]
    fn a_foreign_mirror_or_path_cannot_be_submitted() {
        let mut body = fixture();
        body["server"] = json!("ia888.archive.org.example.test");
        assert!(parse_release("track-1", &body).unwrap().mirror.is_none());
        body["server"] = json!("dn800100.us.archive.org");
        body["dir"] = json!("/8/items/elsewhere");
        assert!(parse_release("track-1", &body).unwrap().mirror.is_none());
        for name in ["../bad.mp3", "bad.html", "bad?.mp3", "/bad.mp3", "bad#1.mp3", "%2e%2e/bad.mp3"] {
            assert!(!playable(&json!({"name":name, "format":"MP3"})));
        }
    }

    #[tokio::test]
    async fn concurrent_shelves_share_one_metadata_request_and_can_retry_errors() {
        let cache = Answers::<usize>(Mutex::default());
        assert!(cache.get("query".into(), async { anyhow::bail!("temporary failure") }).await.is_err());
        let called = AtomicUsize::new(0);
        let read = || {
            cache.get("query".into(), async {
                let count = called.fetch_add(1, Ordering::SeqCst);
                tokio::task::yield_now().await;
                Ok(count)
            })
        };
        let (a, b) = tokio::join!(read(), read());
        assert_eq!(a.unwrap(), b.unwrap());
        assert_eq!(called.load(Ordering::SeqCst), 1);
    }
}
