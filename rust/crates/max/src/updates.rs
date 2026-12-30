//! New versions of the app itself, from the project's website.

use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

use anyhow::{Context, Result, anyhow, bail, ensure};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use tokio::io::AsyncWriteExt;

use crate::Screen;
use crate::app::{App, post};

pub const SITE: &str = "https://fatechopper.github.io/NuvioMax/";
const FEED: &str = match option_env!("NUVIO_MAX_UPDATES") {
    Some(feed) => feed,
    None => "https://fatechopper.github.io/NuvioMax/site/apps.json",
};
/// The project's own releases on GitHub, for files that the website has no room for.
const RELEASES: &str = "https://github.com/FateChopper/NuvioMax/releases/download/";
/// The website can't hold a larger file.
const LARGEST: u64 = 100 << 20;
const LARGEST_RELEASED: u64 = 300 << 20;
/// A slow start of the app is worse than hearing about a version a little later.
const FIRST_LOOK: Duration = Duration::from_secs(12);
/// How long a download may stand still. The whole of it may take as long as the connection needs.
const PATIENCE: Duration = Duration::from_secs(45);

#[derive(Debug, Clone, Deserialize)]
struct Feed {
    schema: u32,
    /// Three plain numbers, because apps before 1.0.0-beta.9 can't read more.
    version: String,
    /// The version in full, such as `1.0.0-beta.9`.
    #[serde(default)]
    name: Option<String>,
    #[serde(default)]
    notes: String,
    files: std::collections::HashMap<String, Build>,
    /// Another list, of a later version with files on GitHub. Apps before 1.0.0-beta.15 can't load those and don't see
    /// this part. It is read by itself, so that nothing in it can keep the rest from being offered.
    #[serde(default)]
    newer: Option<serde_json::Value>,
}

#[derive(Debug, Clone, Deserialize)]
struct Build {
    /// The place on the website, such as `downloads/NUVIO-MAX-android-tv.apk`, or the whole address of a file in
    /// the project's releases on GitHub.
    file: String,
    size: u64,
    sha256: String,
}

#[derive(Debug, Clone)]
pub struct Update {
    version: String,
    notes: String,
    build: Build,
}

#[derive(Debug, Clone, Default)]
pub enum Updates {
    #[default]
    Unknown,
    Looking,
    Latest,
    Found(Update),
    /// The share that arrived, as a percentage.
    Loading(Update, u64),
    Failed(String),
}

impl Updates {
    /// The explanation and the button of the row in Settings.
    pub fn row(&self) -> (String, String) {
        match self {
            Self::Unknown => ("Looks on the NUVIO MAX website".into(), "Check now".into()),
            Self::Looking => ("Looking on the NUVIO MAX website…".into(), String::new()),
            Self::Latest => ("This is the newest version".into(), "Check again".into()),
            Self::Found(update) => {
                let notes = if update.notes.is_empty() { "A new version is ready" } else { &update.notes };
                (notes.into(), format!("Get {}", update.version))
            }
            Self::Loading(update, share) => (format!("Loading version {}", update.version), format!("{share}%")),
            Self::Failed(problem) => (problem.clone(), "Try again".into()),
        }
    }
}

fn platform() -> &'static str {
    if cfg!(target_os = "android") {
        "android-tv"
    } else if cfg!(windows) {
        "windows"
    } else if cfg!(target_os = "macos") {
        "macos"
    } else {
        "linux"
    }
}

/// "1.0.0", "1.0.0-beta.9" or "1.0.0-beta.9.1" as numbers that sort by age. Anything else isn't a version of this app.
/// Apps up to 1.0.0-beta.13 can't read the last kind, and then find no update at all.
fn number(version: &str) -> Option<[u32; 5]> {
    let (plain, beta) = match version.split_once("-beta.") {
        Some((plain, beta)) => {
            let (beta, small) = beta.split_once('.').unwrap_or((beta, "0"));
            (plain, [beta.parse().ok()?, small.parse().ok()?])
        }
        // The finished version comes after all of its betas.
        None => (version, [u32::MAX, 0]),
    };
    let mut parts = plain.split('.').map(|part| part.parse().ok());
    let number = [parts.next()??, parts.next()??, parts.next()??, beta[0], beta[1]];
    parts.next().is_none().then_some(number)
}

/// Where a file of the feed is loaded from. Only the website and the project's own releases on GitHub count.
fn address(file: &str) -> Option<String> {
    let fine = |part: &str| {
        !part.starts_with('.')
            && !part.is_empty()
            && !part.contains("..")
            && part.chars().all(|c| c.is_ascii_alphanumeric() || "-_.".contains(c))
    };
    if let Some(released) = file.strip_prefix(RELEASES) {
        let (tag, name) = released.split_once('/')?;
        return (fine(tag) && fine(name)).then(|| file.to_owned());
    }
    file.split('/').all(fine).then(|| match FEED.starts_with(SITE) {
        true => format!("{SITE}{file}"),
        false => FEED.replace("apps.json", file),
    })
}

/// What the website offers this device, if it is newer. Of its two lists the later version counts.
fn offered(feed: &str, platform: &str, current: &str) -> Result<Option<Update>> {
    let mut feed: Feed = serde_json::from_str(feed).context("The website's answer can't be read")?;
    let newer = feed.newer.take().and_then(|newer| serde_json::from_value(newer).ok());
    let newer = newer.and_then(|newer| listed(newer, platform, current).ok().flatten());
    match (listed(feed, platform, current), newer) {
        (Ok(Some(first)), Some(newer)) if number(&first.version) >= number(&newer.version) => Ok(Some(first)),
        (_, Some(newer)) => Ok(Some(newer)),
        (first, None) => first,
    }
}

/// What one list of the website has for this device, if it is newer.
fn listed(mut feed: Feed, platform: &str, current: &str) -> Result<Option<Update>> {
    ensure!(feed.schema == 1, "The website's answer can't be read");
    let version = feed.name.unwrap_or(feed.version);
    let offered = number(&version).context("The website's answer can't be read")?;
    let Some(build) = feed.files.remove(platform).filter(|_| Some(offered) > number(current)) else { return Ok(None) };
    ensure!(address(&build.file).is_some(), "The website's answer can't be read");
    let largest = if build.file.starts_with(RELEASES) { LARGEST_RELEASED } else { LARGEST };
    ensure!(build.size > 0 && build.size <= largest, "The new version is larger than expected");
    Ok(Some(Update { version, notes: feed.notes.chars().take(160).collect(), build }))
}

/// Where the new file goes, when this copy of the app can replace itself.
fn place(cache: &Path) -> Option<PathBuf> {
    if cfg!(target_os = "android") {
        return Some(cache.join("update.apk"));
    }
    if cfg!(windows) {
        // The portable copy has no uninstaller, and is replaced by hand.
        let installed = std::env::current_exe().ok()?.with_file_name("Uninstall.exe").is_file();
        return installed.then(|| cache.join("NUVIO-MAX-setup.exe"));
    }
    if cfg!(target_os = "linux") {
        // Next to the running one, so that it can take its place in one step.
        let running = PathBuf::from(std::env::var_os("APPIMAGE")?);
        return running.is_file().then(|| running.with_extension("new"));
    }
    None
}

/// Loads a build into a file and checks that it is the one the website promised.
async fn load(url: &str, build: &Build, file: &Path, patience: Duration, tell: impl Fn(u64)) -> Result<()> {
    // Not the app's shared client, which gives every answer 25 seconds in all.
    let client = reqwest::Client::builder()
        .user_agent(concat!("NuvioMax/", env!("CARGO_PKG_VERSION")))
        .connect_timeout(Duration::from_secs(15))
        .read_timeout(patience)
        // GitHub answers with another address, which has to be a secure one too.
        .https_only(url.starts_with("https://"))
        .build()?;
    if let Some(folder) = file.parent() {
        tokio::fs::create_dir_all(folder).await?;
    }
    let mut answer = client.get(url).send().await.context("The website can't be reached")?;
    ensure!(answer.status().is_success(), "The website doesn't have the new version yet");
    let mut out = tokio::fs::File::create(file).await.context("The new version can't be saved here")?;
    let (mut sum, mut have, mut told) = (Sha256::new(), 0u64, Instant::now());
    while let Some(chunk) = answer.chunk().await.context("The connection broke off")? {
        have += chunk.len() as u64;
        ensure!(have <= build.size, "The new version isn't the file the website promised");
        sum.update(&chunk);
        out.write_all(&chunk).await.context("The new version can't be saved here")?;
        if told.elapsed() > Duration::from_millis(400) {
            told = Instant::now();
            tell(have * 100 / build.size);
        }
    }
    out.sync_all().await?;
    let sum: String = sum.finalize().iter().map(|byte| format!("{byte:02x}")).collect();
    if have != build.size || !sum.eq_ignore_ascii_case(&build.sha256) {
        bail!("The new version isn't the file the website promised");
    }
    Ok(())
}

/// Puts the new version in place. True when this one has to close for it.
fn install(file: &Path) -> Result<bool> {
    #[cfg(target_os = "android")]
    {
        crate::android::install(&file.to_string_lossy())?;
        Ok(false)
    }
    #[cfg(windows)]
    {
        std::process::Command::new(file).spawn().context("The installer doesn't start")?;
        Ok(true)
    }
    #[cfg(not(any(target_os = "android", windows)))]
    {
        use std::os::unix::fs::PermissionsExt;
        let running = PathBuf::from(std::env::var_os("APPIMAGE").context("This copy can't replace itself")?);
        std::fs::set_permissions(file, std::fs::Permissions::from_mode(0o755))?;
        std::fs::rename(file, &running).context("The new version can't take this one's place")?;
        std::process::Command::new(&running).spawn().context("The new version is there. Start the app again.")?;
        Ok(true)
    }
}

impl App {
    /// Looks once after the start, unless that is switched off.
    pub fn look_for_updates_soon(&self) {
        if self.store.data.settings.tell_updates {
            self.spawn(async {
                tokio::time::sleep(FIRST_LOOK).await;
                post(|app| app.look_for_updates(false));
            });
        }
    }

    fn look_for_updates(&mut self, asked: bool) {
        self.set_updates(Updates::Looking);
        let client = self.client.clone();
        self.spawn(async move {
            let look = async {
                let answer = client.get(FEED).send().await.context("The website can't be reached")?;
                ensure!(answer.status().is_success(), "The website has no list of versions yet");
                offered(&answer.text().await?, platform(), env!("CARGO_PKG_VERSION"))
            };
            let found = tokio::time::timeout(Duration::from_secs(20), look).await;
            post(move |app| {
                let updates = match found {
                    Ok(Ok(Some(update))) => {
                        if !asked && app.screen != Screen::Player {
                            app.toast(&format!(
                                "NUVIO MAX {} is out. Get it in Settings, under About.",
                                update.version
                            ));
                        }
                        Updates::Found(update)
                    }
                    Ok(Ok(None)) => Updates::Latest,
                    // Nobody asked, so nobody has to know.
                    _ if !asked => Updates::Unknown,
                    Ok(Err(error)) => Updates::Failed(error.to_string()),
                    Err(_) => Updates::Failed("The website doesn't answer".into()),
                };
                app.set_updates(updates);
            });
        });
    }

    fn set_updates(&mut self, updates: Updates) {
        self.updates = updates;
        if self.screen == Screen::Settings {
            self.show_setting_rows();
        }
    }

    /// The row in Settings was pressed.
    pub fn use_updates(&mut self) {
        let update = match &self.updates {
            Updates::Looking | Updates::Loading(..) => return,
            Updates::Found(update) => update.clone(),
            _ => return self.look_for_updates(true),
        };
        let cache = self.pictures_folder().with_file_name("update");
        let Some(file) = place(&cache) else {
            crate::playback::open_outside(SITE);
            return;
        };
        self.set_updates(Updates::Loading(update.clone(), 0));
        self.spawn(async move {
            let tell = |share| {
                let update = update.clone();
                post(move |app| app.set_updates(Updates::Loading(update, share)));
            };
            let loaded = match address(&update.build.file) {
                Some(url) => load(&url, &update.build, &file, PATIENCE, tell).await,
                None => Err(anyhow!("The website's answer can't be read")),
            };
            if loaded.is_err() {
                let _ = tokio::fs::remove_file(&file).await;
            }
            post(move |app| {
                if loaded.is_ok() {
                    // The new version reads the same files as soon as it starts.
                    app.keep_position();
                    crate::writer::finish();
                }
                match loaded.and_then(|()| install(&file)) {
                    Ok(true) => {
                        let _ = slint::quit_event_loop();
                    }
                    Ok(false) => app.set_updates(Updates::Found(update)),
                    Err(error) => app.set_updates(Updates::Failed(error.to_string())),
                }
            });
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn feed(version: &str, file: &str) -> String {
        format!(
            r#"{{"schema":1,"version":"{version}","files":{{"linux":{{"file":"{file}","size":5,"sha256":"ab"}}}}}}"#
        )
    }

    fn feed_of(size: u64) -> String {
        feed("1.0.0", "downloads/x").replace("\"size\":5", &format!("\"size\":{size}"))
    }

    #[test]
    fn a_beta_comes_before_the_finished_version() {
        let order =
            ["0.9.0", "0.10.0", "1.0.0-beta.9", "1.0.0-beta.9.1", "1.0.0-beta.10", "1.0.0", "1.0.1-beta.1"].map(number);
        assert!(order.iter().all(Option::is_some) && order.is_sorted());
        assert_eq!(["1.0", "1.0.0-beta", "1.0.0-rc.1", "1.0.0.0", "1.0.0-beta.x"].map(number), [None; 5]);
        assert_eq!(["1.0.0-beta.9.", "1.0.0-beta.9.1.1"].map(number), [None; 2]);

        let file = "downloads/NUVIO-MAX-x86_64.AppImage";
        let named = feed("1.0.0", file).replace("\"files\"", "\"name\":\"1.0.0-beta.9\",\"files\"");
        assert_eq!(offered(&named, "linux", "0.9.0").unwrap().unwrap().version, "1.0.0-beta.9");
        assert!(offered(&named, "linux", "1.0.0-beta.9").unwrap().is_none());
        assert!(offered(&feed("1.0.0", file), "linux", "1.0.0-beta.9").unwrap().is_some());
    }

    #[test]
    fn offers_only_newer_versions_from_the_website() {
        let file = "downloads/NUVIO-MAX-x86_64.AppImage";
        assert_eq!(offered(&feed("0.10.0", file), "linux", "0.9.3").unwrap().unwrap().version, "0.10.0");
        assert!(offered(&feed("0.9.3", file), "linux", "0.9.3").unwrap().is_none());
        assert!(offered(&feed("0.9.2", file), "linux", "0.9.3").unwrap().is_none());
        assert!(offered(&feed("0.10.0", file), "macos", "0.9.3").unwrap().is_none());
        for elsewhere in ["https://a.test/x", "/x", "../x", "x?y", "x//y", ""] {
            assert!(offered(&feed("0.10.0", elsewhere), "linux", "0.9.3").is_err(), "{elsewhere}");
        }
    }

    #[test]
    fn takes_files_from_the_projects_own_releases_only() {
        let own = format!("{RELEASES}1.0.0-beta.16/NUVIO-MAX-x86_64.AppImage");
        assert_eq!(address(&own).as_deref(), Some(own.as_str()));
        assert!(offered(&feed("1.0.0", &own), "linux", "0.9.3").unwrap().is_some());
        for elsewhere in [
            "https://github.com/SomeoneElse/NuvioMax/releases/download/1/x",
            "https://github.com/FateChopper/Other/releases/download/1/x",
            "http://github.com/FateChopper/NuvioMax/releases/download/1/x",
            "https://github.com.a.test/FateChopper/NuvioMax/releases/download/1/x",
            "https://a.test/https://github.com/FateChopper/NuvioMax/releases/download/1/x",
        ] {
            assert_eq!(address(elsewhere), None, "{elsewhere}");
        }
        for rest in ["", "x", "1/", "/x", "1/x/y", "../x", "1/..", "%2e%2e/x", "1/x?y", "1/x#y", "1/x\\y", "1/@x"] {
            assert_eq!(address(&format!("{RELEASES}{rest}")), None, "{rest}");
        }
    }

    #[test]
    fn a_later_version_on_github_comes_first() {
        let own = format!("{RELEASES}1.0.0-beta.16/NUVIO-MAX-x86_64.AppImage");
        let named =
            |name: &str, file: &str| feed("1.0.0", file).replace("\"files\"", &format!(r#""name":"{name}","files""#));
        let both =
            |newer: &str| named("1.0.0-beta.15", "downloads/x").replacen('{', &format!(r#"{{"newer":{newer},"#), 1);
        let feed = both(&named("1.0.0-beta.16", &own));
        let offer = |feed: &str, current| offered(feed, "linux", current).unwrap().map(|update| update.version);
        assert_eq!(offer(&feed, "1.0.0-beta.15").as_deref(), Some("1.0.0-beta.16"));
        assert_eq!(offer(&feed, "1.0.0-beta.16"), None);
        // A system that the later version leaves out still gets the one on the website.
        let without = both(&named("1.0.0-beta.16", &own).replace("linux", "windows"));
        assert_eq!(offer(&without, "1.0.0-beta.14").as_deref(), Some("1.0.0-beta.15"));
        assert_eq!(offer(&without, "1.0.0-beta.15"), None);
        // Neither an older one nor one that can't be used gets in the way of the website's.
        let later = named("1.0.0-beta.16", &own);
        let large = |bytes: u64| later.replace("\"size\":5", &format!("\"size\":{bytes}"));
        for newer in [
            named("1.0.0-beta.14", &own),
            named("1.0.0-rc.1", &own),
            named("1.0.0-beta.16", "https://a.test/x"),
            later.replace("\"schema\":1", "\"schema\":2"),
            large(LARGEST_RELEASED + 1),
            "[1]".into(),
            "null".into(),
        ] {
            assert_eq!(offer(&both(&newer), "1.0.0-beta.13").as_deref(), Some("1.0.0-beta.15"), "{newer}");
        }
        assert_eq!(offer(&both(&large(LARGEST_RELEASED)), "1.0.0-beta.15").as_deref(), Some("1.0.0-beta.16"));
        assert!(offered(&feed_of(LARGEST + 1), "linux", "0.9.3").is_err());
    }

    /// Answers one request with these pieces, each after the pause, and then keeps the line open.
    async fn dripping(pieces: usize, pause: Duration) -> String {
        use tokio::io::AsyncReadExt;
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let url = format!("http://{}/x", listener.local_addr().unwrap());
        tokio::spawn(async move {
            let (mut line, _) = listener.accept().await.unwrap();
            let _ = line.read(&mut [0; 2048]).await;
            line.write_all(b"HTTP/1.1 200 OK\r\ncontent-length: 5\r\n\r\n").await.unwrap();
            for _ in 0..pieces {
                tokio::time::sleep(pause).await;
                line.write_all(b"a").await.unwrap();
            }
            std::future::pending::<()>().await;
        });
        url
    }

    #[tokio::test]
    async fn a_slow_download_arrives_and_one_that_stands_still_ends() {
        let folder = std::env::temp_dir().join(format!("nuvio-max-update-{}", std::process::id()));
        let file = folder.join("new");
        let patience = Duration::from_millis(500);
        let sha256: String = Sha256::digest(b"aaaaa").iter().map(|byte| format!("{byte:02x}")).collect();
        let build = Build { file: "x".into(), size: 5, sha256 };
        let load = async |pieces, build: &Build| {
            let url = dripping(pieces, Duration::from_millis(200)).await;
            tokio::time::timeout(Duration::from_secs(10), load(&url, build, &file, patience, |_| ())).await.unwrap()
        };
        let start = Instant::now();
        load(5, &build).await.unwrap();
        assert!(start.elapsed() > patience, "all of it took longer than one pause may");
        assert_eq!(std::fs::read(&file).unwrap(), b"aaaaa");
        assert_eq!(load(2, &build).await.unwrap_err().to_string(), "The connection broke off");
        let other = Build { sha256: "ab".into(), ..build.clone() };
        assert!(load(5, &other).await.unwrap_err().to_string().contains("promised"));
        let larger = Build { size: 4, ..build };
        assert!(load(5, &larger).await.unwrap_err().to_string().contains("promised"));
        std::fs::remove_dir_all(folder).unwrap();
    }
}
