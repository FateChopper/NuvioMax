//! The large model of Search: it knows titles by their plots, people and scenes. Only on computers, once it was
//! downloaded. A TV doesn't have the memory for it, and phones have it in their own app.

mod model;
mod titles;

use std::collections::BTreeMap;
use std::path::Path;
use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;

use anyhow::Result;
use reqwest::Client;
use tokio::sync::{Semaphore, mpsc};
use tokio::task::{AbortHandle, JoinSet};

use crate::app::{App, post};
use crate::finding::{newest, this_year};
use crate::sources::{self, CatalogRequest};
use crate::titles::Title;
use titles::Lines;

const AT_ONCE: usize = 4;
const PATIENCE: Duration = Duration::from_secs(10);
/// It takes the whole processor for a few seconds, so it waits until typing has really stopped.
const PAUSE: Duration = Duration::from_millis(600);
const SHORTEST: usize = 3;

/// What the menu of the AI's button does.
#[derive(Clone, Copy, PartialEq)]
pub enum Deed {
    Load,
    Stop,
    Remove,
}

pub struct Asking {
    offered: bool,
    ready: bool,
    /// How much of the model is here, in percent, and what can end that.
    loading: Option<(u64, AbortHandle)>,
    /// The titles the model knew, by their place in its answer, and those it picked from the newest.
    known: BTreeMap<usize, Title>,
    new: Vec<Title>,
    looking: bool,
    turn: u64,
    /// Goes up with every search, so that one that still waits to be asked is dropped.
    search: u64,
}

/// The app closes, so nobody waits for the answer.
pub fn end() {
    model::stop();
}

impl Asking {
    pub fn new(tv: bool, folder: &Path) -> Self {
        Self {
            offered: !tv && model::supported(),
            ready: model::is_here(folder),
            loading: None,
            known: BTreeMap::new(),
            new: Vec::new(),
            looking: false,
            turn: 0,
            search: 0,
        }
    }

    /// What its button beside the filters says. None where it can't run.
    pub fn button(&self) -> Option<String> {
        if !self.offered {
            return None;
        }
        Some(match &self.loading {
            Some((percent, _)) => format!("Downloading the AI: {percent}%"),
            None if !self.ready => "Get the full AI".into(),
            None if self.looking => "The AI is looking\u{2026}".into(),
            None => "Full AI".into(),
        })
    }

    pub fn deeds(&self) -> Vec<(Deed, &'static str)> {
        if self.loading.is_some() {
            vec![(Deed::Stop, "Stop the download")]
        } else if self.ready {
            vec![(Deed::Remove, "Remove it and free 3.3 GB")]
        } else {
            vec![(Deed::Load, "Download 3.3 GB")]
        }
    }

    pub fn is_looking(&self) -> bool {
        self.looking
    }

    pub fn found(&self) -> Vec<Title> {
        titles::found(self.known.values().cloned().collect(), self.new.clone())
    }
}

impl App {
    pub fn stop_asking(&mut self) {
        model::stop();
        let state = &mut self.asking;
        (state.known, state.new, state.looking, state.turn) = (BTreeMap::new(), Vec::new(), false, 0);
        state.search += 1;
    }

    /// A film starts, which needs the processor and the memory. What was found stays.
    pub fn rest_from_asking(&mut self) {
        self.asking.search += 1;
        self.asking.looking = false;
        self.spawn(model::close());
    }

    pub fn ask_after_a_pause(&mut self) {
        let state = &mut self.asking;
        if !state.ready || self.query.trim().chars().count() < SHORTEST {
            return;
        }
        state.looking = true;
        let search = state.search;
        self.spawn(async move {
            tokio::time::sleep(PAUSE).await;
            post(move |app| {
                if app.asking.search == search {
                    app.ask(app.query.trim().to_owned());
                }
            });
        });
    }

    fn ask(&mut self, request: String) {
        let lists = sources::search_catalogs(&self.sources);
        let turn = model::turn();
        (self.asking.turn, self.asking.looking) = (turn, true);
        self.show_found(false);
        let (client, folder, pool) = (self.client.clone(), self.data_folder.clone(), self.pool());
        let limit = Arc::new(Semaphore::new(AT_ONCE));
        let foreign = !request.is_ascii() || self.ui(|ui| !ui.get_tongue().is_empty()).unwrap_or(false);
        self.spawn(async move {
            let request = if foreign { in_english(&folder, turn, request).await } else { request };
            let (tell, mut ideas) = mpsc::unbounded_channel();
            let mut lines = Lines::ideas();
            let question = titles::question(&request);
            let answer = tokio::spawn({
                let folder = folder.clone();
                async move {
                    model::ask(&folder, turn, titles::INSTRUCTIONS, question, move |piece| {
                        lines.add(piece, titles::idea, titles::idea_key, |idea| drop(tell.send(idea)))
                    })
                    .await
                }
            });
            // Each title is looked up as soon as the model has written it down.
            let mut look_ups = JoinSet::new();
            while let Some(idea) = ideas.recv().await {
                let (client, limit, place) = (client.clone(), limit.clone(), look_ups.len());
                let places = titles::places(&lists, idea.series);
                look_ups.spawn(async move {
                    let _turn = limit.acquire().await;
                    if let Some(title) = look_up(&client, &places, &idea).await {
                        post(move |app| app.asked(turn, |state| drop(state.known.insert(place, title))));
                    }
                });
            }
            if let Ok(answer) = answer.await {
                told(answer);
            }
            // It has never heard of the newest titles, so it chooses from a list of them.
            let new = newest(&pool.await, &request, this_year());
            if !new.is_empty() {
                let mut lines = Lines::picks();
                let question = titles::pick_question(&request, &new);
                let answer = model::ask(&folder, turn, titles::PICK_INSTRUCTIONS, question, move |piece| {
                    let key = |title: &Title| title.id.clone();
                    lines.add(
                        piece,
                        |line| titles::pick(line, &new),
                        key,
                        |title| {
                            post(move |app| app.asked(turn, |state| state.new.push(title)));
                        },
                    )
                });
                told(answer.await);
            }
            while look_ups.join_next().await.is_some() {}
            post(move |app| app.asked(turn, |state| state.looking = false));
        });
    }

    /// Something came back. It is dropped when there is another question by now.
    fn asked(&mut self, turn: u64, change: impl FnOnce(&mut Asking)) {
        if self.asking.turn == turn {
            change(&mut self.asking);
            self.show_found(false);
        }
    }

    pub fn do_with_ai(&mut self, deed: Deed) {
        match deed {
            Deed::Load => self.load_model(),
            Deed::Stop => {
                if let Some((_, load)) = self.asking.loading.take() {
                    load.abort();
                }
            }
            Deed::Remove => {
                // What it found so far stays.
                self.asking.search += 1;
                (self.asking.ready, self.asking.looking) = (false, false);
                let folder = self.data_folder.clone();
                self.spawn(async move { model::remove(&folder).await });
            }
        }
        self.show_found(false);
    }

    fn load_model(&mut self) {
        let (client, folder) = (self.client.clone(), self.data_folder.clone());
        let load = self.spawn(async move {
            let tell = |percent| {
                post(move |app| {
                    if let Some(loading) = &mut app.asking.loading {
                        loading.0 = percent;
                        app.show_found(false);
                    }
                });
            };
            let loaded = model::load(&client, &folder, tell).await;
            post(move |app| {
                app.asking.loading = None;
                match loaded {
                    Ok(()) => {
                        app.asking.ready = true;
                        app.toast("The full AI is ready");
                        if app.screen == crate::Screen::Search {
                            app.ask_after_a_pause();
                        }
                    }
                    Err(problem) => app.toast(&problem.to_string()),
                }
                app.show_found(false);
            });
        });
        self.asking.loading = Some((0, load.abort_handle()));
    }
}

/// Whether the model could answer. What went wrong is for the log only.
fn told(answer: Result<()>) -> bool {
    if let Err(problem) = &answer {
        eprintln!("AI search: {problem:#}");
    }
    answer.is_ok()
}

/// The request in English, or as it is when that doesn't work.
async fn in_english(folder: &Path, turn: u64, request: String) -> String {
    let answer = Arc::new(Mutex::new(String::new()));
    let text = answer.clone();
    let question = titles::question(&request);
    let asked = model::ask(folder, turn, titles::IN_ENGLISH, question, move |piece| {
        let mut text = text.lock().unwrap_or_else(PoisonError::into_inner);
        text.push_str(piece);
        // One line is enough.
        !text.trim_start().contains('\n')
    });
    let fine = told(asked.await);
    let text = answer.lock().unwrap_or_else(PoisonError::into_inner);
    match text.trim().lines().next() {
        Some(english) if fine => english.trim_start_matches("Request:").trim().to_owned(),
        _ => request,
    }
}

async fn look_up(client: &Client, places: &[CatalogRequest], idea: &titles::Idea) -> Option<Title> {
    for place in places {
        let found = tokio::time::timeout(PATIENCE, sources::catalog(client, place, Some(&idea.title))).await;
        if let Ok(Ok(found)) = found
            && let Some(title) = titles::best_match(idea, &found)
        {
            return Some(title);
        }
    }
    None
}
