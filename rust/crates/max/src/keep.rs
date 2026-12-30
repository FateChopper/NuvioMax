//! Series whose next episodes download by themselves, so that there is always something to watch without a connection.
//! The idea is from NuvioRoid (GPL-3.0).

use std::collections::{BTreeMap, BTreeSet};
use std::time::Duration;

use serde::{Deserialize, Serialize};

use crate::app::{App, post, with};
use crate::downloads::{Download, SPARE, State};
use crate::ranking::Facts;
use crate::sources;
use crate::store::{Data, now};
use crate::titles::{Details, Episode, Title, today};

/// How many episodes can be kept. The button goes through them, and then turns it off.
const COUNTS: [usize; 3] = [3, 5, 10];
/// An episode without a stream is looked for again after this many seconds.
const AGAIN: u64 = 6 * 60 * 60;
const FIRST_LOOK: Duration = Duration::from_secs(45);
const EACH_LOOK: Duration = Duration::from_secs(3 * 60 * 60);

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Kept {
    pub title: Title,
    pub count: usize,
    /// The first episode to watch when this was turned on. None before it is fetched.
    from: (i64, i64),
    /// When an episode was last looked for, by its id.
    tried: BTreeMap<String, u64>,
    /// The episodes that were fetched. One of these that is gone was deleted, and stays away.
    fetched: BTreeSet<String>,
}

fn place(episode: &Episode) -> (i64, i64) {
    (episode.season, episode.number)
}

/// The next episodes to watch that are out, without the specials.
fn next<'a>(data: &Data, series: &str, from: (i64, i64), count: usize, episodes: &'a [Episode]) -> Vec<&'a Episode> {
    let today = today();
    let seen = |episode: &&Episode| data.is_watched(series, Some(place(episode)));
    let real = || episodes.iter().filter(|episode| episode.season > 0);
    let last = real().filter(seen).map(place).max();
    real()
        .filter(|episode| place(episode) >= from && last.is_none_or(|last| place(episode) > last))
        .filter(|episode| !episode.is_coming(&today))
        .take(count)
        .collect()
}

/// The steps of the button: off, then each count, then off again.
fn step(count: usize) -> usize {
    match COUNTS.iter().position(|known| *known == count) {
        Some(at) => COUNTS.get(at + 1).copied().unwrap_or(0),
        None => COUNTS[0],
    }
}

/// Whether a download may go: fetched by itself, whole, and watched to its end.
fn is_over(data: &Data, download: &Download) -> bool {
    let place = download.episode.as_ref().map(place);
    download.by_itself
        && download.state == State::Done
        && place.is_some()
        && data.is_watched(&download.title.id, place)
        && data.progress_of(download.video()).is_none_or(|progress| progress.watched)
}

/// Looks after the series from time to time for as long as the app runs.
pub fn begin(app: &App) {
    app.spawn(async {
        tokio::time::sleep(FIRST_LOOK).await;
        loop {
            post(App::look_after_kept);
            tokio::time::sleep(EACH_LOOK).await;
        }
    });
}

impl App {
    /// How many of the open series' next episodes are kept, 0 for none.
    pub fn kept_count(&self) -> usize {
        self.store.data.kept.iter().find(|kept| kept.title.id == self.title.id).map_or(0, |kept| kept.count)
    }

    pub fn step_kept(&mut self) {
        let count = step(self.kept_count());
        let known = self.store.data.kept.iter().position(|kept| kept.title.id == self.title.id);
        match known {
            Some(at) if count == 0 => {
                self.store.data.kept.remove(at);
                self.toast("Its next episodes no longer download by themselves");
            }
            Some(at) => self.store.data.kept[at].count = count,
            None => {
                let aired = self.aired();
                let from = next(&self.store.data, &self.title.id, (0, 0), 1, &aired).first().map(|first| place(first));
                // Everything that is out was watched, so it begins with what comes next.
                let from = from.or_else(|| aired.last().map(place)).unwrap_or_default();
                let kept = Kept { title: self.title.clone(), count, from, ..Kept::default() };
                self.store.data.kept.push(kept);
                self.toast("Its next episodes now download by themselves");
            }
        }
        self.store.save();
        self.show_actions();
        // Another press of the button changes the number, so it waits for that.
        self.spawn(async {
            tokio::time::sleep(Duration::from_secs(4)).await;
            post(App::look_after_kept);
        });
    }

    /// Fetches what is missing, one series after the other. Never while something plays.
    pub fn look_after_kept(&mut self) {
        self.drop_watched();
        if self.store.data.kept.is_empty() || self.playing.is_some() || self.downloads.looks_after {
            return;
        }
        if self.downloads.free_space().is_some_and(|free| free < SPARE) {
            return;
        }
        self.downloads.looks_after = true;
        let titles: Vec<Title> = self.store.data.kept.iter().map(|kept| kept.title.clone()).collect();
        let (client, all) = (self.client.clone(), self.sources.clone());
        self.spawn(async move {
            'all: for title in titles {
                let Some(details) = sources::details(&client, &all, &title).await else { continue };
                let (reply, answer) = tokio::sync::oneshot::channel();
                post(move |app| {
                    let _ = reply.send(app.missing_of(&details));
                });
                let Ok(missing) = answer.await else { break };
                let mut group = None;
                for (episode, wish) in missing {
                    let Some(stream) = wish.find(&client, &all, &title, &episode, &mut group).await else { continue };
                    let title = title.clone();
                    let (reply, answer) = tokio::sync::oneshot::channel();
                    post(move |app| {
                        let _ = reply.send(app.keep_by_itself(title, episode, &stream));
                    });
                    // What comes after an episode that is missing isn't of much use.
                    if !answer.await.unwrap_or(false) {
                        break 'all;
                    }
                }
            }
            post(|app| app.downloads.looks_after = false);
        });
    }

    /// The episodes of a kept series that aren't here yet, each marked as looked for.
    fn missing_of(&mut self, details: &Details) -> Vec<(Episode, crate::downloads::Wish)> {
        if self.playing.is_some() {
            return Vec::new();
        }
        let (time, id) = (now(), &details.title.id);
        let Some(at) = self.store.data.kept.iter().position(|kept| kept.title.id == *id) else { return Vec::new() };
        let kept = &self.store.data.kept[at];
        let missing: Vec<Episode> = next(&self.store.data, id, kept.from, kept.count, &details.episodes)
            .into_iter()
            .filter(|episode| !self.downloads.has(&episode.id))
            .filter(|episode| !kept.fetched.contains(&episode.id) || self.downloads.knows(&episode.id))
            .filter(|episode| kept.tried.get(&episode.id).is_none_or(|tried| time.abs_diff(*tried) >= AGAIN))
            .cloned()
            .collect();
        if missing.is_empty() {
            return Vec::new();
        }
        let kept = &mut self.store.data.kept[at];
        kept.tried.retain(|_, tried| time.abs_diff(*tried) < AGAIN);
        kept.tried.extend(missing.iter().map(|episode| (episode.id.clone(), time)));
        self.store.save();
        let wish = self.download_wish();
        missing.into_iter().map(|episode| (episode, wish.clone())).collect()
    }

    /// False when the device has no room for it, nor for what would come next.
    fn keep_by_itself(&mut self, title: Title, episode: Episode, stream: &nuvio_core::streams::Stream) -> bool {
        let (series, video) = (title.id.clone(), episode.id.clone());
        // The viewer may have turned it off or chosen a file while this looked.
        if self.downloads.has(&video) || !self.store.data.kept.iter().any(|kept| kept.title.id == series) {
            return true;
        }
        if !self.downloads.has_room_for(&video, Facts::read(stream).bytes) {
            return false;
        }
        if self.download_by_itself(title, episode, stream) {
            if let Some(kept) = self.store.data.kept.iter_mut().find(|kept| kept.title.id == series) {
                kept.fetched.insert(video);
            }
            self.store.save();
        }
        true
    }

    /// Deletes what came by itself and was watched, for viewers who want that.
    fn drop_watched(&mut self) {
        if !self.store.data.settings.drop_watched || self.playing.is_some() {
            return;
        }
        let over: BTreeSet<String> = self
            .downloads
            .list
            .iter()
            .filter(|download| is_over(&self.store.data, download))
            .map(|download| download.video().to_owned())
            .collect();
        if !over.is_empty() {
            self.delete_downloads(&over);
        }
    }
}

/// The player closed. What it showed may have been watched, which makes room for another episode.
pub fn after_playing() {
    slint::Timer::single_shot(Duration::from_secs(5), || with(App::look_after_kept));
}

#[cfg(test)]
mod tests {
    use super::*;

    fn episode(season: i64, number: i64, released: &str) -> Episode {
        let id = format!("tt1:{season}:{number}");
        Episode { id, season, number, released: released.into(), ..Episode::default() }
    }

    fn series() -> Vec<Episode> {
        let mut episodes: Vec<Episode> = (1..=4).map(|number| episode(1, number, "2020-01-01")).collect();
        episodes.extend([episode(2, 1, "2021-01-01"), episode(2, 2, "2999-01-01"), episode(0, 1, "2020-01-01")]);
        episodes
    }

    fn places(found: Vec<&Episode>) -> Vec<(i64, i64)> {
        found.into_iter().map(place).collect()
    }

    #[test]
    fn keeps_what_comes_after_the_last_watched_episode() {
        let (mut data, episodes) = (Data::default(), series());
        assert_eq!(places(next(&data, "tt1", (1, 1), 3, &episodes)), [(1, 1), (1, 2), (1, 3)]);
        data.set_watched("tt1", Some((1, 3)), true);
        // Over the end of a season, and neither what is still to come nor the specials.
        assert_eq!(places(next(&data, "tt1", (1, 1), 5, &episodes)), [(1, 4), (2, 1)]);
        data.set_watched("tt1", Some((2, 1)), true);
        assert!(next(&data, "tt1", (1, 1), 5, &episodes).is_empty());
    }

    #[test]
    fn another_profile_does_not_begin_at_the_first_episode() {
        assert_eq!(places(next(&Data::default(), "tt1", (1, 4), 5, &series())), [(1, 4), (2, 1)]);
    }

    #[test]
    fn the_button_goes_through_the_numbers_and_off() {
        assert_eq!([0, 3, 5, 10].map(step), [3, 5, 10, 0]);
    }

    #[test]
    fn deletes_only_what_came_by_itself_and_was_watched() {
        let mut data = Data::default();
        let mut download = Download::default();
        download.title.id = "tt1".into();
        download.episode = Some(episode(1, 1, ""));
        download.state = State::Done;
        download.by_itself = true;
        assert!(!is_over(&data, &download));
        data.set_watched("tt1", Some((1, 1)), true);
        assert!(is_over(&data, &download));
        let changed = |change: fn(&mut Download)| {
            let mut other = download.clone();
            change(&mut other);
            is_over(&data, &other)
        };
        assert!(!changed(|other| other.by_itself = false));
        assert!(!changed(|other| other.state = State::Running));
        assert!(!changed(|other| other.episode = None));
    }
}
