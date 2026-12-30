//! What the Homes that show one shelf at a time share: turning to another shelf with the remote, the wheel or a swipe, and
//! loading what comes next.

use std::time::{Duration, Instant};

use crate::app::App;
#[cfg(not(target_os = "android"))]
use crate::app::Place;
use crate::home::roster::LIST;
use crate::input::step;
use crate::{Layout, Screen};

/// What one notch of a mouse's wheel moves. A touchpad sends many smaller steps.
pub const NOTCH: f32 = 60.0;
/// After so long without a step, a swipe has ended.
const STILL: Duration = Duration::from_millis(200);
/// How many cards of the next shelf a computer loads ahead: as many as a wide window shows.
#[cfg(not(target_os = "android"))]
const NEXT: usize = 8;

impl App {
    /// Home is open and shows one shelf at a time.
    pub fn shows_one_shelf(&self) -> bool {
        self.screen == Screen::Home
            && matches!(
                self.theme().layout(),
                Layout::Row
                    | Layout::Spotlight
                    | Layout::Strips
                    | Layout::Stage
                    | Layout::Panes
                    | Layout::Billboard
                    | Layout::Feed
                    | Layout::Pager
            )
    }

    /// Shows another shelf, at the title where it was left.
    pub fn turn_to_shelf(&mut self, row: usize) {
        let Some(shelf) = self.shelves.get(row) else { return };
        (self.row, self.col) = (row, shelf.col);
        if self.zone == LIST || self.is_on_bar() || self.is_tapes() {
            self.zone = 0;
        }
        self.hovers += 1;
        self.home_moved();
        #[cfg(not(target_os = "android"))]
        self.load_next_shelf();
    }

    /// A computer's cards ask for their pictures when they are built, which on this Home is when their shelf opens.
    #[cfg(not(target_os = "android"))]
    pub fn load_next_shelf(&mut self) {
        let row = self.home_row + 1;
        let Some(shelf) = self.shelves.get(row).filter(|_| !self.tv && self.shows_one_shelf() && !self.is_pager())
        else {
            return;
        };
        let shape = shelf.shape;
        let near = shelf.items.iter().enumerate().skip(shelf.scroll).take(NEXT);
        let wanted: Vec<_> = near.filter_map(|(col, item)| Some((item.art(shape)?, Place::Shelf(row, col)))).collect();
        for (url, place) in wanted {
            self.picture((url, shape), place, true);
        }
    }

    /// What a swipe has moved so far, or nothing when a new one begins.
    pub fn swiped(&mut self, so_far: f32) -> f32 {
        let now = Instant::now();
        let new = now - std::mem::replace(&mut self.swipe.0, now) > STILL;
        if new {
            self.swipe.1 = false;
        }
        if new { 0.0 } else { so_far }
    }

    /// A notch of a mouse goes to the next shelf. A swipe on a touchpad does so once, however long it is.
    pub fn wheel_shelves(&mut self, by: f32) {
        self.wheel.1 = self.swiped(self.wheel.1);
        if by % NOTCH != 0.0 {
            self.wheel.1 += by;
            if self.swipe.1 || self.wheel.1.abs() < NOTCH {
                return;
            }
            self.swipe.1 = true;
        }
        if by == 0.0 {
            return;
        }
        self.next_shelf(by > 0.0);
    }

    pub fn next_shelf(&mut self, forward: bool) {
        if self.is_pager() {
            return self.turn_page(forward);
        }
        let mut row = self.home_row;
        if step(&mut row, forward, self.shelves.len()) {
            self.touched = true;
            self.turn_to_shelf(row);
            self.show_focus();
        }
    }
}

#[cfg(test)]
pub mod tests {
    use super::*;
    use crate::app::with;
    use crate::art::Shape;
    use crate::home::{Item, ShelfData};
    use crate::titles::Title;

    pub fn shelf(name: &str, count: usize) -> ShelfData {
        let title = |at| Item::Title(Title { id: format!("{name}{at}"), name: name.into(), ..Title::default() });
        ShelfData {
            key: name.into(),
            name: name.into(),
            kind: String::new(),
            items: (0..count).map(title).collect(),
            col: 0,
            scroll: 0,
            shape: Shape::Tile,
            captioned: true,
            numbered: false,
        }
    }

    /// A notch turns one shelf each time, a swipe one in all, and neither does so behind a menu.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_wheel_turns_shelves() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.store.data.settings.theme = "handheld/White".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            app.shelves = (0..30).map(|at| shelf(&at.to_string(), 9)).collect();
            app.turn_to_shelf(0);
            (0..3).for_each(|_| app.wheel(0.0, -NOTCH));
            assert_eq!(app.home_row, 3);
            app.wheel(0.0, NOTCH);
            assert_eq!(app.home_row, 2);
            (0..60).for_each(|_| app.wheel(0.0, -17.0));
            assert_eq!(app.home_row, 3);
            std::thread::sleep(STILL * 2);
            (0..60).for_each(|_| app.wheel(0.0, 17.0));
            assert_eq!(app.home_row, 2);
            app.show_menu(vec![(crate::desktop::Pick::Play, "Play".into(), true)], None, String::new(), 10.0, 10.0);
            app.wheel(0.0, -NOTCH);
            assert_eq!(app.home_row, 2);
        });
        drop(window);
    }

    /// Nothing is loaded for a background that this Home doesn't have.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn no_picture_is_loaded_for_behind() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.store.data.settings.theme = "handheld/White".into();
            app.wear();
            app.open(Screen::Home);
            let folder = crate::collections::ALL[0].folders.iter().find(|folder| folder.art().is_some()).unwrap();
            app.shelves = vec![shelf("a", 2)];
            app.shelves[0].items[1] = Item::Tile(folder);
            app.turn_to_shelf(0);
            let empty = app.scene_shown.clone();
            app.col = 1;
            app.home_moved();
            assert_eq!(app.scene_shown, empty);
        });
        drop(window);
    }
}
