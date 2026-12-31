//! Picking an existing copy of a recording. The queue keeps its original ids, which also own the
//! history and artwork. A signed stream URL is resolved only when its copy is about to be played.

use std::cmp::Reverse;
use std::collections::{HashSet, VecDeque};
use std::time::Duration;

use anyhow::{Result, bail};
use futures_util::StreamExt;
use futures_util::future::BoxFuture;
use futures_util::stream::FuturesUnordered;
use tokio::time::{Instant, timeout, timeout_at};

use super::addons::{compatible_duration, same_label};
use super::find::{Finder, in_time};
use super::play::safe;
use super::song::{Kind, Song, Sound};
use super::web_cache::Cache;

/// Broad matches are useful in search. Switching a playing recording needs stronger evidence.
pub(super) fn recording(song: &Song, other: &Song) -> bool {
    if song.kind != Kind::Song || other.kind != Kind::Song {
        return false;
    }
    if !same_label(&song.title, &other.title) || !compatible_duration(song.seconds, other.seconds) {
        return false;
    }
    if !same_label(&song.artist, &other.artist) {
        return false;
    }
    song.isrc.is_empty() || other.isrc.is_empty() || song.isrc == other.isrc
}

/// Matching an unknown value is not transitive. A filename can match two releases that
/// contradict each other. Check the whole group in one pass, independent of quality order.
pub(super) fn conflicting<'a>(copies: impl IntoIterator<Item = &'a Song>) -> bool {
    let mut code = "";
    let (mut shortest, mut longest) = (f64::INFINITY, 0.0_f64);
    for copy in copies {
        if !copy.isrc.is_empty() {
            if !code.is_empty() && code != copy.isrc {
                return true;
            }
            code = &copy.isrc;
        }
        if copy.seconds > 0.0 {
            shortest = shortest.min(copy.seconds);
            longest = longest.max(copy.seconds);
            if !compatible_duration(shortest, longest) {
                return true;
            }
        }
    }
    false
}

/// Keep every choice in Sources. For playback, ambiguity requires an explicit selection
/// or the same recording code with no remaining duration conflict.
fn playback_group(song: &Song, mut copies: Vec<Song>, manual: bool) -> Vec<Song> {
    if conflicting(&copies) {
        let picked = if manual { copies.first().unwrap_or(song) } else { song };
        let (id, code) = (picked.id.clone(), picked.isrc.clone());
        copies.retain(|copy| copy.id == id || (!code.is_empty() && copy.isrc == code));
        if conflicting(&copies) {
            copies.retain(|copy| copy.id == id);
        }
    }
    copies
}

pub(super) struct Ready {
    pub link: String,
    pub lossless: bool,
    pub remaining: VecDeque<Song>,
    /// Renew only the source that actually played if its connection breaks.
    pub retry: Option<Song>,
}

impl Ready {
    pub fn direct((link, lossless): (String, bool)) -> Self {
        Self { link, lossless, remaining: VecDeque::new(), retry: None }
    }
}

impl Finder {
    /// Human-readable labels only. Never display an add-on address, cloud id, API key or CDN link.
    pub fn provider_name(&self, song: &Song) -> Option<String> {
        match &song.sound {
            Sound::Find => None,
            Sound::Cloud(place) => self
                .accounts
                .iter()
                .find(|account| place.split_once(':').is_some_and(|(key, _)| key == format!("{:?}", account.service)))
                .map(|account| account.service.name().to_owned()),
            Sound::AddOn { addon, .. } => {
                self.addons.iter().find(|a| a.enabled && a.id == *addon).map(|a| a.name.clone())
            }
            Sound::Link(_) if song.id.starts_with("addon:") => self
                .addons
                .iter()
                .find(|a| a.enabled && song.id.starts_with(&format!("addon:{}/", a.id)))
                .map(|a| a.name.clone()),
            Sound::Link(_) => Some(
                match song.id.split(':').next().unwrap_or_default() {
                    "openverse" => "openverse.org",
                    "openaudio" => "open.audio",
                    "audius" => "audius.co",
                    "archive" => "archive.org",
                    "discover" => "Discover · archive.org",
                    _ => "Audio",
                }
                .to_owned(),
            ),
        }
    }

    /// The order is deterministic even when requests finish in a different order.
    fn ordered(&self, mut found: Vec<(usize, Song)>, only: bool) -> Vec<Song> {
        found.retain(|(_, song)| (!only || song.lossless) && self.provider_name(song).is_some());
        found.sort_by_key(|(priority, song)| (Reverse(self.whole.then(|| song.fidelity())), *priority));
        let mut ids = HashSet::new();
        found.into_iter().map(|(_, song)| song).filter(|song| ids.insert(song.id.clone())).collect()
    }

    /// Look up metadata in parallel. Give slow sources only a short grace period once there is a match.
    /// No account headers or cloud ids are passed to an add-on, just the artist and track name.
    pub async fn alternatives(&self, song: &Song, known: Option<Song>, only: bool, manual: bool) -> Vec<Song> {
        let mut found = Vec::new();
        if self.provider_name(song).is_some() {
            found.push((0, song.clone()));
        }
        if let Some(copy) = known.filter(|copy| recording(song, copy) && self.provider_name(copy).is_some()) {
            found.push((1, copy));
        }
        let mut pending: FuturesUnordered<BoxFuture<'_, (usize, Vec<Song>)>> = FuturesUnordered::new();
        if !self.accounts.is_empty() {
            pending.push(Box::pin(async {
                let mine = self.cloud_copies(song).await.unwrap_or_default().into_iter().cloned().collect();
                (2, mine)
            }));
        }
        for (i, addon) in self.addons.iter().filter(|addon| addon.music()).enumerate() {
            // A stalled text search must not delay an exact recording lookup (or vice versa).
            // Preserve provider order on quality ties, regardless of which endpoint finishes first.
            let priority = 3 + 2 * i;
            pending.push(Box::pin(async move {
                let query = format!("{} {}", song.artist, song.title);
                let found = in_time(addon.search(&self.client, query.trim())).await;
                let copies =
                    found.into_iter().flat_map(|found| found.songs).filter(|copy| recording(song, copy)).collect();
                (priority, copies)
            }));
            if addon.can_resolve(song) {
                pending.push(Box::pin(async move {
                    let exact = addon.by_isrc(&self.client, song).await;
                    (priority + 1, exact.into_iter().collect())
                }));
            }
        }
        // Keep the existing discovery of recordings shared by their makers for metadata-only results.
        if song.sound == Sound::Find {
            for (i, task) in self.given_away(song, true).into_iter().enumerate() {
                pending.push(Box::pin(async move {
                    let copy = in_time(task).await.ok().flatten().filter(|copy| recording(song, copy));
                    (2 * self.addons.len() + 3 + i, copy.into_iter().collect())
                }));
            }
        }
        let mut until = Instant::now() + Duration::from_secs(8);
        loop {
            if found.iter().any(|(_, song)| !only || song.lossless) {
                let grace = if manual { 3000 } else { 950 };
                until = until.min(Instant::now() + Duration::from_millis(grace));
            }
            let Ok(Some((at, copies))) = timeout_at(until, pending.next()).await else { break };
            for copy in copies {
                // A saved song may contain yesterday's expiring link. Preserve its place but
                // replace the cached address with the one just returned by its own provider.
                if matches!(copy.sound, Sound::Link(_))
                    && let Some((_, known)) = found.iter_mut().find(|(_, known)| known.id == copy.id)
                {
                    known.sound = copy.sound;
                    continue;
                }
                found.push((at, copy));
            }
        }
        if manual {
            return self.ordered(found, only);
        }
        // A lossy source can still identify a conflicting recording.
        let mut copies = playback_group(song, self.ordered(found, false), false);
        if only {
            copies.retain(|copy| copy.lossless);
        }
        copies
    }

    /// Reuse the list the listener just inspected. A second search here would delay a manual
    /// switch and could reorder or lose the fallback copies if a provider stopped answering.
    pub(super) async fn playback_copies(
        &self,
        song: &Song,
        known: Option<Song>,
        only: bool,
        selected: Option<Vec<Song>>,
    ) -> Vec<Song> {
        if let Some(copies) = selected {
            // A disabled provider must not move a conflicting copy into the selected slot.
            let mut copies = playback_group(song, copies, true);
            copies.retain(|copy| {
                (!only || copy.lossless)
                    && self.provider_name(copy).is_some()
                    && (song.id == copy.id || recording(song, copy))
            });
            return copies;
        }
        self.alternatives(song, known, only, false).await
    }

    /// Do not start a second stream while resolving the first. Fresh links may expire or be metered.
    pub(super) async fn resolve_next(&self, remaining: VecDeque<Song>, cache: &Cache) -> Result<Ready> {
        self.resolve_until(remaining, cache, Instant::now() + Duration::from_secs(24)).await
    }

    async fn resolve_until(&self, mut remaining: VecDeque<Song>, cache: &Cache, end: Instant) -> Result<Ready> {
        while let Some(song) = remaining.pop_front() {
            if self.provider_name(&song).is_none() {
                continue;
            }
            let wait = Duration::from_secs(8).min(end.saturating_duration_since(Instant::now()));
            // Direct links require no network lookup. Even after the remote
            // budget is spent, keep the exact recording available as fallback.
            if let Sound::Link(url) = &song.sound {
                if let Ok(link) = safe(url.clone()) {
                    return Ok(Ready { link, lossless: song.lossless, remaining, retry: Some(song) });
                }
                continue;
            }
            if wait.is_zero() {
                continue;
            }
            if let Ok(Ok((link, lossless))) = timeout(wait, self.link(&song)).await
                && let Ok(link) = safe(link)
            {
                return Ok(Ready { link, lossless, remaining, retry: Some(song) });
            }
            if let Sound::Cloud(place) = &song.sound {
                cache.invalidate(place);
            }
        }
        bail!("This one can't be loaded now")
    }
}

#[cfg(test)]
mod tests {
    use super::super::song::Quality;
    use super::*;
    use crate::debrid::{Account, Service};

    fn song(id: &str, title: &str) -> Song {
        Song {
            id: id.into(),
            title: title.into(),
            artist: "Violet Bay".into(),
            seconds: 185.0,
            sound: Sound::Link("https://example.test/a".into()),
            ..Song::default()
        }
    }

    fn finder() -> Finder {
        Finder {
            accounts: vec![Account { service: Service::TorBox, key: "dummy".into() }],
            addons: Vec::new(),
            client: crate::sources::client(),
            whole: true,
            held: Default::default(),
        }
    }

    #[tokio::test]
    async fn cloud_availability_and_playback_agree_across_account_changes() {
        let mut finder = finder();
        let wanted = song("wanted", "Ocean: Light");
        let copy = |id: &str, title: &str| Song {
            sound: Sound::Cloud(format!("TorBox:torrents/1/{id}")),
            lossless: true,
            ..song(id, title)
        };
        let other_artist = Song { artist: "Violet Bay & Friends".into(), ..copy("wrong", "Ocean Light") };
        let different_length = Song { seconds: 189.0, ..copy("long", "Ocean Light") };
        let edit = copy("edit", "Ocean Light (Radio Edit)");
        let wrong = vec![other_artist, different_length, edit];
        assert!(finder.held.set(vec![(Default::default(), wrong)].into()).is_ok());
        assert!(!finder.is_mine(&wanted).await);
        assert!(finder.alternatives(&wanted, None, false, false).await.iter().all(|s| s.id == "wanted"));

        let previous = finder.clone();
        finder.held = Default::default();
        let mut library = (0..5_000).map(|id| copy("other", &format!("Song {id}"))).collect::<Vec<_>>();
        let cd = copy("cd", "OCEAN LIGHT");
        let hi = Song { quality: Quality { bit_depth: 24, ..Default::default() }, ..copy("hi", "Ocean — Light") };
        library.push(cd);
        let albums = vec![(Default::default(), library), (Default::default(), vec![hi])];
        assert!(finder.held.set(albums.into()).is_ok());
        assert!(finder.is_mine(&wanted).await);
        let choices = finder.alternatives(&wanted, None, false, false).await;
        assert_eq!(choices.iter().map(|s| s.id.as_str()).collect::<Vec<_>>(), ["hi", "cd", "wanted"]);
        assert!(!previous.is_mine(&wanted).await);
    }

    #[tokio::test]
    async fn a_cloud_file_cannot_bridge_two_recordings_during_playback_or_retry() {
        use serde_json::json;
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        use tokio::net::TcpListener;

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let base = format!("http://{}", listener.local_addr().unwrap());
        let provider = tokio::spawn(async move {
            let search = json!({"tracks":[
                {"id":"a","title":"Violet","artist":"Violet Bay","duration":180,"isrc":"XXABC0000001"},
                {"id":"b","title":"Violet","artist":"Violet Bay","duration":210,"isrc":"XXABC0000002"}
            ]});
            for body in [json!({"id":"a","name":"Demo","resources":["search","stream"]}), search.clone(), search] {
                let (mut socket, _) = listener.accept().await.unwrap();
                let mut request = Vec::new();
                while !request.ends_with(b"\r\n\r\n") {
                    assert!(request.len() < 8192);
                    request.push(socket.read_u8().await.unwrap());
                }
                let body = body.to_string();
                let response =
                    format!("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: {}\r\n\r\n{body}", body.len());
                socket.write_all(response.as_bytes()).await.unwrap();
            }
        });
        let mut finder = finder();
        finder.client = reqwest::Client::builder().no_proxy().timeout(Duration::from_secs(3)).build().unwrap();
        finder.addons.push(super::super::addons::read(&finder.client, &base).await.unwrap());
        let cloud = Song {
            seconds: 0.0,
            lossless: true,
            sound: Sound::Cloud("TorBox:torrents/1/0".into()),
            ..song("cloud", "Violet")
        };
        assert!(finder.held.set(Vec::new().into()).is_ok());
        let mut manual = finder.alternatives(&cloud, None, false, true).await;
        assert_eq!(manual.iter().map(|copy| copy.id.as_str()).collect::<Vec<_>>(), ["cloud", "addon:a/a", "addon:a/b"]);
        let automatic = finder.playback_copies(&cloud, None, false, None).await;
        assert_eq!(automatic, [cloud.clone()]);
        manual.rotate_right(1);
        let selected = manual[0].clone();
        let copies = finder.playback_copies(&cloud, None, false, Some(manual)).await;
        assert_eq!(copies, [selected]);
        provider.await.unwrap();
    }

    #[tokio::test]
    async fn manual_choice_reuses_verified_copies_without_another_cloud_request() {
        let finder = finder();
        let wanted = song("wanted", "Ocean Light");
        let primary = song("manual", "Ocean Light");
        let wrong = song("wrong", "Ocean Light (Live)");
        let best = Song { lossless: true, ..song("best", "Ocean Light") };
        let choices = vec![primary.clone(), wrong, best.clone()];
        let played = finder.playback_copies(&wanted, None, false, Some(choices.clone())).await;
        assert_eq!(played, vec![primary, best.clone()]);
        assert_eq!(finder.playback_copies(&wanted, None, true, Some(choices)).await, vec![best]);
        let unknown = Song { seconds: 0.0, ..wanted };
        let gone = song("addon:gone/manual", "Ocean Light");
        let other = Song { seconds: 210.0, ..song("other", "Ocean Light") };
        let choices = vec![gone, unknown.clone(), other];
        assert!(finder.playback_copies(&unknown, None, false, Some(choices)).await.is_empty());
        assert!(!finder.held.initialized());
    }

    #[test]
    fn unknown_metadata_cannot_hide_a_code_or_duration_conflict() {
        let cloud = Song { seconds: 0.0, ..song("cloud", "Violet") };
        let a = Song { isrc: "XXABC0000001".into(), ..song("a", "Violet") };
        let b = Song { isrc: "XXABC0000002".into(), ..song("b", "Violet") };
        let same = Song { id: "same".into(), seconds: a.seconds + 3.0, ..a.clone() };
        let choices = vec![a.clone(), cloud.clone(), b, same.clone()];
        assert_eq!(playback_group(&cloud, choices.clone(), false), [cloud.clone()]);
        assert_eq!(playback_group(&cloud, choices, true), [a.clone(), same.clone()]);
        let shorter = Song { id: "shorter".into(), seconds: a.seconds - 3.0, ..a.clone() };
        let copies = vec![a.clone(), shorter, cloud.clone(), same];
        assert_eq!(playback_group(&cloud, copies, true), [a]);
        let named = Song { sound: Sound::Find, id: "catalog".into(), ..cloud.clone() };
        let long = Song { seconds: 188.01, ..song("long", "Violet") };
        assert!(playback_group(&named, vec![song("short", "Violet"), cloud, long], false).is_empty());
    }

    #[test]
    fn featured_artists_and_remaster_years_are_part_of_the_recording() {
        let original = song("a", "Violet (2019 Remaster)");
        let mut copy = song("b", "VIOLET - 2019 REMASTER");
        assert!(recording(&original, &copy));
        copy.artist = "Violet Bay feat. Aster".into();
        assert!(!recording(&original, &copy));
        copy.artist.clone_from(&original.artist);
        copy.title = "Violet (2022 Remaster)".into();
        assert!(!recording(&original, &copy));
    }

    #[test]
    fn auto_switch_requires_the_same_recording() {
        let mut a = song("a", "Violet");
        assert!(recording(&a, &song("b", "VIOLET")));
        for other in ["Violet (live)", "Violet - remix", "Violet (cover)", "Violet (radio edit)"] {
            assert!(!recording(&a, &song("b", other)));
        }
        let mut b = a.clone();
        b.artist = "Other".into();
        assert!(!recording(&a, &b));
        b = a.clone();
        b.seconds += 3.0;
        assert!(recording(&a, &b));
        b.seconds += 0.001;
        assert!(!recording(&a, &b));
        a.isrc = "XXABC0000001".into();
        b.isrc.clone_from(&a.isrc);
        assert!(!recording(&a, &b));
        b.seconds = a.seconds - 3.0;
        assert!(recording(&a, &b));
        b.seconds = 0.0;
        assert!(recording(&a, &b));
        b.isrc = "XXABC0000002".into();
        assert!(!recording(&a, &b));
        b.isrc.clone_from(&a.isrc);
        assert!(recording(&a, &b));
        b.artist = "Other".into();
        assert!(!recording(&a, &b));
        b.artist.clone_from(&a.artist);
        b.title = "Violet (cover)".into();
        assert!(!recording(&a, &b));
    }

    #[test]
    fn ranks_quality_without_exposing_account_data() {
        let finder = finder();
        let mp3 = song("a", "Violet");
        let flac = Song { lossless: true, sound: Sound::Cloud("TorBox:torrents/1/0".into()), ..song("b", "Violet") };
        let hi = Song { quality: Quality { hi_res: true, ..Quality::default() }, id: "c".into(), ..flac.clone() };
        assert_eq!(finder.provider_name(&hi).as_deref(), Some("TorBox"));
        let found = vec![(1, mp3.clone()), (2, flac.clone()), (3, hi.clone()), (6, flac.clone())];
        assert_eq!(finder.ordered(found.clone(), false), vec![hi.clone(), flac.clone(), mp3]);
        assert_eq!(finder.ordered(found, true), vec![hi, flac]);
    }

    #[tokio::test]
    async fn exact_lookup_and_text_search_run_in_parallel_and_prefer_lossless() {
        use serde_json::json;
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        use tokio::net::TcpListener;

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let base = format!("http://{}", listener.local_addr().unwrap());
        let provider = tokio::spawn(async move {
            let mut replies = Vec::new();
            for _ in 0..5 {
                let (mut socket, _) = listener.accept().await.unwrap();
                let mut request = Vec::new();
                while !request.ends_with(b"\r\n\r\n") {
                    assert!(request.len() < 8192);
                    request.push(socket.read_u8().await.unwrap());
                }
                let request = String::from_utf8(request).unwrap();
                assert!(!request.to_ascii_lowercase().contains("authorization:"));
                let path = request.split_whitespace().nth(1).unwrap();
                let body = match path {
                    "/manifest.json" => json!({"id":"a","name":"Demo","resources":["search","stream","isrc"]}),
                    "/search?q=Violet+Bay+Violet" => {
                        json!({"tracks":[{"id":"s","title":"Violet","artist":"Violet Bay","format":"mp3"}]})
                    }
                    "/resolve-isrc?isrc=XXABC0000001" => json!({"trackId":"q","lossless":true,"sampleRate":48000}),
                    other => panic!("unexpected path {other}"),
                }
                .to_string();
                let response =
                    format!("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: {}\r\n\r\n{body}", body.len());
                replies.push((socket, response));
                // After installation, neither endpoint responds until both requests arrive.
                if path == "/manifest.json" || replies.len() == 2 {
                    for (mut socket, response) in replies.drain(..) {
                        socket.write_all(response.as_bytes()).await.unwrap();
                    }
                }
            }
        });
        let mut finder = finder();
        finder.accounts.clear();
        finder.client = reqwest::Client::builder().no_proxy().timeout(Duration::from_secs(3)).build().unwrap();
        finder.addons.push(super::super::addons::read(&finder.client, &base).await.unwrap());
        let wanted = Song { isrc: "XXABC0000001".into(), ..song("a", "Violet") };
        let both = finder.alternatives(&wanted, None, false, false).await;
        assert_eq!(both.iter().map(|s| s.id.as_str()).collect::<Vec<_>>(), ["addon:a/q", "a", "addon:a/s"]);
        let choices = finder.alternatives(&wanted, None, true, false).await;
        assert_eq!(choices.len(), 1);
        assert_eq!(choices[0].id, "addon:a/q");
        assert!(choices[0].lossless);
        assert_eq!(choices[0].quality.sample_rate, 48000);
        provider.await.unwrap();
    }

    #[tokio::test]
    async fn remote_timeout_keeps_a_safe_direct_fallback() {
        let later = Song { sound: Sound::Cloud("TorBox:webdl/1/0".into()), ..song("c", "Violet") };
        let direct = song("b", "Violet");
        let choices = VecDeque::from([later, direct.clone()]);
        let got = finder().resolve_until(choices, &Cache::default(), Instant::now()).await.unwrap();
        assert_eq!(got.retry, Some(direct));
    }

    #[tokio::test]
    async fn ignores_an_unusable_address_and_resolves_the_next_one_without_fetching_audio() {
        let bad = Song { sound: Sound::Link("file:///private".into()), ..song("a", "Violet") };
        let good = song("b", "Violet");
        let got =
            finder().resolve_next(VecDeque::from([bad, good.clone(), good.clone()]), &Cache::default()).await.unwrap();
        assert_eq!(got.link, "https://example.test/a");
        assert_eq!(got.remaining.len(), 1);
        assert_eq!(got.retry, Some(good));
    }
}
