//! Add-ons for music, as made for the Eclipse music app: a web address that answers searches and says where a song plays.
//!
//! The user brings them. Their addresses can hold a key, so they are never shown.

use std::time::Duration;

use anyhow::{Context, Result, bail};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::Value;

use super::song::{Album, Entry, Group, Kind, Quality, Song, Sound};
use crate::debrid::form;
use crate::sources::body;

const LARGEST: usize = 4 * 1024 * 1024;
const TRIES: usize = 3;
// Home previews the first page of each catalogue. A slow row must not delay the rest of the screen.
const MAX_SHELVES: usize = 12;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub(super) struct Catalog {
    pub id: String,
    pub name: String,
    kind: String,
}

fn catalogs(manifest: &Value) -> Vec<Catalog> {
    let rows = manifest["catalogs"].as_array().into_iter().flatten();
    let mut ids = std::collections::HashSet::new();
    rows.filter_map(|row| {
        let id = text(&row["id"])?;
        let name = text(&row["name"])?;
        let kind = text(&row["type"])?;
        if !matches!(kind.as_str(), "track" | "album" | "artist" | "playlist") || !ids.insert(id.clone()) {
            return None;
        }
        Some(Catalog { id, name, kind })
    })
    .take(MAX_SHELVES)
    .collect()
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct AddOn {
    /// As its maker calls it. Adding the same one again replaces it.
    pub id: String,
    pub name: String,
    pub about: String,
    /// The address without "/manifest.json".
    base: String,
    /// What came after the question mark, which every request repeats.
    query: String,
    /// Whether it knows more of a song than the address its search gave.
    streams: bool,
    resolves_isrc: bool,
    /// Existing installations required search and therefore default to false.
    resolver_only: bool,
    pub books: bool,
    podcasts: bool,
    /// Older installations predate the catalog field. Read their manifest again on first use.
    catalogs: Option<Vec<Catalog>>,
    /// Unknown on older installs. A manifest with configuration fields is private by default.
    private_manifest: Option<bool>,
    pub enabled: bool,
}

pub struct Found {
    pub songs: Vec<Song>,
    pub albums: Vec<Album>,
}

fn text(value: &Value) -> Option<String> {
    let text = value.as_str().map(str::to_owned).or_else(|| value.is_number().then(|| value.to_string()))?;
    (!text.trim().is_empty()).then_some(text)
}

fn flagged(value: &Value) -> bool {
    value == true
        || value == 1
        || value.as_str().is_some_and(|s| s.trim().eq_ignore_ascii_case("true") || s.trim() == "1")
}

fn isrc(value: &Value) -> String {
    text(value).unwrap_or_default().trim().replace('-', "").to_ascii_uppercase()
}

/// Keep version words such as "live", "remix" and "cover" in the title.
pub(super) fn label_key(label: &str) -> String {
    let mut key = String::with_capacity(label.len());
    for part in label.split(|c: char| !c.is_alphanumeric()).filter(|v| !v.is_empty()) {
        if !key.is_empty() {
            key.push(' ');
        }
        key.extend(part.chars().flat_map(char::to_lowercase));
    }
    key
}

pub(super) fn same_label(left: &str, right: &str) -> bool {
    let left = label_key(left);
    !left.is_empty() && left == label_key(right)
}

pub(super) fn compatible_duration(left: f64, right: f64) -> bool {
    left <= 0.0 || right <= 0.0 || (left - right).abs() <= 3.0
}

fn duration(row: &Value) -> f64 {
    let seconds =
        |value: &Value| value.as_f64().or_else(|| value.as_str()?.parse().ok()).filter(|n| n.is_finite() && *n > 0.0);
    let length = seconds(&row["durationMs"]).map(|length| length / 1000.0);
    length.or_else(|| seconds(&row["duration"])).unwrap_or(0.0)
}

fn audio_quality(row: &Value) -> (Quality, bool) {
    let number = |name: &str| {
        row[name]
            .as_u64()
            .and_then(|n| u32::try_from(n).ok())
            .or_else(|| row[name].as_str()?.parse().ok())
            .unwrap_or_default()
    };
    let bitrate = number("bitrate");
    let quality = Quality {
        hi_res: flagged(&row["hiRes"]),
        bit_depth: number("bitDepth").min(64),
        sample_rate: number("sampleRate").min(768000),
        kbps: if bitrate > 2000 { bitrate / 1000 } else { bitrate },
    };
    let lossless = quality.hi_res
        || flagged(&row["lossless"])
        || row["quality"].as_str().is_some_and(|q| q.eq_ignore_ascii_case("lossless"))
        || ["format", "fileType", "extension", "codec", "quality"]
            .iter()
            .any(|name| row[*name].as_str().is_some_and(super::free::is_whole));
    (quality, lossless)
}

/// Only the web: an add-on must not name a file of this device.
fn web(value: &Value) -> Option<String> {
    text(value).filter(|url| url.starts_with("https://") || url.starts_with("http://"))
}

fn art(value: &Value) -> Option<String> {
    ["artworkURL", "artworkUrl", "image", "cover"].iter().find_map(|name| web(&value[*name]))
}

fn part(id: &str) -> String {
    percent_encoding::utf8_percent_encode(id, percent_encoding::NON_ALPHANUMERIC).to_string()
}

/// The address of the manifest that `typed` stands for, and what follows its question mark.
fn manifest_address(typed: &str) -> Option<(String, String)> {
    let typed =
        typed.trim().split('#').next().filter(|typed| !typed.is_empty() && !typed.contains(char::is_whitespace))?;
    let address = match typed.split_once("://") {
        Some(("http", _)) => typed.to_owned(),
        // Links that open another app, such as eclipse://host/manifest.json.
        Some((_, rest)) => format!("https://{rest}"),
        None => format!("https://{typed}"),
    };
    let (path, query) = address.split_once('?').unwrap_or((&address, ""));
    let base = path.trim_end_matches('/').trim_end_matches("/manifest.json");
    Some((base.to_owned(), query.to_owned()))
}

async fn ask(client: &Client, url: &str) -> Result<Value> {
    for turn in 1..=TRIES {
        let answer = client.get(url).header("Accept", "application/json").send().await;
        let answer = answer.map_err(|_| anyhow::anyhow!("The add-on can't be reached"))?;
        // It is still getting the song ready, and says so.
        if answer.status().as_u16() == 503 && turn < TRIES {
            let wait = answer.headers().get("Retry-After").and_then(|value| value.to_str().ok()?.trim().parse().ok());
            tokio::time::sleep(Duration::from_secs(wait.unwrap_or(1).clamp(1, 5))).await;
            continue;
        }
        if !answer.status().is_success() {
            bail!("The add-on answered {}", answer.status().as_u16());
        }
        return serde_json::from_slice(&body(answer, LARGEST).await?).context("The add-on's answer can't be read");
    }
    bail!("The add-on isn't ready")
}

/// Reads what is at an address that someone typed.
pub async fn read(client: &Client, typed: &str) -> Result<AddOn> {
    let (base, query) = manifest_address(typed).context("That link isn't an add-on")?;
    let address = format!("{base}/manifest.json{}{query}", if query.is_empty() { "" } else { "?" });
    let manifest = ask(client, &address).await?;
    parse(&manifest, base, query).context("That link isn't an add-on")
}

fn parse(manifest: &Value, base: String, query: String) -> Option<AddOn> {
    let list = |name: &str| manifest[name].as_array().cloned().unwrap_or_default();
    let resources: Vec<String> =
        list("resources").iter().filter_map(|entry| text(entry).or_else(|| text(&entry["name"]))).collect();
    let has = |name: &str| resources.iter().any(|known| known == name);
    let video = ["movie", "series", "tv", "channel"];
    let for_video = manifest.get("idPrefixes").is_some()
        || list("types").iter().any(|kind| kind.as_str().is_some_and(|kind| video.contains(&kind)));
    let resolver_only = !has("search");
    if for_video || (resolver_only && !(has("isrc") && has("stream"))) {
        return None;
    }
    Some(AddOn {
        id: text(&manifest["id"])?,
        name: text(&manifest["name"])?,
        about: text(&manifest["description"]).unwrap_or_default(),
        base,
        query,
        streams: has("stream"),
        resolves_isrc: has("isrc"),
        resolver_only,
        books: manifest["contentType"] == "audiobook",
        podcasts: manifest["contentType"] == "podcast",
        catalogs: Some(catalogs(manifest)),
        private_manifest: Some(configured(manifest)),
        enabled: true,
    })
}

fn configured(value: &Value) -> bool {
    match value {
        Value::Array(values) => values.iter().any(configured),
        Value::Object(object) => object.iter().any(|(key, value)| {
            let key = key.to_ascii_lowercase().replace(['_', '-'], "");
            ["setting", "token", "config", "secret", "auth", "apikey", "password", "credential"]
                .iter()
                .any(|part| key.contains(part) && !matches!(key.as_str(), "author" | "authors"))
                || configured(value)
        }),
        _ => false,
    }
}

impl AddOn {
    /// Only the root manifest on a conventional public HTTPS hostname may be carried between
    /// profiles. Local hosts, IP literals, credentials, tenant paths and configured manifests stay put.
    pub fn is_public(&self) -> bool {
        if self.private_manifest != Some(false) || !self.query.is_empty() {
            return false;
        }
        let Some(host) = self.base.strip_prefix("https://") else { return false };
        if !host.contains('.') || !host.bytes().all(|c| c.is_ascii_alphanumeric() || matches!(c, b'.' | b'-')) {
            return false;
        }
        let Ok(url) = reqwest::Url::parse(&self.base) else { return false };
        let Some(domain) = url.domain() else { return false };
        let local =
            ["localhost", "local", "lan", "home", "internal", "private", "invalid", "test", "example", "arpa", "onion"];
        let suffix = domain.rsplit('.').next().unwrap_or_default();
        !local.contains(&suffix)
            && suffix.len() >= 2
            && domain
                .split('.')
                .all(|label| !label.is_empty() && label.len() <= 63 && !label.starts_with('-') && !label.ends_with('-'))
    }

    pub(super) fn valid_public_address(address: &str) -> bool {
        let Some(base) = address.strip_suffix("/manifest.json") else { return false };
        let candidate = Self { base: base.to_owned(), private_manifest: Some(false), ..Self::default() };
        candidate.is_public()
    }

    pub fn public_address(&self) -> Option<String> {
        self.is_public().then(|| format!("{}/manifest.json", self.base))
    }

    pub(super) fn music(&self) -> bool {
        self.enabled && !self.books && !self.podcasts
    }

    pub(super) async fn catalogs(&self, client: &Client) -> Result<Vec<Catalog>> {
        if let Some(rows) = &self.catalogs {
            return Ok(rows.clone());
        }
        let manifest = ask(client, &self.address("manifest.json", &[])).await?;
        if manifest["id"].as_str() != Some(self.id.as_str()) {
            bail!("That link isn't an add-on");
        }
        Ok(catalogs(&manifest))
    }

    pub(super) async fn shelf(&self, client: &Client, catalog: &Catalog) -> Result<Vec<Entry>> {
        let path = format!("catalog/{}", part(&catalog.id));
        let value = ask(client, &self.address(&path, &[("skip", "0".into())])).await?;
        Ok(self.shelf_entries(catalog, &value["items"]))
    }

    fn shelf_entries(&self, catalog: &Catalog, items: &Value) -> Vec<Entry> {
        let kind = catalog.kind.as_str();
        let group = if kind == "artist" { Group::Artist } else { Group::Album };
        let mut ids = std::collections::HashSet::new();
        items
            .as_array()
            .into_iter()
            .flatten()
            .take(100)
            .filter_map(|row| {
                if row["type"].as_str().is_some_and(|item| item != kind) {
                    return None;
                }
                let entry = if kind == "track" {
                    Entry::Song(self.song(row, None)?)
                } else {
                    Entry::Album(self.album(row, kind, group)?)
                };
                ids.insert(entry.id().to_owned()).then_some(entry)
            })
            .collect()
    }

    fn address(&self, path: &str, asked: &[(&'static str, String)]) -> String {
        let query = [form(asked), self.query.clone()].into_iter().filter(|part| !part.is_empty());
        let query = query.collect::<Vec<_>>().join("&");
        format!("{}/{path}{}{query}", self.base, if query.is_empty() { "" } else { "?" })
    }

    pub async fn search(&self, client: &Client, words: &str) -> Result<Found> {
        if self.resolver_only {
            return Ok(Found { songs: Vec::new(), albums: Vec::new() });
        }
        let answer = ask(client, &self.address("search", &[("q", words.to_owned())])).await?;
        let albums = |name: &str, kind: &str, group| {
            let rows = answer[name].as_array().cloned().unwrap_or_default();
            rows.iter().filter_map(|row| self.album(row, kind, group)).collect::<Vec<_>>()
        };
        let whole = if self.books {
            Group::Book
        } else if self.podcasts {
            Group::Podcast
        } else {
            Group::Album
        };
        let mut found = albums("albums", "album", whole);
        found.extend(albums("artists", "artist", Group::Artist));
        found.extend(albums("playlists", "playlist", Group::Album));
        Ok(Found { songs: self.songs(&answer["tracks"], None), albums: found })
    }

    fn album(&self, row: &Value, kind: &str, group: Group) -> Option<Album> {
        Some(Album {
            id: format!("addon:{}/{kind}/{}", part(&self.id), part(&text(&row["id"])?)),
            group,
            title: text(&row["title"]).or_else(|| text(&row["name"]))?,
            artist: text(&row["artist"]).or_else(|| text(&row["creator"])).unwrap_or_default(),
            art: art(row),
            lossless: row["hiRes"] == true || row["lossless"] == true,
        })
    }

    fn song(&self, row: &Value, album: Option<&Album>) -> Option<Song> {
        if flagged(&row["encrypted"]) {
            return None;
        }
        let id = text(&row["id"])?;
        let sound = if self.streams {
            Sound::AddOn { addon: self.id.clone(), song: id.clone() }
        } else {
            Sound::Link(web(&row["streamURL"])?)
        };
        let (quality, lossless) = audio_quality(row);
        let isrc = isrc(&row["isrc"]);
        Some(Song {
            id: format!("addon:{}/{id}", self.id),
            kind: if self.books || self.podcasts { Kind::Spoken } else { Kind::Song },
            title: text(&row["title"])?,
            artist: text(&row["artist"]).or_else(|| album.map(|album| album.artist.clone())).unwrap_or_default(),
            album: album.map(|album| album.title.clone()).or_else(|| text(&row["album"])).unwrap_or_default(),
            art: art(row).or_else(|| album.and_then(|album| album.art.clone())),
            seconds: duration(row),
            isrc: if isrc.len() == 12 && isrc.bytes().all(|c| c.is_ascii_alphanumeric()) {
                isrc
            } else {
                String::new()
            },
            quality,
            sound,
            lossless,
            shared: false,
        })
    }

    fn songs(&self, rows: &Value, album: Option<&Album>) -> Vec<Song> {
        rows.as_array().into_iter().flatten().filter_map(|row| self.song(row, album)).collect()
    }

    pub(super) fn can_resolve(&self, wanted: &Song) -> bool {
        self.music()
            && self.streams
            && self.resolves_isrc
            && wanted.kind == Kind::Song
            && wanted.isrc.len() == 12
            && wanted.isrc.bytes().all(|c| c.is_ascii_alphanumeric())
    }

    /// Some providers can match a recording even when a text search does not list it.
    /// An id alone makes no claim about the audio quality available from this provider.
    pub(super) async fn by_isrc(&self, client: &Client, wanted: &Song) -> Option<Song> {
        if !self.can_resolve(wanted) {
            return None;
        }
        let url = self.address("resolve-isrc", &[("isrc", wanted.isrc.clone())]);
        let answer = ask(client, &url).await.ok()?;
        self.resolved(wanted, &answer)
    }

    fn resolved(&self, wanted: &Song, answer: &Value) -> Option<Song> {
        if flagged(&answer["encrypted"]) || !compatible_duration(wanted.seconds, duration(answer)) {
            return None;
        }
        let song = text(&answer["trackId"]).or_else(|| text(&answer["id"]))?;
        // A resolver may return just an id. Check every identity field that it does supply
        // before filling in missing labels, and take quality only from this provider.
        if !answer["isrc"].is_null() && isrc(&answer["isrc"]) != wanted.isrc {
            return None;
        }
        for (field, label) in [("title", &wanted.title), ("artist", &wanted.artist)] {
            if !answer[field].is_null() && !same_label(label, &text(&answer[field])?) {
                return None;
            }
        }
        let (quality, lossless) = audio_quality(answer);
        Some(Song {
            id: format!("addon:{}/{song}", self.id),
            sound: Sound::AddOn { addon: self.id.clone(), song },
            quality,
            lossless,
            shared: false,
            ..wanted.clone()
        })
    }

    /// The songs of an album, an artist or a playlist of this add-on.
    pub async fn songs_of(&self, client: &Client, album: &Album) -> Result<Vec<Song>> {
        Ok(self.contents(client, album).await?.0)
    }

    /// An artist's albums come in the same response as the top tracks.
    pub(super) async fn contents(&self, client: &Client, album: &Album) -> Result<(Vec<Song>, Vec<Entry>)> {
        let mut parts = album.id.split('/').skip(1);
        let (Some(kind), Some(id)) = (parts.next(), parts.next()) else { bail!("This list is gone") };
        let answer = ask(client, &self.address(&format!("{kind}/{id}"), &[])).await?;
        let songs = self.songs(&answer[if kind == "artist" { "topTracks" } else { "tracks" }], Some(album));
        let albums = answer["albums"]
            .as_array()
            .into_iter()
            .flatten()
            .filter_map(|row| self.album(row, "album", Group::Album).map(Entry::Album))
            .collect();
        Ok((songs, albums))
    }

    /// Where a song plays now.
    pub async fn link(&self, client: &Client, song: &str) -> Result<String> {
        let answer = ask(client, &self.address(&format!("stream/{}", part(song)), &[])).await?;
        if flagged(&answer["encrypted"]) {
            bail!("This song is locked");
        }
        web(&answer["url"]).context("The add-on doesn't have this song")
    }
}

/// The add-on that knows an album.
pub fn owner<'a>(addons: &'a [AddOn], album: &str) -> Option<&'a AddOn> {
    let name = album.strip_prefix("addon:")?.split('/').next()?;
    addons.iter().find(|addon| addon.enabled && part(&addon.id) == name)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn finds_the_manifest_behind_what_was_typed() {
        let at = |typed: &str| manifest_address(typed).unwrap();
        assert_eq!(at("host.com/music/manifest.json?key=1"), ("https://host.com/music".into(), "key=1".into()));
        assert_eq!(at("eclipse://host.com/manifest.json"), ("https://host.com".into(), String::new()));
        assert_eq!(at("http://192.168.1.2:80/"), ("http://192.168.1.2:80".into(), String::new()));
        assert!(manifest_address("two words").is_none());
    }

    #[test]
    fn an_add_on_for_films_is_not_one_for_music() {
        let read = |manifest: Value| parse(&manifest, "https://h".into(), "key=1".into());
        assert!(read(json!({ "id": "a", "name": "A", "resources": ["search"], "types": ["movie"] })).is_none());
        let addon = read(json!({ "id": "a b", "name": "A", "resources": ["search", { "name": "stream" }] })).unwrap();
        assert_eq!(addon.address("search", &[("q", "x y".into())]), "https://h/search?q=x+y&key=1");
        let album = addon.album(&json!({ "id": "1/2", "name": "N" }), "album", Group::Album).unwrap();
        assert_eq!(album.id, "addon:a%20b/album/1%2F2");
        assert!(owner(&[addon], &album.id).is_some());
    }

    #[test]
    fn only_a_public_root_without_configuration_can_be_shared() {
        let data = json!({"id":"a","name":"A","resources":["search"],"author":"Artist"});
        let read = |manifest: &Value| parse(manifest, "https://music.example.org".into(), String::new()).unwrap();
        let public = read(&data);
        assert!(AddOn::valid_public_address(&public.public_address().unwrap()));
        assert!(!AddOn { query: "x=1".into(), ..public.clone() }.is_public());
        assert!(!AddOn { private_manifest: None, ..public.clone() }.is_public());
        for hidden in ["settings", "api_key", "accessToken", "config", "auth", "password"] {
            let mut private = data.clone();
            private["nested"] = json!([{ (hidden): "x" }]);
            assert!(read(&private).public_address().is_none());
        }
        for base in [
            "http://music.example.org",
            "https://u@music.example.org",
            "https://music.example.org:443",
            "https://127.0.0.1",
            "https://[::1]",
            "https://10.0.1.2",
            "https://host.local",
            "https://intranet",
            "https://music.example.org/settings",
            "https://music.example.org/?q",
            "https://music.example.org#f",
        ] {
            assert!(!AddOn::valid_public_address(&format!("{base}/manifest.json")));
        }
    }

    #[test]
    fn exact_resolution_checks_supplied_identity_and_uses_its_own_quality() {
        let manifest = json!({"id":"a", "name":"Demo", "resources":["isrc","stream"]});
        let addon = parse(&manifest, "https://example.test".into(), String::new()).unwrap();
        assert!(addon.resolver_only);
        let wanted = Song {
            title: "Violet".into(),
            artist: "Violet Bay".into(),
            seconds: 185.0,
            isrc: "XXABC0000001".into(),
            lossless: true,
            quality: Quality { hi_res: true, ..Quality::default() },
            ..Song::default()
        };
        for answer in [
            json!({"trackId":"q", "encrypted":true}),
            json!({"trackId":"q", "encrypted":"true"}),
            json!({"id":"q", "isrc":"XXABC0000002"}),
            json!({"id":"q", "isrc":"broken"}),
            json!({"id":"q", "artist":"Another artist"}),
            json!({"id":"q", "title":"Violet (remix)"}),
            json!({"id":"q", "title":"Violet (cover)"}),
            json!({"id":"q", "isrc":"XXABC0000001", "durationMs":188001}),
            json!({"id":"q", "duration":"181.9"}),
        ] {
            assert!(addon.resolved(&wanted, &answer).is_none(), "{answer}");
        }
        let bare = addon.resolved(&wanted, &json!({"id":"q"})).unwrap();
        assert_eq!(bare.fidelity(), (false, Quality::default()));
        let copy = addon.resolved(&wanted, &json!({
            "trackId":"q", "isrc":"xx-abc-00-00001", "title":"VIOLET", "artist":"Violet Bay", "durationMs":188000,
            "format":"flac", "bitDepth":"24", "sampleRate":96000, "bitrate":1400000
        })).unwrap();
        assert_eq!(copy.fidelity(), (true, Quality { hi_res: false, bit_depth: 24, sample_rate: 96000, kbps: 1400 }));
        assert_eq!(copy.sound, bare.sound);
    }

    #[tokio::test]
    async fn home_catalog_resolves_a_track_without_requesting_its_audio() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        use tokio::net::TcpListener;
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let example = tokio::spawn(async move {
            let manifest = json!({"id":"a","name":"Demo","resources":["search","catalog","stream","isrc"],
                "catalogs":[{"id":"top","name":"Top","type":"track"},{"id":"top","name":"Duplicate","type":"track"}]});
            let track = json!({"id":"t/1","title":"Violet","artist":"Violet Bay","durationMs":185000,
                "isrc":"xx-abc-00-00001","bitDepth":24,"sampleRate":96000,"hiRes":true});
            for (path, body) in [
                ("/manifest.json", manifest),
                (
                    "/catalog/top?skip=0",
                    json!({"items":[track.clone(),track,{"id":"t/2","title":"Locked","encrypted":true}]}),
                ),
                ("/resolve-isrc?isrc=XXABC0000001", json!({"trackId":"t/1"})),
                ("/artist/a", json!({"topTracks":[{"id":"s","title":"A"}],"albums":[{"id":"b","title":"B"}]})),
                ("/stream/t%2F1", json!({"url":"https://example.test/never-requested"})),
            ] {
                let (mut socket, _) = listener.accept().await.unwrap();
                let mut request = Vec::new();
                while !request.ends_with(b"\r\n\r\n") {
                    assert!(request.len() < 8192);
                    request.push(socket.read_u8().await.unwrap());
                }
                let request = String::from_utf8(request).unwrap();
                assert!(request.starts_with(&format!("GET {path} HTTP/1.1")));
                assert!(!request.to_ascii_lowercase().contains("authorization:"));
                let body = body.to_string();
                let answer =
                    format!("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: {}\r\n\r\n{body}", body.len());
                socket.write_all(answer.as_bytes()).await.unwrap();
            }
        });
        let client = Client::builder().no_proxy().timeout(Duration::from_secs(3)).build().unwrap();
        let addon = read(&client, &format!("http://{addr}")).await.unwrap();
        let shelves = addon.catalogs(&client).await.unwrap();
        assert_eq!(shelves.len(), 1);
        let entries = addon.shelf(&client, &shelves[0]).await.unwrap();
        let [Entry::Song(song)] = &entries[..] else { panic!() };
        assert_eq!(song.seconds, 185.0);
        assert!(song.lossless && song.quality.hi_res);
        assert_eq!(song.quality.bit_depth, 24);
        assert_eq!(song.quality.sample_rate, 96000);
        assert_eq!(song.isrc, "XXABC0000001");
        let exact = addon.by_isrc(&client, song).await.unwrap();
        assert_eq!(exact.sound, song.sound);
        assert!(!exact.lossless);
        let artist = addon.album(&json!({"id":"a","name":"A"}), "artist", Group::Artist).unwrap();
        let (songs, albums) = addon.contents(&client, &artist).await.unwrap();
        assert_eq!(songs.len(), 1);
        assert_eq!(albums[0].id(), "addon:a/album/b");
        let Sound::AddOn { song, .. } = &song.sound else { panic!() };
        assert_eq!(addon.link(&client, song).await.unwrap(), "https://example.test/never-requested");
        example.await.unwrap();
    }
}
