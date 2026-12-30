//! Home as it was, with only what is new in it. Its rows come in one after the other while it is open, and making every
//! card again for each of them would hold up whatever moves.

use std::collections::HashMap;
use std::rc::Rc;
use std::time::{Duration, Instant};

use slint::{Model, Timer, TimerMode, VecModel};

use crate::app::{App, Place, with};
use crate::home::ShelfData;
use crate::pictures::Key;
use crate::renew::turn_into;
use crate::{Card, Screen, Shelf};

/// Rows that arrive within this time are shown together.
const TOGETHER: Duration = Duration::from_millis(120);
/// They wait for someone who moves about, but no longer than this.
const PATIENCE: Duration = Duration::from_millis(1500);

/// What Home remembers from one filling to the next.
#[derive(Default)]
pub struct Keeping {
    /// The rows that are in its model.
    keys: Vec<String>,
    /// Shows what came while it is open, and since when that waits.
    news: Timer,
    since: Option<Instant>,
}

/// The rows that Home had, and where their pictures were.
pub struct Before {
    keys: Vec<String>,
    cards: Vec<Rc<VecModel<Card>>>,
    pictures: HashMap<(usize, usize), Key>,
    /// The cards that said that they are in view, on a computer.
    seen: Vec<(usize, usize)>,
}

impl Before {
    /// The cards of this shelf that are there already, brought up to date, with the pictures that still belong to them.
    /// `picture` says which one the card in a column wants.
    fn update(
        &mut self,
        key: &str,
        new: Vec<Card>,
        picture: impl Fn(usize) -> Option<Key>,
    ) -> (Rc<VecModel<Card>>, Vec<(Key, usize)>) {
        let Some(row) = self.keys.iter().position(|old| old == key) else {
            return (Rc::new(VecModel::from(new)), Vec::new());
        };
        // Two rows can have the same name, and each needs cards of its own.
        self.keys[row].clear();
        let (cards, mut kept) = (self.cards[row].clone(), Vec::new());
        while cards.row_count() > new.len() {
            cards.remove(cards.row_count() - 1);
        }
        for (col, mut card) in new.into_iter().enumerate() {
            let Some(old) = cards.row_data(col) else {
                cards.push(card);
                continue;
            };
            if let Some(key) = self.pictures.get(&(row, col)).filter(|key| picture(col).as_ref() == Some(key)) {
                (card.has_art, card.art) = (old.has_art, old.art.clone());
                kept.push((key.clone(), col));
            }
            if card != old {
                cards.set_row_data(col, card);
            }
        }
        (cards, kept)
    }
}

impl App {
    /// Remembers the rows that `shelves` are, before others take their place.
    pub fn home_before(&mut self, shelves: &[ShelfData]) -> Before {
        let mut pictures = HashMap::new();
        for (key, places) in &self.places {
            for place in places {
                if let Place::Shelf(row, col) = place {
                    pictures.insert((*row, *col), key.clone());
                }
            }
        }
        let mut cards = std::mem::take(&mut self.shelf_cards);
        cards.truncate(shelves.len());
        let keys = shelves.iter().take(cards.len()).map(|shelf| shelf.key.clone()).collect();
        self.forget_places(|place| matches!(place, Place::Shelf(..)));
        let seen = self.in_view.extract_if(|place| place.0 == 0).map(|(_, row, col)| (row, col)).collect();
        Before { keys, cards, pictures, seen }
    }

    /// Puts the cards of the shelf in this row into its model, and keeps the pictures that are there.
    pub fn fill_shelf(&mut self, before: &mut Before, row: usize, cards: Vec<Card>) -> Rc<VecModel<Card>> {
        let key = &self.shelves[row].key;
        // Its cards aren't built again, so they won't say again that they are in view.
        if let Some(old) = before.keys.iter().position(|known| known == key) {
            self.in_view.extend(before.seen.iter().filter(|place| place.0 == old).map(|place| (0, row, place.1)));
        }
        let items = &self.shelves[row].items;
        let picture = |col: usize| {
            let shape = self.shape_on_home(row, col);
            items.get(col).and_then(|item| Some((item.art(shape)?, shape)))
        };
        let (cards, kept) = before.update(key, cards, picture);
        for (key, col) in kept {
            self.places.entry(key).or_default().push(Place::Shelf(row, col));
        }
        self.shelf_cards.push(cards.clone());
        cards
    }

    pub fn place_shelves(&mut self, rows: Vec<Shelf>) {
        let rows = self.shelves.iter().map(|shelf| shelf.key.clone()).zip(rows).collect();
        turn_into(&self.shelf_model, &mut self.keeping.keys, rows);
    }

    /// Something for Home arrived. What comes together is shown together, and not under someone who moves about.
    pub fn home_news(&mut self) {
        if self.screen != Screen::Home {
            return;
        }
        if self.shelves.is_empty() {
            return self.show_news();
        }
        self.keeping.since.get_or_insert_with(Instant::now);
        if !self.keeping.news.running() {
            self.keeping.news.start(TimerMode::Repeated, TOGETHER, || {
                with(|app| {
                    let waited = app.keeping.since.map_or(PATIENCE, |since| since.elapsed());
                    if !crate::effort::is_moving() || waited >= PATIENCE {
                        app.show_news();
                    }
                });
            });
        }
    }

    fn show_news(&mut self) {
        self.keeping.news.stop();
        self.keeping.since = None;
        if self.screen == Screen::Home {
            self.show_home();
            self.show_focus();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::art::Shape;

    fn card(name: &str) -> Card {
        Card { id: name.into(), title: name.into(), ..Card::default() }
    }

    #[test]
    fn a_card_keeps_its_picture_only_while_it_is_the_right_one() {
        let key = |name: &str| (name.to_owned(), Shape::Poster);
        let old = Rc::new(VecModel::from(vec![
            Card { has_art: true, ..card("a") },
            Card { has_art: true, ..card("b") },
            card("c"),
        ]));
        let pictures = [((0, 0), key("a")), ((0, 1), key("b")), ((0, 2), key("c"))].into();
        let mut before = Before { keys: vec!["films".into()], cards: vec![old.clone()], pictures, seen: Vec::new() };
        let new = ["a", "x", "c", "d"];
        let (cards, kept) = before.update("films", new.map(card).into(), |col| Some(key(new[col])));
        assert!(Rc::ptr_eq(&cards, &old));
        let there: Vec<_> = cards.iter().map(|card| (card.id.to_string(), card.has_art)).collect();
        assert_eq!(there, [("a".into(), true), ("x".into(), false), ("c".into(), false), ("d".into(), false)]);
        // One that is still on its way finds its card, too.
        assert_eq!(kept, [(key("a"), 0), (key("c"), 2)]);
        assert!(!Rc::ptr_eq(&before.update("series", vec![card("a")], |_| None).0, &old));
        // The same name again is another row.
        assert!(!Rc::ptr_eq(&before.update("films", vec![card("a")], |_| None).0, &old));
    }
}
