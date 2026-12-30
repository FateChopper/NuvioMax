//! The Home that is a grid of wide pictures, as on YouTube: the shelves' names are chips above it, and the first one mixes
//! the others. It moves through the names as the Home in `row.rs` does. `ui/homes/feed.slint` and
//! `ui/desktop/homes/feed.slint` draw it.

use std::collections::HashSet;

use crate::app::App;
use crate::art::Shape;
use crate::home::one_shelf::NOTCH;
use crate::home::row::NAMES;
use crate::home::{Item, ShelfData};
use crate::input::{Press, follow, step};
use crate::{Layout, Screen};

/// The key of the shelf with something of all the others.
pub const ALL: &str = "all";
/// How many titles it has, and how many of them can be started ones.
const COUNT: usize = 60;
const STARTED: usize = 3;
/// So many lines of the grid are in sight on a TV.
const LINES: usize = 2;

/// Something of every shelf: first what was started, then what was there before, and then a title of each shelf in turn.
pub fn all(shelves: &[ShelfData], before: &[Item]) -> Option<ShelfData> {
    let id = |item: &Item| item.title().map(|title| title.id.clone());
    let started = shelves.iter().find(|shelf| shelf.key == "continue");
    let mut items: Vec<Item> =
        started.into_iter().flat_map(|shelf| shelf.items.iter().take(STARTED)).cloned().collect();
    let mut known: HashSet<String> = items.iter().filter_map(id).collect();
    let plain = |item: &&Item| matches!(item, Item::Title(_));
    let lists: Vec<Vec<&Item>> = shelves.iter().map(|shelf| shelf.items.iter().filter(plain).collect()).collect();
    let there: HashSet<String> = lists.iter().flatten().filter_map(|item| id(item)).collect();
    let stays = before.iter().filter(plain).filter(|item| id(item).is_some_and(|id| there.contains(&id)));
    let longest = lists.iter().map(Vec::len).max().unwrap_or(0);
    let in_turn = (0..longest).flat_map(|at| lists.iter().filter_map(move |list| list.get(at).copied()));
    for item in stays.chain(in_turn) {
        if items.len() >= COUNT {
            break;
        }
        if id(item).is_some_and(|id| known.insert(id)) {
            items.push(item.clone());
        }
    }
    (!items.is_empty()).then(|| ShelfData {
        key: ALL.into(),
        name: "All".into(),
        kind: String::new(),
        items,
        col: 0,
        scroll: 0,
        shape: Shape::Clip,
        captioned: true,
        numbered: false,
    })
}

/// Where a press goes in a grid with this many columns. None when it leaves the grid.
fn beside(at: usize, press: Press, columns: usize, count: usize) -> Option<usize> {
    match press {
        Press::Left => (!at.is_multiple_of(columns)).then(|| at - 1),
        Press::Right => (!(at + 1).is_multiple_of(columns) && at + 1 < count).then_some(at + 1),
        Press::Up => at.checked_sub(columns),
        // The last line may be shorter.
        Press::Down => (at / columns < (count - 1) / columns).then(|| (at + columns).min(count - 1)),
        Press::Ok | Press::Back => None,
    }
}

/// The first title in sight, so that the line of the one at `at` is among those in sight.
pub fn scrolled(scroll: usize, at: usize, columns: usize) -> usize {
    follow(scroll / columns, at / columns, LINES) * columns
}

impl App {
    pub fn is_feed(&self) -> bool {
        self.screen == Screen::Home && self.theme().layout() == Layout::Feed
    }

    pub fn feed_press(&mut self, press: Press) {
        self.touched = true;
        if self.zone == NAMES {
            match press {
                Press::Left | Press::Right => {
                    let mut row = self.row;
                    if step(&mut row, press == Press::Right, self.shelves.len()) {
                        self.turn_to_shelf(row);
                    } else {
                        self.press_from_dock(press);
                    }
                }
                Press::Down | Press::Ok => {
                    self.zone = 0;
                    self.turn_to_shelf(self.row);
                }
                Press::Up => self.press_from_dock(press),
                Press::Back => {}
            }
        } else if press == Press::Ok {
            self.open_card();
        } else if !self.feed_step(press) {
            match press {
                Press::Up => self.zone = NAMES,
                _ => self.press_from_dock(press),
            }
        }
    }

    /// Moves in the grid, and says whether there was a title that way.
    fn feed_step(&mut self, press: Press) -> bool {
        let count = self.shelves.get(self.row).map_or(0, |shelf| shelf.items.len());
        let Some(col) = (count > 0).then(|| beside(self.col, press, self.tile_columns, count)).flatten() else {
            return false;
        };
        self.col = col;
        self.home_moved();
        true
    }

    /// The wheel over a TV's page goes from line to line. A computer's page scrolls by itself.
    pub fn wheel_feed(&mut self, by: f32) {
        self.wheel.1 = self.swiped(self.wheel.1) + by;
        if self.wheel.1.abs() >= NOTCH {
            let press = if self.wheel.1 > 0.0 { Press::Down } else { Press::Up };
            self.wheel.1 = 0.0;
            self.touched = true;
            if self.zone == 0 && self.feed_step(press) {
                self.show_focus();
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::with;
    use crate::home::one_shelf::tests::shelf;

    #[test]
    fn all_has_something_of_every_shelf_once_and_stays() {
        let ids = |shelf: &ShelfData| -> Vec<String> {
            shelf.items.iter().filter_map(|item| item.title().map(|title| title.id.clone())).collect()
        };
        let shelves = [shelf("a", 3), shelf("b", 2)];
        let first = all(&shelves, &[]).expect("there are titles");
        let alone = ids(&first);
        assert_eq!(alone.len(), shelves.iter().flat_map(&ids).collect::<HashSet<_>>().len());
        assert_eq!(alone[0], ids(&shelves[0])[0]);
        // A shelf that comes later adds its titles below.
        let more = [shelf("c", 4), shelf("a", 3), shelf("b", 2)];
        let later = ids(&all(&more, &first.items).expect("there are titles"));
        assert_eq!(later[..alone.len()], alone[..]);
        assert!(all(&[], &[]).is_none());
    }

    #[test]
    fn a_press_stays_in_the_grid_or_leaves_it() {
        use Press::{Down, Left, Right, Up};
        let to = |at, press| beside(at, press, 3, 8);
        assert_eq!([to(0, Left), to(0, Up), to(2, Right), to(7, Right), to(6, Down)], [None; 5]);
        assert_eq!([to(1, Left), to(1, Right), to(4, Up), to(1, Down)], [Some(0), Some(2), Some(1), Some(4)]);
        assert_eq!(to(5, Down), Some(7), "the last line is shorter");
        assert_eq!([scrolled(0, 5, 3), scrolled(0, 6, 3), scrolled(6, 4, 3)], [0, 3, 3]);
    }

    /// With a remote's four arrows through the grid, the names above it and the menu at the side, and back.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "uploads/Dark".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            app.tile_columns = 3;
            app.shelves = vec![shelf("a", 8), shelf("b", 2)];
            app.dock_focused = false;
            (app.zone, app.row, app.col) = (0, 0, 0);
            let mut go = |presses: &[Press], end: (usize, usize, usize), dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!((now, app.dock_focused), (end, dock), "after {presses:?}");
            };
            use Press::{Back, Down, Left, Right, Up};
            go(&[Right, Right, Right], (0, 0, 2), false);
            go(&[Down, Down, Down], (0, 0, 7), false);
            go(&[Up, Up, Up], (NAMES, 0, 1), false);
            go(&[Right, Right], (NAMES, 1, 0), false);
            go(&[Down, Right, Right, Down], (0, 1, 1), false);
            go(&[Up, Left, Down], (0, 0, 1), false);
            go(&[Left, Left], (0, 0, 0), true);
            go(&[Right, Down], (0, 0, 3), false);
            go(&[Up, Up, Left], (NAMES, 0, 0), true);
            go(&[Right, Down, Right, Back], (0, 0, 0), false);
        });
        drop(window);
    }
}
