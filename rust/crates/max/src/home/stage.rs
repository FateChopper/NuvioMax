//! The Home where the chosen title's picture fills the screen above one shelf after the other, as in Nuvio, Prime Video and
//! Apple TV. In the last of them its words stand in the middle, with buttons above the shelves.
//! `ui/homes/stage.slint` and `ui/desktop/homes/stage.slint` draw it.
//!
//! Liquid Glass moves the same way, but has its picture in a pane of glass, one shelf in another, and the navigation below.
//! `ui/homes/panes.slint` and `ui/desktop/homes/panes.slint` draw that.

use crate::app::App;
use crate::art::Shape;
#[cfg(test)]
use crate::home::spotlight::NEXT_NAME;
use crate::home::spotlight::{MORE, PLAY};
use crate::home::{ShelfData, billboard};
use crate::input::{ORB, Press, step};
use crate::{Layout, Screen};

/// The charts of the services and of everybody, which have an order.
const ORDERED: [&str; 6] = ["chart:netflix", "chart:prime", "chart:disney", "chart:hbo", "chart:apple", "chart:hulu"];

/// The room for cards in the pane on a TV, and the gap between them, as in `ui/homes/panes.slint`.
const IN_PANE: (f32, f32) = (1102.0, 185.0);
const PANE_GAP: f32 = 15.0;
/// The places of the navigation below the panes, from the left.
const CAPSULE: [usize; 9] = [0, 2, 3, 4, 5, 6, 7, 1, ORB];

/// Whether numbers on this shelf would say something.
pub fn has_an_order(shelf: &ShelfData) -> bool {
    let first = shelf.name.split(' ').next().unwrap_or_default();
    ORDERED.contains(&shelf.key.as_str()) || ["Popular", "Top", "Trending"].contains(&first)
}

impl App {
    pub fn is_stage(&self) -> bool {
        self.screen == Screen::Home && self.theme().is_told_above()
    }

    pub fn is_panes(&self) -> bool {
        self.screen == Screen::Home && self.theme().layout() == Layout::Panes
    }

    /// How many cards a TV shows in the pane. All are as high as the pane has room for.
    pub fn fit_in_pane(&self, shape: Shape) -> usize {
        let (width, height) = shape.size();
        ((IN_PANE.0 + PANE_GAP) / (width * IN_PANE.1 / height + PANE_GAP)).floor().max(1.0) as usize
    }

    /// The navigation below the panes. Search has a circle of its own after the others, and then comes the orb.
    pub fn capsule_press(&mut self, press: Press) {
        match press {
            Press::Up | Press::Down => self.dock_focused = false,
            Press::Left | Press::Right => {
                let mut at = CAPSULE.iter().position(|place| *place == self.dock_index).unwrap_or_default();
                step(&mut at, press == Press::Right, CAPSULE.len());
                self.dock_index = CAPSULE[at];
            }
            Press::Ok | Press::Back => return self.dock_chosen(press),
        }
        self.show_focus();
    }

    /// The buttons stand above the shelves and have the focus first.
    pub fn stage_has_buttons(&self) -> bool {
        self.is_stage() && (self.theme().is_centred() || (self.is_billboard() && !self.is_deck()))
    }

    pub fn stage_press(&mut self, press: Press) {
        self.touched = true;
        if self.deck_press(press) {
            return;
        }
        if (PLAY..=MORE).contains(&self.zone) {
            match press {
                Press::Ok | Press::Left | Press::Right => self.title_button(press),
                Press::Down => {
                    self.zone = 0;
                    // The worlds lie between the buttons and the first titles.
                    if self.home_row > 0 && billboard::top(&self.shelves, self.home_row, false) == 0 {
                        self.next_shelf(false);
                    } else if self.is_deck() {
                        self.next_shelf(true);
                    }
                }
                Press::Up if self.is_panes() => self.enter_dock(),
                Press::Up => self.press_from_dock(press),
                Press::Back => {}
            }
            return;
        }
        let count = self.shelves.get(self.row).map_or(0, |shelf| shelf.items.len());
        match press {
            Press::Up if self.home_row == 0 && self.stage_has_buttons() => self.zone = PLAY,
            Press::Up if self.home_row == 0 => self.press_from_dock(press),
            Press::Down if self.is_panes() && self.home_row + 1 >= self.shelves.len() => self.enter_dock(),
            Press::Up | Press::Down => self.next_shelf(press == Press::Down),
            Press::Left | Press::Right => {
                if step(&mut self.col, press == Press::Right, count) {
                    self.home_moved();
                } else if !self.is_panes() {
                    self.press_from_dock(press);
                }
            }
            Press::Ok => self.open_card(),
            Press::Back => {}
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::with;
    use crate::home::one_shelf::tests::shelf;

    #[test]
    fn only_lists_with_an_order_have_numbers() {
        let named = |name: &str| ShelfData { name: name.into(), ..shelf("x", 1) };
        assert!(has_an_order(&named("Popular films")) && has_an_order(&named("Top 10 today")));
        assert!(!has_an_order(&named("New films")) && !has_an_order(&named("Topics")));
        assert!(has_an_order(&shelf("chart:netflix", 1)) && !has_an_order(&shelf("chart:genre", 1)));
    }

    /// With a remote's four arrows over the buttons, the shelves and the menu, in the theme with the menu above and in the
    /// one with the menu at the side.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            use Press::{Down, Left, Right, Up};
            let mut start = |theme: &str| {
                app.store.data.settings.theme = theme.into();
                app.wear();
                app.open(Screen::Home);
                app.end_start();
                app.shelves = vec![shelf("a", 12), shelf("b", 2)];
                app.dock_focused = false;
                (app.zone, app.row, app.col) = (0, 0, 0);
                app.home_moved();
            };
            start("screening/Black");
            let go = |app: &mut App, presses: &[Press], end: (usize, usize, usize), dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!((now, app.dock_focused), (end, dock), "after {presses:?}");
            };
            go(app, &[Left], (0, 0, 0), false);
            go(app, &[Right, Up], (PLAY, 0, 1), false);
            go(app, &[Right, Right, Right], (MORE, 0, 1), false);
            go(app, &[Down, Right], (0, 0, 2), false);
            go(app, &[Down, Right], (0, 1, 1), false);
            go(app, &[Down, Up], (0, 0, 2), false);
            go(app, &[Up, Up], (PLAY, 0, 2), true);
            // Back leads to the card or the button that was left.
            for zone in [0, MORE] {
                (app.dock_focused, app.zone) = (false, zone);
                app.leave_a_step();
                app.open(Screen::Library);
                app.step_back();
                assert_eq!(app.zone, zone);
                app.shelves = vec![shelf("a", 12), shelf("b", 2)];
            }
        });
        with(|app| {
            use Press::{Down, Left, Right, Up};
            app.store.data.settings.theme = "nuvio".into();
            app.wear();
            app.open(Screen::Home);
            app.shelves = vec![shelf("a", 12), shelf("b", 2)];
            app.dock_focused = false;
            app.home_moved();
            let mut go = |presses: &[Press], end: (usize, usize, usize), dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                assert_eq!(((app.zone, app.row, app.col), app.dock_focused), (end, dock), "after {presses:?}");
            };
            go(&[Right, Right, Down, Up], (0, 0, 2), false);
            go(&[Left, Left, Left], (0, 0, 0), true);
            go(&[Right], (0, 0, 0), false);
        });
        with(|app| {
            use Press::{Down, Left, Right, Up};
            app.store.data.settings.theme = "liquid-glass/Aurora".into();
            app.wear();
            app.open(Screen::Home);
            app.shelves = vec![shelf("a", 12), shelf("b", 2)];
            (app.dock_focused, app.zone, app.row, app.col) = (false, PLAY, 0, 0);
            app.home_moved();
            app.zone = PLAY;
            let mut go = |presses: &[Press], zone: (usize, usize, usize), dock: Option<usize>| {
                presses.iter().for_each(|press| app.press(*press, false));
                let there = app.dock_focused.then_some(app.dock_index);
                assert_eq!(((app.zone, app.row, app.col), there), (zone, dock), "after {presses:?}");
            };
            go(&[Up], (PLAY, 0, 0), Some(0));
            go(&[Right, Right], (PLAY, 0, 0), Some(3));
            go(&[Right, Right, Right, Right, Right], (PLAY, 0, 0), Some(1));
            go(&[Right, Right], (PLAY, 0, 0), Some(ORB));
            go(&[Up, Down, Left, Right], (0, 0, 1), None);
            go(&[Down, Down], (0, 1, 0), Some(0));
            go(&[Up], (0, 1, 0), None);
            go(&[Up, Up], (PLAY, 0, 1), None);
            // A click on the name of the next shelf.
            app.click(NEXT_NAME, 0, 0);
            assert_eq!((app.zone, app.row), (0, 1));
        });
        drop(window);
    }
}
