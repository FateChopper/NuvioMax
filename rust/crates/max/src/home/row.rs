//! The Home that shows one shelf at a time, as the Switch does: the shelves' names, large squares, what the chosen one is,
//! and the navigation as round buttons below. `ui/homes/row.slint` and `ui/desktop/homes/row.slint` draw it.

use crate::app::App;
use crate::input::{ORB, Press, step};
use crate::{Layout, Screen};

/// Where the shelves' names are. The titles are in zone 0, as on every Home.
pub const NAMES: usize = 7;

impl App {
    /// Whether the navigation is below the page.
    pub fn nav_below(&self) -> bool {
        self.screen == Screen::Home && matches!(self.theme().layout(), Layout::Row | Layout::Panes)
    }

    pub fn row_home_press(&mut self, press: Press) {
        self.touched = true;
        match (self.zone, press) {
            (NAMES, Press::Left | Press::Right) => {
                let mut row = self.row;
                if step(&mut row, press == Press::Right, self.shelves.len()) {
                    self.turn_to_shelf(row);
                }
            }
            (NAMES, Press::Down | Press::Ok) => {
                self.zone = 0;
                self.turn_to_shelf(self.row);
            }
            (NAMES, Press::Up) => (self.dock_focused, self.dock_index) = (true, ORB),
            (_, Press::Up) => self.zone = NAMES,
            (_, Press::Down) => self.enter_dock(),
            (_, Press::Left | Press::Right) => {
                let count = self.shelves.get(self.row).map_or(0, |shelf| shelf.items.len());
                if step(&mut self.col, press == Press::Right, count) {
                    self.home_moved();
                }
            }
            (_, Press::Ok) => self.open_card(),
            (_, Press::Back) => {}
        }
    }

    /// The orb stands above the shelves' names there, and the round buttons below the titles.
    pub fn dock_below_press(&mut self, press: Press) {
        match press {
            Press::Down | Press::Right if self.dock_index == ORB => (self.dock_focused, self.zone) = (false, NAMES),
            Press::Left | Press::Right if self.dock_index != ORB => {
                step(&mut self.dock_index, press == Press::Right, ORB);
            }
            Press::Up if self.dock_index != ORB => self.dock_focused = false,
            Press::Up | Press::Down | Press::Left | Press::Right => {}
            Press::Ok | Press::Back => return self.dock_chosen(press),
        }
        self.show_focus();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::with;
    use crate::home::one_shelf::tests::shelf;

    /// With a remote's four arrows from the titles to the shelves' names, the person's orb and the navigation, and back.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "handheld/White".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            app.shelves = vec![shelf("a", 9), shelf("b", 2), shelf("c", 5)];
            app.dock_focused = false;
            (app.zone, app.row, app.col) = (0, 0, 0);
            let mut go = |presses: &[Press], end: (usize, usize, usize), dock: Option<usize>| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!((now, app.dock_focused.then_some(app.dock_index)), (end, dock), "after {presses:?}");
            };
            use Press::{Back, Down, Left, Right, Up};
            go(&[Left], (0, 0, 0), None);
            go(&[Right, Right, Right], (0, 0, 3), None);
            go(&[Up, Right], (NAMES, 1, 0), None);
            go(&[Down, Right, Right, Right], (0, 1, 1), None);
            go(&[Up, Left, Left, Down], (0, 0, 3), None);
            go(&[Down], (0, 0, 3), Some(0));
            go(&[Left, Right, Right], (0, 0, 3), Some(2));
            go(&[Up], (0, 0, 3), None);
            go(&[Up, Up], (NAMES, 0, 3), Some(ORB));
            go(&[Left, Down], (NAMES, 0, 3), None);
            go(&[Right, Right, Right, Back], (0, 0, 0), None);
        });
        drop(window);
    }
}
