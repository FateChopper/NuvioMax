//! Live TV on Home: what is on now, and collections of channels that fill themselves.
//!
//! The channels of the viewer's playlists and of their add-ons are put together here. A channel belongs to a topic by
//! its group and its name, or while its programme does by what the guide says. Everything that looks at all of the
//! channels is done away from the UI, because there can be tens of thousands.

use std::cmp::Reverse;
use std::collections::{HashMap, HashSet};
use std::hash::{DefaultHasher, Hash, Hasher};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use chrono::{Datelike, Local, Timelike};
use nuvio_core::addons::AddonCatalog;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use slint::{Model, Timer, TimerMode};

use crate::app::{App, post, with};
use crate::browse::Folder;
use crate::home::Item;
use crate::live::{Channel, Guide, Programme, fingerprint, plain_name};
use crate::sources::{self, CatalogRequest, Source};
use crate::store::{now, replace_private};
use crate::titles::Title;
use crate::topics::{self, Country, Topic, Topics};
use crate::{Card, Hero, Screen, clock};

mod sport;
pub use sport::Event;
use sport::{Shows, Sport};

/// The key of the row with what is on now, and the collection's.
pub const ROW: &str = "airing";
pub const TILES: &str = "live";
/// Marks the address of a channel's logo, which is laid on a plate of its colour.
pub const LOGO: &str = "channel:";

const IN_ROW: usize = 24;
/// Channels in a collection that is open.
const IN_FOLDER: usize = 300;
const MINE_IN_ROW: usize = 8;
/// Channels in the row of Live TV that says what is on.
const ON_NOW: usize = 60;
/// How often the add-ons are asked for their channels, in seconds.
const ADDED_LASTS: u64 = 3600;
const REQUESTS: usize = 40;
const AT_ONCE: usize = 4;
const PAGES: u32 = 3;
const FROM_ONE_LIST: usize = 400;
/// The choice of channels on Home is this old at most when Home opens, in seconds.
const PICK_LASTS: i64 = 10 * 60;

/// A channel of an add-on.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
struct Added {
    title: Title,
    topics: Topics,
}

/// The add-ons' channels as they are kept between runs.
#[derive(Default, Serialize, Deserialize)]
#[serde(default)]
struct Saved {
    /// What they were asked, so that other add-ons are asked again.
    asked: String,
    read: u64,
    added: Vec<Added>,
}

/// Where a channel stands: among those of the playlists, or among the add-ons'.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
enum Place {
    Listed(usize),
    Added(usize),
}

struct Station {
    place: Place,
    topics: Topics,
    /// Its key in the guide.
    guide: Option<String>,
}

/// Every channel once, with what it is about.
#[derive(Default)]
pub struct Stations {
    listed: Arc<Vec<Channel>>,
    added: Arc<Vec<Added>>,
    guide: Arc<Guide>,
    all: Vec<Station>,
    /// Those of the guide's programmes that are sport.
    shows: Mutex<Shows>,
}

/// A channel on a card.
#[derive(Debug, Clone, PartialEq)]
pub struct Live {
    pub id: String,
    pub name: String,
    logo: Option<String>,
    /// The title that opens when the channel is an add-on's.
    pub title: Option<Title>,
    guide: Option<String>,
    pub on: Option<Programme>,
    /// What is on, or else what the channel is about.
    topics: Topics,
    /// It is a game, and opens the channels that show it.
    event: Option<Arc<Event>>,
}

/// Whether a channel is from elsewhere, how well it suits the row, and its turn among its equals.
type Rank = (bool, u8, u64);

/// What Home shows of the channels.
#[derive(Debug, Default, PartialEq)]
struct Picked {
    row: Vec<Live>,
    /// The topics that have channels, and how many.
    tiles: Vec<(Topic, usize)>,
    on_now: OnNow,
}

/// The playlists' channels that Live TV begins with, as places among all of them.
#[derive(Debug, Default, Clone, PartialEq)]
struct OnNow {
    channels: Vec<usize>,
    /// They are the chosen country's.
    of_country: bool,
}

/// Who is watching, and when.
struct Viewer {
    recent: Vec<String>,
    favourites: Vec<String>,
    /// No country's channels go before the others in Live TV.
    everywhere: bool,
    now: i64,
    hour: u32,
    weekend: bool,
}

#[derive(Default)]
pub struct Airing {
    stations: Arc<Stations>,
    picked: Picked,
    sport: Arc<Sport>,
    /// When that was worked out.
    sport_at: i64,
    picked_at: i64,
    added: Arc<Vec<Added>>,
    asked: String,
    read: u64,
    /// The add-ons' kept channels were read from the disk.
    opened: bool,
    waiting: bool,
    turn: u64,
    clock: Timer,
}

fn file(folder: &Path) -> PathBuf {
    folder.join("airing.json")
}

/// Another number for each channel and each part of the day, so that Home doesn't show the same ones all the time.
fn turn_of(id: &str, part: i64) -> u64 {
    let mut hasher = DefaultHasher::new();
    (id, part).hash(&mut hasher);
    hasher.finish()
}

/// What people like to see at this time of the day comes first.
fn order(hour: u32, weekend: bool) -> [Topic; 8] {
    use Topic::{Country, Documentary, Films, Kids, Music, News, Shows, Sport};
    match hour {
        5..10 => [News, Kids, Country, Shows, Music, Sport, Films, Documentary],
        10..18 if weekend => [Sport, Kids, Country, Films, Shows, Documentary, News, Music],
        10..16 => [Shows, News, Country, Documentary, Kids, Sport, Films, Music],
        16..19 => [Kids, Sport, Country, News, Shows, Films, Music, Documentary],
        19..23 => [Films, Sport, Country, Shows, News, Documentary, Music, Kids],
        _ => [Films, Music, Country, Documentary, Sport, Shows, News, Kids],
    }
}

/// The lists of channels that the add-ons have, with what each is about.
fn requests(sources: &[Source], country: Option<&Country>) -> Vec<(CatalogRequest, Topics)> {
    let mut found = Vec::new();
    for source in sources.iter().filter(|source| !source.manifest.behavior_hints.adult) {
        for catalog in &source.manifest.catalogs {
            if !matches!(catalog.r#type.as_str(), "tv" | "channel") || topics::is_adult(&catalog.name) {
                continue;
            }
            let request = |genre: Option<String>| CatalogRequest {
                addon: source.manifest.transport_url.clone(),
                kind: catalog.r#type.clone(),
                id: catalog.id.clone(),
                name: catalog.name.clone(),
                genre,
            };
            let Some(genre_needed) = needs_only_genre(catalog) else { continue };
            let own = topics::of(&catalog.name);
            if !genre_needed {
                found.push((request(None), own));
            }
            let options = catalog.extra.iter().filter(|extra| extra.name.eq_ignore_ascii_case("genre"));
            let options: Vec<&String> =
                options.flat_map(|extra| &extra.options).filter(|option| !topics::is_adult(option)).collect();
            let about = |option: &str| {
                let here = country.is_some_and(|country| country.has_group(option));
                topics::of(option) | if here { Topic::Country.bit() } else { 0 }
            };
            let before = found.len();
            let known = options.iter().filter(|option| about(option) != 0).take(12);
            found.extend(known.map(|option| (request(Some((*option).clone())), own | about(option))));
            if genre_needed && found.len() == before {
                found.extend(options.iter().take(3).map(|option| (request(Some((*option).clone())), own)));
            }
        }
    }
    found.truncate(REQUESTS);
    found
}

/// Whether a list has to be asked by genre, or nothing when it needs something else, such as a search.
fn needs_only_genre(catalog: &AddonCatalog) -> Option<bool> {
    let required = catalog.extra.iter().filter(|extra| extra.is_required).map(|extra| &extra.name);
    let mut needed = false;
    for name in required.chain(&catalog.extra_required) {
        if !name.eq_ignore_ascii_case("genre") {
            return None;
        }
        needed = true;
    }
    Some(needed)
}

/// Asks the add-ons for their channels, a few lists at a time. Nothing when none of them answered.
async fn ask(client: &Client, requests: Vec<(CatalogRequest, Topics)>) -> Option<Vec<Added>> {
    let mut answered = requests.is_empty();
    let mut found: Vec<Added> = Vec::new();
    let mut known: HashMap<String, usize> = HashMap::new();
    for some in requests.chunks(AT_ONCE) {
        let tasks: Vec<_> = some
            .iter()
            .map(|(request, about)| {
                let (client, request, about) = (client.clone(), request.clone(), *about);
                (about, tokio::spawn(async move { whole(&client, &request).await }))
            })
            .collect();
        for (about, task) in tasks {
            let Ok(Some(titles)) = task.await else { continue };
            answered = true;
            for title in titles {
                if !matches!(title.kind.as_str(), "tv" | "channel") || is_adult(&title) {
                    continue;
                }
                if let Some(at) = known.get(&title.id) {
                    found[*at].topics |= about;
                    continue;
                }
                known.insert(title.id.clone(), found.len());
                let own = title.genres.iter().fold(about, |all, genre| all | topics::of(genre));
                let topics = if own == 0 { topics::of(&title.name) } else { own };
                found.push(Added { title, topics });
            }
        }
    }
    answered.then_some(found)
}

fn is_adult(title: &Title) -> bool {
    topics::is_adult(&title.name) || title.genres.iter().any(|genre| topics::is_adult(genre))
}

/// The first pages of a list.
async fn whole(client: &Client, request: &CatalogRequest) -> Option<Vec<Title>> {
    let mut titles: Vec<Title> = Vec::new();
    let mut skip = 0;
    for page in 0..PAGES {
        let Ok((more, sent)) = sources::page(client, request, None, skip, None).await else {
            return (page > 0).then_some(titles);
        };
        // An add-on without pages sends the same again.
        let new = more.first().is_some_and(|first| titles.iter().all(|known| known.id != first.id));
        if !new {
            break;
        }
        titles.extend(more);
        skip += sent;
        if sent < 50 || titles.len() >= FROM_ONE_LIST {
            break;
        }
    }
    titles.truncate(FROM_ONE_LIST);
    Some(titles)
}

impl Stations {
    /// Puts the channels of the playlists and the add-ons together. One that several have is there once, and the
    /// playlists' own comes first, or the one that the viewer watches.
    fn new(
        listed: Arc<Vec<Channel>>,
        added: Arc<Vec<Added>>,
        guide: Arc<Guide>,
        country: Option<&Country>,
        mine: &HashSet<String>,
    ) -> Self {
        // Playlists have few groups and many channels.
        let mut groups: HashMap<&str, (Topics, bool)> = HashMap::new();
        let mut seen: HashSet<(String, String)> = HashSet::new();
        let mut names: HashSet<String> = HashSet::new();
        let mut all = Vec::with_capacity(listed.len() + added.len());
        let key = |channel: &Channel| {
            let name = topics::without_label(&channel.name);
            let label = channel.name.strip_suffix(name).unwrap_or_default();
            // Two countries can have a channel of the same name.
            let end = channel.guide.rsplit_once('.').map(|(_, end)| end);
            let from = if label.is_empty() { end.unwrap_or(&channel.group) } else { label };
            (from.to_owned(), plain_name(name))
        };
        for channel in listed.iter().filter(|channel| mine.contains(&channel.id)) {
            seen.insert(key(channel));
        }
        for (at, channel) in listed.iter().enumerate() {
            let (of_group, adult) = *groups.entry(&channel.group).or_insert_with(|| {
                let here = country.is_some_and(|country| country.has_group(&channel.group));
                let here = if here { Topic::Country.bit() } else { 0 };
                (topics::of(&channel.group) | here, topics::is_adult(&channel.group))
            });
            if adult || topics::is_adult(&channel.name) {
                continue;
            }
            let key = key(channel);
            names.insert(key.1.clone());
            if !key.1.is_empty() && !seen.insert(key) && !mine.contains(&channel.id) {
                continue;
            }
            let mut topics = of_group;
            // "Entertainment" is a group for everything, so the name may say more.
            if topics & !(Topic::Country.bit() | Topic::Shows.bit()) == 0 {
                topics |= topics::of(&channel.name);
            }
            let here = |country: &Country| {
                country.has_name(&channel.name, &channel.group)
                    || country.has_guide(&channel.guide)
                    || country.is_in(&channel.country)
            };
            if country.is_some_and(here) {
                topics |= Topic::Country.bit();
            }
            let guide = guide.key(&channel.guide, &channel.name).map(str::to_owned);
            all.push(Station { place: Place::Listed(at), topics, guide });
        }
        for (at, added) in added.iter().enumerate() {
            let name = topics::without_label(&added.title.name);
            let plain = plain_name(name);
            if !plain.is_empty() && !names.insert(plain) {
                continue;
            }
            let here = country.is_some_and(|country| country.has_name(&added.title.name, ""));
            let topics = added.topics | if here { Topic::Country.bit() } else { 0 };
            let guide = guide.key("", &added.title.name).or_else(|| guide.key("", name)).map(str::to_owned);
            all.push(Station { place: Place::Added(at), topics, guide });
        }
        Self { listed, added, guide, all, shows: Mutex::default() }
    }

    fn id(&self, place: Place) -> &str {
        match place {
            Place::Listed(at) => &self.listed[at].id,
            Place::Added(at) => &self.added[at].title.id,
        }
    }

    fn has_logo(&self, place: Place) -> bool {
        match place {
            Place::Listed(at) => self.listed[at].logo.is_some(),
            Place::Added(at) => logo_of(&self.added[at].title).is_some(),
        }
    }

    fn on(&self, key: Option<&str>, now: i64) -> Option<&Programme> {
        self.guide.at(key?).iter().find(|programme| programme.start <= now && now < programme.end)
    }

    fn live(&self, place: Place, topics: Topics, guide: Option<&str>, now: i64) -> Live {
        let on = self.on(guide, now).cloned();
        let topics = on.as_ref().map(|on| on.topics).filter(|topics| *topics != 0).unwrap_or(topics);
        let (name, logo, title) = match place {
            Place::Listed(at) => {
                let channel = &self.listed[at];
                (topics::without_label(&channel.name), channel.logo.clone(), None)
            }
            Place::Added(at) => {
                let title = &self.added[at].title;
                (topics::without_label(&title.name), logo_of(title), Some(title.clone()))
            }
        };
        let id = self.id(place).to_owned();
        Live { id, name: name.trim().to_owned(), logo, title, guide: guide.map(str::to_owned), on, topics, event: None }
    }

    /// The channels with these ids, in their order.
    fn of_viewer(&self, ids: &[&String], now: i64) -> Vec<Live> {
        let wanted: HashSet<&str> = ids.iter().map(|id| id.as_str()).collect();
        let known: HashMap<&str, &Station> = self
            .all
            .iter()
            .map(|station| (self.id(station.place), station))
            .filter(|(id, _)| wanted.contains(id))
            .collect();
        let mut seen = HashSet::new();
        ids.iter()
            .filter(|id| seen.insert(id.as_str()))
            .filter_map(|id| known.get(id.as_str()))
            .map(|station| self.live(station.place, station.topics, station.guide.as_deref(), now))
            .collect()
    }

    /// The channels of a topic: the viewer's own and those of the country before the others, each with those that show
    /// something of it now first. Also how many there are.
    fn about(&self, topic: Topic, viewer: &Viewer, most: usize) -> (Vec<Live>, usize) {
        if topic == Topic::Mine {
            let ids: Vec<&String> = viewer.favourites.iter().chain(&viewer.recent).collect();
            let mut found = self.of_viewer(&ids, viewer.now);
            let count = found.len();
            found.truncate(most);
            return (found, count);
        }
        let mine: HashSet<&str> = viewer.favourites.iter().chain(&viewer.recent).map(|id| id.as_str()).collect();
        let mut found: Vec<([bool; 5], &Station)> = Vec::new();
        for station in &self.all {
            let on = self.on(station.guide.as_deref(), viewer.now);
            let shows = on.is_some_and(|on| on.topics & topic.bit() != 0);
            // A channel for films is one also while the guide calls its film a drama.
            if !shows && station.topics & topic.bit() == 0 {
                continue;
            }
            let own = mine.contains(self.id(station.place));
            let away = !own && station.topics & Topic::Country.bit() == 0;
            found.push(([away, !shows, !own, on.is_none(), !self.has_logo(station.place)], station));
        }
        found.sort_by_key(|(rank, _)| *rank);
        let count = found.len();
        let live = found.into_iter().take(most);
        let live = live
            .map(|(_, station)| self.live(station.place, station.topics, station.guide.as_deref(), viewer.now))
            .collect();
        (live, count)
    }

    /// The channels of the viewer's country in the playlists' order, or all when there are none. With a guide only
    /// those that it knows something about now.
    fn on_now(&self, viewer: &Viewer) -> OnNow {
        let of = |here: bool| -> Vec<(usize, bool)> {
            let stations = self.all.iter().filter(|station| !here || station.topics & Topic::Country.bit() != 0);
            stations
                .filter_map(|station| match station.place {
                    Place::Listed(at) => Some((at, self.on(station.guide.as_deref(), viewer.now).is_some())),
                    Place::Added(_) => None,
                })
                .collect()
        };
        let here = if viewer.everywhere { Vec::new() } else { of(true) };
        let of_country = !here.is_empty();
        let all = if of_country { here } else { of(false) };
        let told = all.iter().any(|(_, on)| *on);
        let channels = all.into_iter().filter(|(_, on)| *on || !told).map(|(at, _)| at).take(ON_NOW).collect();
        OnNow { channels, of_country }
    }

    /// The row and the tiles for Home.
    fn pick(&self, viewer: &Viewer) -> Picked {
        if self.all.is_empty() {
            return Picked::default();
        }
        // What was watched last, then the favourites.
        let ids: Vec<&String> = viewer.recent.iter().take(4).chain(&viewer.favourites).collect();
        let mut row = self.of_viewer(&ids, viewer.now);
        row.truncate(MINE_IN_ROW);

        let order = order(viewer.hour, viewer.weekend);
        let part = viewer.now / (3 * 3600);
        let mut counts = [0; Topic::ALL.len()];
        let mut lists: Vec<Vec<(Rank, &Station)>> = order.iter().map(|_| Vec::new()).collect();
        for station in &self.all {
            let on = self.on(station.guide.as_deref(), viewer.now);
            let shown = on.map_or(0, |on| on.topics);
            for topic in Topic::ALL {
                counts[topic as usize] += usize::from((station.topics | shown) & topic.bit() != 0);
            }
            if on.is_none() && !self.has_logo(station.place) {
                continue;
            }
            let ends = on.is_some_and(|on| on.share(viewer.now) > 0.85);
            let away = station.topics & Topic::Country.bit() == 0;
            let turn = turn_of(self.id(station.place), part);
            for (topic, list) in order.iter().zip(&mut lists) {
                if (station.topics | shown) & topic.bit() != 0 {
                    let rank = match on {
                        Some(_) if shown & topic.bit() != 0 => u8::from(ends),
                        Some(_) => 2 + u8::from(ends),
                        None => 4,
                    };
                    list.push(((away, rank, turn), station));
                }
            }
        }
        // Channels that say nothing about themselves are better than none.
        if lists.iter().all(Vec::is_empty) {
            let all = self.all.iter().filter(|station| self.has_logo(station.place));
            lists[0].extend(all.map(|station| ((false, 0, turn_of(self.id(station.place), part)), station)));
        }
        let mut lists: Vec<_> = lists
            .into_iter()
            .map(|mut list| {
                // Only the first few are needed of thousands.
                if list.len() > IN_ROW * 2 {
                    list.select_nth_unstable_by_key(IN_ROW * 2, |entry| entry.0);
                    list.truncate(IN_ROW * 2);
                }
                list.sort_unstable_by_key(|entry| entry.0);
                list.into_iter().peekable()
            })
            .collect();
        let mut there: HashSet<String> = row.iter().map(|live| live.id.clone()).collect();
        // The other countries only fill what the own one leaves.
        for others in [false, true] {
            while row.len() < IN_ROW {
                let before = row.len();
                for list in &mut lists {
                    while let Some((_, station)) = list.next_if(|((away, ..), _)| *away == others) {
                        if there.insert(self.id(station.place).to_owned()) {
                            row.push(self.live(station.place, station.topics, station.guide.as_deref(), viewer.now));
                            break;
                        }
                    }
                }
                if row.len() == before {
                    break;
                }
            }
        }
        row.truncate(IN_ROW);

        let (own, mine) = self.about(Topic::Mine, viewer, 12);
        let mut tiles: Vec<Topic> = order.to_vec();
        let watched = |topic: &Topic| own.iter().filter(|live| live.topics & topic.bit() != 0).count().min(3);
        tiles.sort_by_key(|topic| Reverse(watched(topic)));
        tiles.insert(0, Topic::Mine);
        counts[Topic::Mine as usize] = mine;
        let tiles = tiles.into_iter().map(|topic| (topic, counts[topic as usize]));
        Picked { row, tiles: tiles.filter(|(_, count)| *count > 0).collect(), on_now: self.on_now(viewer) }
    }
}

fn logo_of(title: &Title) -> Option<String> {
    title.logo.clone().or_else(|| title.poster.clone())
}

impl Live {
    pub fn art(&self) -> Option<String> {
        self.logo.as_ref().map(|logo| format!("{LOGO}{logo}"))
    }

    pub fn card(&self) -> Card {
        if let Some(event) = &self.event {
            return self.event_card(event);
        }
        let time = now() as i64;
        Card {
            id: self.id.as_str().into(),
            title: self.name.as_str().into(),
            caption: self.on.as_ref().map(|on| on.title.as_str()).unwrap_or_default().into(),
            progress: self.on.as_ref().map_or(0.0, |on| on.share(time).max(0.02)),
            ..Card::default()
        }
    }

    /// The picture of what it is about, for behind the screen.
    pub fn scene(&self) -> Option<String> {
        if let Some(event) = &self.event {
            return crate::collections::sport(event.kind).art();
        }
        let topic = Topic::ALL.into_iter().find(|topic| *topic != Topic::Country && self.topics & topic.bit() != 0);
        crate::covers::link(crate::collections::live_id(topic.unwrap_or(Topic::Mine))?)
    }

    pub fn hero(&self) -> Hero {
        let Some(on) = &self.on else {
            return Hero { title: self.name.as_str().into(), ..Hero::default() };
        };
        let left = (on.end - now() as i64 + 59).max(0) / 60;
        let facts = [
            self.name.clone(),
            format!("{} to {}", clock::at(on.start), clock::at(on.end)),
            format!("{} left", crate::playback::minutes((left * 60) as f64)),
        ];
        Hero {
            title: on.title.as_str().into(),
            meta: crate::app::texts(facts),
            overview: on.about.as_str().into(),
            ..Hero::default()
        }
    }

    /// Looks what is on now. True when something else began.
    fn renew(&mut self, stations: &Stations, now: i64) -> bool {
        if self.on.as_ref().is_some_and(|on| on.start <= now && now < on.end) {
            return false;
        }
        let on = stations.on(self.guide.as_deref(), now).cloned();
        let other = on != self.on;
        self.on = on;
        other
    }
}

impl App {
    /// Follows the channels for Home, once it has had time to show its other rows.
    pub fn start_airing(&mut self) {
        self.airing.clock.start(TimerMode::Repeated, Duration::from_secs(60), || with(App::airing_tick));
        Timer::single_shot(Duration::from_secs(3), || {
            with(|app| {
                app.load_live();
                app.load_added();
            });
        });
    }

    /// Reads the kept channels of the add-ons, and asks for them again when they are old.
    fn load_added(&mut self) {
        if self.airing.opened {
            return self.renew_added();
        }
        self.airing.opened = true;
        let folder = self.data_folder.clone();
        self.spawn(async move {
            let saved = tokio::task::spawn_blocking(move || {
                serde_json::from_slice::<Saved>(&std::fs::read(file(&folder)).ok()?).ok()
            });
            let saved = saved.await.ok().flatten().unwrap_or_default();
            post(move |app| {
                (app.airing.asked, app.airing.read) = (saved.asked, saved.read);
                if !saved.added.is_empty() {
                    app.airing.added = Arc::new(saved.added);
                    app.channels_known();
                }
                app.renew_added();
            });
        });
    }

    fn renew_added(&mut self) {
        let country = self.country();
        let requests = requests(&self.sources, country.as_ref());
        let asked: Vec<String> =
            requests.iter().map(|(request, _)| format!("{} {:?}", request.key(), request.genre)).collect();
        // The addresses can hold a login, so only their fingerprint is kept.
        let asked = if asked.is_empty() { String::new() } else { fingerprint(&asked.join("\n")) };
        let same = asked == self.airing.asked;
        if !same && !self.airing.added.is_empty() {
            // The add-ons are others now. Their channels go at once.
            self.airing.added = Arc::default();
            self.channels_known();
        }
        if self.airing.waiting || same && (requests.is_empty() || self.airing.read + ADDED_LASTS > now()) {
            return;
        }
        self.airing.asked.clone_from(&asked);
        self.airing.waiting = true;
        let (client, folder) = (self.client.clone(), self.data_folder.clone());
        self.spawn(async move {
            let added = ask(&client, requests).await;
            post(move |app| {
                app.airing.waiting = false;
                if app.airing.asked != asked {
                    return app.renew_added();
                }
                app.airing.read = now();
                let Some(added) = added else { return };
                let saved = Saved { asked, read: now(), added: added.clone() };
                if *app.airing.added != added {
                    app.airing.added = Arc::new(added);
                    app.channels_known();
                }
                app.runtime.spawn_blocking(move || {
                    if let Err(error) = replace_private(&file(&folder), &saved) {
                        eprintln!("The add-ons' channels can't be saved: {error}");
                    }
                });
            });
        });
    }

    /// The names of the add-ons' channels, for the guide.
    pub fn added_names(&self) -> Vec<String> {
        self.airing.added.iter().map(|added| topics::without_label(&added.title.name).to_owned()).collect()
    }

    fn viewer(&self) -> Viewer {
        let data = &self.store.data;
        let time = Local::now();
        let saved = data.saved.iter().filter(|title| matches!(title.kind.as_str(), "tv" | "channel"));
        Viewer {
            recent: data.recent_channels.clone(),
            favourites: data.favourite_channels.iter().chain(saved.map(|title| &title.id)).cloned().collect(),
            everywhere: data.live_country == crate::channels::page::EVERYWHERE,
            now: now() as i64,
            hour: time.hour(),
            weekend: time.weekday().number_from_monday() > 5,
        }
    }

    /// The channels or their guide changed. Sorts them anew, away from the UI.
    pub fn channels_known(&mut self) {
        self.airing.turn += 1;
        self.airing.picked.on_now = OnNow::default();
        let turn = self.airing.turn;
        let listed = self.live.rows.channels.borrow().clone();
        let guide = self.live.rows.guide.borrow().clone();
        let added = self.airing.added.clone();
        let viewer = self.viewer();
        let country = self.country();
        self.runtime.spawn_blocking(move || {
            let mine = viewer.favourites.iter().chain(&viewer.recent).cloned().collect();
            let stations = Stations::new(listed, added, guide, country.as_ref(), &mine);
            let picked = stations.pick(&viewer);
            let stations = Arc::new(stations);
            let known = stations.clone();
            post(move |app| {
                if app.airing.turn == turn {
                    app.airing.stations = known;
                    app.airing_picked(picked, viewer.now);
                }
            });
            // The games take longer the first time, and nothing else waits for them.
            sport::renew(&stations, turn);
        });
    }

    /// Chooses the channels for Home again when that was long ago.
    pub fn renew_airing(&mut self) {
        if self.airing.stations.all.is_empty() || self.airing.picked_at + PICK_LASTS > now() as i64 {
            return;
        }
        self.airing.picked_at = now() as i64;
        let (stations, viewer, turn) = (self.airing.stations.clone(), self.viewer(), self.airing.turn);
        self.runtime.spawn_blocking(move || {
            let picked = stations.pick(&viewer);
            post(move |app| {
                if app.airing.turn == turn {
                    app.airing_picked(picked, viewer.now);
                }
            });
        });
    }

    fn airing_picked(&mut self, picked: Picked, at: i64) {
        self.airing.picked_at = at;
        if self.airing.picked == picked {
            return;
        }
        let tiles = self.airing.picked.tiles != picked.tiles;
        let on_now = std::mem::replace(&mut self.airing.picked.on_now, picked.on_now.clone());
        if tiles || on_now != picked.on_now {
            if self.screen == Screen::Live {
                self.airing.picked.tiles.clone_from(&picked.tiles);
            }
            self.page_changed();
        }
        // While the viewer is in the row, its cards stay where they are. The next time Home opens it has the new ones.
        let row = self.shelves.get(self.home_row).filter(|_| self.touched && self.screen == Screen::Home);
        if row.is_some_and(|shelf| shelf.key == ROW || shelf.key == TILES) {
            self.airing.picked_at = 0;
            return;
        }
        self.airing.picked = picked;
        self.home_news();
    }

    /// What is on now for Live TV, and whether that is the chosen country's.
    pub fn on_now_here(&self) -> (Vec<usize>, bool) {
        let on_now = &self.airing.picked.on_now;
        (on_now.channels.clone(), on_now.of_country)
    }

    /// The country that was chosen in Live TV, or else the device's.
    fn country(&self) -> Option<Country> {
        let chosen = self.live_country().or_else(crate::personal::countries::here)?;
        Country::of(&chosen.0)
    }

    pub fn airing_row(&self) -> Vec<Item> {
        self.airing.picked.row.iter().cloned().map(Item::Live).collect()
    }

    /// The tiles that have channels.
    pub fn airing_tiles(&self) -> Vec<Item> {
        let folder = |topic: Topic| crate::collections::live(topic).map(Item::Tile);
        self.airing.picked.tiles.iter().filter_map(|(topic, _)| folder(*topic)).collect()
    }

    /// How many channels are in a tile.
    pub fn airing_count(&self, topic: Topic) -> usize {
        self.airing.picked.tiles.iter().find(|(known, _)| *known == topic).map_or(0, |(_, count)| *count)
    }

    /// Once a minute: what is on now, and how far it is.
    fn airing_tick(&mut self) {
        // Playlists, guides and add-ons are asked again when they are old.
        self.load_live();
        self.load_added();
        let (stations, time) = (self.airing.stations.clone(), now() as i64);
        let mut began = false;
        for live in &mut self.airing.picked.row {
            live.renew(&stations, time);
        }
        let mut show = |cards: &slint::VecModel<Card>, at: usize, item: &mut Item| {
            let Item::Live(live) = item else { return };
            began |= live.renew(&stations, time);
            let (Some(mut card), new) = (cards.row_data(at), live.card()) else { return };
            if card.caption != new.caption || (card.progress - new.progress).abs() > 0.004 {
                (card.caption, card.progress) = (new.caption, new.progress);
                cards.set_row_data(at, card);
            }
        };
        for (shelf, cards) in self.shelves.iter_mut().zip(&self.shelf_cards) {
            for (at, item) in shelf.items.iter_mut().enumerate().filter(|_| shelf.key == ROW) {
                show(cards, at, item);
            }
        }
        for (at, item) in self.grid.iter_mut().enumerate() {
            show(&self.grid_cards, at, item);
        }
        if let Some(folder) = &mut self.folder {
            folder.live.iter_mut().for_each(|live| {
                live.renew(&stations, time);
            });
        }
        self.follow_sport();
        if began && self.tv && self.screen == Screen::Home && !self.dock_focused {
            self.hero_from_focus();
        }
    }

    /// Loads the channels of a topic into the folder that is open.
    pub fn load_airing(&mut self, topic: Topic) {
        let (stations, viewer, turn) = (self.airing.stations.clone(), self.viewer(), self.folder_turn);
        self.runtime.spawn_blocking(move || {
            let (live, _) = stations.about(topic, &viewer, IN_FOLDER);
            post(move |app| {
                if app.folder_turn == turn && app.folder.is_some() {
                    app.airing_arrived(live);
                }
            });
        });
    }

    /// Opens a tile's channels.
    pub fn open_airing(&mut self, name: &str, topic: Topic, art: Option<String>) {
        self.leave_a_step();
        let lists = match topic {
            Topic::Sport => {
                self.renew_sport();
                self.sport_lists()
            }
            _ => vec![(name.to_owned(), crate::collections::List::Live(topic))],
        };
        self.show_folder(Folder::new(name.to_owned(), lists).with_art(art));
        self.show_focus();
    }

    /// Plays a channel at once, also an add-on's.
    pub fn play_live(&mut self, live: Live) {
        if let Some(event) = &live.event {
            return self.open_event(event);
        }
        match live.title {
            Some(title) => self.play_now(title),
            None => self.open_live(&live),
        }
    }

    /// Plays a channel, or opens the title of an add-on's.
    pub fn open_live(&mut self, live: &Live) {
        if let Some(event) = &live.event {
            return self.open_event(event);
        }
        if let Some(title) = &live.title {
            return self.open_title(title.clone());
        }
        // Up and down go through the channels that stand beside it.
        let beside = |items: &[Item]| -> Vec<String> {
            let live = items.iter().filter_map(|item| if let Item::Live(live) = item { Some(live) } else { None });
            live.filter(|live| live.title.is_none()).map(|live| live.id.clone()).collect()
        };
        let ids = if self.screen == Screen::Folder {
            beside(&self.grid)
        } else {
            self.shelves.iter().find(|shelf| shelf.key == ROW).map(|shelf| beside(&shelf.items)).unwrap_or_default()
        };
        self.watch_among(&live.id, &ids);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use nuvio_core::addons::AddonManifest;

    pub const NOW: i64 = 1_798_300_800;

    pub fn channel(name: &str, group: &str) -> Channel {
        let logo = Some("http://logo.test/1.png".into());
        Channel { id: format!("{group}/{name}"), name: name.into(), group: group.into(), logo, ..Channel::default() }
    }

    fn added(name: &str, topic: Topic) -> Added {
        let title = Title { id: format!("tv:{name}"), kind: "tv".into(), name: name.into(), ..Title::default() };
        Added { title, topics: topic.bit() }
    }

    /// A guide in which this channel shows something about a topic now.
    fn guide(entries: &[(&str, &str, &str)]) -> Guide {
        let programmes: serde_json::Map<String, serde_json::Value> = entries
            .iter()
            .map(|(name, title, category)| {
                let programme = Programme {
                    start: NOW - 600,
                    end: NOW + 1200,
                    title: (*title).into(),
                    topics: topics::of(category),
                    ..Programme::default()
                };
                (plain_name(name), serde_json::json!([programme]))
            })
            .collect();
        let names: HashMap<String, String> =
            entries.iter().map(|(name, ..)| (plain_name(name), plain_name(name))).collect();
        serde_json::from_value(serde_json::json!({ "programmes": programmes, "names": names })).unwrap()
    }

    fn viewer(recent: &[&str], favourites: &[&str], hour: u32) -> Viewer {
        let ids = |ids: &[&str]| ids.iter().map(|id| (*id).to_owned()).collect();
        Viewer { recent: ids(recent), favourites: ids(favourites), everywhere: false, now: NOW, hour, weekend: false }
    }

    pub fn stations(channels: Vec<Channel>, more: Vec<Added>, guide: Guide, country: Option<&str>) -> Stations {
        let country = country.and_then(Country::of);
        Stations::new(Arc::new(channels), Arc::new(more), Arc::new(guide), country.as_ref(), &HashSet::new())
    }

    fn names(found: &[Live]) -> Vec<&str> {
        found.iter().map(|live| live.name.as_str()).collect()
    }

    #[test]
    fn playlists_and_add_ons_are_one_list() {
        let channels = vec![
            channel("UK: Harbour Sport HD", "UK | Sports"),
            channel("UK: Harbour Sport", "UK | Sports"),
            channel("Lantern", "Kids"),
            channel("Midnight", "XXX"),
        ];
        let more = vec![added("Harbour Sport", Topic::Sport), added("Orbit", Topic::Sport)];
        let all = stations(channels, more, Guide::default(), None);
        let (sport, count) = all.about(Topic::Sport, &viewer(&[], &[], 20), 10);
        // The one from the playlist stays, once. The one from the add-on without a logo is last.
        assert_eq!((names(&sport), count), (vec!["Harbour Sport HD", "Orbit"], 2));
        assert!(sport[0].title.is_none() && sport[1].title.is_some());
        assert_eq!(all.all.len(), 3);
    }

    #[test]
    fn a_channel_joins_a_topic_while_it_shows_it() {
        let channels = vec![channel("One", "General"), channel("Pine Films", "Films"), channel("Two", "")];
        let guide = guide(&[("One", "The Long Coast", "Movie"), ("Two", "Second Half", "Sports")]);
        let all = stations(channels, Vec::new(), guide, None);
        let of = |topic| all.about(topic, &viewer(&[], &[], 20), 10).0;
        // What shows a film now is before a channel for films that says nothing.
        assert_eq!(names(&of(Topic::Films)), ["One", "Pine Films"]);
        assert_eq!(names(&of(Topic::Sport)), ["Two"]);
        assert_eq!(of(Topic::Sport)[0].on.as_ref().map(|on| on.title.as_str()), Some("Second Half"));
        let later = viewer(&[], &[], 20);
        let later = Viewer { now: NOW + 7200, ..later };
        assert_eq!(all.about(Topic::Sport, &later, 10).1, 0);
    }

    #[test]
    fn home_starts_with_the_viewer_s_own_and_mixes_the_rest() {
        let mut channels = Vec::new();
        for group in ["News", "Sport", "Films", "Kids"] {
            channels.extend((0..30).map(|at| channel(&format!("{group} {at}"), group)));
        }
        let all = stations(channels, Vec::new(), Guide::default(), None);
        let picked = all.pick(&viewer(&["Kids/Kids 3", "gone"], &["Sport/Sport 7", "Kids/Kids 3"], 20));
        assert_eq!(names(&picked.row)[..2], ["Kids 3", "Sport 7"]);
        assert_eq!(picked.row.len(), IN_ROW);
        let ids: HashSet<&str> = picked.row.iter().map(|live| live.id.as_str()).collect();
        assert_eq!(ids.len(), IN_ROW);
        for group in ["News", "Sport", "Films", "Kids"] {
            assert!(picked.row.iter().filter(|live| live.name.starts_with(group)).count() >= 5, "{group}");
        }
        let tiles: Vec<_> = picked.tiles.iter().map(|(topic, count)| (*topic, *count)).collect();
        // The viewer's own topics come before those of the evening.
        assert_eq!(
            tiles,
            [(Topic::Mine, 2), (Topic::Sport, 30), (Topic::Kids, 30), (Topic::Films, 30), (Topic::News, 30)]
        );
        assert_eq!(all.pick(&viewer(&[], &[], 7)).tiles[0].0, Topic::News);
    }

    #[test]
    fn channels_from_here_are_a_collection() {
        let channels = vec![channel("GR: One", "Various"), channel("Two", "Greece"), channel("Three", "France")];
        let all = stations(channels, Vec::new(), Guide::default(), Some("GR"));
        assert_eq!(names(&all.about(Topic::Country, &viewer(&[], &[], 20), 10).0), ["One", "Two"]);
    }

    #[test]
    fn channels_from_here_come_first_everywhere() {
        let mut channels: Vec<Channel> = (0..40).map(|at| channel(&format!("Far {at}"), "US | Films")).collect();
        channels.extend((0..5).map(|at| channel(&format!("Near {at}"), "GR | Films")));
        channels.push(Channel { country: "GR".into(), ..channel("Told", "Films") });
        let guide = guide(&[("Far 7", "The Long Coast", "Movie"), ("Near 3", "Harbour", "Movie")]);
        let all = stations(channels, Vec::new(), guide, Some("GR"));
        let (films, count) = all.about(Topic::Films, &viewer(&[], &["US | Films/Far 9"], 20), 50);
        // What is on comes first in each part, and a favourite counts as one from here.
        assert_eq!(names(&films)[..2], ["Near 3", "Far 9"]);
        assert_eq!((names(&films)[7], count), ("Far 7", 46));
        let row = all.pick(&viewer(&[], &[], 20)).row;
        assert_eq!(row.len(), IN_ROW);
        assert!(row[..6].iter().all(|live| !live.name.starts_with("Far")), "{:?}", names(&row));
    }

    #[test]
    fn a_favourite_is_never_the_one_left_out() {
        let channels = vec![channel("One HD", "News"), channel("One", "News")];
        let mine = HashSet::from(["News/One".to_owned()]);
        let all = Stations::new(Arc::new(channels), Arc::default(), Arc::default(), None, &mine);
        assert_eq!(names(&all.about(Topic::News, &viewer(&[], &["News/One"], 9), 10).0), ["One"]);
        assert_eq!(names(&all.about(Topic::Mine, &viewer(&[], &["News/One"], 9), 10).0), ["One"]);
    }

    #[test]
    fn nothing_shows_without_channels() {
        assert_eq!(Stations::default().pick(&viewer(&[], &[], 20)), Picked::default());
    }

    #[test]
    fn asks_add_ons_for_channels_by_genre() {
        let manifest = r#"{"id":"t","name":"T","version":"1","resources":["catalog"],"types":["tv","movie"],"catalogs":[
            {"type":"tv","id":"all","name":"Channels","extra":[{"name":"genre","options":["News","Greece","XXX","Various"]}]},
            {"type":"tv","id":"find","name":"Search","extra":[{"name":"search","isRequired":true}]},
            {"type":"tv","id":"by","name":"Sports","extra":[{"name":"genre","options":["A","B"],"isRequired":true}]},
            {"type":"movie","id":"top","name":"News"}]}"#;
        let sources = [Source { manifest: AddonManifest::parse("https://a.test/manifest.json", manifest).unwrap() }];
        let asked = requests(&sources, Country::of("GR").as_ref());
        let asked: Vec<_> =
            asked.iter().map(|(request, about)| (request.id.as_str(), request.genre.as_deref(), *about)).collect();
        let (news, sport, here) = (Topic::News.bit(), Topic::Sport.bit(), Topic::Country.bit());
        assert_eq!(
            asked,
            [
                ("all", None, 0),
                ("all", Some("News"), news),
                ("all", Some("Greece"), here),
                ("by", Some("A"), sport),
                ("by", Some("B"), sport)
            ]
        );
    }

    /// Fifty thousand channels are sorted in the time a page takes to open.
    #[test]
    fn a_huge_playlist_is_no_trouble() {
        let groups = ["UK | News", "Sports", "ΤΑΙΝΙΕΣ", "Kids", "Various", "US: Entertainment", "Music"];
        let channels = (0..50_000).map(|at| channel(&format!("UK: Channel {at}"), groups[at % 7])).collect();
        let start = std::time::Instant::now();
        let all = stations(channels, Vec::new(), Guide::default(), Some("GB"));
        let picked = all.pick(&viewer(&[], &[], 20));
        assert_eq!(picked.row.len(), IN_ROW);
        assert!(start.elapsed() < Duration::from_secs(20), "it took {:?}", start.elapsed());
    }
}
