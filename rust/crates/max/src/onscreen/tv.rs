//! What Android's player asks for, in `PlayerActivity.kt` and `OnScreen.kt`.

use jni::EnvUnowned;
use jni::objects::{JByteArray, JObject, JString};
use jni::sys::{jboolean, jint};
use nuvio_faces::Order;
use serde_json::json;

use super::{Frame, go_on, pause, shown, stage};
use crate::pictures::file_of;

/// `PlayerActivity.look`: the paused picture, or nothing when the TV gives none.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_nuviomax_tv_PlayerActivity_look<'local>(
    mut env: EnvUnowned<'local>,
    _activity: JObject<'local>,
    pixels: JByteArray<'local>,
    width: jint,
    height: jint,
    hdr: jboolean,
) {
    let bytes = env.with_env(|env| env.convert_byte_array(&pixels));
    let jni::Outcome::Ok(pixels) = bytes.into_outcome() else { return pause(None) };
    let (width, height) = (width.max(0) as usize, height.max(0) as usize);
    let whole = width > 0 && height > 0 && pixels.len() == width * height * 4;
    pause(whole.then_some(Frame { pixels, width, height, order: Order::Rgba, pq: hdr }));
}

/// `PlayerActivity.found`: who to show, as JSON. Nothing while nobody is known.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_nuviomax_tv_PlayerActivity_found<'local>(
    mut env: EnvUnowned<'local>,
    _activity: JObject<'local>,
) -> JString<'local> {
    let shown = shown();
    let folder = stage().pictures.clone();
    let people: Vec<_> = shown
        .people
        .iter()
        .map(|person| {
            let photo = person.photo.as_ref().map(|photo| file_of(&folder, photo)).filter(|file| file.exists());
            json!({
                "name": person.name,
                "role": person.role,
                "initials": crate::page::initials(&person.name),
                "photo": photo.map(|file| file.to_string_lossy().into_owned()).unwrap_or_default(),
            })
        })
        .collect();
    let text = if people.is_empty() {
        String::new()
    } else {
        json!({ "heading": shown.heading, "people": people }).to_string()
    };
    env.with_env(|env| env.new_string(&text)).resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

/// `PlayerActivity.goOn`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_nuviomax_tv_PlayerActivity_goOn<'local>(_: EnvUnowned<'local>, _: JObject<'local>) {
    go_on();
}

/// `PlayerActivity.heard`: the language of the chosen sound, or nothing when the video doesn't say.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_nuviomax_tv_PlayerActivity_heard<'local>(
    mut env: EnvUnowned<'local>,
    _activity: JObject<'local>,
    language: JString<'local>,
) {
    let language = env.with_env(|env| language.try_to_string(env));
    if let jni::Outcome::Ok(language) = language.into_outcome() {
        stage().heard = Some(language).filter(|language| !language.is_empty());
    }
}
