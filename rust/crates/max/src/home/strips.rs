//! The Home of tall strips, as on Max: one shelf of them, of which the chosen one is open with its buttons, and the start of
//! the next shelf below. It moves as the Home in `spotlight.rs` does. `ui/homes/strips.slint` draws the strips.

use std::ops::RangeInclusive;
use std::time::Duration;

use crate::Layout;
use crate::app::{App, Place, post};
use crate::art::Shape;
use crate::home::Item;
use crate::{Card, Screen};
use slint::Model as _;

/// Wide pictures are only read once the choice has rested this long.
const REST: Duration = Duration::from_millis(170);

impl App {
    pub fn is_strips(&self) -> bool {
        self.screen == Screen::Home && self.theme().layout() == Layout::Strips
    }

    /// Whether this strip only shows in the margin, where it can't open.
    pub fn is_strip_outside(&self, zone: usize, row: usize, col: usize) -> bool {
        let shelf = self.shelves.get(row).filter(|_| zone == 0 && self.is_strips());
        shelf.is_some_and(|shelf| !(shelf.scroll..shelf.scroll + self.tile_columns).contains(&col))
    }

    /// What the large pictures are there: wide ones, or upright ones that fill a page of their own.
    fn opened_shape(&self) -> Shape {
        if self.is_pager() { Shape::Page } else { Shape::Opened }
    }

    /// The cards whose wide pictures are there while this one is open. A deck shows two after it.
    fn near_opened(&self, at: usize) -> RangeInclusive<usize> {
        at.saturating_sub(1)..=at + if self.is_deck() { 2 } else { 1 }
    }

    /// Gives back the wide pictures that are no longer near the open strip, and loads those that are now.
    pub fn show_opened(&mut self) {
        let Some(shelf) = self.shelves.get(self.home_row) else { return };
        let (at, ids) =
            (shelf.col, shelf.items.iter().map(|item| item.card(false, Shape::Opened).id).collect::<Vec<_>>());
        if self.opened_of != ids {
            // With what is known of their stories, so that the name stands in its final place as soon as a strip opens.
            let story = |item: &Item| item.title().map(|title| title.overview.as_str().into()).unwrap_or_default();
            let cards: Vec<_> =
                shelf.items.iter().map(|item| Card { caption: story(item), ..Card::default() }).collect();
            self.forget_places(|place| matches!(place, Place::Opened(_)));
            self.opened.set_vec(cards);
            self.opened_of = ids;
        }
        let near = self.near_opened(at);
        let near = |col: usize| near.contains(&col);
        self.forget_places(|place| matches!(place, Place::Opened(col) if !near(*col)));
        let far: Vec<usize> = (0..self.opened_of.len()).filter(|col| !near(*col)).collect();
        for col in far {
            if let Some(card) = self.opened.row_data(col).filter(|card| card.has_art) {
                self.opened.set_row_data(col, Card { caption: card.caption, ..Card::default() });
            }
        }
        self.drop_opened();
        let place = (self.home_row, at);
        self.spawn(async move {
            tokio::time::sleep(REST).await;
            post(move |app| {
                if (app.is_strips() || app.is_panes() || app.is_deck() || app.is_pager())
                    && app.shelves.get(app.home_row).map(|shelf| (app.home_row, shelf.col)) == Some(place)
                {
                    app.load_opened();
                }
            });
        });
    }

    fn load_opened(&mut self) {
        let Some(at) = self.shelves.get(self.home_row).map(|shelf| shelf.col) else { return };
        let shape = self.opened_shape();
        // The open one first, then what comes after it.
        let near = self.near_opened(at);
        for col in (at..=*near.end()).chain(*near.start()..at) {
            let art = self.shelves[self.home_row].items.get(col).and_then(|item| item.art(shape));
            let Some(key) = art.map(|url| (url, shape)) else { continue };
            self.want(key, Place::Opened(col));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::with;
    use crate::home::one_shelf::tests::shelf;
    use crate::home::spotlight::{MORE, PLAY};
    use crate::input::Press;

    /// However many titles were open, only the wide pictures near the open one are kept, and late ones are not.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn wide_pictures_are_given_back() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.store.data.settings.theme = "marquee/Violet".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            app.tile_columns = 8;
            app.shelves = vec![shelf("a", 30)];
            for (at, item) in app.shelves[0].items.iter_mut().enumerate() {
                if let crate::home::Item::Title(title) = item {
                    title.backdrop = Some(format!("https://a.test/{at}.jpg"));
                }
            }
            let key = |at: usize| (format!("https://a.test/{at}.jpg"), Shape::Opened);
            let there = |app: &mut App| (0..30).filter(|at| app.pictures.get(&key(*at)).is_some()).collect::<Vec<_>>();
            app.turn_to_shelf(0);
            for at in 0..20 {
                app.shelves[0].col = at;
                app.show_opened();
                app.load_opened();
                for near in at.saturating_sub(1)..at + 2 {
                    app.show_picture(key(near), Some(crate::art::Picture::new(4, 4)));
                }
                assert!(there(app).len() <= 3);
            }
            assert_eq!(there(app), [18, 19, 20]);
            // This one was left before it came.
            app.show_picture(key(5), Some(crate::art::Picture::new(4, 4)));
            assert_eq!(there(app), [18, 19, 20]);
            // Resting on a strip in the margin opens nothing, and a click brings it into sight.
            app.shelves[0].scroll = 10;
            app.turn_to_shelf(0);
            app.tv = false;
            app.hover(0, 0, 9);
            assert_eq!(app.col, 19);
            app.click(0, 0, 9);
            assert_eq!((app.col, app.shelves[0].scroll, app.screen), (9, 9, Screen::Home));
        });
        drop(window);
    }

    /// With a remote's four arrows from the strips to the buttons, the next shelf and the menu, and back.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "marquee/Violet".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            app.shelves = vec![shelf("a", 12), shelf("b", 2)];
            app.tile_columns = 8;
            app.dock_focused = false;
            (app.zone, app.row, app.col) = (0, 0, 0);
            let mut go = |presses: &[Press], end: (usize, usize, usize), scroll: usize, dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!(
                    (now, app.shelves[app.row].scroll, app.dock_focused),
                    (end, scroll, dock),
                    "after {presses:?}"
                );
            };
            use Press::{Down, Left, Right, Up};
            go(&[Left], (0, 0, 0), 0, false);
            go(&[Right; 7], (0, 0, 7), 0, false);
            go(&[Right], (0, 0, 8), 1, false);
            go(&[Down], (PLAY, 0, 8), 1, false);
            go(&[Right, Right, Right], (MORE, 0, 8), 1, false);
            go(&[Up, Left], (0, 0, 7), 1, false);
            go(&[Down, Down], (0, 1, 0), 0, false);
            go(&[Up], (0, 0, 7), 1, false);
            go(&[Up], (0, 0, 7), 1, true);
        });
        drop(window);
    }
}
