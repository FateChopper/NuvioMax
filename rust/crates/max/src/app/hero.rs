//! The title at the top of a screen: its facts, its ratings, and the scene and lights made from its art.

use std::sync::atomic::{AtomicU64, Ordering};
use std::time::Duration;

use slint::{ComponentHandle, Image, ModelRc};

use super::{App, Lights, Place, model, post, texts};
use crate::art::{self, Scene, Shape};
use crate::pictures;
use crate::sources;
use crate::titles::{Details, Title};
use crate::{Hero, Layout, Screen};

/// Counts the scenes that were asked for, so that only the newest is made.
static NEWEST: AtomicU64 = AtomicU64::new(0);
/// After this long the last title's picture goes, where it fills the screen.
const SLOW_SCENE: Duration = Duration::from_millis(600);

fn half(own: [u8; 3], new: [u8; 3]) -> [u8; 3] {
    [0, 1, 2].map(|at| own[at].midpoint(new[at]))
}

impl App {
    /// Shows a title at the top once the focus rests on it, so moving quickly stays smooth.
    pub fn hero(&mut self, title: Title, now: bool) {
        if self.hero_title.as_ref() == Some(&title) {
            return;
        }
        self.hero_turn += 1;
        self.hero_title = Some(title.clone());
        if now {
            self.set_hero(&title);
            return;
        }
        if self.is_plain_home() {
            // The name of the new title is there already, and the story of the last one must not stand below it.
            self.ui(|ui| ui.set_hero(Hero::default()));
        }
        self.ui(|ui| ui.set_hero_fits(false));
        let turn = self.hero_turn;
        // A picture that fills the screen waits a little longer, so that passing over titles doesn't flicker.
        let rest = Duration::from_millis(if self.is_spotlight() { 250 } else { 170 });
        self.spawn(async move {
            tokio::time::sleep(rest).await;
            post(move |app| {
                if app.hero_turn == turn {
                    app.set_hero(&title);
                }
            });
        });
    }

    /// Stops showing a title's art at the top, and one that was about to be shown.
    pub fn leave_hero(&mut self) {
        self.hero_turn += 1;
        self.hero_title = None;
        self.followed = None;
        #[cfg(not(target_os = "android"))]
        self.end_preview();
    }

    pub fn forget_details(&mut self) {
        self.known.clear();
        self.enriched.clear();
        self.peeks.clear();
    }

    /// What is known of the title's ratings.
    fn scores(&self, title: &Title) -> ModelRc<crate::Score> {
        let known = self.known.get(&(title.kind.clone(), title.id.clone()));
        let known = known.or(self.details.as_ref().filter(|details| details.title.id == title.id));
        let mut scores = known.map(|details| details.scores.clone()).unwrap_or_default();
        if !title.rating.is_empty() && !scores.iter().any(|score| score.name == "IMDb") {
            scores.insert(0, crate::mdblist::Score::imdb(&title.rating));
        }
        let scores = scores.iter().map(|score| crate::Score {
            name: score.name.into(),
            value: score.value.as_str().into(),
            colour: slint::Color::from_argb_encoded(0xff00_0000 | score.colour),
            dark: score.dark,
        });
        model(scores.collect())
    }

    /// Shows ratings that came after the title itself.
    pub fn show_scores(&self, title: &Title) {
        let scores = self.scores(title);
        self.ui(|ui| {
            let mut hero = ui.get_hero();
            hero.scores = scores;
            ui.set_hero(hero);
        });
    }

    pub fn set_hero(&mut self, title: &Title) {
        self.draw_hero(title);
        // Lists often leave out the wide art and the story. The title's own page has them.
        if title.backdrop.is_none() || title.overview.is_empty() {
            self.look_up(title.clone());
        }
    }

    /// Shows a title at the top without asking for more of it. What was looked up already may still lack a picture.
    pub fn draw_hero(&mut self, title: &Title) {
        // A page of its own says the title's name in words, and its picture is large enough without a trailer behind it.
        let plain = self.is_plain_home() || self.is_pager();
        #[cfg(not(target_os = "android"))]
        if !plain {
            self.preview(title);
        }
        self.forget_places(|place| *place == Place::Logo);
        let hero = Hero {
            title: title.name.as_str().into(),
            meta: texts(title.facts()),
            scores: self.scores(title),
            overview: title.overview.as_str().into(),
            ..Hero::default()
        };
        self.ui(|ui| {
            ui.set_hero(hero);
            ui.set_hero_fits(true);
        });
        if let Some(logo) = title.logo.as_ref().filter(|_| !plain) {
            self.picture((logo.clone(), Shape::Logo), Place::Logo, true);
        }
        self.scene_of(Some(title), false);
    }

    /// Home is open and shows no title's picture behind it, and no logo.
    pub fn is_plain_home(&self) -> bool {
        self.screen == Screen::Home
            && matches!(
                self.theme().layout(),
                Layout::Row
                    | Layout::Mosaic
                    | Layout::Strips
                    | Layout::Panes
                    | Layout::Feed
                    | Layout::Roster
                    | Layout::Shortcuts
                    | Layout::Tapes
            )
    }

    /// Loads a title's details once, then updates whatever shows it.
    pub fn look_up(&mut self, title: Title) {
        let key = (title.kind.clone(), title.id.clone());
        if self.known.contains_key(&key) {
            self.learned(&title);
            return;
        }
        let (client, sources) = (self.client.clone(), self.sources.clone());
        let tmdb = self.store.data.settings.tmdb_key.clone();
        self.spawn(async move {
            let mut asked = title.clone();
            if !tmdb.is_empty() {
                asked.id = crate::tmdb::known_id(&client, &tmdb, &title).await;
            }
            let details = sources::details(&client, &sources, &asked).await;
            post(move |app| {
                let details = details.unwrap_or_else(|| Details { title: asked, ..Details::default() });
                if app.known.len() > 60 {
                    app.known.clear();
                    app.enriched.clear();
                }
                app.known.insert(key, details);
                app.learned(&title);
            });
        });
    }

    /// Replaces what is known about a title.
    pub fn know(&mut self, title: &Title, details: Details) {
        self.known.insert((title.kind.clone(), title.id.clone()), details);
    }

    /// What is known about a title already.
    #[cfg(not(target_os = "android"))]
    pub fn known_details(&self, title: &Title) -> Option<&Details> {
        self.known.get(&(title.kind.clone(), title.id.clone()))
    }

    fn learned(&mut self, title: &Title) {
        #[cfg(not(target_os = "android"))]
        self.preview_learned(title);
        let Some(details) = self.known.get(&(title.kind.clone(), title.id.clone())).cloned() else { return };
        if self.screen == Screen::Details {
            if self.title.id == title.id {
                self.show_details(details, title);
            }
        } else if self.hero_title.as_ref().is_some_and(|shown| shown.id == title.id) && details.title != *title {
            // Keep what the list said, so the same title isn't looked up again.
            let mut full = details.title;
            full.overview = if full.overview.is_empty() { " ".into() } else { full.overview };
            full.backdrop = full.backdrop.or_else(|| full.poster.clone());
            if full.backdrop.is_some() {
                self.draw_hero(&full);
            }
        }
    }

    /// Puts the picture made from a title's art behind everything. `quiet` keeps only its colours.
    pub fn scene_of(&mut self, title: Option<&Title>, quiet: bool) {
        self.scene_from(title.and_then(|title| title.backdrop.clone().or_else(|| title.poster.clone())), quiet);
    }

    /// The same for a picture that belongs to no title, such as a collection's.
    pub fn scene_from(&mut self, url: Option<String>, quiet: bool) {
        // Nobody would see the picture there, so it isn't loaded.
        let url = url.filter(|_| !self.is_plain_home());
        let width = pictures::scene_width(self.tv, self.window.upgrade().map_or(0, |it| it.window().size().width));
        let aurora = self.is_panes();
        let shade = match quiet {
            true => art::Shade::Trace,
            false if self.is_pager() => art::Shade::Ground,
            false if self.is_deck() => art::Shade::Faint,
            false if self.is_billboard() => art::Shade::Side,
            false => art::Shade::Page,
        };
        let key =
            format!("{width}{} {shade:?} {}", if aurora { " aurora" } else { "" }, url.as_deref().unwrap_or_default());
        if self.scene_shown == key && !self.scenes.is_empty() {
            return;
        }
        self.scene_shown = key.clone();
        self.ui(|ui| ui.set_scene_fits(false));
        if let Some((_, scene)) = self.scenes.iter().find(|scene| scene.0 == key).cloned() {
            self.show_scene(scene);
            return;
        }
        if self.is_spotlight() || self.is_pager() || (self.is_stage() && !aurora) {
            self.leave_scene(key.clone(), width);
        }
        let turn = NEWEST.fetch_add(1, Ordering::Relaxed) + 1;
        let (client, folder) = (self.client.clone(), self.pictures.folder.clone());
        self.spawn(async move {
            let bytes = match &url {
                Some(url) => pictures::wide_art(&client, &folder, url, width).await.ok(),
                None => None,
            };
            let made = pictures::by_hand(move || {
                // The viewer moved on while this one waited.
                if NEWEST.load(Ordering::Relaxed) != turn {
                    return None;
                }
                let art = bytes.and_then(|bytes| art::scene(&bytes, width, shade).ok());
                let own = || if aurora { art::aurora_scene(width.min(1280)) } else { art::brand_scene(width) };
                Some(art.unwrap_or_else(own))
            });
            let Ok(Some(scene)) = made.await else { return };
            post(move |app| {
                app.scenes.push_back((key.clone(), scene.clone()));
                // One for a 4K screen is as large as four others.
                while app.scenes.len() > if width > 1920 { 3 } else { 4 } {
                    app.scenes.pop_front();
                }
                if app.scene_shown == key {
                    app.show_scene(scene);
                }
            });
        });
    }

    /// Where the picture fills the screen, nobody should take the last title's for this one's. It goes when the new one
    /// takes long.
    fn leave_scene(&self, key: String, width: u32) {
        self.spawn(async move {
            tokio::time::sleep(SLOW_SCENE).await;
            post(move |app| {
                if app.scene_shown == key && !app.scenes.iter().any(|scene| scene.0 == key) {
                    app.show_scene(art::brand_scene(width.min(960)));
                    app.ui(|ui| ui.set_scene_fits(false));
                }
            });
        });
    }

    /// Colours the moving lights like the art. A theme with colours of its own keeps half of them.
    fn show_lights(&self, lights: Lights) {
        let own = self.theme().lights();
        let [a, b] = match (own, lights) {
            (None, None) => [[58, 79, 208], [138, 79, 224]],
            (None, Some(lights)) => lights,
            (Some(own), None) => own,
            (Some(own), Some(lights)) => [half(own[0], lights[0]), half(own[1], lights[1])],
        };
        let colour = |[red, green, blue]: [u8; 3]| slint::Color::from_rgb_u8(red, green, blue);
        self.ui(|ui| {
            ui.set_tint_a(colour(a));
            ui.set_tint_b(colour(b));
        });
    }

    fn show_scene(&mut self, scene: Scene) {
        self.show_lights(scene.lights);
        crate::light::scene(scene.picture.clone(), scene.glass.clone());
        crate::wallpaper::picture(scene.picture.clone(), scene.near);
        let (picture, glass) = (Image::from_rgb8(scene.picture), Image::from_rgb8(scene.glass));
        self.scene_front = !self.scene_front;
        let front = self.scene_front;
        self.ui(|ui| {
            if front {
                ui.set_scene_b(picture);
            } else {
                ui.set_scene_a(picture);
            }
            ui.set_scene_front(front);
            ui.set_scene_fits(true);
            ui.set_glass(glass);
        });
    }
}
