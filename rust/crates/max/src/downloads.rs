//! Films and episodes kept on this device, to watch without a connection.

use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

use nuvio_core::streams::Stream;
use serde::{Deserialize, Serialize};
use tokio::task::JoinHandle;

use crate::app::{App, Place, post};
use crate::art::Shape;
use crate::input::{Press, follow};
use crate::playback::torrent_request;
use crate::ranking::{self, Facts, size};
use crate::sources;
use crate::titles::{Episode, Title};
use crate::{DownloadRow, Screen};
use crate::{debrid, pieces, torrents};

mod transfer;

pub use transfer::{Final, LINK_GONE, bring};
use transfer::{InPieces, NO_SPACE, get};

/// How many run side by side. More would only slow each other down.
const AT_ONCE: usize = 2;
/// What downloads that come by themselves leave free for everything else on the device.
pub const SPARE: u64 = 5 << 30;
/// What a video counts for while nobody knows its size.
const GUESS: u64 = 2 << 30;
/// How often a broken line is tried again before it needs a press.
const TRIES: u32 = 6;

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
pub enum State {
    #[default]
    Waiting,
    Running,
    Paused,
    Done,
    Failed,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Download {
    pub title: Title,
    pub episode: Option<Episode>,
    /// It can hold a login, so it is never shown or logged.
    url: String,
    headers: Vec<(String, String)>,
    quality: String,
    pub file: PathBuf,
    torrent: Option<torrents::Request>,
    pub done: u64,
    /// 0 while nobody knows.
    pub size: u64,
    pub state: State,
    problem: String,
    /// The finished file of the same video that this one takes the place of.
    replaces: Option<PathBuf>,
    /// Fetched for a series whose next episodes are kept, not chosen by the viewer.
    pub by_itself: bool,
    /// The viewer asked for it again, so it may take the space that is otherwise left free.
    fills_up: bool,
}

impl Download {
    pub fn video(&self) -> &str {
        self.episode.as_ref().map_or(&self.title.id, |episode| &episode.id)
    }

    /// The finished file, as the player takes it.
    pub fn link(&self) -> Option<String> {
        let url = reqwest::Url::from_file_path(&self.file).ok()?;
        (self.state == State::Done).then(|| url.into())
    }

    fn part(&self) -> PathBuf {
        part_of(&self.file)
    }

    /// Where a torrent gathers its file.
    fn bits(&self) -> PathBuf {
        let mut name = self.file.clone().into_os_string();
        name.push(".torrent");
        name.into()
    }

    /// The folder of a stream that comes in pieces.
    fn pieces(&self) -> Option<&Path> {
        self.file.parent().filter(|_| self.file.file_name().is_some_and(|name| name == pieces::INDEX))
    }

    /// The folder it is in, for a series the series' own.
    fn shelf(&self) -> Option<&Path> {
        self.pieces().unwrap_or(&self.file).parent()
    }

    fn remove_part(&self) {
        let _ = std::fs::remove_file(self.part());
        let _ = std::fs::remove_dir_all(self.bits());
        if let Some(folder) = self.pieces().filter(|_| self.state != State::Done) {
            let _ = std::fs::remove_dir_all(folder);
        }
    }

    fn remove_replaced(&mut self) {
        if let Some(file) = self.replaces.take().filter(|file| *file != self.file) {
            Self { file, ..Self::default() }.remove_file();
        }
    }

    fn remove_file(&self) {
        let _ = match self.pieces() {
            Some(folder) => std::fs::remove_dir_all(folder),
            None => std::fs::remove_file(&self.file),
        };
    }

    /// Whether it leaves [`SPARE`] free.
    fn leaves_room(&self) -> bool {
        self.by_itself && !self.fills_up
    }

    /// How many bytes are still to come.
    fn missing(&self) -> u64 {
        match self.state {
            State::Waiting | State::Running | State::Paused if self.size == 0 => GUESS.saturating_sub(self.done),
            State::Waiting | State::Running | State::Paused => self.size.saturating_sub(self.done),
            State::Done | State::Failed => 0,
        }
    }

    fn share(&self) -> f32 {
        if self.state == State::Done {
            1.0
        } else if self.size == 0 {
            0.0
        } else {
            (self.done as f64 / self.size as f64).min(1.0) as f32
        }
    }
}

/// Where a file grows until it is whole.
pub fn part_of(file: &Path) -> PathBuf {
    let mut name = file.to_path_buf().into_os_string();
    name.push(".part");
    name.into()
}

#[derive(Default)]
pub struct Downloads {
    pub list: Vec<Download>,
    folder: PathBuf,
    file: PathBuf,
    running: HashMap<String, JoinHandle<()>>,
    /// Bytes each second, and what they were measured from.
    speeds: HashMap<String, (f64, u64, Instant)>,
    pub scroll: usize,
    /// While the kept series are being looked through.
    pub looks_after: bool,
}

/// Where the videos go: beside the viewer's own, or into the app's folder.
fn folder(data: &Path) -> PathBuf {
    let videos = std::env::var_os(if cfg!(windows) { "USERPROFILE" } else { "HOME" })
        .map(|home| Path::new(&home).join(if cfg!(target_os = "macos") { "Movies" } else { "Videos" }))
        .filter(|folder| !cfg!(target_os = "android") && folder.is_dir());
    // A test run keeps everything in its own folder.
    match videos {
        Some(videos) if std::env::var_os("NUVIO_MAX_HOME").is_none() => videos.join("NUVIO MAX"),
        _ => data.join("downloads"),
    }
}

impl Downloads {
    pub fn any_done(&self) -> bool {
        self.list.iter().any(|download| download.state == State::Done)
    }

    pub fn open(data: &Path) -> Self {
        let file = data.join("downloads.json");
        let mut list: Vec<Download> =
            std::fs::read(&file).ok().and_then(|bytes| serde_json::from_slice(&bytes).ok()).unwrap_or_default();
        for download in &mut list {
            match download.state {
                // The app closed while it ran.
                State::Running => download.state = State::Waiting,
                State::Done if !download.file.is_file() => {
                    (download.state, download.done) = (State::Failed, 0);
                    download.problem = "The file was moved or deleted".into();
                }
                _ => {}
            }
        }
        Self { list, folder: folder(data), file, ..Self::default() }
    }

    /// The finished file of a video.
    pub fn ready(&self, video: &str) -> Option<&Download> {
        self.list.iter().find(|download| download.state == State::Done && download.video() == video)
    }

    /// The next episode of a series that is here.
    pub fn after(&self, title: &Title, episode: &Episode) -> Option<Episode> {
        let place = |episode: &Episode| (episode.season, episode.number);
        let ours = self.list.iter().filter(|known| known.state == State::Done && known.title.id == title.id);
        ours.filter_map(|known| known.episode.as_ref())
            .filter(|known| place(known) > place(episode))
            .min_by_key(|known| place(known))
            .filter(|next| place(next) == (episode.season, episode.number + 1) || next.season == episode.season + 1)
            .cloned()
    }

    /// What is free where the videos go. None when the system doesn't say.
    pub fn free_space(&self) -> Option<u64> {
        // The folder is only made with the first download.
        let there = self.folder.ancestors().find(|folder| folder.is_dir())?;
        fs4::available_space(there).ok()
    }

    /// Whether a video of this size can come by itself and leave enough free, after everything else on the list.
    /// 0 is an unknown size.
    pub fn has_room_for(&self, video: &str, size: u64) -> bool {
        self.free_space().is_none_or(|free| self.fits(free, video, size))
    }

    fn fits(&self, free: u64, video: &str, size: u64) -> bool {
        let others: u64 = self.list.iter().filter(|other| other.video() != video).map(Download::missing).sum();
        let own = if size == 0 { GUESS } else { size };
        free >= SPARE.saturating_add(others).saturating_add(own)
    }

    /// Whether a video is on the list, also when it failed.
    pub fn knows(&self, video: &str) -> bool {
        self.list.iter().any(|download| download.video() == video)
    }

    pub fn has(&self, video: &str) -> bool {
        self.list.iter().any(|download| download.video() == video && download.state != State::Failed)
    }

    fn at(&mut self, video: &str) -> Option<&mut Download> {
        self.list.iter_mut().find(|download| download.video() == video)
    }

    fn save(&self) {
        crate::writer::keep(&self.file, &self.list);
    }
}

/// A name that every system accepts as a file.
fn clean(name: &str) -> String {
    let kept: String =
        name.chars().map(|c| if c.is_control() || r#"<>:"/\|?*"#.contains(c) { ' ' } else { c }).take(120).collect();
    let kept = kept.split_whitespace().collect::<Vec<_>>().join(" ");
    let kept = kept.trim_matches(['.', ' ']);
    // Windows keeps these for devices.
    let device = ["con", "prn", "aux", "nul"].contains(&kept.to_lowercase().as_str());
    if kept.is_empty() || device { format!("Video {kept}").trim().to_owned() } else { kept.to_owned() }
}

fn extension(stream: &Stream) -> &'static str {
    let url = stream.playable_url().unwrap_or_default();
    let path = url.split(['?', '#']).next().unwrap_or_default();
    let names = [stream.behavior_hints.filename.as_deref().unwrap_or_default(), path];
    let end = |name: &str| {
        let end = name.rsplit_once('.')?.1.to_lowercase();
        torrents::VIDEO.iter().find(|known| **known == end).copied()
    };
    names.into_iter().find_map(end).unwrap_or("mkv")
}

/// The path of an address, without what comes after it.
fn path(stream: &Stream) -> String {
    stream.playable_url().unwrap_or_default().split(['?', '#']).next().unwrap_or_default().to_lowercase()
}

fn in_pieces(stream: &Stream) -> bool {
    path(stream).ends_with(".m3u8")
}

/// The file a video goes into.
fn place(folder: &Path, name: &str, ending: &str, in_pieces: bool) -> PathBuf {
    if in_pieces { folder.join(name).join(pieces::INDEX) } else { folder.join(format!("{name}.{ending}")) }
}

/// Why a stream can't be kept, if so.
fn refusal(stream: &Stream, torrents: bool) -> Option<&'static str> {
    let url = stream.playable_url().unwrap_or_default();
    if stream.is_unresolved_torrent() {
        (!torrents).then_some("Torrents are off. You can turn them on in Settings.")
    } else if stream.opens_externally() || !(url.starts_with("http://") || url.starts_with("https://")) {
        Some("This stream can't be downloaded. Choose another one.")
    } else if path(stream).ends_with(".mpd") {
        Some("This kind of stream can't be downloaded. Choose another one.")
    } else {
        None
    }
}

/// What a stream that is chosen by itself has to be like.
#[derive(Clone)]
pub struct Wish {
    limit: u32,
    torrents: bool,
    screen: Option<crate::screen::Hdr>,
    failures: crate::failures::Failures,
}

impl Wish {
    /// The best stream of an episode that can be kept. `group` holds the release of the ones before it.
    pub async fn find(
        &self,
        client: &reqwest::Client,
        all: &[sources::Source],
        title: &Title,
        episode: &Episode,
        group: &mut Option<String>,
    ) -> Option<Stream> {
        let mut found = Vec::new();
        for source in all.iter().filter(|source| source.manifest.supports_resource("stream", &title.kind, &episode.id))
        {
            let streams = sources::streams(client, source, &title.kind, &episode.id).await.unwrap_or_default();
            found.extend(streams.into_iter().filter(|stream| refusal(stream, self.torrents).is_none()).map(|stream| {
                let facts = Facts::read(&stream);
                (stream, facts)
            }));
        }
        ranking::sort(&mut found, self.limit, 0, self.screen);
        crate::failures::last(&mut found, &self.failures, &episode.id, crate::store::now());
        // The same release for the whole season, if there is one.
        let same = found.iter().position(|(stream, _)| group.is_some() && stream.behavior_hints.binge_group == *group);
        let (stream, _) = found.into_iter().nth(same.unwrap_or(0))?;
        if group.is_none() {
            group.clone_from(&stream.behavior_hints.binge_group);
        }
        Some(stream)
    }
}

impl App {
    pub fn download_wish(&self) -> Wish {
        Wish {
            limit: self.store.data.settings.max_quality,
            torrents: self.may_use_torrents(),
            screen: self.wanted_hdr(),
            failures: self.store.data.failures.clone(),
        }
    }

    /// Keeps a video on this device. False when it can't be, after saying why.
    pub fn download(&mut self, title: Title, episode: Option<Episode>, stream: &Stream) -> bool {
        self.add_download(title, episode, stream, false)
    }

    /// The same for a video of a series whose next episodes are kept.
    pub fn download_by_itself(&mut self, title: Title, episode: Episode, stream: &Stream) -> bool {
        self.add_download(title, Some(episode), stream, true)
    }

    fn add_download(&mut self, title: Title, episode: Option<Episode>, stream: &Stream, by_itself: bool) -> bool {
        if let Some(problem) = refusal(stream, self.may_use_torrents()) {
            if by_itself {
                self.toast(problem);
            } else {
                self.fail(problem);
            }
            return false;
        }
        let name = match &episode {
            Some(episode) => format!("{} {}", episode.code(), episode.name),
            None => title.name.clone(),
        };
        let folder = if episode.is_some() {
            self.downloads.folder.join(clean(&title.name))
        } else {
            self.downloads.folder.clone()
        };
        let facts = Facts::read(stream);
        let (name, ending, in_pieces) = (clean(&name), extension(stream), in_pieces(stream));
        let mut download = Download {
            file: place(&folder, &name, ending, in_pieces),
            torrent: stream.is_unresolved_torrent().then(|| torrent_request(stream, episode.as_ref())),
            title,
            episode,
            url: stream.playable_url().unwrap_or_default().to_owned(),
            headers: headers(stream),
            quality: facts.quality().to_owned(),
            size: facts.bytes,
            by_itself,
            ..Download::default()
        };
        if download.quality == "Video" {
            download.quality.clear();
        }
        let video = download.video().to_owned();
        let on = self.download_in_focus();
        if on.as_ref() == Some(&video) {
            // It would delete another file than the one that was asked about.
            self.confirm = false;
        }
        if let Some(known) = self.downloads.list.iter().position(|known| known.video() == video) {
            // A new link for the same file goes on where the old one stopped, if the server has the same size.
            let old = self.downloads.list.remove(known);
            self.stop_download(&video);
            if old.size != download.size || old.file != download.file {
                old.remove_part();
            }
            // It can still be missed when the new one fails, so it goes when that is here.
            download.replaces = if old.state == State::Done { Some(old.file) } else { old.replaces };
        }
        // Two titles can have the same name.
        let mut number = 2;
        while self.downloads.list.iter().any(|known| known.file == download.file) || download.file.exists() {
            download.file = place(&folder, &format!("{name} ({number})"), ending, in_pieces);
            number += 1;
        }
        self.downloads.list.insert(0, download);
        self.downloads.save();
        self.stay_on_download(on);
        self.run_downloads();
        true
    }

    /// The video of the line that has the focus, to stay on it while the list changes.
    fn download_in_focus(&self) -> Option<String> {
        let line = self.downloads.list.get(self.row).filter(|_| self.screen == Screen::Downloads);
        line.map(|download| download.video().to_owned())
    }

    /// Shows the changed list with the focus still on this video, so that the next press acts on it and no other.
    fn stay_on_download(&mut self, video: Option<String>) {
        if self.screen != Screen::Downloads {
            return;
        }
        match video.and_then(|video| self.downloads.list.iter().position(|download| download.video() == video)) {
            Some(at) => {
                if self.downloads.scroll > 0 {
                    // What the viewer looks at stays where it is.
                    self.downloads.scroll = (self.downloads.scroll + at).saturating_sub(self.row);
                }
                self.row = at;
            }
            None => self.confirm = false,
        }
        self.show_downloads();
        self.scroll_downloads();
        self.show_focus();
    }

    fn scroll_downloads(&mut self) {
        let shown = ((self.height() - self.theme().heading() - 100.0) / 116.0) as usize;
        self.downloads.scroll = follow(self.downloads.scroll, self.row, shown.max(1));
        let scroll = self.downloads.scroll as i32;
        self.ui(|ui| ui.set_download_scroll(scroll));
    }

    pub fn may_use_torrents(&self) -> bool {
        let settings = &self.store.data.settings;
        settings.torrents || !debrid::accounts(settings).is_empty()
    }

    fn stop_download(&mut self, video: &str) {
        if let Some(task) = self.downloads.running.remove(video) {
            task.abort();
        }
        self.downloads.speeds.remove(video);
    }

    /// Starts the oldest that wait, as long as there is room.
    pub fn run_downloads(&mut self) {
        while self.downloads.running.len() < AT_ONCE {
            let waiting = self.downloads.list.iter_mut().rev().find(|download| download.state == State::Waiting);
            let Some(next) = waiting else { break };
            let (video, missing, leaves_room) = (next.video().to_owned(), next.missing(), next.leaves_room());
            // The device may have filled up since it was put on the list.
            let fits = !leaves_room || self.downloads.has_room_for(&video, missing);
            let Some(next) = self.downloads.at(&video) else { break };
            if !fits {
                (next.state, next.problem) = (State::Failed, NO_SPACE.to_owned());
                self.downloads.save();
                continue;
            }
            next.state = State::Running;
            next.problem.clear();
            let (download, client) = (next.clone(), self.client.clone());
            let id = video.clone();
            let settings = &self.store.data.settings;
            let (torrents, ways) = (self.torrents.clone(), (debrid::accounts(settings), settings.torrents));
            let task = self.runtime.spawn(async move {
                let tell = |done, size| {
                    let video = video.clone();
                    post(move |app| app.download_moved(&video, done, size));
                };
                let mut download = download;
                let mut result = Ok(());
                let mut attempt = 0;
                while attempt < TRIES {
                    if attempt > 0 {
                        tokio::time::sleep(Duration::from_secs(2 << attempt)).await;
                    }
                    let before = tokio::fs::metadata(download.part()).await.map_or(0, |file| file.len());
                    result = get(&client, &torrents, &ways, &mut download, &tell).await;
                    let now = tokio::fs::metadata(download.part()).await.map_or(0, |file| file.len());
                    download.size = download.size.max(now);
                    match &result {
                        Ok(()) => break,
                        Err(error) if error.is::<Final>() || error.is::<InPieces>() => break,
                        // Whatever arrived counts as a new start.
                        Err(_) if now > before + (32 << 20) => attempt = 1,
                        Err(_) => attempt += 1,
                    }
                }
                if result.as_ref().is_err_and(|error| error.is::<InPieces>()) {
                    return post(move |app| app.download_in_pieces(&video));
                }
                let problem = result.err().map(|error| error.to_string());
                post(move |app| app.download_ended(&video, problem));
            });
            self.downloads.running.insert(id, task);
        }
        self.show_downloads_again();
    }

    /// Starts again, now that the server told what kind of stream it is.
    fn download_in_pieces(&mut self, video: &str) {
        self.downloads.running.remove(video);
        if let Some(download) = self.downloads.at(video) {
            download.remove_part();
            let name = download.file.with_extension("");
            download.file = name.join(pieces::INDEX);
            (download.state, download.size, download.done) = (State::Waiting, 0, 0);
        }
        self.downloads.save();
        self.run_downloads();
    }

    fn download_moved(&mut self, video: &str, done: u64, size: u64) {
        let now = Instant::now();
        let speed = self.downloads.speeds.entry(video.to_owned()).or_insert((0.0, done, now));
        let seconds = now.duration_since(speed.2).as_secs_f64();
        if seconds > 0.3 {
            let fresh = done.saturating_sub(speed.1) as f64 / seconds;
            let calm = if speed.0 == 0.0 { fresh } else { speed.0 * 0.7 + fresh * 0.3 };
            *speed = (calm, done, now);
        }
        if let Some(download) = self.downloads.at(video) {
            download.done = done;
            if size > 0 {
                download.size = size;
            }
        }
        self.show_downloads_again();
    }

    fn download_ended(&mut self, video: &str, problem: Option<String>) {
        self.downloads.running.remove(video);
        self.downloads.speeds.remove(video);
        let Some(download) = self.downloads.at(video) else { return };
        let name = download.title.name.clone();
        let text = match problem {
            None => {
                download.state = State::Done;
                download.size = download.size.max(download.done);
                download.remove_replaced();
                format!("{name} is ready to watch offline")
            }
            Some(problem) => {
                download.state = State::Failed;
                download.problem = problem;
                format!("{name} couldn't be downloaded")
            }
        };
        self.downloads.save();
        if self.screen != Screen::Player && self.screen != Screen::Downloads {
            self.toast(&text);
        }
        self.run_downloads();
    }

    /// Finds the best stream of every episode of the open season that is out, and keeps them all.
    pub fn download_season(&mut self) {
        let Some(season) = self.details.as_ref().and_then(|details| details.seasons().get(self.season).copied()) else {
            return;
        };
        let today = crate::titles::today();
        let episodes: Vec<Episode> = self
            .episodes
            .iter()
            .filter(|episode| {
                episode.season == season && !episode.is_coming(&today) && !self.downloads.has(&episode.id)
            })
            .cloned()
            .collect();
        if episodes.is_empty() {
            return self.toast("Every episode of this season is in your downloads");
        }
        self.toast(&format!("Looking for {} episodes…", episodes.len()));
        let (client, all, title) = (self.client.clone(), self.sources.clone(), self.title.clone());
        let wish = self.download_wish();
        self.spawn(async move {
            let mut missing = 0;
            let mut group = None;
            for episode in episodes {
                let Some(stream) = wish.find(&client, &all, &title, &episode, &mut group).await else {
                    missing += 1;
                    continue;
                };
                let title = title.clone();
                post(move |app| {
                    app.download(title, Some(episode), &stream);
                });
            }
            post(move |app| {
                app.toast(&match missing {
                    0 => "The season is in your downloads".to_owned(),
                    1 => "One episode has no stream that can be downloaded".to_owned(),
                    missing => format!("{missing} episodes have no stream that can be downloaded"),
                });
            });
        });
    }

    // The screen

    pub fn show_downloads(&mut self) {
        self.leave_hero();
        let first = self.downloads.list.first().map(|download| download.title.clone());
        self.scene_of(first.as_ref(), true);
        let folder = format!("Kept in {}", self.downloads.folder.display());
        self.ui(|ui| ui.set_download_folder(folder.into()));
        self.forget_places(|place| matches!(place, Place::Download(_)));
        self.download_rows.set_vec(self.rows_of_downloads());
        self.row = self.row.min(self.downloads.list.len().saturating_sub(1));
        self.show_ideas(self.downloads.list.is_empty());
        // The ideas stand in for the list.
        self.zone = if self.ideas.titles.is_empty() { 0 } else { crate::ideas::ZONE };
        let arts: Vec<_> = self
            .downloads
            .list
            .iter()
            .enumerate()
            .filter_map(|(at, download)| {
                let still = download.episode.as_ref().and_then(|episode| episode.still.clone());
                Some((at, still.or_else(|| download.title.backdrop.clone()).or_else(|| download.title.poster.clone())?))
            })
            .collect();
        for (at, art) in arts {
            self.picture((art, Shape::Wide), Place::Download(at), true);
        }
    }

    fn rows_of_downloads(&self) -> Vec<DownloadRow> {
        let row = |download: &Download| {
            let (done, all) = (size(download.done), size(download.size));
            let speed = self.downloads.speeds.get(download.video()).map_or(0.0, |speed| speed.0);
            let so_far = if download.size > 0 { format!("{done} of {all}") } else { done };
            let status = match download.state {
                State::Waiting => "Waiting".to_owned(),
                State::Running if speed > 0.0 && download.size > 0 => {
                    let left = download.size.saturating_sub(download.done) as f64 / speed;
                    format!("{so_far}, {:.1} MB/s, {} left", speed / 1e6, crate::playback::minutes(left))
                }
                State::Running => so_far,
                State::Paused => format!("Paused, {so_far}"),
                State::Done => all,
                State::Failed => download.problem.clone(),
            };
            let about = match &download.episode {
                Some(episode) => format!("{} · {}", episode.code(), episode.name),
                None => download.title.year.clone(),
            };
            let parts = [about, download.quality.clone(), status];
            DownloadRow {
                title: download.title.name.as_str().into(),
                detail: parts.into_iter().filter(|part| !part.is_empty()).collect::<Vec<_>>().join(" · ").into(),
                share: download.share(),
                done: download.state == State::Done,
                failed: download.state == State::Failed,
                action: match download.state {
                    State::Done => "Play",
                    State::Running | State::Waiting => "Pause",
                    State::Paused => "Resume",
                    State::Failed => "Try again",
                }
                .into(),
                ..DownloadRow::default()
            }
        };
        self.downloads.list.iter().map(row).collect()
    }

    fn show_downloads_again(&mut self) {
        use slint::Model;
        if self.screen != Screen::Downloads {
            return;
        }
        let rows = self.rows_of_downloads();
        if rows.len() != self.download_rows.row_count() {
            self.show_downloads();
            return self.show_focus();
        }
        for (at, row) in rows.into_iter().enumerate() {
            let Some(known) = self.download_rows.row_data(at) else { continue };
            let row = DownloadRow { art: known.art.clone(), has_art: known.has_art, ..row };
            if row != known {
                self.download_rows.set_row_data(at, row);
            }
        }
    }

    pub fn downloads_press(&mut self, press: Press) {
        let count = self.downloads.list.len();
        if count == 0 {
            if self.zone != crate::ideas::ZONE || !self.ideas_press(press) {
                self.press_from_dock(press);
            }
            return;
        }
        match press {
            Press::Up if self.row == 0 => return self.press_from_dock(press),
            Press::Up => self.row -= 1,
            Press::Down => self.row = (self.row + 1).min(count - 1),
            Press::Left if self.col == 0 => return self.press_from_dock(press),
            Press::Left => self.col -= 1,
            Press::Right => self.col = (self.col + 1).min(2),
            Press::Ok => return self.use_download(),
            _ => {}
        }
        self.confirm = false;
        self.scroll_downloads();
    }

    /// The buttons of a line: the main one, the title's page, and delete.
    fn use_download(&mut self) {
        let Some(download) = self.downloads.list.get_mut(self.row) else { return };
        let video = download.video().to_owned();
        match (self.col, download.state) {
            (0, State::Done) => return self.play_download(self.row),
            (0, State::Running | State::Waiting) => {
                download.state = State::Paused;
                self.stop_download(&video);
            }
            (0, State::Paused) => download.state = State::Waiting,
            (0, State::Failed) => {
                (download.state, download.fills_up) = (State::Waiting, true);
            }
            (1, _) => {
                let title = download.title.clone();
                return self.open_title(title);
            }
            _ if !self.confirm => {
                self.confirm = true;
                return self.toast("Press again to delete this download");
            }
            _ => {
                self.confirm = false;
                self.remove_download(self.row);
                self.show_downloads();
            }
        }
        self.downloads.save();
        self.run_downloads();
        self.show_focus();
    }

    /// Takes a download off the list, together with its files.
    fn remove_download(&mut self, at: usize) {
        let mut old = self.downloads.list.remove(at);
        self.stop_download(old.video());
        old.remove_part();
        old.remove_replaced();
        if old.state == State::Done {
            old.remove_file();
        }
        // The folder of a series goes with its last episode. Other files in it keep it.
        if let Some(folder) = old.shelf().filter(|folder| *folder != self.downloads.folder) {
            let _ = std::fs::remove_dir(folder);
        }
    }

    /// Deletes the downloads of these videos.
    pub fn delete_downloads(&mut self, videos: &std::collections::BTreeSet<String>) {
        let on = self.download_in_focus();
        while let Some(at) = self.downloads.list.iter().position(|download| videos.contains(download.video())) {
            self.remove_download(at);
        }
        self.downloads.save();
        self.stay_on_download(on);
    }

    pub fn play_download(&mut self, at: usize) {
        let Some(download) = self.downloads.list.get(at).cloned() else { return };
        if self.screen == Screen::Downloads {
            // Back from the player leads to the title's page, and from there to here.
            self.open_title(download.title.clone());
        }
        self.start_kept(download, false);
    }

    /// Plays the kept file of a video, if there is one.
    pub fn play_kept(&mut self, video: &str, start_over: bool) -> bool {
        let Some(download) = self.downloads.ready(video).filter(|download| download.file.is_file()).cloned() else {
            return false;
        };
        self.start_kept(download, start_over);
        true
    }

    fn start_kept(&mut self, download: Download, start_over: bool) {
        let stream = Stream { url: download.link(), ..Stream::default() };
        self.start_episode(stream, download.episode, start_over.then_some(0.0));
    }
}

fn headers(stream: &Stream) -> Vec<(String, String)> {
    let headers = stream.behavior_hints.proxy_headers.as_ref().and_then(|headers| headers.request.as_ref());
    headers.into_iter().flatten().map(|header| (header.name.clone(), header.value.clone())).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_old_file_goes_when_the_new_one_is_here() {
        let folder = std::env::temp_dir().join(format!("nuvio-max-replaced-{}", std::process::id()));
        std::fs::create_dir_all(&folder).unwrap();
        let (old, new) = (folder.join("Film.mkv"), folder.join("Film (2).mkv"));
        for file in [&old, &new] {
            std::fs::write(file, "film").unwrap();
        }
        let mut download = Download { file: new.clone(), replaces: Some(old.clone()), ..Download::default() };
        download.remove_replaced();
        assert!(!old.exists() && new.exists());
        assert_eq!(download.replaces, None);
        // The same place holds the new file.
        download.replaces = Some(new.clone());
        download.remove_replaced();
        assert!(new.exists());
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn names_files_so_every_system_takes_them() {
        assert_eq!(clean("Who? What: \"When\" a/b\\c.."), "Who What When a b c");
        assert_eq!(clean("../../etc/passwd"), "etc passwd");
        assert_eq!(clean("CON"), "Video CON");
        assert_eq!(clean("???"), "Video");
    }

    #[test]
    fn knows_what_can_be_kept() {
        let stream = |url: &str| Stream { url: Some(url.into()), ..Stream::default() };
        let refusal = |url: &str| refusal(&stream(url), false);
        assert_eq!(refusal("https://a.test/film.mkv?x=1"), None);
        assert_eq!(refusal("https://a.test/list.m3u8?x=1"), None);
        assert!(refusal("https://a.test/list.mpd?x=1").is_some());
        assert!(refusal("rtmp://a.test/live").is_some());
        let torrent = Stream { info_hash: Some("a".repeat(40)), ..Stream::default() };
        assert!(super::refusal(&torrent, false).is_some());
        assert_eq!(super::refusal(&torrent, true), None);
        assert_eq!(extension(&stream("https://a.test/Film.MP4?x=1.avi")), "mp4");
        assert_eq!(extension(&stream("https://a.test/play")), "mkv");
    }

    fn kept(id: &str, folder: &Path) -> Download {
        let file = folder.join(format!("{id}.mkv"));
        std::fs::write(&file, "film").unwrap();
        let title = Title { id: id.into(), name: id.into(), kind: "movie".into(), ..Title::default() };
        Download { title, file, state: State::Done, ..Download::default() }
    }

    fn episode(number: i64) -> (Title, Episode, Stream) {
        let title = Title { id: "s".into(), name: "Series".into(), kind: "series".into(), ..Title::default() };
        let episode = Episode { id: format!("s:1:{number}"), season: 1, number, ..Episode::default() };
        (title, episode, Stream { url: Some("http://127.0.0.1:9/e.mkv".into()), ..Stream::default() })
    }

    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn a_new_download_does_not_move_the_one_to_delete() {
        let (_window, folder) = crate::app::open_for_test();
        crate::app::with(|app| {
            let folder = folder.path();
            let there = |id: &str| folder.join(format!("{id}.mkv")).exists();
            app.downloads.folder = folder.to_path_buf();
            app.downloads.list = ["above", "chosen", "below"].map(|id| kept(id, folder)).to_vec();
            app.open(Screen::Downloads);
            (app.zone, app.row, app.col) = (0, 1, 2);
            app.downloads_press(Press::Ok);
            let (title, episode, stream) = episode(1);
            assert!(app.download(title, Some(episode), &stream));
            assert_eq!((app.row, app.confirm), (2, true));
            app.downloads_press(Press::Ok);
            assert!(there("above") && !there("chosen") && there("below"));
            // One that goes by itself takes its question with it, and moves the others up.
            app.row = 1;
            app.downloads_press(Press::Ok);
            app.delete_downloads(&["s:1:1".to_owned()].into());
            assert_eq!((app.row, app.confirm), (0, true));
            app.delete_downloads(&["above".to_owned()].into());
            assert!(!app.confirm && there("below"));
        });
    }

    #[test]
    fn what_is_queued_takes_room_too() {
        const GB: u64 = 1 << 30;
        let waits = |id: &str, size: u64, done: u64| Download {
            title: Title { id: id.into(), ..Title::default() },
            state: State::Waiting,
            size,
            done,
            ..Download::default()
        };
        let mut downloads = Downloads { list: vec![waits("a", 4 * GB, GB)], ..Downloads::default() };
        assert!(downloads.fits(10 * GB, "b", 2 * GB));
        assert!(!downloads.fits(10 * GB - 1, "b", 2 * GB));
        // What is there already is no longer free anyway, and nobody counts twice.
        assert!(downloads.fits(9 * GB, "a", 4 * GB));
        // An unknown size counts for something, and a finished one for nothing.
        downloads.list.push(waits("c", 0, 0));
        assert!(!downloads.fits(10 * GB, "b", 2 * GB) && downloads.fits(12 * GB, "b", 2 * GB));
        downloads.list.iter_mut().for_each(|download| download.state = State::Done);
        assert!(downloads.fits(7 * GB, "b", 0));
    }

    #[test]
    #[ignore = "needs a screen, and a process of its own"]
    fn what_came_by_itself_stays_so_when_it_is_tried_again() {
        let (_window, folder) = crate::app::open_for_test();
        crate::app::with(|app| {
            let mut failed = Download { by_itself: true, ..kept("film", folder.path()) };
            failed.state = State::Failed;
            assert!(failed.leaves_room());
            app.downloads.list = vec![failed];
            app.open(Screen::Downloads);
            (app.zone, app.row, app.col) = (0, 0, 0);
            app.downloads_press(Press::Ok);
            let again = &app.downloads.list[0];
            assert!(again.by_itself && !again.leaves_room() && again.state == State::Running);
        });
    }
}
