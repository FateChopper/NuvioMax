//! Bridge between a vetted Discover recording and a profile's TorBox WebDL cache.
//! Searching, choosing a source and preloading a queue only read the local status table.

use super::discover;
use super::song::{Song, Sound};
use super::web_cache::State;
use crate::app::App;
use crate::debrid::{Account, Service};

fn address(song: &Song) -> Option<&str> {
    let Sound::Link(url) = &song.sound else { return None };
    (song.id.starts_with(discover::PREFIX) && discover::can_cache(song)).then_some(url)
}

/// The cached file is an exact copy of the origin. Put it immediately before the origin,
/// after any better matches. A failed cloud link can then fall through without another search.
pub(super) fn include_cached(copies: &mut Vec<Song>, state: impl Fn(&str) -> Option<State>) {
    let Some((at, place)) = copies.iter().enumerate().find_map(|(at, song)| {
        let State::Ready(place) = state(address(song)?)? else { return None };
        Some((at, place))
    }) else {
        return;
    };
    // Keep the vetted recording id even when the artist tag is absent. The
    // selected source and its fallback differ only in where we fetch the bytes.
    let copy = Song { sound: Sound::Cloud(place), ..copies[at].clone() };
    if let Some(other) = copies.iter().position(|song| song.sound == copy.sound) {
        if other < at {
            return;
        }
        copies.remove(other);
    }
    copies.insert(at, copy);
}

impl App {
    pub(super) fn toggle_discover_cache(&mut self) {
        let without = !self.music.kept.without_discover_cache;
        self.music.kept.without_discover_cache = without;
        self.music.kept.save();
        if without {
            self.music.cache.clear();
            self.ui_tunes(|tunes| tunes.set_cache_status("".into()));
            self.toast("TorBox · Cache on play · Off");
        } else {
            self.toast("TorBox · Cache on play · On");
        }
    }

    pub(super) fn discover_action(&self, song: &Song) -> Option<&'static str> {
        if Service::TorBox.key(&self.store.data.settings).is_empty() {
            return None;
        }
        match self.music.cache.state(address(song)?) {
            Some(State::Ready(_)) => None,
            Some(State::Pending) => Some("TorBox · Check again"),
            Some(State::Unavailable) => Some("TorBox · Try again"),
            None => Some("Cache in TorBox"),
        }
    }

    fn discover_status(&self, canonical: &str, status: &str) {
        if self.music.sound.retry.as_ref().and_then(address) == Some(canonical) {
            self.ui_tunes(|tunes| tunes.set_cache_status(status.into()));
        }
    }

    /// The automatic path receives the exact source the speaker actually started playing.
    /// The only other entry point is an explicit action in the song's Sources menu.
    pub(super) fn cache_discover(&mut self, song: Song, manual: bool) {
        let Some(canonical) = address(&song) else { return };
        if !manual && self.music.kept.without_discover_cache {
            return;
        }
        let key = Service::TorBox.key(&self.store.data.settings);
        if key.is_empty() {
            return;
        }
        let account = Account { service: Service::TorBox, key: key.to_owned() };
        let canonical = canonical.to_owned();
        let cache = self.music.cache.clone();
        let client = self.client.clone();
        self.discover_status(&canonical, "TorBox · Saving…");
        if manual {
            self.toast("TorBox · Saving…");
        }
        self.spawn_music(move |reply| async move {
            // Validate both the current license and the exact mirror file before any handoff.
            let state = match discover::cache_url(&client, &song).await {
                Some(direct) => cache.save(&client, std::slice::from_ref(&account), &canonical, &direct).await,
                None => State::Unavailable,
            };
            reply.post(move |app| {
                if !cache.current() || Service::TorBox.key(&app.store.data.settings) != account.key {
                    return;
                }
                let status = match state {
                    State::Ready(_) => "TorBox · Ready",
                    State::Pending => "TorBox · Queued",
                    State::Unavailable => "TorBox · Cache unavailable",
                };
                app.discover_status(&canonical, status);
                if manual {
                    app.toast(status);
                }
            });
        });
    }
}

#[cfg(test)]
mod tests {
    use super::super::song::Kept;
    use super::*;

    fn original() -> Song {
        Song {
            id: "discover:public/recording.flac".into(),
            sound: Sound::Link("https://archive.org/download/public/recording.flac".into()),
            shared: true,
            lossless: true,
            ..Song::default()
        }
    }

    #[test]
    fn exact_cached_copy_preserves_quality_and_origin_fallback() {
        let mut best = Song { id: "addon:best".into(), ..original() };
        best.quality.bit_depth = 24;
        let mut songs = vec![best.clone(), original()];
        let ready = |_: &str| Some(State::Ready("TorBox:webdl/7/0".into()));
        include_cached(&mut songs, ready);
        include_cached(&mut songs, ready);
        assert_eq!(songs.len(), 3);
        assert_eq!(songs[0], best);
        assert_eq!(songs[1].sound, Sound::Cloud("TorBox:webdl/7/0".into()));
        assert!(songs[1].artist.is_empty());
        assert_eq!(songs[1].id, original().id);
        assert_eq!(songs[1].fidelity(), original().fidelity());
        assert_eq!(songs[2], original());
    }

    #[test]
    fn unverified_or_pending_tracks_keep_their_own_source() {
        let mut songs = vec![
            Song { shared: false, ..original() },
            Song { id: "addon:public/recording.flac".into(), ..original() },
            Song { sound: Sound::Link("https://archive.org/download/public/other.flac".into()), ..original() },
        ];
        include_cached(&mut songs, |_| panic!("Unexpected cache lookup"));
        songs.push(original());
        let before = songs.clone();
        include_cached(&mut songs, |_| Some(State::Pending));
        assert_eq!(songs, before);
    }

    #[test]
    fn existing_profiles_can_opt_out_without_changing_other_profiles() {
        let mut one: Kept = serde_json::from_str("{}").unwrap();
        assert!(!one.without_discover_cache);
        one.without_discover_cache = true;
        let restored: Kept = serde_json::from_str(&serde_json::to_string(&one).unwrap()).unwrap();
        assert!(restored.without_discover_cache);
        assert!(!Kept::default().without_discover_cache);
    }
}
