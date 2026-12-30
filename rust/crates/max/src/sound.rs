//! The quiet sounds of the menus: a tap for every step, choice and way back. They come from `sounds/make.py`.
//!
//! What is heard follows from what a press has done, not from which screen it was on: the place of the focus before and
//! after it says whether anything moved. Nothing is heard over a film, a channel or music.

#[cfg_attr(target_os = "android", path = "sound/android.rs")]
mod speaker;

use std::sync::OnceLock;
use std::sync::mpsc::{Receiver, Sender, channel};
use std::time::{Duration, Instant};

use crate::Screen;
use crate::app::App;
use crate::input::Press;

/// Steps closer together than this would run into a buzz, so the ones between are left out.
const APART: Duration = Duration::from_millis(48);
/// A held button is a row of steps, and each of those is quieter than one alone. Any other sound isn't repeated in a row.
const ROW: Duration = Duration::from_millis(170);
const IN_A_ROW: f32 = 0.6;
/// A sound that comes this late belongs to nothing any more.
const LATE: Duration = Duration::from_millis(250);

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Sound {
    /// The focus went one place further. There are four of it, or a fast row of them would sound like a machine.
    Move,
    Choose,
    Back,
    On,
    Off,
    Error,
    Done,
}

impl Sound {
    /// A switch, or anything else that is there or not.
    pub fn switched(on: bool) -> Self {
        if on { Self::On } else { Self::Off }
    }
}

/// What a sound can follow from.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum By {
    Keys,
    Click,
    /// A key for one thing alone, or a click that can come to nothing: heard only when something came of it.
    Shortcut,
}

/// Where the focus went.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Moved {
    No,
    /// On the same page.
    Along,
    /// To another page, menu or list.
    Away,
}

/// Everything that moves when the focus does.
#[derive(Debug, Clone, Copy, PartialEq)]
struct Place {
    screen: Screen,
    at: (usize, usize, usize),
    guide: (i64, i64),
    dock: Option<usize>,
    menu: Option<usize>,
    sheet: bool,
    recap: bool,
    typing: bool,
    searching: bool,
    trail: usize,
}

impl Place {
    fn moved_from(&self, before: &Self) -> Moved {
        let page = |place: &Self| (place.screen, place.menu.is_some(), place.sheet, place.recap, place.trail);
        if self == before {
            Moved::No
        } else if page(self) == page(before) {
            Moved::Along
        } else {
            Moved::Away
        }
    }
}

#[derive(Default)]
pub struct Sounds {
    /// A press or a click is being answered.
    busy: bool,
    pressed: Option<Press>,
    shortcut: bool,
    /// What the answer sounds like, when the place alone doesn't tell. It can also be nothing.
    cue: Option<Option<Sound>>,
    last: Option<(Sound, Instant)>,
    stepped: Option<Instant>,
    take: usize,
}

impl Sounds {
    pub fn pressed(&mut self, press: Press) {
        self.pressed = Some(press);
    }

    pub fn shortcut(&mut self) {
        self.shortcut = true;
    }

    /// Whether this one is too close to the last, as when a switch is held or several things fail at once.
    fn crowds(&mut self, sound: Sound, now: Instant) -> bool {
        let crowds = self.last.is_some_and(|(last, at)| {
            now.duration_since(at) < if last == sound && sound != Sound::Move { ROW } else { APART }
        });
        if !crowds {
            self.last = Some((sound, now));
        }
        crowds
    }

    /// Which of the four steps comes next and how loud, or nothing when the last one was only just heard.
    fn step(&mut self, now: Instant) -> Option<(usize, f32)> {
        let since = self.stepped.map(|last| now.duration_since(last));
        if since.is_some_and(|since| since < APART) {
            return None;
        }
        self.stepped = Some(now);
        self.take = (self.take + 1) % 4;
        Some((self.take, if since.is_some_and(|since| since < ROW) { IN_A_ROW } else { 1.0 }))
    }
}

/// What is heard after a press or a click.
fn answer(by: By, press: Option<Press>, moved: Moved, cue: Option<Option<Sound>>) -> Option<Sound> {
    if let Some(cue) = cue {
        return cue;
    }
    match (by, press) {
        (By::Click, _) | (By::Keys, Some(Press::Ok)) => Some(Sound::Choose),
        _ if moved == Moved::No => None,
        (_, Some(Press::Back)) => Some(Sound::Back),
        (By::Shortcut, _) => Some(if moved == Moved::Along { Sound::Move } else { Sound::Choose }),
        (By::Keys, press) => press.map(|_| Sound::Move),
    }
}

impl App {
    fn whereabouts(&self) -> Place {
        Place {
            screen: self.screen,
            at: (self.zone, self.row, self.col),
            guide: self.live.view.place(),
            dock: self.dock_focused.then_some(self.dock_index),
            menu: self.menu.is_some().then_some(self.menu_row),
            sheet: self.sheet.is_some(),
            recap: self.recap_open,
            typing: self.typing_key,
            searching: !self.tv && self.ui(|ui| ui.get_searching()).unwrap_or(false),
            trail: self.trail.len(),
        }
    }

    /// Whether something plays that a sound would lie over.
    fn plays(&self) -> bool {
        let film = matches!(self.screen, Screen::Splash | Screen::Player | Screen::Wall | Screen::Site);
        film || (self.has_music() && !self.music.sound.paused)
    }

    /// Answers a press or a click with `action`, and with the sound of what it did.
    pub fn sounding<T>(&mut self, by: By, action: impl FnOnce(&mut Self) -> T) -> T {
        let (before, played) = (self.whereabouts(), self.plays());
        self.sounds.busy = true;
        (self.sounds.pressed, self.sounds.cue, self.sounds.shortcut) = (None, None, false);
        let done = action(self);
        self.sounds.busy = false;
        let (press, cue) = (self.sounds.pressed.take(), self.sounds.cue.take());
        if played {
            return done;
        }
        let by = if self.sounds.shortcut { By::Shortcut } else { by };
        let plays = self.plays();
        if let Some(sound) = answer(by, press, self.whereabouts().moved_from(&before), cue)
            && !(plays && self.for_a_receiver())
        {
            self.play_sound(sound);
        }
        if plays {
            self.make_way();
        }
        done
    }

    /// Whether a film's sound goes to a receiver as it is, which takes the loudspeaker for itself alone.
    fn for_a_receiver(&self) -> bool {
        self.store.data.settings.receiver
    }

    /// Something else is about to play. It gets the loudspeaker when the last tap has ended, or at once if it needs it alone.
    pub fn make_way(&self) {
        send(if self.for_a_receiver() { Order::Stop } else { Order::Rest });
    }

    /// What the press that is being answered sounds like. Without one, the sound of something that has just happened.
    pub fn sound(&mut self, sound: Sound) {
        if self.sounds.busy {
            self.sounds.cue = Some(Some(sound));
        } else if !self.plays() {
            self.play_sound(sound);
        }
    }

    /// The same, but only for a press that is being answered.
    pub fn cue(&mut self, sound: Sound) {
        if self.sounds.busy {
            self.sounds.cue = Some(Some(sound));
        }
    }

    /// The press that is being answered came to nothing.
    pub fn unheard(&mut self) {
        self.sounds.cue = Some(None);
    }

    /// Says what went wrong, and sounds like it.
    pub fn fail(&mut self, text: &str) {
        self.sound(Sound::Error);
        self.toast(text);
    }

    fn play_sound(&mut self, sound: Sound) {
        if !self.store.data.settings.ui_sounds {
            return;
        }
        let now = Instant::now();
        let (take, gain) = match sound {
            Sound::Move => match self.sounds.step(now) {
                Some(step) => step,
                None => return,
            },
            _ => (0, 1.0),
        };
        if self.sounds.crowds(sound, now) {
            return;
        }
        send(Order::Play(Play { sound, take, gain, asked: now }));
    }
}

/// A sound that is due.
#[derive(Debug, Clone, Copy)]
struct Play {
    sound: Sound,
    take: usize,
    gain: f32,
    asked: Instant,
}

impl Play {
    fn is_late(&self) -> bool {
        self.asked.elapsed() > LATE
    }
}

enum Order {
    #[cfg(target_os = "android")]
    Prepare,
    Play(Play),
    /// Let go of the loudspeaker as soon as it is quiet.
    Rest,
    /// Let go of it now.
    Stop,
    /// The loudspeaker is gone, or the system took it away.
    #[cfg(not(target_os = "android"))]
    Lost,
}

/// Android reads the files ahead, so that the first press is heard too.
pub fn prepare() {
    #[cfg(target_os = "android")]
    send(Order::Prepare);
}

/// Hands it to a thread of its own, so that neither opening the loudspeaker nor a slow one holds up the drawing. The
/// thread begins with the first sound.
fn send(order: Order) {
    static THREAD: OnceLock<Option<Sender<Order>>> = OnceLock::new();
    if matches!(order, Order::Rest | Order::Stop) && THREAD.get().is_none() {
        return;
    }
    // Tests press many keys, and nobody listens to them.
    if cfg!(test) {
        return;
    }
    let thread = THREAD.get_or_init(|| {
        let (orders, due) = channel::<Order>();
        let started = std::thread::Builder::new().name("sounds".into()).spawn(move || listen(due));
        started.ok().map(|_| orders)
    });
    if let Some(orders) = thread {
        let _ = orders.send(order);
    }
}

fn listen(due: Receiver<Order>) {
    speaker::Speaker::default().follow(&due);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_press_sounds_like_what_it_did() {
        let keys = |press, moved, cue: Option<Sound>| {
            answer(By::Keys, Some(press), if moved { Moved::Along } else { Moved::No }, cue.map(Some))
        };
        assert_eq!(keys(Press::Left, true, None), Some(Sound::Move));
        assert_eq!(keys(Press::Left, false, None), None, "the end of a row is silent");
        assert_eq!(keys(Press::Left, false, Some(Sound::On)), Some(Sound::On));
        assert_eq!(keys(Press::Ok, true, None), Some(Sound::Choose));
        assert_eq!(keys(Press::Ok, false, Some(Sound::Off)), Some(Sound::Off));
        assert_eq!(keys(Press::Back, true, None), Some(Sound::Back));
        assert_eq!(keys(Press::Back, false, None), None);
        assert_eq!(answer(By::Keys, None, Moved::Along, None), None, "typing is silent");
        assert_eq!(answer(By::Keys, None, Moved::No, Some(Some(Sound::Error))), Some(Sound::Error));
        assert_eq!(answer(By::Click, None, Moved::No, None), Some(Sound::Choose));
        assert_eq!(answer(By::Click, None, Moved::No, Some(None)), None, "a click on nothing");
        assert_eq!(answer(By::Shortcut, None, Moved::No, None), None);
        assert_eq!(answer(By::Shortcut, None, Moved::Along, None), Some(Sound::Move));
        assert_eq!(answer(By::Shortcut, None, Moved::Away, None), Some(Sound::Choose));
        assert_eq!(answer(By::Shortcut, Some(Press::Back), Moved::Away, None), Some(Sound::Back));
    }

    #[test]
    fn the_same_one_is_not_repeated_in_a_row() {
        let mut sounds = Sounds::default();
        let start = Instant::now();
        let at = |ms| start + Duration::from_millis(ms);
        let heard: Vec<_> = (0..30).filter(|key| !sounds.crowds(Sound::On, at(key * 33))).collect();
        assert!(heard.len() <= 6, "a switch that is held for a second: {heard:?}");
        assert!(sounds.crowds(Sound::Error, at(24 * 33 + 20)));
        assert!(!sounds.crowds(Sound::Error, at(24 * 33 + 60)), "what follows a press soon after is heard");
    }

    #[test]
    fn a_held_button_neither_buzzes_nor_shouts() {
        let mut sounds = Sounds::default();
        let start = Instant::now();
        let steps: Vec<_> = (0..60).filter_map(|at| sounds.step(start + Duration::from_millis(at * 16))).collect();
        assert_eq!(steps[0].1, 1.0);
        assert!(steps[1..].iter().all(|step| step.1 == IN_A_ROW));
        // A second of it, at the pace of a screen, is at most twenty taps.
        assert!((15..=20).contains(&steps.len()), "{}", steps.len());
        assert!(steps.windows(2).all(|two| two[0].0 != two[1].0));
        assert_eq!(sounds.step(start + Duration::from_secs(3)).map(|step| step.1), Some(1.0));
    }
}
