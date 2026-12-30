//! Home: Continue Watching, the add-ons' catalogs and the collections.

pub mod billboard;
pub mod feed;
pub mod keeping;
mod mosaic;
mod one_shelf;
pub mod pager;
pub mod roster;
mod row;
pub mod shortcuts;
pub mod spotlight;
mod stage;
mod strips;
pub mod tapes;

use std::collections::HashMap;

use crate::airing::{self, Live};
use crate::app::{App, post};
use crate::art::Shape;
use crate::browse::Folder;
use crate::collections::{self, List, Tile};
use crate::coming::Coming;
use crate::look::Theme;
use crate::personal::Taste;
use crate::sources::{self, CatalogRequest};
use crate::store::Progress;
use crate::titles::Title;
use crate::{Card, Hero, Layout, Leads, Screen, Shelf};

/// How many titles of a catalog Home shows before "See all".
const IN_A_ROW: usize = 30;

pub struct ShelfData {
    /// What stays the same for this row between runs, for hiding it and for keeping its place.
    pub key: String,
    pub name: String,
    pub kind: String,
    pub items: Vec<Item>,
    pub col: usize,
    pub scroll: usize,
    pub shape: Shape,
    /// The names stand under the pictures.
    pub captioned: bool,
    /// A large number stands before each card.
    pub numbered: bool,
}

/// The room that a number takes before its card, in design units.
const NUMBER: f32 = 87.0;

/// The shape that all cards have on the Home of this theme, where it isn't up to the shelf.
fn one_shape(theme: &Theme) -> Option<Shape> {
    match theme.layout() {
        _ if theme.greets() => Some(Shape::Soft),
        Layout::Shelves | Layout::Stage | Layout::Panes | Layout::Billboard => None,
        Layout::Row => Some(Shape::Tile),
        Layout::Spotlight => Some(Shape::Small),
        Layout::Mosaic => Some(Shape::Cell),
        Layout::Strips => Some(Shape::Strip),
        Layout::Feed => Some(Shape::Clip),
        Layout::Roster => Some(Shape::Stream),
        Layout::Pager | Layout::Tapes => Some(Shape::Poster),
        Layout::Shortcuts => Some(Shape::Album),
    }
}

/// A card on Home or in a grid.
#[derive(Clone)]
pub enum Item {
    Title(Title),
    Resume(Progress),
    /// An episode of a series the viewer follows.
    Coming(Coming),
    /// What was watched of a title on one day.
    Seen(crate::history::Seen),
    Tile(&'static collections::Folder),
    /// A channel, and what is on it now.
    Live(Live),
    /// The rest of a catalog.
    All(CatalogRequest),
    /// A page of the app, and how many channels or titles it has.
    Page(Leads, usize),
}

impl Item {
    pub fn title(&self) -> Option<&Title> {
        match self {
            Self::Title(title) => Some(title),
            Self::Resume(progress) => Some(&progress.title),
            Self::Coming(coming) => Some(&coming.title),
            Self::Seen(seen) => Some(&seen.title),
            _ => None,
        }
    }

    /// The picture that suits a card of this shape best.
    pub fn art(&self, shape: Shape) -> Option<String> {
        if shape == Shape::World {
            return None;
        }
        if let Self::Tile(folder) = self {
            return Some(format!("{}{}", crate::pictures::COVER, folder.id));
        }
        if let Self::Live(live) = self {
            return live.art();
        }
        let still = match self {
            Self::Resume(progress) => progress.still.clone(),
            Self::Coming(coming) => coming.still.clone(),
            _ => None,
        };
        let title = self.title()?;
        let backdrop = title.backdrop.clone();
        let poster = if shape.is_poster() { crate::posters::of(title) } else { title.poster.clone() };
        if shape.is_wide() { still.or(backdrop).or(poster) } else { poster.or(backdrop) }
    }

    /// `ratings` asks for the score in the corner. A poster that already tells it needs none.
    pub fn card(&self, ratings: bool, shape: Shape) -> Card {
        let title = match self {
            Self::Title(title) => title,
            Self::Resume(progress) => {
                let left = match progress.duration > 0.0 {
                    true => format!("{} left", crate::playback::minutes(progress.duration - progress.position)),
                    false => "Up next".to_owned(),
                };
                let place = if progress.code.is_empty() { String::new() } else { format!("{} · ", progress.code) };
                return Card {
                    id: progress.video.as_str().into(),
                    title: progress.title.name.as_str().into(),
                    caption: format!("{place}{left}").into(),
                    progress: progress.share(),
                    ..Card::default()
                };
            }
            Self::Coming(coming) => return coming.card(),
            Self::Seen(seen) => return seen.card(),
            Self::Tile(folder) => {
                return Card {
                    id: folder.id.into(),
                    title: folder.title.into(),
                    tile: true,
                    branded: shape != Shape::World && crate::covers::has_logo(folder.id),
                    ..Card::default()
                };
            }
            Self::Live(live) => return live.card(),
            Self::All(_) => return Card { title: "See all".into(), ..Card::default() },
            Self::Page(leads, count) => {
                let (title, caption) = match leads {
                    Leads::Library => ("My library", format!("{count} titles")),
                    _ => ("Live TV", format!("{count} channels")),
                };
                // One or none says nothing that the page doesn't.
                let caption = if *count > 1 { caption } else { String::new() };
                return Card { title: title.into(), caption: caption.into(), leads: *leads, ..Card::default() };
            }
        };
        let year = title.year.trim_end_matches(['-', '–']);
        let caption = match title.genres.first() {
            // Below a cover stands only the name.
            _ if shape == Shape::Album => String::new(),
            Some(genre) if shape == Shape::Clip && year.is_empty() => genre.clone(),
            Some(genre) if shape == Shape::Clip => format!("{year} · {genre}"),
            _ => year.to_owned(),
        };
        Card {
            id: title.id.as_str().into(),
            title: title.name.as_str().into(),
            caption: caption.into(),
            rating: if ratings && !(shape.is_poster() && crate::posters::rates(title)) {
                title.rating.as_str().into()
            } else {
                "".into()
            },
            ..Card::default()
        }
    }
}

impl ShelfData {
    /// `room` is what lies between two panes of glass, when the rows have them.
    fn height(&self, room: f32) -> f32 {
        let around = match self.shape {
            // It has no name above it.
            Shape::World => 20.0,
            _ if self.captioned => 112.0,
            _ => 74.0,
        };
        self.shape.size().1 + around + room
    }

    /// From one card to the next.
    pub fn step(&self) -> f32 {
        let gap = match self.shape {
            Shape::Cell => 8.0,
            Shape::Soft => 18.0,
            _ => 20.0,
        };
        self.shape.size().0 + gap + self.before()
    }

    /// What lies before each card.
    fn before(&self) -> f32 {
        if self.numbered { NUMBER } else { 0.0 }
    }
}

pub fn kind_name(kind: &str) -> &str {
    match kind {
        "movie" => "films",
        "series" => "series",
        "tv" | "channel" => "channels",
        other => other,
    }
}

/// The app's own rows from the top down: what is made for the viewer, what is on now, what is new, where to stream it,
/// what kind it is, and who made it. Rows of titles and rows of collections take turns.
const ORDER: [&str; 56] = [
    "own:latest",
    "own:watchlist",
    airing::ROW,
    airing::TILES,
    SERVERS,
    "own:trending",
    "trending",
    SEASON,
    "own:favourite",
    "chart:new-films",
    "chart:new-series",
    "streaming",
    "chart:netflix",
    "chart:prime",
    "genres",
    "chart:genre",
    "chart:disney",
    "chart:hbo",
    "moods",
    "own:country",
    "chart:popular-films",
    "chart:popular-series",
    "best",
    "own:best",
    "chart:year",
    "own:recent",
    "stories",
    "chart:story",
    "chart:genre-2",
    "franchises",
    "chart:apple",
    "chart:hulu",
    "family",
    "chart:family",
    "page",
    "own:other",
    "decades",
    "chart:decade",
    "world",
    "chart:world",
    "anime",
    "chart:anime",
    "sport",
    "chart:gems",
    "studios",
    "chart:studio",
    "stars",
    "chart:star",
    "chart:genre-3",
    "directors",
    "chart:director",
    "real",
    "chart:soon",
    "own:popular",
    "time",
    "",
];
/// The rows of the viewer's own servers, and the collection of the season.
const SERVERS: &str = "servers";
const SEASON: &str = "season";
/// The letter that stands for a name.
fn first_letter(name: &str) -> slint::SharedString {
    name.chars().next().map(|first| first.to_uppercase().to_string()).unwrap_or_default().into()
}

/// The place of a row that has none.
pub const LAST: usize = ORDER.len() - 1;

/// Where a row stands on Home.
pub fn place(key: &str) -> usize {
    let key = if key.starts_with("season-") { SEASON } else { key };
    let known = ORDER.iter().position(|known| *known == key);
    known.unwrap_or_else(|| if key.contains(crate::servers::SCHEME) { place(SERVERS) } else { LAST })
}

/// The catalogs that have a row of their own. Add-ons fill the app's rows, and get theirs only when the viewer wants
/// them, or for the kinds that would have no row otherwise. What a server at home has is the viewer's own.
fn with_rows(mut catalogs: Vec<CatalogRequest>, addons: bool, missing: &[&str]) -> Vec<CatalogRequest> {
    catalogs.retain(|request| {
        addons || crate::servers::is_server(&request.addon) || missing.contains(&request.kind.as_str())
    });
    catalogs
}

/// Puts the add-ons' own rows between the app's, two after each row of collections.
fn among(own: Vec<ShelfData>, mut theirs: impl Iterator<Item = ShelfData>) -> Vec<ShelfData> {
    let mut rows = Vec::new();
    for row in own {
        let collection = !row.captioned && !row.items.is_empty() && row.key != airing::TILES;
        rows.push(row);
        if collection {
            rows.extend(theirs.by_ref().take(2));
        }
    }
    rows.extend(theirs);
    rows
}

/// The new rows, where those that are in view keep their places. One that arrives later goes below them, only a wall of
/// tiles is always the first.
fn stay_put(before: &[ShelfData], mut new: Vec<ShelfData>, lowest: usize) -> Vec<ShelfData> {
    let mut rows: Vec<ShelfData> = Vec::with_capacity(new.len());
    for old in before.iter().take(lowest + 1) {
        if let Some(at) = new.iter().position(|shelf| shelf.key == old.key) {
            rows.push(new.remove(at));
        }
    }
    rows.extend(new);
    rows.sort_by_key(|shelf| ![mosaic::WALL, billboard::WORLDS, feed::ALL].contains(&shelf.key.as_str()));
    rows
}

impl App {
    pub fn reload_sources(&mut self) {
        let data = &mut self.store.data;
        data.servers.retain(|server| data.addons.iter().any(|addon| addon.url == server.url()));
        crate::servers::know(&data.servers);
        self.sources = sources::enabled(&self.store.data.addons);
        self.know_plugins();
        self.know_usenet();
        self.start_airing();
        self.forget_details();
        let file = self.data_folder.join("home.json");
        let mut before: HashMap<String, Vec<Title>> =
            std::fs::read(&file).ok().and_then(|bytes| serde_json::from_slice(&bytes).ok()).unwrap_or_default();
        // An empty row says nothing. Perhaps there was no network.
        before.retain(|_, titles| !titles.is_empty());
        let settings = &self.store.data.settings;
        // Without a key, the app's own rows need a list of what is popular.
        let mut missing = if settings.tmdb_key.is_empty() { vec!["movie", "series"] } else { Vec::new() };
        missing.retain(|kind| collections::popular(&self.sources, kind).is_none());
        self.unreached = 0;
        self.catalogs = with_rows(sources::home_catalogs(&self.sources), settings.addon_rows, &missing)
            .into_iter()
            .map(|request| {
                let titles = before.remove(&request.key());
                (request, titles)
            })
            .collect();
        for (index, (request, _)) in self.catalogs.iter().enumerate() {
            let (client, request) = (self.client.clone(), request.clone());
            self.spawn(async move {
                let titles = sources::catalog(&client, &request, None).await;
                post(move |app| {
                    // Ignore an answer for an earlier set of add-ons.
                    let Some(slot) = app.catalogs.get_mut(index).filter(|slot| slot.0 == request) else { return };
                    let titles = match titles {
                        Ok(titles) => titles,
                        // Without a connection, what was there last time is better than nothing.
                        Err(error) => {
                            app.unreached += usize::from(sources::is_unreached(&error));
                            slot.1.take().unwrap_or_default()
                        }
                    };
                    let changed = slot.1.as_ref() != Some(&titles);
                    slot.1 = Some(titles);
                    app.keep_home();
                    app.fill_ideas();
                    if changed && app.screen == Screen::Home {
                        app.home_news();
                    } else if app.screen == Screen::Who {
                        // Home gets ready while the page asks who is watching.
                        app.warm_up_home();
                    }
                });
            });
        }
    }

    /// Keeps Home on the disk once it is complete, so it is there at once next time.
    fn keep_home(&self) {
        if self.catalogs.iter().any(|(_, titles)| titles.is_none()) {
            return;
        }
        let rows: HashMap<String, &Vec<Title>> =
            self.catalogs.iter().filter_map(|(request, titles)| Some((request.key(), titles.as_ref()?))).collect();
        crate::writer::keep(&self.data_folder.join("home.json"), &rows);
    }

    /// The key and name of every row that Home could show below Continue Watching.
    pub fn home_rows(&self) -> Vec<(String, String)> {
        let rows = self.rows().into_iter();
        std::iter::once(("coming".to_owned(), "New and coming up".to_owned()))
            .chain(rows.map(|shelf| (shelf.key, format!("{} {}", shelf.name, shelf.kind).trim().to_owned())))
            .collect()
    }

    pub fn rows(&self) -> Vec<ShelfData> {
        let theme = self.theme();
        let shelf = |key: String, name: &str, kind: &str, items: Vec<Item>, shape, captioned| ShelfData {
            key,
            name: name.into(),
            kind: kind.into(),
            items,
            col: 0,
            scroll: 0,
            shape,
            captioned,
            numbered: false,
        };
        let catalogs = self.catalogs.iter().map(|(request, titles)| {
            let titles = titles.as_deref().unwrap_or_default();
            let mut items: Vec<Item> = titles.iter().take(IN_A_ROW).cloned().map(Item::Title).collect();
            if titles.len() >= 20 {
                items.push(Item::All(request.clone()));
            }
            let row = shelf(request.key(), &request.name, &request.of(), items, theme.cards(), true);
            (crate::servers::is_server(&request.addon), row)
        });
        let (servers, catalogs): (Vec<_>, Vec<_>) = catalogs.partition(|(server, _)| *server);
        let (tmdb, today) = (!self.store.data.settings.tmdb_key.is_empty(), crate::titles::today());
        let collections =
            collections::ALL.iter().filter(|collection| collection.is_on(&today) && collection.id != airing::TILES);
        let collections = collections.map(|collection| {
            let shape = match collection.tile {
                Tile::Poster => Shape::Poster,
                Tile::Wide => Shape::Wide,
                Tile::Square => Shape::Square,
            };
            let items = collection.filled(&self.sources, tmdb, &today).into_iter().map(Item::Tile).collect();
            shelf(collection.id.into(), collection.name.0, collection.name.1, items, shape, false)
        });
        let taste = Taste::of(&self.store.data);
        let personal = self.personal_rows(&taste).into_iter().map(|row| {
            let items = row.titles.into_iter().map(Item::Title).collect();
            shelf(row.key.into(), &row.name.0, &row.name.1, items, theme.cards(), true)
        });
        let charts = self.charts(&taste).into_iter().map(|chart| {
            let mut items: Vec<Item> = chart.titles.into_iter().take(IN_A_ROW).map(Item::Title).collect();
            if !items.is_empty() {
                items.extend(chart.folder.map(Item::Tile));
            }
            shelf(chart.key.into(), &chart.name, "", items, theme.cards(), true)
        });
        let live = |key: &str, name: (&str, &str), items: Vec<Item>, captioned| {
            Some(shelf(key.into(), name.0, name.1, items, Shape::Wide, captioned))
                .filter(|shelf| !shelf.items.is_empty())
        };
        let mut rows: Vec<ShelfData> = personal.chain(charts).chain(collections).collect();
        rows.extend(live(airing::ROW, ("On", "now"), self.airing_row(), true));
        rows.extend(live(airing::TILES, ("Live TV", ""), self.airing_tiles(), false));
        rows.extend(servers.into_iter().map(|(_, row)| row));
        rows.sort_by_key(|row| place(&row.key));
        let mut rows = among(rows, catalogs.into_iter().map(|(_, row)| row));
        if let Some(shape) = one_shape(&theme) {
            rows.iter_mut().for_each(|row| row.shape = shape);
        }
        rows
    }

    pub fn show_home(&mut self) {
        self.look_ahead();
        self.fill_personal();
        self.fill_charts();
        self.renew_airing();
        let focused = self.shelves.get(self.home_row).map(|shelf| shelf.key.clone());
        let old: HashMap<String, (usize, usize)> =
            self.shelves.iter().map(|shelf| (shelf.key.clone(), (shelf.col, shelf.scroll))).collect();
        let resume = self.store.data.continue_watching().into_iter().take(20).cloned().map(Item::Resume).collect();
        let stage = self.theme().is_told_above();
        let wide = one_shape(&self.theme()).unwrap_or(if stage { self.theme().cards() } else { Shape::Wide });
        let mut shelves = vec![ShelfData {
            key: "continue".into(),
            name: "Continue".into(),
            kind: "watching".into(),
            items: resume,
            col: 0,
            scroll: 0,
            shape: wide,
            captioned: true,
            numbered: false,
        }];
        shelves.push(ShelfData {
            key: "coming".into(),
            name: "New".into(),
            kind: "and coming up".into(),
            items: self.coming_soon(),
            col: 0,
            scroll: 0,
            shape: wide,
            captioned: true,
            numbered: false,
        });
        shelves.extend(self.rows());
        let hidden = &self.store.data.settings.hidden_rows;
        shelves.retain(|shelf| !shelf.items.is_empty() && !hidden.contains(&shelf.key));
        self.fill_roster(&shelves);
        let hidden = &self.store.data.settings.hidden_rows;
        if matches!(self.theme().layout(), Layout::Mosaic | Layout::Roster | Layout::Shortcuts | Layout::Tapes) {
            let before = self.shelves.first().filter(|shelf| shelf.key == mosaic::WALL && !self.home_opens);
            let before = before.map(|shelf| shelf.items.clone()).unwrap_or_default();
            let (channels, saved) = (self.live.rows.channels.borrow().len(), self.store.data.saved.len());
            let plan = match self.theme().layout() {
                Layout::Roster => mosaic::PREVIEWS,
                Layout::Shortcuts => mosaic::SHORTCUTS,
                Layout::Tapes => mosaic::TAPE,
                _ if self.theme().greets() => mosaic::GREETING,
                _ => mosaic::FULL,
            };
            if let Some(wall) = mosaic::wall(&mut shelves, &before, plan, channels, saved) {
                shelves.insert(0, wall);
            }
            // The list has them all.
            if !self.roster.is_empty() {
                shelves.retain(|shelf| shelf.key != "continue");
            }
        }
        if self.theme().layout() == Layout::Feed {
            let before = self.shelves.first().filter(|shelf| shelf.key == feed::ALL && !self.home_opens);
            let before = before.map(|shelf| shelf.items.clone()).unwrap_or_default();
            if let Some(all) = feed::all(&shelves, &before) {
                shelves.insert(0, all);
            }
        }
        if self.theme().has_worlds()
            && !hidden.iter().any(|key| key == "genres")
            && let Some(worlds) = self.worlds()
        {
            shelves.insert(0, worlds);
        }
        let billboard = self.theme().layout() == Layout::Billboard;
        if !self.home_opens {
            shelves = stay_put(&self.shelves, shelves, self.lowest_shelf());
        }
        // Only now, so that the numbers go to the first of those that stay where they are.
        if billboard {
            billboard::arrange(&mut shelves, self.theme().has_deck());
        }
        for shelf in &mut shelves {
            if let Some((col, scroll)) = old.get(&shelf.key) {
                shelf.col = (*col).min(shelf.items.len() - 1);
                shelf.scroll = (*scroll).min(shelf.col);
            }
        }
        // Numbers go to the first list that has an order.
        let ranks = self.theme().ranks();
        let ranked = shelves.iter().position(|shelf| {
            if billboard {
                return shelf.numbered;
            }
            ranks
                && shelf.captioned
                && !["continue", "coming", airing::ROW].contains(&shelf.key.as_str())
                && (!stage || stage::has_an_order(shelf))
        });
        if stage {
            let broad = self.theme().cards() == Shape::Broad;
            for shelf in &mut shelves {
                // The names are at the top, or on the pictures.
                shelf.captioned = false;
                if broad && shelf.shape == Shape::Wide {
                    shelf.shape = Shape::Broad;
                }
            }
        }
        let opens = std::mem::take(&mut self.home_opens);
        let before = std::mem::replace(&mut self.shelves, shelves);
        let mut before = self.home_before(&before);
        // Shelves arrive in any order. Stay on the same one, unless nobody has moved yet.
        let same =
            focused.filter(|_| self.touched).and_then(|key| self.shelves.iter().position(|shelf| shelf.key == key));
        self.home_row = same.unwrap_or_else(|| billboard::first(&self.shelves));
        self.shelf_scroll = billboard::top(&self.shelves, self.home_row, self.theme().has_deck());

        let mut rows = Vec::new();
        let (mut y, mut bare) = (0.0, 0);
        let room = self.theme().room(self.tv);
        let ratings = self.store.data.settings.ratings;
        for row in 0..self.shelves.len() {
            let shelf = &self.shelves[row];
            let card = |(at, item): (usize, &Item)| {
                let mut card = item.card(ratings, shelf.shape);
                if shelf.shape == Shape::Clip {
                    card.letter = first_letter(&card.title);
                }
                if ranked == Some(row) && at < 10 && item.title().is_some() {
                    card.rank = (at + 1).to_string().into();
                }
                if let Item::Tile(folder) = item
                    && let Some(topic) = folder.topic()
                {
                    card.badge = self.airing_count(topic).to_string().into();
                }
                card
            };
            let cards = shelf.items.iter().enumerate().map(card).collect();
            let cards = self.fill_shelf(&mut before, row, cards);
            let shelf = &self.shelves[row];
            let (card_w, art_h) = shelf.shape.size();
            rows.push(Shelf {
                name: shelf.name.as_str().into(),
                kind: shelf.kind.as_str().into(),
                card_w,
                art_h,
                captioned: shelf.captioned,
                before: shelf.before(),
                bare,
                y,
                scroll: shelf.scroll as i32,
                cards: cards.into(),
            });
            y += shelf.height(room);
            bare += i32::from(!shelf.captioned);
        }
        self.place_shelves(rows);
        self.show_tiles();
        let loading =
            self.is_new_here() || self.charts.loading || self.catalogs.iter().any(|(_, titles)| titles.is_none());
        let keyless = self.store.data.settings.tmdb_key.is_empty();
        let notice = if !self.shelves.is_empty() {
            ""
        } else if keyless && !loading && self.store.data.addons.is_empty() {
            "Bring your own films and series. This page fills itself once you have an add-on with catalogs or your own free TMDB key."
        } else if loading {
            crate::loading::WAITS
        } else {
            "Your add-ons sent no catalogs. Check your connection, or add one that has catalogs."
        };
        let (headline, notice) = notice.split_once(". ").unwrap_or((notice, ""));
        self.ui(|ui| {
            ui.set_notice_headline(headline.into());
            ui.set_notice(notice.into());
        });
        // Before scrolling, which fills the shelf below only where it has changed.
        self.next_of = None;
        self.scroll_home();
        if !self.tv {
            self.see_again(0);
        }
        // Computers show their own picks above the shelves.
        if self.has_picks() {
            if self.screen == Screen::Home || self.screen == Screen::Splash {
                (self.row, self.col) = (self.home_row, self.shelves.get(self.home_row).map_or(0, |shelf| shelf.col));
                self.show_picks();
            }
            return;
        }
        self.picks.clear();
        self.ui(|ui| ui.set_featured_count(0));
        if self.screen == Screen::Home || self.screen == Screen::Splash {
            self.row = self.home_row;
            self.col = self.shelves.get(self.row).map_or(0, |shelf| shelf.col);
            if self.zone == roster::LIST {
                (self.zone, self.col) =
                    if self.roster.is_empty() { (0, self.col) } else { (roster::LIST, self.roster_at) };
            }
            // The buttons beside the tape belong to it alone, and not to a box further down that someone comes back to.
            let has_buttons = if self.has_tape() { self.row == 0 } else { self.stage_has_buttons() };
            if (opens || !self.touched) && has_buttons && !self.shelves.is_empty() {
                self.zone = spotlight::PLAY;
            }
            if self.is_on_bar() && !self.has_bar() {
                self.zone = 0;
            }
            self.hero_from_focus();
            if self.begins_with_wall() {
                self.show_buttons(0, 0);
            }
            #[cfg(not(target_os = "android"))]
            self.load_next_shelf();
        }
    }

    /// Whether some titles take turns at the top, whatever has the focus.
    pub fn has_picks(&self) -> bool {
        !self.tv && self.theme().layout() == Layout::Shelves
    }

    /// The last row that the viewer sees now.
    fn lowest_shelf(&self) -> usize {
        // The names of all shelves stand side by side there, so none moves away from under the mouse or the focus.
        if self.touched && self.is_feed() {
            return self.shelves.len();
        }
        if self.tv {
            return self.shelf_scroll + 1;
        }
        self.in_view.iter().filter(|place| place.0 == 0).map(|place| place.1).max().unwrap_or(0)
    }

    /// Moves the shelves so the focused card is in view.
    pub fn scroll_home(&mut self) {
        use slint::Model;
        let room = self.theme().room(self.tv);
        let y: f32 = self.shelves.iter().take(self.shelf_scroll).map(|shelf| shelf.height(room)).sum();
        self.ui(|ui| {
            ui.set_shelf_scroll(y);
            ui.set_shelf(self.home_row as i32);
        });
        for (index, shelf) in self.shelves.iter().enumerate() {
            if let Some(mut row) = self.shelf_model.row_data(index)
                && row.scroll != shelf.scroll as i32
            {
                row.scroll = shelf.scroll as i32;
                self.shelf_model.set_row_data(index, row);
            }
        }
        if (self.is_spotlight() || self.is_strips()) && self.next_of != Some(self.home_row) {
            self.next_of = Some(self.home_row);
            self.show_next_shelf();
        }
    }

    pub fn hero_from_focus(&mut self) {
        if self.has_picks() {
            return;
        }
        // Nothing there tells more about a title than its card.
        if self.is_feed() || self.is_shortcuts() {
            self.leave_hero();
            return self.scene_from(None, false);
        }
        if self.is_spotlight() || self.is_strips() || self.is_stage() || self.is_pager() {
            self.show_buttons(self.row, self.col);
        }
        if self.is_strips() || self.is_panes() || self.is_deck() || self.is_pager() {
            self.show_opened();
        }
        if self.is_pager() {
            self.show_next_page();
        }
        // The words there stay with the tape on the counter.
        let (row, col) = if self.has_tape() { (0, 0) } else { (self.row, self.col) };
        let items = self.shelves.get(row).map(|shelf| shelf.items.as_slice()).unwrap_or_default();
        let item = if self.zone == roster::LIST { &self.roster } else { items }.get(col).cloned();
        let words = match &item {
            Some(Item::Live(live)) => {
                self.leave_hero();
                let hero = live.hero();
                self.ui(|ui| {
                    ui.set_hero(hero);
                    ui.set_hero_fits(true);
                });
                return self.scene_from(live.scene(), false);
            }
            Some(Item::Tile(folder)) => {
                let tongue = self.ui(|ui| ui.get_tongue()).unwrap_or_default();
                let say = |text: &str| crate::tongues::say(text, &tongue);
                let inside = if folder.topic().is_some() {
                    say("Open it to see every channel inside.")
                } else {
                    say("Open it to see every film and series inside.")
                };
                (say(folder.title), self.peeks.get(folder.id).cloned().unwrap_or(inside))
            }
            Some(Item::All(request)) => (request.whole_name(), "Everything in this list, and its genres.".into()),
            Some(item) => {
                if let Some(title) = item.title().cloned() {
                    self.hero(title, self.hero_title.is_none());
                }
                return;
            }
            None => (String::new(), String::new()),
        };
        self.leave_hero();
        let hero = Hero { title: words.0.into(), overview: words.1.into(), ..Hero::default() };
        self.ui(|ui| {
            ui.set_hero(hero);
            ui.set_hero_fits(true);
        });
        let art = if let Some(Item::Tile(folder)) = &item { folder.art() } else { None };
        self.scene_from(art, false);
        if let Some(Item::Tile(folder)) = item {
            self.peek(folder);
        }
    }

    /// Names some of what is in a collection at the top of Home, once the remote rests on it.
    fn peek(&mut self, folder: &'static collections::Folder) {
        if self.peeks.contains_key(folder.id) {
            return;
        }
        let tmdb = !self.store.data.settings.tmdb_key.is_empty();
        if folder.topic().is_some() {
            return;
        }
        let Some((_, list)) = folder.lists(&self.sources, tmdb, &crate::titles::today()).into_iter().next() else {
            return;
        };
        let (client, sources) = (self.client.clone(), self.sources.clone());
        let (key, turn) = (self.store.data.settings.tmdb_key.clone(), self.hero_turn);
        self.spawn(async move {
            tokio::time::sleep(std::time::Duration::from_millis(450)).await;
            if !crate::app::still(move |app| app.hero_turn == turn).await {
                return;
            }
            let titles = crate::browse::first(&client, &sources, &key, &list).await;
            let line = crate::browse::names(titles.iter().map(|title| title.name.as_str()).collect());
            // A single name would look like the collection's own second name.
            if titles.len() < 2 || line.is_empty() {
                return;
            }
            post(move |app| {
                app.peeks.insert(folder.id, line.clone());
                if app.hero_turn == turn && app.screen == Screen::Home {
                    app.ui(|ui| {
                        let mut hero = ui.get_hero();
                        hero.overview = line.into();
                        ui.set_hero(hero);
                    });
                }
            });
        });
    }

    /// Opens the card on Home, or in a grid, that is `item`.
    pub fn open_item(&mut self, item: Item) {
        match item {
            Item::Title(title) if title.kind == crate::channels::KIND => self.watch_id(&title.id),
            Item::Title(title) => self.open_title(title),
            Item::Resume(progress) => self.open_title(progress.title),
            Item::Coming(coming) => self.open_title(coming.title),
            Item::Seen(seen) => self.open_title(seen.title),
            Item::Live(live) => self.open_live(&live),
            Item::Tile(folder) => {
                if let Some(topic) = folder.topic() {
                    return self.open_airing(folder.title, topic, folder.art());
                }
                if let Some(kind) = folder.sport() {
                    return self.open_sport(kind);
                }
                let tmdb = !self.store.data.settings.tmdb_key.is_empty();
                let lists = folder.lists(&self.sources, tmdb, &crate::titles::today());
                self.leave_a_step();
                self.show_folder(Folder::new(folder.title.to_owned(), lists).with_art(folder.art()));
                self.show_focus();
            }
            Item::Page(Leads::Library, _) => self.open_root(Screen::Library),
            Item::Page(..) => self.open_root(Screen::Live),
            Item::All(request) => {
                let name = request.whole_name();
                let catalog = self
                    .sources
                    .iter()
                    .filter(|source| source.manifest.transport_url == request.addon)
                    .flat_map(|source| &source.manifest.catalogs)
                    .find(|catalog| catalog.id == request.id && catalog.r#type == request.kind);
                let genres = catalog
                    .into_iter()
                    .flat_map(|catalog| &catalog.extra)
                    .filter(|extra| extra.name == "genre")
                    .flat_map(|extra| extra.options.iter().take(60).cloned());
                let mut lists = vec![("All".to_owned(), List::AddOn(request.clone()))];
                lists.extend(genres.map(|genre| {
                    (genre.clone(), List::AddOn(CatalogRequest { genre: Some(genre), ..request.clone() }))
                }));
                self.leave_a_step();
                self.show_folder(Folder::new(name, lists));
                self.show_focus();
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn add_ons_rows_stand_between_the_apps_own() {
        let shelf = |key: &str, captioned| ShelfData {
            key: key.into(),
            name: String::new(),
            kind: String::new(),
            items: vec![Item::Title(Title::default())],
            col: 0,
            scroll: 0,
            shape: Shape::Poster,
            captioned,
            numbered: false,
        };
        let own = vec![shelf("own:trending", true), shelf("trending", false), shelf("genres", false)];
        let theirs = ["a", "b", "c", "d", "e"].map(|key| shelf(key, true));
        let keys: Vec<_> = among(own, theirs.into_iter()).into_iter().map(|shelf| shelf.key).collect();
        assert_eq!(keys, ["own:trending", "trending", "a", "b", "genres", "c", "d", "e"]);
    }

    #[test]
    fn add_ons_have_rows_when_asked_or_when_home_would_lack_them() {
        let of = |addon: &str| CatalogRequest {
            addon: addon.into(),
            kind: "movie".into(),
            id: "top".into(),
            name: "Top".into(),
            genre: None,
        };
        let all = vec![of("https://a.test/manifest.json"), of("nuvio-server://1/manifest.json")];
        assert_eq!(with_rows(all.clone(), false, &["series"]), [of("nuvio-server://1/manifest.json")]);
        assert_eq!(with_rows(all.clone(), false, &["movie"]), all, "Home would have no films");
        assert_eq!(with_rows(all.clone(), true, &[]), all);
        assert!(!crate::store::Settings::default().addon_rows);
        let before: crate::store::Settings = serde_json::from_str(r#"{"personal_rows":true}"#).unwrap();
        assert!(!before.addon_rows, "Off for whoever had the app before, too");
        assert_eq!(place(&of("nuvio-server://1/manifest.json").key()), place(SERVERS));
    }

    #[test]
    fn every_collection_has_a_place() {
        for collection in collections::ALL {
            assert!(place(collection.id) < LAST, "{} has no place on Home", collection.id);
        }
        assert!(place("chart:new-films") < place("streaming") && place("streaming") < place("studios"));
    }

    #[test]
    fn a_row_that_arrives_later_goes_below_what_is_in_view() {
        let shelf = |key: &str| ShelfData {
            key: key.into(),
            name: String::new(),
            kind: String::new(),
            items: Vec::new(),
            col: 0,
            scroll: 0,
            shape: Shape::Poster,
            captioned: true,
            numbered: false,
        };
        let before = ["continue", "films", "series", "tiles"].map(shelf);
        let new = ["continue", "for you", "films", "series", "tiles"].map(shelf).into_iter().collect();
        let keys: Vec<_> = stay_put(&before, new, 1).into_iter().map(|shelf| shelf.key).collect();
        assert_eq!(keys, ["continue", "films", "for you", "series", "tiles"]);
        // The wall may come after the collections, and is on top all the same.
        let before = ["trending", "tiles"].map(shelf);
        let new = [mosaic::WALL, "films", "trending", "tiles"].map(shelf).into_iter().collect();
        let keys: Vec<_> = stay_put(&before, new, 1).into_iter().map(|shelf| shelf.key).collect();
        assert_eq!(keys, [mosaic::WALL, "trending", "tiles", "films"]);
        let late = [billboard::WORLDS, "continue", "films"].map(shelf).into_iter().collect();
        assert_eq!(stay_put(&before, late, 1)[0].key, billboard::WORLDS, "it always stands at the top");
    }
}
