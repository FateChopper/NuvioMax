//! Who is in the picture when a film is paused. It gets the cast once a video has played for a moment and learns their
//! faces from their photos; at a pause it compares the faces in the picture with them. All of that happens on this
//! device, and nothing of the film leaves it. For drawn titles it names the voices.

use std::path::{Path, PathBuf};
use std::sync::{Arc, LazyLock, Mutex, MutexGuard, PoisonError};
use std::time::Duration;

use anyhow::{Context, Result, ensure};
use futures_util::future::join_all;
use nuvio_faces::{Eyes, Order, Picture, Print, Threads, model};
use reqwest::Client;
use sha2::{Digest, Sha256};

#[cfg(not(target_os = "android"))]
use crate::Card;
use crate::app::App;
#[cfg(not(target_os = "android"))]
use crate::app::cards::Place;
use crate::art;
#[cfg(not(target_os = "android"))]
use crate::art::Shape;
use crate::pictures::{by_hand, download};
use crate::sources::fetch;
use crate::store::Settings;
use crate::tmdb;

pub mod credits;
#[cfg(target_os = "android")]
mod tv;

use credits::{Actor, Cast, Wanted};

/// The start of a video needs the network and the processor for itself.
const AFTER: f64 = 10.0;
/// So many people fit beside the words of the pause scene.
const SHOWN: usize = 6;
/// So many of the first people are learnt from more than one photo. Films show them at another age and in make-up.
const LEADS: usize = 10;
const MORE_PHOTOS: usize = 2;
/// Servers of photos refuse whoever asks for many at once.
const AT_ONCE: usize = 4;
/// Networks that never answer shouldn't keep the cast waiting.
const PATIENCE: Duration = Duration::from_secs(20);

/// A picture of the film.
#[derive(Clone)]
pub struct Frame {
    pub pixels: Vec<u8>,
    pub width: usize,
    pub height: usize,
    pub order: Order,
    /// It is of an HDR film, whose values may look pale on anything else.
    pub pq: bool,
}

impl Frame {
    fn picture(&self) -> Result<Picture<'_>> {
        Picture::new(&self.pixels, self.width, self.height, self.width * 4, self.order)
    }

    /// Takes every second or third pixel of a picture that is much wider than `most`.
    #[cfg_attr(target_os = "android", allow(dead_code))]
    pub fn copy(data: &[u8], width: usize, height: usize, stride: usize, order: Order, most: usize) -> Option<Self> {
        Picture::new(data, width, height, stride, order).ok()?;
        let step = width.div_ceil(most).max(1);
        let (small, low) = (width / step, height / step);
        let mut pixels = Vec::with_capacity(small * low * 4);
        for row in 0..low {
            let line = &data[row * step * stride..][..width * 4];
            if step == 1 {
                pixels.extend_from_slice(line);
            } else {
                line.as_chunks::<4>()
                    .0
                    .iter()
                    .step_by(step)
                    .take(small)
                    .for_each(|pixel| pixels.extend_from_slice(pixel));
            }
        }
        Some(Self { pixels, width: small, height: low, order, pq: false })
    }
}

/// What the pause scene says about people.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Shown {
    pub heading: &'static str,
    pub people: Vec<Actor>,
}

/// What is known about the video that plays.
#[derive(Default)]
struct Stage {
    /// Counts the videos, so that late answers aren't used for the next one.
    turn: u64,
    /// Counts the pauses.
    pause: u64,
    asked: bool,
    /// The language the voices were asked for in.
    language: String,
    /// The one that Android's player says is heard.
    heard: Option<String>,
    /// Where the photos are kept.
    pictures: PathBuf,
    cast: Option<Arc<Cast>>,
    /// The faces of the cast, once they are learnt.
    faces: Option<Arc<Vec<Vec<Print>>>>,
    /// The picture of a pause, until someone looked at it.
    frame: Option<Arc<Frame>>,
    paused: bool,
    shown: Shown,
}

static STAGE: LazyLock<Mutex<Stage>> = LazyLock::new(Mutex::default);

fn stage() -> MutexGuard<'static, Stage> {
    STAGE.lock().unwrap_or_else(PoisonError::into_inner)
}

/// Whether the viewer wants it.
fn wanted(settings: &Settings) -> bool {
    settings.pause_scene && settings.on_screen
}

/// Forgets the video before.
pub fn reset() {
    let mut stage = stage();
    *stage = Stage { turn: stage.turn + 1, pause: stage.pause, ..Stage::default() };
}

/// Nothing is paused any more.
pub fn go_on() {
    let mut stage = stage();
    (stage.paused, stage.frame, stage.shown) = (false, None, Shown::default());
}

/// What to show now. It changes once the faces were looked at.
pub fn shown() -> Shown {
    stage().shown.clone()
}

/// The video was paused at this picture, or there is none of it.
pub fn pause(frame: Option<Frame>) {
    let mut stage = stage();
    stage.pause += 1;
    // Looking takes a blink, so nothing is shown before that would change at once.
    stage.shown = match &stage.cast {
        Some(cast) if frame.is_none() || stage.faces.is_none() => everybody(cast),
        _ => Shown::default(),
    };
    (stage.paused, stage.frame) = (true, frame.map(Arc::new));
    drop(stage);
    look();
}

/// The voices of a drawn title, or the first names of the cast while nobody is recognised.
fn everybody(cast: &Cast) -> Shown {
    let heading = match (cast.drawn, cast.other_language) {
        (true, true) => "Original voices",
        (true, false) => "Voices",
        _ => "Cast",
    };
    let people: Vec<Actor> = cast.actors.iter().take(SHOWN).cloned().collect();
    if people.is_empty() { Shown::default() } else { Shown { heading, people } }
}

/// Looks for the cast in the picture of the pause, when both are there.
fn look() {
    let stage = stage();
    if !stage.paused {
        return;
    }
    let (Some(cast), Some(faces)) = (stage.cast.clone(), stage.faces.clone()) else { return };
    // It stays for when more faces are learnt.
    let Some(frame) = stage.frame.clone() else { return };
    let (turn, pause) = (stage.turn, stage.pause);
    drop(stage);
    std::thread::spawn(move || {
        let found =
            MODEL.with(None, LOOKING, |eyes| eyes.people(&frame.picture()?, frame.pq, &faces)).unwrap_or_default();
        MODEL.rest();
        let mut stage = self::stage();
        if (stage.turn, stage.pause, stage.paused) != (turn, pause, true) {
            return;
        }
        if !found.is_empty() {
            let people = found.into_iter().take(SHOWN).filter_map(|person| cast.actors.get(person).cloned()).collect();
            stage.shown = Shown { heading: "On screen", people };
        } else if stage.shown.people.is_empty() {
            stage.shown = everybody(&cast);
        }
    });
}

/// Processor cores for learning while a film plays, and for looking while it is paused.
const LEARNING: usize = if cfg!(target_os = "android") { 1 } else { 2 };
const LOOKING: usize = 4;

/// The networks, while they are needed.
struct Shared(Mutex<Loaded>);

struct Loaded {
    file: Option<PathBuf>,
    eyes: Option<(usize, Eyes)>,
}

static MODEL: Shared = Shared(Mutex::new(Loaded { file: None, eyes: None }));

impl Shared {
    /// Reads the networks when they aren't in memory for so many cores. `file` is only needed the first time.
    fn with<T>(&self, file: Option<&Path>, cores: usize, work: impl FnOnce(&Eyes) -> Result<T>) -> Result<T> {
        let mut held = self.0.lock().unwrap_or_else(PoisonError::into_inner);
        if let Some(file) = file {
            held.file = Some(file.to_owned());
        }
        if held.eyes.as_ref().is_none_or(|(ready_for, _)| *ready_for != cores) {
            held.eyes = None;
            let contents = std::fs::read(held.file.as_ref().context("there is no model yet")?)?;
            held.eyes = Some((cores, Eyes::open(contents, &Threads::new(cores))?));
        }
        work(&held.eyes.as_ref().context("the model went away")?.1)
    }

    fn free(&self) {
        self.0.lock().unwrap_or_else(PoisonError::into_inner).eyes = None;
    }

    /// TVs have little memory, and reading the networks again takes them less than a second.
    fn rest(&self) {
        if cfg!(target_os = "android") {
            self.free();
        }
    }
}

/// The recogniser's file. It is downloaded once.
async fn file(client: &Client, folder: &Path) -> Result<PathBuf> {
    let place = folder.join(model::NAME);
    if tokio::fs::metadata(&place).await.is_ok_and(|facts| facts.len() == model::BYTES as u64) {
        return Ok(place);
    }
    let contents = fetch(client, &format!("{}models/{}", crate::models::PLACE, model::NAME), model::BYTES).await?;
    ensure!(format!("{:x}", Sha256::digest(&contents)) == model::SHA256, "The model arrived damaged");
    tokio::fs::create_dir_all(folder).await?;
    let part = place.with_extension("part");
    tokio::fs::write(&part, &contents).await?;
    tokio::fs::rename(&part, &place).await?;
    Ok(place)
}

/// Learns the faces of the cast from their photos. The places are those in `cast`.
async fn learn(client: &Client, folders: (PathBuf, PathBuf), key: &str, cast: &Cast, turn: u64) -> Result<()> {
    let (models, pictures) = folders;
    let file = file(client, &models).await?;
    let mut faces = vec![Vec::new(); cast.actors.len()];
    let seen: Vec<(usize, &Actor)> = cast.actors.iter().enumerate().filter(|(_, actor)| !actor.voice).collect();
    // Everyone's first photo comes first, so that a pause soon after the start finds someone too.
    let first: Vec<(usize, String)> =
        seen.iter().filter_map(|(place, actor)| Some((*place, actor.photo.clone()?))).collect();
    learn_from(client, &pictures, &file, &first, &mut faces).await;
    if !publish(turn, &faces) {
        MODEL.rest();
        return Ok(());
    }
    let mut more = Vec::new();
    for people in seen.iter().take(LEADS).collect::<Vec<_>>().chunks(AT_ONCE) {
        let lists = people.iter().map(|(place, actor)| async move {
            let photos = match actor.number.filter(|_| !key.is_empty()) {
                Some(number) => tmdb::photos(client, key, number).await.unwrap_or_default(),
                None => actor.more.clone(),
            };
            let others = photos.into_iter().filter(|photo| actor.photo.as_ref() != Some(photo));
            Some(others.take(MORE_PHOTOS).map(|photo| (*place, photo)).collect::<Vec<_>>())
        });
        more.extend(join_all(lists).await.into_iter().flatten().flatten());
    }
    learn_from(client, &pictures, &file, &more, &mut faces).await;
    MODEL.rest();
    if !more.is_empty() {
        publish(turn, &faces);
    }
    Ok(())
}

/// The face in a photo.
fn learn_one(eyes: &Eyes, photo: &[u8]) -> Result<Option<Print>> {
    let photo = art::decode(photo)?.into_rgba8();
    let (width, height) = (photo.width() as usize, photo.height() as usize);
    eyes.learn(&Picture::new(photo.as_raw(), width, height, width * 4, Order::Rgba)?)
}

async fn learn_from(client: &Client, folder: &Path, file: &Path, photos: &[(usize, String)], faces: &mut [Vec<Print>]) {
    for photos in photos.chunks(AT_ONCE) {
        let loaded = photos.iter().map(async |(place, photo)| {
            let bytes = tokio::time::timeout(PATIENCE, download(client, folder, photo)).await.ok()?.ok()?;
            Some((*place, bytes))
        });
        let loaded: Vec<(usize, Vec<u8>)> = join_all(loaded).await.into_iter().flatten().collect();
        let file = file.to_owned();
        let prints = by_hand(move || {
            let learnt = loaded.iter().filter_map(|(place, bytes)| {
                let print = MODEL.with(Some(&file), LEARNING, |eyes| learn_one(eyes, bytes));
                Some((*place, print.ok()??))
            });
            learnt.collect::<Vec<_>>()
        });
        for (place, print) in prints.await.unwrap_or_default() {
            faces[place].push(print);
        }
    }
}

/// Hands over the faces that are known so far. False when another video plays by now.
fn publish(turn: u64, faces: &[Vec<Print>]) -> bool {
    let mut stage = stage();
    if stage.turn != turn {
        return false;
    }
    stage.faces = Some(Arc::new(faces.to_vec()));
    drop(stage);
    look();
    true
}

impl App {
    /// Gets to know the cast once the video plays, or at once when it is paused before.
    pub fn meet_cast(&mut self) {
        let settings = &self.store.data.settings;
        let Some(playing) = self.playing.as_ref().filter(|_| wanted(settings)) else { return };
        let ready = playing.state.paused || playing.state.position - playing.request.start.max(0.0) > AFTER;
        if !playing.started || !ready || self.is_live() || playing.title.kind == crate::cloud::KIND {
            return;
        }
        let language = self.spoken();
        let turn = {
            let mut stage = stage();
            // Another dub has other voices.
            let changed = stage.language != language && stage.cast.as_ref().is_some_and(|cast| cast.drawn);
            if std::mem::replace(&mut stage.asked, true) && !changed {
                return;
            }
            stage.language.clone_from(&language);
            stage.pictures = self.pictures_folder();
            stage.turn
        };
        let details = self.details.as_ref().filter(|details| details.title.id == playing.title.id);
        let wanted = Wanted {
            title: playing.title.clone(),
            episode: playing.episode.as_ref().map(|episode| (episode.season, episode.number)),
            key: settings.tmdb_key.clone(),
            known: details.map(|details| details.cast.clone()).unwrap_or_default(),
            language,
        };
        let folders = (self.data_folder.join("models"), self.pictures_folder());
        self.spawn(async move {
            let client = credits::client();
            let cast = Arc::new(credits::find(&client, &wanted).await);
            {
                let mut stage = stage();
                if stage.turn != turn || stage.language != wanted.language {
                    return;
                }
                stage.cast = Some(cast.clone());
                if stage.paused {
                    stage.shown = everybody(&cast);
                }
            }
            // Android's player shows the photos from the disk.
            let first = cast.actors.iter().take(SHOWN).filter_map(|actor| actor.photo.as_deref());
            if cfg!(target_os = "android") {
                join_all(first.map(|photo| download(&client, &folders.1, photo))).await;
            }
            if cast.drawn || cast.actors.is_empty() {
                return;
            }
            if let Err(error) = learn(&client, folders, &wanted.key, &cast, turn).await {
                eprintln!("The cast can't be recognised: {error}");
            }
        });
    }

    /// The short code of the language that is spoken, where that is known.
    fn spoken(&self) -> String {
        if let Some(heard) = stage().heard.clone() {
            return short(&heard);
        }
        let tracks = self.player.as_ref().map(crate::player::Player::tracks).unwrap_or_default();
        let track = tracks.iter().find(|track| track.audio && track.selected).map(|track| track.language.clone());
        let chosen = self.playing.as_ref().map(|playing| playing.request.audio_language.clone()).unwrap_or_default();
        short(&track.filter(|language| !language.is_empty()).unwrap_or(chosen))
    }

    /// Follows the pauses of the video, and shows who was found. Android's player asks for them itself.
    #[cfg(not(target_os = "android"))]
    pub fn look_who(&mut self) {
        let on = wanted(&self.store.data.settings) && !self.is_live();
        let (Some(player), Some(playing)) = (&mut self.player, &mut self.playing) else { return };
        let state = &playing.state;
        if on && state.paused && playing.started && !state.waiting {
            // Going to another place while it is paused brings other people.
            let moved = playing.looked.is_none_or(|at| (at - state.position).abs() > 0.02);
            if moved {
                playing.looked = Some(state.position);
                player.copy_picture();
            }
            if let Some(frame) = player.copied() {
                pause(frame);
            }
        } else if !state.paused && playing.looked.take().is_some() {
            go_on();
        }
        let shown = shown();
        // They leave together with the scene, so they stay in it while it fades.
        if self.on_screen == shown || shown.people.is_empty() && !self.playing.as_ref().is_some_and(|p| p.state.paused)
        {
            return;
        }
        self.forget_places(|place| matches!(place, Place::OnScreen(_)));
        let card = |person: &Actor| Card {
            title: person.name.as_str().into(),
            caption: person.role.as_str().into(),
            badge: crate::page::initials(&person.name).into(),
            person: true,
            ..Card::default()
        };
        self.people_cards.set_vec(shown.people.iter().map(card).collect::<Vec<_>>());
        for (index, person) in shown.people.iter().enumerate() {
            if let Some(photo) = &person.photo {
                self.picture((photo.clone(), Shape::Face), Place::OnScreen(index), true);
            }
        }
        let heading = shown.heading;
        self.ui(|ui| ui.set_player_people_heading(heading.into()));
        self.on_screen = shown;
    }

    /// Another video starts.
    pub fn meet_nobody(&mut self) {
        reset();
        self.on_screen = Shown::default();
        self.people_cards.set_vec(Vec::new());
    }

    /// Gives back the memory when the player closes.
    pub fn forget_cast(&self) {
        reset();
        // It may be at work for a moment longer.
        self.spawn(async {
            let _ = tokio::task::spawn_blocking(|| MODEL.free()).await;
        });
    }
}

/// "de" for "ger", "deu" or "de-AT". Nothing for what isn't known.
fn short(language: &str) -> String {
    let language = language.split([',', '-']).next().unwrap_or_default().to_lowercase();
    if language.len() == 2 {
        return language;
    }
    crate::settings::codes_of(&language).split(',').find(|code| code.len() == 2).unwrap_or_default().to_owned()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn languages_have_short_codes() {
        assert_eq!([short("ger"), short("en-US"), short("jpn"), short("")], ["de", "en", "ja", ""]);
    }

    #[test]
    fn large_pictures_get_smaller() {
        let data: Vec<u8> = (0..4 * 20).flat_map(|pixel| [pixel as u8; 4]).collect();
        // Four rows of 16 pixels, with four unused ones at the end of each.
        let frame = Frame::copy(&data, 16, 4, 80, Order::Bgra, 8).unwrap();
        assert_eq!((frame.width, frame.height, frame.pixels.len()), (8, 2, 64));
        assert_eq!((frame.pixels[4], frame.pixels[32]), (2, 40));
        assert!(Frame::copy(&data, 21, 4, 80, Order::Bgra, 8).is_none());
        assert_eq!(Frame::copy(&data, 16, 4, 80, Order::Bgra, 16).unwrap().pixels.len(), 256);
    }

    #[test]
    fn a_drawn_title_shows_its_voices() {
        let actors = vec![Actor { name: "A".into(), ..Actor::default() }; 9];
        let shown = |drawn, other_language| everybody(&Cast { actors: actors.clone(), drawn, other_language });
        assert_eq!((shown(true, false).heading, shown(true, false).people.len()), ("Voices", SHOWN));
        assert_eq!((shown(true, true).heading, shown(false, false).heading), ("Original voices", "Cast"));
        assert_eq!(everybody(&Cast::default()), Shown::default());
    }
}
