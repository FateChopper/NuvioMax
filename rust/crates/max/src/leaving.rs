//! What goes away fades over what comes. A page, a menu, a line or a theme that is over is gone at once for Slint, so the last
//! picture that showed it stays for a moment and gets fainter. What is under it answers to every key from the start.

use std::ffi::{CStr, c_int, c_void};
use std::time::{Duration, Instant};

use slint::{
    BorrowedOpenGLTextureBuilder, BorrowedOpenGLTextureOrigin, Color, ComponentHandle, Model, Timer, TimerMode,
};

use crate::boot::gl;
use crate::{Layout, Look, MainWindow, Opens, Screen, Tunes, Ui, effort};

/// It takes about half as long as arriving.
const PAGE: Duration = Duration::from_millis(150);
/// Every colour changes, so that needs a little longer.
const THEME: Duration = Duration::from_millis(340);
const CALM: Duration = Duration::from_millis(100);

/// The window has kept its size for so long that nobody is pulling at it any more.
const SETTLED: Duration = Duration::from_millis(250);

/// How often a TV at rest keeps its picture again, for posters that have come in since. It is longer than things count as
/// moving after a key.
const AGAIN: Duration = Duration::from_millis(500);

const TEXTURE: u32 = 0x0DE1;
const RGB: u32 = 0x1907;

gl! {
    gen_textures = c"glGenTextures"(c_int, *mut u32);
    delete_textures = c"glDeleteTextures"(c_int, *const u32);
    bind_texture = c"glBindTexture"(u32, u32);
    active_texture = c"glActiveTexture"(u32);
    texture_parameter = c"glTexParameteri"(u32, u32, c_int);
    texture_image = c"glTexImage2D"(u32, c_int, c_int, c_int, c_int, c_int, u32, u32, *const c_void);
    copy_texture = c"glCopyTexSubImage2D"(u32, c_int, c_int, c_int, c_int, c_int, c_int, c_int);
}

/// What can go away as a whole.
#[derive(Clone, Copy, Debug, PartialEq)]
struct Shown {
    screen: Screen,
    guide: bool,
    /// The lines of the open menu, none while it is closed.
    menu: usize,
    asks: bool,
    recap: bool,
    /// See `inside`.
    inside: [usize; 3],
    theme: (Color, Color, Layout),
}

impl Shown {
    fn of(window: &MainWindow) -> Self {
        let (ui, look) = (window.global::<Ui>(), window.global::<Look>());
        Self {
            screen: ui.get_screen(),
            guide: ui.get_guide_open(),
            menu: ui.get_menu().row_count(),
            asks: !ui.get_field_title().is_empty(),
            recap: ui.get_recap().row_count() > 0,
            inside: inside(window),
            theme: (look.get_background(), look.get_accent(), look.get_layout()),
        }
    }

    /// How long this stays in sight when `next` takes its place. What only opens has a movement of its own.
    fn stays(self, next: Self) -> Option<Duration> {
        // The opening and the profiles go away in their own way.
        if [self.screen, next.screen].iter().any(|screen| matches!(screen, Screen::Splash | Screen::Who)) {
            return None;
        }
        if self.theme != next.theme {
            return Some(THEME);
        }
        let closed = self.menu > 0 && self.menu != next.menu || self.asks && !next.asks || self.recap && !next.recap;
        (self.screen != next.screen || self.guide != next.guide || self.inside != next.inside || closed).then_some(PAGE)
    }
}

/// What the open page shows: its tab or part, and how many lines a list has that people change themselves. Of a list that
/// grows while someone scrolls it only counts whether it is empty. What other pages hold can change at any time and
/// isn't seen, so it isn't in here.
fn inside(window: &MainWindow) -> [usize; 3] {
    let (ui, tunes) = (window.global::<Ui>(), window.global::<Tunes>());
    let filled = |rows: usize| rows.min(1);
    match ui.get_screen() {
        Screen::Settings => [ui.get_section() as usize, ui.get_settings().row_count(), 0],
        Screen::Search | Screen::Library | Screen::Folder => {
            [ui.get_grid_tab() as usize, filled(ui.get_grid().row_count()), 0]
        }
        Screen::Live => {
            [ui.get_live_page() as usize, filled(ui.get_live_cards().row_count()), filled(ui.get_live_headline().len())]
        }
        Screen::Music => [tunes.get_tab() as usize, tunes.get_page().into(), filled(tunes.get_rows().row_count())],
        Screen::Addons => [ui.get_addons().row_count(), 0, 0],
        Screen::Downloads => [ui.get_downloads().row_count(), 0, 0],
        Screen::Account => [ui.get_profiles().row_count(), 0, 0],
        Screen::Friends => [ui.get_people().row_count(), 0, 0],
        _ => [0; 3],
    }
}

/// How much of it is left after this share of its time.
fn left(share: f32) -> f32 {
    let rest = 1.0 - share.clamp(0.0, 1.0);
    rest * rest
}

struct Pictures {
    gl: Gl,
    size: (i32, i32),
    /// One keeps every new frame while the other one fades.
    both: [u32; 2],
    newer: usize,
    /// The newer one holds the frame before this one.
    ready: bool,
}

impl Pictures {
    fn new(gl: Gl, size: (i32, i32)) -> Self {
        let mut both = [0; 2];
        // SAFETY: the context is current, and there is room for both.
        unsafe {
            (gl.gen_textures)(2, both.as_mut_ptr());
            for id in both {
                (gl.bind_texture)(TEXTURE, id);
                for (name, value) in [(0x2801, 0x2601), (0x2800, 0x2601), (0x2802, 0x812F), (0x2803, 0x812F)] {
                    (gl.texture_parameter)(TEXTURE, name, value);
                }
                (gl.texture_image)(TEXTURE, 0, RGB as c_int, size.0, size.1, 0, RGB, 0x1401, std::ptr::null());
            }
            (gl.bind_texture)(TEXTURE, 0);
        }
        Self { gl, size, both, newer: 0, ready: false }
    }

    fn keep(&mut self) {
        // SAFETY: the context is current, and the picture is as large as the window.
        unsafe {
            (self.gl.active_texture)(0x84C0);
            (self.gl.bind_texture)(TEXTURE, self.both[self.newer]);
            (self.gl.copy_texture)(TEXTURE, 0, 0, 0, 0, 0, self.size.0, self.size.1);
            (self.gl.bind_texture)(TEXTURE, 0);
        }
        self.ready = true;
    }

    fn free(self) {
        // SAFETY: the context is current, and the window doesn't show them any more.
        unsafe { (self.gl.delete_textures)(2, self.both.as_ptr()) };
    }
}

/// Whether the navigation has it, where in it, the zone, row and column of the page, and the line of a menu that is open.
type Focus = (bool, [i32; 5]);

#[derive(Default)]
pub struct Leaving {
    pictures: Option<Pictures>,
    before: Option<Shown>,
    goes: Option<Goes>,
    /// When a TV last kept its picture, and what had the focus.
    kept: Option<(Instant, Focus)>,
    /// Asks for a frame to keep.
    again: Timer,
    /// The size of the window, and since when.
    size: Option<((i32, i32), Instant)>,
}

/// Something that fades.
struct Goes {
    /// The first frame of a new page takes longest. The time starts after it, or a slow card would show only a cut.
    began: Option<Instant>,
    takes: Duration,
}

impl Goes {
    fn share(&self) -> f32 {
        self.began.map_or(1.0, |began| left(began.elapsed().as_secs_f32() / self.takes.as_secs_f32()))
    }
}

impl Leaving {
    /// Before a frame: sees whether something has gone since the last one.
    pub fn before(&mut self, window: &MainWindow) {
        let ui = window.global::<Ui>();
        let now = Shown::of(window);
        let gone = self.before.replace(now).and_then(|before| before.stays(now));
        let size = window.window().size();
        let size = (size.width as i32, size.height as i32);
        if self.size.is_none_or(|(before, _)| before != size) {
            self.size = Some((size, Instant::now()));
        }
        if self.pictures.as_ref().is_some_and(|pictures| pictures.size != size) {
            self.end(window);
        }
        if let Some(takes) = gone
            && let Some(pictures) = self.pictures.as_mut().filter(|pictures| pictures.ready)
            && let Some(id) = std::num::NonZeroU32::new(pictures.both[pictures.newer])
        {
            (pictures.newer, pictures.ready) = (1 - pictures.newer, false);
            // SAFETY: it lives as long as the context, or until `end` takes it out of the window.
            let picture = unsafe {
                BorrowedOpenGLTextureBuilder::new_gl_2d_rgba_texture(id, (size.0 as u32, size.1 as u32).into())
            };
            ui.set_leaving(picture.origin(BorrowedOpenGLTextureOrigin::BottomLeft).build());
            let takes = if ui.get_reduce_motion() { CALM } else { takes };
            self.goes = Some(Goes { began: None, takes });
        }
        let share = self.goes.as_ref().map_or(0.0, Goes::share);
        if share <= 0.0 {
            self.goes = None;
        }
        if ui.get_leaving_share() != share {
            ui.set_leaving_share(share);
        }
    }

    /// After a frame: keeps it for the case that something in it goes. True while something still fades.
    pub fn after(&mut self, window: &MainWindow, loader: &dyn Fn(&CStr) -> *const c_void) -> bool {
        let ui = window.global::<Ui>();
        // Films need the graphics card for themselves, and a slow one has no time for this.
        let wanted = effort::now().bounce
            && ui.get_start() == Opens::Done
            && !matches!(ui.get_screen(), Screen::Splash | Screen::Who | Screen::Player | Screen::Wall | Screen::Site);
        if let Some(goes) = &mut self.goes {
            goes.began.get_or_insert_with(Instant::now);
        }
        let mut settling = false;
        if wanted {
            if self.pictures.is_none()
                && let Some((size, since)) = self.size
            {
                settling = since.elapsed() < SETTLED;
                if !settling {
                    self.pictures = Gl::read(loader).map(|gl| Pictures::new(gl, size));
                }
            }
            if let Some(pictures) = &mut self.pictures {
                let focus = (
                    ui.get_dock_focused(),
                    [ui.get_dock_index(), ui.get_zone(), ui.get_row(), ui.get_col(), ui.get_menu_row()],
                );
                let mut kept_now = false;
                if !ui.get_tv() {
                    pictures.keep();
                    kept_now = true;
                } else if effort::is_moving() {
                    // A copy in every frame could make a TV late while something moves. The last one does while OK is
                    // held, but not once the focus is somewhere else.
                    pictures.ready &= self.kept.is_some_and(|(_, before)| before == focus);
                } else if !pictures.ready || self.kept.is_none_or(|(kept, _)| kept.elapsed() >= AGAIN) {
                    pictures.keep();
                    self.kept = Some((Instant::now(), focus));
                    kept_now = true;
                }
                // With a background that stands still nothing else would ask for the frame at rest that is kept.
                if kept_now {
                    self.again.stop();
                } else if !self.again.running() {
                    let window = window.as_weak();
                    self.again.start(TimerMode::SingleShot, AGAIN, move || {
                        if let Some(window) = window.upgrade() {
                            window.window().request_redraw();
                        }
                    });
                }
            }
        } else if self.goes.is_none() {
            // Two pictures of a large screen are a lot of memory, and films need it.
            if self.pictures.is_some() {
                self.end(window);
            }
        } else if let Some(pictures) = &mut self.pictures {
            pictures.ready = false;
        }
        let more = settling || self.goes.is_some();
        if more {
            window.window().request_redraw();
        }
        more
    }

    /// Frees everything, while the window's context is current.
    pub fn end(&mut self, window: &MainWindow) {
        self.goes = None;
        let ui = window.global::<Ui>();
        ui.set_leaving_share(0.0);
        ui.set_leaving(slint::Image::default());
        if let Some(pictures) = self.pictures.take() {
            pictures.free();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn home() -> Shown {
        let dark = Color::from_rgb_u8(10, 9, 17);
        Shown {
            screen: Screen::Home,
            guide: false,
            menu: 0,
            asks: false,
            recap: false,
            inside: [0; 3],
            theme: (dark, dark, Layout::Shelves),
        }
    }

    #[test]
    fn what_closes_stays_for_a_moment_and_what_opens_does_not() {
        let menu = Shown { menu: 3, ..home() };
        assert_eq!([home().stays(home()), home().stays(menu), menu.stays(home())], [None, None, Some(PAGE)]);
        assert_eq!(home().stays(Shown { screen: Screen::Details, ..home() }), Some(PAGE));
        // The next page of a menu takes the place of the one before.
        assert_eq!(menu.stays(Shown { menu: 5, ..home() }), Some(PAGE));
        // Choosing something in a menu can close it and open a page at once.
        assert_eq!(menu.stays(Shown { screen: Screen::Player, ..home() }), Some(PAGE));
    }

    #[test]
    fn another_tab_and_a_line_less_are_seen() {
        let two = Shown { inside: [2; 3], ..home() };
        assert_eq!([home().stays(two), two.stays(home()), two.stays(two)], [Some(PAGE), Some(PAGE), None]);
    }

    #[test]
    fn a_theme_flows_into_the_next() {
        let other = Shown { theme: (Color::from_rgb_u8(255, 255, 255), home().theme.1, Layout::Row), ..home() };
        assert_eq!(home().stays(other), Some(THEME));
    }

    #[test]
    fn the_opening_and_the_profiles_have_their_own_way() {
        for screen in [Screen::Splash, Screen::Who] {
            let page = Shown { screen, ..home() };
            assert_eq!([page.stays(home()), home().stays(page)], [None, None]);
        }
    }

    #[test]
    fn the_time_starts_after_the_first_frame() {
        let mut goes = Goes { began: None, takes: PAGE };
        assert_eq!(goes.share(), 1.0);
        goes.began = Instant::now().checked_sub(PAGE * 2);
        assert_eq!(goes.share(), 0.0);
    }

    #[test]
    #[ignore = "needs a display"]
    fn only_the_open_page_counts() {
        let window = MainWindow::new().unwrap();
        let ui = window.global::<Ui>();
        ui.set_screen(Screen::Home);
        let home = Shown::of(&window);
        ui.set_profiles(vec![crate::Card::default(); 2].as_slice().into());
        ui.set_section(3);
        ui.set_grid(vec![crate::Card::default()].as_slice().into());
        assert_eq!(home.stays(Shown::of(&window)), None);
        ui.set_screen(Screen::Account);
        let account = Shown::of(&window);
        ui.set_profiles(vec![crate::Card::default(); 3].as_slice().into());
        assert_eq!(account.stays(Shown::of(&window)), Some(PAGE));
    }

    #[test]
    fn it_gets_fainter_until_nothing_is_left() {
        let steps = [0.0, 0.25, 0.5, 0.75, 1.0, 3.0].map(left);
        assert!(steps.windows(2).all(|two| two[0] >= two[1]));
        assert_eq!((steps[0], steps[4], steps[5]), (1.0, 0.0, 0.0));
    }
}
