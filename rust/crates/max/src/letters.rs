//! The keys of the TV's searches. Languages with letters of their own have those first, and a key that changes to the
//! Latin ones and back.

use crate::app::{App, texts};

const LATIN: &str = "a b c d e f g h i j k l m n o p q r s t u v w x y z";
const NUMBERS: &str = "1 2 3 4 5 6 7 8 9 0";
/// These are drawn as pictures.
const DEEDS: &str = "Space Del Clear";
/// Nine rows of six fit on the screen, with one place left for the key that listens.
const MOST: usize = 53;
/// Leads from other letters to the Latin ones.
const TO_LATIN: &str = "ABC";

/// The letters of a language that doesn't write with Latin ones, and what the key that leads to them says.
fn own(language: &str) -> Option<(&'static str, &'static str)> {
    Some(match language {
        "el" => ("α β γ δ ε ζ η θ ι κ λ μ ν ξ ο π ρ σ ς τ υ φ χ ψ ω ά έ ή ί ό ύ ώ", "ΑΒΓ"),
        "ru" => ("а б в г д е ё ж з и й к л м н о п р с т у ф х ц ч ш щ ъ ы ь э ю я", "АБВ"),
        "uk" => ("а б в г ґ д е є ж з и і ї й к л м н о п р с т у ф х ц ч ш щ ь ю я", "АБВ"),
        "bg" => ("а б в г д е ж з и й к л м н о п р с т у ф х ц ч ш щ ъ ь ю я", "АБВ"),
        "he" => ("א ב ג ד ה ו ז ח ט י כ ך ל מ ם נ ן ס ע פ ף צ ץ ק ר ש ת", "אבג"),
        "ar" => ("ا أ إ آ ب ت ة ث ج ح خ د ذ ر ز س ش ص ض ط ظ ع غ ف ق ك ل م ن ه و ؤ ي ى ئ ء", "ابت"),
        "ur" => ("ا آ ب پ ت ٹ ث ج چ ح خ د ڈ ذ ر ڑ ز ژ س ش ص ض ط ظ ع غ ف ق ک گ ل م ن ں و ہ ھ ء ی ے", "ابپ"),
        _ => return None,
    })
}

fn keys(language: &str, latin: bool) -> impl Iterator<Item = &'static str> + use<> {
    let own = own(language);
    let (letters, change) = match own {
        Some((letters, _)) if !latin => (letters, TO_LATIN),
        Some((_, back)) => (LATIN, back),
        None => (LATIN, ""),
    };
    let all = move || [letters, NUMBERS, DEEDS, change].into_iter().flat_map(str::split_whitespace);
    // Urdu has the most letters. There, Del alone has to do.
    let full = all().count() > MOST;
    all().filter(move |key| !full || *key != "Clear")
}

impl App {
    /// The keys as they are now. Only some TVs can listen.
    pub fn search_keys(&self) -> impl Iterator<Item = &'static str> + use<> {
        let language = crate::tongues::language(&self.store.data.settings.app_language);
        keys(language, self.latin_keys).chain(self.can_listen.then_some(crate::remote::SPEAK))
    }

    /// Whether this key changed the letters. It keeps the focus.
    pub fn change_letters(&mut self, key: &str, columns: usize) -> bool {
        let language = crate::tongues::language(&self.store.data.settings.app_language);
        if key != TO_LATIN && own(language).is_none_or(|(_, name)| key != name) {
            return false;
        }
        self.latin_keys = !self.latin_keys;
        let keys: Vec<&str> = self.search_keys().collect();
        let at = keys.len() - 1 - usize::from(self.can_listen);
        (self.row, self.col) = (at / columns, at % columns);
        self.ui(|ui| ui.set_keys(texts(keys)));
        self.show_focus();
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn languages_have_their_own_letters_and_a_way_to_the_latin_ones() {
        let greek: Vec<&str> = keys("el", false).collect();
        assert_eq!((greek[0], greek[greek.len() - 1]), ("α", "ABC"));
        let latin: Vec<&str> = keys("el", true).collect();
        assert_eq!((latin[0], latin[latin.len() - 1]), ("a", "ΑΒΓ"));
        assert_eq!(keys("de", false).last(), Some("Clear"));
    }

    #[test]
    fn every_letter_is_there_once_and_all_fit_on_the_screen() {
        for language in ["el", "ru", "uk", "bg", "he", "ar", "ur", "en"] {
            let mut all: Vec<&str> = keys(language, false).collect();
            assert!(all.len() <= MOST, "{language} has {} keys", all.len());
            let count = all.len();
            all.sort_unstable();
            all.dedup();
            assert_eq!(all.len(), count, "{language} has a letter twice");
        }
    }
}
