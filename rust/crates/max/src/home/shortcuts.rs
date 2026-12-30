//! The Home that begins with shortcuts, as on Spotify: eight titles beside their names, then rows of square covers, and a bar
//! that goes on with the last title. The shortcuts are a wall as in `mosaic.rs`, and the bar is the last stop on the way down.
//! `ui/homes/shortcuts.slint` and `ui/desktop/homes/shortcuts.slint` draw it.

use crate::app::App;
use crate::home::Item;
use crate::home::spotlight::PLAY;
use crate::input::Press;
use crate::{Layout, Screen};

/// How many covers a TV shows beside each other.
pub const COVERS: usize = 6;

impl App {
    pub fn is_shortcuts(&self) -> bool {
        self.screen == Screen::Home && self.theme().layout() == Layout::Shortcuts
    }

    /// The focus is on the bar of the last title.
    pub fn is_on_bar(&self) -> bool {
        self.is_shortcuts() && self.zone == PLAY
    }

    /// Whether the first shortcut is a started title, which the bar goes on with.
    pub fn has_bar(&self) -> bool {
        let first = self.shelves.first().and_then(|shelf| shelf.items.first());
        self.is_wall(0) && matches!(first, Some(Item::Resume(progress)) if progress.share() > 0.0)
    }

    /// False when the press is for the page.
    pub fn shortcuts_press(&mut self, press: Press) -> bool {
        if self.zone == PLAY {
            match press {
                // The row and the card are still those that one came from.
                Press::Up => self.zone = 0,
                Press::Left => self.press_from_dock(press),
                Press::Ok => return self.tiles_press(press),
                Press::Right | Press::Down | Press::Back => {}
            }
            return true;
        }
        if self.tiles_press(press) {
            return true;
        }
        let leaves = press == Press::Down && self.row + 1 >= self.shelves.len() && self.has_bar();
        if leaves {
            (self.touched, self.zone) = (true, PLAY);
        }
        leaves
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::with;
    use crate::art::Shape;
    use crate::home::mosaic::{SHORTCUTS, wall};
    use crate::home::one_shelf::tests::shelf;
    use crate::store::Progress;

    /// With a remote's four arrows over the shortcuts, the rows, the bar and the menu, and back.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "mixtape/Dark".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            let mut started = shelf("continue", 1);
            let title = started.items[0].title().cloned().unwrap();
            started.items =
                vec![Item::Resume(Progress { title, position: 60.0, duration: 600.0, ..Progress::default() })];
            let mut shelves = vec![started, shelf("a", 12), shelf("b", 9)];
            let first = wall(&mut shelves, &[], SHORTCUTS, 0, 0).unwrap();
            shelves.insert(0, first);
            app.shelves = shelves;
            app.tile_columns = 4;
            app.dock_focused = false;
            (app.zone, app.row, app.col) = (0, 0, 0);
            assert_eq!((app.shape_on_home(0, 0), app.shape_on_home(0, 7)), (Shape::Shortcut, Shape::Shortcut));
            let mut go = |presses: &[Press], end: (usize, usize, usize), dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!((now, app.dock_focused), (end, dock), "after {presses:?}");
            };
            use Press::{Back, Down, Left, Right, Up};
            go(&[Right, Right, Down], (0, 0, 6), false);
            go(&[Right, Right], (0, 0, 7), false);
            go(&[Down, Right, Down], (0, 2, 0), false);
            go(&[Right, Down], (PLAY, 2, 1), false);
            go(&[Down, Right], (PLAY, 2, 1), false);
            go(&[Up], (0, 2, 1), false);
            go(&[Up], (0, 1, 1), false);
            go(&[Up], (0, 0, 7), false);
            go(&[Down, Down, Down, Left], (PLAY, 2, 1), true);
            go(&[Right], (PLAY, 2, 1), false);
            go(&[Back], (0, 0, 0), false);
            go(&[Left], (0, 0, 0), true);
            // A remote's menu and play keys on the bar are for its title, not for the card above it.
            let first = app.title_at(0, 0, 0).map(|title| title.id);
            assert_eq!(app.title_at(PLAY, 2, 1).map(|title| title.id), first);
            assert_ne!(app.title_at(0, 2, 1).map(|title| title.id), first);
        });
        drop(window);
    }
}
