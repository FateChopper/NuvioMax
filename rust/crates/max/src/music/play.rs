//! Playing songs one after the other while the rest of the app goes on.

use std::sync::Arc;
use std::time::{Duration, Instant};

use anyhow::{Result, bail};
use slint::{Timer, TimerMode};

use super::find::Finder;
use super::lyrics;
use super::queue::Repeat;
use super::song::{Entry, Kind, Song, Sound, clock};
use super::sources::Ready;
use super::speaker::{Order, Speaker};
use crate::Tunes;
use crate::app::{App, Place, with};
use crate::art::Shape;
use crate::player::State;

/// After so many songs in a row that don't play, something else is wrong.
const MOST_SKIPPED: u32 = 5;
/// "Previous" starts the song again after this many seconds.
const AGAIN: f64 = 4.0;
/// How long before a song ends the next one is looked for.
const AHEAD: f64 = 25.0;
const KEEP_EVERY: Duration = Duration::from_secs(10);
/// After playing this long, a break in the connection is a new one, which deserves another try.
const STEADY: Duration = Duration::from_secs(60);
/// How far the buttons of a podcast or a book jump.
pub const JUMP: f64 = 15.0;
pub const SPEEDS: [u32; 6] = [75, 100, 125, 150, 175, 200];

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Sleep {
    At(Instant),
    EndOfSong,
}

/// What plays, and how far it is.
pub struct Playing {
    pub speaker: Option<Speaker>,
    pub state: State,
    /// Counts the songs, so that a link that comes late is not played.
    turn: u64,
    /// The speaker has the song, rather than still looking for it.
    loaded: bool,
    pub paused: bool,
    skipped: u32,
    /// When this song was started again after its connection broke.
    again: Option<Instant>,
    pub problem: String,
    /// The next song's address, by its id.
    ahead: Option<(String, Option<Ready>)>,
    /// Untried copies of the same recording. No URL is resolved until the previous copy fails.
    remaining: std::collections::VecDeque<Song>,
    pub(super) retry: Option<Song>,
    cache_checked: bool,
    starting: Option<Instant>,
    pub sleep: Option<Sleep>,
    kept_at: Instant,
    /// It counts as heard.
    heard: bool,
    beat: Timer,
    /// What plays sounds as it was recorded.
    lossless: bool,
    held: super::find::SharedLibrary,
    /// The accounts and when `held` was begun.
    held_of: (Vec<crate::debrid::Account>, Instant),
    /// The add-ons that were asked for songs.
    asked: Vec<super::addons::AddOn>,
}

impl Default for Playing {
    fn default() -> Self {
        Self {
            speaker: None,
            state: State::default(),
            turn: 0,
            loaded: false,
            paused: false,
            skipped: 0,
            again: None,
            problem: String::new(),
            ahead: None,
            remaining: Default::default(),
            retry: None,
            cache_checked: false,
            starting: None,
            sleep: None,
            kept_at: Instant::now(),
            heard: false,
            beat: Timer::default(),
            lossless: false,
            held: Arc::default(),
            held_of: (Vec::new(), Instant::now()),
            asked: Vec::new(),
        }
    }
}

impl Playing {
    /// Retire pending resolution, fallback and preload replies when credentials change.
    /// Keep the queue available for a fresh attempt under the new account.
    fn retire_requests(&mut self) -> bool {
        self.turn += 1;
        self.ahead = None;
        self.remaining.clear();
        self.retry = None;
        if self.loaded || !self.state.waiting {
            return false;
        }
        self.state.waiting = false;
        self.paused = true;
        self.state.paused = true;
        self.problem = "Try again".into();
        true
    }
}

/// Whether it stopped although it should go on. A station has no end, and a song's length is known.
fn is_cut(kind: Kind, position: f64, duration: f64) -> bool {
    let left = duration - position;
    kind == Kind::Station || (duration > 0.0 && left > 30.0 && left > duration * 0.1)
}

/// Lists name web addresses only. Others would open files or devices of this machine.
pub fn safe(link: String) -> Result<String> {
    let small = link.get(..8).unwrap_or_default().to_ascii_lowercase();
    if !small.starts_with("http://") && !small.starts_with("https://") {
        bail!("This address can't be played");
    }
    Ok(link)
}

impl App {
    /// Whom to ask for songs. What the accounts hold is read again after a while, or when they change.
    pub fn finder(&mut self) -> Finder {
        const FRESH: Duration = Duration::from_secs(600);
        let accounts = crate::debrid::accounts(&self.store.data.settings);
        let account_changed = self.music.sound.held_of.0 != accounts;
        if account_changed {
            self.music.cache.clear();
            self.ui_tunes(|tunes| tunes.set_cache_status("".into()));
        }
        let sound = &mut self.music.sound;
        let addons = self.music.kept.addons.clone();
        let changed = account_changed || sound.asked != addons;
        let interrupted = changed && sound.retire_requests();
        if changed {
            self.music.alternatives.clear();
            self.music.selected = None;
        }
        if account_changed || sound.held_of.1.elapsed() > FRESH {
            sound.held = Arc::default();
            sound.held_of = (accounts.clone(), Instant::now());
            self.music.held = [None, None];
            sound.ahead = None;
            self.music.known.clear();
        }
        if sound.asked != addons {
            sound.asked.clone_from(&addons);
            self.music.catalogs.clear();
            sound.ahead = None;
            self.music.known.clear();
        }
        let held = sound.held.clone();
        if interrupted {
            self.show_song();
        }
        let whole = self.store.data.settings.prefer_lossless || self.store.data.settings.lossless_only;
        Finder { client: self.client.clone(), accounts, addons, whole, held }
    }

    /// Keep the queue entry intact while resolving a matching recording on an authorized source.
    fn link_to(
        &mut self,
        song: Song,
        selected: Option<Vec<Song>>,
    ) -> impl Future<Output = Result<Ready>> + Send + use<> {
        let finder = self.finder();
        let only = self.store.data.settings.lossless_only;
        let automatic = selected.is_none();
        let cache = self.music.cache.clone();
        let known = self.music.known.get(&song.id).cloned().flatten().map(|copy| copy.song);
        async move {
            if song.kind == Kind::Song {
                let mut copies = finder.playback_copies(&song, known, only, selected).await;
                if automatic {
                    super::on_demand::include_cached(&mut copies, |url| cache.state(url));
                }
                return finder.resolve_next(copies.into(), &cache).await;
            }
            let (link, lossless) = finder.link(&song).await?;
            Ok(Ready::direct((safe(link)?, lossless)))
        }
    }

    /// Plays a list from one of its songs.
    pub fn play_songs(&mut self, songs: Vec<Song>, at: usize) {
        if songs.is_empty() {
            return;
        }
        self.keep_place();
        self.music.choice += 1;
        self.music.queue.fill(songs, at);
        self.music.sound.skipped = 0;
        self.start_song(None);
        self.show_queue();
    }

    /// A source switch is not a new queue selection. Preserve the elapsed time and a manual pause.
    pub(super) fn switch_music_source(&mut self) {
        self.music.choice += 1;
        self.music.sound.skipped = 0;
        self.prepare_song(Some(self.music.sound.state.position.max(0.0)), true);
    }

    fn start_song(&mut self, from: Option<f64>) {
        self.prepare_song(from, false);
    }

    fn prepare_song(&mut self, from: Option<f64>, switching: bool) {
        let Some(song) = self.music.queue.now().cloned() else { return self.stop_music() };
        // Revalidate the account and add-on snapshot before consuming preloaded choices.
        self.finder();
        let selected = self.music.selected.take();
        let sound = &mut self.music.sound;
        // A reconnect must not rediscover a different recording through a sparse queue entry.
        // Re-resolving the active source still renews cloud and add-on stream addresses.
        let retry = sound.retry.take();
        let selected = if from.is_some() && !switching && song.kind == Kind::Song {
            Some(retry.into_iter().collect())
        } else {
            selected
        };
        sound.remaining.clear();
        sound.starting = None;
        sound.turn += 1;
        let turn = sound.turn;
        let paused = switching && sound.paused && sound.problem.is_empty();
        sound.loaded = false;
        sound.paused = paused;
        sound.heard &= switching;
        sound.lossless = false;
        sound.again = from.filter(|_| !switching).map(|_| Instant::now());
        sound.problem.clear();
        sound.state = State {
            paused,
            waiting: true,
            duration: song.seconds,
            position: from.unwrap_or_default(),
            ..State::default()
        };
        if let Some(speaker) = &mut sound.speaker {
            speaker.stop();
        }
        let known = sound.ahead.take().filter(|(id, _)| *id == song.id && from.is_none()).and_then(|(_, link)| link);
        let known =
            if selected.is_some() { None } else { self.music.offline.link(&song.id).map(Ready::direct).or(known) };
        let place = self.music.kept.places.get(&song.id).map_or(0.0, |place| (place.seconds - 3.0).max(0.0));
        let start = from.unwrap_or(place);
        self.music.sound.beat.start(TimerMode::Repeated, Duration::from_millis(250), || {
            with(|app| {
                app.music_beat();
                #[cfg(not(target_os = "android"))]
                app.tell_desktop();
            });
        });
        self.ui_tunes(|tunes| tunes.set_cache_status("".into()));
        self.show_song();
        if let Some(link) = known {
            return self.sound_arrived(turn, start, Ok(link));
        }
        let link = self.link_to(song, selected);
        self.spawn_music(move |reply| async move {
            let link = link.await;
            reply.post(move |app| app.sound_arrived(turn, start, link));
        });
    }

    fn sound_arrived(&mut self, turn: u64, start: f64, link: Result<Ready>) {
        if self.music.sound.turn != turn {
            return;
        }
        if self.music.sound.held_of.0 != crate::debrid::accounts(&self.store.data.settings) {
            self.finder();
            return;
        }
        let Ready { link: url, lossless, remaining, retry } = match link {
            Ok(heard) => heard,
            Err(error) => return self.song_failed(&error.to_string()),
        };
        if self.music.sound.speaker.is_none() {
            match Speaker::new() {
                Ok(speaker) => self.music.sound.speaker = Some(speaker),
                Err(error) => {
                    self.music.sound.problem = error.to_string();
                    return self.toast(&error.to_string());
                }
            }
        }
        let Some(song) = self.music.queue.now() else { return };
        let speed = if song.kind == Kind::Spoken { self.music.kept.speed } else { 100 };
        let live = song.kind == Kind::Station;
        let order = Order {
            url,
            start: if live { 0.0 } else { start },
            speed: f64::from(speed) / 100.0,
            volume: self.music.kept.volume,
            live,
            title: song.title.clone(),
            artist: song.artist.clone(),
            art: song.art.clone().unwrap_or_default(),
        };
        let sound = &mut self.music.sound;
        if let Some(speaker) = &mut sound.speaker {
            speaker.tune(&self.store.data.settings);
            speaker.play(&order);
            speaker.set_paused(sound.paused);
        }
        sound.loaded = true;
        sound.remaining = remaining;
        let cached = matches!(retry.as_ref().map(|copy| &copy.sound), Some(Sound::Cloud(place)) if place.starts_with("TorBox:webdl/"));
        sound.retry = retry;
        sound.cache_checked = false;
        sound.starting = Some(Instant::now());
        self.ui_tunes(|tunes| {
            tunes.set_lossless(lossless);
            tunes.set_cache_status(if cached { "TorBox · Playing" } else { "" }.into());
        });
        self.music.sound.lossless = lossless;
    }

    pub(super) fn song_failed(&mut self, error: &str) {
        // Without a loudspeaker no other song would play either.
        let deaf = error.contains("audio output") || error.contains("audio device");
        // An add-on's address can run out. Without the one that is remembered, everybody is asked again.
        let remembered = self.music.queue.now().map(|song| song.id.clone());
        let forgotten = remembered.and_then(|song| self.music.known.remove(&song)).flatten().is_some();
        let track = self.music.queue.now().filter(|song| song.kind == Kind::Song).cloned();
        if !deaf && let Some(Sound::Cloud(place)) = self.music.sound.retry.as_ref().map(|copy| &copy.sound) {
            self.music.cache.invalidate(place);
        }
        if !deaf && track.is_some() && !self.music.sound.remaining.is_empty() {
            let finder = self.finder();
            let sound = &mut self.music.sound;
            sound.turn += 1;
            let turn = sound.turn;
            let from = sound.state.position.max(0.0);
            let remaining = std::mem::take(&mut sound.remaining);
            sound.loaded = false;
            sound.starting = None;
            sound.state.waiting = true;
            if let Some(speaker) = &mut sound.speaker {
                speaker.stop();
            }
            let cache = self.music.cache.clone();
            self.spawn_music(move |reply| async move {
                let answer = finder.resolve_next(remaining, &cache).await;
                reply.post(move |app| app.sound_arrived(turn, from, answer));
            });
            return;
        }
        if self.try_again() {
            return;
        }
        // Songs already tried the fresh, verified copies above. Do not start an unguarded lookup.
        if forgotten && !deaf && track.is_none() {
            let paused = self.music.sound.paused;
            self.start_song(None);
            if paused {
                self.pause_music(true);
            }
            return;
        }
        let sound = &mut self.music.sound;
        // It can also fail while it stands ready, such as after the sleep timer. The next one waits then too.
        let paused = sound.paused;
        let error = match error {
            _ if deaf => "This device has no sound output that works",
            // What mpv says when an address leads nowhere.
            "loading failed" | "unrecognized file format" => "This one can't be loaded now",
            error => error,
        };
        sound.skipped = if deaf { MOST_SKIPPED } else { sound.skipped + 1 };
        // A queue advance would silently substitute a different song for the listener's choice.
        let next = self.music.queue.following(false).filter(|next| track.is_none() && *next != self.music.queue.at);
        match next {
            Some(next) if self.music.sound.skipped < MOST_SKIPPED => {
                self.toast(&format!("Skipped: {error}"));
                self.music.queue.at = next;
                self.start_song(None);
                if paused {
                    self.pause_music(true);
                }
                self.show_queue();
            }
            _ => {
                let duration = self.music.queue.now().map_or(0.0, |song| song.seconds);
                let sound = &mut self.music.sound;
                sound.turn += 1;
                (sound.loaded, sound.paused) = (false, true);
                sound.state = State { paused: true, duration, ..State::default() };
                sound.problem = error.to_owned();
                if let Some(speaker) = &mut sound.speaker {
                    speaker.stop();
                }
                // The full view and the desktop's bar say it themselves.
                if self.tv && self.screen != crate::Screen::Song {
                    self.toast(error);
                }
                self.show_song();
                if let Some(track) = track.filter(|_| {
                    !deaf
                        && !paused
                        && self.menu.is_none()
                        && matches!(self.screen, crate::Screen::Song | crate::Screen::Music)
                }) {
                    self.choose_music_source(track);
                }
            }
        }
    }

    /// A link that ran out, or a connection that broke, deserves another try from there.
    fn try_again(&mut self) -> bool {
        let sound = &self.music.sound;
        let (position, paused) = (sound.state.position, sound.paused);
        if !sound.loaded || position <= 5.0 || sound.again.is_some() {
            return false;
        }
        self.start_song(Some(position));
        if paused {
            self.pause_music(true);
        }
        true
    }

    fn music_beat(&mut self) {
        let sound = &mut self.music.sound;
        if let Some(speaker) = &mut sound.speaker {
            for command in speaker.take_commands() {
                super::Reply(Arc::downgrade(&self.music.jobs.token)).post(move |app| app.sound_command(command));
            }
        }
        if let Some(Sleep::At(when)) = sound.sleep
            && when <= Instant::now()
        {
            sound.sleep = None;
            self.pause_music(true);
        }
        let sound = &mut self.music.sound;
        if sound.loaded
            && let Some(speaker) = &mut sound.speaker
        {
            let mut state = speaker.state();
            state.paused = sound.paused;
            let ended = state.ended;
            let error = state.error.take();
            if state.duration <= 0.0 {
                state.duration = sound.state.duration;
            }
            if !sound.paused && state.waiting {
                let since = sound.starting.get_or_insert_with(Instant::now);
                if since.elapsed() >= Duration::from_secs(16) {
                    return self.song_failed("This one can't be loaded now");
                }
            } else {
                sound.starting = None;
            }
            sound.state = state;
            if let Some(error) = error {
                return self.song_failed(&error);
            }
            if ended {
                return self.song_ended();
            }
            self.watch_song();
        }
        self.follow_lyrics();
        self.show_time();
        self.quiet_down();
    }

    /// What has to happen at certain points of a song.
    fn watch_song(&mut self) {
        let Some(song) = self.music.queue.now() else { return };
        let sound = &mut self.music.sound;
        let (position, duration) = (sound.state.position, sound.state.duration);
        if position > 1.0 {
            sound.skipped = 0;
        }
        if !sound.paused && sound.again.is_some_and(|again| again.elapsed() > STEADY) {
            sound.again = None;
        }
        if position > 8.0 && !sound.heard {
            sound.heard = true;
            self.music.kept.heard(song);
            self.music.kept.save();
        }
        let keep_place = song.kind == Kind::Spoken && !sound.paused && sound.kept_at.elapsed() > KEEP_EVERY;
        if !sound.cache_checked && !sound.paused && !sound.state.waiting && position > 0.0 {
            sound.cache_checked = true;
            if let Some(track) = sound.retry.as_ref().filter(|track| track.id.starts_with(super::discover::PREFIX)) {
                let track = track.clone();
                self.cache_discover(track, false);
            }
        }
        if keep_place {
            self.keep_place();
        }
        let near = duration > 0.0 && duration - position < AHEAD;
        if near && self.music.sound.ahead.is_none() {
            self.look_for_next();
        }
    }

    /// Finds the next song's address early, so that it starts without a wait.
    fn look_for_next(&mut self) {
        let next = self.music.queue.following(true).and_then(|at| self.music.queue.songs.get(at)).cloned();
        let Some(next) = next else { return };
        self.music.sound.ahead = Some((next.id.clone(), None));
        if self.music.offline.link(&next.id).is_some() {
            return;
        }
        let turn = self.music.sound.turn;
        let link = self.link_to(next.clone(), None);
        self.spawn_music(move |reply| async move {
            let link = link.await.ok();
            reply.post(move |app| {
                if app.music.sound.turn == turn
                    && let Some((id, slot)) = &mut app.music.sound.ahead
                    && *id == next.id
                {
                    *slot = link;
                }
            });
        });
    }

    fn song_ended(&mut self) {
        self.keep_place();
        let state = &self.music.sound.state;
        let cut = self.music.queue.now().is_some_and(|song| is_cut(song.kind, state.position, state.duration));
        if cut && self.music.queue.now().is_some_and(|song| song.kind == Kind::Song) {
            return self.song_failed("This one can't be loaded now");
        }
        if cut && self.try_again() {
            return;
        }
        if self.on_station() {
            return self.song_failed("This station stopped");
        }
        if self.music.sound.sleep == Some(Sleep::EndOfSong) {
            self.music.sound.sleep = None;
            return self.wait_at_next();
        }
        match self.music.queue.following(true) {
            Some(next) => {
                self.music.queue.at = next;
                self.start_song(None);
                self.show_queue();
            }
            None => {
                // Nobody chose this end, so a song that is still looked for may come.
                let choice = self.music.choice;
                self.stop_music();
                self.music.choice = choice;
            }
        }
    }

    /// Stands ready at the song that would be next.
    fn wait_at_next(&mut self) {
        match self.music.queue.following(false) {
            Some(next) => {
                self.music.queue.at = next;
                self.start_song(None);
                self.pause_music(true);
                self.show_queue();
            }
            None => self.stop_music(),
        }
    }

    /// Keeps how far a podcast or a book was heard.
    pub fn keep_place(&mut self) {
        let sound = &mut self.music.sound;
        sound.kept_at = Instant::now();
        if !sound.loaded || sound.state.position <= 0.0 {
            return;
        }
        let (position, duration) = (sound.state.position, sound.state.duration);
        if let Some(song) = self.music.queue.now().filter(|song| song.kind == Kind::Spoken) {
            self.music.kept.mark(song, position, duration);
            self.music.kept.save();
        }
    }

    pub fn stop_music(&mut self) {
        self.keep_place();
        self.music.choice += 1;
        let sound = &mut self.music.sound;
        sound.turn += 1;
        sound.beat.stop();
        sound.ahead = None;
        sound.remaining.clear();
        sound.retry = None;
        self.music.selected = None;
        (sound.loaded, sound.paused, sound.sleep) = (false, false, None);
        // Dropping it gives the sound device back.
        sound.speaker = None;
        sound.state = State::default();
        self.music.queue.songs.clear();
        self.music.queue.at = 0;
        #[cfg(not(target_os = "android"))]
        if self.playing.is_none() {
            self.desktop = None;
        }
        self.close_now_playing();
        self.show_song();
        self.show_queue();
    }

    /// Closes the app. On Android TV it only makes way while a song plays.
    pub fn leave_app(&mut self) {
        #[cfg(target_os = "android")]
        if self.has_music() && !self.music.sound.paused && crate::android::hide().is_ok() {
            return;
        }
        let _ = slint::quit_event_loop();
    }

    // Buttons

    pub fn has_music(&self) -> bool {
        !self.music.queue.songs.is_empty()
    }

    pub fn pause_music(&mut self, paused: bool) {
        if !self.has_music() {
            return;
        }
        let sound = &mut self.music.sound;
        // After a problem, play means to try again.
        if !paused && !sound.problem.is_empty() {
            sound.skipped = 0;
            return self.start_song(None);
        }
        (sound.paused, sound.state.paused) = (paused, paused);
        if let Some(speaker) = &sound.speaker {
            speaker.set_paused(paused);
        }
        if paused {
            self.keep_place();
        }
        self.show_song();
    }

    pub fn toggle_music(&mut self) {
        self.pause_music(!self.music.sound.paused);
    }

    /// Another song of the queue, by a button.
    pub fn play_at(&mut self, at: usize) {
        if at >= self.music.queue.songs.len() {
            return;
        }
        self.keep_place();
        self.music.choice += 1;
        self.music.queue.at = at;
        self.music.sound.skipped = 0;
        self.start_song(None);
        self.show_queue();
    }

    pub fn next_song(&mut self) {
        if let Some(next) = self.music.queue.following(false) {
            self.play_at(next);
        }
    }

    pub fn previous_song(&mut self) {
        let again = self.music.sound.state.position > AGAIN && !self.on_station();
        if again || self.music.queue.at == 0 {
            return self.seek_music(0.0);
        }
        self.play_at(self.music.queue.at - 1);
    }

    pub fn on_station(&self) -> bool {
        self.music.queue.now().is_some_and(|song| song.kind == Kind::Station)
    }

    /// Whether the lyrics stand where the queue would be.
    pub fn shows_lyrics(&self) -> bool {
        let playing = self.music.queue.now().is_some_and(|song| song.id == self.music.words.0);
        playing
            && !self.music.kept.without_lyrics
            && !self.music.words.1.is_empty()
            && (self.music.words.1.timed || self.music.plain_words_for.as_deref() == Some(self.music.words.0.as_str()))
    }

    /// Shows the line that is sung, and looks for the words of a new song. Only while somebody can see them.
    pub fn follow_lyrics(&mut self) {
        if self.screen != crate::Screen::Song {
            return;
        }
        let wanted = !self.music.kept.without_lyrics;
        let sound = &self.music.sound;
        let Some(song) = self.music.queue.now() else { return };
        if self.music.plain_words_for.as_ref().is_some_and(|id| id != &song.id) {
            self.music.plain_words_for = None;
        }
        if self.music.words.0 != song.id {
            let heard = sound.loaded && sound.state.position > 0.0;
            let song = song.clone();
            self.ui_tunes(|tunes| {
                tunes.set_lyrics_wanted(wanted);
                tunes.set_lyrics(Default::default());
                tunes.set_lyrics_missing(!lyrics::may_have(&song));
            });
            // What stands in the file is known once it plays.
            if wanted && heard {
                self.look_for_lyrics(song);
            }
            return;
        }
        let wanted = wanted && (self.music.words.1.is_empty() || self.shows_lyrics());
        let at = self.music.words.1.at(sound.state.position).map_or(-1, |line| line as i32);
        self.ui_tunes(|tunes| {
            tunes.set_lyrics_wanted(wanted);
            if tunes.get_lyrics_at() != at {
                tunes.set_lyrics_at(at);
            }
        });
    }

    fn look_for_lyrics(&mut self, mut song: Song) {
        self.music.words = (song.id.clone(), Default::default());
        let written = self.music.sound.speaker.as_ref().and_then(Speaker::lyrics);
        let written = written.map(|text| lyrics::Lyrics::read(&text)).filter(|words| !words.is_empty());
        if written.as_ref().is_some_and(|words| words.timed) || !lyrics::may_have(&song) {
            return self.lyrics_arrived(&song.id, written);
        }
        if song.seconds <= 0.0 {
            song.seconds = self.music.sound.state.duration;
        }
        let client = self.client.clone();
        self.spawn_music(move |reply| async move {
            // Words that follow the song are better than the file's plain ones.
            let found = lyrics::look(&client, &song).await;
            let words = match (found, written) {
                (Some(found), Some(written)) => Some(if found.timed { found } else { written }),
                (found, written) => found.or(written),
            };
            reply.post(move |app| app.lyrics_arrived(&song.id, words));
        });
    }

    fn lyrics_arrived(&mut self, song: &str, words: Option<lyrics::Lyrics>) {
        if self.music.words.0 != song {
            return;
        }
        let words = words.unwrap_or_default();
        let lines: Vec<slint::SharedString> = words.lines.iter().map(|line| line.text.as_str().into()).collect();
        self.ui_tunes(|tunes| {
            tunes.set_lyrics_at(-1);
            tunes.set_lyrics_timed(words.timed);
            tunes.set_lyrics_missing(lines.is_empty());
            tunes.set_lyrics(crate::app::model(lines));
        });
        self.music.words.1 = words;
        if self.zone == 12 && self.screen == crate::Screen::Song && self.shows_lyrics() {
            (self.zone, self.col) = (10, 0);
            self.show_focus();
        }
        self.follow_lyrics();
    }

    /// Goes to where a line is sung.
    pub fn sing_from(&mut self, line: usize) {
        if let Some(line) = self.music.words.1.lines.get(line).filter(|_| self.music.words.1.timed) {
            self.seek_music(line.at);
        }
    }

    pub fn seek_music(&mut self, to: f64) {
        let sound = &mut self.music.sound;
        if !sound.loaded || sound.state.duration <= 0.0 {
            return;
        }
        let to = to.clamp(0.0, (sound.state.duration - 1.0).max(0.0));
        sound.state.position = to;
        if let Some(speaker) = &sound.speaker {
            speaker.seek(to);
        }
        self.show_time();
    }

    pub fn seek_music_by(&mut self, by: f64) {
        self.seek_music(self.music.sound.state.position + by);
    }

    pub fn set_music_speed(&mut self, percent: u32) {
        self.music.kept.speed = percent;
        self.music.kept.save();
        let spoken = self.music.queue.now().is_some_and(|song| song.kind == Kind::Spoken);
        if let Some(speaker) = self.music.sound.speaker.as_ref().filter(|_| spoken) {
            speaker.set_speed(f64::from(percent) / 100.0);
        }
        self.show_song();
    }

    pub fn set_music_volume(&mut self, percent: f64) {
        self.music.kept.volume = percent.clamp(0.0, 100.0).round() as u32;
        let volume = self.music.kept.volume;
        if let Some(speaker) = &self.music.sound.speaker {
            speaker.set_volume(volume);
        }
        self.ui_tunes(|tunes| tunes.set_volume(volume as i32));
    }

    /// What the system's own controls ask for, such as the buttons of a headset.
    #[cfg_attr(not(target_os = "android"), allow(unused))]
    pub fn sound_command(&mut self, command: super::speaker::Command) {
        use super::speaker::Command;
        match command {
            Command::Next => self.next_song(),
            Command::Previous => self.previous_song(),
            Command::Paused(paused) => self.pause_music(paused),
            Command::Stop => self.stop_music(),
        }
    }

    // What the screens show of it

    pub fn ui_tunes<T>(&self, change: impl FnOnce(Tunes) -> T) -> Option<T> {
        use slint::ComponentHandle;
        self.window.upgrade().map(|window| change(window.global::<Tunes>()))
    }

    pub fn show_song(&mut self) {
        let song = self.music.queue.now().cloned();
        let Some(song) = song else {
            self.ui_tunes(|tunes| tunes.set_on(false));
            return;
        };
        self.forget_places(|place| *place == Place::Cover);
        let sound = &self.music.sound;
        let (paused, problem, lossless) = (sound.paused, sound.problem.clone(), sound.lossless);
        let sleep = match sound.sleep {
            Some(Sleep::At(when)) => {
                format!("{} min", when.saturating_duration_since(Instant::now()).as_secs().div_ceil(60).max(1))
            }
            Some(Sleep::EndOfSong) => "End of song".to_owned(),
            None => String::new(),
        };
        let kept = &self.music.kept;
        let (saved, volume) = (kept.has(&song), kept.volume as i32);
        let speed = format!("{}×", f64::from(kept.speed) / 100.0);
        let (shuffle, repeat) = (self.music.queue.shuffle, self.music.queue.repeat);
        let changed = self.music.shown != song.id;
        self.music.shown.clone_from(&song.id);
        self.ui_tunes(|tunes| {
            tunes.set_on(true);
            tunes.set_title(song.title.as_str().into());
            tunes.set_by(song.artist.as_str().into());
            tunes.set_from(song.album.as_str().into());
            tunes.set_paused(paused);
            tunes.set_problem(problem.into());
            tunes.set_live(song.kind == Kind::Station);
            tunes.set_spoken(song.kind == Kind::Spoken);
            tunes.set_saved(saved);
            tunes.set_lossless(lossless);
            tunes.set_volume(volume);
            tunes.set_speed(speed.into());
            tunes.set_sleep(sleep.into());
            tunes.set_shuffle(shuffle);
            tunes.set_repeat(match repeat {
                Repeat::Off => 0,
                Repeat::All => 1,
                Repeat::One => 2,
            });
            if changed {
                tunes.set_has_cover(false);
                tunes.set_song_turn(tunes.get_song_turn() + 1);
            }
        });
        if let Some(art) = &song.art {
            self.picture((art.clone(), Shape::Cover), Place::Cover, true);
        }
        self.show_tools();
        self.show_time();
        if changed && self.screen == crate::Screen::Song {
            self.now_playing_scene();
        }
    }

    pub fn show_time(&mut self) {
        if self.music.queue.songs.is_empty() {
            return;
        }
        let sound = &self.music.sound;
        let state = &sound.state;
        let live = self.on_station();
        let share = if state.duration > 0.0 { (state.position / state.duration) as f32 } else { 0.0 };
        let waiting = sound.problem.is_empty() && !sound.paused && (!sound.loaded || state.waiting);
        let time = clock(state.position);
        let left =
            if live { "Live".to_owned() } else { format!("−{}", clock((state.duration - state.position).max(0.0))) };
        // Stations say what they play.
        let line =
            if live { sound.speaker.as_ref().and_then(Speaker::now_on_air).unwrap_or_default() } else { String::new() };
        self.ui_tunes(|tunes| {
            tunes.set_share(share.clamp(0.0, 1.0));
            if tunes.get_time() != time.as_str() {
                tunes.set_time(time.into());
            }
            // The next song can start at the same second with another length.
            if tunes.get_left() != left.as_str() {
                tunes.set_left(left.into());
            }
            if tunes.get_waiting() != waiting {
                tunes.set_waiting(waiting);
            }
            if tunes.get_line() != line.as_str() {
                tunes.set_line(line.into());
            }
        });
    }

    /// Saves the song that plays, or takes it away.
    pub fn toggle_song_saved(&mut self) {
        let Some(song) = self.music.queue.now().cloned() else { return };
        self.toggle_kept(&Entry::Song(song));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_changed_account_retires_pending_links_and_allows_an_explicit_retry() {
        let mut playing = Playing::default();
        let previous = playing.turn;
        playing.state.waiting = true;
        playing.ahead = Some(("next".into(), None));
        playing.remaining.push_back(Song::default());
        playing.retry = Some(Song::default());
        assert!(playing.retire_requests());
        assert_ne!(playing.turn, previous);
        assert!(playing.ahead.is_none() && playing.remaining.is_empty() && playing.retry.is_none());
        assert!(playing.paused && !playing.state.waiting && !playing.problem.is_empty());
    }

    #[test]
    fn a_break_is_not_the_end() {
        assert!(is_cut(Kind::Station, 900.0, 0.0));
        assert!(is_cut(Kind::Spoken, 600.0, 3600.0));
        assert!(!is_cut(Kind::Spoken, 3590.0, 3600.0));
        // The length that a list tells can be a little off, or missing.
        assert!(!is_cut(Kind::Song, 200.0, 215.0));
        assert!(!is_cut(Kind::Song, 200.0, 0.0));
    }
}
