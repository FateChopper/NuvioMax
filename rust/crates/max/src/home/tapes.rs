//! The Home of a video shop, as at Blockbuster: the last tape lies on the counter with its words and buttons beside it, and
//! the other titles stand on shelves below. The tape is a wall of one title as in `mosaic.rs`.
//! `ui/homes/tapes.slint` and `ui/desktop/homes/tapes.slint` draw it.

use crate::app::App;
use crate::home::spotlight::{MORE, PLAY};
use crate::input::Press;
use crate::{Layout, Screen};

/// How many boxes stand beside each other on a TV's shelf.
pub const BOXES: usize = 9;

impl App {
    pub fn is_tapes(&self) -> bool {
        self.screen == Screen::Home && self.theme().layout() == Layout::Tapes
    }

    /// A tape lies on the counter, and its first button has the focus first.
    pub fn has_tape(&self) -> bool {
        self.is_tapes() && self.is_wall(0)
    }

    /// False when the press is for the shelves.
    pub fn tapes_press(&mut self, press: Press) -> bool {
        if !self.has_tape() || self.row > 1 || (self.row == 1 && press != Press::Up) {
            return false;
        }
        self.touched = true;
        if self.row == 1 {
            (self.zone, self.row, self.col) = (PLAY, 0, 0);
            self.home_moved();
            return true;
        }
        let on_buttons = (PLAY..=MORE).contains(&self.zone);
        match press {
            Press::Left if self.zone == PLAY => self.zone = 0,
            Press::Left | Press::Right | Press::Ok if on_buttons => self.title_button(press),
            Press::Right => self.zone = PLAY,
            Press::Ok => self.open_card(),
            Press::Left | Press::Up => self.press_from_dock(press),
            Press::Down => {
                self.zone = 0;
                return false;
            }
            Press::Back => {}
        }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::with;
    use crate::art::Shape;
    use crate::home::mosaic::{TAPE, wall};
    use crate::home::one_shelf::tests::shelf;
    use crate::home::spotlight::SAVE;
    use crate::store::Progress;
    use crate::titles::Title;

    /// Back from a film the box that opened it has the focus, and from the tape its button.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_way_back_leads_to_the_same_box() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "rewind/Shop".into();
            app.wear();
            for id in ["a", "b", "c"] {
                let title = Title { id: id.into(), name: id.into(), ..Title::default() };
                let video = id.into();
                app.store.data.record(Progress {
                    title,
                    video,
                    position: 200.0,
                    duration: 600.0,
                    ..Progress::default()
                });
            }
            app.open(Screen::Home);
            app.end_start();
            assert!(app.has_tape());
            app.touched = true;
            for (row, zone) in [(1, 0), (0, PLAY)] {
                (app.home_row, app.zone, app.row, app.col) = (row, zone, row, 0);
                app.open(Screen::Library);
                app.open(Screen::Home);
                assert_eq!((app.zone, app.row), (zone, row));
            }
        });
        drop(window);
    }

    /// With a remote's four arrows over the tape, its buttons, the shelves and the menu, and back.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "rewind/Shop".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            let mut shelves = vec![shelf("a", 12), shelf("b", 3)];
            let tape = wall(&mut shelves, &[], TAPE, 0, 0).unwrap();
            shelves.insert(0, tape);
            app.shelves = shelves;
            app.dock_focused = false;
            (app.zone, app.row, app.col) = (PLAY, 0, 0);
            assert_eq!((app.shape_on_home(0, 0), app.shelves[0].items.len()), (Shape::Tape, 1));
            let mut go = |presses: &[Press], end: (usize, usize, usize), dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!((now, app.dock_focused), (end, dock), "after {presses:?}");
            };
            use Press::{Back, Down, Left, Right, Up};
            go(&[Right], (SAVE, 0, 0), false);
            go(&[Right, Right], (MORE, 0, 0), false);
            go(&[Left, Left, Left], (0, 0, 0), false);
            go(&[Left], (0, 0, 0), false);
            go(&[Right, Down], (0, 1, 0), false);
            go(&[Right, Right, Down, Right], (0, 2, 1), false);
            go(&[Up], (0, 1, 2), false);
            go(&[Up], (PLAY, 0, 0), false);
            go(&[Up], (PLAY, 0, 0), true);
            go(&[Down], (PLAY, 0, 0), false);
            go(&[Down, Down], (0, 2, 1), false);
            go(&[Back], (PLAY, 0, 0), false);
            // A remote's page keys go from the buttons to the first shelf.
            app.next_shelf(true);
            assert_eq!((app.zone, app.row, app.col), (0, 1, 2));
        });
        drop(window);
    }
}
