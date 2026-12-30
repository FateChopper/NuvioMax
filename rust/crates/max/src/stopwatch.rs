//! For finding out what makes frames late: `NUVIO_MAX_FRAMES=/file` writes a line for each frame of the window, with the
//! moment it was done, how long after the last one that was, and how much of it the thread that draws worked. All in
//! microseconds. `dev/frames.py` presses keys and adds the lines up.

use std::fs::File;
use std::io::{BufWriter, Write};

use rustix::time::{ClockId, clock_gettime};

pub struct Stopwatch {
    file: BufWriter<File>,
    done: i64,
    worked: i64,
}

fn read(clock: ClockId) -> i64 {
    let now = clock_gettime(clock);
    now.tv_sec as i64 * 1_000_000 + now.tv_nsec as i64 / 1000
}

impl Stopwatch {
    pub fn new() -> Option<Self> {
        let file = File::create(std::env::var_os("NUVIO_MAX_FRAMES")?).ok()?;
        Some(Self { file: BufWriter::new(file), done: read(ClockId::Monotonic), worked: read(ClockId::ThreadCPUTime) })
    }

    pub fn frame(&mut self) {
        let (done, worked) = (read(ClockId::Monotonic), read(ClockId::ThreadCPUTime));
        let _ = writeln!(self.file, "{done} {} {}", done - self.done, worked - self.worked);
        let _ = self.file.flush();
        (self.done, self.worked) = (done, worked);
    }
}
