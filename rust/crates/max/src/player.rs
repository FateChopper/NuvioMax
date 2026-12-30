//! What the app asks of a player and what it learns back. Desktop plays with mpv, Android with Media3.

#[cfg(not(target_os = "android"))]
#[path = "mpv.rs"]
mod backend;
#[cfg(target_os = "android")]
#[path = "media3.rs"]
mod backend;

pub use backend::Player;
#[cfg(not(target_os = "android"))]
pub use backend::{language_name, sound_of};

use crate::intros::{Skip, Span, skip_at};
use crate::store::Settings;

#[derive(Debug, Clone, Default)]
pub struct Subtitle {
    pub url: String,
    pub language: String,
    pub name: String,
}

#[derive(Debug, Clone, Default)]
pub struct PlayRequest {
    pub url: String,
    pub headers: Vec<(String, String)>,
    pub start: f64,
    pub title: String,
    pub subtitle: String,
    /// What the film or the episode is about, and the film's year and length, for the pause scene.
    pub about: String,
    pub facts: String,
    pub subtitles: Vec<Subtitle>,
    pub audio_language: String,
    pub subtitle_language: String,
    /// The settings when it started. Android's player reads them all from here.
    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    pub settings: Settings,
    pub anime: bool,
    /// What a TV with Google Cast shows of it.
    #[cfg(not(target_os = "android"))]
    pub art: Option<String>,
    #[cfg(not(target_os = "android"))]
    pub live: bool,
    /// It may be a channel, also one from an add-on, so it is kept from standing still.
    pub channel: bool,
    /// Where newer upscaling models are, for Android's player.
    #[cfg(target_os = "android")]
    pub models: Option<String>,
    /// How Android's player shows the same loading screen.
    #[cfg(target_os = "android")]
    pub loading: crate::loading::Page,
    /// What else Android's player shows: episodes, the next one's name, the sleep timer.
    #[cfg(target_os = "android")]
    pub extra: serde_json::Map<String, serde_json::Value>,
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Track {
    pub id: i64,
    pub audio: bool,
    pub title: String,
    /// Its code, when the video says.
    pub language: String,
    /// Only for signs and foreign words.
    pub forced: bool,
    pub selected: bool,
    /// The address of a file from an add-on.
    pub file: Option<String>,
    /// Subtitles that are text and hold everything that is said.
    pub whole: bool,
}

#[cfg_attr(target_os = "android", allow(dead_code))]
impl Track {
    /// Whether it is in the language with these codes. "en-US" is English too.
    pub fn speaks(&self, codes: &str) -> bool {
        let short = self.language.split('-').next().unwrap_or_default();
        codes.split(',').any(|code| {
            !code.is_empty() && (code.eq_ignore_ascii_case(&self.language) || code.eq_ignore_ascii_case(short))
        })
    }
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Chapter {
    pub title: String,
    pub start: f64,
}

#[derive(Debug, Clone, Default)]
pub struct State {
    pub position: f64,
    pub duration: f64,
    /// Seconds from the start that are already loaded.
    pub buffered: f64,
    pub paused: bool,
    pub waiting: bool,
    pub ended: bool,
    /// The user left a player that has its own controls.
    pub closed: bool,
    /// The user asked such a player for the next episode.
    pub next: bool,
    /// The user asked such a player for the channel before.
    pub previous: bool,
    /// The user chose this one from the list of episodes in such a player.
    pub episode: Option<usize>,
    /// The user asked such a player for another stream.
    pub streams: bool,
    pub error: Option<String>,
}

const INTRO: &[&str] = &["intro", "opening", "opening credits", "op", "title sequence", "main title"];

/// The name of a chapter without a number and a song, such as "opening" for `Opening 4 - "Bon Voyage"`. The idea is
/// from Nuvio TV (GPL-3.0).
pub fn chapter_name(title: &str) -> String {
    let title = title.trim().to_lowercase();
    let bare = |name: &str| name.trim_end_matches(|c: char| c.is_ascii_digit() || c.is_whitespace()).to_owned();
    let ends = [" -", ":", "|", "(", "\"", "\u{2013}", "\u{2014}"];
    let song = ends.iter().filter_map(|end| title.find(end)).min();
    match song.map(|at| bare(&title[..at])) {
        Some(name) if ["op", "opening", "ed", "ending"].contains(&name.as_str()) => name,
        _ => bare(&title),
    }
}

/// What a chapter is for, when its name says so.
#[cfg(target_os = "android")]
pub fn chapter_kind(title: &str) -> &'static str {
    match chapter_name(title) {
        name if INTRO.contains(&name.as_str()) => "intro",
        _ if crate::panels::is_credits(title) => "credits",
        _ => "",
    }
}

/// The end of the intro that is playing, when the video's own chapters name one.
fn intro_end(chapters: &[Chapter], position: f64) -> Option<f64> {
    let index = chapters.iter().rposition(|chapter| chapter.start <= position + 0.2)?;
    let name = chapter_name(&chapters[index].title);
    let end = chapters.get(index + 1)?.start;
    // The last seconds aren't worth a button.
    (INTRO.contains(&name.as_str()) && end - position > 3.0).then_some(end)
}

/// What to offer to skip: what the video's own chapters say, or else what other viewers marked.
pub fn skip(chapters: &[Chapter], spans: &[Span], position: f64) -> Option<Skip> {
    intro_end(chapters, position).map(|to| Skip { label: "Skip intro", to }).or_else(|| skip_at(spans, position))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn knows_openings_and_endings_with_a_number_and_a_song() {
        for name in ["OP", "Opening 4 - \"Bon Voyage!\"", "op: Cruel Angel's Thesis", "Intro 2", "Opening (short)"] {
            assert!(INTRO.contains(&chapter_name(name).as_str()), "{name}");
        }
        for name in ["ED2", "Ending 13 \u{2013} Dream Ship", "End Credits"] {
            assert!(crate::panels::is_credits(name), "{name}");
        }
        for name in ["Opening Night", "Ending Of The War", "Operation", "Part 1", "Op-Ed", "4", ""] {
            assert!(!INTRO.contains(&chapter_name(name).as_str()) && !crate::panels::is_credits(name), "{name}");
        }
    }

    #[test]
    fn finds_a_named_intro() {
        let chapter = |title: &str, start| Chapter { title: title.into(), start };
        let chapters = [chapter("Cold open", 0.0), chapter("Intro", 60.0), chapter("Part 1", 150.0)];
        assert_eq!(intro_end(&chapters, 30.0), None);
        assert_eq!(intro_end(&chapters, 60.0), Some(150.0));
        assert_eq!(intro_end(&chapters, 149.0), None);
        assert_eq!(intro_end(&chapters, 200.0), None);
        assert_eq!(intro_end(&[], 5.0), None);
    }
}
