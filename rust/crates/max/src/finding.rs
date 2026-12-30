//! Search: one grid of everything that was found, whatever kind it is and wherever it is from, with filters over it.
//! Every search also asks the AI: the small model in `meaning.rs` on every device, and on computers the large one in
//! `asking.rs` once it was downloaded. Before anything is typed, the grid holds the viewer's catalogs, mixed.

pub mod mix;

use std::collections::HashMap;
use std::sync::Arc;
use std::time::{Duration, Instant};

use anyhow::Result;
use tokio::sync::Semaphore;

use crate::app::{App, post, texts};
use crate::art::Shape;
use crate::collections::{self, Folder};
use crate::desktop::Pick;
use crate::home::Item;
use crate::meaning::{self, Point};
use crate::renew::renew;
use crate::sources::{self, CatalogRequest, Source};
use crate::titles::{Title, today};
use crate::{Chip, Screen};
use mix::{Filters, Order, in_turn, without_copies, year};

/// What the screens call the filters.
pub const FILTERS: usize = 5;
/// The kind of the collections among the results.
const COLLECTION: &str = "collection";
const PAUSE: Duration = Duration::from_millis(350);
const PATIENCE: Duration = Duration::from_secs(10);
const AT_ONCE: usize = 6;
/// The best few titles stand before the collections, so that both are in view.
const BEFORE_TILES: usize = 3;
const MOST_TILES: usize = 6;
const MOST_CHANNELS: usize = 12;
const MOST_PAGES: usize = 24;
/// Below this, titles have little to do with what was asked.
const LEAST_ALIKE: f32 = 0.28;
/// As many as are compared word by word.
const MOST_READ: usize = 150;
const MOST_ALIKE: usize = 24;
const SMALL_WORDS: [&str; 12] = ["", "a", "an", "the", "of", "from", "in", "some", "good", "best", "popular", "great"];
/// What the large model reads along with a question.
#[cfg(not(target_os = "android"))]
const MOST_NEW: usize = 24;
const MOST_GENRE_LOOKUPS: usize = 60;
/// How long to wait before add-ons that sent nothing are asked again.
const BEFORE_ANOTHER: Duration = Duration::from_secs(60);
const NO_ADD_ONS: &str =
    "No add-ons yet. Add-ons bring the catalogs, details and streams, and you choose which ones to use.";

/// The popular and the newest titles of the viewer's add-ons, each with the point that stands for what it is about.
pub type Pool = Arc<Vec<(Title, Option<Point>)>>;

/// What a line of the menu under a filter does.
#[derive(Clone)]
pub enum Choice {
    Kind(Option<String>),
    Genre(Option<String>),
    Years(Option<(i32, i32)>),
    Order(Order),
    #[cfg(not(target_os = "android"))]
    Ai(crate::asking::Deed),
}

/// The last pool that was read, for which add-ons and when. Whoever needs it meanwhile waits for the same one.
type Reading = Arc<tokio::sync::Mutex<Option<(Vec<String>, Pool, Instant)>>>;

/// A catalog of the mixed grid, and how far it was read.
#[derive(Clone)]
struct Stop {
    request: CatalogRequest,
    skip: u32,
    paged: bool,
}

#[derive(Default)]
pub struct Finding {
    /// What the results are for, and the add-ons they came from.
    query: String,
    from: Vec<String>,
    lists: Vec<Vec<Title>>,
    tiles: Vec<&'static Folder>,
    alike: Vec<Title>,
    busy: bool,
    pub filters: Filters,
    choices: Vec<Choice>,
    /// The genres of titles that came without, by id.
    genres: HashMap<String, Vec<String>>,
    pool: Option<(Vec<String>, Pool)>,
    reading: Reading,
    // Before anything is typed.
    feed: Vec<Title>,
    stops: Vec<Stop>,
    feed_for: Option<(Vec<String>, Filters)>,
    feed_busy: bool,
    feed_turn: u64,
}

fn addresses(sources: &[Source]) -> Vec<String> {
    sources.iter().map(|source| source.manifest.transport_url.clone()).collect()
}

/// What nobody searched for by name isn't from add-ons for adults.
fn decent(sources: &[Source]) -> impl Iterator<Item = &Source> {
    sources.iter().filter(|source| !source.manifest.behavior_hints.adult)
}

fn holds_titles(kind: &str) -> bool {
    matches!(kind, "movie" | "series" | "anime")
}

fn kind_name(kind: &str) -> String {
    match kind {
        "movie" => "Films".into(),
        "series" => "Series".into(),
        "anime" => "Anime".into(),
        crate::channels::KIND | "tv" | "channel" => "Channels".into(),
        COLLECTION => "Collections".into(),
        other => other.chars().take(1).flat_map(char::to_uppercase).chain(other.chars().skip(1)).collect(),
    }
}

fn years_name((from, to): (i32, i32)) -> String {
    if from == to { from.to_string() } else { format!("{from}s") }
}

fn order_name(order: Order) -> &'static str {
    match order {
        Order::Best => "Best match",
        Order::Newest => "Newest",
        Order::Rating => "Top rated",
    }
}

/// The catalogs to read for the mixed grid, one of each kind in turn.
fn stops(sources: &[Source], filters: &Filters) -> Vec<Stop> {
    let wanted = filters.genre.as_deref().map(mix::plain_genre);
    let mut kinds: Vec<(&str, Vec<Stop>)> = Vec::new();
    for (source, catalog) in
        decent(sources).flat_map(|source| source.manifest.catalogs.iter().map(move |c| (source, c)))
    {
        if !catalog.shows_on_home() || filters.kind.as_ref().is_some_and(|kind| *kind != catalog.r#type) {
            continue;
        }
        let genre = match &wanted {
            None => catalog.required_genre_default(),
            Some(wanted) => {
                let own = options(catalog).into_iter().find(|genre| mix::plain_genre(genre) == *wanted);
                if own.is_none() {
                    continue;
                }
                own
            }
        };
        let request = CatalogRequest {
            addon: source.manifest.transport_url.clone(),
            kind: catalog.r#type.clone(),
            id: catalog.id.clone(),
            name: catalog.name.clone(),
            genre: genre.map(str::to_owned),
        };
        let stop = Stop { request, skip: 0, paged: catalog.supports_pagination() };
        match kinds.iter_mut().find(|(kind, _)| *kind == catalog.r#type) {
            Some((_, stops)) => stops.push(stop),
            None => kinds.push((&catalog.r#type, vec![stop])),
        }
    }
    in_turn(&kinds.into_iter().map(|(_, stops)| stops).collect::<Vec<_>>())
}

fn options(catalog: &nuvio_core::addons::AddonCatalog) -> Vec<&str> {
    let genres = catalog.extra.iter().filter(|extra| extra.name == "genre");
    genres.flat_map(|extra| &extra.options).map(String::as_str).collect()
}

/// The lists that tell most about what there is: the newest, the most popular, and by genre.
fn pool_pages(sources: &[Source], this_year: i32) -> Vec<CatalogRequest> {
    let mut pages: Vec<(usize, CatalogRequest)> = Vec::new();
    for source in decent(sources) {
        for catalog in source.manifest.catalogs.iter().filter(|catalog| holds_titles(&catalog.r#type)) {
            let mut add = |rank: usize, genre: Option<&str>| {
                if catalog.can_be_requested_with(genre) {
                    let page = CatalogRequest {
                        addon: source.manifest.transport_url.clone(),
                        kind: catalog.r#type.clone(),
                        id: catalog.id.clone(),
                        name: catalog.name.clone(),
                        genre: genre.map(str::to_owned),
                    };
                    pages.push((rank, page));
                }
            };
            let genres = options(catalog);
            // Some lists, such as Cinemeta's "New", are filtered by year instead of by genre.
            let years = [this_year, this_year - 1].map(|year| year.to_string());
            let years: Vec<&str> = years.iter().map(String::as_str).filter(|year| genres.contains(year)).collect();
            if !years.is_empty() {
                years.into_iter().for_each(|year| add(0, Some(year)));
                continue;
            }
            add(1, None);
            for (at, genre) in genres.into_iter().filter(|genre| year(genre).is_none()).enumerate() {
                add(2 + at, Some(genre));
            }
        }
    }
    pages.sort_by_key(|(rank, _)| *rank);
    pages.into_iter().map(|(_, page)| page).take(MOST_PAGES).collect()
}

/// All at the same time, but only a few at once. Those that fail are empty.
async fn each<T, F>(tasks: impl IntoIterator<Item = F>) -> Vec<T>
where
    T: Default + Send + 'static,
    F: Future<Output = Result<T>> + Send + 'static,
{
    let limit = Arc::new(Semaphore::new(AT_ONCE));
    let tasks: Vec<_> = tasks
        .into_iter()
        .map(|task| {
            let limit = limit.clone();
            tokio::spawn(async move {
                let _turn = limit.acquire().await;
                tokio::time::timeout(PATIENCE, task).await.ok().and_then(Result::ok).unwrap_or_default()
            })
        })
        .collect();
    let mut done = Vec::new();
    for task in tasks {
        done.push(task.await.unwrap_or_default());
    }
    done
}

/// What a request says about the kind and the years of the titles, and what is left of it then.
#[derive(Debug, PartialEq)]
struct Wish {
    series: Option<bool>,
    years: Option<(i32, i32)>,
    about: String,
}

fn wish(request: &str, this_year: i32) -> Wish {
    let request = request.to_lowercase();
    let words: Vec<&str> = request.split_whitespace().collect();
    let kind = |word: &str| match word {
        "movie" | "movies" | "film" | "films" => Some(false),
        "series" | "show" | "shows" | "tv" => Some(true),
        _ => None,
    };
    let is_new = |word: &str| matches!(word, "new" | "newest" | "latest" | "recent");
    let decade = |word: &str| {
        let digits = word.strip_suffix("'s").or_else(|| word.strip_suffix('s'))?;
        let from: i32 = digits.parse().ok().filter(|year| year % 10 == 0)?;
        match digits.len() {
            4 if (1900..2100).contains(&from) => Some((from, from + 9)),
            2 => Some(if from <= this_year % 100 { 2000 + from } else { 1900 + from }).map(|from| (from, from + 9)),
            _ => None,
        }
    };
    let one_year = |word: &str| (word.len() == 4).then(|| year(word)).flatten().map(|year| (year, year));
    let exact = words.iter().find_map(|word| decade(word).or_else(|| one_year(word)));
    let new = words.iter().any(|word| is_new(word)).then_some((this_year - 1, this_year));
    let mut kinds: Vec<bool> = words.iter().filter_map(|word| kind(word)).collect();
    kinds.dedup();
    let dated = |word: &str| decade(word).or_else(|| one_year(word)).is_some_and(|years| Some(years) == exact);
    let about = words.iter().filter(|word| kind(word).is_none() && !is_new(word) && !dated(word));
    Wish {
        series: if let [series] = kinds[..] { Some(series) } else { None },
        years: exact.or(new),
        about: about.copied().collect::<Vec<_>>().join(" "),
    }
}

/// The titles about what was asked, the closest first.
fn alike(pool: &Pool, request: &str, this_year: i32) -> Vec<Title> {
    let wish = wish(request, this_year);
    let suited: Vec<_> = pool
        .iter()
        .filter(|(title, _)| wish.series.is_none_or(|series| series == (title.kind != "movie")))
        .filter(|(title, _)| {
            wish.years.is_none_or(|(from, to)| year(&title.year).is_some_and(|year| (from..=to).contains(&year)))
        })
        .collect();
    // "New films" and "films from the 90s" say it all.
    let words = wish.about.split(|letter: char| !letter.is_alphanumeric());
    let asked = words.filter(|word| !SMALL_WORDS.contains(word)).collect::<Vec<_>>().join(" ");
    if asked.is_empty() {
        let any = wish.series.is_some() || wish.years.is_some();
        return suited.into_iter().filter(|_| any).take(MOST_ALIKE).map(|(title, _)| title.clone()).collect();
    }
    // A genre finds all that is of it, first what is popular.
    let of_genre = |title: &Title| title.genres.iter().any(|genre| mix::is_genre(genre, &asked));
    let mut found: Vec<Title> =
        suited.iter().map(|(title, _)| title).filter(|title| of_genre(title)).take(MOST_ALIKE).cloned().collect();
    found.extend(suited.iter().map(|(title, _)| title).filter(|title| plays_in(title, &wish.about)).cloned());
    if let Some(about) = meaning::of(&wish.about) {
        let known = |title: &Title| found.iter().any(|other| other.id == title.id);
        let near = closest(suited, &about, MOST_READ, 0.1);
        let near: Vec<_> = near.into_iter().filter(|(_, title)| !known(title)).collect();
        let most = MOST_ALIKE.saturating_sub(found.len());
        found.extend(word_by_word(near, &asked).into_iter().take(most));
    }
    found
}

/// Whether somebody of this name is in it.
fn plays_in(title: &Title, name: &str) -> bool {
    name.trim().chars().count() > 2 && title.cast.iter().any(|person| crate::tmdb::is_called(person, name))
}

/// Those that also have the single words of what was asked, or some like them. The sum of all words, by which `near`
/// is sorted, forgets the one that counts among many.
fn word_by_word(near: Vec<(f32, Title)>, asked: &str) -> Vec<Title> {
    let asked = meaning::words(asked);
    let score = |(sum, title): (f32, Title)| {
        let covered = meaning::covered(&asked, &meaning::words(&told(&title)));
        ((sum + covered) / 2.0, title)
    };
    let mut all: Vec<(f32, Title)> = near.into_iter().map(score).filter(|(score, _)| *score >= LEAST_ALIKE).collect();
    all.sort_by(|a, b| b.0.total_cmp(&a.0));
    all.into_iter().map(|(_, title)| title).collect()
}

/// What the models read of a title.
fn told(title: &Title) -> String {
    format!("{}. {}. {}", title.name, title.genres.join(" "), title.overview)
}

/// Those whose name starts with a letter.
fn with_letter(pool: &Pool, letter: &str) -> Vec<Title> {
    let letter = letter.to_lowercase();
    let titles = pool.iter().map(|(title, _)| title);
    titles.filter(|title| title.name.to_lowercase().starts_with(&letter)).take(MOST_ALIKE).cloned().collect()
}

fn closest<'a>(
    pool: impl IntoIterator<Item = &'a (Title, Option<Point>)>,
    about: &[f32],
    most: usize,
    least: f32,
) -> Vec<(f32, Title)> {
    let mut near: Vec<(f32, &Title)> = pool
        .into_iter()
        .filter_map(|(title, point)| Some((meaning::near(point.as_ref()?, about), title)))
        .filter(|(near, _)| *near >= least)
        .collect();
    near.sort_by(|a, b| b.0.total_cmp(&a.0));
    near.into_iter().take(most).map(|(near, title)| (near, title.clone())).collect()
}

/// The titles of this year and last that are closest to the request, for the large model.
#[cfg(not(target_os = "android"))]
pub fn newest(pool: &Pool, request: &str, this_year: i32) -> Vec<Title> {
    let new =
        pool.iter().filter(|(title, _)| year(&title.year).is_some_and(|y| (this_year - 1..=this_year).contains(&y)));
    match meaning::of(request) {
        Some(about) => closest(new, &about, MOST_NEW, -1.0).into_iter().map(|(_, title)| title).collect(),
        None => new.take(MOST_NEW).map(|(title, _)| title.clone()).collect(),
    }
}

pub fn this_year() -> i32 {
    year(&today()).unwrap_or(2026)
}

impl App {
    pub fn show_search(&mut self) {
        self.leave_hero();
        self.scene_of(None, false);
        self.show_ideas(false);
        self.load_live();
        let keys = texts(self.search_keys());
        self.ui(|ui| {
            ui.set_query_hint("Titles, people or a description".into());
            ui.set_keys(keys);
        });
        // The grid held the cards of another screen.
        self.fill_grid(Vec::new(), "");
        self.search(self.query.clone());
    }

    /// Searches once typing pauses. Coming back to a search keeps its results.
    pub fn search(&mut self, query: String) {
        self.query.clone_from(&query);
        let query = query.trim().to_owned();
        let recent = if query.is_empty() { texts(&self.store.data.recent) } else { texts::<&str>([]) };
        self.ui(|ui| {
            if ui.get_query() != self.query.as_str() {
                ui.set_query(self.query.as_str().into());
            }
            ui.set_recent(recent);
        });
        let from = addresses(&self.sources);
        if query == self.finding.query && from == self.finding.from {
            return self.show_found(true);
        }
        self.search_turn += 1;
        #[cfg(not(target_os = "android"))]
        self.stop_asking();
        let state = &mut self.finding;
        if query.is_empty() || state.query.is_empty() {
            state.filters = Filters::default();
        }
        (state.query, state.from, state.busy) = (query.clone(), from, false);
        (state.lists, state.tiles, state.alike) = (Vec::new(), Vec::new(), Vec::new());
        if query.chars().count() < 2 {
            self.show_found(true);
            // The add-ons aren't asked for a single letter.
            let (turn, pool) = (self.search_turn, self.pool());
            self.spawn(async move {
                let begin = with_letter(&pool.await, &query);
                post(move |app| app.found(turn, |state| state.alike = begin));
            });
            return;
        }
        // Collections and channels are found at once.
        let tongue = self.ui(|ui| ui.get_tongue()).unwrap_or_default();
        self.finding.tiles = self.with_lists(collections::named(&query, &tongue));
        let requests = sources::search_catalogs(&self.sources);
        let key = self.store.data.settings.tmdb_key.clone();
        // The last list is what a person of that name was in.
        let people = requests.len();
        self.finding.lists = vec![Vec::new(); people + usize::from(!key.is_empty())];
        self.finding.busy = true;
        self.show_found(true);
        let (turn, client) = (self.search_turn, self.client.clone());
        self.spawn(async move {
            tokio::time::sleep(PAUSE).await;
            if !crate::app::still(move |app| app.search_turn == turn).await {
                return;
            }
            post(move |app| app.look_alike(turn));
            if !key.is_empty() && query.chars().count() > 2 {
                let (client, query) = (client.clone(), query.clone());
                tokio::spawn(async move {
                    let found = crate::tmdb::titles_of(&client, &key, &query).await.unwrap_or_default();
                    post(move |app| app.found(turn, |state| state.lists[people] = found));
                });
            }
            let tasks: Vec<_> = requests
                .into_iter()
                .enumerate()
                .map(|(at, request)| {
                    let (client, query) = (client.clone(), query.clone());
                    tokio::spawn(async move {
                        let found = sources::catalog(&client, &request, Some(&query)).await.unwrap_or_default();
                        post(move |app| app.found(turn, |state| state.lists[at] = found));
                    })
                })
                .collect();
            for task in tasks {
                let _ = task.await;
            }
            post(move |app| app.found(turn, |state| state.busy = false));
        });
    }

    /// Something came in for a search. It is dropped when there is another one by now.
    fn found(&mut self, turn: u64, change: impl FnOnce(&mut Finding)) {
        if self.search_turn == turn {
            change(&mut self.finding);
            self.show_found(false);
        }
    }

    /// Asks both models. The small one first needs the titles it compares with, once.
    fn look_alike(&mut self, turn: u64) {
        if self.search_turn != turn {
            return;
        }
        let query = self.finding.query.clone();
        #[cfg(not(target_os = "android"))]
        self.ask_after_a_pause();
        let pool = self.pool();
        self.spawn(async move {
            let pool = pool.await;
            let alike = alike(&pool, &query, this_year());
            post(move |app| app.found(turn, |state| state.alike = alike));
        });
    }

    /// The titles that the models choose from, read once for the add-ons there are.
    pub fn pool(&self) -> impl Future<Output = Pool> + Send + use<> {
        let from = addresses(&self.sources);
        let known = self.finding.pool.as_ref().filter(|(known, _)| *known == from).map(|(_, pool)| pool.clone());
        let pages = pool_pages(&self.sources, this_year());
        let (client, reading) = (self.client.clone(), self.finding.reading.clone());
        async move {
            if let Some(known) = known {
                return known;
            }
            let mut last = reading.lock().await;
            if let Some((known, pool, at)) = &*last
                && *known == from
                && (!pool.is_empty() || at.elapsed() < BEFORE_ANOTHER)
            {
                return pool.clone();
            }
            let today = today();
            let read = |page: CatalogRequest| {
                let (client, today) = (client.clone(), today.clone());
                async move { sources::released(&client, &page, &today).await }
            };
            let titles = each(pages.into_iter().map(read)).await;
            let point = |title: Title| {
                let point = meaning::of(&told(&title));
                (title, point)
            };
            let pool: Pool = Arc::new(without_copies(in_turn(&titles)).into_iter().map(point).collect());
            *last = Some((from.clone(), pool.clone(), Instant::now()));
            // Without a connection there is nothing to keep.
            if !pool.is_empty() {
                let pool = pool.clone();
                post(move |app| app.finding.pool = Some((from, pool)));
            }
            pool
        }
    }

    // The grid

    /// Everything that was found, before the filters.
    fn all_found(&self) -> Vec<Title> {
        let state = &self.finding;
        let mut lists = vec![self.found_channels(&state.query, MOST_CHANNELS)];
        lists.extend(state.lists.iter().cloned());
        #[cfg(not(target_os = "android"))]
        let ai = self.asking.found();
        #[cfg(target_os = "android")]
        let ai = Vec::new();
        mix::mixed(&state.query, &lists, &ai, &state.alike)
    }

    fn genres_of(&self, title: &Title) -> Vec<String> {
        if !title.genres.is_empty() {
            return title.genres.clone();
        }
        let state = &self.finding;
        let same = |known: &Title| known.id == title.id && known.kind == title.kind;
        let pooled = || state.pool.as_ref()?.1.iter().find(|(known, _)| same(known));
        let known = state.genres.get(&title.id).cloned();
        known.or_else(|| pooled().map(|(known, _)| known.genres.clone())).unwrap_or_default()
    }

    /// Shows what was found so far. `fresh` for another search or other filters, which begin at the top.
    pub fn show_found(&mut self, fresh: bool) {
        if self.screen != Screen::Search {
            return;
        }
        self.show_filters();
        if self.finding.query.is_empty() {
            return self.show_feed(fresh);
        }
        let state = &self.finding;
        let (kind, plain) =
            (state.filters.kind.as_deref(), state.filters.genre.is_none() && state.filters.years.is_none());
        let titles = if kind == Some(COLLECTION) {
            Vec::new()
        } else {
            mix::narrowed(self.all_found(), &state.filters, |title| self.genres_of(title))
        };
        let mut items: Vec<Item> = titles.into_iter().map(Item::Title).collect();
        if plain && kind.is_none_or(|kind| kind == COLLECTION) {
            let most = if items.is_empty() { usize::MAX } else { MOST_TILES };
            let at = BEFORE_TILES.min(items.len());
            items.splice(at..at, state.tiles.iter().take(most).copied().map(Item::Tile));
        }
        #[cfg(not(target_os = "android"))]
        let looking = state.busy || self.asking.is_looking();
        #[cfg(target_os = "android")]
        let looking = state.busy;
        let note = if !items.is_empty() || looking || state.query.chars().count() < 2 {
            String::new()
        } else if state.filters.is_on() {
            "Nothing fits these filters".into()
        } else if self.sources.is_empty() {
            NO_ADD_ONS.into()
        } else if state.lists.is_empty() {
            "None of your add-ons can search. Add one that can in Add-ons.".into()
        } else {
            format!("Nothing found for \u{201c}{}\u{201d}", state.query)
        };
        self.change_grid(items, &note, fresh);
    }

    /// Puts other cards into the grid. Those that stay where they are keep their pictures. While the viewer goes
    /// through the cards, new ones go to the end, so that nothing moves away under the remote.
    fn change_grid(&mut self, items: Vec<Item>, note: &str, fresh: bool) {
        if fresh {
            (self.grid_scroll, self.row) = (0, if self.zone == 1 { 0 } else { self.row });
            self.col = if self.zone == 1 { 0 } else { self.col };
            self.ui(|ui| ui.set_grid_scroll(0));
        }
        let key = |item: &Item| match item {
            Item::Tile(folder) => format!("tile {}", folder.id),
            item => item.title().map(|title| format!("{} {}", title.kind, title.id)).unwrap_or_default(),
        };
        let moved = !fresh && self.zone == 1 && !self.dock_focused && (self.row, self.col) != (0, 0);
        let items = if moved {
            let old: Vec<String> = self.grid.iter().map(key).collect();
            let new = items.into_iter().filter(|item| !old.contains(&key(item)));
            self.grid.iter().cloned().chain(new).collect()
        } else {
            items
        };
        let same = self.grid.iter().zip(&items).take_while(|(old, new)| key(old) == key(new)).count();
        if same < self.grid.len() || same < items.len() {
            self.forget_places(|place| matches!(place, crate::app::Place::Grid(at) if *at >= same));
            let ratings = self.store.data.settings.ratings;
            while slint::Model::row_count(&*self.grid_cards) > same {
                self.grid_cards.remove(slint::Model::row_count(&*self.grid_cards) - 1);
            }
            self.grid_cards.extend(items[same..].iter().map(|item| item.card(ratings, Shape::Poster)));
            self.grid = items;
            let tiles = !self.grid.is_empty() && self.grid.iter().all(|item| matches!(item, Item::Tile(_)));
            let columns = self.columns() as i32;
            self.ui(|ui| {
                ui.set_grid_wide(false);
                ui.set_grid_tiles(tiles);
                ui.set_grid_columns(columns);
            });
            if !self.tv {
                self.see_again(1);
            }
        }
        // The card that the arrows were on can be gone.
        if self.zone == 1 && self.row * self.columns() + self.col >= self.grid.len() {
            (self.row, self.col) = (0, 0);
            if self.grid.is_empty() && !self.finding.busy {
                self.zone = FILTERS;
            }
        }
        self.grid_note(note);
        self.show_focus();
    }

    // Before anything is typed

    fn show_feed(&mut self, fresh: bool) {
        let state = &mut self.finding;
        let wanted = (addresses(&self.sources), state.filters.clone());
        if state.feed_for.as_ref() != Some(&wanted) {
            state.stops = stops(&self.sources, &state.filters);
            state.feed_for = Some(wanted);
            state.feed_turn += 1;
            (state.feed, state.feed_busy) = (Vec::new(), false);
        }
        let state = &self.finding;
        let note = match (state.feed.is_empty(), state.stops.is_empty()) {
            (true, true) if state.filters.is_on() => "Nothing fits these filters",
            (true, true) if self.sources.is_empty() => NO_ADD_ONS,
            (true, true) => "Your add-ons sent no catalogs. Check your connection, or add one that has catalogs.",
            _ => "",
        };
        let empty = state.feed.is_empty();
        self.change_grid(state.feed.iter().cloned().map(Item::Title).collect(), note, fresh);
        if empty {
            self.more_feed();
        }
    }

    /// Asks the next few catalogs for a page each.
    pub fn more_feed(&mut self) {
        let state = &mut self.finding;
        if !state.query.is_empty() || state.feed_busy || state.stops.is_empty() {
            return;
        }
        state.feed_busy = true;
        let now: Vec<Stop> = state.stops.drain(..AT_ONCE.min(state.stops.len())).collect();
        let (turn, client) = (state.feed_turn, self.client.clone());
        self.spawn(async move {
            let read = |stop: &Stop| {
                let (client, stop) = (client.clone(), stop.clone());
                async move { sources::page(&client, &stop.request, None, stop.skip, None).await }
            };
            let pages: Vec<(Vec<Title>, u32)> = each(now.iter().map(read)).await;
            post(move |app| {
                let state = &mut app.finding;
                if state.feed_turn != turn {
                    return;
                }
                state.feed_busy = false;
                let known: std::collections::HashSet<&str> = state.feed.iter().map(|title| title.id.as_str()).collect();
                for (stop, (titles, sent)) in now.into_iter().zip(&pages) {
                    // An add-on that repeats itself has no more to give.
                    if stop.paged && titles.iter().any(|title| !known.contains(title.id.as_str())) {
                        state.stops.push(Stop { skip: stop.skip + sent, ..stop });
                    }
                }
                let before = state.feed.len();
                let new = in_turn(&pages.into_iter().map(|(titles, _)| titles).collect::<Vec<_>>());
                state.feed = without_copies(std::mem::take(&mut state.feed).into_iter().chain(new));
                let few = state.feed.len() < before + 12;
                app.show_found(false);
                if few {
                    app.more_feed();
                }
            });
        });
    }

    // The filters

    /// The name of each filter, and whether it narrows.
    fn show_filters(&self) {
        let state = &self.finding;
        let filters = &state.filters;
        let chip = |name: String, on: bool| Chip { name: name.into(), on };
        let mut chips = vec![
            chip(filters.kind.as_deref().map_or("Everything".into(), kind_name), filters.kind.is_some()),
            chip(filters.genre.clone().unwrap_or("All genres".into()), filters.genre.is_some()),
        ];
        if !state.query.is_empty() {
            chips.push(chip(filters.years.map_or("Any year".into(), years_name), filters.years.is_some()));
            chips.push(chip(order_name(filters.order).into(), filters.order != Order::Best));
        }
        #[cfg(not(target_os = "android"))]
        if let Some(name) = self.asking.button() {
            chips.push(chip(name, false));
        }
        self.ui(|ui| {
            #[cfg(not(target_os = "android"))]
            ui.set_filter_ai(self.asking.button().is_some());
            ui.set_filters(renew(ui.get_filters(), chips));
        });
    }

    pub fn filter_count(&self) -> usize {
        self.ui(|ui| slint::Model::row_count(&ui.get_filters())).unwrap_or(0)
    }

    /// Opens the choices of a filter.
    pub fn open_filter(&mut self, at: usize, x: f32, y: f32) {
        if at >= self.filter_count() {
            return;
        }
        (self.zone, self.row, self.col) = (FILTERS, 0, at);
        let typed = !self.finding.query.is_empty();
        let filters = &self.finding.filters;
        let titles = if typed { self.all_found() } else { Vec::new() };
        let catalogs = || self.sources.iter().flat_map(|source| &source.manifest.catalogs);
        let mut rows: Vec<(Choice, String, bool)> = Vec::new();
        match (at, typed) {
            (0, _) => {
                let mut kinds: Vec<String> = Vec::new();
                let found = titles.iter().map(|title| title.kind.clone());
                let shown = catalogs().filter(|catalog| !typed && catalog.shows_on_home()).map(|c| c.r#type.clone());
                for kind in found.chain(shown).chain(filters.kind.clone()) {
                    if !kinds.contains(&kind) {
                        kinds.push(kind);
                    }
                }
                if typed && !self.finding.tiles.is_empty() && !kinds.iter().any(|kind| kind == COLLECTION) {
                    kinds.push(COLLECTION.into());
                }
                rows.push((Choice::Kind(None), "Everything".into(), filters.kind.is_none()));
                rows.extend(kinds.into_iter().map(|kind| {
                    let (name, on) = (kind_name(&kind), filters.kind.as_ref() == Some(&kind));
                    (Choice::Kind(Some(kind)), name, on)
                }));
            }
            (1, _) => {
                // Results often come without genres, so the ones that the add-ons know are offered too.
                let found = mix::genres(titles.iter().map(|title| self.genres_of(title)));
                let shown = catalogs()
                    .filter(|catalog| typed || catalog.shows_on_home())
                    .filter(|catalog| typed || filters.kind.as_ref().is_none_or(|kind| *kind == catalog.r#type))
                    .map(|catalog| options(catalog).into_iter().map(str::to_owned).collect::<Vec<_>>());
                let shown = mix::genres(shown);
                let mut genres: Vec<String> = Vec::new();
                for genre in found.into_iter().chain(shown).chain(filters.genre.clone()) {
                    if !genres.iter().any(|known| mix::plain_genre(known) == mix::plain_genre(&genre)) {
                        genres.push(genre);
                    }
                }
                rows.push((Choice::Genre(None), "All genres".into(), filters.genre.is_none()));
                rows.extend(genres.into_iter().map(|genre| {
                    let on = filters.genre.as_ref() == Some(&genre);
                    (Choice::Genre(Some(genre.clone())), genre, on)
                }));
            }
            (2, true) => {
                rows.push((Choice::Years(None), "Any year".into(), filters.years.is_none()));
                let years = mix::years(&titles, this_year()).into_iter();
                rows.extend(years.map(|y| (Choice::Years(Some(y)), years_name(y), filters.years == Some(y))));
            }
            (3, true) => {
                let orders = [Order::Best, Order::Newest, Order::Rating];
                rows.extend(orders.map(|o| (Choice::Order(o), order_name(o).to_owned(), filters.order == o)));
            }
            #[cfg(not(target_os = "android"))]
            _ => {
                rows.extend(self.asking.deeds().into_iter().map(|(deed, name)| (Choice::Ai(deed), name.into(), false)))
            }
            #[cfg(target_os = "android")]
            _ => {}
        }
        let (choices, rows): (Vec<_>, Vec<_>) =
            rows.into_iter().enumerate().map(|(at, (choice, name, on))| (choice, (Pick::Choose(at), name, on))).unzip();
        self.finding.choices = choices;
        if !rows.is_empty() {
            self.show_menu(rows, None, String::new(), x, y);
        }
        self.show_focus();
    }

    /// A line of that menu was chosen.
    pub fn choose(&mut self, at: usize) {
        let Some(choice) = self.finding.choices.get(at).cloned() else { return };
        let filters = &mut self.finding.filters;
        match choice {
            Choice::Kind(kind) => filters.kind = kind,
            Choice::Genre(genre) => filters.genre = genre,
            Choice::Years(years) => filters.years = years,
            Choice::Order(order) => filters.order = order,
            #[cfg(not(target_os = "android"))]
            Choice::Ai(deed) => return self.do_with_ai(deed),
        }
        self.show_found(true);
        self.look_genres_up();
    }

    /// Search results often come without genres. Once one is chosen, their add-ons are asked.
    fn look_genres_up(&mut self) {
        if self.finding.filters.genre.is_none() || self.finding.query.is_empty() {
            return;
        }
        let missing: Vec<Title> = self
            .all_found()
            .into_iter()
            .take(MOST_GENRE_LOOKUPS)
            .filter(|title| self.genres_of(title).is_empty() && !self.finding.genres.contains_key(&title.id))
            .collect();
        let (turn, limit) = (self.search_turn, Arc::new(Semaphore::new(AT_ONCE)));
        for title in missing {
            let (client, sources, limit) = (self.client.clone(), self.sources.clone(), limit.clone());
            self.spawn(async move {
                let _turn = limit.acquire().await;
                let details = tokio::time::timeout(PATIENCE, sources::details(&client, &sources, &title)).await;
                if let Ok(Some(details)) = details {
                    let genres = details.title.genres;
                    post(move |app| app.found(turn, |state| drop(state.genres.insert(title.id, genres))));
                }
            });
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn title(name: &str, kind: &str, year: &str, about: &str) -> Title {
        Title {
            id: name.into(),
            kind: kind.into(),
            name: name.into(),
            year: year.into(),
            overview: about.into(),
            ..Title::default()
        }
    }

    fn pool(titles: Vec<Title>) -> Pool {
        Arc::new(titles.into_iter().map(|title| (title.clone(), meaning::of(&told(&title)))).collect())
    }

    fn source() -> Source {
        let manifest = r#"{"id":"a","name":"A","version":"1","types":["movie"],"resources":["catalog"],"catalogs":[
            {"type":"movie","id":"top","name":"Top","extra":[{"name":"genre","options":["Comedy","Sci-Fi"]},{"name":"skip"}]},
            {"type":"movie","id":"best","name":"Best"},
            {"type":"movie","id":"new","name":"New","extra":[{"name":"genre","isRequired":true,"options":["2027","2026","2025"]}]},
            {"type":"movie","id":"find","name":"Find","extra":[{"name":"search","isRequired":true}]},
            {"type":"series","id":"top","name":"Top","extra":[{"name":"genre","options":["Science Fiction"]}]}]}"#;
        Source {
            manifest: nuvio_core::addons::AddonManifest::parse("https://a.example/manifest.json", manifest).unwrap(),
        }
    }

    #[test]
    fn a_request_says_the_kind_and_the_years() {
        let wish = |request| {
            let wish = wish(request, 2026);
            (wish.series, wish.years, wish.about)
        };
        assert_eq!(wish("80s series about spies"), (Some(true), Some((1980, 1989)), "about spies".into()));
        assert_eq!(wish("new horror movies"), (Some(false), Some((2025, 2026)), "horror".into()));
        assert_eq!(wish("matrix 1999"), (None, Some((1999, 1999)), "matrix".into()));
        assert_eq!(wish("spies"), (None, None, "spies".into()));
    }

    #[test]
    fn titles_about_the_same_are_found_without_a_shared_word() {
        let pool = pool(vec![
            title("Jaws", "movie", "1975", "A giant great white shark terrorises the beaches of a small island town."),
            title("Chef", "movie", "2014", "A cook quits his restaurant and starts a food truck with his son."),
        ]);
        let names = |request| alike(&pool, request, 2026).into_iter().map(|title| title.name).collect::<Vec<_>>();
        assert_eq!(names("sharks attacking swimmers"), ["Jaws"]);
        assert_eq!(names("films from the 2010s"), ["Chef"]);
        assert_eq!(names("series about sharks"), [""; 0]);
    }

    #[test]
    fn a_single_word_that_counts_is_not_lost() {
        let of = |name: &str, genre: &str, about: &str| Title {
            genres: vec![genre.into()],
            cast: vec![format!("Mira {name}")],
            ..title(name, "movie", "2020", about)
        };
        let pool = pool(vec![
            of("Orchard Road", "Comedy", "A failing cider maker accidentally wins an election."),
            of(
                "Kindling",
                "Adventure",
                "A smoke jumper walks out of a burning forest with a child nobody reported missing.",
            ),
            of("The Crease", "Drama", "Two brothers share one farm, one road and one unfinished argument."),
        ]);
        let names = |request| alike(&pool, request, 2026).into_iter().map(|title| title.name).collect::<Vec<_>>();
        assert_eq!(names("comedy about politics")[0], "Orchard Road");
        assert_eq!(names("wildfire rescue"), ["Kindling"]);
        assert_eq!(names("robots"), [""; 0]);
        assert_eq!(names("mira kindling")[0], "Kindling");
        assert_eq!(with_letter(&pool, "O").len(), 1);
    }

    #[test]
    fn a_genre_finds_all_that_is_of_it() {
        let of = |name: &str, genre: &str| Title { genres: vec![genre.into()], ..title(name, "movie", "2020", "") };
        let pool = pool(vec![of("A", "Thriller"), of("B", "Sci-Fi"), of("C", "Comedy")]);
        let names = |request| alike(&pool, request, 2026).into_iter().map(|title| title.name).collect::<Vec<_>>();
        assert_eq!(names("thriller"), ["A"]);
        assert_eq!(names("the best thrillers"), ["A"]);
        assert_eq!(names("science fiction movies"), ["B"]);
        assert_eq!(names("comedies"), ["C"]);
    }

    #[test]
    fn the_mixed_grid_takes_kinds_in_turn_and_knows_genres_by_other_names() {
        let ids = |filters: Filters| {
            let all = stops(&[source()], &filters);
            all.into_iter().map(|stop| format!("{} {}", stop.request.kind, stop.request.id)).collect::<Vec<_>>()
        };
        assert_eq!(ids(Filters::default()), ["movie top", "series top", "movie best"]);
        let genre = Filters { genre: Some("Sci-Fi".into()), ..Filters::default() };
        assert_eq!(ids(genre), ["movie top", "series top"]);
        let kind = Filters { kind: Some("series".into()), ..Filters::default() };
        assert_eq!(ids(kind), ["series top"]);
        let mut adult = source();
        adult.manifest.behavior_hints.adult = true;
        assert!(stops(&[adult], &Filters::default()).is_empty());
    }

    #[test]
    fn the_newest_lists_are_read_first() {
        let pages = pool_pages(&[source()], 2026);
        let pages: Vec<_> = pages.iter().map(|page| (page.id.as_str(), page.genre.as_deref())).take(5).collect();
        let wanted = [("new", Some("2026")), ("new", Some("2025")), ("top", None), ("best", None), ("top", None)];
        assert_eq!(pages, wanted);
    }
}
