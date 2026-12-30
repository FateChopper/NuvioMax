//! Whether every text that is written anywhere in the app has its words in every language.
//!
//! Reads the source of the screens, of the app and of its Kotlin part. A text that is new there needs a line in every
//! `lang/*.tsv`, or one in `not-words.txt` when nobody ever sees it, or when it is a name.

use std::collections::{BTreeMap, BTreeSet, HashSet};
use std::path::{Path, PathBuf};

use super::{BETWEEN, LANGUAGES};

/// Files without a text for people: shaders, sound and picture work, and words that search in other lists.
const SILENT: &[&str] = &[
    "/tongues",
    "/tests.rs",
    "/asking/titles.rs",
    "/topics.rs",
    "/sports.rs",
    "/countries.rs",
    "/icons.slint",
    "/sample.slint",
    "/mpv",
    "/scaling",
    "/gl.rs",
    "/pace",
    "/repairs",
    "/motion/",
    "/motion.rs",
    "/upscale",
    "/canvas",
    "/film_glass",
    "/light",
    "/wallpaper",
    "/main.rs",
    "/exchange",
    "/frames",
    "/placement",
    "/cast/",
    "/immersion",
    "/speakers",
    "/picture",
    "/tint",
    "/dev",
    "/boot",
    "/clock",
    "/intros",
    "/dictionary",
    "/kitsu",
    "/posters",
    "/look",
    "/spatial",
    "/models.rs",
    "Shader",
    "Renderer.kt",
    "UpscaleModels.kt",
    "UpscaleSteps.kt",
    "UpscaleSpeedTest.kt",
    "CertificateVerifier.kt",
];
/// What comes right before a text that only the code reads.
const FOR_THE_CODE: &[&str] = &[
    "println!(",
    "panic!(",
    "unreachable!(",
    "debug!(",
    "expect(",
    "header(",
    "var(",
    "var_os(",
    ".get(",
    "with(",
    "contains(",
    "find(",
    "split(",
    "join(",
    "env!(",
    "jni_str!(",
    "image-url(",
    "import ",
    "from ",
    "System.loadLibrary(",
];

fn files(folder: &Path, found: &mut Vec<PathBuf>) {
    for entry in std::fs::read_dir(folder).into_iter().flatten().flatten() {
        let path = entry.path();
        if path.is_dir() {
            files(&path, found);
        } else if path.extension().is_some_and(|kind| ["rs", "slint", "kt"].iter().any(|own| kind == *own)) {
            found.push(path);
        }
    }
}

/// Every text in a source, with what stands before it, and `{}` for each gap in it.
fn texts(source: &str) -> Vec<(String, String)> {
    let letters: Vec<char> = source.chars().collect();
    let at = |place: usize| letters.get(place).copied().unwrap_or('\0');
    let starts = |place: usize, what: &str| what.chars().enumerate().all(|(more, letter)| at(place + more) == letter);
    let (mut found, mut here) = (Vec::new(), 0);
    while here < letters.len() {
        if starts(here, "//") {
            while here < letters.len() && at(here) != '\n' {
                here += 1;
            }
        } else if starts(here, "/*") {
            while here < letters.len() && !starts(here, "*/") {
                here += 1;
            }
            here += 2;
        } else if starts(here, "\"\"\"") {
            here += 3;
            while here < letters.len() && !starts(here, "\"\"\"") {
                here += 1;
            }
            here += 3;
        } else if starts(here, "r#\"") || (starts(here, "r\"") && !at(here.saturating_sub(1)).is_alphanumeric()) {
            let end = if at(here + 1) == '#' { "\"#" } else { "\"" };
            here += end.len() + 1;
            while here < letters.len() && !starts(here, end) {
                here += 1;
            }
            here += end.len();
        } else if at(here) == '\'' && (at(here + 2) == '\'' && at(here + 1) != '\\') {
            here += 3;
        } else if at(here) == '\'' && at(here + 1) == '\\' {
            here += 3;
            while here < letters.len() && at(here) != '\'' {
                here += 1;
            }
            here += 1;
        } else if at(here) == '"' {
            let before: String = letters[here.saturating_sub(48)..here].iter().collect();
            let (mut text, mut deep) = (String::new(), 0);
            here += 1;
            while here < letters.len() && (at(here) != '"' || deep > 0) {
                let letter = at(here);
                here += 1;
                match letter {
                    '\\' if at(here) == 'u' && at(here + 1) == '{' => {
                        let code: String = letters[here + 2..].iter().take_while(|letter| **letter != '}').collect();
                        here += code.len() + 3;
                        text.extend(u32::from_str_radix(&code, 16).ok().and_then(char::from_u32));
                    }
                    '\\' if at(here) == 'u' => {
                        let code: String = letters[here + 1..].iter().take(4).collect();
                        here += 5;
                        text.extend(u32::from_str_radix(&code, 16).ok().and_then(char::from_u32));
                    }
                    '\\' if at(here) == '\n' => {
                        while at(here).is_whitespace() {
                            here += 1;
                        }
                    }
                    '\\' if at(here) == '{' => {}
                    '\\' => {
                        text.push(if at(here) == 'n' { '\n' } else { at(here) });
                        here += 1;
                    }
                    // Kotlin's "$name".
                    '$' if deep == 0 && at(here).is_ascii_alphabetic() => {
                        while at(here).is_ascii_alphanumeric() {
                            here += 1;
                        }
                        text.push_str("{}");
                    }
                    '$' if deep == 0 && at(here) == '{' => {}
                    '{' => {
                        deep += 1;
                        if deep == 1 {
                            text.push_str("{}");
                        }
                    }
                    '}' if deep > 0 => deep -= 1,
                    letter if deep == 0 => text.push(letter),
                    _ => {}
                }
            }
            here += 1;
            found.push((before, text));
        } else {
            here += 1;
        }
    }
    found
}

/// Whether it reads like something for people: a sentence, or one word that starts large.
fn is_for_people(text: &str) -> bool {
    let bare = text.replace("{}", "");
    if !bare.as_bytes().windows(2).any(|two| two.iter().all(u8::is_ascii_alphabetic)) {
        return false;
    }
    let word = |text: &str| {
        let text = text.trim_end_matches(['…', '.', ':']);
        let mut letters = text.chars();
        letters.next().is_some_and(|letter| letter.is_ascii_uppercase())
            && letters.next().is_some()
            && text.chars().skip(1).all(|letter| letter.is_ascii_lowercase() || letter == '-')
    };
    word(text) || text.split(' ').filter(|part| part.chars().any(char::is_alphabetic)).count() > 1
}

fn lines(language: &str) -> BTreeMap<String, String> {
    let file = Path::new(env!("CARGO_MANIFEST_DIR")).join("lang").join(format!("{language}.tsv"));
    let text = std::fs::read_to_string(&file).unwrap_or_else(|error| panic!("{}: {error}", file.display()));
    text.lines()
        .map(|line| line.split_once('\t').unwrap_or_else(|| panic!("{language}: no tab in {line:?}")))
        .map(|(english, own)| (english.to_owned(), own.to_owned()))
        .collect()
}

/// Whether the text is one of these with only numbers and signs, or other gaps, in the gaps.
fn is_known(text: &str, whole: &BTreeMap<String, String>, patterns: &[Vec<String>]) -> bool {
    whole.contains_key(text)
        || patterns.iter().any(|parts| {
            super::between(text, parts).is_some_and(|gaps| !gaps.concat().contains(|c: char| c.is_ascii_alphabetic()))
        })
}

#[test]
fn every_text_in_the_source_has_words() {
    let whole = lines("de");
    let patterns: Vec<Vec<String>> = whole
        .keys()
        .filter(|line| line.contains("{}"))
        .map(|line| line.split("{}").map(str::to_owned).collect())
        .collect();
    let never: HashSet<&str> = include_str!("not-words.txt").lines().filter(|line| !line.starts_with("# ")).collect();
    let home = Path::new(env!("CARGO_MANIFEST_DIR"));
    let mut sources = Vec::new();
    for folder in ["src", "ui", "android/app/src/main/java"] {
        files(&home.join(folder), &mut sources);
    }
    let (mut missing, mut seen) = (BTreeSet::new(), 0);
    for file in sources {
        let name = file.strip_prefix(home).unwrap_or(&file).to_string_lossy().replace('\\', "/");
        if SILENT.iter().any(|silent| name.contains(silent)) {
            continue;
        }
        let source = std::fs::read_to_string(&file).expect("the source can be read").replace("\r\n", "\n");
        // The tests of a file come last in it.
        let tests =
            ["mod", "pub mod"].iter().filter_map(|start| source.find(&format!("\n#[cfg(test)]\n{start} "))).min();
        let source = &source[..tests.unwrap_or(source.len())];
        let texts = texts(source);
        for (place, (before, text)) in texts.iter().enumerate() {
            let line = before.rsplit('\n').next().unwrap_or_default();
            if FOR_THE_CODE.iter().any(|code| before.trim_end().ends_with(code.trim_end())) || line.contains("Log.") {
                continue;
            }
            // The two halves of a heading are looked up as one line.
            let one = |first: usize| {
                let (Some((_, name)), Some((_, kind))) = (texts.get(first), texts.get(first + 1)) else { return false };
                whole.contains_key(&format!("{name} {kind}"))
            };
            if one(place) || place > 0 && one(place - 1) {
                continue;
            }
            let mut parts = vec![text.clone()];
            for gap in BETWEEN.into_iter().chain(["\n"]) {
                parts = parts.iter().flat_map(|part| part.split(gap).map(str::to_owned)).collect();
            }
            for part in parts.iter().map(|part| part.trim()).filter(|part| is_for_people(part)) {
                seen += 1;
                if !is_known(part, &whole, &patterns) && !never.contains(part) {
                    missing.insert(format!("{part}\t{name}"));
                }
            }
        }
    }
    assert!(seen > 1500, "only {seen} texts were found, so the search is broken");
    if let Some(file) = std::env::var_os("NUVIO_MAX_MISSING") {
        std::fs::write(file, missing.iter().map(|line| format!("{line}\n")).collect::<String>())
            .expect("it is written");
    }
    let shown: Vec<&str> = missing.iter().take(40).map(String::as_str).collect();
    assert!(
        missing.is_empty(),
        "{} texts have no words. Add them to every lang/*.tsv, or to src/tongues/not-words.txt when nobody sees them or \
         they are names:\n{}",
        missing.len(),
        shown.join("\n")
    );
}

/// `themes.json` isn't among the sources, but each theme's line stands on the Themes page.
#[test]
fn every_theme_has_words() {
    let whole = lines("de");
    let file: serde_json::Value = serde_json::from_str(include_str!("../../ui/themes.json")).expect("it is JSON");
    let themes = file["themes"].as_array().expect("the themes");
    assert!(!themes.is_empty());
    for theme in themes {
        let line = theme["tagline"].as_str().expect("a line");
        assert!(whole.contains_key(line), "{line:?} has no words. Add it to every lang/*.tsv.");
    }
}

#[test]
fn every_language_has_the_same_lines() {
    let first = lines("de");
    for (code, name) in LANGUAGES.iter().filter(|(code, _)| *code != "en") {
        let own = lines(code);
        let missing: Vec<_> = first.keys().filter(|line| !own.contains_key(*line)).take(20).collect();
        assert!(missing.is_empty(), "{name} has no words for {missing:#?}");
        let extra: Vec<_> = own.keys().filter(|line| !first.contains_key(*line)).take(20).collect();
        assert!(extra.is_empty(), "only {name} has words for {extra:#?}");
        let empty: Vec<_> = own.iter().filter(|(_, own)| own.trim().is_empty()).map(|(line, _)| line).collect();
        assert!(empty.is_empty(), "{name} has nothing for {empty:#?}");
    }
    let files = std::fs::read_dir(Path::new(env!("CARGO_MANIFEST_DIR")).join("lang")).expect("the languages").count();
    assert_eq!(files, LANGUAGES.len() - 1, "every file of lang/ is in LANGUAGES");
}
