//! Subtitles in another language, for the phone app's `SubtitleTranslation`. It downloads the files; this reads them
//! and translates.

use std::fs::File;
use std::io::Read;
use std::path::Path;
use std::sync::{Arc, Mutex, PoisonError};

use jni::JNIEnv;
use jni::objects::{JLongArray, JObject, JObjectArray, JString};
use jni::sys::{jboolean, jint};
use nuvio_translate::captions::Cue;
use nuvio_translate::detection::{corrected, detect};
use nuvio_translate::languages::{Language, Pair, better_route, route};
use nuvio_translate::{Chain, suits_large};

use crate::{or_fall_back, read_strings};

/// What translates between the pair of languages that was loaded last. Two at once would take a lot of memory.
static CHAIN: Mutex<Option<(String, Arc<Chain>)>> = Mutex::new(None);
/// The same with a larger model that translates better. It is there beside the other one.
static BETTER: Mutex<Option<(String, Arc<Chain>)>> = Mutex::new(None);

/// The codes of all languages, one per line.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_translationLanguages<'local>(
    mut env: JNIEnv<'local>,
    _: JObject,
) -> JString<'local> {
    or_fall_back(&mut env, JString::default(), |env| {
        let codes: Vec<&str> = Language::all().map(|language| language.code).collect();
        env.new_string(codes.join("\n"))
    })
}

/// The code for the language that a subtitle is named after, or that its `text` is clearly in. Null when neither says.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_translationLanguage<'local>(
    mut env: JNIEnv<'local>,
    _: JObject,
    name: JString,
    text: JString,
) -> JString<'local> {
    or_fall_back(&mut env, JString::default(), |env| {
        let (name, text): (String, String) = (env.get_string(&name)?.into(), env.get_string(&text)?.into());
        let found = Language::find(&name).map(|named| corrected(named, &text)).or_else(|| detect(&text));
        found.map_or(Ok(JString::default()), |language| env.new_string(language.code))
    })
}

/// The way from one language to another. A `better` one is only given to a device that can take it.
fn way(from: &str, to: &str, better: bool) -> Option<(Vec<&'static Pair>, Language)> {
    let (from, to) = Language::find(from).zip(Language::find(to))?;
    let way =
        if better { better_route(from, to).filter(|_| suits_large(memory("MemTotal:"))) } else { route(from, to) };
    way.map(|way| (way, to))
}

/// What a better model needs of the memory that is free, in kilobytes.
const ROOM: u64 = 600_000;

/// In kilobytes.
fn memory(name: &str) -> Option<u64> {
    let info = std::fs::read_to_string("/proc/meminfo").ok()?;
    info.lines().find_map(|line| line.strip_prefix(name))?.split_whitespace().next()?.parse().ok()
}

/// The files that translate `from` one language `to` another: address, SHA-256 and size of each on a line. Empty when
/// they are the same language, null when there is no way. The `better` ones are null, too, when this device can't take
/// them.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_translationFiles<'local>(
    mut env: JNIEnv<'local>,
    _: JObject,
    from: JString,
    to: JString,
    better: jboolean,
) -> JString<'local> {
    or_fall_back(&mut env, JString::default(), |env| {
        let (from, to): (String, String) = (env.get_string(&from)?.into(), env.get_string(&to)?.into());
        let Some((way, _)) = way(&from, &to, better != 0) else { return Ok(JString::default()) };
        let files = way.iter().flat_map(|pair| pair.files.iter().map(|file| (file.url(pair.is_large()), file)));
        let lines: Vec<String> = files.map(|(url, file)| format!("{url} {} {}", file.sha256, file.bytes)).collect();
        env.new_string(lines.join("\n"))
    })
}

/// Reads the files of a pair of languages from `folder`, where each is named after its SHA-256. False when one is
/// missing or damaged. What is `better` is loaded beside the other, or not at all while little memory is free.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_loadTranslation(
    mut env: JNIEnv,
    _: JObject,
    from: JString,
    to: JString,
    folder: JString,
    better: jboolean,
) -> jboolean {
    or_fall_back(&mut env, false, |env| {
        let mut read = |text: &JString| env.get_string(text).map(String::from);
        let (from, to, folder) = (read(&from)?, read(&to)?, read(&folder)?);
        let pair = format!("{from} {to}");
        let better = better != 0;
        if !better {
            // It may be for other languages, and is loaded after this one anyway.
            *BETTER.lock().unwrap_or_else(PoisonError::into_inner) = None;
        }
        let chain = if better { &BETTER } else { &CHAIN };
        let mut loaded = chain.lock().unwrap_or_else(PoisonError::into_inner);
        if loaded.as_ref().is_some_and(|(known, _)| *known == pair) {
            return Ok(true);
        }
        *loaded = None;
        *loaded = load(&from, &to, better, Path::new(&folder)).map(|chain| (pair, Arc::new(chain)));
        Ok(loaded.is_some())
    })
    .into()
}

fn load(from: &str, to: &str, better: bool, folder: &Path) -> Option<Chain> {
    if better && memory("MemAvailable:").is_some_and(|free| free < ROOM) {
        return None;
    }
    let (route, to) = way(from, to, better).filter(|(route, _)| !route.is_empty())?;
    let contents = |file: &nuvio_translate::languages::File| {
        let mut contents = Vec::new();
        flate2::read::GzDecoder::new(File::open(folder.join(file.sha256))?).read_to_end(&mut contents)?;
        Ok(contents)
    };
    Chain::read(&route, to, contents).ok()
}

/// Gives back the memory of the loaded languages, or only that of what is `better`.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_unloadTranslation(
    _: JNIEnv,
    _: JObject,
    better: jboolean,
) {
    *BETTER.lock().unwrap_or_else(PoisonError::into_inner) = None;
    if better != 0 {
        return;
    }
    *CHAIN.lock().unwrap_or_else(PoisonError::into_inner) = None;
}

/// Translates lines that follow each other, with the times they start and end. Null after a failure, and when what is `better`
/// isn't loaded.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_translate<'local>(
    mut env: JNIEnv<'local>,
    _: JObject,
    starts_ms: JLongArray,
    ends_ms: JLongArray,
    texts: JObjectArray,
    threads: jint,
    better: jboolean,
) -> JObjectArray<'local> {
    or_fall_back(&mut env, JObjectArray::default(), |env| {
        let texts = read_strings(env, &texts)?;
        let (mut starts, mut ends) = (vec![0; texts.len()], vec![0; texts.len()]);
        env.get_long_array_region(&starts_ms, 0, &mut starts)?;
        env.get_long_array_region(&ends_ms, 0, &mut ends)?;
        let times = starts.into_iter().zip(ends);
        let cues: Vec<Cue> = times.zip(texts).map(|((start, end), text)| Cue { start, end, text }).collect();
        // The lock isn't held while it works, so that another language can be chosen meanwhile.
        let chain = if better != 0 { &BETTER } else { &CHAIN };
        let chain = chain.lock().unwrap_or_else(PoisonError::into_inner).as_ref().map(|(_, chain)| Arc::clone(chain));
        let chain = chain.ok_or(jni::errors::Error::NullPtr("no languages are loaded"))?;
        let translated = chain.translate(&cues, usize::try_from(threads).unwrap_or(1));
        let out = env.new_object_array(translated.len() as jint, "java/lang/String", JObject::null())?;
        for (index, text) in translated.iter().enumerate() {
            let text = env.new_string(text)?;
            let text = env.auto_local(text);
            env.set_object_array_element(&out, index as jint, &text)?;
        }
        Ok(out)
    })
}
