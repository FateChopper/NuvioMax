//! Subtitles in another language, for the phone app's `SubtitleTranslation`. It downloads the files; this reads them
//! and translates.

use std::fs::File;
use std::io::Read;
use std::path::Path;
use std::sync::{Arc, Mutex, PoisonError};

use jni::JNIEnv;
use jni::objects::{JLongArray, JObject, JObjectArray, JString};
use jni::sys::{jboolean, jint};
use nuvio_translate::Chain;
use nuvio_translate::captions::Cue;
use nuvio_translate::detection::{corrected, detect};
use nuvio_translate::languages::{BASE, Language, route};

use crate::{or_fall_back, read_strings};

/// What translates between the pair of languages that was loaded last. Two at once would take a lot of memory.
static CHAIN: Mutex<Option<(String, Arc<Chain>)>> = Mutex::new(None);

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

/// The files that translate `from` one language `to` another: address, SHA-256 and size of each on a line. Empty when
/// they are the same language, null when there is no way.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_translationFiles<'local>(
    mut env: JNIEnv<'local>,
    _: JObject,
    from: JString,
    to: JString,
) -> JString<'local> {
    or_fall_back(&mut env, JString::default(), |env| {
        let (from, to): (String, String) = (env.get_string(&from)?.into(), env.get_string(&to)?.into());
        let route = Language::find(&from).zip(Language::find(&to)).and_then(|(from, to)| route(from, to));
        let Some(route) = route else { return Ok(JString::default()) };
        let files = route.iter().flat_map(|pair| &pair.files);
        let lines: Vec<String> =
            files.map(|file| format!("{BASE}/{} {} {}", file.path, file.sha256, file.bytes)).collect();
        env.new_string(lines.join("\n"))
    })
}

/// Reads the files of a pair of languages from `folder`, where each is named after its SHA-256. False when one is
/// missing or damaged.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_loadTranslation(
    mut env: JNIEnv,
    _: JObject,
    from: JString,
    to: JString,
    folder: JString,
) -> jboolean {
    or_fall_back(&mut env, false, |env| {
        let mut read = |text: &JString| env.get_string(text).map(String::from);
        let (from, to, folder) = (read(&from)?, read(&to)?, read(&folder)?);
        let pair = format!("{from} {to}");
        let mut loaded = CHAIN.lock().unwrap_or_else(PoisonError::into_inner);
        if loaded.as_ref().is_some_and(|(known, _)| *known == pair) {
            return Ok(true);
        }
        *loaded = None;
        *loaded = load(&from, &to, Path::new(&folder)).map(|chain| (pair, Arc::new(chain)));
        Ok(loaded.is_some())
    })
    .into()
}

fn load(from: &str, to: &str, folder: &Path) -> Option<Chain> {
    let to = Language::find(to)?;
    let route = route(Language::find(from)?, to).filter(|route| !route.is_empty())?;
    let contents = |file: &nuvio_translate::languages::File| {
        let mut contents = Vec::new();
        flate2::read::GzDecoder::new(File::open(folder.join(file.sha256))?).read_to_end(&mut contents)?;
        Ok(contents)
    };
    Chain::read(&route, to, contents).ok()
}

/// Gives back the memory of the loaded languages.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_unloadTranslation(_: JNIEnv, _: JObject) {
    *CHAIN.lock().unwrap_or_else(PoisonError::into_inner) = None;
}

/// Translates lines that follow each other, with the times they start and end. Null after a failure.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_translate<'local>(
    mut env: JNIEnv<'local>,
    _: JObject,
    starts_ms: JLongArray,
    ends_ms: JLongArray,
    texts: JObjectArray,
    threads: jint,
) -> JObjectArray<'local> {
    or_fall_back(&mut env, JObjectArray::default(), |env| {
        let texts = read_strings(env, &texts)?;
        let (mut starts, mut ends) = (vec![0; texts.len()], vec![0; texts.len()]);
        env.get_long_array_region(&starts_ms, 0, &mut starts)?;
        env.get_long_array_region(&ends_ms, 0, &mut ends)?;
        let times = starts.into_iter().zip(ends);
        let cues: Vec<Cue> = times.zip(texts).map(|((start, end), text)| Cue { start, end, text }).collect();
        // The lock isn't held while it works, so that another language can be chosen meanwhile.
        let chain = CHAIN.lock().unwrap_or_else(PoisonError::into_inner).as_ref().map(|(_, chain)| Arc::clone(chain));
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
