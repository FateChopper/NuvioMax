//! Live TV: the playlists' channels and their guide, and going from channel to channel while one plays. `page.rs` has the
//! page itself.

use std::cell::{Cell, RefCell};
use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use std::sync::{Arc, Mutex, PoisonError};
use std::time::{Duration, Instant};

use nuvio_core::streams::{Header, ProxyHeaders, Stream};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use slint::{Image, Model, ModelNotify, ModelTracker, SharedString, Timer, TimerMode};

use crate::app::{App, Place, post, with};
use crate::art::Shape;
use crate::channels::page::{Front, Page};
use crate::clock;
use crate::live::{self, Channel, Guide, List, Programme};
use crate::portal::Refused;
use crate::sound::Sound;
use crate::store::{now, replace_private};
use crate::sync::live::same_login;
use crate::titles::Title;
use crate::topics::without_label;
use crate::{Card, ChannelRow, Screen, TrackRow};

/// The kind of a title that is a channel.
pub const KIND: &str = "live";
const LIST_LASTS: u64 = 6 * 3600;
const GUIDE_LASTS: u64 = 3 * 3600;
const RECENT: usize = 20;
/// Channels in the player's own list, around the one that plays.
const IN_PLAYER: usize = 300;
/// How often a channel that broke off is started again.
pub const TRIES: u32 = 3;
/// A channel that played for so many seconds was really on.
pub const PLAYED: f64 = 10.0;

pub mod page;
mod search;

/// The channels on the screen. Only the ones that are drawn are ever made into rows.
#[derive(Default)]
pub struct Rows {
    pub channels: RefCell<Arc<Vec<Channel>>>,
    /// Which channels are shown, as places in `channels`.
    pub list: RefCell<Vec<usize>>,
    pub guide: RefCell<Arc<Guide>>,
    /// The bare logos, for lines, and those on a plate of their colour, for cards.
    logos: RefCell<HashMap<usize, Image>>,
    cards: RefCell<HashMap<usize, Image>>,
    favourites: RefCell<Vec<String>>,
    pub wall: RefCell<Vec<String>>,
    on: Cell<Option<usize>>,
    now: Cell<i64>,
    notify: ModelNotify,
}

impl Rows {
    /// Something about the channels changed.
    pub fn tell(&self) {
        self.notify.reset();
    }

    pub fn row(&self, at: usize) -> Option<ChannelRow> {
        let channels = self.channels.borrow();
        let channel = channels.get(at)?;
        let guide = self.guide.borrow();
        let (on, next) = guide.now(channel, self.now.get());
        let logo = self.logos.borrow().get(&at).cloned();
        Some(ChannelRow {
            name: without_label(&channel.name).trim().into(),
            now: on.map_or_else(|| channel.group.as_str().into(), |on| on.title.as_str().into()),
            next: next.map(|next| format!("{}  {}", clock::at(next.start), next.title)).unwrap_or_default().into(),
            progress: on.map_or(0.0, |on| on.share(self.now.get())),
            has_logo: logo.is_some(),
            logo: logo.unwrap_or_default(),
            favourite: self.favourites.borrow().contains(&channel.id),
            wall: self.wall.borrow().contains(&channel.id),
            playing: self.on.get() == Some(at),
        })
    }

    /// The channel on a card, with its number where someone looks for one.
    fn card(&self, at: usize, numbered: bool) -> Option<Card> {
        let channels = self.channels.borrow();
        let channel = channels.get(at)?;
        let guide = self.guide.borrow();
        let on = guide.now(channel, self.now.get()).0;
        let art = self.cards.borrow().get(&at).cloned();
        let number = Some(channel.number.as_str()).filter(|number| numbered && !number.is_empty());
        let caption: Vec<&str> = number.into_iter().chain(on.map(|on| on.title.as_str())).collect();
        Some(Card {
            id: channel.id.as_str().into(),
            title: without_label(&channel.name).trim().into(),
            caption: caption.join(" · ").into(),
            has_art: art.is_some(),
            art: art.unwrap_or_default(),
            progress: on.map_or(0.0, |on| on.share(self.now.get()).max(0.02)),
            live: true,
            ..Card::default()
        })
    }
}

impl Model for Rows {
    type Data = ChannelRow;

    fn row_count(&self) -> usize {
        self.list.borrow().len()
    }

    fn row_data(&self, row: usize) -> Option<ChannelRow> {
        let at = *self.list.borrow().get(row)?;
        self.row(at)
    }

    fn model_tracker(&self) -> &dyn ModelTracker {
        &self.notify
    }
}

/// A group of the playlists, and the channels in it.
struct Group {
    name: String,
    members: Vec<usize>,
}

/// What is kept of playlists and guides between runs, so that Live TV opens at once.
#[derive(Default, Clone, Serialize, Deserialize)]
#[serde(default)]
struct Saved {
    lists: HashMap<String, (u64, Arc<List>)>,
    guide: Arc<Guide>,
    guide_read: u64,
}

/// The channels of all playlists as one list, and what is made from them.
#[derive(Default)]
struct Joined {
    channels: Vec<Channel>,
    groups: Vec<Group>,
    names: search::Names,
}

impl Joined {
    /// Takes a moment with tens of thousands of channels.
    fn of(lists: &[Arc<List>]) -> Self {
        let mut seen: HashSet<&str> = HashSet::new();
        let channels = lists.iter().flat_map(|list| &list.channels);
        let channels: Vec<Channel> = channels.filter(|channel| seen.insert(&channel.id)).cloned().collect();
        Self { groups: groups(&channels), names: search::Names::of(&channels), channels }
    }
}

pub struct Live {
    pub rows: Rc<Rows>,
    pub front: Front,
    pub view: crate::guide::View,
    /// Looks whether a reminder is due.
    pub bell: Timer,
    saved: Saved,
    /// Counts how often it was written.
    writes: u64,
    /// Counts how often the playlists were joined.
    joins: u64,
    /// The kept lists were read from the disk.
    opened: bool,
    waiting: usize,
    guide_waiting: bool,
    failed: Option<String>,
    groups: Vec<Group>,
    /// The first row in view, of the guide or of a list's cards.
    pub scroll: usize,
    /// The guide's row with the focus.
    pub focus: usize,
    filter: String,
    /// What a search looks through.
    names: search::Names,
    /// The channel under the mouse.
    over: Option<usize>,
    clock: Timer,
    pub tries: u32,
    /// The turn for which a portal is asked for an address.
    asking: Option<u64>,
    /// Counts the channels that were chosen, so a late address of an earlier one is ignored.
    turn: u64,
    started: Option<Instant>,
    /// The channel was started on another screen than Live TV, which is the last of the steps.
    pub returns: bool,
}

impl Default for Live {
    fn default() -> Self {
        let rows: Rc<Rows> = Rc::default();
        Self {
            front: Front::new(&rows),
            rows,
            view: crate::guide::View::default(),
            bell: Timer::default(),
            saved: Saved::default(),
            writes: 0,
            joins: 0,
            opened: false,
            waiting: 0,
            guide_waiting: false,
            failed: None,
            groups: Vec::new(),
            scroll: 0,
            focus: 0,
            filter: String::new(),
            names: search::Names::default(),
            over: None,
            clock: Timer::default(),
            tries: 0,
            asking: None,
            turn: 0,
            started: None,
            returns: false,
        }
    }
}

fn count(number: usize) -> String {
    let digits = number.to_string();
    let parts: Vec<_> =
        digits.as_bytes().rchunks(3).rev().map(|part| String::from_utf8_lossy(part).into_owned()).collect();
    parts.join(",")
}

/// A playlist's channels, and the link they came with. When the provider refuses its password, the spares get a try.
async fn load(client: &Client, playlist: &live::Playlist, spares: Vec<String>) -> (String, anyhow::Result<List>) {
    let refused = match live::load(client, playlist).await {
        Err(error) if error.is::<Refused>() => error,
        result => return (playlist.link.clone(), result),
    };
    for link in spares {
        match live::load(client, &live::Playlist { link: link.clone(), ..playlist.clone() }).await {
            Ok(list) => return (link, Ok(list)),
            Err(error) if error.is::<Refused>() => {}
            Err(_) => break,
        }
    }
    (playlist.link.clone(), Err(refused))
}

/// The id that beta.13 gave a channel of a login.
fn old_id(link: &str, key: &str) -> String {
    live::fingerprint(&format!("{link}\n{key}"))
}

fn file(folder: &Path) -> PathBuf {
    folder.join("live.json")
}

/// Which of the calls that write the file is the newest. An older one must not bring back what was signed out of.
static NEWEST: Mutex<u64> = Mutex::new(0);

fn write(folder: &Path, saved: &Saved, turn: u64) {
    let mut newest = NEWEST.lock().unwrap_or_else(PoisonError::into_inner);
    if *newest > turn {
        return;
    }
    *newest = turn;
    // The links hold logins.
    if let Err(error) = replace_private(&file(folder), saved) {
        eprintln!("The channels can't be saved: {error}");
    }
}

/// The groups of the playlists, in their order. A single one is the same as all channels.
fn groups(channels: &[Channel]) -> Vec<Group> {
    let mut all: Vec<Group> = Vec::new();
    let mut known: HashMap<&str, usize> = HashMap::new();
    for (at, channel) in channels.iter().enumerate() {
        let name = if channel.group.is_empty() { "Other" } else { &channel.group };
        let place = *known.entry(name).or_insert_with(|| {
            all.push(Group { name: name.into(), members: Vec::new() });
            all.len() - 1
        });
        all[place].members.push(at);
    }
    if all.len() == 1 {
        all.pop();
    }
    all
}

impl App {
    pub fn is_live(&self) -> bool {
        self.title.kind == KIND
    }

    pub fn has_playlists(&self) -> bool {
        self.store.data.playlists.iter().any(|playlist| playlist.enabled)
    }

    // Loading

    /// Reads what was kept, then asks for what is old.
    pub fn load_live(&mut self) {
        if !self.has_playlists() {
            return;
        }
        if self.live.opened {
            return self.renew_live(false);
        }
        self.live.opened = true;
        let folder = self.data_folder.clone();
        self.spawn(async move {
            let saved = tokio::task::spawn_blocking(move || {
                let bytes = std::fs::read(file(&folder)).ok()?;
                serde_json::from_slice::<Saved>(&bytes).ok()
            });
            let saved = saved.await.ok().flatten().unwrap_or_default();
            post(move |app| {
                app.live.saved = saved;
                app.forget_removed_lists();
                app.channels_changed();
                app.renew_live(false);
            });
        });
    }

    /// Loads the playlists that are old, or all of them.
    pub fn renew_live(&mut self, all: bool) {
        if self.live.waiting > 0 {
            return;
        }
        let old = |read: u64, lasts: u64| all || read + lasts < now();
        let lists = &self.live.saved.lists;
        let wanted: Vec<_> = self
            .store
            .data
            .playlists
            .iter()
            .filter(|playlist| playlist.enabled)
            .filter(|playlist| {
                lists
                    .get(&live::fingerprint(&playlist.link))
                    .is_none_or(|list| old(list.0, LIST_LASTS) || !list.1.numbered)
            })
            .cloned()
            .collect();
        self.live.failed = None;
        self.live.waiting = wanted.len();
        for playlist in wanted {
            let client = self.client.clone();
            let spares = self.store.data.spare_logins.iter().filter(|spare| same_login(spare, &playlist.link));
            let spares: Vec<String> = spares.cloned().collect();
            self.spawn(async move {
                let (link, result) = load(&client, &playlist, spares).await;
                post(move |app| app.list_arrived(&playlist, link, result));
            });
        }
        if self.live.waiting == 0 {
            self.renew_guide(all);
        }
        self.show_live_note();
    }

    /// `link` is what worked in the end, which has another password when the provider refused the playlist's own.
    fn list_arrived(&mut self, playlist: &live::Playlist, link: String, result: anyhow::Result<List>) {
        self.live.waiting = self.live.waiting.saturating_sub(1);
        if !self.store.data.playlists.iter().any(|known| known.link == playlist.link) {
            // It was removed, or its account signed out. What came in its place is still to be loaded.
            if self.live.waiting == 0 {
                self.renew_live(false);
            }
            return;
        }
        if link != playlist.link {
            self.change_login(&playlist.link, &link);
            self.store.save();
        }
        match result {
            Ok(mut list) => {
                self.follow_channels(&link, &mut list);
                list.numbered = true;
                let key = live::fingerprint(&link);
                let same = self.live.saved.lists.get(&key).is_some_and(|known| *known.1 == list);
                self.live.saved.lists.insert(key, (now(), Arc::new(list)));
                if !same {
                    self.live.saved.guide_read = 0;
                    self.channels_changed();
                }
            }
            Err(error) => self.live.failed = Some(format!("{} didn't load. {error}", playlist.name)),
        }
        if self.live.waiting == 0 {
            self.renew_guide(false);
        }
        self.show_live_note();
    }

    fn renew_guide(&mut self, all: bool) {
        let read = self.live.saved.guide_read;
        let fresh = !all && read + GUIDE_LASTS > now();
        if self.live.guide_waiting || fresh {
            return;
        }
        let links: Vec<String> = self.lists().flat_map(|list| list.guides.clone()).collect();
        // Not the joined list, which may still be on its way.
        let lists: Vec<Arc<List>> = self.lists().cloned().collect();
        let added = self.added_names();
        self.live.guide_waiting = true;
        let client = self.client.clone();
        self.spawn(async move {
            let channels = lists.iter().flat_map(|list| &list.channels);
            let channels = channels.map(|channel| (channel.guide.clone(), channel.name.clone()));
            let channels = channels.chain(added.into_iter().map(|name| (String::new(), name))).collect();
            let guide = live::load_guide(&client, links, channels, now() as i64).await;
            post(move |app| {
                app.live.guide_waiting = false;
                // Without an answer the old guide is still better than none.
                if !guide.is_empty() {
                    app.live.saved.guide = Arc::new(guide);
                }
                app.live.saved.guide_read = now();
                app.guide_changed();
                app.write_live();
            });
        });
    }

    /// A playlist's login has another password now.
    pub fn change_login(&mut self, before: &str, link: &str) {
        let data = &mut self.store.data;
        let Some(known) = data.playlists.iter_mut().find(|known| known.link == before && known.link != link) else {
            return;
        };
        known.link = link.to_owned();
        data.spare_logins.retain(|spare| spare != link);
        data.former_logins.push(before.to_owned());
        self.live.saved.lists.remove(&live::fingerprint(before));
    }

    fn write_live(&mut self) {
        self.live.writes += 1;
        let (folder, saved, turn) = (self.data_folder.clone(), self.live.saved.clone(), self.live.writes);
        self.runtime.spawn_blocking(move || write(&folder, &saved, turn));
    }

    /// Favourites and the like of beta.13 go by ids that were made from the whole login. They get the new ones.
    fn follow_channels(&mut self, link: &str, list: &mut List) {
        let data = &mut self.store.data;
        let mut links = vec![link.to_owned()];
        links.extend(data.spare_logins.iter().filter(|spare| same_login(spare, link)).cloned());
        links.extend(data.former_logins.extract_if(.., |former| same_login(former, link)));
        let mut kept: Vec<&mut String> = data
            .favourite_channels
            .iter_mut()
            .chain(&mut data.recent_channels)
            .chain(&mut data.wall)
            .chain(data.reminders.iter_mut().map(|reminder| &mut reminder.channel))
            .collect();
        let new: HashSet<&str> = list.channels.iter().map(|channel| channel.id.as_str()).collect();
        kept.retain(|id| !new.contains(id.as_str()));
        if !kept.is_empty() {
            let channels = list.channels.iter().filter(|channel| !channel.key.is_empty());
            let old: HashMap<String, &str> = channels
                .flat_map(|channel| links.iter().map(move |link| (old_id(link, &channel.key), channel.id.as_str())))
                .collect();
            for id in kept {
                if let Some(new) = old.get(id.as_str()) {
                    *id = (*new).to_owned();
                }
            }
        }
        for channel in &mut list.channels {
            channel.key = String::new();
        }
    }

    /// A playlist that got another password from the account is asked for its channels soon, as its own may be the old
    /// one.
    pub fn try_new_spares(&mut self, before: &[String]) {
        let data = &self.store.data;
        let new: Vec<&String> = data.spare_logins.iter().filter(|spare| !before.contains(spare)).collect();
        let mut asks = false;
        for playlist in data.playlists.iter().filter(|playlist| new.iter().any(|new| same_login(new, &playlist.link))) {
            if let Some(list) = self.live.saved.lists.get_mut(&live::fingerprint(&playlist.link)) {
                list.0 = 0;
                asks = true;
            }
        }
        if asks {
            self.renew_live(false);
        }
    }

    /// The lists of the playlists that are on, in their order.
    fn lists(&self) -> impl Iterator<Item = &Arc<List>> {
        let playlists = self.store.data.playlists.iter().filter(|playlist| playlist.enabled);
        playlists.filter_map(|playlist| Some(&self.live.saved.lists.get(&live::fingerprint(&playlist.link))?.1))
    }

    /// The playlists themselves changed: one was added, removed, moved or switched.
    pub fn playlists_changed(&mut self) {
        self.store.save();
        self.forget_removed_lists();
        self.live.saved.guide_read = 0;
        self.channels_changed();
        self.load_live();
    }

    /// Drops the channels of playlists that are gone, also from the disk, because their links hold logins.
    fn forget_removed_lists(&mut self) {
        let playlists = &self.store.data.playlists;
        let known: Vec<_> = playlists.iter().map(|playlist| live::fingerprint(&playlist.link)).collect();
        let lists = &mut self.live.saved.lists;
        let before = lists.len();
        lists.retain(|key, _| known.contains(key));
        // Until the file was read there is nothing here to compare with. Without a playlist it is never read.
        if lists.len() < before || known.is_empty() {
            self.write_live();
        }
    }

    /// How many channels a playlist has, once it was read.
    pub fn channels_in(&self, link: &str) -> Option<String> {
        let list = &self.live.saved.lists.get(&live::fingerprint(link))?.1;
        Some(match list.channels.len() {
            1 => "TV playlist with 1 channel".into(),
            channels => format!("TV playlist with {} channels", count(channels)),
        })
    }

    /// Joins the channels of all playlists beside the UI. Without any, those that were there go at once.
    fn channels_changed(&mut self) {
        self.live.joins += 1;
        let lists: Vec<Arc<List>> = self.lists().cloned().collect();
        if lists.iter().all(|list| list.channels.is_empty()) {
            return self.channels_joined(Joined::default());
        }
        let turn = self.live.joins;
        self.runtime.spawn_blocking(move || {
            let joined = Joined::of(&lists);
            post(move |app| {
                if app.live.joins == turn {
                    app.channels_joined(joined);
                }
            });
        });
    }

    fn channels_joined(&mut self, joined: Joined) {
        let playing = self.live.rows.on.get().and_then(|at| Some(self.live.rows.channels.borrow().get(at)?.id.clone()));
        let place = |id| joined.channels.iter().position(|channel| channel.id == id);
        self.live.rows.on.set(playing.and_then(place));
        self.forget_places(|place| matches!(place, Place::Channel(_) | Place::Station(_)));
        self.live.rows.logos.borrow_mut().clear();
        self.live.rows.cards.borrow_mut().clear();
        self.live.groups = joined.groups;
        self.live.names = joined.names;
        self.lose_places();
        let old = self.live.rows.channels.replace(Arc::new(joined.channels));
        self.runtime.spawn_blocking(move || drop(old));
        self.guide_changed();
        self.wall_changed();
        self.page_changed();
    }

    fn guide_changed(&mut self) {
        *self.live.rows.guide.borrow_mut() = self.live.saved.guide.clone();
        self.channels_known();
        if self.screen == Screen::Live {
            // The guide that was open last time opens once it is there.
            if self.store.data.live_guide
                && !self.live.view.open
                && !self.live.view.closed
                && self.live.front.page == Page::Front
            {
                self.live.view.open = true;
                self.start_guide();
                self.focus_first();
                self.show_focus();
            }
            self.show_live_note();
        }
        self.live_clock();
    }

    fn live_clock(&mut self) {
        self.live.rows.now.set(now() as i64);
        self.live.rows.notify.reset();
        self.live.front.tell();
        if self.screen == Screen::Live {
            self.show_channel();
            self.guide_clock();
        }
    }

    // The screen

    pub fn show_live(&mut self) {
        self.leave_hero();
        self.scene_of(None, false);
        self.live.over = None;
        self.load_live();
        self.live.rows.now.set(now() as i64);
        self.live.view.closed &= self.live.front.is_kept();
        self.live.view.open = self.store.data.live_guide && !self.live.view.closed;
        self.start_guide();
        let rows = self.live.rows.clone();
        self.ui(|ui| ui.set_channels(slint::ModelRc::from(rows)));
        self.live.clock.start(TimerMode::Repeated, Duration::from_secs(20), || {
            with(|app| {
                if app.screen == Screen::Live {
                    app.live_clock();
                }
            });
        });
        self.renew_airing();
        self.show_live_page();
    }

    fn show_live_note(&mut self) {
        let note = if !self.has_playlists() {
            "Bring your own channels. NUVIO MAX comes without any. Add an M3U link from your provider or a free list, and its channels and guide show here."
        } else if self.live.rows.channels.borrow().is_empty() {
            match &self.live.failed {
                Some(failed) if self.live.waiting == 0 => failed.as_str(),
                _ => crate::loading::WAITS,
            }
        } else {
            ""
        };
        let (headline, note) = note.split_once(". ").unwrap_or((note, ""));
        let (headline, note): (SharedString, SharedString) = (headline.into(), note.into());
        let button = !self.has_playlists() || (!headline.is_empty() && self.live.failed.is_some());
        self.ui(|ui| {
            ui.set_live_headline(headline);
            ui.set_live_note(note);
            ui.set_live_button(button);
        });
    }

    /// Tells what is on the channel that the page is about, and what follows.
    fn show_channel(&mut self) {
        let at = self.channel_told();
        let rows = self.live.rows.clone();
        let row = at.and_then(|at| rows.row(at)).unwrap_or_default();
        let (channels, guide) = (rows.channels.borrow().clone(), rows.guide.borrow().clone());
        let time = rows.now.get();
        let (on, next) = at.and_then(|at| channels.get(at)).map_or((None, None), |channel| guide.now(channel, time));
        let line = on.map(|on| {
            let left = (on.end - time + 59) / 60;
            match next {
                Some(next) => format!("{left} min left, then {} at {}", next.title, clock::at(next.start)),
                None => format!("{left} min left"),
            }
        });
        let known = on.is_some();
        self.ui(|ui| {
            ui.set_channel(row);
            ui.set_channel_known(known);
            ui.set_channel_time(line.unwrap_or_default().into());
        });
        // The guide has the bare logos beside its lines.
        if let Some(at) = at.filter(|_| self.live.view.open) {
            self.logo(at);
        }
    }

    fn logo(&mut self, at: usize) {
        if self.live.rows.logos.borrow().contains_key(&at) {
            return;
        }
        let logo = self.live.rows.channels.borrow().get(at).and_then(|channel| channel.logo.clone());
        if let Some(logo) = logo {
            self.picture((logo, Shape::Mark), Place::Channel(at), true);
        }
    }

    /// A row came into view.
    pub fn channel_seen(&mut self, row: usize) {
        let at = self.live.rows.list.borrow().get(row).copied();
        if let Some(at) = at {
            self.logo(at);
        }
    }

    /// A card came into view.
    pub fn card_seen(&mut self, row: usize, col: usize) {
        if let Some(at) = self.card_at(row, col) {
            self.card_logo(at);
        }
    }

    pub fn live_query(&self) -> String {
        self.live.filter.clone()
    }

    pub fn logo_arrived(&mut self, at: usize, logo: Option<Image>) {
        match logo {
            Some(logo) => self.live.rows.logos.borrow_mut().insert(at, logo),
            None => self.live.rows.logos.borrow_mut().remove(&at),
        };
        let row = self.live.rows.list.borrow().iter().position(|known| *known == at);
        if let Some(row) = row {
            self.live.rows.notify.row_changed(row);
        }
    }

    /// The mouse is over a card.
    pub fn over_channel(&mut self, row: usize, col: usize) {
        let at = self.card_at(row, col);
        if self.live.over != at {
            self.live.over = at;
            self.show_channel();
        }
    }

    pub fn live_moved(&mut self) {
        if self.zone == 6 {
            self.live.over = None;
            self.live.focus = self.row;
            self.follow_guide();
        } else {
            self.live_page_moved();
        }
        self.show_channel();
        self.show_guide();
    }

    fn search_channels(&self, query: &str) -> Vec<usize> {
        let channels = self.live.rows.channels.borrow();
        self.live.names.find(&channels, query, &self.store.data.favourite_channels)
    }

    /// Channels for Search, with what is on now.
    pub fn found_channels(&self, query: &str, most: usize) -> Vec<Title> {
        let channels = self.live.rows.channels.borrow();
        let guide = self.live.rows.guide.borrow();
        self.search_channels(query)
            .into_iter()
            .take(most)
            .map(|at| {
                let on = guide.now(&channels[at], now() as i64).0;
                let year = on.map_or_else(|| "Live TV".to_owned(), |on| on.title.clone());
                Title {
                    id: channels[at].id.clone(),
                    kind: KIND.into(),
                    name: channels[at].name.clone(),
                    year,
                    ..Title::default()
                }
            })
            .collect()
    }

    pub fn toggle_favourite(&mut self, at: usize) {
        let Some(id) = self.live.rows.channels.borrow().get(at).map(|channel| channel.id.clone()) else { return };
        let favourites = &mut self.store.data.favourite_channels;
        let added = !favourites.contains(&id);
        if added {
            favourites.push(id);
        } else {
            favourites.retain(|known| *known != id);
        }
        self.store.save();
        self.sound(Sound::switched(added));
        self.toast(if added { "Added to your channels" } else { "Removed from your channels" });
        self.page_changed();
    }

    // Playing

    pub fn watch_id(&mut self, id: &str) {
        let at = self.live.rows.channels.borrow().iter().position(|channel| channel.id == id);
        if let Some(at) = at {
            // Up and down go on from here through all channels.
            if !self.live.rows.list.borrow().contains(&at) {
                *self.live.rows.list.borrow_mut() = (0..self.live.rows.channels.borrow().len()).collect();
            }
            self.watch(at);
        }
    }

    /// Plays a channel. Up and down go on from it through these.
    pub fn watch_among(&mut self, id: &str, ids: &[String]) {
        let places: HashMap<String, usize> = {
            let channels = self.live.rows.channels.borrow();
            channels.iter().enumerate().map(|(at, channel)| (channel.id.clone(), at)).collect()
        };
        if let Some(at) = places.get(id) {
            *self.live.rows.list.borrow_mut() = ids.iter().filter_map(|id| places.get(id).copied()).collect();
            self.watch(*at);
        }
    }

    /// Where a channel stands among all of them.
    pub fn place_of(&self, id: &str) -> Option<usize> {
        self.live.rows.channels.borrow().iter().position(|channel| channel.id == id)
    }

    pub fn watch(&mut self, at: usize) {
        self.live.tries = 0;
        #[cfg(not(target_os = "android"))]
        if let Some(player) = &self.player {
            player.choose_largest();
        }
        let Some(channel) = self.live.rows.channels.borrow().get(at).cloned() else { return };
        let recent = &mut self.store.data.recent_channels;
        if !self.store.data.settings.private {
            recent.retain(|id| *id != channel.id);
            recent.insert(0, channel.id.clone());
            recent.truncate(RECENT);
            self.store.save();
        }
        self.live.rows.on.set(Some(at));
        self.tune_in(channel);
    }

    /// Starts a channel. Some providers give its address only when it is asked for.
    fn tune_in(&mut self, channel: Channel) {
        if !crate::portal::asks_first(&channel.url) {
            return self.tune_in_to(channel);
        }
        self.live.turn += 1;
        let (client, turn) = (self.client.clone(), self.live.turn);
        self.live.asking = Some(turn);
        self.spawn(async move {
            let url = crate::portal::playable(&client, &channel.url).await;
            post(move |app| {
                if app.live.turn != turn {
                    return;
                }
                app.live.asking = None;
                match url {
                    Ok(url) => app.tune_in_to(Channel { url, ..channel }),
                    Err(error) => app.fail(&error.to_string()),
                }
            });
        });
    }

    fn tune_in_to(&mut self, channel: Channel) {
        // Home, a collection or Search is there again after the channel.
        if self.screen != Screen::Player {
            self.live.returns = !matches!(self.screen, Screen::Live | Screen::Wall);
            if self.live.returns {
                self.leave_a_step();
            }
        }
        self.live.turn += 1;
        self.live.started = Some(Instant::now());
        self.title = Title { kind: KIND.into(), name: channel.name, ..Title::default() };
        self.details = None;
        self.sheet = None;
        let request = channel.headers.into_iter().map(|(name, value)| Header { name, value }).collect();
        let mut stream = Stream { url: Some(channel.url), ..Stream::default() };
        stream.behavior_hints.proxy_headers = Some(ProxyHeaders { request: Some(request), response: None });
        self.start(stream);
    }

    /// What is on the playing channel, and when it began and ends.
    pub fn on_now(&self) -> Option<Programme> {
        let channels = self.live.rows.channels.borrow();
        self.live.rows.guide.borrow().now(channels.get(self.live.rows.on.get()?)?, now() as i64).0.cloned()
    }

    /// The next channel of the list, or the one before.
    pub fn zap(&mut self, by: isize) {
        let next = {
            let list = self.live.rows.list.borrow();
            let here = self.live.rows.on.get().and_then(|on| list.iter().position(|at| *at == on));
            let count = list.len() as isize;
            if count < 2 {
                return;
            }
            here.map_or(list[0], |here| list[(here as isize + by).rem_euclid(count) as usize])
        };
        self.watch(next);
    }

    /// The channels around the playing one, for the player's list.
    pub fn channels_in_player(&self) -> Vec<usize> {
        let list = self.live.rows.list.borrow();
        let here = self.live.rows.on.get().and_then(|on| list.iter().position(|at| *at == on)).unwrap_or(0);
        let first = here.saturating_sub(IN_PLAYER / 2).min(list.len().saturating_sub(IN_PLAYER));
        list.iter().skip(first).take(IN_PLAYER).copied().collect()
    }

    pub fn channel_rows(&self) -> Vec<TrackRow> {
        let channels = self.channels_in_player();
        let rows = channels.into_iter().filter_map(|at| self.live.rows.row(at));
        rows.map(|row| {
            let mut on: String = row.now.chars().take(26).collect();
            if on.len() < row.now.len() {
                on.push('…');
            }
            TrackRow { title: row.name, value: on.into(), selected: row.playing }
        })
        .collect()
    }

    /// Starts a channel that broke off again. False when that didn't help before.
    pub fn tune_in_again(&mut self) -> bool {
        if self.live.asking == Some(self.live.turn) {
            return true;
        }
        // Time alone says nothing, as a dead channel stands still for long before it is given up.
        let played = self.playing.as_ref().is_some_and(|playing| playing.state.position > PLAYED);
        if played && self.live.started.is_some_and(|since| since.elapsed() > Duration::from_secs(60)) {
            self.live.tries = 0;
        }
        self.live.tries += 1;
        let channel = self.live.rows.on.get().and_then(|at| self.live.rows.channels.borrow().get(at).cloned());
        match channel {
            Some(channel) if self.live.tries <= TRIES => {
                self.tune_in(channel);
                true
            }
            _ => false,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn channel(id: &str, group: &str) -> Channel {
        Channel { id: id.into(), name: format!("Channel {id}"), group: group.into(), ..Channel::default() }
    }

    #[test]
    fn groups_keep_the_order_of_the_playlist() {
        let channels = [channel("1", "News"), channel("2", ""), channel("3", "News"), channel("4", "Sport")];
        let groups = groups(&channels);
        let found: Vec<_> = groups.iter().map(|group| (group.name.as_str(), group.members.as_slice())).collect();
        assert_eq!(found, [("News", &[0, 2][..]), ("Other", &[1]), ("Sport", &[3])]);
    }

    #[test]
    fn playlists_join_in_their_order_and_a_channel_stands_once() {
        let list = |channels: &[(&str, &str)]| {
            let channels = channels.iter().map(|(id, group)| channel(id, group)).collect();
            Arc::new(List { channels, ..List::default() })
        };
        let joined = Joined::of(&[list(&[("b", "News"), ("a", "Sport")]), list(&[("a", "News"), ("c", "News")])]);
        let ids: Vec<&str> = joined.channels.iter().map(|channel| channel.id.as_str()).collect();
        assert_eq!(ids, ["b", "a", "c"]);
        let groups: Vec<_> = joined.groups.iter().map(|group| (group.name.as_str(), group.members.clone())).collect();
        assert_eq!(groups, [("News", vec![0, 2]), ("Sport", vec![1])]);
        assert_eq!(joined.names.find(&joined.channels, "sport", &[]), [1]);
    }

    /// The file is read by older and newer versions.
    #[test]
    fn kept_lists_look_the_same_on_the_disk() {
        let kept = r#"{"lists":{"x":[7,{"channels":[{"id":"a","name":"A","url":"","guide":"","logo":null,"group":"","headers":[]}],"guides":[],"numbered":true}]},"guide":{"programmes":{},"names":{}},"guide_read":3}"#;
        let saved: Saved = serde_json::from_str(kept).unwrap();
        assert_eq!((saved.lists["x"].0, saved.lists["x"].1.channels[0].name.as_str()), (7, "A"));
        let again = serde_json::to_value(&saved).unwrap();
        assert_eq!(again["lists"], serde_json::from_str::<serde_json::Value>(kept).unwrap()["lists"]);
    }

    /// Of two changes right after each other the later one stays, and without playlists nothing does.
    #[test]
    #[ignore = "needs a screen"]
    fn the_newest_list_of_channels_stays() {
        use slint::ComponentHandle as _;
        let (window, _folder) = crate::app::open_for_test();
        let put = |app: &mut App, many: usize| {
            let playlist = live::Playlist { link: "http://a.test/x".into(), name: "TV".into(), enabled: true };
            let channels = (0..many).map(|at| channel(&at.to_string(), "")).collect();
            let list = Arc::new(List { channels, numbered: true, ..List::default() });
            app.live.saved.lists.insert(live::fingerprint(&playlist.link), (now(), list));
            app.store.data.playlists = vec![playlist];
            app.channels_changed();
        };
        with(|app| {
            put(app, 50_000);
            put(app, 3);
        });
        slint::Timer::single_shot(Duration::from_secs(2), move || {
            with(|app| {
                assert_eq!(app.live.rows.channels.borrow().len(), 3);
                put(app, 50_000);
                app.store.data.playlists.clear();
                app.channels_changed();
                assert!(app.live.rows.channels.borrow().is_empty());
            });
            slint::Timer::single_shot(Duration::from_secs(2), || {
                with(|app| assert!(app.live.rows.channels.borrow().is_empty()));
                let _ = slint::quit_event_loop();
            });
        });
        window.run().unwrap();
    }

    #[test]
    fn a_single_group_is_all_channels() {
        assert!(groups(&[channel("1", ""), channel("2", "")]).is_empty());
    }

    #[test]
    fn numbers_are_easy_to_read() {
        assert_eq!((count(7).as_str(), count(1234).as_str(), count(50000).as_str()), ("7", "1,234", "50,000"));
    }

    /// A provider that knows one password, and has two channels.
    async fn provider(password: &'static str) -> String {
        use std::collections::HashMap;

        use axum::extract::Query;
        use axum::http::StatusCode;
        let answer = move |Query(asked): Query<HashMap<String, String>>| async move {
            let given = asked.get("password").map_or("", String::as_str);
            let json = match asked.get("action").map(String::as_str) {
                _ if given == "broken" => return (StatusCode::BAD_GATEWAY, String::new()),
                _ if given == "blocked" => return (StatusCode::FORBIDDEN, String::new()),
                None => format!(r#"{{"user_info":{{"auth":{}}}}}"#, u8::from(given == password)),
                Some("get_live_streams") => {
                    r#"[{"stream_id":7,"name":"Seven","num":"1"},{"stream_id":8,"name":"Eight"}]"#.to_owned()
                }
                Some(_) => "[]".to_owned(),
            };
            (StatusCode::OK, json)
        };
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let address = listener.local_addr().unwrap().to_string();
        let router = axum::Router::new().route("/player_api.php", axum::routing::get(answer));
        tokio::spawn(async move { axum::serve(listener, router).await });
        address
    }

    #[tokio::test]
    async fn a_spare_password_is_only_tried_when_the_provider_refuses_the_login() {
        let server = provider("right").await;
        let link = |password: &str| crate::portal::xtream(&server, "alex", password).unwrap();
        let client = Client::builder().no_proxy().build().unwrap();
        let try_with = async |own: &str, spares: &[&str]| {
            let playlist = live::Playlist { link: link(own), ..live::Playlist::default() };
            load(&client, &playlist, spares.iter().map(|spare| link(spare)).collect()).await
        };
        for refused in ["wrong", "blocked"] {
            let (used, list) = try_with(refused, &["wrong", "right"]).await;
            assert_eq!((used, list.unwrap().channels.len()), (link("right"), 2));
        }
        for own in ["broken", "wrong"] {
            let (used, list) = try_with(own, if own == "broken" { &["right"] } else { &["broken", "right"] }).await;
            assert!(used == link(own) && list.is_err());
        }
    }

    #[test]
    #[ignore = "needs a screen"]
    fn favourites_stay_when_the_password_changes() {
        let (_window, _folder) = crate::app::open_for_test();
        with(|app| {
            let link = |password: &str| crate::portal::xtream("tv.example", "alex", password).unwrap();
            let playlist = |password: &str| live::Playlist { link: link(password), name: "TV".into(), enabled: true };
            let list = || List {
                channels: vec![Channel { id: "new".into(), key: "7".into(), ..Channel::default() }],
                ..List::default()
            };
            app.store.data.playlists = vec![playlist("one")];
            app.store.data.spare_logins = vec![link("two")];
            // Beta.13 made it from the first password.
            app.store.data.favourite_channels = vec![old_id(&link("one"), "7"), "other".into()];
            app.list_arrived(&playlist("one"), link("two"), Ok(list()));
            assert_eq!(app.store.data.favourite_channels, ["new", "other"]);
            assert_eq!(app.store.data.playlists, [playlist("two")]);
            assert!(app.store.data.spare_logins.is_empty() && app.store.data.former_logins.is_empty());
            // What was asked for before signing out doesn't come back.
            app.store.data.playlists.clear();
            app.playlists_changed();
            app.list_arrived(&playlist("two"), link("two"), Ok(list()));
            assert!(app.live.saved.lists.is_empty());
        });
    }
}
