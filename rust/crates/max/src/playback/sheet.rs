//! The list of streams for a video: asking the add-ons, sorting, narrowing and choosing.

use std::collections::HashSet;
use std::time::{Duration, Instant};

use nuvio_core::streams::Stream;

use super::ahead::or_ask;
use super::{episode_line, torrent_request};
use crate::app::{App, post, texts};
use crate::input::{Press, follow};
use crate::ranking::{self, Facts, Order};
use crate::renew::renew;
use crate::sound::Sound;
use crate::store::now;
use crate::titles::Episode;
use crate::{Screen, StreamRow, debrid, sources};

/// How long choosing by itself waits for slow add-ons.
const PICK_AFTER: Duration = Duration::from_secs(7);
/// How long the others still have once a stream is there that they could hardly beat.
const PICK_SOON: Duration = Duration::from_millis(900);
/// The same when the best one is good, but others may still have it better.
const PICK_GOOD: Duration = Duration::from_millis(2500);
/// The same when others may still have it in 4K, for a screen that shows the difference.
const PICK_FOR_4K: Duration = Duration::from_secs(4);
/// The least that is waited where the add-ons were asked ahead: for answers that are here and come one by one, and
/// without a good stream.
const PICK_NOW: Duration = Duration::from_millis(150);
const PICK_LAST: Duration = Duration::from_secs(1);
/// How long a debrid service may think about which torrents are ready before the app chooses without it.
const CHECKS: Duration = Duration::from_secs(2);

/// How long to wait on for a better stream than one with this many lines. `most` is the best quality that is wanted, 0
/// for any. `same` means that it is of the release the last episode was from, or that there was none.
fn patience(lines: u32, most: u32, same: bool, shows_4k: bool) -> Option<Duration> {
    let wanted = if most == 0 { 2160 } else { most };
    match lines {
        _ if lines >= wanted && same => Some(PICK_SOON),
        _ if lines < wanted.min(1080) => None,
        _ if lines < 2160 && wanted >= 2160 && shows_4k => Some(PICK_FOR_4K),
        _ => Some(PICK_GOOD),
    }
}

/// How many streams may fail before it asks the viewer.
const MOST_TRIED: usize = 3;

/// The list of streams for one video.
pub struct Sheet {
    pub episode: Option<Episode>,
    /// Where to begin, or where it was left.
    pub from: Option<f64>,
    /// The app chose what plays, so it may also choose another.
    alone: bool,
    /// What didn't play or broke off.
    failed: Vec<Stream>,
    found: Vec<(Stream, Facts)>,
    pending: usize,
    filter: Option<String>,
    filters: Vec<String>,
    order: Order,
    /// Only this many lines, or 0 for all.
    lines: u32,
    /// Typed over the list.
    query: String,
    /// What the list shows, as indexes into `found`.
    shown: Vec<usize>,
    scroll: usize,
    /// Choose without asking: the previous episode's group of streams is preferred when there is one.
    pick: Option<Option<String>>,
    /// How long the add-ons were asked before this list opened.
    head_start: Duration,
    /// How many questions to debrid services are open.
    checks: usize,
    /// When the last of them was asked.
    checked_at: Instant,
    /// The time for finding a better stream is over.
    due: bool,
    /// Pressed once on a torrent while torrents are off.
    asked_torrent: bool,
    /// Torrents a debrid service was asked about, and the ones it holds.
    checked: HashSet<String>,
    held: HashSet<String>,
    /// Every service answered, so the others aren't held.
    sure: bool,
    /// Keep the chosen stream on this device instead of playing it.
    keep: bool,
    /// Larger files may stop to load on this connection. 0 when that isn't known.
    most_bytes: u64,
}

/// The buttons over the list of streams.
#[derive(Debug, Clone, PartialEq)]
enum Chip {
    Order,
    Quality,
    All,
    From(String),
    Keep,
}

impl Sheet {
    fn chips(&self) -> Vec<Chip> {
        let mut chips = Vec::new();
        if self.found.len() > 1 {
            chips.push(Chip::Order);
        }
        if self.lines > 0 || self.qualities().len() > 1 {
            chips.push(Chip::Quality);
        }
        if self.filters.len() > 1 {
            chips.push(Chip::All);
            chips.extend(self.filters.iter().cloned().map(Chip::From));
        }
        chips.push(Chip::Keep);
        chips
    }

    /// What there is, the sharpest first.
    fn qualities(&self) -> Vec<u32> {
        let mut lines: Vec<u32> = self.found.iter().map(|(_, facts)| facts.lines).filter(|lines| *lines > 0).collect();
        lines.sort_unstable_by(|a, b| b.cmp(a));
        lines.dedup();
        lines
    }

    fn next_quality(&self) -> u32 {
        let all = self.qualities();
        match all.iter().position(|lines| *lines == self.lines) {
            Some(at) => all.get(at + 1).copied().unwrap_or(0),
            None => all.first().copied().unwrap_or(0),
        }
    }

    fn filter(&mut self) {
        let wanted = |(stream, facts): &(Stream, Facts)| {
            self.filter.as_ref().is_none_or(|name| *name == stream.addon_name)
                && (self.lines == 0 || self.lines == facts.lines)
                && ranking::mentions(stream, facts, &self.query)
        };
        self.shown = (0..self.found.len()).filter(|index| wanted(&self.found[*index])).collect();
        if self.order != Order::Best {
            self.order.apply(&mut self.shown, &self.found);
        }
    }
}

impl App {
    /// Plays a film, or the episode to continue with.
    pub fn play_title(&mut self, start_over: bool) {
        let episode = self.details.as_ref().and_then(|details| self.resume_episode(details)).cloned();
        self.open_sheet(episode, start_over);
    }

    pub fn open_sheet(&mut self, episode: Option<Episode>, start_over: bool) {
        let video = episode.as_ref().map_or(&self.title.id, |episode| &episode.id).clone();
        if self.play_kept(&video, start_over) {
            return;
        }
        let pick = self.store.data.settings.auto_pick.then_some(None);
        self.show_streams(episode, start_over, pick);
    }

    /// Plays the best stream, one of `group` if there is one, unless the viewer wants to choose.
    pub fn open_sheet_like(&mut self, episode: Option<Episode>, group: Option<String>) {
        let video = episode.as_ref().map_or(&self.title.id, |episode| &episode.id).clone();
        if !self.play_kept(&video, false) {
            let pick = self.store.data.settings.auto_pick.then_some(group);
            self.show_streams(episode, false, pick);
        }
    }

    /// Shows the streams to keep one of them on this device.
    pub fn open_downloads_sheet(&mut self, episode: Option<Episode>) {
        self.show_streams(episode, false, None);
        self.keep_instead();
    }

    fn keep_instead(&mut self) {
        if let Some(sheet) = &mut self.sheet {
            sheet.keep = !sheet.keep;
            self.show_sheet();
        }
    }

    pub fn show_streams(&mut self, episode: Option<Episode>, start_over: bool, pick: Option<Option<String>>) {
        self.find_streams(episode, start_over, pick);
        (self.zone, self.row, self.col) = (11, 0, 0);
        self.show_sheet();
        self.show_focus();
    }

    pub fn find_streams(&mut self, episode: Option<Episode>, start_over: bool, pick: Option<Option<String>>) {
        let kind = self.title.kind.clone();
        let video = episode.as_ref().map_or_else(|| self.title.id.clone(), |episode| episode.id.clone());
        let asked: Vec<_> = self
            .sources
            .iter()
            .filter(|source| source.manifest.supports_resource("stream", &kind, &video))
            .cloned()
            .collect();
        self.sheet_turn += 1;
        let turn = self.sheet_turn;
        let head_start = self.ahead.age(&video);
        self.sheet = Some(Sheet {
            episode,
            from: start_over.then_some(0.0),
            alone: false,
            failed: Vec::new(),
            found: Vec::new(),
            pending: asked.len(),
            filter: None,
            filters: Vec::new(),
            order: if self.store.data.settings.sort_by_size { Order::Largest } else { Order::Best },
            lines: 0,
            query: String::new(),
            shown: Vec::new(),
            scroll: 0,
            pick: pick.clone(),
            head_start,
            checks: 0,
            checked_at: Instant::now(),
            due: false,
            asked_torrent: false,
            checked: HashSet::new(),
            held: HashSet::new(),
            sure: true,
            keep: false,
            most_bytes: 0,
        });
        for (place, source) in asked.into_iter().enumerate() {
            let (client, kind, video) = (self.client.clone(), kind.clone(), video.clone());
            let early = self.ahead.streams(&video, &source.manifest.transport_url);
            self.spawn(async move {
                let streams = or_ask(early, sources::streams(&client, &source, &kind, &video)).await;
                post(move |app| app.streams_arrived(turn, place, streams));
            });
        }
        if pick.is_some() {
            self.spawn(async move {
                tokio::time::sleep(PICK_AFTER.saturating_sub(head_start).max(PICK_LAST)).await;
                post(move |app| app.pick_stream(turn, true));
            });
            if self.sheet.as_ref().is_some_and(|sheet| sheet.pending == 0) {
                post(move |app| app.pick_stream(turn, true));
            }
        }
    }

    fn streams_arrived(&mut self, turn: u64, place: usize, streams: Vec<Stream>) {
        let settings = self.store.data.settings.clone();
        let screen = self.wanted_hdr();
        let visible = self.compact_stream_rows();
        let Some(sheet) = self.sheet.as_mut().filter(|_| self.sheet_turn == turn) else { return };
        // Keep the focus on the stream or button it is on while others arrive around it.
        let focused = (self.zone == 11 && self.row > 0)
            .then(|| sheet.shown.get(self.row).map(|index| sheet.found[*index].0.clone()))
            .flatten();
        let remember = self.zone == 10 || (visible.is_some() && self.zone == 11 && self.col > 0);
        let button = remember.then(|| sheet.chips().get(self.col).cloned()).flatten();
        sheet.pending = sheet.pending.saturating_sub(1);
        sheet.found.extend(streams.into_iter().filter(playable).enumerate().map(|(at, stream)| {
            let facts = Facts { place: (place, at), ..Facts::read(&stream) };
            (stream, facts)
        }));
        let accounts = debrid::accounts(&settings);
        if !accounts.is_empty() {
            let hashes = sheet.found.iter().filter_map(|(stream, _)| torrent_hash(stream));
            let new: Vec<String> = hashes.filter(|hash| sheet.checked.insert(hash.clone())).collect();
            if !new.is_empty() {
                sheet.pending += 1;
                sheet.checks += 1;
                sheet.checked_at = Instant::now();
                self.runtime.spawn(async move {
                    tokio::time::sleep(CHECKS).await;
                    // It is too slow to be waited for.
                    post(move |app| app.pick_when_due(turn));
                });
                let client = self.client.clone();
                self.runtime.spawn(async move {
                    let (held, sure) = debrid::ready(&client, &accounts, &new).await;
                    post(move |app| {
                        if let Some(sheet) = app.sheet.as_mut().filter(|_| app.sheet_turn == turn) {
                            sheet.held.extend(held);
                            sheet.sure &= sure;
                            sheet.checks = sheet.checks.saturating_sub(1);
                            app.streams_arrived(turn, 0, Vec::new());
                        }
                    });
                });
            }
        }
        for (stream, facts) in &mut sheet.found {
            facts.cached |= torrent_hash(stream).is_some_and(|hash| sheet.held.contains(&hash));
        }
        let most = u64::from(settings.max_size) << 30;
        sheet.found.retain(|(_, facts)| !(settings.hide_poor && facts.poor) && (most == 0 || facts.bytes <= most));
        let speed = if settings.fit_speed { self.store.data.speed } else { 0.0 };
        sheet.most_bytes = ranking::fitting(speed, &self.title.runtime);
        ranking::sort(&mut sheet.found, settings.max_quality, sheet.most_bytes, screen);
        if settings.sort_by_size {
            sheet
                .found
                .sort_by_key(|(stream, facts)| (facts.poor, stream.opens_externally(), std::cmp::Reverse(facts.bytes)));
        }
        let video = sheet.episode.as_ref().map_or(&self.title.id, |episode| &episode.id);
        crate::failures::last(&mut sheet.found, &self.store.data.failures, video, now());
        let mut names: Vec<String> = Vec::new();
        for (stream, _) in &sheet.found {
            if !names.contains(&stream.addon_name) {
                names.push(stream.addon_name.clone());
            }
        }
        names.sort();
        sheet.filters = names;
        self.filter_sheet();
        if let (Some(focused), Some(sheet)) = (focused, &mut self.sheet) {
            self.row = sheet.shown.iter().position(|index| sheet.found[*index].0 == focused).unwrap_or(0);
            // A late answer may move the chosen stream beyond either edge of the TV list.
            if self.tv
                && let Some(shown) = visible
            {
                sheet.scroll = follow(sheet.scroll, self.row, shown).min(sheet.shown.len().saturating_sub(shown));
            }
        }
        if let (Some(button), Some(sheet)) = (button, &self.sheet) {
            self.col = sheet.chips().iter().position(|chip| *chip == button).unwrap_or(0);
        }
        self.show_sheet();
        self.show_focus();
        self.pick_stream(turn, false);
        if self.sheet.as_ref().is_some_and(|sheet| sheet.checks == 0) {
            self.pick_when_due(turn);
        }
        if let Some(patience) = self.patience() {
            self.spawn(async move {
                tokio::time::sleep(patience).await;
                post(move |app| {
                    let Some(sheet) = app.sheet.as_mut().filter(|_| app.sheet_turn == turn) else { return };
                    // A debrid service may have a better one ready. It gets a moment to say so.
                    sheet.due = true;
                    if sheet.checks == 0 || sheet.checked_at.elapsed() >= CHECKS {
                        app.pick_when_due(turn);
                    }
                });
            });
        }
    }

    /// Starts the best stream if the time for finding a better one is over.
    fn pick_when_due(&mut self, turn: u64) {
        if self.sheet.as_ref().is_some_and(|sheet| sheet.due) {
            self.pick_stream(turn, true);
        }
    }

    /// Whether a picture in 4K looks better here than one in 1080p. The TV app draws itself in less than the TV shows.
    fn shows_4k(&self) -> bool {
        #[cfg(not(target_os = "android"))]
        if !self.tv {
            let lines = self.window.upgrade().and_then(|window| {
                use slint::ComponentHandle;
                use slint::winit_030::WinitWindowAccessor;
                window.window().with_winit_window(|window| Some(window.current_monitor()?.size().height)).flatten()
            });
            return lines.is_none_or(|lines| lines > 1440);
        }
        true
    }

    /// How long a better stream than the best one so far is still waited for, when the app is to choose. `None` when
    /// nothing is there yet that fits the connection and starts at once.
    fn patience(&self) -> Option<Duration> {
        let sheet = self.sheet.as_ref()?;
        let group = sheet.pick.as_ref()?;
        let best = self.best_stream(group.as_deref(), |_| true)?;
        let facts = sheet.found.iter().find(|(stream, _)| *stream == best).map(|(_, facts)| facts)?;
        let starts = facts.cached || !best.is_unresolved_torrent();
        let fits = sheet.most_bytes == 0 || facts.bytes <= sheet.most_bytes;
        let same = group.is_none() || best.behavior_hints.binge_group == *group;
        let most = self.store.data.settings.max_quality;
        let wait = patience(facts.lines, most, same, self.shows_4k()).filter(|_| starts && fits)?;
        // Those who were asked ahead had their time. Answers that are here already come one by one.
        Some(wait.saturating_sub(sheet.head_start).max(PICK_NOW))
    }

    fn filter_sheet(&mut self) {
        if let Some(sheet) = &mut self.sheet {
            sheet.filter();
        }
    }

    /// Changes what is typed over the list. False when there is no list to search.
    pub fn sheet_type(&mut self, edit: impl FnOnce(&mut String)) -> bool {
        let Some(sheet) = self.sheet.as_mut().filter(|sheet| sheet.pick.is_none()) else { return false };
        let before = sheet.query.clone();
        edit(&mut sheet.query);
        if sheet.query == before {
            return false;
        }
        sheet.scroll = 0;
        sheet.filter();
        (self.zone, self.row, self.col) = (11, 0, 0);
        self.show_sheet();
        self.show_focus();
        true
    }

    /// Starts the best stream by itself, once every add-on answered or the wait is over.
    fn pick_stream(&mut self, turn: u64, waited: bool) {
        let due = |sheet: &&Sheet| self.sheet_turn == turn && (waited || sheet.pending == 0);
        let Some(group) = self.sheet.as_ref().filter(due).and_then(|sheet| sheet.pick.clone()) else { return };
        let best = self.best_stream(group.as_deref(), |_| true);
        if let Some(sheet) = &mut self.sheet {
            (sheet.pick, sheet.alone) = (None, best.is_some());
        }
        match best {
            Some(stream) => self.start(stream),
            None if self.screen == Screen::Player => {
                self.leave_player();
                self.fail("No stream found for the next episode");
            }
            None => self.show_sheet(),
        }
    }

    /// The best one on the list that can start by itself, one of `group` if there is one.
    fn best_stream(&self, group: Option<&str>, wanted: impl Fn(&Stream) -> bool) -> Option<Stream> {
        let settings = &self.store.data.settings;
        let torrents = settings.torrents || !settings.real_debrid_key.is_empty();
        let debrid = !debrid::accounts(settings).is_empty();
        let sheet = self.sheet.as_ref()?;
        let usable = |stream: &Stream, facts: &Facts| {
            !facts.poor
                && !stream.opens_externally()
                && (torrents || !stream.is_unresolved_torrent() || (debrid && facts.cached))
                && wanted(stream)
        };
        best(sheet.found.iter().filter(|(stream, facts)| usable(stream, facts)).map(|(stream, _)| stream), group)
    }

    /// Whether the list is the one that the playing video came from.
    pub(super) fn has_sheet(&self) -> bool {
        let episode = |episode: &Option<Episode>| episode.as_ref().map(|episode| episode.id.clone());
        let playing = self.playing.as_ref().filter(|_| !self.is_live());
        let played = playing.zip(self.sheet.as_ref());
        played.is_some_and(|(playing, sheet)| {
            episode(&playing.episode) == episode(&sheet.episode)
                && sheet.found.iter().any(|(it, _)| *it == playing.stream)
        })
    }

    /// Whether not to wait forever for the first picture. A torrent may need long to find others who have it.
    pub fn may_give_up(&self) -> bool {
        self.playing.as_ref().is_some_and(|playing| !playing.stream.is_unresolved_torrent())
            && self.stream_after().is_some()
    }

    /// What to play if this stream gives up. Only when the app chose it, because someone who chose a stream had
    /// a reason to.
    fn stream_after(&self) -> Option<Stream> {
        let sheet = self.sheet.as_ref().filter(|sheet| sheet.alone && sheet.failed.len() < MOST_TRIED)?;
        if !self.store.data.settings.try_others || !self.has_sheet() {
            return None;
        }
        let playing = &self.playing.as_ref()?.stream;
        self.best_stream(playing.behavior_hints.binge_group.as_deref(), |stream| {
            stream != playing && !sheet.failed.contains(stream)
        })
    }

    /// Goes on with the next best stream where this one gave up. False when there is none to try.
    pub(super) fn another_stream(&mut self) -> bool {
        let Some(next) = self.stream_after() else { return false };
        let (Some(playing), Some(sheet)) = (&self.playing, &mut self.sheet) else { return false };
        let from = if playing.started { playing.state.position - 2.0 } else { playing.request.start };
        sheet.from = Some(from.max(0.0));
        sheet.failed.push(playing.stream.clone());
        self.learn_speed();
        self.keep_position();
        self.toast("That stream stopped working. Trying the next one…");
        self.start(next);
        true
    }

    fn show_sheet(&mut self) {
        if self.screen != Screen::Details {
            return;
        }
        let Some(sheet) = &self.sheet else {
            self.ui(|ui| ui.set_sheet_open(false));
            return;
        };
        if sheet.pick.is_some() {
            // It starts by itself, so there is nothing to read or choose.
            self.ui(|ui| ui.set_sheet_open(false));
            return self.show_loading();
        }
        let title = match &sheet.episode {
            Some(episode) => episode_line(episode),
            None => self.title.name.clone(),
        };
        let title = if sheet.keep { format!("Download {title}") } else { title };
        let video = sheet.episode.as_ref().map_or(&self.title.id, |episode| &episode.id);
        let settings = &self.store.data.settings;
        let debrid = !debrid::accounts(settings).is_empty();
        let known = debrid && sheet.sure && sheet.pending == 0 && !settings.torrents;
        let can_be_saved = |stream: &Stream, facts: &Facts| known && stream.is_unresolved_torrent() && !facts.cached;
        let rows = sheet.shown.iter().map(|index| {
            let (stream, facts) = &sheet.found[*index];
            let lines = |text: &Option<String>| {
                text.iter()
                    .flat_map(|text| text.lines())
                    .map(str::trim)
                    .filter(|line| !line.is_empty())
                    .map(str::to_owned)
                    .collect::<Vec<_>>()
            };
            let mut tags: Vec<String> = facts.tags.iter().map(|tag| (*tag).to_owned()).collect();
            if can_be_saved(stream, facts) {
                tags.push("Not ready. Save it to your cloud".into());
            } else if stream.is_unresolved_torrent() && !facts.cached {
                tags.push(
                    facts.seeds.map_or_else(|| "Torrent".to_owned(), |seeds| format!("Torrent, {seeds} sharing")),
                );
            } else if facts.cached {
                tags.push("Ready".into());
            } else if stream.is_usenet() {
                tags.push("Usenet".into());
            } else if stream.opens_externally() {
                tags.push("Opens in your browser".into());
            }
            if sheet.most_bytes > 0 && facts.bytes > sheet.most_bytes {
                tags.push("May stop to load".into());
            }
            if crate::failures::failed(&self.store.data.failures, video, stream, now()) {
                tags.push("Didn't open earlier".into());
            }
            let detail = lines(&stream.description).join(" · ");
            StreamRow {
                quality: facts.quality().into(),
                name: lines(&stream.name).join(" · ").into(),
                detail: (if detail.is_empty() { stream.addon_name.clone() } else { detail }).into(),
                tags: tags.join(" · ").into(),
                size: facts.size().into(),
                best: *index == 0 && sheet.order == Order::Best && !facts.poor,
            }
        });
        let note = if !sheet.shown.is_empty() {
            ""
        } else if sheet.pending > 0 {
            crate::loading::WAITS
        } else if !sheet.found.is_empty() {
            "No stream fits. Choose another quality, or clear the search."
        } else if self
            .sources
            .iter()
            .any(|source| source.manifest.resources.iter().any(|resource| resource.name == "stream"))
        {
            "Your add-ons have no streams for this."
        } else {
            "None of your add-ons bring streams. Add one that does in Add-ons."
        };
        let chips = sheet.chips();
        let filters = chips.iter().map(|chip| match chip {
            Chip::Order => sheet.order.name().to_owned(),
            Chip::Quality if sheet.lines == 0 => "Any quality".to_owned(),
            Chip::Quality => format!("{} only", Facts { lines: sheet.lines, ..Facts::default() }.quality()),
            Chip::All => "All add-ons".to_owned(),
            Chip::From(name) => name.clone(),
            Chip::Keep if sheet.keep => "Play instead".to_owned(),
            Chip::Keep => "Download instead".to_owned(),
        });
        let filters: Vec<String> = filters.collect();
        let at = chips.iter().position(|chip| match (chip, &sheet.filter) {
            (Chip::All, None) => true,
            (Chip::From(name), Some(filter)) => name == filter,
            _ => false,
        });
        let (query, count) = (sheet.query.clone(), sheet.found.len() as i32);
        let filters = texts(filters.iter().map(String::as_str));
        let (rows, scroll) = (rows.collect(), sheet.scroll as i32);
        self.ui(|ui| {
            ui.set_opening(false);
            ui.set_sheet_title(title.into());
            ui.set_streams(renew(ui.get_streams(), rows));
            ui.set_sheet_filters(filters);
            ui.set_sheet_filter(at.map_or(-1, |at| at as i32));
            ui.set_sheet_query(query.into());
            ui.set_sheet_count(count);
            ui.set_sheet_note(note.into());
            ui.set_stream_scroll(scroll);
            ui.set_sheet_open(true);
        });
    }

    pub fn close_sheet(&mut self) {
        self.sheet_turn += 1;
        let episode = self.sheet.take().and_then(|sheet| sheet.episode);
        let at = episode.and_then(|episode| self.episodes.iter().position(|known| known.id == episode.id));
        (self.zone, self.row, self.col) = match at {
            Some(index) if self.screen == Screen::Details => (2, 0, index),
            _ => (0, 0, 0),
        };
        if self.zone == 2 {
            self.episode_scroll = follow(self.episode_scroll, self.col, self.episodes_fit());
            let scroll = self.episode_scroll as i32;
            self.ui(|ui| ui.set_episode_scroll(scroll));
        }
        self.ui(|ui| {
            ui.set_sheet_open(false);
            ui.set_opening(false);
        });
        self.show_focus();
    }

    fn compact_stream_rows(&self) -> Option<usize> {
        self.ui(|ui| ui.get_compact_streams().then(|| ui.get_tv_stream_rows() as usize)).flatten()
    }

    pub fn sheet_press(&mut self, press: Press) {
        let compact = self.compact_stream_rows();
        let Some(sheet) = &mut self.sheet else { return };
        if sheet.pick.is_some() && press != Press::Back {
            // Pressing OK while it still looks shows the list, to choose oneself.
            if press == Press::Ok {
                sheet.pick = None;
                self.show_sheet();
            }
            return;
        }
        let mut asked = false;
        match (self.zone, press) {
            (_, Press::Back) if !sheet.query.is_empty() => {
                self.sheet_type(String::clear);
                return;
            }
            (_, Press::Back) => return self.close_sheet(),
            (11, Press::Up) if self.row == 0 => {
                self.zone = 10;
                // Return to the filter we left when stepping down into the list.
                if compact.is_none() || self.col >= sheet.chips().len() {
                    self.col = 0;
                }
            }
            (11, Press::Up) => self.row -= 1,
            (11, Press::Down) if self.row + 1 < sheet.shown.len() => self.row += 1,
            (11, Press::Left) => return self.close_sheet(),
            (11, Press::Ok) => {
                let Some((stream, facts)) = sheet.shown.get(self.row).map(|index| sheet.found[*index].clone()) else {
                    return self.unheard();
                };
                let debrid = !debrid::accounts(&self.store.data.settings).is_empty();
                let absent = debrid && sheet.sure && sheet.pending == 0 && !facts.cached;
                if absent && stream.is_unresolved_torrent() && !self.store.data.settings.torrents {
                    return self.save_to_cloud(&stream);
                }
                if sheet.keep && debrid && stream.is_unresolved_torrent() {
                    return self.keep_from_debrid(stream);
                }
                if stream.is_unresolved_torrent() && !debrid && !self.store.data.settings.torrents {
                    if !sheet.asked_torrent {
                        sheet.asked_torrent = true;
                        return self.toast(
                            "This is a torrent, so others can see your IP address. Press again to allow torrents.",
                        );
                    }
                    self.store.data.settings.torrents = true;
                    self.store.save();
                }
                if sheet.keep {
                    let episode = sheet.episode.clone();
                    if self.download(self.title.clone(), episode, &stream) {
                        self.close_sheet();
                        self.show_actions();
                        self.sound(Sound::Done);
                        self.toast("Added to your downloads");
                    }
                    return;
                }
                return self.start(stream);
            }
            (10, Press::Left) if self.col > 0 => self.col -= 1,
            (10, Press::Right) if self.col + 1 < sheet.chips().len() => self.col += 1,
            (10, Press::Down) => (self.zone, self.row) = (11, 0),
            (10, Press::Ok) => {
                let chip = sheet.chips().get(self.col).cloned();
                match chip.clone() {
                    Some(Chip::Order) => {
                        let torrents = sheet.found.iter().any(|(_, facts)| facts.seeds.is_some());
                        sheet.order = sheet.order.next(torrents);
                    }
                    Some(Chip::Quality) => sheet.lines = sheet.next_quality(),
                    Some(Chip::All) => sheet.filter = None,
                    Some(Chip::From(name)) => sheet.filter = Some(name),
                    Some(Chip::Keep) => sheet.keep = !sheet.keep,
                    None => {}
                }
                sheet.scroll = 0;
                sheet.filter();
            }
            _ => asked = sheet.asked_torrent,
        }
        let shown = compact.unwrap_or_else(|| (((self.height() - 184.0) / 90.0) as usize).max(1));
        if let Some(sheet) = &mut self.sheet {
            sheet.asked_torrent = asked;
            if self.zone == 11 {
                sheet.scroll = follow(sheet.scroll, self.row, shown);
            }
        }
        // Arrows move the focus only. Keep the stream model and the filter strip in place.
        if compact.is_some() && press != Press::Ok {
            let scroll = self.sheet.as_ref().map_or(0, |sheet| sheet.scroll as i32);
            self.ui(|ui| ui.set_stream_scroll(scroll));
        } else {
            self.show_sheet();
        }
        self.show_focus();
    }

    /// Gets a torrent's link from a debrid service and keeps that video on this device.
    fn keep_from_debrid(&mut self, stream: Stream) {
        let (title, episode) = (self.title.clone(), self.sheet.as_ref().and_then(|sheet| sheet.episode.clone()));
        let (client, turn) = (self.client.clone(), self.sheet_turn);
        let (accounts, wanted) =
            (debrid::accounts(&self.store.data.settings), torrent_request(&stream, episode.as_ref()));
        self.toast("Getting the file…");
        self.spawn(async move {
            let link = debrid::link(&client, &accounts, &wanted).await;
            post(move |app| {
                let stream = match link {
                    Ok(link) => Stream { url: Some(link), ..stream },
                    Err(error) => return app.fail(&error.to_string()),
                };
                if app.download(title, episode, &stream) {
                    if app.sheet_turn == turn && app.sheet.is_some() {
                        app.close_sheet();
                        app.show_actions();
                    }
                    app.sound(Sound::Done);
                    app.toast("Added to your downloads");
                }
            });
        });
    }

    pub fn sheet_wheel(&mut self, by: isize) {
        let shown = self.compact_stream_rows().unwrap_or(4);
        if let Some(sheet) = &mut self.sheet {
            sheet.scroll = sheet.scroll.saturating_add_signed(by).min(sheet.shown.len().saturating_sub(shown));
            let scroll = sheet.scroll as i32;
            self.ui(|ui| ui.set_stream_scroll(scroll));
        }
    }
}

/// The first stream of the group, or the first of all.
fn best<'a>(streams: impl Iterator<Item = &'a Stream>, group: Option<&str>) -> Option<Stream> {
    let mut first = None;
    for stream in streams {
        if group.is_some() && stream.behavior_hints.binge_group.as_deref() == group {
            return Some(stream.clone());
        }
        first.get_or_insert(stream);
    }
    first.cloned()
}

fn torrent_hash(stream: &Stream) -> Option<String> {
    let hash = stream.torrent_info_hash().filter(|_| stream.is_unresolved_torrent())?;
    Some(hash.to_lowercase())
}

/// Usenet needs the engine and a news server. Unresolved debrid entries need an engine this version doesn't have.
fn playable(stream: &Stream) -> bool {
    stream.playable_url().is_some()
        || stream.opens_externally()
        || stream.youtube_id_to_resolve().is_some()
        || crate::usenet::can_play(stream)
        || (stream.is_unresolved_torrent()
            && stream.torrent_info_hash().is_some_and(|hash| hash.bytes().all(|byte| byte.is_ascii_alphanumeric())))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_good_stream_ends_the_wait_for_slow_add_ons() {
        assert_eq!(patience(2160, 0, true, true), Some(PICK_SOON));
        assert_eq!(patience(1080, 1080, true, true), Some(PICK_SOON));
        // Others may have it in 4K, which only some screens show.
        assert_eq!(patience(1080, 0, true, true), Some(PICK_FOR_4K));
        assert_eq!(patience(1080, 2160, false, true), Some(PICK_FOR_4K));
        assert_eq!(patience(1080, 0, true, false), Some(PICK_GOOD));
        // Another release than the last episode's.
        assert_eq!(patience(2160, 0, false, true), Some(PICK_GOOD));
        assert_eq!(patience(720, 720, false, true), Some(PICK_GOOD));
        // Not good enough to end it.
        assert_eq!(patience(720, 0, true, true), None);
        assert_eq!(patience(0, 1080, true, true), None);
        assert!(PICK_SOON < PICK_GOOD && PICK_FOR_4K < PICK_AFTER);
    }
}
