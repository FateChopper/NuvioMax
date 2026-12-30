//! A small language model that turns a text into a point, so that texts about the same thing lie close together. It
//! needs a fraction of a millisecond, so every search uses it, also on a TV.
//!
//! The numbers are those of minishlab/potion-retrieval-32M (MIT), 128 per word part, in 8 bits. The file holds the
//! count of word parts, the numbers for each, the length of the word list, that list, a scale for each word part, and
//! the numbers. It understands English best.

use std::collections::HashMap;
use std::sync::LazyLock;

#[cfg(not(any(target_os = "macos", target_os = "android")))]
static FILE: &[u8] = include_bytes!("../search/meaning.bin");
/// The Mac app holds a program for each kind of Mac, and this only once, beside them. Without it no word is known.
#[cfg(target_os = "macos")]
static FILE: LazyLock<Vec<u8>> = LazyLock::new(|| {
    let file =
        std::env::current_exe().ok().and_then(|program| Some(program.parent()?.join("../Resources/meaning.bin")));
    file.and_then(|file| std::fs::read(file).ok()).unwrap_or_else(|| vec![0; 12])
});
/// The Android app holds a library for each kind of processor, and this only once, among its assets.
#[cfg(target_os = "android")]
static FILE: LazyLock<Vec<u8>> = LazyLock::new(|| crate::android::asset(c"meaning.bin").unwrap_or_else(|| vec![0; 12]));
const LONGEST_WORD: usize = 100;

pub type Point = Vec<f32>;

struct Model {
    size: usize,
    words: HashMap<&'static str, usize>,
    scales: &'static [u8],
    numbers: &'static [u8],
}

static MODEL: LazyLock<Model> = LazyLock::new(|| {
    let count = |at: usize| u32::from_le_bytes([FILE[at], FILE[at + 1], FILE[at + 2], FILE[at + 3]]) as usize;
    let (words, size, list) = (count(0), count(4), count(8));
    let (list, rest) = FILE[12..].split_at(list);
    let (scales, numbers) = rest.split_at(words * 4);
    let list = std::str::from_utf8(list).expect("the word list is text");
    Model { size, words: list.split('\n').enumerate().map(|(at, word)| (word, at)).collect(), scales, numbers }
});

/// None when it knows none of the words.
pub fn of(text: &str) -> Option<Point> {
    let mut sum = vec![0f32; MODEL.size];
    parts(text).into_iter().flatten().for_each(|part| add(&mut sum, part));
    as_long_as_one(sum).map(|(point, _)| point)
}

/// The point of each word, and how much the word says.
pub fn words(text: &str) -> Vec<(Point, f32)> {
    let point = |word: Vec<usize>| {
        let mut sum = vec![0f32; MODEL.size];
        word.into_iter().for_each(|part| add(&mut sum, part));
        as_long_as_one(sum)
    };
    parts(text).into_iter().filter_map(point).collect()
}

fn add(sum: &mut [f32], part: usize) {
    let scale = &MODEL.scales[part * 4..][..4];
    let scale = f32::from_le_bytes([scale[0], scale[1], scale[2], scale[3]]);
    for (sum, number) in sum.iter_mut().zip(&MODEL.numbers[part * MODEL.size..]) {
        *sum += f32::from(*number as i8) * scale;
    }
}

fn as_long_as_one(sum: Vec<f32>) -> Option<(Point, f32)> {
    let length = sum.iter().map(|number| number * number).sum::<f32>().sqrt();
    (length > 0.0).then(|| (sum.into_iter().map(|number| number / length).collect(), length))
}

/// How well each word that was asked for has one like it in the text, 1 for all of them.
pub fn covered(asked: &[(Point, f32)], text: &[(Point, f32)]) -> f32 {
    let best = |word: &Point| text.iter().map(|(other, _)| near(word, other)).fold(0.0, f32::max);
    let all: f32 = asked.iter().map(|(_, says)| says).sum();
    asked.iter().map(|(word, says)| best(word) * says).sum::<f32>() / all.max(f32::EPSILON)
}

/// 1 for the same meaning, about 0 for nothing in common.
pub fn near(one: &[f32], other: &[f32]) -> f32 {
    one.iter().zip(other).map(|(one, other)| one * other).sum()
}

/// Splits a text into the parts of words that the model has numbers for, the longest first. One list for each word.
fn parts(text: &str) -> Vec<Vec<usize>> {
    let mut parts = Vec::new();
    for word in split(&text.to_lowercase()) {
        let letters: Vec<char> = word.chars().collect();
        let (mut found, mut from) = (Vec::new(), 0);
        while from < letters.len() {
            let known = (from + 1..=letters.len()).rev().find_map(|to| {
                let part: String =
                    if from == 0 { "" } else { "##" }.chars().chain(letters[from..to].iter().copied()).collect();
                Some((*MODEL.words.get(part.as_str())?, to))
            });
            // A word with an unknown part says nothing.
            let Some((part, to)) = known else {
                found.clear();
                break;
            };
            found.push(part);
            from = to;
        }
        if !found.is_empty() {
            parts.push(found);
        }
    }
    parts
}

fn split(text: &str) -> Vec<String> {
    let (mut words, mut word) = (Vec::new(), String::new());
    // A space ends the last one.
    for letter in text.chars().chain([' ']) {
        if ('\u{300}'..='\u{36f}').contains(&letter) {
            continue;
        }
        if letter.is_alphanumeric() && !stands_alone(letter) {
            word.push(plain_letter(letter));
            continue;
        }
        if !word.is_empty() && word.chars().count() <= LONGEST_WORD {
            words.push(std::mem::take(&mut word));
        }
        word.clear();
        if !letter.is_whitespace() && !letter.is_control() {
            words.push(letter.to_string());
        }
    }
    words
}

/// Chinese characters are words of their own.
fn stands_alone(letter: char) -> bool {
    matches!(letter, '\u{3400}'..='\u{4dbf}' | '\u{4e00}'..='\u{9fff}' | '\u{f900}'..='\u{faff}')
}

const ACCENTED: &str = "àáâãäåçèéêëìíîïñòóôõöùúûüýÿāăąćĉċčďēĕėęěĝğġģĥĩīĭįĵķĺļľńņňōŏőŕŗřśŝşšţťũūŭůűųŵŷźżžơưǎǐǒǔșț";
const PLAIN: &str = "aaaaaaceeeeiiiinooooouuuuyyaaaccccdeeeeegggghiiiijklllnnnooorrrssssttuuuuuuwyzzzouaioust";

fn plain_letter(letter: char) -> char {
    if letter.is_ascii() {
        return letter;
    }
    let at = ACCENTED.chars().position(|accented| accented == letter);
    at.map_or(letter, |at| char::from(PLAIN.as_bytes()[at]))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn texts_about_the_same_lie_close_together() {
        let alike = |one: &str, other: &str| near(&of(one).unwrap(), &of(other).unwrap());
        let jaws = "A giant great white shark terrorises the beaches of a small island town.";
        assert!(alike("sharks attacking swimmers", jaws) > 0.33);
        assert!(alike("cooking in a kitchen", jaws) < 0.2);
        assert!((alike("Amélie", "amelie") - 1.0).abs() < 0.001);
        assert_eq!(of("  "), None);
    }

    #[test]
    fn every_accent_has_its_letter() {
        assert_eq!(ACCENTED.chars().count(), PLAIN.len());
        assert_eq!(MODEL.numbers.len(), MODEL.words.len() * MODEL.size);
    }
}
