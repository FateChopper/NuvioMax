//! Translates subtitles on the device: no account, no key, and nothing leaves it but the download of a model.
//!
//! [`languages`] says which files are needed, [`Chain`] translates with them and [`captions`] does what is special about
//! subtitles. The models are made by Mozilla for the page translation of Firefox (Mozilla Public License 2.0).

pub mod captions;
pub mod detection;
mod kernel;
pub mod languages;
mod model;
mod shortlist;
mod vocabulary;

use anyhow::{Context, Result, ensure};
use captions::{Cue, translate_cues};
use languages::{Kind, Language, Pair};
use model::Model;
use shortlist::Shortlist;
use vocabulary::Vocabulary;

/// Translates from one language to another.
pub struct Translator {
    model: Model,
    shortlist: Option<Shortlist>,
    source: Vocabulary,
    /// None when both languages use the same.
    target: Option<Vocabulary>,
}

impl Translator {
    /// From the contents of the files.
    pub fn read(model: &[u8], shortlist: Option<&[u8]>, source: &[u8], target: Option<&[u8]>) -> Result<Self> {
        let translator = Self {
            model: Model::read(model)?,
            shortlist: shortlist.map(Shortlist::read).transpose()?,
            source: Vocabulary::read(source)?,
            target: target.map(Vocabulary::read).transpose()?,
        };
        let words = translator.target.as_ref().unwrap_or(&translator.source).len();
        ensure!(words >= translator.model.words(), "The model and its vocabulary don't belong together");
        Ok(translator)
    }

    /// A large model, from its contents and the words of both languages.
    pub fn read_large(model: impl std::io::Read, source: &[u8], target: &[u8]) -> Result<Self> {
        let translator = Self {
            model: Model::read_large(model)?,
            shortlist: None,
            source: Vocabulary::read(source)?,
            target: Some(Vocabulary::read(target)?),
        };
        let words = translator.target.as_ref().map_or(0, Vocabulary::len);
        ensure!(words == translator.model.words(), "The model and its vocabulary don't belong together");
        Ok(translator)
    }

    /// Translates sentences that belong together. They share the words to choose from, which suits them better than
    /// what the word list has for each sentence alone.
    pub fn translate(&self, texts: &[&str]) -> Vec<String> {
        let sentences: Vec<_> = texts.iter().map(|text| self.source.encode(text)).collect();
        let words = self.model.words();
        let choice = match &self.shortlist {
            Some(list) => list.choose(&sentences.concat(), self.model.shares_words(), words),
            None => (0..words as u32).collect(),
        };
        let target = self.target.as_ref().unwrap_or(&self.source);
        let spoken: Vec<&[u32]> = sentences.iter().filter(|words| !words.is_empty()).map(Vec::as_slice).collect();
        let mut translations = self.model.translate(&spoken, &choice).into_iter();
        let mut translate = |sentence: &Vec<u32>| match sentence.is_empty() {
            true => String::new(),
            false => target.decode(&translations.next().unwrap_or_default()),
        };
        sentences.iter().map(&mut translate).collect()
    }
}

/// How many captions share the words to choose from.
const TOGETHER: usize = 24;

/// The way from one language to another, over English when neither is English.
pub struct Chain {
    steps: Vec<Translator>,
    to: Language,
}

impl Chain {
    /// `file` gives the uncompressed contents of each file of `route`. It is asked for one part of a large model after
    /// the other, so that they never take memory together.
    pub fn read(
        route: &[&Pair],
        to: Language,
        mut file: impl FnMut(&languages::File) -> Result<Vec<u8>>,
    ) -> Result<Self> {
        let mut steps = Vec::new();
        for pair in route {
            if pair.is_large() {
                let mut get =
                    |kind| file(pair.files.iter().find(|file| file.kind == kind).context("There is no vocabulary")?);
                let (source, target) = (get(Kind::SourceVocabulary)?, get(Kind::TargetVocabulary)?);
                let parts = pair.files.iter().filter(|file| file.kind == Kind::Large);
                let parts = Parts { left: parts.map(&mut file), now: Default::default() };
                steps.push(Translator::read_large(parts, &source, &target)?);
                continue;
            }
            let mut get = |kind| pair.files.iter().find(|file| file.kind == kind).map(&mut file).transpose();
            let model = get(Kind::Model)?.context("There is no model")?;
            let words = get(Kind::Words)?;
            let source = match get(Kind::Vocabulary)? {
                Some(both) => both,
                None => get(Kind::SourceVocabulary)?.context("There is no vocabulary")?,
            };
            steps.push(Translator::read(&model, words.as_deref(), &source, get(Kind::TargetVocabulary)?.as_deref())?);
        }
        Ok(Self { steps, to })
    }

    /// Translates captions that follow each other, on up to `threads` threads. Gives as many texts as there are captions.
    pub fn translate(&self, cues: &[Cue], threads: usize) -> Vec<String> {
        translate_cues(cues, self.to, |sentences| {
            let mut texts: Vec<String> = sentences.iter().map(|sentence| (*sentence).to_owned()).collect();
            for step in &self.steps {
                texts = step.translate_many(&texts, threads);
            }
            texts
        })
    }
}

/// Files read as one, each only when it is its turn.
struct Parts<I> {
    left: I,
    now: std::io::Cursor<Vec<u8>>,
}

impl<I: Iterator<Item = Result<Vec<u8>>>> std::io::Read for Parts<I> {
    fn read(&mut self, room: &mut [u8]) -> std::io::Result<usize> {
        loop {
            let read = self.now.read(room)?;
            if read > 0 || room.is_empty() {
                return Ok(read);
            }
            // The part before goes first.
            self.now = Default::default();
            match self.left.next() {
                Some(part) => self.now = std::io::Cursor::new(part.map_err(std::io::Error::other)?),
                None => return Ok(0),
            }
        }
    }
}

/// Whether this device can calculate fast enough for a large model, and has the memory. `memory` is in kilobytes, where
/// it is known.
pub fn suits_large(memory: Option<u64>) -> bool {
    /// What a device sold with 3 GB says it has, or more.
    const LEAST: u64 = 2_600_000;
    cfg!(target_pointer_width = "64") && kernel::is_fast() && memory.is_none_or(|memory| memory >= LEAST)
}

impl Translator {
    fn translate_many(&self, texts: &[String], threads: usize) -> Vec<String> {
        // A few captions are shared out too, so that the first ones are there soon.
        // Without a word list they have nothing to share, so even fewer do.
        let least = if self.shortlist.is_some() { TOGETHER / 3 } else { 2 };
        let size = texts.len().div_ceil(threads.max(1)).clamp(least, TOGETHER);
        let groups: Vec<Vec<&str>> =
            texts.chunks(size).map(|group| group.iter().map(String::as_str).collect()).collect();
        let each = groups.len().div_ceil(threads.max(1)).max(1);
        std::thread::scope(|scope| {
            let work = groups.chunks(each).map(|groups| {
                scope.spawn(move || groups.iter().flat_map(|group| self.translate(group)).collect::<Vec<_>>())
            });
            let work: Vec<_> = work.collect();
            work.into_iter().flat_map(|thread| thread.join().unwrap_or_default()).collect()
        })
    }
}
