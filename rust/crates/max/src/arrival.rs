//! From the first frame to the first page. The logo waits until the app knows where to go, and Home loads behind it. Then
//! the people roll out of it, or it opens like a lens into Home.

use std::time::{Duration, Instant};

use slint::{ComponentHandle, Timer, TimerMode};

use crate::app::{App, Place, with};
use crate::{Opens, Screen};

/// Whoever waits no longer than this sees no light behind the logo.
const DARK: Duration = Duration::from_millis(150);
/// The logo stands still this long before it breathes and light passes over it.
const STILL: Duration = Duration::from_millis(500);
/// The orbs are painted in a moment, and until then they are flat.
const PAINTS: Duration = Duration::from_millis(300);
/// After this long it says "Still opening".
const LONG: Duration = Duration::from_secs(3);
/// After this long the page opens as it is, and says itself what it waits for.
const TOO_LONG: Duration = Duration::from_secs(12);
/// How soon the logo says that there is no network, and how often it tries again.
const OFFLINE: Duration = Duration::from_millis(1200);
const AGAIN: Duration = Duration::from_secs(5);
/// The page's first frames take long. They are drawn behind the logo, so that the movement doesn't stutter.
const BEHIND: u8 = 2;
/// How long the movements in arrival.slint and who.slint take.
const MOVES: Duration = Duration::from_millis(900);
const FADES: Duration = Duration::from_millis(260);
/// A window that isn't drawn, such as a hidden one, goes on after this.
const HIDDEN: Duration = Duration::from_secs(2);
/// The part of Home that fills the first view, whose pictures are read while the logo is there.
const ROWS: usize = 3;
const CARDS: usize = 9;

#[derive(Default)]
pub struct Arrival {
    /// When the first frame was there.
    began: Option<Instant>,
    beat: Timer,
    /// What the logo is about to do, and how many frames of the page were drawn behind it.
    goes: Option<Opens>,
    drawn: u8,
    ends: Timer,
    /// There was no network, and when it was last tried.
    offline: Option<Instant>,
    /// Somebody else opens the first page, such as a link.
    pub taken: bool,
}

/// What Home has to show from the add-ons.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Rows {
    /// Something is there.
    Some,
    /// They haven't all answered.
    Loading,
    /// All have answered, and there is nothing.
    None,
    /// None could be reached.
    Unreached,
}

/// `counts` has the number of titles of each row, or nothing while it loads.
fn rows(counts: impl Iterator<Item = Option<usize>> + Clone, unreached: usize) -> Rows {
    if counts.clone().flatten().any(|count| count > 0) {
        return Rows::Some;
    }
    match counts.clone().count() {
        _ if counts.clone().any(|count| count.is_none()) => Rows::Loading,
        all if all > 0 && unreached >= all => Rows::Unreached,
        _ => Rows::None,
    }
}

impl App {
    /// Reads the pictures that Home is going to show first.
    pub fn warm_up_home(&mut self) {
        let shelves = self.rows().into_iter().filter(|shelf| !shelf.items.is_empty()).take(ROWS);
        let wanted: Vec<_> = shelves
            .flat_map(|shelf| {
                let shape = shelf.shape;
                shelf.items.into_iter().take(CARDS).filter_map(move |item| Some((item.art(shape)?, shape)))
            })
            .collect();
        for key in wanted {
            self.picture(key, Place::Nowhere, true);
        }
    }

    /// At the start of the app.
    pub fn open_soon(&mut self) {
        self.arrival.ends.start(TimerMode::SingleShot, HIDDEN, || {
            with(|app| {
                if app.arrival.began.is_none() && !app.arrival.taken {
                    app.open_first();
                    app.end_start();
                }
            });
        });
    }

    /// A frame with the logo on it is on the screen.
    pub fn start_drawn(&mut self) {
        if self.arrival.taken || self.ui(|ui| ui.get_start()) != Some(Opens::Waits) {
            return;
        }
        if self.arrival.began.is_none() {
            self.arrival.began = Some(Instant::now());
            self.arrival.ends.stop();
            self.arrival.beat.start(TimerMode::Repeated, Duration::from_millis(16), || with(App::look_if_ready));
            return self.look_if_ready();
        }
        if self.arrival.goes.is_some() {
            self.arrival.drawn += 1;
            if self.arrival.drawn >= BEHIND {
                self.logo_goes();
            } else if let Some(window) = self.window.upgrade() {
                window.window().request_redraw();
            }
        }
    }

    fn look_if_ready(&mut self) {
        let Some(began) = self.arrival.began else { return };
        if self.screen != Screen::Splash {
            // Something else opened a page.
            return self.end_start();
        }
        let waited = began.elapsed();
        let offline = self.arrival.offline.is_some();
        if self.is_ready(waited) || (waited > TOO_LONG && !offline) {
            return self.open_first();
        }
        if !self.store.data.settings.reduce_motion {
            self.ui(|ui| {
                ui.set_mark_lit(waited >= DARK);
                ui.set_mark_lives(waited >= STILL);
            });
        }
        self.ui(|ui| ui.set_start_slow(waited >= LONG));
        match self.arrival.offline {
            None if waited >= OFFLINE && self.rows_there() == Rows::Unreached => {
                let films = self.downloads.any_done();
                self.arrival.offline = Some(Instant::now());
                self.ui(|ui| {
                    ui.set_start_films(films);
                    ui.set_start_offline(true);
                });
            }
            Some(tried) if tried.elapsed() > AGAIN && self.rows_there() != Rows::Loading => self.try_network(),
            _ => {}
        }
    }

    fn try_network(&mut self) {
        self.arrival.offline = Some(Instant::now());
        self.reload_sources();
    }

    /// Whether the first page has its shapes. It never waits for pictures.
    fn is_ready(&self, waited: Duration) -> bool {
        if self.asks_who() {
            return waited > PAINTS || self.people_are_painted();
        }
        if self.is_welcome() || !self.store.data.continue_watching().is_empty() {
            return true;
        }
        match self.rows_there() {
            Rows::Some => true,
            Rows::Loading | Rows::Unreached => false,
            // What a new device gets from the account is still on its way.
            Rows::None => !self.is_new_here() || self.has_no_sync(),
        }
    }

    fn rows_there(&self) -> Rows {
        rows(self.catalogs.iter().map(|(_, titles)| titles.as_ref().map(Vec::len)), self.unreached)
    }

    fn is_welcome(&self) -> bool {
        self.store.data.addons.is_empty() && self.account_email().is_none()
    }

    /// Opens the first page behind the logo.
    fn open_first(&mut self) {
        self.arrival.beat.stop();
        let (screen, goes) = if self.asks_who() {
            (Screen::Who, Opens::People)
        } else if self.is_welcome() {
            (Screen::Welcome, Opens::Fades)
        } else {
            (Screen::Home, Opens::Lens)
        };
        let still = self.store.data.settings.reduce_motion || crate::effort::is_slow();
        self.arrival.goes = Some(if still { Opens::Fades } else { goes });
        self.ui(|ui| ui.set_out_of_logo(goes == Opens::People && !still));
        self.open(screen);
        if let Some(window) = self.window.upgrade() {
            window.window().request_redraw();
        }
        self.arrival.ends.start(TimerMode::SingleShot, HIDDEN, || with(App::end_start));
    }

    fn logo_goes(&mut self) {
        let Some(goes) = self.arrival.goes.take() else { return };
        self.ui(|ui| ui.set_start(goes));
        let takes = if goes == Opens::Fades { FADES } else { MOVES };
        self.arrival.ends.start(TimerMode::SingleShot, takes, || with(App::end_start));
    }

    /// The first page is all there. A key gets here early, unless the logo still waits.
    pub fn end_start(&mut self) {
        if self.screen == Screen::Splash || self.ui(|ui| ui.get_start()) == Some(Opens::Done) {
            return;
        }
        self.arrival.beat.stop();
        self.arrival.ends.stop();
        self.arrival.goes = None;
        self.ui(|ui| {
            ui.set_start(Opens::Done);
            ui.set_mark_lives(false);
        });
    }

    /// The keys while the logo waits. Only without a network there is something to choose.
    pub fn start_press(&mut self, press: crate::input::Press) {
        use crate::input::Press;
        let films = self.ui(|ui| ui.get_start_films()).unwrap_or(false);
        match press {
            Press::Back if self.tv => self.leave_app(),
            _ if self.arrival.offline.is_none() => {}
            Press::Left | Press::Right if films => self.col = usize::from(press == Press::Right),
            Press::Ok if films && self.col == 0 => {
                self.open_root(Screen::Downloads);
                self.end_start();
            }
            Press::Ok => self.try_network(),
            _ => {}
        }
        self.show_focus();
    }
}

#[cfg(test)]
mod tests {
    use super::{Rows, rows};

    #[test]
    fn opens_home_once_a_row_has_its_shapes() {
        let say = |counts: &[Option<usize>], unreached| rows(counts.iter().copied(), unreached);
        assert_eq!(say(&[None, Some(12)], 0), Rows::Some, "one row is enough");
        assert_eq!(say(&[None, Some(0)], 1), Rows::Loading);
        assert_eq!(say(&[Some(0), Some(0)], 1), Rows::None, "one add-on answered, so there is a network");
        assert_eq!(say(&[Some(0), Some(0)], 2), Rows::Unreached);
        assert_eq!(say(&[Some(9), Some(0)], 2), Rows::Some, "what was kept from last time is shown");
        assert_eq!(say(&[], 0), Rows::None, "nothing to wait for");
    }
}
