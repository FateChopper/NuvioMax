//! The Live TV page: the viewer's channels, the ways in and what is on now. Behind them are all channels, a group's, the
//! groups themselves and what a search found.

use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::rc::Rc;

use slint::{Model, ModelNotify, ModelTracker};

use super::{Rows, count, search};
use crate::app::{App, Place, model, texts};
use crate::art::Shape;
use crate::desktop::Pick;
use crate::input::{Press, follow};
use crate::personal::countries;
use crate::store::now;
use crate::topics::{Topic, without_label};
use crate::{Card, Screen, TrackRow, clock};

// The parts of the page. The guide has 6 and 7.
const WAYS: usize = 0;
const CARDS: usize = 1;
const GROUPS: usize = 2;
const EMPTY: usize = 3;
const HEAD: usize = 5;
/// Not 8, which is the button that goes back, on every page of a computer.
const LETTERS: usize = 4;
const KEYS: usize = 9;

// What stands in the head.
const TO_GROUPS: usize = 0;
const TO_SEARCH: usize = 1;
const TO_MORE: usize = 2;

/// The rows of cards on the first page.
const OWN: usize = 0;
const ON_NOW: usize = 1;

const MOST_OWN: usize = 20;
const KEY_COLUMNS: usize = 6;
const GROUP_COLUMNS: usize = 3;
/// Groups that a search shows above its channels.
const FOUND_GROUPS: usize = 8;
/// More letters than this don't fit beside the cards.
const MOST_LETTERS: usize = 30;
const MOST_LATER: usize = 6;
const WAY_TOPICS: [Topic; 5] = [Topic::Sport, Topic::News, Topic::Films, Topic::Kids, Topic::Music];
/// Every country, as the choice is kept.
pub const EVERYWHERE: &str = "all";

#[derive(Debug, Clone, Default, PartialEq)]
pub enum Page {
    #[default]
    Front,
    /// Every channel by its name.
    All,
    Group(String),
    Groups,
    /// What a search found. Someone who chose the field on a TV has letters beside it.
    Found {
        keys: bool,
    },
}

/// Cards of channels that stand together. Only the ones that are drawn are ever made.
#[derive(Default)]
pub struct Strip {
    rows: Rc<Rows>,
    pub list: RefCell<Vec<usize>>,
    /// The channels' numbers are shown.
    numbered: Cell<bool>,
    notify: ModelNotify,
}

impl Strip {
    fn new(rows: &Rc<Rows>) -> Rc<Self> {
        Rc::new(Self { rows: rows.clone(), ..Self::default() })
    }

    fn at(&self, index: usize) -> Option<usize> {
        self.list.borrow().get(index).copied()
    }

    fn set(&self, list: Vec<usize>) {
        if *self.list.borrow() != list {
            *self.list.borrow_mut() = list;
            self.notify.reset();
        }
    }
}

impl Model for Strip {
    type Data = Card;

    fn row_count(&self) -> usize {
        self.list.borrow().len()
    }

    fn row_data(&self, index: usize) -> Option<Card> {
        self.rows.card(self.at(index)?, self.numbered.get())
    }

    fn model_tracker(&self) -> &dyn ModelTracker {
        &self.notify
    }
}

/// Where the viewer was, to come back to.
#[derive(Debug, Clone, Default)]
struct Spot {
    page: Page,
    query: String,
    focus: (usize, usize, usize),
    /// The channel with the focus. Watching one moves it to the front of its row.
    channel: Option<String>,
    cols: [usize; 2],
    scroll: usize,
}

pub struct Front {
    pub page: Page,
    /// The pages before this one.
    trail: Vec<Spot>,
    /// Set while something else plays or is open.
    kept: Option<Spot>,
    own: Rc<Strip>,
    on_now: Rc<Strip>,
    pub cards: Rc<Strip>,
    ways: Vec<Option<Topic>>,
    groups: Vec<(String, usize)>,
    /// The first channel of each letter.
    letters: Vec<(String, usize)>,
    /// The card that each of the two rows had last, and its first one in view.
    cols: [usize; 2],
    scrolls: [usize; 2],
    /// All channels by name. Made when someone wants to see them.
    by_name: RefCell<Vec<(usize, char)>>,
    /// The channel the page tells about.
    told: Option<usize>,
    /// The row and the channel with the focus when other channels arrived, until that row is there again.
    lost: Option<(usize, String)>,
    /// What the lines of the menu with countries stand for.
    countries: Vec<String>,
}

impl Front {
    pub fn new(rows: &Rc<Rows>) -> Self {
        let strip = || Strip::new(rows);
        Self {
            page: Page::Front,
            trail: Vec::new(),
            kept: None,
            own: strip(),
            on_now: strip(),
            cards: strip(),
            ways: Vec::new(),
            groups: Vec::new(),
            letters: Vec::new(),
            cols: [0; 2],
            scrolls: [0; 2],
            by_name: RefCell::default(),
            told: None,
            lost: None,
            countries: Vec::new(),
        }
    }

    fn strips(&self) -> [&Rc<Strip>; 3] {
        [&self.own, &self.on_now, &self.cards]
    }

    /// Something about the channels changed, such as what is on.
    pub fn tell(&self) {
        self.strips().into_iter().for_each(|strip| strip.notify.reset());
    }

    pub fn tell_card(&self, at: usize) {
        for strip in self.strips() {
            let index = strip.list.borrow().iter().position(|known| *known == at);
            if let Some(index) = index {
                strip.notify.row_changed(index);
            }
        }
    }

    /// Someone was here already and only looked at something else.
    pub fn is_kept(&self) -> bool {
        self.kept.is_some()
    }

    /// The channels are others now, so no place stands for the same one.
    pub fn forget(&mut self) {
        self.strips().into_iter().for_each(|strip| strip.set(Vec::new()));
        self.by_name.borrow_mut().clear();
        self.told = None;
    }
}

/// The letter a name stands under. All digits and signs share one.
fn letter_of(name: &str) -> char {
    let first = name.chars().next().filter(|letter| letter.is_alphabetic());
    first.and_then(|letter| letter.to_uppercase().next()).unwrap_or('#')
}

/// Every so many of a list that is too long, the first and the last among them.
fn thinned<T: Clone>(all: &[T], most: usize) -> Vec<T> {
    if all.len() <= most {
        return all.to_vec();
    }
    (0..most).map(|at| all[at * (all.len() - 1) / (most - 1)].clone()).collect()
}

impl App {
    // What the page shows

    /// Opens Live TV, or comes back to it after a channel.
    pub fn show_live_page(&mut self) {
        let kept = self.live.front.kept.take();
        let first = kept.is_none();
        self.live.front.trail.retain(|_| !first);
        self.go_to_spot(kept.unwrap_or_default());
        if first {
            self.focus_first();
        }
    }

    /// Remembers this place while a channel plays or another page is open.
    pub fn keep_page(&mut self) {
        if self.screen == Screen::Live {
            self.live.front.kept = Some(self.spot());
        }
    }

    fn spot(&self) -> Spot {
        // Computers scroll by themselves, so there the chosen card says how far.
        let by_card = !self.tv && self.zone == CARDS && self.live.front.page != Page::Front;
        Spot {
            page: self.live.front.page.clone(),
            query: self.live.filter.clone(),
            focus: (self.zone, self.row, self.col),
            channel: if self.zone == CARDS {
                self.card_at(self.row, self.col).and_then(|at| self.id_of(at))
            } else {
                None
            },
            cols: self.live.front.cols,
            scroll: if by_card { self.row } else { self.live.scroll },
        }
    }

    fn go_to_spot(&mut self, spot: Spot) {
        self.live.front.page = spot.page;
        self.live.front.cols = spot.cols;
        (self.live.front.told, self.live.front.lost) = (None, None);
        self.live.filter = spot.query;
        self.live.over = None;
        (self.zone, self.row, self.col) = spot.focus;
        if !self.tv {
            self.query.clone_from(&self.live.filter);
            let query = self.query.as_str().into();
            self.ui(|ui| ui.set_query(query));
        }
        self.fill_page();
        if let Some(index) = spot.channel.and_then(|id| self.index_of(self.row, &id)) {
            self.focus_card(self.row, index);
        }
        self.live.scroll = spot.scroll;
        self.stay_inside();
        self.live_moved();
    }

    fn id_of(&self, at: usize) -> Option<String> {
        Some(self.live.rows.channels.borrow().get(at)?.id.clone())
    }

    /// Where a channel stands in a row, or in the list.
    fn index_of(&self, row: usize, id: &str) -> Option<usize> {
        let strip = self.strip(row);
        let (list, channels) = (strip.list.borrow(), self.live.rows.channels.borrow());
        list.iter().position(|at| channels.get(*at).is_some_and(|channel| channel.id == id))
    }

    /// The channels are about to be others. The focus finds its own again once its row is there.
    pub fn lose_places(&mut self) {
        let here = self.screen == Screen::Live && self.zone == CARDS;
        let id = self.card_at(self.row, self.col).filter(|_| here).and_then(|at| self.id_of(at));
        if let Some(id) = id {
            self.live.front.lost = Some((self.row, id));
        }
        self.live.front.forget();
    }

    /// To another page, from which Back returns here.
    fn turn_live_to(&mut self, page: Page) {
        let spot = self.spot();
        self.live.front.trail.push(spot);
        self.go_to_spot(Spot { page, ..Spot::default() });
        self.focus_first();
    }

    /// To the page before this one. False on the first.
    pub fn page_back(&mut self) -> bool {
        if self.live.view.open {
            self.open_guide(false);
            return true;
        }
        let Some(spot) = self.live.front.trail.pop() else { return false };
        self.go_to_spot(spot);
        self.show_focus();
        true
    }

    pub fn can_page_back(&self) -> bool {
        self.screen == Screen::Live && !self.live.front.trail.is_empty()
    }

    /// Finds the channels of the page and hands everything to the screen.
    pub fn fill_page(&mut self) {
        let channels = self.live.rows.channels.borrow().clone();
        let page = self.live.front.page.clone();
        let mut letters = Vec::new();
        let mut groups: Vec<(String, usize)> = Vec::new();
        let list = match &page {
            Page::Front => {
                self.fill_front();
                (0..channels.len()).collect()
            }
            Page::All => {
                let sorted = self.by_name();
                for (index, (_, letter)) in sorted.iter().enumerate() {
                    if letters.last().is_none_or(|(known, _)| known != letter) {
                        letters.push((*letter, index));
                    }
                }
                sorted.into_iter().map(|(at, _)| at).collect()
            }
            Page::Group(name) => self.members(name),
            Page::Groups => {
                groups = self.live.groups.iter().map(|group| (group.name.clone(), group.members.len())).collect();
                groups.insert(0, ("All channels".into(), channels.len()));
                Vec::new()
            }
            Page::Found { .. } => {
                let known = self.live.groups.iter().filter(|group| search::is_group(&group.name, &self.live.filter));
                if !self.live.filter.trim().is_empty() {
                    groups = known.take(FOUND_GROUPS).map(|group| (group.name.clone(), group.members.len())).collect();
                }
                self.search_channels(&self.live.filter)
            }
        };
        let letters: Vec<(String, usize)> = thinned(&letters, MOST_LETTERS)
            .into_iter()
            .map(|(letter, index): (char, usize)| (letter.to_string(), index))
            .collect();
        *self.live.rows.list.borrow_mut() = list.clone();
        self.live.view.made = None;
        self.live.rows.notify.reset();
        let front = &mut self.live.front;
        front.cards.numbered.set(matches!(page, Page::Found { .. }));
        front.cards.set(if page == Page::Front { Vec::new() } else { list });
        let shown = |(name, members): &(String, usize)| TrackRow {
            title: name.as_str().into(),
            value: count(*members).into(),
            selected: false,
        };
        let group_rows = model(groups.iter().map(shown).collect());
        let letter_rows = texts(letters.iter().map(|(letter, _)| letter.as_str()));
        (front.groups, front.letters) = (groups, letters);
        let (title, kind) = match &page {
            Page::Front => (String::new(), 0),
            Page::All => ("All channels".to_owned(), 1),
            Page::Group(name) => (name.clone(), 2),
            Page::Groups => ("Every group".to_owned(), 3),
            Page::Found { .. } => (self.found_title(), 4),
        };
        let hint = self.found_hint();
        let (keys, query) = (page == Page::Found { keys: true }, self.live.filter.clone());
        let cards = self.live.front.cards.clone();
        self.ui(|ui| {
            ui.set_live_page(kind);
            ui.set_live_title(title.into());
            ui.set_live_hint(hint.into());
            ui.set_live_keys(keys);
            ui.set_live_query(query.into());
            ui.set_live_groups(group_rows);
            ui.set_live_letters(letter_rows);
            ui.set_live_cards(slint::ModelRc::from(cards));
        });
        self.show_live_note();
    }

    fn found_title(&self) -> String {
        let query = self.live.filter.trim();
        let number = !query.is_empty() && query.bytes().all(|letter| letter.is_ascii_digit());
        if number { format!("Channels beginning with {query}") } else { "Channels".into() }
    }

    /// Says what OK does while someone types a number.
    fn found_hint(&self) -> String {
        let query = self.live.filter.trim();
        if self.live.front.page != (Page::Found { keys: false }) || !query.bytes().all(|letter| letter.is_ascii_digit())
        {
            return String::new();
        }
        let first = self.live.rows.list.borrow().first().copied();
        let channels = self.live.rows.channels.borrow();
        let number = first.and_then(|at| channels.get(at)).map(|channel| channel.number.as_str());
        number
            .filter(|number| self.tv && !number.is_empty())
            .map(|number| format!("Press OK for {number}, or keep typing."))
            .unwrap_or_default()
    }

    fn members(&self, name: &str) -> Vec<usize> {
        let group = self.live.groups.iter().find(|group| group.name == name);
        group.map(|group| group.members.clone()).unwrap_or_default()
    }

    fn by_name(&self) -> Vec<(usize, char)> {
        let mut known = self.live.front.by_name.borrow_mut();
        if known.is_empty() {
            let channels = self.live.rows.channels.borrow();
            let names = channels.iter().map(|channel| search::searchable(without_label(&channel.name)));
            let mut names: Vec<(char, String, usize)> =
                names.enumerate().map(|(at, name)| (letter_of(&name), name, at)).collect();
            names.sort_unstable();
            *known = names.into_iter().map(|(letter, _, at)| (at, letter)).collect();
        }
        known.clone()
    }

    fn fill_front(&mut self) {
        let own = {
            let channels = self.live.rows.channels.borrow();
            let data = &self.store.data;
            let ids = data.favourite_channels.iter().chain(&data.recent_channels);
            let mut order: HashMap<&str, usize> = HashMap::new();
            for (at, id) in ids.enumerate() {
                order.entry(id).or_insert(at);
            }
            let mut places: Vec<(usize, usize)> = channels
                .iter()
                .enumerate()
                .filter_map(|(at, channel)| Some((*order.get(channel.id.as_str())?, at)))
                .collect();
            places.sort_unstable();
            places.into_iter().take(MOST_OWN).map(|(_, at)| at).collect::<Vec<_>>()
        };
        let all = self.live.rows.channels.borrow().len();
        let topics = WAY_TOPICS.map(|topic| (Some(topic), self.airing_count(topic)));
        let ways: Vec<_> = topics.into_iter().filter(|(_, count)| *count > 0).chain([(None, all)]).collect();
        let name =
            |topic: Option<Topic>| topic.and_then(crate::collections::live).map_or("All channels", |way| way.title);
        let rows = ways.iter().map(|(topic, channels)| TrackRow {
            title: name(*topic).into(),
            value: count(*channels).into(),
            selected: false,
        });
        let rows = model(rows.collect());
        let (on_now, of_country) = self.on_now_here();
        let country = self.live_country().filter(|_| of_country).map(|(_, name)| name).unwrap_or_default();
        let front = &mut self.live.front;
        front.ways = ways.into_iter().map(|(topic, _)| topic).collect();
        front.own.set(own);
        front.on_now.set(on_now);
        let (own, on_now) = (front.own.clone(), front.on_now.clone());
        self.ui(|ui| {
            ui.set_live_ways(rows);
            ui.set_live_country(country.into());
            ui.set_live_own(slint::ModelRc::from(own));
            ui.set_live_on(slint::ModelRc::from(on_now));
        });
    }

    /// Something the first page shows arrived or changed. The focus stays on its channel.
    pub fn page_changed(&mut self) {
        if self.screen != Screen::Live {
            return;
        }
        let was = self.pointed();
        let empty = self.zone == EMPTY;
        self.fill_page();
        let lost = self.live.front.lost.clone();
        if empty {
            self.focus_first();
        } else if let Some((row, index)) = lost.and_then(|(row, id)| Some((row, self.index_of(row, &id)?))) {
            self.live.front.lost = None;
            self.focus_card(row, index);
        } else if self.zone == CARDS
            && let Some(at) = was
        {
            let strip = self.strip(self.row).list.borrow().iter().position(|known| *known == at);
            if let Some(index) = strip {
                self.focus_card(self.row, index);
            }
        }
        self.stay_inside();
        self.live_moved();
        self.show_focus();
    }

    // The focus

    fn strip(&self, row: usize) -> Rc<Strip> {
        let front = &self.live.front;
        match (&front.page, row) {
            (Page::Front, OWN) => front.own.clone(),
            (Page::Front, _) => front.on_now.clone(),
            _ => front.cards.clone(),
        }
    }

    /// How many cards stand beside each other in a list.
    fn card_columns(&self) -> usize {
        match (self.tv, &self.live.front.page) {
            (false, _) => self.ui(|ui| ui.get_live_columns()).map_or(5, |columns| columns.max(1) as usize),
            (true, Page::Found { keys: true }) => 3,
            (true, _) => 5,
        }
    }

    /// Which of the cards of its row, or of the whole list, is meant.
    fn card_index(&self, row: usize, col: usize) -> usize {
        if self.live.front.page == Page::Front {
            return col;
        }
        // A line that waits outside of the list has no number.
        row.saturating_mul(self.card_columns()).saturating_add(col)
    }

    /// The channel of a card.
    pub fn card_at(&self, row: usize, col: usize) -> Option<usize> {
        self.strip(row).at(self.card_index(row, col))
    }

    /// The channel with the focus, or under the mouse.
    fn pointed(&self) -> Option<usize> {
        self.live.over.or_else(|| if self.zone == CARDS { self.card_at(self.row, self.col) } else { None })
    }

    /// The channel the page tells about. It stays while the focus is on something else.
    pub fn channel_told(&mut self) -> Option<usize> {
        if self.live.view.open {
            return self.live.rows.list.borrow().get(self.live.focus).copied();
        }
        let front = &self.live.front;
        let first = || front.own.at(0).or_else(|| front.on_now.at(0));
        let at = self.pointed().or(front.told).or_else(first);
        self.live.front.told = at;
        at
    }

    fn focus_card(&mut self, row: usize, index: usize) {
        let columns = self.card_columns();
        (self.zone, self.row, self.col) = if self.live.front.page == Page::Front {
            (CARDS, row, index)
        } else {
            (CARDS, index / columns, index % columns)
        };
    }

    /// The parts of the first page that have something, from top to bottom.
    fn stops(&self) -> Vec<(usize, usize)> {
        let has = |row: usize| self.strip(row).row_count() > 0;
        let parts = [(CARDS, OWN, has(OWN)), (WAYS, 0, true), (CARDS, ON_NOW, has(ON_NOW))];
        parts.into_iter().filter(|part| part.2).map(|(zone, row, _)| (zone, row)).collect()
    }

    /// To where a page begins.
    pub fn focus_first(&mut self) {
        let nothing = self.live.rows.channels.borrow().is_empty();
        let playing = self.live.rows.on.get();
        (self.zone, self.row, self.col) = match &self.live.front.page {
            _ if nothing => (EMPTY, 0, 0),
            _ if self.live.view.open => (6, self.live.focus, 0),
            Page::Front => match self.stops()[0] {
                (CARDS, row) => {
                    let strip = self.strip(row);
                    let list = strip.list.borrow();
                    (CARDS, row, playing.and_then(|on| list.iter().position(|at| *at == on)).unwrap_or(0))
                }
                (zone, row) => (zone, row, 0),
            },
            Page::Groups => (GROUPS, 0, 0),
            Page::Found { keys: true } => (KEYS, 0, 0),
            Page::Found { .. } if self.live.front.cards.row_count() == 0 => (HEAD, 0, TO_SEARCH),
            _ => (CARDS, 0, 0),
        };
        self.live_moved();
    }

    /// Keeps the focus on something that is there.
    fn stay_inside(&mut self) {
        let front = &self.live.front;
        let (page, groups, letters) = (front.page.clone(), front.groups.len(), front.letters.len());
        match self.zone {
            CARDS => {
                let cards = self.strip(self.row).row_count();
                if cards == 0 {
                    return self.focus_first();
                }
                let index = self.card_index(self.row, self.col).min(cards - 1);
                self.focus_card(self.row, index);
            }
            WAYS if page == Page::Front => self.col = self.col.min(self.live.front.ways.len() - 1),
            GROUPS if groups == 0 => self.focus_first(),
            LETTERS if letters == 0 => self.focus_first(),
            _ => {}
        }
    }

    fn head(&self) -> Vec<usize> {
        let mut head = Vec::new();
        if matches!(self.live.front.page, Page::All | Page::Group(_))
            && !self.live.view.open
            && !self.live.groups.is_empty()
        {
            head.push(TO_GROUPS);
        }
        // On computers the field in the bar searches.
        if self.tv {
            head.push(TO_SEARCH);
        }
        head.push(TO_MORE);
        head
    }

    pub fn enter_head(&mut self) {
        let head = self.head();
        let there = if self.live.front.page == Page::Front { TO_SEARCH } else { TO_GROUPS };
        (self.zone, self.row, self.col) = (HEAD, 0, if head.contains(&there) { there } else { head[0] });
    }

    /// Down from the head, or from the dock at the top.
    fn enter_page(&mut self) {
        if self.live.view.open {
            (self.zone, self.row, self.col) = (6, self.live.focus, 0);
        } else {
            self.focus_first();
        }
    }

    pub fn live_press(&mut self, press: Press) {
        self.live.front.lost = None;
        match (self.zone, press) {
            (6, _) => return self.guide_press(press),
            (HEAD, _) => self.head_press(press),
            (EMPTY, Press::Ok) if self.ui(|ui| ui.get_live_button()).unwrap_or(false) => return self.open_playlists(),
            (EMPTY, Press::Up) => self.enter_head(),
            (EMPTY, _) => self.press_from_dock(press),
            (KEYS, _) => self.keys_press(press),
            (LETTERS, _) => self.live_letters_press(press),
            (GROUPS, _) => self.groups_press(press),
            (WAYS, Press::Ok) => return self.take_way(self.col),
            (CARDS, Press::Ok) => {
                let Some(at) = self.card_at(self.row, self.col) else { return };
                let list = self.strip(self.row).list.borrow().clone();
                self.keep_page();
                *self.live.rows.list.borrow_mut() = list;
                return self.watch(at);
            }
            _ if self.live.front.page == Page::Front => self.front_press(press),
            _ => self.list_press(press),
        }
        self.live_moved();
    }

    fn head_press(&mut self, press: Press) {
        let head = self.head();
        let here = head.iter().position(|col| *col == self.col).unwrap_or(0);
        match press {
            Press::Left if here > 0 => self.col = head[here - 1],
            Press::Right if here + 1 < head.len() => self.col = head[here + 1],
            Press::Down => self.enter_page(),
            Press::Ok => match self.col {
                TO_GROUPS => self.turn_live_to(Page::Groups),
                TO_SEARCH => self.search_live_here(),
                _ => self.open_more(),
            },
            _ => self.press_from_dock(press),
        }
    }

    fn front_press(&mut self, press: Press) {
        let many = if self.zone == WAYS { self.live.front.ways.len() } else { self.strip(self.row).row_count() };
        match press {
            Press::Left if self.col > 0 => self.col -= 1,
            Press::Right => self.col = (self.col + 1).min(many.saturating_sub(1)),
            Press::Up | Press::Down => {
                let stops = self.stops();
                let row = if self.zone == CARDS { self.row } else { 0 };
                let here = stops.iter().position(|stop| *stop == (self.zone, row)).unwrap_or(0);
                if self.zone == CARDS {
                    self.live.front.cols[self.row.min(1)] = self.col;
                }
                let next = if press == Press::Down { Some(here + 1) } else { here.checked_sub(1) };
                match next.map(|next| stops.get(next)) {
                    None => self.enter_head(),
                    Some(Some((CARDS, row))) => {
                        (self.zone, self.row, self.col) = (CARDS, *row, self.live.front.cols[*row]);
                        self.stay_inside();
                    }
                    Some(Some((zone, row))) => {
                        // The way in below the card, as they are about as wide.
                        let across = self.col.saturating_sub(self.live.front.scrolls[self.row.min(1)]);
                        let ways = self.live.front.ways.len();
                        (self.zone, self.row, self.col) = (*zone, *row, across.min(ways - 1));
                    }
                    Some(None) => {}
                }
            }
            _ => self.press_from_dock(press),
        }
    }

    fn list_press(&mut self, press: Press) {
        let (columns, cards) = (self.card_columns(), self.live.front.cards.row_count());
        let index = self.card_index(self.row, self.col);
        match press {
            Press::Up if self.row > 0 => self.row -= 1,
            Press::Up if !self.live.front.groups.is_empty() => (self.zone, self.row, self.col) = (GROUPS, 0, 0),
            Press::Up => self.enter_head(),
            Press::Down if (self.row + 1) * columns < cards => {
                self.row += 1;
                self.stay_inside();
            }
            Press::Down => {}
            Press::Left if self.col > 0 => self.col -= 1,
            Press::Left if self.live.front.page == (Page::Found { keys: true }) => {
                (self.zone, self.row, self.col) = (KEYS, 0, KEY_COLUMNS - 1);
            }
            Press::Right if self.col + 1 < columns && index + 1 < cards => self.col += 1,
            Press::Right if !self.live.front.letters.is_empty() => {
                (self.zone, self.row, self.col) = (LETTERS, self.letter_at(index), 0);
            }
            Press::Right => {}
            _ => self.press_from_dock(press),
        }
    }

    /// The letter under which a channel of the list stands.
    fn letter_at(&self, index: usize) -> usize {
        self.live.front.letters.iter().rposition(|(_, first)| *first <= index).unwrap_or(0)
    }

    fn live_letters_press(&mut self, press: Press) {
        let letters = self.live.front.letters.len();
        match press {
            Press::Up if self.row > 0 => self.row -= 1,
            Press::Up => self.enter_head(),
            Press::Down => self.row = (self.row + 1).min(letters.saturating_sub(1)),
            Press::Left | Press::Ok => self.pick_letter(self.row),
            _ => {}
        }
    }

    /// Goes to the first channel with this letter.
    pub fn pick_letter(&mut self, letter: usize) {
        if let Some((_, index)) = self.live.front.letters.get(letter) {
            self.focus_card(0, *index);
            self.live.scroll = self.row;
            if !self.tv {
                let scroll = self.row as i32;
                self.ui(|ui| {
                    ui.set_live_scroll(scroll);
                    ui.set_live_jumps(ui.get_live_jumps() + 1);
                });
            }
        }
    }

    fn groups_press(&mut self, press: Press) {
        let groups = self.live.front.groups.len();
        let found = self.live.front.page != Page::Groups;
        let columns = if found { FOUND_GROUPS } else { self.group_columns() };
        let index = self.row * columns + self.col;
        match press {
            Press::Ok => self.pick_group(index),
            Press::Left if self.col > 0 => self.col -= 1,
            Press::Left if found && self.live.front.page == (Page::Found { keys: true }) => {
                (self.zone, self.row, self.col) = (KEYS, 0, KEY_COLUMNS - 1);
            }
            Press::Right if self.col + 1 < columns && index + 1 < groups => self.col += 1,
            Press::Up if self.row > 0 => self.row -= 1,
            Press::Up => self.enter_head(),
            Press::Down if found => {
                if self.live.front.cards.row_count() > 0 {
                    (self.zone, self.row, self.col) = (CARDS, 0, 0);
                }
            }
            Press::Down if (self.row + 1) * columns < groups => {
                self.row += 1;
                self.col = self.col.min(groups - 1 - self.row * columns);
            }
            Press::Left => self.press_from_dock(press),
            _ => {}
        }
    }

    fn group_columns(&self) -> usize {
        if self.tv {
            return GROUP_COLUMNS;
        }
        self.ui(|ui| ui.get_live_group_columns()).map_or(GROUP_COLUMNS, |columns| columns.max(1) as usize)
    }

    pub fn pick_group(&mut self, index: usize) {
        let Some((name, _)) = self.live.front.groups.get(index).cloned() else { return };
        if self.live.front.page != Page::Groups {
            return self.turn_live_to(Page::Group(name));
        }
        // Back leads to where the groups were opened, which may be this very list.
        let page = if index == 0 { Page::All } else { Page::Group(name) };
        self.live.front.trail.pop_if(|spot| spot.page == page);
        self.go_to_spot(Spot { page, ..Spot::default() });
        self.focus_first();
    }

    fn keys_press(&mut self, press: Press) {
        let keys: Vec<&str> = self.search_keys().collect();
        let here = self.row * KEY_COLUMNS + self.col;
        match press {
            Press::Ok => {
                if let Some(key) = keys.get(here) {
                    self.type_key(key);
                }
            }
            Press::Right if here + 1 >= keys.len() || self.col + 1 == KEY_COLUMNS => {
                if !self.live.front.groups.is_empty() {
                    (self.zone, self.row, self.col) = (GROUPS, 0, 0);
                } else if self.live.front.cards.row_count() > 0 {
                    (self.zone, self.row, self.col) = (CARDS, 0, 0);
                }
            }
            Press::Left if self.col == 0 => self.press_from_dock(press),
            Press::Up if self.row == 0 => self.enter_head(),
            _ => self.keyboard_move(press, KEY_COLUMNS, keys.len().div_ceil(KEY_COLUMNS), keys.len()),
        }
    }

    /// One of the ways in: a topic with its channels, or all of them.
    pub fn take_way(&mut self, at: usize) {
        let Some(way) = self.live.front.ways.get(at).copied() else { return };
        match way.and_then(|topic| Some((topic, crate::collections::live(topic)?))) {
            Some((topic, folder)) => {
                self.keep_page();
                self.open_airing(folder.title, topic, folder.art());
            }
            None => {
                self.turn_live_to(Page::All);
                self.show_focus();
            }
        }
    }

    pub fn open_playlists(&mut self) {
        self.keep_page();
        self.leave_a_step();
        self.open(Screen::Addons);
        (self.zone, self.row, self.col) = (1, 0, 0);
        self.show_focus();
    }

    // Searching

    /// Opens the search with letters to choose, for a remote.
    pub fn search_live_here(&mut self) {
        let keys = texts(self.search_keys());
        self.ui(|ui| ui.set_keys(keys));
        if !matches!(self.live.front.page, Page::Found { .. }) {
            return self.turn_live_to(Page::Found { keys: true });
        }
        self.live.front.page = Page::Found { keys: true };
        self.fill_page();
        self.focus_first();
    }

    /// Shows the channels that fit these words, whatever page is open. Without words it goes back to that page.
    pub fn find_live(&mut self, text: String) {
        self.live.front.lost = None;
        if self.live.view.open {
            self.open_guide(false);
        }
        let keys = self.live.front.page == Page::Found { keys: true };
        let found = matches!(self.live.front.page, Page::Found { .. });
        if text.is_empty() && !keys {
            if found {
                self.page_back();
            }
            return;
        }
        if !found {
            let spot = self.spot();
            self.live.front.trail.push(spot);
            self.live.front.page = Page::Found { keys: false };
        }
        self.live.filter = text;
        self.live.over = None;
        self.live.scroll = 0;
        self.fill_page();
        if !keys {
            self.focus_first();
        }
        self.live_moved();
        self.show_focus();
    }

    // Menus

    /// The menu behind the three dots.
    pub fn open_more(&mut self) {
        let (guide, open) = (!self.live.rows.guide.borrow().is_empty(), self.live.view.open);
        let mut rows = Vec::new();
        if guide {
            let text = if open { "Channels" } else { "TV guide" };
            rows.push((Pick::Guide(!open), text.to_owned(), false));
        }
        if self.has_wall() {
            rows.push((Pick::OpenWall, "Watch side by side".to_owned(), false));
        }
        if !self.store.data.reminders.is_empty() {
            rows.push((Pick::Reminders, "Reminders".to_owned(), false));
        }
        let language = crate::tongues::language(&self.store.data.settings.app_language);
        let country = crate::tongues::say(self.live_country().map_or("Everywhere", |(_, name)| name), language);
        rows.push((Pick::Countries, format!("Country: {country}"), false));
        rows.push((Pick::Playlists, "Playlists".to_owned(), false));
        self.live_menu(rows);
    }

    /// Below the button on computers, in the middle on a TV.
    fn live_menu(&mut self, rows: Vec<(Pick, String, bool)>) {
        let (x, y) = self.ui(|ui| (ui.get_live_more_x(), ui.get_live_more_y())).unwrap_or_default();
        self.show_menu(rows, None, String::new(), x, y);
    }

    pub fn open_countries(&mut self) {
        let mut all = vec![(EVERYWHERE.to_owned(), "Everywhere".to_owned())];
        let here = countries::here();
        let language = crate::tongues::language(&self.store.data.settings.app_language).to_owned();
        all.extend(here.iter().map(|(code, name)| (code.clone(), (*name).to_owned())));
        let mut others: Vec<(String, String)> = countries::all()
            .filter(|(code, _)| here.as_ref().is_none_or(|(known, _)| known != code))
            .map(|(code, name)| (code.to_owned(), name.to_owned()))
            .collect();
        others.sort_by_key(|(_, name)| crate::tongues::say(name, &language));
        all.append(&mut others);
        let chosen = self.live_country().map_or(EVERYWHERE.to_owned(), |(code, _)| code);
        let rows = all.iter().enumerate().map(|(at, (code, name))| (Pick::Country(at), name.clone(), *code == chosen));
        let rows = rows.collect();
        self.live.front.countries = all.into_iter().map(|(code, _)| code).collect();
        self.live_menu(rows);
    }

    pub fn pick_country(&mut self, at: usize) {
        let Some(code) = self.live.front.countries.get(at) else { return };
        let here = countries::here().is_some_and(|(known, _)| known == *code);
        // Someone who travels keeps getting the channels of where they are, unless they chose another country.
        self.store.data.live_country = if here { String::new() } else { code.clone() };
        self.store.save();
        self.channels_known();
    }

    /// The code and the name of the country whose channels come first, or none for everywhere.
    pub fn live_country(&self) -> Option<(String, &'static str)> {
        match self.store.data.live_country.as_str() {
            "" => countries::here(),
            EVERYWHERE => None,
            code => countries::all().find(|(known, _)| *known == code).map(|(code, name)| (code.to_owned(), name)),
        }
    }

    pub fn open_reminders(&mut self) {
        let known = &self.store.data.reminders;
        let line = |reminder: &crate::guide::Reminder| {
            format!("{}  {} · {}", clock::at(reminder.start), reminder.title, reminder.name)
        };
        let rows = known
            .iter()
            .map(|reminder| (Pick::Unremind(reminder.channel.clone(), reminder.start), line(reminder), true))
            .collect();
        self.live_menu(rows);
    }

    /// What one can do with a channel, and what it shows later.
    pub fn open_channel_menu(&mut self, at: usize, x: f32, y: f32) {
        let time = now() as i64;
        let (channels, guide) = (self.live.rows.channels.borrow().clone(), self.live.rows.guide.borrow().clone());
        let Some(channel) = channels.get(at) else { return };
        let favourite = self.store.data.favourite_channels.contains(&channel.id);
        let mine = if favourite { "Remove from your channels" } else { "Add to your channels" };
        let wall = if self.is_on_wall(at) { "Remove from side by side" } else { "Add to side by side" };
        let mut rows = vec![
            (Pick::Watch(at), "Watch".to_owned(), false),
            (Pick::Favourite(at), mine.to_owned(), false),
            (Pick::Wall(at), wall.to_owned(), false),
        ];
        let later = guide.of(channel).iter().filter(|programme| programme.start > time).take(MOST_LATER);
        rows.extend(later.map(|programme| {
            let text = format!("{}  {}", clock::at(programme.start), programme.title);
            (Pick::Remind(at, programme.start), text, self.reminded(Some(at), programme.start))
        }));
        self.show_menu(rows, None, String::new(), x, y);
        let name = without_label(&channel.name).into();
        self.ui(|ui| ui.set_menu_heading(name));
    }

    // Pictures

    /// The logos of the cards in view and a little around them, for a TV. Computers' cards ask by themselves.
    pub fn live_in_view(&mut self) {
        if self.live.view.open {
            return;
        }
        let mut wanted: Vec<usize> = Vec::new();
        if self.live.front.page == Page::Front {
            for (strip, scroll) in
                [&self.live.front.own, &self.live.front.on_now].into_iter().zip(self.live.front.scrolls)
            {
                wanted.extend(strip.list.borrow().iter().skip(scroll.saturating_sub(2)).take(10));
            }
        } else {
            let columns = self.card_columns();
            let first = self.live.scroll.saturating_sub(1) * columns;
            wanted.extend(self.live.front.cards.list.borrow().iter().skip(first).take(columns * 6));
        }
        wanted.into_iter().for_each(|at| self.card_logo(at));
    }

    pub fn card_logo(&mut self, at: usize) {
        let logo = self.live.rows.channels.borrow().get(at).and_then(|channel| channel.logo.clone());
        if let Some(logo) = logo {
            self.want((format!("{}{logo}", crate::airing::LOGO), Shape::Wide), Place::Station(at));
        }
    }

    pub fn card_logo_arrived(&mut self, at: usize, logo: Option<slint::Image>) {
        match logo {
            Some(logo) => self.live.rows.cards.borrow_mut().insert(at, logo),
            None => self.live.rows.cards.borrow_mut().remove(&at),
        };
        self.live.front.tell_card(at);
    }

    /// Scrolls to the focus and shows what it is about.
    pub fn live_page_moved(&mut self) {
        if self.zone == CARDS {
            self.live.over = None;
        }
        if self.tv {
            let art = self.card_height();
            let shown = ((self.width() - self.theme().left() - 24.0) / (art * 16.0 / 9.0 + 20.0)) as usize;
            if self.live.front.page != Page::Front {
                let rows = if self.zone == GROUPS && self.live.front.page == Page::Groups { 7 } else { 3 };
                match self.zone {
                    CARDS | GROUPS => self.live.scroll = follow(self.live.scroll, self.row, rows),
                    LETTERS => {
                        let index = self.live.front.letters.get(self.row).map_or(0, |(_, index)| *index);
                        self.live.scroll = index / self.card_columns();
                    }
                    _ => {}
                }
            } else if self.zone == CARDS {
                let row = self.row.min(1);
                self.live.front.scrolls[row] = follow(self.live.front.scrolls[row], self.col, shown.max(1));
            }
            self.ui(|ui| ui.set_live_art(art));
        }
        let letter = match self.zone {
            LETTERS => self.row,
            CARDS => self.letter_at(self.card_index(self.row, self.col)),
            _ => self.letter_at(self.live.scroll * self.card_columns()),
        };
        let [own, on] = self.live.front.scrolls;
        let scroll = self.live.scroll;
        self.ui(|ui| {
            ui.set_live_own_scroll(own as i32);
            ui.set_live_on_scroll(on as i32);
            ui.set_live_scroll(scroll as i32);
            ui.set_live_letter(letter as i32);
        });
    }

    /// How high the pictures on the first page are, so that all of its rows fit on a TV whatever the theme puts on top.
    fn card_height(&self) -> f32 {
        let room = self.height() - self.theme().heading();
        if self.live.front.own.row_count() == 0 {
            return (room - 380.0).clamp(84.0, 156.0);
        }
        // What the page's other parts take, under a menu at the top a little less.
        let others = if self.theme().side_nav() { 438.0 } else { 398.0 };
        ((room - others) / 2.0).clamp(84.0, 118.0)
    }
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;
    use std::time::Duration;

    use slint::ComponentHandle;

    use super::*;
    use crate::app::with;
    use crate::live::{Channel, List, Playlist};

    #[test]
    fn names_stand_under_their_first_letter() {
        let of = |name| letter_of(&search::searchable(name));
        assert_eq!(["Élan", "élan", "Öresund", "ΑΝΤ1", "Первый"].map(of), ['E', 'E', 'O', 'Α', 'П']);
        assert_eq!(["3sat", "+Sport", "", "|DE|"].map(letter_of), ['#'; 4]);
    }

    #[test]
    fn a_long_list_keeps_its_ends() {
        let all: Vec<usize> = (0..100).collect();
        let few = thinned(&all, 30);
        assert_eq!((few.len(), few[0], few[29]), (30, 0, 99));
        assert!(few.is_sorted());
        assert_eq!(thinned(&all, 100), all);
        assert_eq!(thinned::<usize>(&[], 30), Vec::<usize>::new());
    }

    /// A playlist whose channels are "Channel 0" and so on, in groups that take turns.
    fn fill(app: &mut App, many: usize) {
        let topics = ["Sport", "News", "Movies", "Kids", "Music", "General"];
        let channel = |at: usize| Channel {
            id: format!("id{at}"),
            name: format!("Channel {at}"),
            group: topics[at % topics.len()].into(),
            guide: format!("g{at}"),
            ..Channel::default()
        };
        let time = now() as i64;
        let on = serde_json::json!([{ "start": time - 600, "end": time + 3000, "title": "Show" }]);
        let programmes: serde_json::Map<_, _> = (0..many).map(|at| (format!("g{at}"), on.clone())).collect();
        let guide = serde_json::from_value(serde_json::json!({ "programmes": programmes })).unwrap();
        let link = "http://list.test/x.m3u";
        app.store.data.playlists = vec![Playlist { link: link.into(), name: "A".into(), enabled: true }];
        app.live.opened = true;
        (app.live.saved.guide, app.live.saved.guide_read) = (Arc::new(guide), now());
        let list = List { channels: (0..many).map(channel).collect(), numbered: true, ..List::default() };
        app.live.saved.lists.insert(crate::live::fingerprint(link), (now(), Arc::new(list)));
        app.channels_changed();
    }

    fn focused(app: &App) -> (usize, usize, Option<String>) {
        let at = if app.zone == CARDS { app.card_at(app.row, app.col) } else { None };
        (app.zone, app.row, at.and_then(|at| app.id_of(at)))
    }

    /// Everywhere the page leads, and back.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_way_back_leads_to_the_same_thing() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.recent_channels = (0..6).map(|at| format!("id{}", at * 10)).collect();
            fill(app, 600);
            app.open(Screen::Live);
        });
        // What is on is sorted beside the UI.
        slint::Timer::single_shot(Duration::from_secs(2), || {
            with(|app| {
                app.dock_focused = false;
                (app.zone, app.row, app.col) = (WAYS, 0, 0);
                app.take_way(0);
                app.leave();
                assert_eq!((app.screen, app.zone, app.col), (Screen::Live, WAYS, 0), "after the first topic");

                (app.zone, app.row, app.col) = (CARDS, OWN, 3);
                app.keep_page();
                app.store.data.recent_channels.retain(|id| id != "id30");
                app.store.data.recent_channels.insert(0, "id30".into());
                app.open(Screen::Home);
                app.open(Screen::Live);
                assert_eq!(focused(app), (CARDS, OWN, Some("id30".into())), "after a channel that moved to the front");

                app.turn_live_to(Page::Group("Sport".into()));
                app.turn_live_to(Page::Groups);
                app.pick_group(2);
                app.leave();
                assert_eq!(app.live.front.page, Page::Group("Sport".into()), "from a group to the one before");
                app.leave();

                (app.zone, app.row, app.col) = (CARDS, ON_NOW, 5);
                let before = focused(app);
                assert!(before.2.is_some());
                fill(app, 601);
                slint::Timer::single_shot(Duration::from_secs(2), move || {
                    with(|app| {
                        assert_eq!(focused(app), before, "after other channels arrived");

                        app.choose_guide(true);
                        app.leave();
                        assert!(
                            !app.guide_is_open() && app.store.data.live_guide,
                            "Back closes the guide for now only"
                        );
                        app.guide_changed();
                        assert!(!app.guide_is_open(), "it stays closed when it is loaded again");
                    });
                    let _ = slint::quit_event_loop();
                });
            });
        });
        window.run().unwrap();
    }
}
