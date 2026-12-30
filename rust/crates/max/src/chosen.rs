//! The languages the viewer chose while a title plays. Its next episodes, and another stream after one that broke off,
//! start with them again instead of with the ones from the settings. Nothing of it is stored. That a rebuilt player
//! keeps its tracks is from Nuvio TV (GPL-3.0).

use crate::app::App;
use crate::settings::LANGUAGES;

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Chosen {
    /// The id of the film or series.
    title: String,
    audio: Option<String>,
    /// Empty when the viewer turned them off.
    subtitles: Option<String>,
}

/// All codes of a language that a track names with one of them.
fn codes(language: &str) -> String {
    let short = language.trim().to_lowercase();
    // Where a language is spoken is only a hint, as in "en-us".
    let known = [short.as_str(), short.split(['-', '_']).next().unwrap_or_default()].into_iter().find_map(|name| {
        LANGUAGES.iter().find(|(_, codes)| codes.split(',').any(|code| code == name)).map(|(_, codes)| *codes)
    });
    // Android's way to say that nobody knows.
    if short == "und" { String::new() } else { known.map_or(short, str::to_owned) }
}

/// The chosen language before the ones from the settings.
fn first(chosen: &str, others: String) -> String {
    if others.is_empty() { chosen.to_owned() } else { format!("{chosen},{others}") }
}

impl Chosen {
    fn note(&mut self, title: &str, audio: bool, language: Option<&str>) {
        if self.title != title {
            *self = Self { title: title.to_owned(), ..Self::default() };
        }
        // A track that doesn't name its language can't be found again.
        let language = language.map(codes);
        match (audio, language) {
            (true, language) => self.audio = language.filter(|codes| !codes.is_empty()),
            (false, Some(codes)) => self.subtitles = Some(codes).filter(|codes| !codes.is_empty()),
            (false, None) => self.subtitles = Some(String::new()),
        }
    }

    /// The languages to ask the player for, given the ones from the settings.
    pub fn languages(&self, title: &str, audio: String, subtitles: String) -> (String, String) {
        if self.title != title || title.is_empty() {
            return (audio, subtitles);
        }
        let audio = match &self.audio {
            Some(chosen) => first(chosen, audio),
            None => audio,
        };
        let subtitles = match &self.subtitles {
            Some(chosen) if chosen.is_empty() => String::new(),
            Some(chosen) => first(chosen, subtitles),
            None => subtitles,
        };
        (audio, subtitles)
    }
}

impl App {
    /// The viewer chose a track, or turned the subtitles off.
    pub fn note_chosen(&mut self, audio: bool, track: Option<i64>) {
        let Some(playing) = &self.playing else { return };
        let track = track.and_then(|id| playing.tracks.iter().find(|track| track.audio == audio && track.id == id));
        self.chosen.note(&playing.title.id, audio, track.map(|track| track.language.as_str()));
    }

    /// The same from Android's player, which knows its tracks itself. `None` turned the subtitles off.
    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    pub fn note_chosen_language(&mut self, audio: bool, language: Option<&str>) {
        let Some(playing) = &self.playing else { return };
        self.chosen.note(&playing.title.id, audio, language);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ask(chosen: &Chosen, title: &str) -> (String, String) {
        chosen.languages(title, "ger,de,deu".into(), "eng,en".into())
    }

    #[test]
    fn the_next_episode_starts_with_the_chosen_languages() {
        let mut chosen = Chosen::default();
        assert_eq!(ask(&chosen, "tt1"), ("ger,de,deu".into(), "eng,en".into()));
        chosen.note("tt1", true, Some("JPN"));
        assert_eq!(ask(&chosen, "tt1"), ("jpn,ja,ger,de,deu".into(), "eng,en".into()));
        chosen.note("tt1", false, Some("fr"));
        assert_eq!(ask(&chosen, "tt1").1, "fre,fr,fra,eng,en");
        chosen.note("tt1", false, None);
        assert_eq!(ask(&chosen, "tt1"), ("jpn,ja,ger,de,deu".into(), String::new()));
        // Another title goes by the settings, and forgets the one before.
        assert_eq!(ask(&chosen, "tt2").0, "ger,de,deu");
        chosen.note("tt2", false, Some("xyz"));
        assert_eq!(ask(&chosen, "tt2"), ("ger,de,deu".into(), "xyz,eng,en".into()));
    }

    #[test]
    fn a_language_is_known_with_its_country_too() {
        assert_eq!(codes("en-US"), "eng,en");
        assert_eq!(codes("pt-BR"), "por,pt,pob,pt-br");
        assert_eq!(codes("zh-Hant"), "zht,zh-tw,zh-hant");
    }

    #[test]
    fn a_track_without_a_language_changes_nothing() {
        let mut chosen = Chosen::default();
        chosen.note("tt1", true, Some("und"));
        chosen.note("tt1", false, Some(""));
        assert_eq!(ask(&chosen, "tt1"), ("ger,de,deu".into(), "eng,en".into()));
    }
}
