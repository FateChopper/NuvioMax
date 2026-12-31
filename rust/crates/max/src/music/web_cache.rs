//! TorBox WebDL for a discovery recording. The catalog checks ownership and license before save.
//! Browsing only reads a profile's local state. The original source stays playable during transfers.

use std::collections::{HashMap, HashSet};
use std::fmt::Write;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use aws_lc_rs::digest::{self, SHA1_FOR_LEGACY_USE_ONLY};
use percent_encoding::percent_decode_str;
use reqwest::{Client, Method};
use serde_json::Value;
use tokio::sync::{Mutex as AsyncMutex, Semaphore};
use tokio::time::{sleep, timeout};

use crate::debrid::{Account, Body, Service, number};

const ROOT: &str = "https://archive.org/download/";
const FORMATS: [&str; 6] = ["flac", "mp3", "ogg", "wav", "oga", "m4a"];

/// Reject a different origin, userinfo, traversal and ambiguous escapes without URL normalization.
fn archive_path(address: &str) -> Option<String> {
    if address.len() > 4096 || address.contains(['?', '#', '\\']) || address.bytes().any(|b| b <= b' ') {
        return None;
    }
    let raw = if let Some(path) = address.strip_prefix(ROOT) {
        path
    } else {
        let (host, rest) = address.strip_prefix("https://")?.split_once(".archive.org/")?;
        let server = host.strip_prefix("ia").or_else(|| host.strip_prefix("dn"))?;
        let digits = if let Some((digits, region)) = server.split_once('.') {
            if region.len() != 2 || !region.bytes().all(|b| b.is_ascii_lowercase()) {
                return None;
            }
            digits
        } else {
            server
        };
        let (drive, path) = rest.split_once("/items/")?;
        if digits.is_empty()
            || !(1..=3).contains(&drive.len())
            || !digits.bytes().chain(drive.bytes()).all(|b| b.is_ascii_digit())
        {
            return None;
        }
        path
    };
    let (id, parts) = raw.split_once('/')?;
    if id.len() > 100
        || !id.as_bytes().first()?.is_ascii_alphanumeric()
        || !id.bytes().all(|b| b.is_ascii_alphanumeric() || b"._-".contains(&b))
    {
        return None;
    }
    let mut path = id.to_owned();
    for piece in parts.split('/') {
        let part = percent_decode_str(piece).decode_utf8().ok()?;
        if part.trim().is_empty()
            || matches!(part.as_ref(), "." | "..")
            || part.contains(['/', '\\', '?', '#', '%'])
            || part.chars().any(char::is_control)
        {
            return None;
        }
        path.push('/');
        path.push_str(&part);
    }
    let ext = path.rsplit_once('.')?.1;
    FORMATS.iter().any(|format| ext.eq_ignore_ascii_case(format)).then_some(path)
}

/// A canonical catalog URL and a non-redirecting mirror must identify exactly the same file.
pub(super) fn valid_source(canonical: &str, direct: Option<&str>) -> bool {
    if !canonical.starts_with(ROOT) {
        return false;
    }
    let Some(path) = archive_path(canonical) else { return false };
    direct.is_none_or(|url| !url.starts_with(ROOT) && archive_path(url).as_ref() == Some(&path))
}

/// Match the phone's human-readable WebDL name when TorBox omits original_url on a pending job.
fn label(path: &str) -> String {
    let (stem, format) = path.rsplit('/').next().unwrap_or(path).rsplit_once('.').unwrap_or((path, ""));
    let cleaned: String = stem.chars().filter(|c| c.is_alphanumeric() || " -_".contains(*c)).collect();
    let stem: String = cleaned.trim().chars().take(48).collect();
    let stem = if stem.is_empty() { "Track" } else { &stem };
    let hash = digest::digest(&SHA1_FOR_LEGACY_USE_ONLY, path.as_bytes());
    let mut suffix = String::with_capacity(24);
    for byte in hash.as_ref().iter().take(12) {
        let _ = write!(suffix, "{byte:02x}");
    }
    format!("{stem} - NM{suffix}.{format}")
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub(super) enum State {
    Pending,
    /// Only a cloud file location. Existing cloud playback obtains a short-lived URL when needed.
    Ready(String),
    Unavailable,
}

fn failed(job: &Value) -> bool {
    let state = job["download_state"].as_str().unwrap_or_default().to_ascii_lowercase();
    job["airlocked"] == true
        || state.starts_with("failed")
        || matches!(state.as_str(), "error" | "expired" | "missing" | "reported missing" | "cancelled")
}

fn ready(job: &Value) -> bool {
    job["download_finished"] != false
        && job["download_present"] != false
        && (job["download_finished"] == true
            || job["download_state"]
                .as_str()
                .is_some_and(|s| s.eq_ignore_ascii_case("cached") || s.eq_ignore_ascii_case("completed")))
}

fn inspect(job: &Value, id: u64, path: &str, name: &str) -> State {
    let original = job["original_url"].as_str().filter(|s| !s.is_empty());
    if number(&job["id"]) != Some(id)
        || failed(job)
        || original.is_some_and(|url| archive_path(url).as_deref() != Some(path))
    {
        return State::Unavailable;
    }
    if !ready(job) {
        return State::Pending;
    }
    let Some([file]) = job["files"].as_array().map(Vec::as_slice) else { return State::Unavailable };
    let Some(file_id) = number(&file["id"]) else { return State::Unavailable };
    let filename =
        file["short_name"].as_str().filter(|s| !s.is_empty()).or_else(|| file["name"].as_str()?.rsplit('/').next());
    if file["infected"] == true
        || file["zipped"] == true
        || (filename != path.rsplit('/').next() && filename != Some(name))
    {
        return State::Unavailable;
    }
    State::Ready(format!("TorBox:webdl/{id}/{file_id}"))
}

struct Entry {
    state: State,
    updated: Instant,
    working: bool,
}

impl Entry {
    fn fresh(&self) -> bool {
        let seconds = match self.state {
            State::Pending => 5,
            State::Unavailable => 30,
            State::Ready(_) => 600,
        };
        self.working || self.updated.elapsed() < Duration::from_secs(seconds)
    }
}

#[derive(Default)]
struct Index {
    fresh: Option<Instant>,
    jobs: HashMap<String, u64>,
}

impl Index {
    fn include(&mut self, job: &Value) {
        let Some(id) = number(&job["id"]) else { return };
        if failed(job) {
            return;
        }
        let key = match job["original_url"].as_str().filter(|s| !s.is_empty()) {
            Some(url) => archive_path(url),
            None => job["name"].as_str().filter(|s| s.contains(" - NM")).map(str::to_owned),
        };
        if let Some(key) = key
            && (ready(job) || !self.jobs.contains_key(&key))
        {
            self.jobs.insert(key, id);
        }
    }
}

struct Session {
    retired: AtomicBool,
    entries: Mutex<HashMap<String, Entry>>,
    index: AsyncMutex<Index>,
    requests: Semaphore,
}

/// Dropping an in-flight future (e.g. on navigation) must not leave the track permanently busy.
struct Attempt<'a> {
    session: &'a Session,
    canonical: &'a str,
    state: State,
}

impl Drop for Attempt<'_> {
    fn drop(&mut self) {
        if let Ok(mut entries) = self.session.entries.lock()
            && let Some(entry) = entries.get_mut(self.canonical)
        {
            *entry = Entry { state: self.state.clone(), updated: Instant::now(), working: false };
        }
    }
}

#[derive(Clone)]
pub(super) struct Cache(Arc<Session>);

impl Default for Cache {
    fn default() -> Self {
        Self(Arc::new(Session {
            retired: AtomicBool::new(false),
            entries: Mutex::default(),
            index: AsyncMutex::default(),
            requests: Semaphore::new(2),
        }))
    }
}

impl Cache {
    pub(super) fn clear(&mut self) {
        self.0.retired.store(true, Ordering::Release);
        self.0.requests.close();
        *self = Self::default();
    }

    pub(super) fn current(&self) -> bool {
        !self.0.retired.load(Ordering::Acquire)
    }

    /// Synchronous UI lookup. Only lock the small local table, never an HTTP operation.
    pub(super) fn state(&self, canonical: &str) -> Option<State> {
        if !self.current() {
            return None;
        }
        let entries = self.0.entries.lock().ok()?;
        let entry = entries.get(canonical)?;
        if matches!(entry.state, State::Ready(_)) && !entry.fresh() {
            return None;
        }
        Some(entry.state.clone())
    }

    /// A signed URL or its file can fail after WebDL reported completion. Cool
    /// down that location only, so falling back to the origin won't immediately
    /// re-queue it or report it as playable again.
    pub(super) fn invalidate(&self, location: &str) {
        if let Ok(mut entries) = self.0.entries.lock() {
            for entry in entries.values_mut() {
                if matches!(&entry.state, State::Ready(place) if place == location) {
                    entry.state = State::Unavailable;
                    entry.updated = Instant::now();
                }
            }
        }
    }

    fn begin(&self, canonical: &str) -> Result<(), State> {
        let mut entries = self.0.entries.lock().map_err(|_| State::Unavailable)?;
        if let Some(entry) = entries.get(canonical)
            && entry.fresh()
        {
            return Err(entry.state.clone());
        }
        if entries.len() >= 128 && !entries.contains_key(canonical) {
            let oldest = entries.iter().filter(|(_, entry)| !entry.working).min_by_key(|(_, entry)| entry.updated);
            let Some(key) = oldest.map(|(key, _)| key.clone()) else { return Err(State::Unavailable) };
            entries.remove(&key);
        }
        entries.insert(canonical.to_owned(), Entry { state: State::Pending, updated: Instant::now(), working: true });
        Ok(())
    }

    pub(super) async fn save(&self, client: &Client, accounts: &[Account], canonical: &str, direct: &str) -> State {
        let Some(account) = accounts.iter().find(|a| matches!(a.service, Service::TorBox) && !a.key.is_empty()) else {
            return State::Unavailable;
        };
        if !self.current() || !valid_source(canonical, Some(direct)) {
            return State::Unavailable;
        }
        if let Err(state) = self.begin(canonical) {
            return state;
        }
        let mut attempt = Attempt { session: &self.0, canonical, state: State::Unavailable };
        let transfer = self.transfer(client, account, canonical, direct);
        if let Ok(Some(state)) = timeout(Duration::from_secs(120), transfer).await
            && self.current()
        {
            attempt.state = state;
        }
        attempt.state.clone()
    }

    async fn call(&self, client: &Client, account: &Account, method: Method, route: &str, body: Body) -> Option<Value> {
        let _slot = self.0.requests.acquire().await.ok()?;
        if !self.current() {
            return None;
        }
        let result = timeout(Duration::from_secs(12), account.call(client, method, route, body)).await.ok()?.ok()?;
        (self.current() && result["success"] == true).then_some(result)
    }

    /// Read only the WebDL index, without file lists. A partial response must never authorize a new POST.
    async fn load(&self, client: &Client, account: &Account) -> Option<Index> {
        const PAGE: usize = 500;
        let mut index = Index::default();
        let mut seen = HashSet::new();
        let mut offset = 0;
        loop {
            let route = format!("webdl/mylist?files=false&offset={offset}&limit={PAGE}&bypass_cache=true");
            let reply = self.call(client, account, Method::GET, &route, Body::None).await?;
            let jobs = reply["data"].as_array()?;
            let before = seen.len();
            for job in jobs {
                let id = number(&job["id"])?;
                if seen.insert(id) {
                    index.include(job);
                }
            }
            if jobs.len() < PAGE {
                index.fresh = Some(Instant::now());
                return Some(index);
            }
            if seen.len() == before {
                return None;
            }
            offset += jobs.len();
        }
    }

    async fn transfer(&self, client: &Client, account: &Account, canonical: &str, direct: &str) -> Option<State> {
        let path = archive_path(canonical)?;
        let name = label(&path);
        let (id, mut details) = {
            let mut index = self.0.index.lock().await;
            if index.fresh.is_none_or(|time| time.elapsed() >= Duration::from_secs(120)) {
                *index = self.load(client, account).await?;
            }
            if let Some(&id) = index.jobs.get(&path).or_else(|| index.jobs.get(&name)) {
                (id, None)
            } else {
                // Invalidate before the network call. A lost POST response requires a fresh listing.
                let fresh = index.fresh.take();
                let body =
                    Body::Form(vec![("link", direct.to_owned()), ("name", name.clone()), ("details", "true".into())]);
                let reply = self.call(client, account, Method::POST, "webdl/createwebdownload", body).await?;
                let data = &reply["data"];
                let id = number(&data["webdownload_id"]).or_else(|| number(&data["details"]["id"]))?;
                index.jobs.insert(path.clone(), id);
                index.fresh = fresh;
                let details = if data["details"].is_object() { Some(data["details"].clone()) } else { None };
                (id, details)
            }
        };
        // One check every few seconds for the selected song. No network slots are held while asleep.
        for pause in [0, 6, 10, 20, 30] {
            if pause != 0 {
                sleep(Duration::from_secs(pause)).await;
            }
            let state = if let Some(job) = details.take() {
                inspect(&job, id, &path, &name)
            } else {
                let route = format!("webdl/myitem?id={id}&bypass_cache=true");
                let reply = self.call(client, account, Method::GET, &route, Body::None).await?;
                inspect(&reply["data"], id, &path, &name)
            };
            if state != State::Pending {
                return Some(state);
            }
        }
        Some(State::Pending)
    }
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;

    const CANONICAL: &str = "https://archive.org/download/recording-a/disc%201/01.flac";
    const DIRECT: &str = "https://ia801234.us.archive.org/33/items/recording-a/disc%201/01.flac";
    const PATH: &str = "recording-a/disc 1/01.flac";
    const NAME: &str = "01 - NM0544a9d01971546c8d32f209.flac";

    #[test]
    fn phone_and_tv_identify_the_same_recording_when_a_mirror_changes() {
        assert!(valid_source(CANONICAL, Some(DIRECT)));
        assert_eq!(archive_path(DIRECT).as_deref(), Some(PATH));
        assert_eq!(label(PATH), NAME);
        let mut index = Index::default();
        let other = DIRECT.replace("recording-a", "other-album");
        let new_host = DIRECT.replace("ia801234.us", "dn609393");
        index.include(&json!({"id": 8, "original_url": other}));
        index.include(&json!({"id": 9, "original_url": new_host, "download_state": "cached"}));
        index.include(&json!({"id": 6, "original_url": DIRECT, "download_state": "downloading"}));
        assert_eq!(index.jobs[PATH], 9);
        index.include(&json!({"id": 7, "name": NAME, "original_url": null}));
        assert_eq!(index.jobs[NAME], 7);
    }

    #[test]
    fn direct_url_must_be_an_archive_audio_file_and_match_the_public_path() {
        for bad in [
            CANONICAL.to_owned(),
            DIRECT.replace("https:", "http:"),
            DIRECT.replace("archive.org/", "archive.org.invalid/"),
            DIRECT.replace("archive.org/", "archive.org@evil.invalid/"),
            DIRECT.replace("recording-a", "other-album"),
            DIRECT.replace("01.flac", "02.flac"),
            format!("{DIRECT}?token=bad"),
        ] {
            assert!(!valid_source(CANONICAL, Some(&bad)));
        }
        for bad in ["%2f", "%2e%2e", "%5c", "..", "", "%252f", "%00"] {
            assert!(!valid_source(&CANONICAL.replace("disc%201", bad), None));
        }
        assert!(!valid_source(&CANONICAL.replace("flac", "m3u8"), None));
    }

    #[test]
    fn resolve_only_a_completed_single_file_from_the_exact_job_including_file_zero() {
        let mut job = json!({
            "original_url": DIRECT, "id": 7, "download_finished": true, "download_present": true,
            "files": [{"id": 0, "short_name": "01.flac"}]
        });
        let result = |value: &Value| inspect(value, 7, PATH, NAME);
        assert_eq!(result(&job), State::Ready("TorBox:webdl/7/0".into()));
        job["download_present"] = json!(false);
        assert_eq!(result(&job), State::Pending);
        job["download_present"] = json!(true);
        for (field, bad) in [
            ("id", json!(8)),
            ("original_url", json!(DIRECT.replace("01.flac", "02.flac"))),
            ("download_state", json!("failed (downloading)")),
            ("airlocked", json!(true)),
            ("files", json!([{"id": 1, "name": "01.flac", "infected": true}])),
            ("files", json!([{"id": 1, "name": "02.flac"}])),
            ("files", json!([{"id": 1, "name": "01.flac"}, {"id": 2, "name": "01.flac"}])),
        ] {
            let mut other = job.clone();
            other[field] = bad;
            assert_eq!(result(&other), State::Unavailable);
        }
    }

    #[test]
    fn repeated_taps_coalesce_and_account_changes_invalidate_older_workers() {
        let mut cache = Cache::default();
        let worker = cache.clone();
        assert_eq!(cache.state(CANONICAL), None);
        assert_eq!(worker.begin(CANONICAL), Ok(()));
        assert_eq!(cache.begin(CANONICAL), Err(State::Pending));
        assert_eq!(cache.state(CANONICAL), Some(State::Pending));
        cache.clear();
        assert!(!worker.current());
        assert_eq!(worker.state(CANONICAL), None);
        assert_eq!(cache.state(CANONICAL), None);
        assert!(cache.current());
    }

    #[test]
    fn failed_playback_retires_only_the_failed_location() {
        let cache = Cache::default();
        let place = "TorBox:webdl/7/0";
        cache.begin(CANONICAL).unwrap();
        drop(Attempt { session: &cache.0, canonical: CANONICAL, state: State::Ready(place.into()) });
        cache.invalidate("TorBox:webdl/1/0");
        assert_eq!(cache.state(CANONICAL), Some(State::Ready(place.into())));
        cache.invalidate(place);
        assert_eq!(cache.state(CANONICAL), Some(State::Unavailable));
        assert_eq!(cache.begin(CANONICAL), Err(State::Unavailable));
    }

    #[test]
    fn a_cancelled_transfer_cools_down_then_allows_a_retry() {
        let cache = Cache::default();
        assert_eq!(cache.begin(CANONICAL), Ok(()));
        drop(Attempt { session: &cache.0, canonical: CANONICAL, state: State::Unavailable });
        assert_eq!(cache.begin(CANONICAL), Err(State::Unavailable));
        cache.0.entries.lock().unwrap().get_mut(CANONICAL).unwrap().updated -= Duration::from_secs(31);
        assert_eq!(cache.begin(CANONICAL), Ok(()));
    }
}
