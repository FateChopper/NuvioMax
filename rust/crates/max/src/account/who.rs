//! Who is watching: the page with everybody's orb, a profile's PIN, and the orb in the corner with its menu.

use std::rc::Rc;
use std::time::Duration;

use sha2::{Digest, Sha256};
use slint::{Color, ComponentHandle, Image, Model, Timer, VecModel};

use super::{After, face, initial, tint};
use crate::app::{App, Place, model, post, with};
use crate::art::{Picture, Shape};
use crate::desktop::Pick;
use crate::input::{Press, step};
use crate::nuvio::{Problem, Profile};
use crate::sound::Sound;
use crate::{Look, Screen, Ui, Viewer, orb};

/// The buttons under the people, the people themselves, and the keys for a PIN.
const MANAGE: usize = 0;
const PEOPLE: usize = 1;
const KEYS: usize = 21;
const PIN_KEYS: &[&str] = &["1", "2", "3", "4", "5", "6", "7", "8", "9", "Del", "0", "OK"];
/// How long `WhosWatching` in who.slint needs to open into Home, and to fade when nothing may move.
const OPENS: Duration = Duration::from_millis(820);
const FADES: Duration = Duration::from_millis(260);
/// The orbs in the corner and in the middle of the page, in design units and as a share of the window's height.
const SMALL: f32 = 44.0 * 1.2;
const LARGE: f32 = 250.0 / 1080.0 * 1.22;
/// The light is soft, so it can be small.
const LIGHT: u32 = 360;

/// What the pictures of the orbs were painted for.
#[derive(Debug, Clone, PartialEq)]
struct Paint {
    tints: Vec<Color>,
    /// The theme's own page, or the dark one.
    page: Color,
    light: bool,
    form: orb::Form,
    large: u32,
    small: u32,
}

/// One person's pictures.
struct Painted {
    large: [Picture; 2],
    small: [Picture; 2],
    light: Picture,
}

#[derive(Default)]
pub struct Who {
    viewers: Rc<VecModel<Viewer>>,
    paint: Option<Paint>,
    /// The one in the light.
    at: usize,
    /// Nobody has said yet who is there since the app started.
    unknown: bool,
    /// The PIN was asked for from another page, so Back leads there.
    direct: bool,
    ends: Timer,
}

/// What is kept of a right PIN, to check it without the server.
fn pin_mark(account: &str, profile: i64, pin: &str) -> String {
    format!("{:x}", Sha256::digest(format!("{account}|{profile}|{pin}")))
}

/// Whether the app asks who is there when it starts.
fn asks(profiles: &[Profile], chosen: i64, always: bool) -> bool {
    profiles.len() > 1 || (!profiles.is_empty() && (chosen == 0 || always))
}

impl App {
    /// At the start, once the account is read.
    pub fn open_who(&mut self) {
        let viewers = self.account.who.viewers.clone();
        self.account.who.unknown = true;
        self.ui(|ui| ui.set_viewers(viewers.into()));
    }

    pub fn asks_who(&self) -> bool {
        self.account.signed_in()
            && asks(&self.account.session.profiles, self.account.session.profile, self.store.data.settings.ask_who)
    }

    pub fn people_are_painted(&self) -> bool {
        self.account.who.viewers.iter().all(|viewer| viewer.body.size().width > 0)
    }

    /// Everybody in the account, and who of them is watching.
    pub(super) fn show_household(&mut self) {
        let here = self.account.session.profile;
        let profiles = if self.account.signed_in() { self.account.session.profiles.clone() } else { Vec::new() };
        let own = profiles.iter().position(|profile| profile.profile_index == here);
        let name = match own {
            Some(at) => profiles[at].name.clone(),
            None if self.account.signed_in() => "Nuvio account".into(),
            None => String::new(),
        };
        let known: Vec<Viewer> = self.account.who.viewers.iter().collect();
        let viewers: Vec<Viewer> = profiles
            .iter()
            .enumerate()
            .map(|(at, profile)| Viewer {
                name: profile.name.as_str().into(),
                letter: initial(&profile.name),
                tint: tint(profile),
                ink: orb::ink(tint(profile)),
                locked: profile.pin_enabled,
                here: Some(at) == own,
                // What was painted stays until there is something better.
                ..known.get(at).filter(|known| known.tint == tint(profile)).cloned().unwrap_or_default()
            })
            .collect();
        self.account.who.viewers.set_vec(viewers);
        self.ui(|ui| ui.set_profile(name.into()));
        self.forget_places(|place| matches!(place, Place::Viewer(_) | Place::ViewerSmall(_)));
        for (at, profile) in profiles.iter().enumerate() {
            match face(profile) {
                Some(url) => {
                    self.picture((url.clone(), Shape::Person), Place::Viewer(at), true);
                    self.picture((url, Shape::Face), Place::ViewerSmall(at), true);
                }
                None => {
                    self.change_viewer(at, |viewer| (viewer.has_face, viewer.has_small_face) = (false, false));
                }
            }
        }
        self.show_me();
        self.paint_people();
        if self.screen == Screen::Who {
            if profiles.is_empty() {
                return self.open_root(Screen::Home);
            }
            self.account.who.at = self.account.who.at.min(profiles.len() - 1);
        }
    }

    fn change_viewer(&self, at: usize, change: impl FnOnce(&mut Viewer)) {
        if let Some(mut viewer) = self.account.who.viewers.row_data(at) {
            change(&mut viewer);
            self.account.who.viewers.set_row_data(at, viewer);
        }
    }

    /// The orb in the corner is the one of the person who is watching.
    fn show_me(&self) {
        let me = self.account.who.viewers.iter().find(|viewer| viewer.here).unwrap_or_default();
        self.ui(|ui| ui.set_me(me));
    }

    /// A person's own picture is there, or gone to make room.
    pub fn face_arrived(&mut self, at: usize, small: bool, image: Option<Image>) {
        self.change_viewer(at, |viewer| {
            let (there, image) = (image.is_some(), image.unwrap_or_default());
            if small {
                (viewer.has_small_face, viewer.small_face) = (there, image);
            } else {
                (viewer.has_face, viewer.face) = (there, image);
            }
        });
        self.show_me();
    }

    /// Paints the orbs anew when the colours, the theme or the window's size ask for it.
    pub fn paint_people(&mut self) {
        let Some(window) = self.window.upgrade() else { return };
        let (ui, look) = (window.global::<Ui>(), window.global::<Look>());
        let scale = window.window().scale_factor();
        let light = look.get_light();
        let dark = Color::from_rgb_u8(0x05, 0x06, 0x0a);
        let paint = Paint {
            tints: self.account.who.viewers.iter().map(|viewer| viewer.tint).collect(),
            page: if light { look.get_background() } else { dark },
            light,
            form: self.theme().orb(),
            large: ((ui.get_win_h() * scale * LARGE) as u32).clamp(160, 640),
            small: ((ui.get_u() * scale * SMALL) as u32).clamp(32, 200),
        };
        ui.set_who_page(paint.page);
        if self.account.who.paint.as_ref().is_some_and(|old| {
            let near = |old: u32, new: u32| new <= old && new * 2 > old;
            let same = Paint { large: paint.large, small: paint.small, ..old.clone() } == paint;
            same && near(old.large, paint.large) && near(old.small, paint.small)
        }) {
            return;
        }
        #[cfg(target_os = "android")]
        crate::android::starts_light(light);
        self.account.who.paint = Some(paint.clone());
        // Whoever has the light comes first.
        let first = self.account.who.viewers.iter().position(|viewer| viewer.here).unwrap_or(self.account.who.at);
        let mut tints: Vec<_> = paint.tints.iter().copied().enumerate().collect();
        tints.sort_by_key(|(at, _)| at.abs_diff(first));
        for (at, tint) in tints {
            let [near, middle, far] = orb::lit(tint, light, paint.page);
            self.change_viewer(at, |viewer| (viewer.near, viewer.middle, viewer.far) = (near, middle, far));
            let wanted = paint.clone();
            self.spawn(async move {
                let (form, large, small) = (wanted.form, wanted.large, wanted.small);
                let painted = crate::pictures::by_hand(move || Painted {
                    large: [orb::body(tint, large), orb::shine(tint, large)],
                    small: orb::formed(form, tint, light, small),
                    light: orb::light(tint, light, LIGHT),
                });
                if let Ok(painted) = painted.await {
                    post(move |app| app.painted(at, &wanted, painted));
                }
            });
        }
        self.show_me();
    }

    fn painted(&mut self, at: usize, wanted: &Paint, painted: Painted) {
        if self.account.who.paint.as_ref() != Some(wanted) {
            return;
        }
        let ([body, shine], [small_body, small_shine]) = (painted.large, painted.small);
        self.change_viewer(at, |viewer| {
            viewer.body = Image::from_rgba8(body);
            viewer.shine = Image::from_rgba8(shine);
            viewer.small_body = Image::from_rgba8(small_body);
            viewer.small_shine = Image::from_rgba8(small_shine);
            viewer.light = Image::from_rgba8(painted.light);
        });
        self.show_me();
    }

    // The page

    pub fn show_who(&mut self) {
        self.leave_hero();
        self.stop_pin();
        self.wait_for_person(false);
        let own = self.account.who.viewers.iter().position(|viewer| viewer.here);
        self.light_up(own.unwrap_or(0));
        (self.zone, self.row, self.col) = (PEOPLE, 0, self.account.who.at);
        // The names may have changed on another device.
        self.load_profiles();
    }

    fn light_up(&mut self, at: usize) {
        self.account.who.at = at;
        self.ui(|ui| ui.set_who_at(at as i32));
    }

    fn wait_for_person(&self, waits: bool) {
        self.ui(|ui| ui.set_who_waits(waits));
    }

    /// The light goes to whoever the pointer or the arrows are on.
    pub fn follow_person(&mut self) {
        if self.zone == PEOPLE && self.account.who.at != self.col {
            self.light_up(self.col);
        }
    }

    pub fn who_press(&mut self, press: Press) {
        if self.typing_key {
            match press {
                Press::Back => self.close_pin(),
                Press::Ok => {
                    if let Some(key) = PIN_KEYS.get(self.row * 3 + self.col) {
                        self.type_pin(key);
                    }
                }
                _ => self.keyboard_move(press, 3, 4, PIN_KEYS.len()),
            }
            return;
        }
        match (self.zone, press) {
            (_, Press::Back) if !self.trail.is_empty() => self.step_back(),
            // Back leaves the app here, as Android TV expects. Desktops have a window button.
            (_, Press::Back) if self.tv => self.leave_app(),
            (PEOPLE, Press::Left | Press::Right) => {
                step(&mut self.col, press == Press::Right, self.account.who.viewers.row_count());
            }
            (PEOPLE, Press::Down) => (self.zone, self.col) = (MANAGE, 0),
            (MANAGE, Press::Up) => (self.zone, self.col) = (PEOPLE, self.account.who.at),
            (MANAGE, Press::Ok) => self.go_to_account(),
            (PEOPLE, Press::Ok) => self.pick_profile(self.col),
            _ => {}
        }
    }

    pub fn pick_profile(&mut self, index: usize) {
        let Some(profile) = self.account.session.profiles.get(index).cloned() else { return };
        let same = profile.profile_index == self.account.session.profile;
        if profile.pin_enabled && (!same || self.account.who.unknown) {
            return self.ask_pin(index, &profile);
        }
        if same { self.enter_home() } else { self.use_profile(profile.profile_index) }
    }

    /// Opens Home. From the page it opens out of the person's orb.
    pub(super) fn enter_home(&mut self) {
        self.account.who.unknown = false;
        self.wait_for_person(false);
        self.ui(|ui| ui.set_out_of_logo(false));
        if self.screen != Screen::Who {
            return self.open_root(Screen::Home);
        }
        self.ui(|ui| ui.set_who_opens(true));
        self.open_root(Screen::Home);
        let takes = if self.store.data.settings.reduce_motion { FADES } else { OPENS };
        self.account.who.ends.start(slint::TimerMode::SingleShot, takes, || with(|app| app.end_who_opening()));
    }

    /// Any key ends it, and then does what it always does.
    pub fn end_who_opening(&mut self) {
        if self.account.who.ends.running() {
            self.account.who.ends.stop();
        }
        self.ui(|ui| ui.set_who_opens(false));
    }

    /// What belongs to whoever is watching is still on its way from the account.
    pub fn is_new_here(&self) -> bool {
        self.account.signed_in() && self.account.session.profile != 0 && self.account.last.is_none()
    }

    // A profile's PIN

    fn ask_pin(&mut self, index: usize, profile: &Profile) {
        self.account.who.direct = self.screen != Screen::Who;
        if self.account.who.direct {
            self.leave_a_step();
            self.open(Screen::Who);
        }
        self.light_up(index);
        self.account.pin = Some(profile.profile_index);
        self.typing_key = true;
        (self.zone, self.row, self.col) = (KEYS, 0, 0);
        self.ui(|ui| {
            ui.set_field_text("".into());
            ui.set_field_title(format!("PIN for {}", profile.name).into());
        });
        self.show_focus();
    }

    pub fn type_pin(&mut self, key: &str) -> bool {
        let typed = self.ui(|ui| ui.get_field_text().to_string()).unwrap_or_default();
        let next = match key {
            "Del" => typed.chars().take(typed.chars().count().saturating_sub(1)).collect(),
            digit if digit.len() == 1 && digit.as_bytes()[0].is_ascii_digit() && typed.len() < 4 => typed + digit,
            "OK" => typed,
            _ => return false,
        };
        let full = next.len() == 4;
        self.ui(|ui| ui.set_field_text(next.as_str().into()));
        let (Some(profile), Some(server)) = (self.account.pin, self.account.server.clone()) else { return true };
        if !full || key == "Del" {
            return true;
        }
        let mark = pin_mark(&self.account.session.email, profile, &next);
        self.spawn(async move {
            let answer = server.check_pin(profile, &next).await;
            post(move |app| app.pin_checked(profile, mark, answer));
        });
        true
    }

    fn pin_checked(&mut self, profile: i64, mark: String, answer: Result<Option<String>, Problem>) {
        if self.account.pin != Some(profile) {
            return;
        }
        let known = self.store.data.pin_marks.get(&profile);
        let same = self.account.session.profile == profile;
        let why = match answer {
            Ok(None) => {
                self.store.data.pin_marks.insert(profile, mark);
                self.store.save();
                None
            }
            Ok(Some(why)) => Some(why),
            // Without the server, only who was here last can go on.
            Err(Problem::Offline) if same && known == Some(&mark) => None,
            Err(Problem::Offline) if same && known.is_some() => Some("That PIN is wrong".into()),
            Err(problem) => Some(problem.to_string()),
        };
        let Some(why) = why else {
            self.stop_pin();
            return if same { self.enter_home() } else { self.use_profile(profile) };
        };
        self.sound(Sound::Error);
        self.ui(|ui| {
            ui.set_field_text("".into());
            ui.set_field_title(why.into());
            ui.set_who_wrong(ui.get_who_wrong() + 1);
        });
    }

    fn stop_pin(&mut self) {
        self.account.pin = None;
        self.typing_key = false;
        self.ui(|ui| ui.set_field_title("".into()));
    }

    fn close_pin(&mut self) {
        self.stop_pin();
        if std::mem::take(&mut self.account.who.direct) {
            return self.step_back();
        }
        (self.zone, self.row, self.col) = (PEOPLE, 0, self.account.who.at);
    }

    /// Changes who is watching. What the one before did is sent to the account first.
    pub(super) fn use_profile(&mut self, profile: i64) {
        if self.account.session.profile != 0 && self.store.data.synced.is_some() {
            self.account.after = Some(After::Profile(profile));
            if self.screen == Screen::Who {
                self.wait_for_person(true);
            } else {
                self.toast("One moment…");
            }
            return self.sync_now(false);
        }
        self.enter_profile(profile);
    }

    /// The server can't be reached, so everything stays as it was.
    pub(super) fn profile_failed(&mut self) {
        self.wait_for_person(false);
        self.toast("Can't change the profile without the Nuvio server. Try again later");
        if self.screen == Screen::Who {
            (self.zone, self.row, self.col) = (PEOPLE, 0, self.account.who.at);
            self.show_focus();
        }
    }

    // The orb in the corner

    /// Everybody right there under the orb, and the pages about them. Signed out it is the way to sign in.
    pub fn open_people_menu(&mut self) {
        if !self.account.signed_in() {
            return self.go_to_account();
        }
        if self.account.session.profile == 0 {
            return self.open_root(Screen::Who);
        }
        let here = self.account.session.profile;
        let mut people: Vec<(usize, &Profile)> = self.account.session.profiles.iter().enumerate().collect();
        // Who is watching is the orb that was pressed, so the others follow after it.
        people.sort_by_key(|(_, profile)| profile.profile_index != here);
        let order: Vec<i32> = people.iter().map(|(at, _)| *at as i32).collect();
        let mut rows: Vec<_> = people
            .into_iter()
            .map(|(at, profile)| (Pick::Profile(at), profile.name.clone(), profile.profile_index == here))
            .collect();
        for (screen, name) in
            [(Screen::Friends, "Friends"), (Screen::Account, "Manage profiles"), (Screen::Settings, "Settings")]
        {
            rows.push((Pick::Open(screen), name.to_owned(), false));
        }
        self.show_menu(rows, None, String::new(), 0.0, 0.0);
        self.ui(|ui| ui.set_menu_people(model(order)));
    }

    /// From the menu, on any screen.
    pub fn switch_profile(&mut self, index: usize) {
        let same = |profile: &Profile| profile.profile_index == self.account.session.profile;
        if self.account.session.profiles.get(index).is_some_and(|profile| !same(profile)) {
            self.pick_profile(index);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn people(count: i64) -> Vec<Profile> {
        (1..=count).map(|at| Profile { profile_index: at, ..Profile::default() }).collect()
    }

    #[test]
    fn asks_only_when_there_is_a_choice() {
        assert!(asks(&people(2), 1, false));
        assert!(!asks(&people(1), 1, false), "one person needs no question");
        assert!(asks(&people(1), 1, true), "unless they want it");
        assert!(asks(&people(1), 0, false), "or nobody was chosen yet");
        assert!(!asks(&[], 1, true), "nobody to choose from");
    }

    #[test]
    fn a_kept_pin_fits_one_profile_of_one_account() {
        let mark = pin_mark("a@example.com", 1, "1234");
        assert_eq!(mark, pin_mark("a@example.com", 1, "1234"));
        for other in [
            pin_mark("b@example.com", 1, "1234"),
            pin_mark("a@example.com", 2, "1234"),
            pin_mark("a@example.com", 1, "1235"),
        ] {
            assert_ne!(mark, other);
        }
    }
}
