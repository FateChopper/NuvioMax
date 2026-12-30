//! Keeps a live channel from standing still. A server sends a channel only as fast as it plays, so what is loaded
//! ahead at the start is all there ever is, and a hiccup longer than that stops the picture. Here the channel plays a
//! little slower than it arrives until enough is ahead, and `line` joins a broken connection before that is used up.

pub mod line;
mod splice;

use std::time::{Duration, Instant};

/// How many seconds should be ahead. The next one is for a channel that stood still again.
const GOALS: [f64; 4] = [5.0, 8.0, 12.0, 18.0];
/// Slower than this is heard.
const SLOW: f64 = 0.97;
/// With almost nothing ahead, the next hiccup would be seen, which is worse.
pub const SLOWEST: f64 = 0.95;
const ALMOST_NOTHING: f64 = 2.0;
/// Standing still for longer than this, the connection isn't coming back by itself.
const STUCK: Duration = Duration::from_secs(12);
/// Standing still twice within this time, a channel with a smaller picture plays that one.
const OFTEN: Duration = Duration::from_secs(90);

/// What to do for the channel now.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Advice {
    pub speed: f64,
    /// How many seconds have to be there before it goes on after standing still.
    pub refill: f64,
    pub help: Option<Help>,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Help {
    /// The line is too slow for this picture.
    Smaller,
    /// Nothing comes any more.
    Again,
}

#[derive(Debug)]
pub struct Steady {
    stops: usize,
    slow: bool,
    /// Since when it stands still.
    still: Option<Instant>,
    last_stop: Option<Instant>,
}

impl Default for Steady {
    fn default() -> Self {
        Self { stops: 0, slow: true, still: None, last_stop: None }
    }
}

impl Steady {
    /// Called several times a second once the channel shows its picture. `ahead` is how many seconds are loaded.
    pub fn look(&mut self, ahead: f64, waiting: bool, now: Instant) -> Advice {
        let mut help = None;
        match self.still {
            None if waiting => {
                self.still = Some(now);
                self.stops += 1;
                if self.last_stop.replace(now).is_some_and(|last| now - last < OFTEN) {
                    help = Some(Help::Smaller);
                }
            }
            Some(since) if waiting && now - since > STUCK => {
                self.still = Some(now);
                help = Some(Help::Again);
            }
            Some(_) if !waiting => self.still = None,
            _ => {}
        }
        let goal = GOALS[self.stops.min(GOALS.len() - 1)];
        // Between the two it stays as it is, because a speed that changes all the time is heard.
        if ahead >= goal {
            self.slow = false;
        } else if ahead < goal / 2.0 {
            self.slow = true;
        }
        let speed = match self.slow {
            false => 1.0,
            true if ahead < ALMOST_NOTHING => SLOWEST,
            true => SLOW,
        };
        Advice { speed, refill: (goal / 4.0).min(4.0), help }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Plays a channel in steps of a tenth of a second. `arrives` says how many seconds of it come in the step at a time.
    fn play(seconds: usize, mut ahead: f64, arrives: impl Fn(f64) -> f64) -> (usize, f64, Vec<Help>) {
        let (mut steady, start) = (Steady::default(), Instant::now());
        let (mut stops, mut waiting, mut helps) = (0, false, Vec::new());
        for step in 0..seconds * 10 {
            let at = step as f64 / 10.0;
            ahead += arrives(at);
            let advice = steady.look(ahead, waiting, start + Duration::from_millis(step as u64 * 100));
            helps.extend(advice.help);
            if waiting && ahead >= advice.refill {
                waiting = false;
            } else if !waiting && ahead < 0.1 {
                (waiting, stops) = (true, stops + 1);
            }
            if !waiting {
                ahead -= 0.1 * advice.speed;
            }
        }
        (stops, ahead, helps)
    }

    #[test]
    fn grows_a_reserve_out_of_a_channel_that_arrives_as_fast_as_it_plays() {
        let (stops, ahead, helps) = play(240, 0.5, |_| 0.1);
        assert_eq!((stops, helps), (0, vec![]));
        assert!(ahead > 4.5, "{ahead}");
    }

    #[test]
    fn a_hiccup_that_would_stop_it_passes_unseen_later() {
        // Nothing for three seconds, then all that was missed, two minutes in.
        let hiccup = |at: f64| {
            if (120.0..123.0).contains(&at) {
                0.0
            } else if (123.0..123.05).contains(&at) {
                3.1
            } else {
                0.1
            }
        };
        assert_eq!(play(200, 0.5, hiccup).0, 0);
    }

    #[test]
    fn keeps_its_speed_once_there_is_enough() {
        let mut steady = Steady::default();
        let now = Instant::now();
        assert_eq!(steady.look(1.0, false, now).speed, SLOWEST);
        assert_eq!(steady.look(3.0, false, now).speed, SLOW);
        assert_eq!(steady.look(5.0, false, now).speed, 1.0);
        assert_eq!(steady.look(2.6, false, now).speed, 1.0);
        assert_eq!(steady.look(2.4, false, now).speed, SLOW);
    }

    #[test]
    fn asks_for_help_when_it_stops_often_or_for_long() {
        let mut steady = Steady::default();
        let start = Instant::now();
        let at = |seconds| start + Duration::from_secs(seconds);
        let first = steady.look(0.0, true, at(10));
        assert_eq!(first.help, None);
        assert!(first.refill >= 2.0);
        assert_eq!(steady.look(0.0, true, at(15)).help, None);
        assert_eq!(steady.look(0.0, true, at(23)).help, Some(Help::Again));
        assert_eq!(steady.look(0.0, true, at(24)).help, None);
        steady.look(3.0, false, at(30));
        assert_eq!(steady.look(0.0, true, at(40)).help, Some(Help::Smaller));
        steady.look(3.0, false, at(45));
        assert_eq!(steady.look(0.0, true, at(400)).help, None);
    }
}
