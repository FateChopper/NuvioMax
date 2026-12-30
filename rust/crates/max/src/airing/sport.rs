//! Live sport out of the TV guide: the sports that are on now, the games of each, and the channels that show a game.

use std::cmp::Reverse;
use std::collections::HashMap;
use std::sync::{Arc, PoisonError};

use slint::Model;

use super::{IN_FOLDER, Live, Place, Station, Stations, now};
use crate::app::{App, post, texts};
use crate::art::Shape;
use crate::browse::Folder;
use crate::collections::{self, List};
use crate::home::Item;
use crate::live::Programme;
use crate::sports::{self, Kind, Show};
use crate::topics::Topic;
use crate::{Card, Screen, clock};

const HOUR: i64 = 3600;
/// Later today is this far at most.
const LATER: i64 = 12 * HOUR;
/// A channel that shows sport all day has no game.
const LONGEST: i64 = 7 * HOUR;
/// One channel begins with the talk before the game, another with the game.
const SAME_GAME: i64 = HOUR + HOUR / 2;
const SAME_START: i64 = HOUR / 4;
/// The programmes that were gone through reach far enough for so long.
const KEPT: i64 = HOUR / 2;
/// What is on is worked out again after so many seconds, a little less than from one tick of the clock to the next.
const MINUTE: i64 = 50;
/// What comes later in one sport.
const SOME: usize = 30;

/// One game or race, with the channels that show it.
#[derive(Debug, Clone, PartialEq)]
pub struct Event {
    key: String,
    pub title: String,
    /// The programme's title when the guide names the game only in its description.
    caption: Option<String>,
    pub start: i64,
    pub end: i64,
    pub kind: Kind,
    game: bool,
    /// The guide says that it is live, not only that it is on.
    live: bool,
    /// Whether a channel of the viewer's country shows it.
    here: bool,
    /// The ids and names of the channels, the own country's first.
    channels: Vec<(String, String)>,
    /// The first logo that one of them has.
    logo: Option<String>,
}

/// What is on in sport, and what comes later, by time.
#[derive(Debug, Default, PartialEq)]
pub struct Sport {
    pub live: Vec<Arc<Event>>,
    pub later: Vec<Arc<Event>>,
}

/// The programmes that are sport, and when they were gone through.
pub type Shows = Option<(i64, Arc<Vec<Shown>>)>;

/// A programme that is sport, by where its channel stands among the stations.
pub struct Shown {
    station: usize,
    start: i64,
    end: i64,
    show: Show,
}

impl Stations {
    /// Every programme of the next hours that is sport. Kept for a while, because [`Stations::sport`] is asked for
    /// every minute while someone looks at it.
    fn shows(&self, now: i64) -> Arc<Vec<Shown>> {
        let mut kept = self.shows.lock().unwrap_or_else(PoisonError::into_inner);
        if let Some((_, shown)) = kept.as_ref().filter(|(at, _)| (*at..*at + KEPT).contains(&now)) {
            return shown.clone();
        }
        let sport = Topic::Sport.bit();
        let mut shown = Vec::new();
        for (at, station) in self.all.iter().enumerate() {
            let Some(key) = &station.guide else { continue };
            let name = self.name(station.place);
            for programme in self.guide.at(key) {
                if programme.end <= now || programme.start > now + LATER + KEPT {
                    continue;
                }
                let about = programme.topics;
                let named = about != 0 || station.topics & sport == 0 && !sports::by_title(programme);
                if about & sport == 0 && named
                    || about & Topic::News.bit() != 0
                    || programme.end - programme.start > LONGEST
                {
                    continue;
                }
                if let Some(show) = sports::show(programme, name) {
                    shown.push(Shown { station: at, start: programme.start, end: programme.end, show });
                }
            }
        }
        let shown = Arc::new(shown);
        *kept = Some((now, shown.clone()));
        shown
    }

    fn name(&self, place: Place) -> &str {
        match place {
            Place::Listed(at) => &self.listed[at].name,
            Place::Added(at) => &self.added[at].title.name,
        }
    }

    /// What is on now and later in sport, one entry for all channels that show the same.
    pub fn sport(&self, now: i64) -> Sport {
        let mut live: HashMap<&str, Vec<&Shown>> = HashMap::new();
        let mut later: HashMap<&str, Vec<Vec<&Shown>>> = HashMap::new();
        let shows = self.shows(now);
        for shown in shows.iter() {
            if shown.end <= now || shown.start > now + LATER {
                continue;
            }
            if shown.start <= now {
                live.entry(&shown.show.key).or_default().push(shown);
                continue;
            }
            let same = later.entry(&shown.show.key).or_default();
            let apart = if shown.show.game { SAME_GAME } else { SAME_START };
            match same.iter_mut().find(|group| (group[0].start - shown.start).abs() < apart) {
                Some(group) => group.push(shown),
                None => same.push(vec![shown]),
            }
        }
        let soon = now + SAME_GAME;
        let mut after: HashMap<Kind, Vec<Arc<Event>>> = HashMap::new();
        for (key, groups) in later {
            // A game that is on isn't also to come.
            for group in groups.iter().filter(|group| !live.contains_key(key) || group[0].start >= soon) {
                let event = self.event(group);
                after.entry(event.kind).or_default().push(Arc::new(event));
            }
        }
        let mut live: Vec<_> = live.values().map(|group| Arc::new(self.event(group))).collect();
        // The own country's first, then games, and what more channels show is what more people want to see.
        live.sort_by(|one, other| {
            let rank = |event: &Event| {
                (!event.here, !event.game, !event.live, Reverse(event.channels.len()), Reverse(event.start))
            };
            rank(one).cmp(&rank(other)).then_with(|| one.key.cmp(&other.key))
        });
        let mut later: Vec<_> = after.into_values().flat_map(nearest).collect();
        by_time(&mut later);
        Sport { live, later }
    }

    fn event(&self, group: &[&Shown]) -> Event {
        let here = |shown: &&Shown| self.all[shown.station].topics & Topic::Country.bit() != 0;
        let mut group = group.to_vec();
        group.sort_by_key(|shown| (!here(shown), shown.station));
        let first = group[0];
        let mut stations: Vec<&Station> = group.iter().map(|shown| &self.all[shown.station]).collect();
        stations.dedup_by_key(|station| station.place);
        let logo = |place| match place {
            Place::Listed(at) => self.listed[at].logo.clone(),
            Place::Added(at) => super::logo_of(&self.added[at].title),
        };
        let name = |place| crate::topics::without_label(self.name(place)).trim().to_owned();
        Event {
            key: first.show.key.clone(),
            title: first.show.title.clone(),
            caption: first.show.caption.clone(),
            start: first.start,
            end: first.end,
            // One channel may say more than the other.
            kind: group.iter().map(|shown| shown.show.kind).find(|kind| *kind != Kind::Other).unwrap_or(Kind::Other),
            game: first.show.game,
            live: group.iter().any(|shown| shown.show.live),
            here: here(&first),
            logo: stations.iter().find_map(|station| logo(station.place)),
            channels: stations.iter().map(|station| (self.id(station.place).to_owned(), name(station.place))).collect(),
        }
    }
}

fn by_time(events: &mut [Arc<Event>]) {
    events.sort_by(|one, other| (one.start, &one.key).cmp(&(other.start, &other.key)));
}

/// Those that someone wants to see most, by time: the own country's before the others, and games before the rest.
fn nearest(mut events: Vec<Arc<Event>>) -> Vec<Arc<Event>> {
    by_time(&mut events);
    events.sort_by_key(|event| (!event.here, !event.game));
    events.truncate(SOME);
    by_time(&mut events);
    events
}

impl Sport {
    /// The sports that are on, with how many games: the own country's and those with the most games first, and what
    /// is no known sport last.
    fn kinds(&self) -> Vec<(Kind, usize)> {
        let mut found: Vec<_> = Kind::ALL
            .into_iter()
            .filter_map(|kind| {
                let events: Vec<_> = self.of(kind).collect();
                let here = events.first()?.here;
                let games = events.iter().filter(|event| event.game).count();
                Some(((kind == Kind::Other, !here, Reverse(games)), (kind, events.len())))
            })
            .collect();
        found.sort_by_key(|(rank, _)| *rank);
        found.into_iter().map(|(_, kind)| kind).collect()
    }

    fn of(&self, kind: Kind) -> impl Iterator<Item = &Arc<Event>> {
        self.live.iter().filter(move |event| event.kind == kind)
    }

    /// What to show of a list. None when it isn't about sport.
    fn items(&self, list: &List) -> Option<Vec<Item>> {
        let events: Vec<Arc<Event>> = match list {
            List::Sports => {
                return Some(self.kinds().into_iter().map(|(kind, _)| Item::Tile(collections::sport(kind))).collect());
            }
            List::Games(kind) => self.of(*kind).take(IN_FOLDER).cloned().collect(),
            List::Later(Some(kind)) => self.later.iter().filter(|event| event.kind == *kind).cloned().collect(),
            List::Later(None) => nearest(self.later.clone()),
            _ => return None,
        };
        Some(events.into_iter().map(|event| Item::Live(Live::of(event))).collect())
    }

    /// The tabs of all sports, or of one. Empty when the guide knows of nothing.
    fn lists(&self, kind: Option<Kind>) -> Vec<(String, List)> {
        let wanted = |event: &Arc<Event>| kind.is_none_or(|kind| event.kind == kind);
        let on = self.live.iter().any(wanted).then(|| ("On now", kind.map_or(List::Sports, List::Games)));
        let later = self.later.iter().any(wanted).then_some(("Later today", List::Later(kind)));
        on.into_iter().chain(later).map(|(name, list)| (name.to_owned(), list)).collect()
    }
}

impl Event {
    fn is_on(&self, now: i64) -> bool {
        self.start <= now && now < self.end
    }

    /// "Live · Harbour One, Orbit" or "20:45 · Harbour One".
    fn line(&self, now: i64) -> String {
        let when = match (self.is_on(now), self.live) {
            (true, true) => "Live".to_owned(),
            (true, false) => "On now".to_owned(),
            _ => clock::at(self.start),
        };
        let names: Vec<&str> = self.channels.iter().take(3).map(|(_, name)| name.as_str()).collect();
        format!("{when} · {}", names.join(", "))
    }

    /// What stands under the title once it is open.
    fn told(&self, now: i64) -> String {
        let time = format!("{} to {}", clock::at(self.start), clock::at(self.end));
        let when = match (self.is_on(now), self.live) {
            (true, true) => format!("Live · {time}"),
            (true, false) => format!("On now · {time}"),
            _ => time,
        };
        self.caption.as_ref().map_or_else(|| when.clone(), |caption| format!("{when} · {caption}"))
    }
}

impl Live {
    /// A game on a card, with the logo of the first channel that shows it.
    fn of(event: Arc<Event>) -> Self {
        Self {
            id: format!("game:{}:{}", event.start, event.key),
            name: event.title.clone(),
            logo: event.logo.clone(),
            title: None,
            guide: None,
            on: None,
            topics: Topic::Sport.bit(),
            event: Some(event),
        }
    }

    pub(super) fn event_card(&self, event: &Event) -> Card {
        let time = now() as i64;
        let on = Programme { start: event.start, end: event.end, ..Programme::default() };
        Card {
            id: self.id.as_str().into(),
            title: self.name.as_str().into(),
            caption: event.line(time).into(),
            progress: if event.is_on(time) { on.share(time).max(0.02) } else { 0.0 },
            ..Card::default()
        }
    }
}

/// Works out which games are on, and shows them unless the channels are others by then.
pub(super) fn renew(stations: &Stations, turn: u64) {
    let sport = stations.sport(now() as i64);
    post(move |app| {
        if app.airing.turn == turn {
            (app.airing.sport, app.airing.sport_at) = (Arc::new(sport), now() as i64);
            app.sport_known();
        }
    });
}

impl App {
    /// The tabs that the open folder would have now, if it is about sport.
    fn tabs_now(&self) -> Option<Vec<(String, List)>> {
        let folder = self.folder.as_ref().filter(|_| self.screen == Screen::Folder)?;
        folder.lists.iter().find_map(|(_, list)| match list {
            List::Live(Topic::Sport) => Some(self.sport_lists()),
            List::Games(kind) | List::Later(Some(kind)) => Some(self.airing.sport.lists(Some(*kind))),
            _ => None,
        })
    }

    /// The tabs of the collection of sport: what is on now by sport, what comes later, and every sports channel.
    pub(super) fn sport_lists(&self) -> Vec<(String, List)> {
        let mut lists = self.airing.sport.lists(None);
        let all = if lists.is_empty() { "Sports" } else { "All channels" };
        lists.push((all.to_owned(), List::Live(Topic::Sport)));
        lists
    }

    /// Opens the games of a sport.
    pub fn open_sport(&mut self, kind: Kind) {
        let lists = self.airing.sport.lists(Some(kind));
        if lists.is_empty() {
            return;
        }
        let folder = collections::sport(kind);
        self.leave_a_step();
        self.show_folder(Folder::new(folder.title.to_owned(), lists).with_art(folder.art()));
        self.show_focus();
    }

    /// Plays a game that only one channel shows, or opens the channels that do.
    pub(super) fn open_event(&mut self, event: &Arc<Event>) {
        if let ([(id, _)], true) = (event.channels.as_slice(), event.is_on(now() as i64)) {
            let known = self.airing.stations.of_viewer(&[id], now() as i64);
            if let Some(live) = known.into_iter().next() {
                return self.play_live(live);
            }
        }
        self.leave_a_step();
        let lists = vec![(event.title.clone(), List::Game(event.clone()))];
        let art = collections::sport(event.kind).art();
        self.show_folder(Folder::new(event.title.clone(), lists).with_art(art));
        self.show_focus();
    }

    /// How many games of a sport are on, for its card.
    pub fn sport_count(&self, kind: Kind) -> usize {
        self.airing.sport.of(kind).count()
    }

    /// Fills the open folder when it is about sport. False when it isn't.
    pub fn load_sport(&mut self, list: &List) -> bool {
        if let List::Game(event) = list {
            let ids: Vec<&String> = event.channels.iter().map(|(id, _)| id).collect();
            let live = self.airing.stations.of_viewer(&ids, now() as i64);
            self.airing_arrived(live);
            return true;
        }
        let Some(items) = self.airing.sport.items(list) else { return false };
        self.sport_arrived(items);
        // Someone may have come back to it after a while.
        self.renew_sport();
        true
    }

    /// Names some of the games, or tells when the open one is.
    pub fn sport_line(&self, list: &List) -> Option<String> {
        if let List::Game(event) = list {
            return Some(event.told(now() as i64));
        }
        let titles = |events: Vec<&Arc<Event>>| {
            crate::browse::names(events.iter().filter(|event| event.game).map(|event| event.title.as_str()).collect())
        };
        match list {
            List::Sports => Some(titles(self.airing.sport.live.iter().collect())),
            List::Games(kind) => Some(titles(self.airing.sport.of(*kind).collect())),
            List::Later(kind) => {
                let wanted = |event: &&Arc<Event>| kind.is_none_or(|kind| event.kind == kind);
                Some(titles(self.airing.sport.later.iter().filter(wanted).collect()))
            }
            _ => None,
        }
    }

    /// Once a minute, but only while someone looks at sport: which games began and ended.
    pub(super) fn follow_sport(&mut self) {
        if self.tabs_now().is_some() {
            self.renew_sport();
        }
    }

    /// Works out what is on again when that was some time ago, away from the UI.
    pub(super) fn renew_sport(&mut self) {
        if self.airing.sport_at + MINUTE > now() as i64 {
            return;
        }
        self.airing.sport_at = now() as i64;
        let (stations, turn) = (self.airing.stations.clone(), self.airing.turn);
        self.runtime.spawn_blocking(move || renew(&stations, turn));
    }

    /// Adds the tabs that the open folder didn't have yet, and leaves out those with nothing in them any more. The
    /// chosen one stays chosen.
    fn renew_tabs(&mut self, lists: Vec<(String, List)>) {
        let Some(folder) = self.folder.as_mut().filter(|folder| folder.lists != lists) else { return };
        let names = |lists: &[(String, List)]| {
            if lists.len() > 1 { lists.iter().map(|(name, _)| name.clone()).collect() } else { Vec::new() }
        };
        let place = |tab: usize| {
            let list = folder.lists.get(tab).map(|(_, list)| list);
            lists.iter().position(|(_, known)| Some(known) == list)
        };
        let (chosen, focused) = (place(folder.tab), place(self.col));
        let tabs = names(&lists);
        folder.lists = lists;
        folder.tab = chosen.unwrap_or(0);
        folder.tab_scroll = folder.tab_scroll.min(folder.tab);
        let (tab, scroll) = (folder.tab, folder.tab_scroll as i32);
        if self.zone == 0 {
            (self.zone, self.col) = if tabs.is_empty() { (1, 0) } else { (0, focused.unwrap_or(tab)) };
        }
        self.ui(|ui| {
            ui.set_grid_tabs(texts(tabs));
            ui.set_grid_tab(tab as i32);
            ui.set_grid_tab_scroll(scroll);
        });
        if chosen.is_none() {
            if let Some(folder) = &mut self.folder {
                (folder.next, folder.loading) = (Some(0), false);
                folder.live.clear();
            }
            self.folder_turn += 1;
            self.load_more();
        }
        self.show_focus();
    }

    /// Shows the games as they are now in the folder that is open. The focus stays on its card.
    pub(super) fn sport_known(&mut self) {
        if let Some(tabs) = self.tabs_now().filter(|tabs| !tabs.is_empty()) {
            self.renew_tabs(tabs);
        }
        let list = self.folder.as_ref().filter(|_| self.screen == Screen::Folder);
        let Some((_, list)) = list.and_then(|folder| folder.lists.get(folder.tab)) else { return };
        let Some(items) = self.airing.sport.items(list) else { return };
        let ids = |items: &[Item]| -> Vec<slint::SharedString> {
            items.iter().map(|item| item.card(false, Shape::Wide).id).collect()
        };
        let (before, after) = (ids(&self.grid), ids(&items));
        if before == after {
            self.grid = items;
            for (at, item) in self.grid.iter().enumerate() {
                let (Some(mut card), new) = (self.grid_cards.row_data(at), self.grid_card(item)) else { continue };
                if card.caption != new.caption
                    || card.badge != new.badge
                    || (card.progress - new.progress).abs() > 0.004
                {
                    (card.caption, card.badge, card.progress) = (new.caption, new.badge, new.progress);
                    self.grid_cards.set_row_data(at, card);
                }
            }
            return;
        }
        let focused = (self.zone == 1).then(|| self.row * self.columns() + self.col);
        let scroll = self.grid_scroll;
        self.sport_arrived(items);
        if let Some(at) = focused.filter(|_| !after.is_empty()) {
            let place = before.get(at).and_then(|id| after.iter().position(|known| known == id));
            let (at, columns) = (place.unwrap_or(at).min(after.len() - 1), self.columns());
            (self.row, self.col) = (at / columns, at % columns);
            self.grid_scroll = scroll.min(self.row);
            let scroll = self.grid_scroll as i32;
            self.ui(|ui| ui.set_grid_scroll(scroll));
            self.show_focus();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::super::tests::{NOW, channel, stations};
    use super::*;
    use crate::live::{Channel, Guide, plain_name};

    fn guide(shown: &[(&str, &str, &str, f64, f64)]) -> Guide {
        let mut programmes = serde_json::Map::new();
        let mut names = HashMap::new();
        for (name, title, about, start, end) in shown {
            let at = |hours: &f64| NOW + (hours * HOUR as f64) as i64;
            let programme = Programme {
                start: at(start),
                end: at(end),
                title: (*title).into(),
                about: (*about).into(),
                ..Programme::default()
            };
            let list = programmes.entry(plain_name(name)).or_insert_with(|| serde_json::json!([]));
            list.as_array_mut().unwrap().push(serde_json::json!(programme));
            names.insert(plain_name(name), plain_name(name));
        }
        serde_json::from_value(serde_json::json!({ "programmes": programmes, "names": names })).unwrap()
    }

    fn titles(events: &[Arc<Event>]) -> Vec<&str> {
        events.iter().map(|event| event.title.as_str()).collect()
    }

    #[test]
    fn channels_that_show_one_game_are_together() {
        let channels = [("Far", "US"), ("Near", "GR"), ("Late", "US"), ("Race", "US"), ("Talk", "US")];
        let channels = channels.map(|(name, country)| channel(name, &format!("{country} | Sports"))).to_vec();
        let guide = guide(&[
            ("Far", "Football: Man Utd v Rovers FC", "Live.", -1.0, 1.0),
            ("Near", "Football", "Live: Rovers v Manchester United in the cup.", -0.5, 1.0),
            ("Late", "Manchester United v Rovers", "", 0.5, 2.0),
            ("Race", "Formula 1", "", -1.0, 1.0),
            ("Talk", "Harbour v Orbit", "", 2.0, 4.0),
        ]);
        let all = stations(channels, Vec::new(), guide, Some("GR"));
        let sport = all.sport(NOW);
        assert_eq!(sport.kinds(), [(Kind::Football, 1), (Kind::Motor, 1)]);
        let game = &sport.live[0];
        let names: Vec<&str> = game.channels.iter().map(|(_, name)| name.as_str()).collect();
        assert_eq!((game.title.as_str(), names), ("Rovers v Manchester United", vec!["Near", "Far"]));
        assert!(game.live && game.game && !sport.live[1].live);
        assert_eq!(game.line(NOW), "Live · Near, Far");
        assert_eq!(sport.live[1].line(NOW), "On now · Race");
        // The game that is on isn't also to come.
        assert_eq!(titles(&sport.later), ["Harbour v Orbit"]);
        // Sports, then games, then what comes later. A sport without later games has no such tab.
        let tabs = |kind| sport.lists(kind).into_iter().map(|(name, _)| name).collect::<Vec<_>>();
        assert_eq!(tabs(None), ["On now", "Later today"]);
        assert_eq!(tabs(Some(Kind::Football)), ["On now"]);
        assert_eq!(tabs(Some(Kind::Golf)), [""; 0]);
        assert_eq!(sport.items(&List::Games(Kind::Football)).map(|items| items.len()), Some(1));
        assert!(sport.items(&List::Live(Topic::Sport)).is_none());
    }

    #[test]
    fn a_channel_for_everything_shows_sport_too() {
        let channels = ["One", "Two", "Three", "Four"].map(|name| channel(name, "General")).to_vec();
        let guide = guide(&[
            ("One", "NHL: Harbour v Orbit", "", -1.0, 1.0),
            ("Two", "Kids v Parents", "", -1.0, 1.0),
            ("Three", "The Football Academy", "", -1.0, 1.0),
            ("Four", "Football: City v Rovers", "", -4.0, 4.0),
        ]);
        assert_eq!(titles(&stations(channels, Vec::new(), guide, None).sport(NOW).live), ["Harbour v Orbit"]);
    }

    #[test]
    fn what_comes_later_has_the_own_country_s_and_every_sport() {
        let names: Vec<String> = (0..200).map(|at| format!("Far {at}")).collect();
        let games: Vec<String> = (0..200).map(|at| format!("Football: City {at} v Rovers {at}")).collect();
        let mut channels: Vec<Channel> = names.iter().map(|name| channel(name, "US | Sports")).collect();
        channels.extend([channel("Near", "GR | Sports"), channel("Race", "US | Sports")]);
        let mut shown: Vec<_> =
            (0..200).map(|at| (names[at].as_str(), games[at].as_str(), "", (at + 1) as f64 / 60.0, 5.0)).collect();
        shown.push(("Near", "Football: Harbour v Orbit", "", 6.0, 8.0));
        shown.push(("Race", "Formula 1", "", 7.0, 9.0));
        let sport = stations(channels, Vec::new(), guide(&shown), Some("GR")).sport(NOW);
        assert_eq!(sport.later.iter().filter(|event| event.kind == Kind::Football).count(), SOME);
        assert_eq!(titles(&sport.later)[SOME - 1..], ["Harbour v Orbit", "Formula 1"]);
        assert!(sport.later.is_sorted_by_key(|event| event.start));
        // All sports together show as many, and the own country's is still one of them.
        let soon = nearest(sport.later.clone());
        assert_eq!((soon.len(), soon.last().unwrap().title.as_str()), (SOME, "Harbour v Orbit"));
    }

    #[test]
    fn what_was_gone_through_moves_on_with_the_time() {
        let shown = [("One", "City v Rovers", "", 0.0, 2.0), ("One", "Harbour v Orbit", "", 20.0, 22.0)];
        let all = stations(vec![channel("One", "Sports")], Vec::new(), guide(&shown), None);
        assert_eq!((titles(&all.sport(NOW).live), all.sport(NOW).later.len()), (vec!["City v Rovers"], 0));
        assert_eq!(all.shows(NOW).len(), 1);
        assert_eq!(titles(&all.sport(NOW + 10 * HOUR).later), ["Harbour v Orbit"]);
        assert_eq!(titles(&all.sport(NOW + 21 * HOUR).live), ["Harbour v Orbit"]);
    }

    #[test]
    fn nothing_is_said_without_a_guide() {
        let sport = stations(vec![channel("One", "Sports")], Vec::new(), Guide::default(), None).sport(NOW);
        assert_eq!(sport, Sport::default());
        assert!(sport.lists(None).is_empty());
    }

    /// The most that is kept of a guide is gone through in a moment, and again each minute in far less.
    #[test]
    fn a_huge_guide_is_no_trouble() {
        let names: Vec<String> = (0..20_000).map(|at| format!("Channel {at}")).collect();
        let channels = names.iter().map(|name| channel(name, "Sports")).collect();
        let shown: Vec<_> = (0..120_000)
            .map(|at| {
                let start = (at / 20_000) as f64 * 2.0 - 1.0;
                (names[at % 20_000].as_str(), "Football: City v Rovers", "A long story about it.", start, start + 2.0)
            })
            .collect();
        let all = stations(channels, Vec::new(), guide(&shown), None);
        let start = std::time::Instant::now();
        assert_eq!(all.sport(NOW).live[0].channels.len(), 20_000);
        let first = start.elapsed();
        all.sport(NOW + 60);
        eprintln!("The first time took {first:?}, the next one {:?}", start.elapsed() - first);
        assert!(start.elapsed().as_secs() < 20);
    }
}
