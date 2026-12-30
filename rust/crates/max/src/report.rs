//! "Report a problem": a filled-in form on GitHub, which everybody can read. The app only opens the page, and the
//! viewer sees and changes everything there before they send it. All apps fill in the same form.
//!
//! What it fills in is the version and the system, and what the app noted when it last failed if the viewer wants
//! that. Never keys, accounts, addresses, files or titles.

use std::panic::PanicHookInfo;
use std::path::{Path, PathBuf};

use percent_encoding::{NON_ALPHANUMERIC, utf8_percent_encode};

use crate::app::{App, post, qr};
use crate::settings::Setting;

const FORM: &str = "https://github.com/FateChopper/NuvioMax/issues/new?template=problem.yml";
/// GitHub refuses addresses that are much longer.
const LONGEST_RECORD: usize = 3000;
const VERSION: &str = env!("CARGO_PKG_VERSION");

fn file(data: &Path) -> PathBuf {
    data.join("crash.txt")
}

/// Notes where the app failed, for the next report.
pub fn watch(data: &Path) {
    let file = file(data);
    let usual = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |info| {
        let _ = crate::store::write_private(&file, record(info).as_bytes());
        usual(info);
    }));
}

/// What a message says that was put together while the app ran can hold an address or a title, so only fixed ones count.
fn record(info: &PanicHookInfo) -> String {
    let what = info.payload().downcast_ref::<&'static str>().copied().unwrap_or("(message left out)");
    let place = info.location().map(|place| format!("{}:{}", within(place.file()), place.line())).unwrap_or_default();
    let thread = std::thread::current().name().unwrap_or("without a name").to_owned();
    format!("NUVIO MAX {VERSION}\n{place}\n{what}\nThread: {thread}\n")
}

/// The place in the source code, without the folders of the computer that built it.
fn within(file: &str) -> String {
    let parts: Vec<&str> = file.split(['/', '\\']).collect();
    parts[parts.len().saturating_sub(4)..].join("/")
}

fn address(system: &str, record: Option<&str>) -> String {
    let encoded = |text: &str| utf8_percent_encode(text, NON_ALPHANUMERIC).to_string();
    let mut address = format!("{FORM}&version={}&system={}", encoded(VERSION), encoded(system));
    if let Some(record) = record {
        address += "&crash=";
        address += &encoded(&record.chars().take(LONGEST_RECORD).collect::<String>());
    }
    address
}

/// Such as "Ubuntu 24.04.1 LTS (x86_64)".
fn system() -> String {
    let name = match std::env::consts::OS {
        "android" => told("getprop", &["ro.build.version.release"]).map(|version| format!("Android TV {version}")),
        "macos" => told("sw_vers", &["-productVersion"]).map(|version| format!("macOS {version}")),
        "windows" => told("cmd", &["/C", "ver"]),
        _ => std::fs::read_to_string("/etc/os-release").ok().and_then(|text| {
            let name = text.lines().find_map(|line| line.strip_prefix("PRETTY_NAME="))?;
            Some(name.trim_matches('"').to_owned())
        }),
    };
    format!("{} ({})", name.as_deref().unwrap_or(std::env::consts::OS), std::env::consts::ARCH)
}

/// What a program of the system says.
fn told(program: &str, asked: &[&str]) -> Option<String> {
    let mut command = std::process::Command::new(program);
    command.args(asked);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        command.creation_flags(CREATE_NO_WINDOW);
    }
    let answer = String::from_utf8_lossy(&command.output().ok()?.stdout).trim().to_owned();
    (!answer.is_empty()).then_some(answer)
}

impl App {
    /// Whether the last failure goes into a report. None when there was none.
    pub fn crash_in_report(&self) -> Option<bool> {
        file(&self.data_folder).is_file().then_some(self.report_crash)
    }

    /// Opens the form. A TV has no browser, so there a phone scans the address. A record would make that hard to scan.
    pub fn report_problem(&mut self) {
        let (tv, data, with_record) = (self.tv, self.data_folder.clone(), self.report_crash);
        self.runtime.spawn_blocking(move || {
            let record = (with_record && !tv).then(|| std::fs::read_to_string(file(&data)).ok()).flatten();
            let address = address(&system(), record.as_deref());
            post(move |app| {
                if !app.tv {
                    return crate::playback::open_outside(&address);
                }
                if app.settings.get(app.row) != Some(&Setting::Report) {
                    return;
                }
                let code = qr(&address);
                app.ui(|ui| {
                    ui.set_key_page("github.com/FateChopper/NuvioMax".into());
                    ui.set_key_code(code);
                    ui.set_code_note(PUBLIC.into());
                });
                app.show_key_code(true);
            });
        });
    }
}

/// Said before the form opens, by all apps.
pub const PUBLIC: &str =
    "Everybody can read the report, and you need a GitHub account. You can change everything before you send it.";

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_report_holds_the_version_and_the_system() {
        let plain = address("Ubuntu 24.04 & more (x86_64)", None);
        assert!(plain.starts_with(FORM) && !plain.contains("crash"));
        assert!(plain.ends_with("&system=Ubuntu%2024%2E04%20%26%20more%20%28x86%5F64%29"));
        let long = "é".repeat(9000);
        let record = address("", Some(&long));
        assert_eq!(record.split("&crash=").nth(1).unwrap().len(), LONGEST_RECORD * "%C3%A9".len());
        assert!(!system().starts_with("linux"));
    }

    #[test]
    fn a_record_keeps_no_private_words() {
        assert_eq!(within("/home/dana/.cargo/registry/src/index/slint-1.19/src/lib.rs"), "index/slint-1.19/src/lib.rs");
        let folder = tempfile::tempdir().unwrap();
        let file = file(folder.path());
        let kept = file.clone();
        let usual = std::panic::take_hook();
        // Other tests may fail at the same moment, so only this thread counts.
        let ours = std::thread::current().id();
        std::panic::set_hook(Box::new(move |info| {
            if std::thread::current().id() == ours {
                let _ = std::fs::write(&kept, record(info));
            } else {
                usual(info);
            }
        }));
        let read = || std::fs::read_to_string(&file).unwrap();
        let link = "https://tv.example/secret";
        let _ = std::panic::catch_unwind(|| panic!("{link} is wrong"));
        assert!(!read().contains("secret") && read().contains("src/report.rs:"), "{}", read());
        let _ = std::panic::catch_unwind(|| panic!("a fixed message"));
        assert!(read().contains("a fixed message") && read().starts_with("NUVIO MAX"));
        let _ = std::panic::take_hook();
    }
}
