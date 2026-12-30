//! The rows that Home has for everyone, the same as in the phone app: what is new, what is popular on each service, and
//! another genre, decade, country, story, studio and star every day. They take the place of the add-ons' own rows.
//!
//! What is new or popular, the genres and the decades come from add-ons when there is no TMDB key.

use std::path::Path;
use std::sync::Arc;

use futures_util::future::join_all;
use serde::{Deserialize, Serialize};
use tokio::sync::Semaphore;

use super::{Asker, FEWEST, FRESH, MOST, REQUESTS, SETTLE, Taste, Titles, countries, day_number};
use crate::app::{App, post};
use crate::collections::{self, Folder, List};
use crate::sources::Source;
use crate::store::now;
use crate::titles::{Title, today};
use crate::tmdb;

/// So many rows are asked for at once, and shown once they are all there.
const AT_ONCE: usize = 6;

/// When nothing at all came, it is asked for again after so many seconds.
const RETRY: u64 = 60;

/// Rows that are always about the same folder.
const STEADY: [(&str, &str); 5] = [
    ("chart:new-films", "trending-new-movies"),
    ("chart:new-series", "trending-new-series"),
    ("chart:year", "trending-best"),
    ("chart:soon", "trending-soon"),
    ("chart:gems", "best-hidden"),
];

/// Rows about another folder of a collection every day.
const DAILY: [(&str, &str); 11] = [
    ("chart:genre", "genres"),
    ("chart:genre-2", "genres"),
    ("chart:genre-3", "genres"),
    ("chart:decade", "decades"),
    ("chart:world", "world"),
    ("chart:story", "stories"),
    ("chart:family", "family"),
    ("chart:anime", "anime"),
    ("chart:studio", "studios"),
    ("chart:star", "stars"),
    ("chart:director", "directors"),
];

/// Streaming services by their collection's folder, and TMDB's numbers for where a title can be streamed.
const SERVICES: [(&str, &str, &str); 6] = [
    ("chart:netflix", "network-213", "8"),
    ("chart:prime", "network-1024", "9|119"),
    ("chart:disney", "network-2739", "337"),
    ("chart:hbo", "network-49", "1899|384"),
    ("chart:apple", "network-2552", "350"),
    ("chart:hulu", "network-453", "15"),
];

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
struct Row {
    key: String,
    asked: String,
    at: u64,
    titles: Vec<Title>,
}

#[derive(Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Charts {
    rows: Vec<Row>,
    #[serde(skip)]
    asked: (String, u64),
    #[serde(skip)]
    turn: u64,
    #[serde(skip)]
    pub loading: bool,
}

impl Charts {
    pub fn open(folder: &Path) -> Self {
        let bytes = std::fs::read(folder.join("charts.json")).ok();
        bytes.and_then(|bytes| serde_json::from_slice(&bytes).ok()).unwrap_or_default()
    }
}

/// A row for Home. Its last card opens the folder that it is about.
pub struct Chart {
    pub key: &'static str,
    pub name: String,
    pub folder: Option<&'static Folder>,
    pub titles: Vec<Title>,
}

/// A row that can be made now.
#[derive(Clone)]
struct Plan {
    key: &'static str,
    name: String,
    /// What it is about today. Other titles belong in it when this changes.
    asked: String,
    folder: Option<&'static Folder>,
    lists: Vec<List>,
    /// For when the first ones have nothing.
    otherwise: Vec<List>,
}

/// Every row that something can fill. `avoid` are genres that have a row for the viewer already.
fn plans(sources: &[Source], with_key: bool, region: Option<&str>, date: &str, avoid: &[&str]) -> Vec<Plan> {
    let day = day_number(date);
    let about = |key, name: String, folder: &'static Folder| {
        let lists = folder.main_lists(sources, with_key, date).into_iter();
        let mut lists: Vec<List> = lists.map(|(_, list)| list).collect();
        // A folder that lists its best ones too has them between the popular ones.
        let best = folder.lists(sources, with_key, date).into_iter().find(|(name, _)| name == "Best rated");
        lists.extend(best.map(|(_, list)| list));
        (!lists.is_empty()).then(|| Plan {
            key,
            name,
            asked: folder.id.to_owned(),
            folder: Some(folder),
            lists,
            otherwise: Vec::new(),
        })
    };
    let mut all: Vec<Plan> = Vec::new();
    let steady = STEADY.iter().filter_map(|(key, id)| {
        let folder = collections::folder_by_id(id)?;
        about(key, folder.title.to_owned(), folder)
    });
    all.extend(steady);
    for (key, name, kind, media) in [
        ("chart:popular-films", "Popular films", "movie", "movie"),
        ("chart:popular-series", "Popular series", "series", "tv"),
    ] {
        let list = if with_key {
            let path = format!("/discover/{media}");
            Some(List::Tmdb(tmdb::List { media, path, filters: Vec::new() }))
        } else {
            collections::popular(sources, kind).map(|(_, list)| list)
        };
        let of = |list| Plan {
            key,
            name: name.into(),
            asked: String::new(),
            folder: None,
            lists: vec![list],
            otherwise: vec![],
        };
        all.extend(list.map(of));
    }
    for (key, id, provider) in SERVICES {
        let Some(folder) = collections::folder_by_id(id) else { continue };
        let Some(mut plan) = about(key, format!("Popular on {}", folder.title), folder) else { continue };
        if let Some(region) = region {
            // What the service has where the viewer is, its own or not.
            let there = ["movie", "tv"].map(|media| {
                let filters = vec![("watch_region", region.to_owned()), ("with_watch_providers", provider.to_owned())];
                List::Tmdb(tmdb::List { media, path: format!("/discover/{media}"), filters })
            });
            plan.otherwise = std::mem::replace(&mut plan.lists, there.into());
            plan.asked = format!("{id} {region}");
        }
        all.push(plan);
    }
    let mut before = "";
    let mut nth = 0;
    for (key, collection) in DAILY {
        nth = if before == collection { nth + 1 } else { 0 };
        before = collection;
        let rows = DAILY.iter().filter(|(_, other)| *other == collection).count() as i64;
        let Some(collection) = collections::ALL.iter().find(|known| known.id == collection) else { continue };
        let mut folders = collection.filled(sources, with_key, date);
        folders.retain(|folder| !avoid.contains(&folder.id));
        if nth >= folders.len() {
            continue;
        }
        let at = (day * rows + nth as i64).rem_euclid(folders.len() as i64) as usize;
        all.extend(about(key, folders[at].title.to_owned(), folders[at]));
    }
    all
}

/// Asks for the rows of one part.
async fn make(asker: &Asker, plans: &[Plan]) -> Vec<Row> {
    let rows = join_all(plans.iter().map(async |plan| {
        let mut titles = ask(asker, &plan.lists).await;
        if titles.len() < FEWEST && !plan.otherwise.is_empty() {
            titles = ask(asker, &plan.otherwise).await;
        }
        titles.truncate(MOST);
        Row { key: plan.key.into(), asked: plan.asked.clone(), at: now(), titles }
    }));
    rows.await
}

async fn ask(asker: &Asker, lists: &[List]) -> Vec<Title> {
    // A single list needs more of itself to fill a row.
    let pages = if lists.len() == 1 { 2 } else { 1 };
    let found = join_all(lists.iter().map(async |list| {
        let mut titles = Vec::new();
        for page in 0..pages {
            titles.extend(asker.list(list, page).await);
        }
        titles
    }));
    super::mixed(found.await)
}

impl App {
    fn chart_plans(&self, taste: &Taste) -> Vec<Plan> {
        let data = &self.store.data;
        let liked = if data.settings.personal_rows { taste.favourites(&self.personal.genres) } else { Vec::new() };
        let avoid: Vec<&str> = liked.iter().take(1).map(|folder| folder.id).collect();
        let region = countries::here().map(|(code, _)| code);
        plans(&self.sources, !data.settings.tmdb_key.is_empty(), region.as_deref(), &today(), &avoid)
    }

    /// Every row there could be, also those without titles yet, so that Settings can name them.
    pub fn charts(&self, taste: &Taste) -> Vec<Chart> {
        let mut started = Titles::default();
        taste.started.iter().for_each(|title| started.add(title));
        let shown = |plan: Plan| {
            let row = self.charts.rows.iter().find(|row| row.key == plan.key && row.asked == plan.asked);
            let fresh = row.into_iter().flat_map(|row| &row.titles);
            let mut titles: Vec<Title> =
                fresh.filter(|title| title.poster.is_some() && !started.has(title)).cloned().collect();
            if titles.len() < FEWEST {
                titles.clear();
            }
            Chart { key: plan.key, name: plan.name, folder: plan.folder, titles }
        };
        self.chart_plans(taste).into_iter().map(shown).collect()
    }

    /// The titles of the rows on Home that aren't the viewer's own, a list for each, for whatever suggests something.
    /// What is trending goes first.
    pub fn suggested(&self) -> impl DoubleEndedIterator<Item = &[Title]> {
        let personal = self.store.data.settings.personal_rows && self.personal.profile == self.profile_number();
        let personal = if personal { self.personal.rows.as_slice() } else { &[] };
        let trending = personal.iter().filter(|row| row.slot == super::Slot::Trending);
        let others = personal.iter().filter(|row| row.slot != super::Slot::Trending);
        let charts = self.charts.rows.iter().map(|row| row.titles.as_slice());
        let lists = trending.map(|row| row.titles.as_slice()).chain(charts);
        let theirs = self.catalogs.iter().filter_map(|(_, titles)| titles.as_deref());
        lists.chain(others.map(|row| row.titles.as_slice())).chain(theirs).filter(|titles| !titles.is_empty())
    }

    /// Asks for the rows that are missing or old and that Home shows.
    pub fn fill_charts(&mut self) {
        let data = &self.store.data;
        let key = data.settings.tmdb_key.clone();
        let mut plans = self.chart_plans(&Taste::of(data));
        plans.retain(|plan| !data.settings.hidden_rows.iter().any(|hidden| hidden == plan.key));
        let addons: Vec<&str> = self.sources.iter().map(|source| source.manifest.transport_url.as_str()).collect();
        let wanted: Vec<String> = plans.iter().map(|plan| format!("{}={}", plan.key, plan.asked)).collect();
        let asked = format!("{} {} {}", key.is_empty(), addons.join(" "), wanted.join(" "));
        if self.charts.asked.0 == asked && now().saturating_sub(self.charts.asked.1) < FRESH {
            return;
        }
        self.charts.asked = (asked, now());
        self.charts.turn += 1;
        self.charts.rows.retain(|row| plans.iter().any(|plan| plan.key == row.key));
        let fresh = |plan: &Plan| {
            self.charts
                .rows
                .iter()
                .any(|row| row.key == plan.key && row.asked == plan.asked && now().saturating_sub(row.at) < FRESH)
        };
        // What is highest on Home comes first.
        plans.retain(|plan| !fresh(plan));
        plans.sort_by_key(|plan| crate::home::place(plan.key));
        self.charts.loading = !plans.is_empty();
        if plans.is_empty() {
            return;
        }
        let turn = self.charts.turn;
        // Nothing changes yet when the app opens, and somebody waits for Home.
        let settle = if turn == 1 { std::time::Duration::ZERO } else { SETTLE };
        let asker = Asker {
            client: self.client.clone(),
            sources: Arc::new(self.sources.clone()),
            key,
            gate: Semaphore::new(REQUESTS),
        };
        self.spawn(async move {
            tokio::time::sleep(settle).await;
            let parts = plans.chunks(AT_ONCE);
            let last = parts.len();
            for (at, part) in parts.enumerate() {
                let rows = make(&asker, part).await;
                if !crate::app::still(move |app| app.charts.turn == turn).await {
                    return;
                }
                post(move |app| app.charts_arrived(turn, rows, at + 1 == last));
            }
        });
    }

    fn charts_arrived(&mut self, turn: u64, rows: Vec<Row>, last: bool) {
        if self.charts.turn != turn {
            return;
        }
        self.charts.loading = !last;
        let mut changed = last;
        // Without a connection, what was there last time is better than nothing.
        for row in rows.into_iter().filter(|row| !row.titles.is_empty()) {
            changed = true;
            self.charts.rows.retain(|old| old.key != row.key);
            self.charts.rows.push(row);
        }
        self.charts.rows.sort_by_key(|row| crate::home::place(&row.key));
        if last && self.charts.rows.is_empty() {
            // There was no connection, or the first add-on just came.
            self.charts.asked.1 = now().saturating_sub(FRESH - RETRY);
        }
        if last {
            crate::writer::keep(&self.data_folder.join("charts.json"), &self.charts);
        }
        self.fill_ideas();
        if changed {
            self.home_news();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const DATE: &str = "2026-12-26";

    fn keys(plans: &[Plan]) -> Vec<&str> {
        plans.iter().map(|plan| plan.key).collect()
    }

    #[test]
    fn a_key_fills_every_row_and_nothing_fills_none() {
        let with_key = plans(&[], true, Some("GR"), DATE, &[]);
        assert_eq!(with_key.len(), STEADY.len() + DAILY.len() + SERVICES.len() + 2);
        for plan in &with_key {
            assert!(crate::home::place(plan.key) < crate::home::LAST, "{} has no place on Home", plan.key);
        }
        assert!(plans(&[], false, Some("GR"), DATE, &[]).is_empty());
    }

    #[test]
    fn add_ons_fill_these_without_a_key() {
        let plans = plans(&collections::tests::cinemeta(), false, None, DATE, &[]);
        let expected = [
            "chart:new-films",
            "chart:popular-films",
            "chart:popular-series",
            "chart:genre",
            "chart:genre-2",
            "chart:genre-3",
            "chart:decade",
        ];
        assert_eq!(keys(&plans), expected);
        assert!(plans.iter().flat_map(|plan| &plan.lists).all(|list| matches!(list, List::AddOn(_))));
    }

    #[test]
    fn the_genres_of_a_day_differ_and_leave_out_the_viewers_own() {
        let genres = |date: &str| -> Vec<String> {
            let plans = plans(&[], true, None, date, &["genre-drama"]);
            plans.iter().filter(|plan| plan.key.starts_with("chart:genre")).map(|plan| plan.asked.clone()).collect()
        };
        let (today, tomorrow) = (genres(DATE), genres("2026-12-27"));
        assert_eq!(today.len(), 3);
        assert!(today.iter().all(|genre| !tomorrow.contains(genre) && genre != "genre-drama"));
        assert!(today[0] != today[1] && today[1] != today[2]);
    }

    #[test]
    fn a_service_has_what_can_be_streamed_where_the_viewer_is() {
        let plans = plans(&[], true, Some("GR"), DATE, &[]);
        let netflix = plans.iter().find(|plan| plan.key == "chart:netflix").unwrap();
        assert_eq!(netflix.name, "Popular on Netflix");
        let List::Tmdb(films) = &netflix.lists[0] else { panic!("No list") };
        assert!(films.filters.contains(&("watch_region", "GR".into())));
        // Its own series, where it has no numbers for the country.
        assert!(matches!(&netflix.otherwise[0], List::Tmdb(list) if list.filters[0].0 == "with_networks"));
    }
}
