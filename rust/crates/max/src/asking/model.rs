//! The model's file, and the questions to it.

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Mutex, PoisonError};
use std::time::{Duration, Instant};

use anyhow::Result;
use nuvio_ask::Model;
use reqwest::Client;

use crate::fetch;

/// Gemma 4 E2B by Google, which needs no account to download. The address names one version of it.
const FILE: &str = match option_env!("NUVIO_MAX_GEMMA") {
    Some(address) => address,
    None => {
        "https://huggingface.co/google/gemma-4-E2B-it-qat-q4_0-gguf/resolve/675cff42a74c774d6cb76f76d8eacb49b48c9b93/gemma-4-E2B_q4_0-it.gguf"
    }
};
const SIZE: u64 = 3_349_516_256;
const SUM: &str = "fa401b55b07ee70a54c6dae3903c783a6e65064312529ea57175cb5f8dec6634";
/// It needs half of this. The rest is for the app and everything else. "8 GB" is a little less than that to programs.
const LEAST_MEMORY: u64 = 7_000_000_000;
/// It leaves the memory again when nobody asked for so long.
const REST: Duration = Duration::from_secs(120);
const LONGEST: Duration = Duration::from_secs(240);

pub const NO_ROOM: &str = "There isn't enough free space on this computer. The AI needs about 4 GB.";

static OPEN: Mutex<Option<Model>> = Mutex::new(None);
/// Goes up with every question, so that an older one stops.
static TURN: AtomicU64 = AtomicU64::new(0);
/// How many answers there were, to see whether nobody asked since.
static ASKED: AtomicU64 = AtomicU64::new(0);

/// Whether this computer can run it at all.
pub fn supported() -> bool {
    nuvio_ask::supported() && memory().is_none_or(|bytes| bytes >= LEAST_MEMORY)
}

#[cfg(target_os = "linux")]
fn memory() -> Option<u64> {
    crate::pictures::memory().map(|kilobytes| kilobytes * 1024)
}

#[cfg(windows)]
fn memory() -> Option<u64> {
    use windows_sys::Win32::System::SystemInformation::{GlobalMemoryStatusEx, MEMORYSTATUSEX};
    let mut status = MEMORYSTATUSEX { dwLength: size_of::<MEMORYSTATUSEX>() as u32, ..Default::default() };
    // SAFETY: the structure says how large it is, as Windows asks for.
    (unsafe { GlobalMemoryStatusEx(&mut status) } != 0).then_some(status.ullTotalPhys)
}

#[cfg(target_os = "macos")]
fn memory() -> Option<u64> {
    let answer = std::process::Command::new("/usr/sbin/sysctl").args(["-n", "hw.memsize"]).output().ok()?;
    String::from_utf8(answer.stdout).ok()?.trim().parse().ok()
}

pub fn place(folder: &Path) -> PathBuf {
    folder.join("ask").join(format!("{}.gguf", &SUM[..16]))
}

pub fn is_here(folder: &Path) -> bool {
    std::fs::metadata(place(folder)).is_ok_and(|facts| facts.len() == SIZE)
}

/// Goes on where an earlier download stopped.
pub async fn load(client: &Client, folder: &Path, tell: impl Fn(u64)) -> Result<()> {
    fetch::get(client, FILE, &place(folder), (SIZE, SUM), NO_ROOM, tell).await
}

/// Frees the space, also that of a download which stopped halfway.
pub async fn remove(folder: &Path) {
    stop();
    let folder = place(folder);
    let _ = tokio::task::spawn_blocking(move || {
        // Windows removes no file that is in use.
        *OPEN.lock().unwrap_or_else(PoisonError::into_inner) = None;
        if let Some(folder) = folder.parent() {
            let _ = std::fs::remove_dir_all(folder);
        }
    })
    .await;
}

/// Ends the answer that is being written.
pub fn stop() {
    TURN.fetch_add(1, Ordering::Relaxed);
}

/// Ends the answer that is being written, and frees the memory.
pub async fn close() {
    stop();
    let _ = tokio::task::spawn_blocking(|| OPEN.lock().unwrap_or_else(PoisonError::into_inner).take()).await;
}

/// The number for one search. Everything it asks belongs together.
pub fn turn() -> u64 {
    TURN.fetch_add(1, Ordering::Relaxed) + 1
}

/// Asks, and gives the answer to `tell` as it is written, until that returns false. A line break ends it. The model runs on a thread of its
/// own, one question after the other.
pub async fn ask(
    folder: &Path,
    turn: u64,
    instructions: &'static str,
    question: String,
    mut tell: impl FnMut(&str) -> bool + Send + 'static,
) -> Result<()> {
    let file = place(folder);
    let now = move || TURN.load(Ordering::Relaxed) == turn;
    let answer = tokio::task::spawn_blocking(move || {
        let mut open = OPEN.lock().unwrap_or_else(PoisonError::into_inner);
        if !now() {
            return Ok(());
        }
        let model = match &mut *open {
            Some(model) => model,
            none => none.insert(Model::open(&file)?),
        };
        let began = Instant::now();
        model.answer(instructions, &question, |piece| now() && began.elapsed() < LONGEST && tell(piece))?;
        // The last line of an answer has no end of its own.
        tell("\n");
        Ok(())
    })
    .await;
    let asked = ASKED.fetch_add(1, Ordering::Relaxed) + 1;
    tokio::spawn(async move {
        tokio::time::sleep(REST).await;
        if ASKED.load(Ordering::Relaxed) == asked {
            let _ = tokio::task::spawn_blocking(|| OPEN.lock().unwrap_or_else(PoisonError::into_inner).take()).await;
        }
    });
    answer?
}
