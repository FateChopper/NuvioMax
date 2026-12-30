//! Writes what is kept between runs, away from the thread that draws. A slow disk, as most TVs have, would hold up a
//! picture each time.

use std::collections::HashMap;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::{Condvar, LazyLock, Mutex, MutexGuard, PoisonError};
use std::time::Duration;

use serde::Serialize;

/// How long the end of the app may wait for the disk.
const PATIENCE: Duration = Duration::from_secs(4);

#[derive(Default)]
struct Waiting {
    /// The newest of each file. One that nobody wrote yet needs no writing any more.
    files: HashMap<PathBuf, Vec<u8>>,
    /// The thread has something in its hands.
    busy: bool,
    runs: bool,
}

#[derive(Default)]
struct Writer {
    waiting: Mutex<Waiting>,
    changed: Condvar,
}

static WRITER: LazyLock<Writer> = LazyLock::new(Writer::default);

impl Writer {
    fn waiting(&self) -> MutexGuard<'_, Waiting> {
        self.waiting.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn write(&self) {
        let mut waiting = self.waiting();
        loop {
            let Some(file) = waiting.files.keys().next().cloned() else {
                waiting = self.changed.wait(waiting).unwrap_or_else(PoisonError::into_inner);
                continue;
            };
            let bytes = waiting.files.remove(&file).unwrap_or_default();
            waiting.busy = true;
            drop(waiting);
            if let Err(error) = crate::store::replace_bytes(&file, &bytes) {
                tell(&file, &error);
            }
            waiting = self.waiting();
            waiting.busy = false;
            self.changed.notify_all();
        }
    }
}

/// Unlike `eprintln!` it goes on where nobody listens any more.
fn tell(file: &Path, error: &dyn std::fmt::Display) {
    let name = file.file_name().unwrap_or_default().display();
    let _ = writeln!(std::io::stderr(), "Could not save {name}: {error}");
}

/// Puts this in the place of a JSON file soon.
pub fn keep(file: &Path, what: &impl Serialize) {
    let bytes = match serde_json::to_vec(what) {
        Ok(bytes) => bytes,
        Err(error) => return tell(file, &error),
    };
    let mut waiting = WRITER.waiting();
    if !waiting.runs {
        let thread = std::thread::Builder::new().name("writer".into());
        waiting.runs = thread.spawn(|| WRITER.write()).is_ok();
    }
    if !waiting.runs {
        // Without a thread it is written here, which is slower but safe.
        drop(waiting);
        if let Err(error) = crate::store::replace_bytes(file, &bytes) {
            tell(file, &error);
        }
        return;
    }
    waiting.files.insert(file.to_owned(), bytes);
    WRITER.changed.notify_all();
}

/// Waits until everything is on the disk, but not for one that doesn't answer.
pub fn finish() {
    let waiting = WRITER.waiting();
    let more = |waiting: &mut Waiting| waiting.busy || !waiting.files.is_empty();
    drop(WRITER.changed.wait_timeout_while(waiting, PATIENCE, more));
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_newest_is_what_stays() {
        let folder = tempfile::tempdir().unwrap();
        let files = ["a", "b"].map(|name| folder.path().join(name).join("kept.json"));
        for number in 0..200 {
            keep(&files[number % 2], &number);
        }
        finish();
        let read = |file: &PathBuf| std::fs::read_to_string(file).unwrap();
        assert_eq!(files.each_ref().map(read), ["198", "199"]);
    }

    #[test]
    fn a_folder_that_cannot_be_written_holds_nothing_up() {
        let folder = tempfile::tempdir().unwrap();
        let file = folder.path().join("file");
        std::fs::write(&file, "").unwrap();
        keep(&file.join("kept.json"), &1);
        finish();
    }
}
