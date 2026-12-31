//! Music, podcasts, audiobooks and radio.
//!
//! `catalogue`, `free`, `feed`, `cloud` and `addons` know what there is, `search` asks them all at once, `find` turns a
//! name into sound, `queue` and `play` play it, `lyrics` has the words, `offline` keeps it on this device, and `page` and `keys` are the screen.

pub mod addons;
pub mod catalogue;
mod cloud;
mod discover;
mod feed;
mod find;
mod free;
mod keys;
mod lyrics;
mod menu;
mod offline;
mod on_demand;
mod page;
pub mod play;
mod profiles;
mod queue;
mod search;
pub mod song;
mod sources;
mod speaker;
mod web_cache;

use std::cell::RefCell;
use std::collections::HashMap;
use std::path::Path;
use std::rc::Rc;
use std::sync::{Arc, Weak};
use std::time::Instant;

use slint::VecModel;
use tokio::task::{AbortHandle, JoinHandle};

use crate::app::{App, Place};
use crate::nuvio::Session;
use crate::{Card, Screen, SongRow};
use catalogue::List;
pub use keys::connect;
pub use menu::Choice;
pub use page::TABS;
use song::{Entry, Kept};

#[derive(PartialEq)]
enum Provider {
    Discover,
    AddOn(String),
}

#[derive(Default)]
pub struct Music {
    files: profiles::Files,
    jobs: Jobs,
    cache: web_cache::Cache,
    suggestions: Vec<String>,
    pub kept: Kept,
    pub offline: offline::Offline,
    pub queue: queue::Queue,
    pub sound: play::Playing,
    /// The id of the song that the screens show.
    shown: String,
    /// The words of a song, by its id. Empty while they are looked for, or when nobody has them.
    words: (String, lyrics::Lyrics),
    /// Untimed words only replace the queue when explicitly requested for this song.
    plain_words_for: Option<String>,
    /// The volume before the sound was taken away.
    loud: u32,
    tab: usize,
    /// The search was opened from the page of the sites.
    sites_first: bool,
    shelves: Vec<page::Row>,
    scroll: usize,
    /// Lists that were loaded, and those on their way.
    lists: HashMap<List, (Instant, Option<Vec<Entry>>)>,
    /// Ordered by the declarations in each installed music add-on.
    catalogs: HashMap<String, page::CatalogRows>,
    /// An explicit choice in Sources limits search to a single provider.
    provider: Option<Provider>,
    search_turn: u64,
    source_turn: u64,
    alternatives: Vec<song::Song>,
    /// An explicit source choice, followed by the other matching copies in quality order.
    selected: Option<Vec<song::Song>>,
    /// Who has a song of the catalogue, by its id, or that nobody does. What wasn't looked for yet is missing here.
    known: HashMap<String, Option<find::Found>>,
    /// What the accounts hold: music, then books.
    held: [Option<Vec<Entry>>; 2],
    /// Albums, artists and playlists that are open, the latest last.
    pages: Vec<page::Page>,
    page_turn: u64,
    /// Counts what the listener chose to hear, so that a song that is found late doesn't take its place.
    choice: u64,
    pub query: String,
    found: Option<Vec<page::Row>>,
    /// The search on its way.
    searching: Option<tokio::task::JoinHandle<()>>,
    /// What the open menu is about.
    subject: Option<Entry>,
    queue_scroll: usize,
    pub shelf_cards: Vec<Rc<VecModel<Card>>>,
    pub page_cards: Rc<VecModel<Card>>,
    pub rows: Rc<VecModel<SongRow>>,
    pub queue_rows: Rc<VecModel<SongRow>>,
}

impl Music {
    pub fn open(data: &Path, session: &Session) -> Self {
        Self::load(profiles::Files::for_session(data, session))
    }

    fn load(files: profiles::Files) -> Self {
        let kept = Kept::open(&files.folder);
        let offline = offline::Offline::open(&files.folder);
        files.publish(&kept.addons);
        let suggestions = files.suggestions(&kept.addons);
        Self { kept, offline, files, suggestions, loud: 100, ..Self::default() }
    }

    pub(crate) fn save_addons(&mut self) {
        self.kept.save();
        self.files.publish(&self.kept.addons);
        self.suggestions = self.files.suggestions(&self.kept.addons);
    }
}

/// A task can finish just before cancellation, leaving its answer on the UI event queue.
/// Each visit has its own token, even when the same profile is reopened.
#[derive(Default)]
struct Jobs {
    token: Arc<()>,
    tasks: RefCell<Vec<AbortHandle>>,
}

impl Drop for Jobs {
    fn drop(&mut self) {
        for task in self.tasks.get_mut() {
            task.abort();
        }
    }
}

pub(crate) struct Reply(Weak<()>);

impl Reply {
    pub(crate) fn post(&self, action: impl FnOnce(&mut App) + Send + 'static) {
        let token = self.0.clone();
        crate::app::post(move |app| {
            if token.upgrade().is_some() {
                action(app);
            }
        });
    }
}

impl App {
    pub(crate) fn spawn_music<F>(&self, make: impl FnOnce(Reply) -> F) -> JoinHandle<()>
    where
        F: Future<Output = ()> + Send + 'static,
    {
        let jobs = &self.music.jobs;
        let task = self.spawn(make(Reply(Arc::downgrade(&jobs.token))));
        let mut running = jobs.tasks.borrow_mut();
        running.retain(|handle| !handle.is_finished());
        running.push(task.abort_handle());
        task
    }

    pub(crate) fn switch_music_profile(&mut self) {
        let files = profiles::Files::for_session(&self.data_folder, self.account.music_session());
        if self.music.files == files {
            return;
        }
        let had_search = !self.music.query.is_empty();
        self.stop_music();
        self.reset_music();
        self.menu_pick(None);
        self.forget_places(|place| {
            matches!(
                place,
                Place::Cover
                    | Place::Tune(..)
                    | Place::TuneRow(_)
                    | Place::PageArt
                    | Place::PageAlbum(_)
                    | Place::Queued(_)
            )
        });
        // Drop the old workers before opening another profile's cache or restarting its downloads.
        self.music.cache.clear();
        discover::forget();
        self.music = Music::default();
        self.music = Music::load(files);
        self.ui_tunes(|tunes| {
            // Stopping playback hides the player but leaves the last song and artwork in the window.
            tunes.set_title("".into());
            tunes.set_by("".into());
            tunes.set_from("".into());
            tunes.set_cache_status("".into());
            tunes.set_line("".into());
            tunes.set_cover(Default::default());
            tunes.set_has_cover(false);
            tunes.set_queue(Default::default());
            tunes.set_listing(false);
            tunes.set_shelves(Default::default());
            tunes.set_rows(Default::default());
            tunes.set_page(false);
            tunes.set_page_title("".into());
            tunes.set_page_by("".into());
            tunes.set_page_art(Default::default());
            tunes.set_page_has_art(false);
            tunes.set_page_albums(Default::default());
            tunes.set_lyrics(Default::default());
            tunes.set_provider("".into());
            tunes.set_providers("".into());
            tunes.set_recent(false);
        });
        self.ui(|ui| {
            ui.set_addon_url("".into());
            ui.set_addon_note("".into());
            if had_search || self.screen == Screen::Music {
                ui.set_query("".into());
            }
        });
        self.run_offline();
        if self.screen == Screen::Music {
            self.show_music();
        } else if self.screen == Screen::Addons {
            self.show_addon_rows();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn leaving_a_profile_cancels_its_work_and_invalidates_queued_replies() {
        let jobs = Jobs::default();
        let reply = Reply(Arc::downgrade(&jobs.token));
        let task = tokio::spawn(std::future::pending::<()>());
        jobs.tasks.borrow_mut().push(task.abort_handle());
        drop(jobs);
        let _next_visit = Jobs::default();
        assert!(reply.0.upgrade().is_none());
        assert!(task.await.unwrap_err().is_cancelled());
    }
}
