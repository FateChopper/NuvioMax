//! The Home of large and small tiles, as on an Xbox: a wall of the last started titles with Live TV and the library among
//! them, then one row of small tiles per shelf. The wall is the first shelf. `ui/homes/mosaic.slint` and
//! `ui/desktop/homes/mosaic.slint` draw it. Material You's has a greeting, a wall of four tiles and posters in two shapes:
//! `ui/homes/greeting.slint` and `ui/desktop/homes/greeting.slint`. The three previews in `roster.rs` and the shortcuts in
//! `shortcuts.rs` are walls too, and so is the tape in `tapes.rs`.

use std::collections::HashSet;

use crate::app::{App, Place, model};
use crate::art::Shape;
use crate::home::{Item, ShelfData, spotlight};
use crate::input::Press;
use crate::{Layout, Leads, Screen, Slot};

pub const WALL: &str = "mosaic";

/// How many titles a wall has, and where its other two tiles, Live TV and the library, are among them, if it has them.
#[derive(Clone, Copy)]
pub struct Plan {
    titles: usize,
    pages: Option<(usize, usize)>,
}

pub const FULL: Plan = Plan { titles: 8, pages: Some((3, 6)) };
/// The wall below a greeting.
pub const GREETING: Plan = Plan { titles: 2, pages: Some((1, 2)) };
/// The previews beside a list.
pub const PREVIEWS: Plan = Plan { titles: 3, pages: None };

/// The titles that stand beside their names.
pub const SHORTCUTS: Plan = Plan { titles: 8, pages: None };
/// The tape on the counter.
pub const TAPE: Plan = Plan { titles: 1, pages: None };

const fn slot(x: i32, y: i32, w: i32, h: i32) -> Slot {
    Slot { x, y, w, h }
}

type Wall = [Slot; FULL.titles + 2];
const FOUR: Wall = [
    slot(0, 0, 3, 2),
    slot(3, 0, 1, 1),
    slot(3, 1, 1, 1),
    slot(0, 2, 1, 1),
    slot(1, 2, 2, 1),
    slot(3, 2, 1, 1),
    slot(0, 3, 1, 1),
    slot(1, 3, 1, 1),
    slot(2, 3, 1, 1),
    slot(3, 3, 1, 1),
];
const SIX: Wall = [
    slot(0, 0, 3, 2),
    slot(3, 0, 2, 1),
    slot(5, 0, 1, 1),
    slot(3, 1, 1, 1),
    slot(4, 1, 2, 1),
    slot(0, 2, 1, 1),
    slot(1, 2, 1, 1),
    slot(2, 2, 2, 1),
    slot(4, 2, 1, 1),
    slot(5, 2, 1, 1),
];
const EIGHT: Wall = [
    slot(0, 0, 3, 2),
    slot(3, 0, 2, 1),
    slot(5, 0, 2, 1),
    slot(7, 0, 1, 2),
    slot(3, 1, 2, 1),
    slot(5, 1, 2, 1),
    slot(0, 2, 2, 1),
    slot(2, 2, 2, 1),
    slot(4, 2, 2, 1),
    slot(6, 2, 2, 1),
];

/// Below a greeting: with the others beside the large tile, and with them below it in a narrow window.
const BESIDE: [Slot; 4] = [slot(0, 0, 2, 2), slot(2, 0, 1, 1), slot(3, 0, 1, 1), slot(2, 1, 2, 1)];
const BELOW: [Slot; 4] = [slot(0, 0, 4, 2), slot(0, 2, 1, 1), slot(1, 2, 1, 1), slot(2, 2, 2, 1)];

/// A large one and two beside it.
const THREE: [Slot; 3] = [slot(0, 0, 2, 2), slot(2, 0, 1, 1), slot(2, 1, 1, 1)];

/// All alike, in two lines, and in four in a narrow window.
const LINES: [[Slot; 8]; 2] = [
    [at(0, 4), at(1, 4), at(2, 4), at(3, 4), at(4, 4), at(5, 4), at(6, 4), at(7, 4)],
    [at(0, 2), at(1, 2), at(2, 2), at(3, 2), at(4, 2), at(5, 2), at(6, 2), at(7, 2)],
];

const fn at(place: i32, columns: i32) -> Slot {
    slot(place % columns, place / columns, 1, 1)
}

/// The places of the tiles in a window with room for this many columns.
fn slots(columns: usize) -> &'static [Slot] {
    match columns {
        ..=5 => &FOUR,
        6 | 7 => &SIX,
        _ => &EIGHT,
    }
}

/// The tile that a press goes to: the nearest that begins behind the edge that was left, and lies beside it.
fn beside(slots: &[Slot], from: usize, press: Press) -> Option<usize> {
    let left = slots.get(from)?;
    let overlap = |a: i32, a_size: i32, b: i32, b_size: i32| a < b + b_size && b < a + a_size;
    let gap = |to: &Slot| {
        let (behind, level) = match press {
            Press::Right => (to.x - left.x - left.w, overlap(to.y, to.h, left.y, left.h)),
            Press::Left => (left.x - to.x - to.w, overlap(to.y, to.h, left.y, left.h)),
            Press::Down => (to.y - left.y - left.h, overlap(to.x, to.w, left.x, left.w)),
            Press::Up => (left.y - to.y - to.h, overlap(to.x, to.w, left.x, left.w)),
            Press::Ok | Press::Back => return None,
        };
        (behind >= 0 && level).then_some(behind)
    };
    let near = slots.iter().enumerate().filter_map(|(at, to)| Some((gap(to)?, at)));
    near.min().map(|(_, at)| at)
}

fn back(press: Press) -> Press {
    match press {
        Press::Left => Press::Right,
        Press::Right => Press::Left,
        Press::Up => Press::Down,
        Press::Down => Press::Up,
        other => other,
    }
}

/// What lies on the wall. The titles that were there stay, started ones come first, and the shelves below fill the rest.
/// A title on the wall leaves the shelf that it came from.
pub fn wall(
    shelves: &mut Vec<ShelfData>,
    before: &[Item],
    plan: Plan,
    channels: usize,
    saved: usize,
) -> Option<ShelfData> {
    let id = |item: &Item| item.title().map(|title| title.id.clone());
    let started = shelves.iter_mut().find(|shelf| shelf.key == "continue");
    let mut items: Vec<Item> = match started {
        Some(shelf) => shelf.items.drain(..shelf.items.len().min(plan.titles)).collect(),
        None => Vec::new(),
    };
    let mut known: HashSet<String> = items.iter().filter_map(id).collect();
    let plain = |item: &&Item| matches!(item, Item::Title(_));
    let there = || shelves.iter().flat_map(|shelf| &shelf.items).filter(plain);
    let still =
        |item: &&Item| there().any(|now| now.title().map(|title| &title.id) == item.title().map(|title| &title.id));
    for item in before.iter().filter(plain).filter(still).chain(there()) {
        if items.len() == plan.titles {
            break;
        }
        if id(item).is_some_and(|id| known.insert(id)) {
            items.push(item.clone());
        }
    }
    if items.is_empty() {
        return None;
    }
    for item in items.iter().filter(|item| matches!(item, Item::Title(_))) {
        let holds = |other: &Item| matches!(other, Item::Title(_)) && id(other) == id(item);
        if let Some(shelf) = shelves.iter_mut().find(|shelf| shelf.items.iter().any(holds)) {
            shelf.items.retain(|other| !holds(other));
        }
    }
    // What is left of a list may be only the way to all of it.
    shelves.retain(|shelf| shelf.items.iter().any(|item| !matches!(item, Item::All(_))));
    if let Some((live, library)) = plan.pages {
        items.insert(live.min(items.len()), Item::Page(Leads::Live, channels));
        items.insert(library.min(items.len()), Item::Page(Leads::Library, saved));
    }
    Some(ShelfData {
        key: WALL.into(),
        name: "Continue".into(),
        kind: "watching".into(),
        items,
        col: 0,
        scroll: 0,
        shape: Shape::Cell,
        captioned: true,
        numbered: false,
    })
}

impl App {
    /// Home is open and begins with a wall of tiles.
    pub fn begins_with_wall(&self) -> bool {
        self.screen == Screen::Home
            && matches!(self.theme().layout(), Layout::Mosaic | Layout::Roster | Layout::Shortcuts | Layout::Tapes)
    }

    pub fn is_wall(&self, row: usize) -> bool {
        self.shelves.get(row).is_some_and(|shelf| shelf.key == WALL)
    }

    fn slots(&self) -> &'static [Slot] {
        match self.tile_columns {
            _ if matches!(self.theme().layout(), Layout::Roster | Layout::Tapes) => &THREE,
            columns if self.theme().layout() == Layout::Shortcuts => &LINES[usize::from(columns < 4)],
            columns if !self.theme().greets() => slots(columns),
            ..=3 => &BELOW,
            _ => &BESIDE,
        }
    }

    /// The shape of one card on Home.
    pub fn shape_on_home(&self, row: usize, col: usize) -> Shape {
        let greets = self.theme().greets();
        if !self.is_wall(row) {
            // Every other poster has round ends.
            let own = self.shelves.get(row).map_or(Shape::Poster, |shelf| shelf.shape);
            return if own == Shape::Soft && col % 2 == 1 { Shape::Arch } else { own };
        }
        if greets {
            return if col == 0 { Shape::Hall } else { Shape::Bay };
        }
        if self.theme().layout() == Layout::Roster {
            return if col == 0 { Shape::Preview } else { Shape::Stream };
        }
        if self.theme().layout() == Layout::Shortcuts {
            return Shape::Shortcut;
        }
        if self.theme().layout() == Layout::Tapes {
            return Shape::Tape;
        }
        match slots(self.tile_columns).get(col) {
            Some(Slot { w: 3, .. }) => Shape::Block,
            Some(Slot { w: 2, .. }) => Shape::Pair,
            _ => Shape::Cell,
        }
    }

    /// Says good morning to who is watching, in the app's language, where Home does that.
    pub fn greet(&self) {
        let greets = self.theme().greets();
        if !greets && self.theme().layout() != Layout::Shortcuts {
            return;
        }
        let language = crate::tongues::language(&self.store.data.settings.app_language);
        let hello = crate::tongues::say(crate::clock::greeting(), language);
        let name = if greets { self.profile_name() } else { String::new() };
        let comma = match language {
            "ja" => "、",
            "zh" | "zh-Hant" => "，",
            "ar" | "ur" => "، ",
            _ => ", ",
        };
        let greeting = if name.is_empty() { hello } else { format!("{hello}{comma}{name}") };
        self.ui(|ui| {
            if ui.get_greeting() != greeting.as_str() {
                ui.set_greeting(greeting.into());
            }
        });
    }

    /// Tells the window where the tiles are.
    pub fn show_tiles(&mut self) {
        let count = self.shelves.first().filter(|shelf| shelf.key == WALL).map_or(0, |shelf| shelf.items.len());
        let slots = model(self.slots()[..count].to_vec());
        self.ui(|ui| ui.set_tiles(slots));
        self.greet();
    }

    /// The window has room for another number of columns, so the tiles change their shapes.
    pub fn tiles_fit(&mut self, columns: usize) {
        if self.tile_columns == columns {
            return;
        }
        self.tile_columns = columns;
        self.tile_from = None;
        if self.is_strips() || self.is_feed() || self.is_roster() {
            return self.home_moved();
        }
        self.forget_places(|place| matches!(place, Place::Shelf(0, _)));
        self.show_tiles();
        if self.tv { self.load_visible() } else { self.see_again(0) }
    }

    /// Moves on the wall. False when the press is for the page.
    pub fn tiles_press(&mut self, press: Press) -> bool {
        if press == Press::Ok && self.zone == spotlight::PLAY {
            (self.zone, self.row, self.col) = (0, 0, 0);
            self.start_chosen();
            return true;
        }
        if !self.is_wall(self.row) {
            return false;
        }
        self.touched = true;
        if press == Press::Ok {
            // A click on it opens it, because the mouse has the button.
            let keys = self.tv || self.ui(|ui| ui.get_by_keys()).unwrap_or(false);
            if keys && self.col == 0 && !self.is_roster() && !self.is_shortcuts() {
                self.start_chosen()
            } else {
                self.open_card()
            }
            return true;
        }
        let count = self.shelves[self.row].items.len();
        let came = self.tile_from.filter(|(at, way, _)| (*at, *way) == (self.col, press)).map(|(_, _, from)| from);
        let next = came.or_else(|| beside(&self.slots()[..count.min(self.slots().len())], self.col, press));
        let Some(next) = next else {
            // At the sides there is only the navigation.
            let sideways = matches!(press, Press::Left | Press::Right);
            if sideways {
                self.press_from_dock(press);
            }
            return sideways;
        };
        self.tile_from = Some((next, back(press), self.col));
        self.col = next;
        self.home_moved();
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::with;
    use crate::home::one_shelf::tests::shelf;

    #[test]
    fn walls_have_no_gaps() {
        for (columns, rows) in [(4, 4), (6, 3), (8, 3)] {
            let mut places: Vec<_> = slots(columns)
                .iter()
                .flat_map(|slot| (slot.x..slot.x + slot.w).flat_map(|x| (slot.y..slot.y + slot.h).map(move |y| (x, y))))
                .collect();
            places.sort_unstable();
            let whole: Vec<_> = (0..columns as i32).flat_map(|x| (0..rows).map(move |y| (x, y))).collect();
            assert_eq!(places, whole, "{columns} columns");
        }
    }

    #[test]
    fn a_title_is_on_the_wall_or_in_its_shelf() {
        let ids = |items: &[Item]| items.iter().filter_map(|item| Some(item.title()?.id.clone())).collect::<Vec<_>>();
        let mut shelves = vec![shelf("a", 5), shelf("b", 9)];
        let first = wall(&mut shelves, &[], FULL, 124, 48).unwrap();
        assert_eq!(ids(&first.items), ["a0", "a1", "a2", "a3", "a4", "b0", "b1", "b2"]);
        assert!(matches!(first.items[3], Item::Page(Leads::Live, 124)));
        assert!(matches!(first.items[6], Item::Page(Leads::Library, 48)));
        assert_eq!(shelves.iter().map(|shelf| shelf.items.len()).collect::<Vec<_>>(), [6]);
        // A list that comes later moves nothing that is there.
        let mut shelves = vec![shelf("new", 9), shelf("a", 5), shelf("b", 9)];
        assert_eq!(ids(&wall(&mut shelves, &first.items, FULL, 0, 0).unwrap().items), ids(&first.items));
        assert!(wall(&mut Vec::new(), &first.items, FULL, 0, 0).is_none());
    }

    #[test]
    fn a_greeting_has_two_titles_below_it() {
        let mut shelves = vec![shelf("a", 5)];
        let wall = wall(&mut shelves, &[], GREETING, 3, 4).unwrap();
        assert_eq!(wall.items.len(), BESIDE.len());
        assert!(matches!(wall.items[1], Item::Page(Leads::Live, 3)));
        assert!(matches!(wall.items[2], Item::Page(Leads::Library, 4)));
        assert_eq!(shelves[0].items.len(), 3);
        // In a narrow window each arrow leads on as well.
        assert_eq!(beside(&BELOW, 0, Press::Down), Some(1));
        assert_eq!(beside(&BELOW, 2, Press::Right), Some(3));
        assert_eq!(beside(&BELOW, 3, Press::Up), Some(0));
    }

    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything_below_a_greeting() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "tonal/Dark".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            let mut shelves = vec![shelf("a", 12), shelf("b", 9)];
            shelves.iter_mut().for_each(|shelf| shelf.shape = Shape::Soft);
            let first = wall(&mut shelves, &[], GREETING, 3, 3).unwrap();
            shelves.insert(0, first);
            app.shelves = shelves;
            app.tile_columns = 4;
            app.dock_focused = false;
            (app.zone, app.row, app.col) = (0, 0, 0);
            let shapes = [(0, 0), (0, 3), (1, 0), (1, 1)].map(|(row, col)| app.shape_on_home(row, col));
            assert_eq!(shapes, [Shape::Hall, Shape::Bay, Shape::Soft, Shape::Arch]);
            let mut go = |presses: &[Press], end: (usize, usize, usize), dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!((now, app.dock_focused), (end, dock), "after {presses:?}");
            };
            use Press::{Down, Left, Right, Up};
            go(&[Right], (0, 0, 1), false);
            go(&[Right], (0, 0, 2), false);
            go(&[Down], (0, 0, 3), false);
            go(&[Up], (0, 0, 2), false);
            go(&[Down, Left], (0, 0, 0), false);
            go(&[Down, Right], (0, 1, 1), false);
            go(&[Down, Up, Up], (0, 0, 0), false);
            go(&[Left], (0, 0, 0), true);
        });
        drop(window);
    }

    /// With a remote's four arrows over the wall, to the shelves below and the menu, and back.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "mosaic/Dark".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            let mut shelves = vec![shelf("a", 12), shelf("b", 9)];
            let first = wall(&mut shelves, &[], FULL, 3, 3).unwrap();
            shelves.insert(0, first);
            app.shelves = shelves;
            app.dock_focused = false;
            (app.zone, app.row, app.col) = (0, 0, 0);
            let mut go = |presses: &[Press], end: (usize, usize, usize), dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!((now, app.dock_focused), (end, dock), "after {presses:?}");
            };
            use Press::{Back, Down, Left, Right, Up};
            go(&[Right], (0, 0, 1), false);
            go(&[Right], (0, 0, 2), false);
            go(&[Down, Left], (0, 0, 3), false);
            go(&[Left], (0, 0, 0), false);
            // The way back leads to where one came from, not to the first tile there.
            go(&[Right], (0, 0, 3), false);
            go(&[Down, Up], (0, 0, 3), false);
            go(&[Left, Down], (0, 0, 5), false);
            go(&[Right, Right], (0, 0, 7), false);
            go(&[Down, Right], (0, 1, 1), false);
            go(&[Down, Up, Up], (0, 0, 7), false);
            go(&[Up, Up], (0, 0, 0), true);
            go(&[Down], (0, 0, 0), false);
            go(&[Right, Down, Down, Down, Back], (0, 0, 0), false);
        });
        drop(window);
    }
}
