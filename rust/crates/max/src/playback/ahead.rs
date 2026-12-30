//! Asks for streams and subtitles before someone presses Play: for the film or the episode of an open title page, and
//! for the next episode while this one still runs.

use std::time::{Duration, Instant};

use anyhow::Result;
use futures_util::FutureExt;
use futures_util::future::{BoxFuture, Shared};
use nuvio_core::streams::{Stream, StreamSubtitle};
use tokio::task::{AbortHandle, JoinHandle};

use super::video_id;
use crate::Screen;
use crate::app::{App, post};
use crate::sources;
use crate::titles::today;

/// How long before the end it asks. Links to streams can expire, so not much earlier.
const BEFORE_END: f64 = 120.0;
/// Answers that waited longer than this are asked for again.
const FRESH: Duration = Duration::from_secs(15 * 60);

/// How long a title page is open before it asks. Whoever only passes by costs the add-ons nothing.
const RESTS: Duration = Duration::from_millis(600);

/// How many videos' answers are kept, for whoever goes back and forth between a few.
const KEPT: usize = 4;

/// What one add-on answers, for everyone who waits for it. `None` when it couldn't be asked.
type Answer<T> = Shared<BoxFuture<'static, Option<Vec<T>>>>;

/// What the add-ons say about videos, asked before anyone chose one. The newest is last.
#[derive(Default)]
pub struct Ahead(Vec<Asked>);

struct Asked {
    video: String,
    at: Instant,
    /// With the address of each add-on.
    streams: Vec<(String, Answer<Stream>)>,
    subtitles: Vec<(String, Answer<StreamSubtitle>)>,
    /// Someone wants to see or play it.
    used: bool,
    running: Vec<AbortHandle>,
}

impl Drop for Asked {
    fn drop(&mut self) {
        for request in &self.running {
            request.abort();
        }
    }
}

impl Asked {
    fn is_done(&self) -> bool {
        self.running.iter().all(AbortHandle::is_finished)
    }
}

impl Ahead {
    fn of(&mut self, video: &str) -> Option<&mut Asked> {
        self.0.iter_mut().find(|asked| asked.video == video && asked.at.elapsed() < FRESH)
    }

    fn knows(&self, video: &str) -> bool {
        self.0.iter().any(|asked| asked.video == video && asked.at.elapsed() < FRESH)
    }

    /// Makes room for another one. Nobody waits any more for what is still being asked.
    fn make_room(&mut self, video: &str) {
        self.0.retain(|asked| asked.video != video && asked.at.elapsed() < FRESH && (asked.used || asked.is_done()));
        let most = KEPT - 1;
        self.0.drain(..self.0.len().saturating_sub(most));
    }

    /// How long the add-ons have been thinking about it already.
    pub fn age(&self, video: &str) -> Duration {
        self.0
            .iter()
            .find(|asked| asked.video == video)
            .map(|asked| asked.at.elapsed())
            .filter(|age| *age < FRESH)
            .unwrap_or_default()
    }

    /// The streams of one add-on, if it was asked.
    pub fn streams(&mut self, video: &str, addon: &str) -> Option<Answer<Stream>> {
        let asked = self.of(video)?;
        asked.used = true;
        asked.streams.iter().find(|(known, _)| known == addon).map(|(_, answer)| answer.clone())
    }

    fn subtitles(&mut self, video: &str, addon: &str) -> Option<Answer<StreamSubtitle>> {
        let asked = self.of(video)?;
        asked.used = true;
        asked.subtitles.iter().find(|(known, _)| known == addon).map(|(_, answer)| answer.clone())
    }
}

/// The answer from before, or a new one where there was none.
pub async fn or_ask<T: Clone>(early: Option<Answer<T>>, ask: impl Future<Output = Result<Vec<T>>>) -> Vec<T> {
    let early = match early {
        Some(early) => early.await,
        None => None,
    };
    match early {
        Some(found) => found,
        None => ask.await.unwrap_or_default(),
    }
}

/// Whether the video is close enough to its end to look for what comes after it.
fn near_end(position: f64, duration: f64) -> bool {
    duration > 0.0 && duration - position < BEFORE_END && position > duration * 0.5
}

impl App {
    /// Called while a video plays. Asks once for each episode.
    pub(super) fn ask_ahead(&mut self) {
        let Some(playing) = &self.playing else { return };
        let Some(next) = &playing.next else { return };
        if !playing.offered && !near_end(playing.state.position, playing.state.duration) {
            return;
        }
        let video = video_id(&playing.title, Some(next));
        if self.ahead.knows(&video) {
            return;
        }
        let kind = playing.title.kind.clone();
        self.ask_for(&kind, video);
    }

    /// Called when a title page knows its title. Asks for what Play would start.
    pub fn ask_ahead_soon(&self) {
        let id = self.title.id.clone();
        self.spawn(async move {
            tokio::time::sleep(RESTS).await;
            post(move |app| {
                // Whoever presses Play sooner has asked already.
                if app.screen != Screen::Details || app.title.id != id || app.sheet.is_some() {
                    return;
                }
                let Some(details) = &app.details else { return };
                let episode = app.resume_episode(details);
                if episode.is_none() && app.title.is_series() || episode.is_some_and(|it| it.is_coming(&today())) {
                    return;
                }
                let (kind, video) = (app.title.kind.clone(), video_id(&app.title, episode));
                if !app.ahead.knows(&video) {
                    app.ask_for(&kind, video);
                }
            });
        });
    }

    fn ask_for(&mut self, kind: &str, video: String) {
        if self.downloads.ready(&video).is_some() {
            return;
        }
        self.ahead.make_room(&video);
        let mut running = Vec::new();
        let (mut streams, mut subtitles) = (Vec::new(), Vec::new());
        for source in &self.sources {
            let (client, kind, id) = (self.client.clone(), kind.to_owned(), video.clone());
            let addon = &source.manifest.transport_url;
            if source.manifest.supports_resource("stream", &kind, &video) {
                let (client, source, kind, id) = (client.clone(), source.clone(), kind.clone(), id.clone());
                let ask = async move { sources::streams(&client, &source, &kind, &id).await.ok() };
                streams.push((addon.clone(), self.start_asking(ask, &mut running)));
            }
            if source.manifest.supports_resource("subtitles", &kind, &video) {
                let source = source.clone();
                let ask = async move { sources::subtitles(&client, &source, &kind, &id).await.ok() };
                subtitles.push((addon.clone(), self.start_asking(ask, &mut running)));
            }
        }
        self.ahead.0.push(Asked { video, at: Instant::now(), streams, subtitles, used: false, running });
    }

    fn start_asking<T: Clone + Send + Sync + 'static>(
        &self,
        ask: impl Future<Output = Option<Vec<T>>> + Send + 'static,
        running: &mut Vec<AbortHandle>,
    ) -> Answer<T> {
        let answer = self.runtime.spawn(ask);
        running.push(answer.abort_handle());
        answer.map(|answer| answer.ok().flatten()).boxed().shared()
    }

    /// The subtitles of every add-on, asked at once, so that a slow one only holds back its own.
    pub(super) fn ask_for_subtitles(&mut self, kind: &str, video: &str) -> Vec<JoinHandle<Vec<StreamSubtitle>>> {
        let asked = self.sources.iter().filter(|source| source.manifest.supports_resource("subtitles", kind, video));
        let asked: Vec<_> = asked.cloned().collect();
        asked
            .into_iter()
            .map(|source| {
                let early = self.ahead.subtitles(video, &source.manifest.transport_url);
                let (client, kind, video) = (self.client.clone(), kind.to_owned(), video.to_owned());
                self.runtime
                    .spawn(async move { or_ask(early, sources::subtitles(&client, &source, &kind, &video)).await })
            })
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn it_only_asks_near_the_end() {
        assert!(!near_end(0.0, 0.0));
        assert!(!near_end(2000.0, 2700.0));
        assert!(near_end(2600.0, 2700.0));
        // A short one has to be half over.
        assert!(!near_end(20.0, 90.0));
        assert!(near_end(50.0, 90.0));
    }

    fn answer(found: Option<Vec<u8>>) -> Answer<u8> {
        std::future::ready(found).boxed().shared()
    }

    #[tokio::test]
    async fn an_answer_is_used_again_and_a_failure_is_not() {
        let early = answer(Some(vec![1]));
        let never = || async { panic!("It was asked twice") };
        assert_eq!(or_ask(Some(early.clone()), never()).await, [1]);
        assert_eq!(or_ask(Some(early), never()).await, [1]);
        // An add-on without anything has answered too.
        assert!(or_ask(Some(answer(Some(Vec::new()))), never()).await.is_empty());
        let now = || async { Ok(vec![2]) };
        assert_eq!(or_ask(Some(answer(None)), now()).await, [2]);
        assert_eq!(or_ask(None, now()).await, [2]);
    }

    #[tokio::test]
    async fn the_last_few_videos_are_kept_and_the_rest_is_stopped() {
        let ask = |video: &str, used, hangs: bool| {
            let request = tokio::spawn(async move {
                if hangs {
                    std::future::pending().await
                }
            });
            let running = vec![request.abort_handle()];
            (
                Asked { video: video.into(), at: Instant::now(), streams: vec![], subtitles: vec![], used, running },
                request,
            )
        };
        let mut ahead = Ahead::default();
        let (passed_by, stopped) = ask("tt0", false, true);
        let (playing, _goes_on) = ask("tt1", true, true);
        ahead.0.extend([passed_by, playing]);
        for video in ["tt2", "tt3", "tt4", "tt5"] {
            ahead.make_room(video);
            let (asked, request) = ask(video, false, false);
            request.await.unwrap();
            ahead.0.push(asked);
        }
        assert!(stopped.await.unwrap_err().is_cancelled());
        let left: Vec<_> = ahead.0.iter().map(|asked| asked.video.as_str()).collect();
        assert_eq!(left, ["tt2", "tt3", "tt4", "tt5"]);
        assert!(ahead.knows("tt3") && !ahead.knows("tt1") && ahead.age("tt9").is_zero());
    }
}
