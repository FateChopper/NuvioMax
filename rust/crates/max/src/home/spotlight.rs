//! The Home where one title fills the screen, as on a PlayStation: small squares of one shelf, the buttons of the chosen
//! title, and the start of the next shelf below. `ui/homes/spotlight.slint` and `ui/desktop/homes/spotlight.slint` draw it.

use crate::app::{App, Place};
use crate::art::Shape;
use crate::home::Item;
use crate::home::one_shelf::NOTCH;
use crate::home::pager::DETAILS;
use crate::input::{Press, step};
use crate::{Layout, Screen};
use slint::Model as _;

/// The cards of the next shelf. The squares are in zone 0, as the cards of every Home.
pub const NEXT: usize = 3;
/// The buttons have zones of their own, so that the row and the column stay at the chosen title.
pub const PLAY: usize = 40;
pub const SAVE: usize = 41;
pub const MORE: usize = 42;
/// The name of the shelf that comes next, which a click turns to.
pub const NEXT_NAME: usize = 43;

/// How many cards of the next shelf a wide window shows.
const AHEAD: usize = 7;

impl App {
    pub fn is_spotlight(&self) -> bool {
        self.screen == Screen::Home && self.theme().layout() == Layout::Spotlight
    }

    pub fn spotlight_press(&mut self, press: Press) {
        self.touched = true;
        match (self.zone, press) {
            (NEXT, Press::Ok) => {
                let (row, col) = (self.home_row + 1, self.col);
                if let Some(shelf) = self.shelves.get_mut(row) {
                    shelf.col = col;
                    self.zone = 0;
                    self.turn_to_shelf(row);
                    self.open_card();
                }
            }
            (PLAY..=MORE, Press::Ok | Press::Left | Press::Right) => self.title_button(press),
            (PLAY..=MORE, Press::Up) => self.zone = 0,
            (PLAY..=MORE, Press::Down) => {
                if self.home_row + 1 < self.shelves.len() {
                    self.zone = 0;
                    self.next_shelf(true);
                }
            }
            (_, Press::Up) if self.home_row == 0 => self.press_from_dock(press),
            (_, Press::Up) => self.next_shelf(false),
            (_, Press::Down) => self.zone = PLAY,
            (_, Press::Left | Press::Right) => self.next_title(press == Press::Right),
            (_, Press::Ok) => self.open_card(),
            (_, Press::Back) => {}
        }
    }

    /// OK, left or right on one of the chosen title's buttons.
    pub fn title_button(&mut self, press: Press) {
        match (self.zone, press) {
            (PLAY, Press::Ok) => self.start_chosen(),
            (SAVE, Press::Ok) => {
                if let Some(title) = self.title_at(0, self.row, self.col) {
                    self.save_title(&title);
                    self.store.save();
                    self.show_home();
                }
            }
            (MORE, Press::Ok) => {
                let (x, y) = self.ui(|ui| (ui.get_more_x(), ui.get_more_y())).unwrap_or_default();
                self.open_menu(0, self.row, self.col, x, y);
            }
            _ => {
                let mut at = self.zone - PLAY;
                let buttons = if self.title_at(0, self.row, self.col).is_some() { 3 } else { 1 };
                step(&mut at, press == Press::Right, buttons);
                self.zone = PLAY + at;
            }
        }
    }

    fn next_title(&mut self, forward: bool) {
        let count = self.shelves.get(self.row).map_or(0, |shelf| shelf.items.len());
        if step(&mut self.col, forward, count) {
            self.home_moved();
        }
    }

    /// The wheel turned sideways, or with Shift, goes along the titles.
    pub fn wheel_titles(&mut self, by: f32) {
        self.wheel.0 = self.swiped(self.wheel.0) + by;
        if self.wheel.0.abs() >= NOTCH {
            let forward = self.wheel.0 > 0.0;
            self.wheel.0 -= NOTCH.copysign(self.wheel.0);
            self.touched = true;
            self.next_title(forward);
            self.show_focus();
        }
    }

    /// How many squares are in sight beside the chosen one, in design units as in `Squares`. On a TV the chosen one stays
    /// at the left, so there the others don't count.
    pub fn squares_fit(&self) -> usize {
        if self.tv {
            return 1;
        }
        let chosen = 128.0 + 24.0 + 212.0 + 16.0;
        1 + self.fit(2.0 * self.theme().left() + chosen, 92.0 + 16.0)
    }

    /// Plays the chosen title, or opens what can't be played.
    pub fn start_chosen(&mut self) {
        match self.item_at(0, self.row, self.col) {
            Some(Item::Live(live)) => self.play_live(live),
            Some(Item::Coming(_)) | None => self.open_card(),
            Some(item) => match item.title().cloned() {
                Some(title) => self.play_now(title),
                None => self.open_item(item),
            },
        }
    }

    /// What the first button does with a title, and whether the title is in the library.
    pub fn show_buttons(&mut self, row: usize, col: usize) {
        let item = self.item_at(0, row, col);
        let title = item.as_ref().and_then(Item::title);
        let word = match &item {
            Some(Item::Resume(progress)) if progress.position > 0.0 => "Continue",
            Some(Item::Live(_)) => "Watch",
            Some(Item::Title(title)) if title.kind == crate::channels::KIND => "Watch",
            Some(Item::Resume(_) | Item::Title(_) | Item::Seen(_)) => "Play",
            _ => "Open",
        };
        let saved = title.is_some_and(|title| self.store.data.is_saved(title));
        let more = title.is_some();
        // A year would only repeat the line above.
        let note = match &item {
            Some(item @ (Item::Resume(_) | Item::Coming(_) | Item::Live(_))) => item.card(false, Shape::Small).caption,
            _ => "".into(),
        };
        self.ui(|ui| {
            ui.set_button_note(note);
            ui.set_first_button(word.into());
            ui.set_is_saved(saved);
            ui.set_more_buttons(more);
        });
        if !more {
            self.page_button = PLAY;
            if (SAVE..=MORE).contains(&self.zone) || self.zone == DETAILS {
                self.zone = PLAY;
            }
        }
    }

    /// Fills the start of the next shelf, whose cards are wide there.
    pub fn show_next_shelf(&mut self) {
        let items: Vec<Item> = match self.shelves.get(self.home_row + 1) {
            Some(shelf) => shelf.items.iter().take(AHEAD).cloned().collect(),
            None => Vec::new(),
        };
        let cards: Vec<_> = items.iter().map(|item| item.card(false, Shape::Wide)).collect();
        // Every catalog that arrives fills Home again, mostly with the same titles here.
        let name = |card: &crate::Card| (card.id.clone(), card.title.clone(), card.caption.clone());
        if self.next_cards.iter().map(|card| name(&card)).eq(cards.iter().map(name)) {
            return;
        }
        self.forget_places(|place| matches!(place, Place::Next(_)));
        self.next_cards.set_vec(cards);
        for (at, item) in items.iter().enumerate() {
            if let Some(url) = item.art(Shape::Wide) {
                self.picture((url, Shape::Wide), Place::Next(at), true);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::with;
    use crate::home::one_shelf::tests::shelf;

    /// With a remote's four arrows from the squares to the buttons, the next shelf and the menu, and back.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "spotlight/Midnight".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            app.shelves = vec![shelf("a", 9), shelf("b", 2)];
            app.dock_focused = false;
            (app.zone, app.row, app.col) = (0, 0, 0);
            let mut go = |presses: &[Press], end: (usize, usize, usize), dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!((now, app.dock_focused), (end, dock), "after {presses:?}");
            };
            use Press::{Back, Down, Left, Right, Up};
            go(&[Left], (0, 0, 0), false);
            go(&[Right, Right, Right], (0, 0, 3), false);
            go(&[Down], (PLAY, 0, 3), false);
            go(&[Right, Right, Right], (MORE, 0, 3), false);
            go(&[Left, Up], (0, 0, 3), false);
            go(&[Down, Down], (0, 1, 0), false);
            go(&[Right, Right, Down, Down], (PLAY, 1, 1), false);
            go(&[Up, Up], (0, 0, 3), false);
            go(&[Up], (0, 0, 3), true);
            go(&[Down], (0, 0, 3), false);
            go(&[Down, Back], (0, 0, 0), false);
        });
        drop(window);
    }
}
