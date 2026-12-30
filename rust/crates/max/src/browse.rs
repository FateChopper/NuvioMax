//! The screens with a grid: search, the library, and everything in a collection or catalog.

use std::time::Duration;

use anyhow::{Context, Result};
use reqwest::Client;
use slint::Model;

use crate::airing::Live;
use crate::app::{App, Place, post, texts};
use crate::art::Shape;
use crate::collections::List;
use crate::home::Item;
use crate::sources::{self, Source};
use crate::titles::Title;
use crate::{Screen, tmdb};

/// A collection or catalog that is open, with what was loaded of it.
pub struct Folder {
    name: String,
    pub lists: Vec<(String, List)>,
    pub tab: usize,
    pub tab_scroll: usize,
    titles: Vec<Title>,
    /// The channels of a collection of live TV.
    pub live: Vec<Live>,
    /// How many entries or pages to skip for the next part. None at the end.
    pub next: Option<u32>,
    pub loading: bool,
    /// The collection's picture, for behind the screen.
    pub art: Option<String>,
}

impl Folder {
    pub fn new(name: String, lists: Vec<(String, List)>) -> Self {
        Self {
            name,
            lists,
            tab: 0,
            tab_scroll: 0,
            titles: Vec::new(),
            live: Vec::new(),
            next: Some(0),
            loading: false,
            art: None,
        }
    }

    pub fn with_art(self, art: Option<String>) -> Self {
        Self { art, ..self }
    }
}

struct Part {
    titles: Vec<Title>,
    next: Option<u32>,
    /// The same list, once TMDB's number for its word is known.
    list: Option<List>,
}

/// One part of a list, counted from 0.
pub async fn titles(client: &Client, sources: &[Source], key: &str, list: &List, at: u32) -> Result<Vec<Title>> {
    Ok(part(client, sources, key, list, at).await?.titles)
}

async fn part(client: &Client, sources: &[Source], key: &str, list: &List, at: u32) -> Result<Part> {
    let more = |titles: Vec<Title>| {
        let next = (!titles.is_empty()).then_some(at + 1);
        Part { titles, next, list: None }
    };
    match list {
        // These never come from here.
        List::Live(_) | List::Sports | List::Games(_) | List::Later(_) | List::Game(_) => {
            Ok(Part { titles: Vec::new(), next: None, list: None })
        }
        List::Known(titles) => Ok(Part { titles: titles.clone(), next: None, list: None }),
        List::Tmdb(list) => Ok(more(tmdb::list(client, key, list, at as usize + 1).await?)),
        List::Keyword(word, list) => {
            let mut list = list.clone();
            // Without the word, TMDB would answer with everything it has.
            let id = tmdb::keyword(client, key, word).await.context("The server sent something unknown")?;
            list.filters.push(("with_keywords", id.to_string()));
            let titles = tmdb::list(client, key, &list, at as usize + 1).await?;
            Ok(Part { list: Some(List::Tmdb(list)), ..more(titles) })
        }
        List::AddOn(request) => {
            let paged = sources
                .iter()
                .filter(|source| source.manifest.transport_url == request.addon)
                .flat_map(|source| &source.manifest.catalogs)
                .any(|catalog| {
                    catalog.id == request.id && catalog.r#type == request.kind && catalog.supports_pagination()
                });
            let (titles, sent) = sources::page(client, request, None, at, None).await?;
            Ok(Part { titles, next: (paged && sent > 0).then_some(at + sent), list: None })
        }
    }
}

/// Everything in a list from the start, for a row.
pub async fn first(client: &Client, sources: &[Source], key: &str, list: &List) -> Vec<Title> {
    part(client, sources, key, list, 0).await.map(|part| part.titles).unwrap_or_default()
}

/// The first few names, as many as fit on a line.
pub fn names(all: Vec<&str>) -> String {
    let mut line = String::new();
    for name in all.into_iter().take(9) {
        if !line.is_empty() && line.chars().count() + name.chars().count() > 74 {
            continue;
        }
        if !line.is_empty() {
            line.push_str(", ");
        }
        line.push_str(name);
    }
    line
}

impl App {
    pub fn columns(&self) -> usize {
        if !self.tv || self.screen == Screen::Friends {
            return self.ui(|ui| ui.get_grid_columns()).unwrap_or(6).max(2) as usize;
        }
        // The keys of Search and the totals of the history stand to the left of the posters.
        let beside = match self.screen {
            Screen::Search => crate::ideas::KEYBOARD,
            Screen::Library if self.library_tab == 3 && !self.store.data.marks.is_empty() => crate::ideas::KEYBOARD,
            _ => 0.0,
        };
        let left = self.theme().left() + beside;
        let step = if self.grid_shape() == Shape::Wide { 268.0 } else { 176.0 };
        (((self.width() - left - 72.0 + 22.0) / step) as usize).max(2)
    }

    /// Channels have wide cards, everything else has posters.
    pub fn grid_shape(&self) -> Shape {
        match self.grid.first() {
            Some(Item::Live(_)) => Shape::Wide,
            Some(Item::Tile(folder)) if folder.sport().is_some() => Shape::Wide,
            _ => Shape::Poster,
        }
    }

    /// An item's card in a grid.
    pub fn grid_card(&self, item: &Item) -> crate::Card {
        let mut card = item.card(self.store.data.settings.ratings, Shape::Poster);
        if let Item::Tile(folder) = item
            && let Some(kind) = folder.sport()
        {
            card.badge = self.sport_count(kind).to_string().into();
        }
        card
    }

    pub fn fill_grid(&mut self, items: Vec<Item>, note: &str) {
        self.forget_places(|place| matches!(place, Place::Grid(_)));
        self.grid = items;
        self.grid_scroll = 0;
        self.grid_cards.set_vec(self.grid.iter().map(|item| self.grid_card(item)).collect::<Vec<_>>());
        let wide = self.grid_shape() == Shape::Wide;
        let tiles = !self.grid.is_empty() && self.grid.iter().all(|item| matches!(item, Item::Tile(_)));
        self.ui(|ui| {
            ui.set_grid_wide(wide);
            ui.set_grid_tiles(tiles);
        });
        let columns = self.columns() as i32;
        self.ui(|ui| {
            ui.set_grid_columns(columns);
            ui.set_grid_scroll(0);
        });
        self.grid_note(note);
        if !self.tv {
            self.see_again(1);
        }
    }

    /// Says why the grid is empty: the first sentence large, the rest below it.
    pub fn grid_note(&self, note: &str) {
        let (headline, note) = note.split_once(". ").unwrap_or((note, ""));
        self.ui(|ui| {
            ui.set_grid_headline(headline.into());
            ui.set_grid_note(note.into());
        });
    }

    pub fn show_library(&mut self) {
        self.look_ahead();
        self.library_tab = self.library_tab.min(self.library_pages().len() - 1);
        let items: Vec<Item> = match self.library_tab {
            0 => self.store.data.saved.iter().cloned().map(Item::Title).collect(),
            1 => {
                let mut titles: Vec<Title> = Vec::new();
                for progress in &self.store.data.progress {
                    if !titles.iter().any(|title| title.id == progress.title.id) {
                        titles.push(progress.title.clone());
                    }
                }
                titles.into_iter().map(Item::Title).collect()
            }
            crate::picker::TAB => Vec::new(),
            crate::cloud::TAB => self.cloud_items(),
            2 => self.coming().into_iter().map(Item::Coming).collect(),
            _ => self.history(),
        };
        if self.library_tab != 3 {
            self.hide_history();
        }
        if !self.picking() {
            self.hide_picker();
        }
        let cloud = self.cloud_note();
        let note = match (items.is_empty(), self.library_tab) {
            (false, _) => "",
            (true, crate::picker::TAB) => "",
            (true, crate::cloud::TAB) => &cloud,
            (true, 0) => "Nothing saved yet. Open a title and choose Save to keep it here.",
            (true, 1) => "Nothing watched yet. Titles you start show here, so you can go back to them.",
            (true, 2) => {
                "No new episodes yet. Save or watch a series, and its next episodes show here with their days."
            }
            (true, _) => "No history yet. What you finish shows here, day by day.",
        };
        self.leave_hero();
        self.scene_of(items.first().and_then(|item| item.title()).cloned().as_ref(), true);
        self.show_ideas(items.is_empty() && !matches!(self.library_tab, crate::picker::TAB | crate::cloud::TAB));
        self.fill_grid(items, note);
        let (tab, pages) = (self.library_tab as i32, texts(self.library_pages()));
        self.ui(|ui| {
            ui.set_grid_title("Library".into());
            ui.set_grid_staged(false);
            ui.set_grid_tabs(pages);
            ui.set_grid_tab(tab);
            ui.set_grid_tab_scroll(0);
        });
        if self.picking() {
            self.open_picker();
        }
    }

    // A collection or catalog

    pub fn show_folder(&mut self, folder: Folder) {
        self.folder_turn += 1;
        self.show_ideas(false);
        self.hide_history();
        self.hide_picker();
        self.leave_hero();
        // A catalog has no picture of its own, a collection opens on its stage.
        let staged = folder.art.is_some();
        self.scene_from(folder.art.clone(), !staged);
        self.screen = Screen::Folder;
        self.dock_focused = false;
        (self.zone, self.row, self.col) = (0, 0, folder.tab);
        let tabs = if folder.lists.len() > 1 {
            folder.lists.iter().map(|(name, _)| name.clone()).collect()
        } else {
            Vec::new()
        };
        // With nothing to choose above it, the grid has the focus.
        if tabs.is_empty() {
            (self.zone, self.col) = (1, 0);
        }
        let (name, tab, scroll) = (folder.name.clone(), folder.tab as i32, folder.tab_scroll as i32);
        self.ui(|ui| {
            ui.set_grid_title(name.into());
            ui.set_grid_staged(staged);
            ui.set_grid_line("".into());
            ui.set_grid_tabs(texts(tabs));
            ui.set_grid_tab(tab);
            ui.set_grid_tab_scroll(scroll);
            ui.set_screen(Screen::Folder);
        });
        let titles = folder.titles.iter().cloned().map(Item::Title);
        let items: Vec<Item> = titles.chain(folder.live.iter().cloned().map(Item::Live)).collect();
        let fresh = items.is_empty();
        let next = if fresh { Some(0) } else { folder.next };
        self.folder = Some(Folder { loading: false, next, ..folder });
        self.fill_grid(items, if fresh { crate::loading::WAITS } else { "" });
        if fresh {
            self.load_more();
        } else {
            self.tell_folder();
        }
    }

    /// Names some of what is in the open collection, under its title.
    fn tell_folder(&self) {
        let Some(folder) = &self.folder else { return };
        let sport = folder.lists.get(folder.tab).and_then(|(_, list)| self.sport_line(list));
        if let Some(line) = sport {
            return self.ui(|ui| ui.set_grid_line(line.into())).unwrap_or_default();
        }
        let line = names(if folder.titles.is_empty() {
            folder.live.iter().map(|live| live.name.as_str()).collect()
        } else {
            folder.titles.iter().map(|title| title.name.as_str()).collect()
        });
        if !line.is_empty() {
            self.ui(|ui| ui.set_grid_line(line.into()));
        }
    }

    pub fn pick_folder_tab(&mut self, tab: usize) {
        let shown = self.fit(self.theme().left(), 132.0);
        let Some(folder) = self.folder.as_mut().filter(|folder| tab < folder.lists.len()) else { return };
        folder.tab_scroll = crate::input::follow(folder.tab_scroll, tab, shown);
        let (scroll, same) = (folder.tab_scroll as i32, folder.tab == tab);
        if !same {
            (folder.tab, folder.next, folder.loading) = (tab, Some(0), false);
            folder.titles.clear();
            folder.live.clear();
        }
        self.ui(|ui| ui.set_grid_tab_scroll(scroll));
        if same {
            return;
        }
        self.folder_turn += 1;
        self.ui(|ui| ui.set_grid_tab(tab as i32));
        self.fill_grid(Vec::new(), crate::loading::WAITS);
        self.load_more();
    }

    /// Loads the next part of the open folder, unless it is on its way or there is none.
    pub fn load_more(&mut self) {
        let Some(folder) = self.folder.as_mut().filter(|folder| !folder.loading) else { return };
        let (Some(at), Some((_, list))) = (folder.next, folder.lists.get(folder.tab)) else { return };
        folder.loading = true;
        if let List::Live(topic) = list {
            let topic = *topic;
            return self.load_airing(topic);
        }
        let (turn, list) = (self.folder_turn, list.clone());
        if self.load_sport(&list) {
            return;
        }
        let (client, sources) = (self.client.clone(), self.sources.clone());
        let key = self.store.data.settings.tmdb_key.clone();
        self.spawn(async move {
            // Moving quickly along the tabs asks only for the one it ends on.
            if at == 0 {
                tokio::time::sleep(Duration::from_millis(180)).await;
            }
            if !crate::app::still(move |app| app.folder_turn == turn).await {
                return;
            }
            let part = part(&client, &sources, &key, &list, at).await;
            post(move |app| {
                if app.folder_turn == turn && app.folder.is_some() {
                    app.part_arrived(part);
                }
            });
        });
    }

    /// The sports or the games of the folder that is open. They are not kept in it, because they change.
    pub fn sport_arrived(&mut self, items: Vec<Item>) {
        let Some(folder) = &mut self.folder else { return };
        (folder.loading, folder.next) = (false, None);
        folder.live.clear();
        let note = if items.is_empty() { "There is nothing in this list" } else { "" };
        self.fill_grid(items, note);
        self.tell_folder();
        self.show_focus();
    }

    /// The channels of the folder that is open.
    pub fn airing_arrived(&mut self, live: Vec<Live>) {
        let Some(folder) = &mut self.folder else { return };
        (folder.loading, folder.next) = (false, None);
        folder.live.clone_from(&live);
        let note = if live.is_empty() { "There is nothing in this list" } else { "" };
        self.fill_grid(live.into_iter().map(Item::Live).collect(), note);
        self.tell_folder();
        self.show_focus();
    }

    fn part_arrived(&mut self, part: Result<Part>) {
        let ratings = self.store.data.settings.ratings;
        let columns = self.columns();
        let Some(folder) = &mut self.folder else { return };
        folder.loading = false;
        let mut failed = false;
        let before = folder.titles.len();
        match part {
            Ok(part) => {
                for title in part.titles {
                    if !folder.titles.iter().any(|known| known.id == title.id) {
                        folder.titles.push(title);
                    }
                }
                // An add-on that repeats itself has no more to give.
                folder.next = part.next.filter(|_| folder.titles.len() > before);
                if let (Some(list), Some(slot)) = (part.list, folder.lists.get_mut(folder.tab)) {
                    slot.1 = list;
                }
            }
            Err(_) => (folder.next, failed) = (None, true),
        }
        let new: Vec<Item> = folder.titles[before..].iter().cloned().map(Item::Title).collect();
        let few = folder.titles.len() < columns * 4;
        let note = match (folder.titles.is_empty(), failed) {
            (false, _) => "",
            (true, true) => "This list couldn't be loaded. Check your connection and try again.",
            (true, false) => "There is nothing in this list",
        };
        for item in new {
            self.grid_cards.push(item.card(ratings, Shape::Poster));
            self.grid.push(item);
        }
        debug_assert_eq!(self.grid_cards.row_count(), self.grid.len());
        self.grid_note(note);
        if before == 0 {
            self.tell_folder();
        }
        self.show_focus();
        if !self.tv && before == 0 {
            self.see_again(1);
        }
        if few {
            self.load_more();
        }
    }
}
