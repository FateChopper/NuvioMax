//! The Home with one title to a page, as on TikTok: up and down go from page to page, and after a shelf's last title comes
//! the next shelf. Beside the page stand its buttons, then what comes next and the name of the next shelf.
//! `ui/homes/pager.slint` and `ui/desktop/homes/pager.slint` draw it.

use crate::app::{App, Place};
use crate::art::Shape;
use crate::home::spotlight::{MORE, NEXT, NEXT_NAME, PLAY, SAVE};
use crate::home::{Item, ShelfData};
use crate::input::{Press, step};
use crate::{Layout, Screen};
use slint::Model as _;

/// The button that opens the title's own page.
pub const DETAILS: usize = 46;
/// The buttons from the top.
const BUTTONS: [usize; 4] = [PLAY, SAVE, DETAILS, MORE];

/// The page after this one, or before it. After the last shelf comes the first again, but nothing comes before the start.
fn turned(shelves: &[ShelfData], (row, col): (usize, usize), forward: bool) -> Option<(usize, usize)> {
    let count = |row: usize| shelves.get(row).map_or(0, |shelf| shelf.items.len());
    match forward {
        true if col + 1 < count(row) => Some((row, col + 1)),
        true if shelves.is_empty() => None,
        true => Some(((row + 1) % shelves.len(), 0)),
        false if col > 0 => Some((row, col - 1)),
        false => row.checked_sub(1).map(|before| (before, count(before).saturating_sub(1))),
    }
}

impl App {
    pub fn is_pager(&self) -> bool {
        self.screen == Screen::Home && self.theme().layout() == Layout::Pager
    }

    /// The title whose picture stands beside the page. There is none when Home has a single one.
    pub fn next_page(&self) -> Option<&Item> {
        let at = (self.home_row, self.shelves.get(self.home_row)?.col);
        let (row, col) = turned(&self.shelves, at, true).filter(|next| *next != at)?;
        self.shelves.get(row)?.items.get(col)
    }

    pub fn turn_page(&mut self, forward: bool) {
        if let Some((row, col)) = turned(&self.shelves, (self.row, self.col), forward) {
            self.go_to_page(row, col);
        }
    }

    fn go_to_page(&mut self, row: usize, col: usize) {
        self.touched = true;
        (self.row, self.col) = (row, col);
        self.home_moved();
        self.show_focus();
    }

    /// Shows what comes after this page. Its picture is small, so it is there long before its own page is.
    pub fn show_next_page(&mut self) {
        let Some(item) = self.next_page().cloned() else { return self.next_cards.clear() };
        let card = item.card(false, Shape::Poster);
        if self.next_cards.row_data(0).is_some_and(|shown| shown.id == card.id && shown.title == card.title) {
            return;
        }
        self.forget_places(|place| matches!(place, Place::Next(_)));
        self.next_cards.set_vec(vec![card]);
        if let Some(url) = item.art(Shape::Poster) {
            self.picture((url, Shape::Poster), Place::Next(0), true);
        }
    }

    pub fn pager_press(&mut self, press: Press) {
        self.touched = true;
        match (self.zone, press) {
            (NEXT, Press::Ok) => {
                self.zone = 0;
                self.turn_page(true);
            }
            (NEXT_NAME, Press::Ok) => {
                self.zone = PLAY;
                self.go_to_page((self.row + 1) % self.shelves.len(), 0);
            }
            // With a single shelf there is no name of a next one.
            (NEXT, Press::Down) if self.shelves.len() > 1 => self.zone = NEXT_NAME,
            (NEXT_NAME, Press::Up) => self.zone = NEXT,
            (NEXT | NEXT_NAME, Press::Left) => self.zone = self.page_button,
            (NEXT | NEXT_NAME, _) => {}
            (zone, press) if BUTTONS.contains(&zone) => self.page_button_press(press),
            (_, Press::Up | Press::Down) => self.turn_page(press == Press::Down),
            (_, Press::Right) => self.zone = PLAY,
            (_, Press::Left) => self.press_from_dock(press),
            (_, Press::Ok) => self.open_card(),
            (_, Press::Back) => {}
        }
    }

    fn page_button_press(&mut self, press: Press) {
        self.page_button = self.zone;
        match press {
            Press::Up | Press::Down => {
                let shown = if self.title_at(0, self.row, self.col).is_some() { BUTTONS.len() } else { 1 };
                let mut at = BUTTONS.iter().position(|zone| *zone == self.zone).unwrap_or_default();
                if step(&mut at, press == Press::Down, shown) {
                    self.zone = BUTTONS[at];
                }
            }
            Press::Left => self.zone = 0,
            Press::Right if self.next_page().is_none() => {}
            Press::Right => self.zone = NEXT,
            Press::Ok if self.zone == DETAILS => self.open_card(),
            Press::Ok => self.title_button(press),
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
    fn pages_go_on_from_shelf_to_shelf() {
        let shelves = [shelf("a", 2), shelf("b", 1), shelf("c", 3)];
        let mut at = (0, 0);
        let mut seen = vec![at];
        for _ in 0..6 {
            at = turned(&shelves, at, true).unwrap();
            seen.push(at);
        }
        assert_eq!(seen, [(0, 0), (0, 1), (1, 0), (2, 0), (2, 1), (2, 2), (0, 0)]);
        assert_eq!(turned(&shelves, (2, 0), false), Some((1, 0)));
        assert_eq!(turned(&shelves, (1, 0), false), Some((0, 1)));
        assert_eq!(turned(&shelves, (0, 0), false), None);
        assert_eq!(turned(&[], (0, 0), true), None);
    }

    /// With a remote's four arrows over the pages, the buttons, what comes next and the menu, and back.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "swipe/Black".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            app.shelves = vec![shelf("a", 2), shelf("b", 3)];
            app.dock_focused = false;
            (app.zone, app.row, app.col) = (0, 0, 0);
            let mut go = |presses: &[Press], end: (usize, usize, usize), dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!((now, app.dock_focused), (end, dock), "after {presses:?}");
            };
            use Press::{Back, Down, Left, Ok, Right, Up};
            go(&[Up], (0, 0, 0), false);
            go(&[Down, Down], (0, 1, 0), false);
            go(&[Up], (0, 0, 1), false);
            go(&[Right, Down, Down], (DETAILS, 0, 1), false);
            go(&[Right], (NEXT, 0, 1), false);
            go(&[Left], (DETAILS, 0, 1), false);
            go(&[Right, Down], (NEXT_NAME, 0, 1), false);
            go(&[Ok], (PLAY, 1, 0), false);
            go(&[Up], (PLAY, 1, 0), false);
            go(&[Right, Ok], (0, 1, 1), false);
            go(&[Right, Down, Down, Down, Down], (MORE, 1, 1), false);
            go(&[Left, Left], (0, 1, 1), true);
            go(&[Right], (0, 1, 1), false);
            go(&[Back], (0, 0, 0), false);
            // With a single shelf nothing stands below what comes next.
            app.shelves.truncate(1);
            [Right, Right, Down].iter().for_each(|press| app.press(*press, false));
            assert_eq!(app.zone, NEXT);
        });
        drop(window);
    }

    /// It goes on into the next shelf, too.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn a_notch_of_the_wheel_turns_one_page() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.store.data.settings.theme = "swipe/Black".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            app.shelves = vec![shelf("a", 9), shelf("b", 9)];
            (app.zone, app.row, app.col) = (0, 0, 0);
            (0..3).for_each(|_| app.wheel(0.0, -60.0));
            assert_eq!((app.row, app.col), (0, 3));
            (0..7).for_each(|_| app.wheel(0.0, -60.0));
            assert_eq!((app.row, app.col), (1, 1));
            app.wheel(0.0, 60.0);
            assert_eq!((app.row, app.col), (1, 0));
        });
        drop(window);
    }
}
