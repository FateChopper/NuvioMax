//! The pictures in the cards: which are wanted, where they go, and showing them a few at a time.

use std::time::Duration;

use slint::{ComponentHandle, Image, TimerMode, VecModel};

use super::{App, post, with};
use crate::art::{self, Shape};
use crate::home::Item;
use crate::pictures::{self, Key, Pictures};
use crate::{Card, Screen, Ui};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Place {
    Shelf(usize, usize),
    /// In the start of the next shelf, on a Home that shows one shelf at a time.
    Next(usize),
    /// In the list of the viewer's own titles beside Home.
    Roster(usize),
    /// The wide picture of a title of the open shelf, on the Home whose chosen title opens.
    Opened(usize),
    Grid(usize),
    Idea(usize),
    /// A title in the pictures of the themes: its poster, and its wide art.
    Example(usize),
    ExampleWide(usize),
    Episode(usize),
    Addon(usize),
    Cast(usize),
    /// Someone in the paused picture.
    #[cfg(not(target_os = "android"))]
    OnScreen(usize),
    Similar(usize),
    Part(usize),
    Profile(usize),
    /// Someone in the account, large on their page and small in the corner.
    Viewer(usize),
    ViewerSmall(usize),
    /// Only read, for a page that is going to show it.
    Nowhere,
    Channel(usize),
    /// The same on a card.
    Station(usize),
    Download(usize),
    Person(usize),
    Logo,
    /// What the library picked.
    Pick,
    // Music: a cover in a row, a song of an album, the album's own cover, an artist's albums, the queue, what plays.
    Tune(usize, usize),
    TuneRow(usize),
    PageArt,
    PageAlbum(usize),
    Queued(usize),
    Cover,
}

impl App {
    /// Drops every picture, for a theme that wants them cut differently.
    pub fn forget_pictures(&mut self) {
        self.pictures = Pictures::new(self.pictures.folder.clone(), self.pictures.usual);
        self.arrived.clear();
        self.places.clear();
        // The cards of Home hold some of them, too.
        self.shelf_cards.clear();
        self.scenes.clear();
        self.scene_shown.clear();
    }

    pub fn pictures_folder(&self) -> std::path::PathBuf {
        self.pictures.folder.clone()
    }

    pub fn forget_places(&mut self, gone: impl Fn(&Place) -> bool) {
        self.places.retain(|_, places| {
            places.retain(|place| !gone(place));
            !places.is_empty()
        });
    }

    /// This picture is in this place, or on its way there.
    pub fn is_placed(&self, key: &Key, place: &Place) -> bool {
        self.places.get(key).is_some_and(|places| places.contains(place))
    }

    /// Shows a picture in a card, loading it first if `load` is set and it isn't there yet.
    pub fn picture(&mut self, key: Key, place: Place, load: bool) {
        if let Some(image) = self.pictures.get(&key) {
            self.place(place, Some(image));
        } else if load && self.pictures.claim(&key) {
            let unit = self
                .window
                .upgrade()
                .map_or(1.0, |window| window.global::<Ui>().get_u() * window.window().scale_factor());
            // Bigger than the card, because the focused one grows and the grid's are wider.
            let width = match key.1 {
                Shape::Poster => 185.0,
                Shape::Slim => 150.0,
                Shape::Wide => 285.0,
                Shape::Broad => 320.0,
                Shape::Large => 560.0,
                Shape::Square => 192.0,
                Shape::Tile => 280.0,
                Shape::Small => 140.0,
                Shape::Cell => 230.0,
                Shape::Pair => 470.0,
                Shape::Block => 700.0,
                Shape::Hall => 860.0,
                Shape::Bay => 520.0,
                Shape::Soft | Shape::Arch => 210.0,
                Shape::Clip => 420.0,
                Shape::Stream => 350.0,
                Shape::Preview => 780.0,
                Shape::World => 230.0,
                Shape::Strip => 96.0,
                // The pane of glass is smaller than an opened strip, and the cards of a deck lie behind the picture.
                Shape::Opened if self.is_panes() || self.is_deck() => 700.0,
                Shape::Opened => 900.0,
                // On a computer a page is a little larger than on a TV.
                Shape::Page => {
                    if self.tv {
                        552.0
                    } else {
                        690.0
                    }
                }
                Shape::Shortcut => 84.0,
                Shape::Album => 184.0,
                Shape::Tape => 228.0,
                Shape::Face => 124.0,
                Shape::Person => 204.0,
                Shape::Cover => 420.0,
                Shape::Logo => 440.0,
                Shape::Mark => 150.0,
            } * unit.clamp(0.8, self.pictures.sharpest());
            let (client, gates, folder) =
                (self.client.clone(), self.pictures.gates.clone(), self.pictures.folder.clone());
            let wanted = key.clone();
            self.spawn(async move {
                let picture = pictures::load(&client, &gates, &folder, &wanted, width as u32).await.ok();
                post(move |app| app.picture_arrived(wanted, picture));
            });
        }
        let places = self.places.entry(key).or_default();
        if !places.contains(&place) {
            places.push(place);
        }
    }

    /// Pictures are shown a few at a time. Handing many to the graphics card at once would make a slide stutter.
    fn picture_arrived(&mut self, key: Key, picture: Option<art::Picture>) {
        self.arrived.push_back((key, picture));
        if !self.unpacker.running() {
            self.unpacker.start(TimerMode::Repeated, Duration::from_millis(12), || with(App::unpack));
        }
    }

    fn unpack(&mut self) {
        for _ in 0..if self.tv { 1 } else { 3 } {
            match self.arrived.pop_front() {
                Some((key, picture)) => self.show_picture(key, picture),
                None => return self.unpacker.stop(),
            }
        }
    }

    /// Gives back the widest pictures that are in no card. One takes as much memory as eight posters.
    pub fn drop_opened(&mut self) {
        let places = &self.places;
        self.pictures.drop_those(|key| matches!(key.1, Shape::Opened | Shape::Page) && !places.contains_key(key));
    }

    pub fn show_picture(&mut self, key: Key, picture: Option<art::Picture>) {
        for old in self.pictures.arrived(key.clone(), picture) {
            for place in self.places.remove(&old).unwrap_or_default() {
                self.place(place, None);
            }
        }
        if let Some(image) = self.pictures.get(&key) {
            for place in self.places.get(&key).cloned().unwrap_or_default() {
                self.place(place, Some(image.clone()));
            }
        }
        // It may have come after its title was left.
        if matches!(key.1, Shape::Opened | Shape::Page) {
            self.drop_opened();
        }
    }

    fn place(&mut self, place: Place, image: Option<Image>) {
        use slint::Model;
        let set_card = |cards: &VecModel<Card>, index: usize| {
            if let Some(mut card) = cards.row_data(index) {
                card.has_art = image.is_some();
                card.art = image.clone().unwrap_or_default();
                cards.set_row_data(index, card);
            }
        };
        let set_song = |rows: &VecModel<crate::SongRow>, index: usize| {
            if let Some(mut row) = rows.row_data(index) {
                row.has_art = image.is_some();
                row.art = image.clone().unwrap_or_default();
                rows.set_row_data(index, row);
            }
        };
        match place {
            Place::Tune(row, col) => {
                if let Some(cards) = self.music.shelf_cards.get(row) {
                    set_card(cards, col);
                }
            }
            Place::PageAlbum(col) => set_card(&self.music.page_cards, col),
            Place::TuneRow(at) => set_song(&self.music.rows, at),
            Place::Queued(at) => set_song(&self.music.queue_rows, at),
            Place::Cover | Place::PageArt => {
                self.ui_tunes(|tunes| {
                    let there = image.is_some();
                    let image = image.unwrap_or_default();
                    if place == Place::Cover {
                        tunes.set_has_cover(there);
                        tunes.set_cover(image);
                    } else {
                        tunes.set_page_has_art(there);
                        tunes.set_page_art(image);
                    }
                });
            }
            Place::Shelf(row, col) => {
                if let Some(cards) = self.shelf_cards.get(row) {
                    set_card(cards, col);
                }
            }
            Place::Next(index) => set_card(&self.next_cards, index),
            Place::Roster(index) => set_card(&self.roster_cards, index),
            Place::Opened(index) => set_card(&self.opened, index),
            Place::Grid(index) => set_card(&self.grid_cards, index),
            Place::Idea(index) => set_card(&self.ideas.cards, index),
            Place::Example(index) => set_card(&self.ideas.examples.0, index),
            Place::ExampleWide(index) => set_card(&self.ideas.examples.1, index),
            Place::Episode(index) => set_card(&self.episode_cards, index),
            Place::Cast(index) => set_card(&self.cast_cards, index),
            #[cfg(not(target_os = "android"))]
            Place::OnScreen(index) => set_card(&self.people_cards, index),
            Place::Similar(index) => set_card(&self.similar_cards, index),
            Place::Part(index) => set_card(&self.part_cards, index),
            Place::Profile(index) => set_card(&self.account.cards, index),
            Place::Nowhere => {}
            Place::Viewer(at) => self.face_arrived(at, false, image),
            Place::ViewerSmall(at) => self.face_arrived(at, true, image),
            Place::Channel(at) => self.logo_arrived(at, image),
            Place::Station(at) => self.card_logo_arrived(at, image),
            Place::Person(at) => self.person_arrived(at, image),
            Place::Addon(index) => {
                if let Some(mut row) = self.addon_rows.row_data(index) {
                    row.has_logo = image.is_some();
                    row.logo = image.unwrap_or_default();
                    self.addon_rows.set_row_data(index, row);
                }
            }
            Place::Download(index) => {
                if let Some(mut row) = self.download_rows.row_data(index) {
                    row.has_art = image.is_some();
                    row.art = image.unwrap_or_default();
                    self.download_rows.set_row_data(index, row);
                }
            }
            Place::Pick => {
                self.ui(|ui| {
                    let mut picked = ui.get_picked();
                    picked.has_art = image.is_some();
                    picked.art = image.unwrap_or_default();
                    ui.set_picked(picked);
                });
            }
            Place::Logo => {
                self.ui(|ui| {
                    let mut hero = ui.get_hero();
                    hero.has_logo = image.is_some();
                    hero.logo = image.unwrap_or_default();
                    ui.set_hero(hero);
                });
            }
        }
    }

    /// Asks for the pictures in and just around the window.
    pub fn load_visible(&mut self) {
        // The desktop's cards ask for their pictures themselves.
        if !self.tv && !matches!(self.screen, Screen::Friends | Screen::Song) {
            return;
        }
        if self.tv
            && let Some(window) = self.window.upgrade()
        {
            let size = window.window().size();
            self.pictures.fit_room(size.width, size.height);
        }
        let mut wanted: Vec<(Key, Place)> = Vec::new();
        let mut want = |item: &Item, shape: Shape, place: Place| {
            wanted.extend(item.art(shape).map(|url| ((url, shape), place)));
        };
        let left = self.theme().left();
        match self.screen {
            Screen::Home | Screen::Splash | Screen::Who => {
                // A grid shows one shelf, and the next one may be opened soon.
                let feed = self.theme().layout() == crate::Layout::Feed;
                // The pages have pictures of their own.
                let (above, below) = match self.theme().layout() {
                    crate::Layout::Pager => (0, 0),
                    _ if feed => (0, 2),
                    _ => (1, 4),
                };
                let near = self.shelves.iter().enumerate().skip(self.shelf_scroll.saturating_sub(above)).take(below);
                for (row, shelf) in near {
                    let count = if feed {
                        self.tile_columns * 4 + 2
                    } else if self.is_spotlight() || self.is_strips() {
                        12
                    } else {
                        self.fit(left, shelf.step()) + 5
                    };
                    // A wall is seen as a whole, whatever its focus.
                    let wall = self.is_wall(row);
                    let (first, count) =
                        if wall { (0, shelf.items.len()) } else { (shelf.scroll.saturating_sub(2), count) };
                    for (col, item) in shelf.items.iter().enumerate().skip(first).take(count) {
                        want(item, self.shape_on_home(row, col), Place::Shelf(row, col));
                    }
                }
            }
            Screen::Search | Screen::Library | Screen::Folder | Screen::Friends => {
                let columns = self.columns();
                let first = self.grid_scroll.saturating_sub(1) * columns;
                for (index, item) in self.grid.iter().enumerate().skip(first).take(columns * 5) {
                    want(item, self.grid_shape(), Place::Grid(index));
                }
            }
            Screen::Details => {
                let first = self.episode_scroll.saturating_sub(2);
                for (index, episode) in self.episodes.iter().enumerate().skip(first).take(self.episodes_fit() + 5) {
                    if let Some(art) = episode.still.clone().or_else(|| self.title.backdrop.clone()) {
                        wanted.push(((art, Shape::Wide), Place::Episode(index)));
                    }
                }
                if let Some(details) = &self.details {
                    let first = self.cast_scroll.saturating_sub(2);
                    let near = details.cast.iter().enumerate().skip(first).take(self.cast_fit() + 5);
                    wanted.extend(near.filter_map(|(index, person)| {
                        Some(((person.photo.clone()?, Shape::Face), Place::Cast(index)))
                    }));
                    let first = self.similar_scroll.saturating_sub(2);
                    let near = details.similar.iter().enumerate().skip(first).take(self.similar_fit() + 5);
                    wanted.extend(near.filter_map(|(index, title)| {
                        Some(((crate::posters::of(title)?, Shape::Poster), Place::Similar(index)))
                    }));
                    let first = self.parts_scroll.saturating_sub(2);
                    let near = self.parts.iter().enumerate().skip(first).take(self.episodes_fit() + 4);
                    wanted.extend(near.filter_map(|(index, folder)| {
                        Some(((Item::Tile(folder).art(Shape::Wide)?, Shape::Wide), Place::Part(index)))
                    }));
                }
            }
            Screen::Music | Screen::Song => wanted = self.music_in_view(),
            Screen::Live => return self.live_in_view(),
            _ => {}
        }
        wanted.extend(
            self.ideas_in_view()
                .filter_map(|(index, item)| Some(((item.art(Shape::Poster)?, Shape::Poster), Place::Idea(index)))),
        );
        for (key, place) in wanted {
            self.want(key, place);
        }
        if self.screen == Screen::Home {
            self.load_roster();
        }
    }

    /// This picture is in view: it is loaded, or kept for longer when it is there already.
    pub fn want(&mut self, key: Key, place: Place) {
        if self.is_placed(&key, &place) {
            self.pictures.touch(&key);
        } else {
            self.picture(key, place, true);
        }
    }
}
