//! The Home with the viewer's own titles in a list at the left, as on Twitch: what they started, their favourite channels
//! and what they saved. Beside it lie a large preview with two smaller ones, and a row of wide pictures per shelf. The
//! previews are a wall, which `mosaic.rs` moves through. `ui/homes/roster.slint` and `ui/desktop/homes/roster.slint` draw
//! it.

use std::collections::HashSet;

use slint::Model as _;

use crate::app::{App, Place};
use crate::art::Shape;
use crate::channels::KIND;
use crate::home::{Item, ShelfData, first_letter};
use crate::input::{Press, step};
use crate::pictures::Key;
use crate::playback::minutes;
use crate::titles::Title;
use crate::{Card, Layout, Screen};

/// The zone of the list.
pub const LIST: usize = 45;
/// How many it has at most, and how many of them are channels.
const COUNT: usize = 20;
const CHANNELS: usize = 6;

/// What stands in the list: started titles first, then the channels, then saved titles that nobody has begun.
fn listed(started: &[Item], channels: Vec<Title>, saved: &[Title], begun: &HashSet<&str>) -> Vec<Item> {
    let waiting = saved.iter().filter(|title| title.kind != KIND && !begun.contains(title.id.as_str())).cloned();
    let channels = channels.into_iter().take(CHANNELS);
    let room = COUNT - channels.len();
    started.iter().take(room).cloned().chain(channels.chain(waiting).map(Item::Title)).take(COUNT).collect()
}

/// A title of the list. A channel's logo is shown whole, everything else is cut to a circle.
fn card(item: &Item) -> Card {
    let mut card = item.card(false, Shape::Face);
    card.letter = first_letter(&card.title);
    if let Item::Resume(progress) = item
        && let Some(left) = card.caption.strip_prefix(&format!("{} · ", progress.code))
    {
        // In a narrow list the time that is left says more than the number of the episode.
        card.caption = left.into();
    }
    // As everywhere, a cut time says less than none.
    if let Item::Resume(progress) = item
        && progress.duration > 0.0
    {
        card.brief = minutes(progress.duration - progress.position).into();
    }
    if let Item::Title(title) = item {
        card.live = title.kind == KIND;
        card.caption = if card.live { "Live TV" } else { "Not started" }.into();
    }
    card
}

fn picture(item: &Item) -> Option<Key> {
    let title = item.title()?;
    if title.kind == KIND {
        return Some((title.poster.clone()?, Shape::Mark));
    }
    Some((title.backdrop.clone().or_else(|| title.poster.clone())?, Shape::Face))
}

impl App {
    pub fn is_roster(&self) -> bool {
        self.screen == Screen::Home && self.theme().layout() == Layout::Roster
    }

    /// The favourite channels, in the order of the playlists.
    fn favourite_channels(&self) -> Vec<Title> {
        let wanted: HashSet<&str> = self.store.data.favourite_channels.iter().map(String::as_str).collect();
        if wanted.is_empty() {
            return Vec::new();
        }
        let channels = self.live.rows.channels.borrow();
        let found = channels.iter().filter(|channel| wanted.contains(channel.id.as_str())).take(CHANNELS);
        let title = |channel: &crate::live::Channel| Title {
            id: channel.id.clone(),
            kind: KIND.into(),
            name: channel.name.clone(),
            poster: channel.logo.clone(),
            ..Title::default()
        };
        found.map(title).collect()
    }

    /// Fills the list, on the Home that has one.
    pub fn fill_roster(&mut self, shelves: &[ShelfData]) {
        let items = if self.theme().layout() == Layout::Roster {
            let data = &self.store.data;
            let started = shelves.iter().find(|shelf| shelf.key == "continue");
            // Whoever hides what they started still finds what they saved.
            let begun = data.progress.iter().filter(|_| started.is_some());
            let begun = begun.map(|progress| progress.title.id.as_str()).collect();
            let started = started.map(|shelf| shelf.items.as_slice()).unwrap_or_default();
            listed(started, self.favourite_channels(), &data.saved, &begun)
        } else {
            Vec::new()
        };
        let cards: Vec<Card> = items.iter().map(card).collect();
        self.roster = items;
        self.roster_at = self.roster_at.min(cards.len().saturating_sub(1));
        // Every catalog that arrives fills Home again, mostly with the same titles here.
        let words = |card: &Card| (card.id.clone(), card.title.clone(), card.caption.clone());
        if self.roster_cards.iter().map(|card| words(&card)).ne(cards.iter().map(words)) {
            self.forget_places(|place| matches!(place, Place::Roster(_)));
            self.roster_cards.set_vec(cards);
        }
        self.load_roster();
    }

    /// Its pictures are as small as a letter, so all of them are loaded at once.
    pub fn load_roster(&mut self) {
        let wanted: Vec<(Key, Place)> = (self.roster.iter().enumerate())
            .filter_map(|(at, item)| Some((picture(item)?, Place::Roster(at))))
            .collect();
        for (key, place) in wanted {
            self.want(key, place);
        }
    }

    /// Goes from the cards into the list, to where it was left. False when there is none.
    pub fn enter_roster(&mut self) -> bool {
        if !self.is_roster() || self.zone == LIST || self.roster.is_empty() {
            return false;
        }
        (self.zone, self.col) = (LIST, self.roster_at);
        true
    }

    /// Goes from the list to the card that was chosen last.
    pub fn leave_roster(&mut self) {
        if self.zone == LIST {
            (self.zone, self.row) = (0, self.home_row);
            self.col = self.shelves.get(self.row).map_or(0, |shelf| shelf.col);
        }
    }

    pub fn roster_press(&mut self, press: Press) {
        self.touched = true;
        match press {
            Press::Up | Press::Down => {
                if step(&mut self.col, press == Press::Down, self.roster.len()) {
                    self.roster_at = self.col;
                } else if press == Press::Up {
                    self.press_from_dock(press);
                }
            }
            Press::Right if !self.shelves.is_empty() => self.leave_roster(),
            Press::Ok => {
                self.roster_at = self.col;
                if let Some(item) = self.roster.get(self.col).cloned() {
                    self.open_item(item);
                }
            }
            _ => {}
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::app::with;
    use crate::home::mosaic;
    use crate::home::one_shelf::tests::shelf;

    fn titles(name: &str, count: usize) -> Vec<Title> {
        shelf(name, count).items.iter().filter_map(|item| item.title().cloned()).collect()
    }

    #[test]
    fn started_titles_come_first_and_channels_keep_their_room() {
        let ids = |items: &[Item]| -> Vec<String> {
            items.iter().filter_map(|item| item.title().map(|title| title.id.clone())).collect()
        };
        let mut channels = titles("c", 9);
        channels.iter_mut().for_each(|channel| channel.kind = KIND.into());
        let few = listed(&shelf("a", 2).items, channels.clone(), &titles("s", 3), &HashSet::from(["s1"]));
        assert_eq!(ids(&few), ["a0", "a1", "c0", "c1", "c2", "c3", "c4", "c5", "s0", "s2"]);
        assert_eq!((card(&few[2]).caption.as_str(), card(&few[8]).caption.as_str()), ("Live TV", "Not started"));
        let many = listed(&shelf("a", 30).items, channels, &titles("s", 3), &HashSet::new());
        assert_eq!((many.len(), ids(&many)[13].as_str(), ids(&many)[14].as_str()), (COUNT, "a13", "c0"));
    }

    /// With a remote's four arrows over the previews, the shelves, the list at the left and the tabs, and back.
    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn the_arrows_reach_everything() {
        let (window, _folder) = crate::app::open_for_test();
        with(|app| {
            app.tv = true;
            app.store.data.settings.theme = "channels/Dark".into();
            app.wear();
            app.open(Screen::Home);
            app.end_start();
            app.tile_columns = 3;
            let mut shelves = vec![shelf("a", 12), shelf("b", 9)];
            let first = mosaic::wall(&mut shelves, &[], mosaic::PREVIEWS, 3, 3).unwrap();
            assert_eq!(first.items.len(), 3);
            shelves.insert(0, first);
            app.shelves = shelves;
            app.roster = shelf("r", 3).items;
            app.dock_focused = false;
            (app.zone, app.row, app.col) = (0, 0, 0);
            let mut go = |presses: &[Press], end: (usize, usize, usize), dock: bool| {
                presses.iter().for_each(|press| app.press(*press, false));
                let now = (app.zone, app.row, app.col);
                assert_eq!((now, app.dock_focused), (end, dock), "after {presses:?}");
            };
            use Press::{Back, Down, Left, Right, Up};
            go(&[Right, Down], (0, 0, 2), false);
            go(&[Right], (0, 0, 2), false);
            go(&[Left], (0, 0, 0), false);
            go(&[Left, Down], (LIST, 0, 1), false);
            go(&[Right], (0, 0, 0), false);
            go(&[Down, Left], (LIST, 1, 1), false);
            go(&[Down, Down, Left], (LIST, 1, 2), false);
            go(&[Right, Right], (0, 1, 1), false);
            go(&[Left, Left, Up, Up, Up], (LIST, 1, 0), true);
            go(&[Down], (LIST, 1, 0), false);
            go(&[Back], (0, 0, 0), false);
            go(&[Up], (0, 0, 0), true);
            // Another number of columns leaves the shelf where it is while the focus is in the list.
            go(&[Down, Down, Left, Down, Down], (LIST, 1, 2), false);
            app.tiles_fit(2);
            assert_eq!((app.shelves[1].col, app.shelves[1].scroll), (0, 0));
        });
        drop(window);
    }
}
