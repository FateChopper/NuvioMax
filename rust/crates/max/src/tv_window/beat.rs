//! The beat of the TV's screen. Pictures are drawn when Android says that the screen is ready for the next one, and
//! what moves is shown where it is at that moment. With a clock of its own, equally long steps would look uneven.

use std::cell::Cell;
use std::ffi::{c_long, c_void};
use std::time::Duration;

/// More than a rest. After it the last beat says nothing about now.
const OLD: Duration = Duration::from_millis(100);

thread_local! {
    /// When the newest beat was, on the system's clock, until it is taken.
    static BEAT: Cell<Option<Duration>> = const { Cell::new(None) };
}

/// The time since the TV was switched on, which Android counts its beats in.
fn system() -> Duration {
    let now = rustix::time::clock_gettime(rustix::time::ClockId::Monotonic);
    Duration::new(now.tv_sec as u64, now.tv_nsec as u32)
}

unsafe extern "C" fn beats(part: c_long, _: *mut c_void) {
    BEAT.set(Some(crate::pace::moment(part as i64, c_long::BITS, system())));
}

pub struct Beat {
    began: Duration,
    /// What the pages take for now.
    now: Cell<Duration>,
    asked: Cell<Option<Duration>>,
}

impl Beat {
    pub fn new() -> Self {
        Self { began: system(), now: Cell::default(), asked: Cell::default() }
    }

    /// The time for everything that moves. It never goes back.
    pub fn now(&self) -> Duration {
        self.now.get()
    }

    /// Goes on to the real time, for when nothing is drawn.
    pub fn rest(&self) {
        self.go_to(system());
    }

    fn go_to(&self, moment: Duration) {
        self.now.set(self.now.get().max(moment.saturating_sub(self.began)));
    }

    /// Asks Android to call at the next beat, which wakes the thread. Call it on the thread that draws.
    pub fn ask(&self) {
        // A call can get lost while the TV changes its mode.
        if self.asked.get().is_some_and(|asked| system().saturating_sub(asked) < OLD) {
            return;
        }
        self.asked.set(Some(system()));
        // SAFETY: the thread has a looper, and the callback uses nothing that could go away.
        unsafe {
            let choreographer = ndk_sys::AChoreographer_getInstance();
            if !choreographer.is_null() {
                #[allow(deprecated)]
                ndk_sys::AChoreographer_postFrameCallback(choreographer, Some(beats), std::ptr::null_mut());
            }
        }
    }

    /// Whether the next picture is due. Moves the time to its beat.
    pub fn is_due(&self) -> bool {
        let beat = BEAT.take();
        let lost = self.asked.get().is_some_and(|asked| system().saturating_sub(asked) >= OLD);
        match beat {
            Some(beat) => self.go_to(beat),
            None if lost => {
                crate::effort::screen_missed();
                self.rest();
            }
            None => return false,
        }
        self.asked.set(None);
        true
    }
}
