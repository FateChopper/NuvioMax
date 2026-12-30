//! The Home with the chosen title on a billboard above the shelves, as in Netflix and Disney+. It moves as the stage does,
//! with the buttons on the billboard. In Hulu's the billboard is the front card of a deck, which shows the titles that come
//! next behind it. Left and right turn the cards, and the first shelf is only seen as the deck.
//! `ui/homes/billboard.slint` and `ui/desktop/homes/billboard.slint` draw it.

use crate::app::App;
use crate::art::Shape;
use crate::collections;
use crate::home::spotlight::{MORE, PLAY};
use crate::home::{Item, ShelfData, stage};
use crate::input::Press;
use crate::{Layout, Screen};

/// The key of the shelf with ways into whole worlds of titles, right below the billboard.
pub const WORLDS: &str = "worlds";
/// A card behind the front one of a deck. Only a click goes there.
pub const TURN: usize = 44;
/// So many of them fit beside each other.
const COUNT: usize = 5;
/// So many titles of a list with an order have a number, and nothing else is in it.
const NUMBERED: usize = 10;

/// Whether this shelf is the one with worlds.
fn is_worlds(shelf: Option<&ShelfData>) -> bool {
    shelf.is_some_and(|shelf| shelf.key == WORLDS)
}

/// The shelf where Home begins: the first one with titles.
pub fn first(shelves: &[ShelfData]) -> usize {
    usize::from(is_worlds(shelves.first()) && shelves.len() > 1)
}

/// The shelf that stands at the top when `row` has the focus. The worlds stay in sight above the first titles, and the
/// first shelf of a `deck` never comes into sight itself.
pub fn top(shelves: &[ShelfData], row: usize, deck: bool) -> usize {
    if deck && shelves.len() > 1 {
        return row.max(1);
    }
    if row == 1 && is_worlds(shelves.first()) { 0 } else { row }
}

/// Gives the shelves their cards, and the first list with an order its numbers.
pub fn arrange(shelves: &mut [ShelfData], deck: bool) {
    if deck {
        return shelves.iter_mut().for_each(|shelf| shelf.shape = Shape::Cell);
    }
    for shelf in shelves.iter_mut().filter(|shelf| shelf.shape == Shape::Poster) {
        shelf.shape = Shape::Slim;
    }
    if let Some(shelf) = shelves.iter_mut().find(|shelf| shelf.shape == Shape::Slim && stage::has_an_order(shelf)) {
        shelf.numbered = true;
        shelf.items.retain(|item| item.title().is_some());
        shelf.items.truncate(NUMBERED);
    }
}

impl App {
    pub fn is_billboard(&self) -> bool {
        self.screen == Screen::Home && self.theme().layout() == Layout::Billboard
    }

    pub fn is_deck(&self) -> bool {
        self.is_billboard() && self.theme().has_deck()
    }

    /// A press while the focus is on the front card of the first shelf's deck. False when the press is for the shelves.
    pub fn deck_press(&mut self, press: Press) -> bool {
        if !self.is_deck() || self.home_row > 0 {
            return false;
        }
        match (self.zone, press) {
            (0, Press::Ok) => self.start_chosen(),
            (0, Press::Down) => self.zone = PLAY,
            (PLAY..=MORE, Press::Up) => self.zone = 0,
            _ => return false,
        }
        true
    }

    /// The first kinds of titles that the add-ons have, for the shelf below the billboard.
    pub fn worlds(&self) -> Option<ShelfData> {
        let tmdb = !self.store.data.settings.tmdb_key.is_empty();
        let kinds = collections::ALL.iter().find(|collection| collection.id == "genres")?;
        let folders = kinds.filled(&self.sources, tmdb, &crate::titles::today());
        let items: Vec<Item> = folders.into_iter().take(COUNT).map(Item::Tile).collect();
        (!items.is_empty()).then(|| ShelfData {
            key: WORLDS.into(),
            name: String::new(),
            kind: String::new(),
            items,
            col: 0,
            scroll: 0,
            shape: Shape::World,
            captioned: false,
            numbered: false,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::home::one_shelf::tests::shelf;

    #[test]
    fn numbers_go_to_the_first_list_with_an_order() {
        let posters = |name: &str, count| ShelfData { shape: Shape::Poster, ..shelf(name, count) };
        let mut shelves = [posters("continue", 4), posters("Popular films", 30), posters("Top series", 30)];
        arrange(&mut shelves, false);
        assert_eq!(shelves.each_ref().map(|shelf| shelf.numbered), [false, true, false]);
        assert_eq!(shelves.each_ref().map(|shelf| shelf.items.len()), [4, 10, 30]);
        assert!(shelves[1].step() > shelves[2].step(), "a number needs its room");
    }

    #[test]
    fn home_begins_below_the_worlds_with_both_in_sight() {
        let shelves = [shelf(WORLDS, 5), shelf("a", 3), shelf("b", 3)];
        assert_eq!((first(&shelves), first(&shelves[1..]), first(&shelves[..1])), (1, 0, 0));
        assert_eq!([0, 1, 2].map(|row| top(&shelves, row, false)), [0, 0, 2]);
        assert_eq!(top(&shelves[1..], 1, false), 1);
    }

    /// With a remote's four arrows over the buttons, the worlds, the shelves and the menu, which one theme has above and the
    /// other one at the side.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything_on_the_billboard() {
        use crate::app::with;
        use crate::input::Press::{Down, Left, Right, Up};
        let (window, _folder) = crate::app::open_for_test();
        let start = |theme: &str, shelves: Vec<ShelfData>, at: (usize, usize, usize)| {
            with(|app| {
                app.tv = true;
                app.store.data.settings.theme = theme.into();
                app.wear();
                app.open(Screen::Home);
                app.end_start();
                app.shelves = shelves;
                app.dock_focused = false;
                (app.zone, app.row, app.col) = at;
                app.home_moved();
            });
        };
        let go = |presses: &[Press], end: (usize, usize, usize), dock: bool| {
            with(|app| {
                presses.iter().for_each(|press| app.press(*press, false));
                assert_eq!(((app.zone, app.row, app.col), app.dock_focused), (end, dock), "after {presses:?}");
            });
        };
        start("binge-night/Black", vec![shelf("a", 12), shelf("b", 2)], (0, 0, 0));
        go(&[Right, Up], (PLAY, 0, 1), false);
        go(&[Right, Right, Right], (MORE, 0, 1), false);
        go(&[Down, Right], (0, 0, 2), false);
        go(&[Down, Up], (0, 0, 2), false);
        go(&[Up, Up], (PLAY, 0, 2), true);

        let worlds = ShelfData { shape: Shape::World, ..shelf(WORLDS, 5) };
        start("storybook/Midnight", vec![worlds, shelf("a", 12), shelf("b", 2)], (0, 1, 0));
        go(&[Up, Right], (0, 0, 1), false);
        go(&[Up], (PLAY, 0, 1), false);
        go(&[Down], (0, 0, 1), false);
        go(&[Down, Down], (0, 2, 0), false);
        go(&[Left], (0, 2, 0), true);
        go(&[Right], (0, 2, 0), false);

        start("greenroom/Night", vec![shelf("a", 12), shelf("b", 2)], (0, 0, 0));
        go(&[Right, Right, Left], (0, 0, 1), false);
        go(&[Down, Right, Right], (MORE, 0, 1), false);
        go(&[Up], (0, 0, 1), false);
        go(&[Down, Down, Right], (0, 1, 1), false);
        go(&[Up], (0, 0, 1), false);
        with(|app| app.click(TURN, 0, 3));
        go(&[Up], (0, 0, 3), true);
        drop(window);
    }
}
