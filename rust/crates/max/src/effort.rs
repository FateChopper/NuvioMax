//! How much the graphics card is asked for, so that every picture is ready when the screen wants the next one.
//!
//! The moving background and the light on it are heavy, and what a card manages is only known by watching it. At every
//! level each frame costs the same: work that comes only now and then makes some frames longer than others, and that
//! is what the eye sees as stutter. So a card that is late does less in all of its frames, and never the same in fewer.

use std::cell::{Cell, RefCell};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

/// What is drawn behind the pages.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Effort {
    /// Near parts of the art move further than far ones. Without it all of it glides as one.
    pub depth: bool,
    /// The background goes on moving while someone moves about. Without it it waits until the page has come to rest.
    pub roams: bool,
    /// The page mirrors its posters, and they throw shadows.
    pub polish: bool,
    /// Posters shine on the page.
    pub bounce: bool,
    /// Glass is traced ray by ray.
    pub rays: bool,
    /// At rest the background follows the screen's pace. Without it the app's slower clock asks for its frames.
    pub every: bool,
}

const LEVELS: [Effort; 6] = {
    let all = Effort { depth: true, roams: true, polish: true, bounce: true, rays: true, every: true };
    let flat = Effort { depth: false, ..all };
    let patient = Effort { roams: false, polish: false, ..flat };
    let dim = Effort { bounce: false, ..patient };
    let plain = Effort { rays: false, ..dim };
    [all, flat, patient, dim, plain, Effort { every: false, ..plain }]
};
const LAST: usize = LEVELS.len() - 1;
/// A TV begins here, so that its first seconds are smooth. The light of posters, which takes the most, comes after them.
const TV: usize = 3;
/// From here on nothing more should move.
const SLOW: usize = 2;

/// Until the screen's own pace is known, in milliseconds.
const USUAL: f32 = 1000.0 / 60.0;
/// A frame that takes this many times the screen's own pace has missed its turn.
const LATE: f32 = 1.5;
/// Longer pauses are rests, not slow frames.
const REST: f32 = 250.0;
/// The first pictures of a window go to loading.
const FIRST: u32 = 60;
/// Frames that are judged together, and how many of them may be late. One new background shouldn't count.
const GROUP: u32 = 60;
const BAD: u32 = 6;
/// Three late ones a second are plain to see on a TV, and one that is always a little late would never get past them.
const BAD_ON_TV: u32 = 3;
/// How often even the least has to be too much before a fast screen gets every other picture, because that stays.
const PLEAS: u32 = 3;
/// So many late ones that one level less won't do.
const HOPELESS: u32 = 40;
/// How many groups one bad one is remembered. A second one in that time, but not the very next, means that it is too much
/// and not just a busy moment.
const REMEMBERED: u32 = 10;
/// Groups without a late frame, after which a card may try more, and the most of them after trials that failed.
const GOOD_GROUPS: u32 = 10;
const MOST_GROUPS: u32 = 3600;
/// How much longer it waits after a trial that was too much. On a TV each one can be seen from the sofa.
const LONGER: u32 = 4;
const LONGER_ON_TV: u32 = 16;
/// How long after a key or a movement of the mouse things are on their way.
const HANDS_ON: Duration = Duration::from_millis(450);

/// What is known about a card.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Known {
    level: usize,
    /// How many groups have to be good before it tries more. Longer after each time that was too much, but it never ends,
    /// because a busy moment can look like a slow card.
    wait: u32,
    /// Even the least was too much for a fast screen, so every other of its pictures has to do.
    halved: bool,
}

#[derive(Debug)]
struct Governor {
    known: Known,
    /// How many late frames make a group bad.
    allowed: u32,
    /// How many times longer it waits after a trial that failed.
    longer: u32,
    /// It does more than before and has to show that it can.
    trying: bool,
    /// How long the screen shows one picture, in milliseconds.
    pace: f32,
    first: u32,
    seen: u32,
    late: u32,
    good: u32,
    /// How many groups ago a bad one was.
    bad: Option<u32>,
    /// How often the least was too much, with no good group in between.
    pleas: u32,
}

impl Governor {
    fn new(known: Option<Known>, tv: bool) -> Self {
        let fresh = Known { level: if tv { TV } else { 0 }, wait: GOOD_GROUPS, halved: false };
        Self {
            known: known.unwrap_or(fresh),
            allowed: if tv { BAD_ON_TV } else { BAD },
            longer: if tv { LONGER_ON_TV } else { LONGER },
            trying: false,
            pace: USUAL,
            first: FIRST,
            seen: 0,
            late: 0,
            good: 0,
            bad: None,
            pleas: 0,
        }
    }

    /// The window is new or the screen changes its pace. What is slow now says nothing about the card.
    fn start_again(&mut self) {
        (self.first, self.seen, self.late, self.bad) = (FIRST, 0, 0, None);
    }

    fn aim(&self) -> f32 {
        if self.known.halved { self.pace.max(USUAL * 0.9) } else { self.pace }
    }

    /// Takes in how long the last frame took, in milliseconds. True when that changed what is known.
    fn took(&mut self, milliseconds: f32) -> bool {
        if milliseconds > REST {
            return false;
        }
        if self.first > 0 {
            self.first -= 1;
            return false;
        }
        self.seen += 1;
        self.late += u32::from(milliseconds > self.aim() * LATE);
        if self.seen < GROUP {
            return false;
        }
        let late = std::mem::take(&mut self.late);
        self.seen = 0;
        if late >= self.allowed { self.bad_group(late) } else { self.good_group(late == 0) }
    }

    fn good_group(&mut self, clean: bool) -> bool {
        self.bad = self.bad.map(|ago| ago + 1).filter(|ago| *ago < REMEMBERED);
        self.good = if clean { self.good + 1 } else { 0 };
        if clean {
            self.pleas = 0;
        }
        let managed = self.trying && self.good >= GOOD_GROUPS;
        if managed {
            self.trying = false;
        }
        if self.good >= self.known.wait && self.known.level > 0 {
            (self.known.level, self.good, self.trying) = (self.known.level - 1, 0, true);
        }
        managed
    }

    fn bad_group(&mut self, late: u32) -> bool {
        self.good = 0;
        if std::mem::take(&mut self.trying) {
            self.known.level += 1;
            self.known.wait = (self.known.wait * self.longer).min(MOST_GROUPS);
            return true;
        }
        match self.bad {
            Some(1..) => self.less(late),
            ago => {
                self.bad = Some(ago.map_or(0, |ago| ago + 1));
                false
            }
        }
    }

    fn less(&mut self, late: u32) -> bool {
        let steps = if late >= HOPELESS { 2 } else { 1 };
        self.bad = None;
        if self.known.level < LAST {
            self.known.level = (self.known.level + steps).min(LAST);
            self.known.wait = (self.known.wait * 2).min(MOST_GROUPS);
        } else if !self.known.halved && self.pace < USUAL * 0.9 {
            // A few late ones can be work that comes only now and then.
            self.pleas += u32::from(late >= BAD);
            if self.pleas < PLEAS {
                return false;
            }
            (self.known.halved, self.known.level) = (true, TV);
        } else {
            return false;
        }
        true
    }
}

/// What this card managed the last time, so that a slow one doesn't have to be found out at every start.
struct Memory(PathBuf);

impl Memory {
    const VERSION: &str = env!("CARGO_PKG_VERSION");

    /// Nothing after an update, which can have made things lighter.
    fn read(&self) -> Option<Known> {
        let text = std::fs::read_to_string(&self.0).ok()?;
        let mut words = text.split_whitespace();
        let version = words.next()?;
        let level = words.next()?.parse().ok().filter(|level| *level <= LAST)?;
        let wait = words.next()?.parse::<u32>().ok()?.clamp(GOOD_GROUPS, MOST_GROUPS);
        (version == Self::VERSION).then_some(Known { level, wait, halved: words.next() == Some("halved") })
    }

    fn write(&self, known: Known) {
        let halved = if known.halved { " halved" } else { "" };
        // Without it the next start only finds it out again.
        let _ = std::fs::write(&self.0, format!("{} {} {}{halved}", Self::VERSION, known.level, known.wait));
    }
}

struct Watch {
    governor: Governor,
    memory: Memory,
    began: Instant,
    /// The frame before asked for the next one, so the time between them says how long it took.
    follows: bool,
}

impl Watch {
    fn start_again(&mut self) {
        self.governor.start_again();
        self.follows = false;
    }
}

thread_local! {
    static WATCH: RefCell<Option<Watch>> = const { RefCell::new(None) };
    static NOW: Cell<usize> = const { Cell::new(0) };
    static TOUCHED: Cell<Option<Instant>> = const { Cell::new(None) };
}

pub fn begin(data: &Path, tv: bool) {
    let memory = Memory(data.join("effort"));
    let governor = Governor::new(memory.read(), tv);
    NOW.set(governor.known.level);
    WATCH.set(Some(Watch { governor, memory, began: Instant::now(), follows: false }));
}

pub fn now() -> Effort {
    LEVELS[NOW.get()]
}

/// Whether this graphics card can't keep up with everything, so nothing more should move.
pub fn is_slow() -> bool {
    NOW.get() >= SLOW
}

/// Someone pressed a key or moved the mouse.
pub fn hands_on() {
    TOUCHED.set(Some(Instant::now()));
}

/// Whether what someone set going is still on its way.
pub fn is_moving() -> bool {
    TOUCHED.get().is_some_and(|touched| touched.elapsed() < HANDS_ON)
}

/// The screen shows this many pictures a second.
pub fn screen_shows(rate: f32) {
    // The slowest is the one of films, 23.976.
    if rate < 20.0 {
        return;
    }
    WATCH.with_borrow_mut(|watch| {
        if let Some(watch) = watch
            && (watch.governor.pace - 1000.0 / rate).abs() > 0.01
        {
            watch.governor.pace = 1000.0 / rate;
            watch.start_again();
        }
    });
}

/// The window is new, so its shaders and pictures have to be made first.
pub fn window_opens() {
    WATCH.with_borrow_mut(|watch| {
        if let Some(watch) = watch {
            watch.start_again();
        }
    });
}

/// The next frame comes late, and not because of the graphics card.
#[cfg(target_os = "android")]
pub fn screen_missed() {
    frame_ends(false);
}

/// Whether a fast screen is too fast for this card.
#[cfg(target_os = "android")]
pub fn is_halved() -> bool {
    WATCH.with_borrow(|watch| watch.as_ref().is_some_and(|watch| watch.governor.known.halved))
}

/// A frame begins. True when it gets another effort than the one before.
pub fn frame_begins() -> bool {
    let before = NOW.get();
    WATCH.with_borrow_mut(|watch| {
        let Some(watch) = watch else { return };
        let took = watch.began.elapsed().as_secs_f32() * 1000.0;
        watch.began = Instant::now();
        if watch.follows && watch.governor.took(took) {
            watch.memory.write(watch.governor.known);
        }
        NOW.set(watch.governor.known.level);
    });
    NOW.get() != before
}

/// A frame is drawn. `more` says that the next one follows at once.
pub fn frame_ends(more: bool) {
    WATCH.with_borrow_mut(|watch| {
        if let Some(watch) = watch {
            watch.follows = more;
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    fn after(governor: &mut Governor, frames: usize, milliseconds: f32) -> usize {
        for _ in 0..frames {
            governor.took(milliseconds);
        }
        governor.known.level
    }

    fn at(level: usize, wait: u32) -> Option<Known> {
        Some(Known { level, wait, halved: false })
    }

    #[test]
    fn a_fast_card_keeps_everything() {
        let mut governor = Governor::new(None, false);
        assert_eq!(after(&mut governor, 5000, 16.7), 0);
        governor.pace = 1000.0 / 120.0;
        assert_eq!(after(&mut governor, 5000, 8.4), 0);
    }

    #[test]
    fn a_slow_card_does_less_and_not_less_often() {
        let mut governor = Governor::new(None, false);
        // The average is on time, but every fourth frame is late.
        for _ in 0..100 {
            for took in [16.7, 16.7, 16.7, 33.4] {
                governor.took(took);
            }
        }
        assert!(governor.known.level > 0);
        assert_eq!(after(&mut governor, 5000, 40.0), LAST);
    }

    #[test]
    fn a_very_slow_tv_is_known_after_a_few_seconds() {
        let mut governor = Governor::new(None, true);
        assert_eq!(after(&mut governor, (FIRST + 6 * GROUP) as usize, 40.0), LAST);
    }

    #[test]
    fn a_tv_that_is_always_a_little_late_does_less() {
        // One frame in fifteen comes late, for a minute.
        let late = |tv| {
            let mut governor = Governor::new(at(TV, MOST_GROUPS), tv);
            for _ in 0..240 {
                after(&mut governor, 14, 16.7);
                governor.took(33.4);
            }
            governor.known.level
        };
        assert_eq!((late(true), late(false)), (LAST, TV));
    }

    #[test]
    fn a_busy_moment_changes_nothing() {
        let mut governor = Governor::new(None, false);
        for _ in 0..20 {
            // Two bad groups, one after the other.
            after(&mut governor, 120, 60.0);
            assert_eq!(after(&mut governor, 60 * REMEMBERED as usize, 16.7), 0);
        }
    }

    #[test]
    fn films_never_make_a_card_slow() {
        let mut governor = Governor::new(at(0, GOOD_GROUPS), true);
        for _ in 0..50 {
            governor.start_again();
            after(&mut governor, 30, 100.0);
            assert_eq!(after(&mut governor, 3600, 16.7), 0);
        }
    }

    #[test]
    fn a_tv_begins_with_less_and_tries_more_until_it_is_too_much() {
        let mut governor = Governor::new(None, true);
        assert_eq!(after(&mut governor, 100, 16.7), TV);
        assert_eq!(after(&mut governor, 600, 16.7), TV - 1);
        // It goes back at once, and waits longer before it tries again.
        assert_eq!(after(&mut governor, 60, 24.0 * LATE), TV);
        assert_eq!(after(&mut governor, 9000, 16.7), TV);
        assert_eq!(after(&mut governor, 1800, 16.7), TV - 1);
    }

    #[test]
    fn a_card_that_was_too_busy_once_gets_everything_back() {
        let mut governor = Governor::new(at(LAST, 80), true);
        assert_eq!(after(&mut governor, 60 * 80 * 6, 16.7), 0);
        assert!(!governor.trying);
    }

    #[test]
    fn trials_that_fail_become_rare() {
        let mut governor = Governor::new(None, false);
        after(&mut governor, 1000, 40.0);
        let (mut trials, mut before) = (0, governor.known.level);
        // Ten hours in which it manages this level and no more.
        for _ in 0..36_000 {
            let least = governor.known.level == LAST;
            let now = after(&mut governor, 60, if least { 16.7 } else { 33.4 });
            trials += u32::from(now < before);
            before = now;
        }
        assert!((8..20).contains(&trials), "{trials}");
    }

    #[test]
    fn a_screen_that_is_too_fast_gets_every_other_picture() {
        let mut governor = Governor::new(None, true);
        governor.pace = 1000.0 / 120.0;
        after(&mut governor, 2000, 16.7);
        assert!(governor.known.halved);
        assert!(after(&mut governor, 5000, 16.7) <= TV);
    }

    #[test]
    fn a_fast_screen_stays_fast_while_only_a_few_pictures_are_late() {
        let mut governor = Governor::new(None, true);
        governor.pace = 1000.0 / 120.0;
        for _ in 0..400 {
            after(&mut governor, 14, 8.3);
            governor.took(16.7);
        }
        assert_eq!((governor.known.level, governor.known.halved), (LAST, false));
    }

    #[test]
    fn the_rate_of_films_is_known() {
        let folder = tempfile::tempdir().unwrap();
        begin(folder.path(), true);
        screen_shows(24000.0 / 1001.0);
        let pace = WATCH.with_borrow(|watch| watch.as_ref().unwrap().governor.pace);
        assert!((pace - 41.7).abs() < 0.1);
    }

    #[test]
    fn a_rest_is_not_a_slow_frame() {
        let mut governor = Governor::new(None, false);
        assert_eq!(after(&mut governor, 500, 5000.0), 0);
    }

    #[test]
    fn a_card_is_known_at_the_next_start() {
        let folder = tempfile::tempdir().unwrap();
        let memory = Memory(folder.path().join("effort"));
        assert_eq!(memory.read(), None);
        for known in [Known { level: 1, wait: 40, halved: false }, Known { level: LAST, wait: 3600, halved: true }] {
            memory.write(known);
            assert_eq!(memory.read(), Some(known));
        }
        std::fs::write(&memory.0, "0.1.0 3").unwrap();
        assert_eq!(memory.read(), None);
    }
}
