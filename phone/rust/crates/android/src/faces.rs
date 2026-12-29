//! Who is in a paused picture, for the phone app's `AndroidFaceReader`. It gets the photos and the file of the network;
//! this compares.

use std::sync::{Mutex, MutexGuard, PoisonError};

use jni::JNIEnv;
use jni::errors::{Error, Result};
use jni::objects::{JByteArray, JFloatArray, JIntArray, JObject, JString};
use jni::sys::{jboolean, jint};
use nuvio_faces::{Eyes, Order, Picture, Print, Threads, model};

use crate::or_fall_back;

static EYES: Mutex<Option<Eyes>> = Mutex::new(None);

fn eyes() -> MutexGuard<'static, Option<Eyes>> {
    EYES.lock().unwrap_or_else(PoisonError::into_inner)
}

/// What the app only takes as "it didn't work".
fn failed(_: impl std::fmt::Debug) -> Error {
    Error::NullPtr("the faces can't be compared")
}

/// Its name, SHA-256 and size.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_facesFile<'local>(
    mut env: JNIEnv<'local>,
    _: JObject,
) -> JString<'local> {
    or_fall_back(&mut env, JString::default(), |env| {
        env.new_string(format!("{} {} {}", model::NAME, model::SHA256, model::BYTES))
    })
}

/// Reads the network from `file`. False when it is missing or damaged.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_loadFaces(
    mut env: JNIEnv,
    _: JObject,
    file: JString,
    threads: jint,
) -> jboolean {
    or_fall_back(&mut env, false, |env| {
        let file: String = env.get_string(&file)?.into();
        // The old one goes first, so that there are never two in memory.
        *eyes() = None;
        let contents = std::fs::read(file).map_err(failed)?;
        *eyes() = Some(Eyes::open(contents, &Threads::new(threads.max(1) as usize)).map_err(failed)?);
        Ok(true)
    })
    .into()
}

#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_unloadFaces(_: JNIEnv, _: JObject) {
    *eyes() = None;
}

/// The print of the face in a photo, or null when there is none to be told.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_learnFace<'local>(
    mut env: JNIEnv<'local>,
    _: JObject,
    rgba: JByteArray,
    width: jint,
    height: jint,
) -> JFloatArray<'local> {
    or_fall_back(&mut env, JFloatArray::default(), |env| {
        let pixels = env.convert_byte_array(&rgba)?;
        let print =
            eyes().as_ref().ok_or(()).map_err(failed)?.learn(&picture(&pixels, width, height)?).map_err(failed)?;
        let Some(print) = print else { return Ok(JFloatArray::default()) };
        let array = env.new_float_array(print.values().len() as jint)?;
        env.set_float_array_region(&array, 0, print.values())?;
        Ok(array)
    })
}

/// The people in a picture, the surest first. `known` holds prints one after another, and `owners` whose each is.
#[unsafe(no_mangle)]
extern "system" fn Java_com_nuvio_app_core_rust_AndroidRustEngine_findFaces<'local>(
    mut env: JNIEnv<'local>,
    _: JObject,
    rgba: JByteArray,
    width: jint,
    height: jint,
    pq: jboolean,
    known: JFloatArray,
    owners: JIntArray,
) -> JIntArray<'local> {
    or_fall_back(&mut env, JIntArray::default(), |env| {
        let pixels = env.convert_byte_array(&rgba)?;
        let mut values = vec![0.0; env.get_array_length(&known)? as usize];
        env.get_float_array_region(&known, 0, &mut values)?;
        let mut whose = vec![0; env.get_array_length(&owners)? as usize];
        env.get_int_array_region(&owners, 0, &mut whose)?;
        let cast = by_person(&values, &whose);
        let found =
            eyes().as_ref().ok_or(()).map_err(failed)?.people(&picture(&pixels, width, height)?, pq != 0, &cast);
        let found: Vec<jint> = found.map_err(failed)?.into_iter().map(|person| person as jint).collect();
        let array = env.new_int_array(found.len() as jint)?;
        env.set_int_array_region(&array, 0, &found)?;
        Ok(array)
    })
}

fn picture(pixels: &[u8], width: jint, height: jint) -> Result<Picture<'_>> {
    let (width, height) = (width.max(0) as usize, height.max(0) as usize);
    Picture::new(pixels, width, height, width * 4, Order::Rgba).map_err(failed)
}

fn by_person(values: &[f32], owners: &[i32]) -> Vec<Vec<Print>> {
    let people = owners.iter().max().map_or(0, |last| (*last).max(0) as usize + 1);
    let mut cast = vec![Vec::new(); people];
    if !owners.is_empty() {
        let length = (values.len() / owners.len()).max(1);
        for (print, owner) in values.chunks_exact(length).zip(owners) {
            if let Some(person) = usize::try_from(*owner).ok().and_then(|owner| cast.get_mut(owner)) {
                person.push(Print::of(print));
            }
        }
    }
    cast
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn prints_go_to_their_people() {
        let cast = by_person(&[1.0, 0.0, 0.0, 1.0, 1.0, 1.0], &[0, 2, 0]);
        assert_eq!(cast.iter().map(Vec::len).collect::<Vec<_>>(), [2, 0, 1]);
        assert_eq!(cast[2][0], Print::of(&[0.0, 1.0]));
        assert!(by_person(&[], &[]).is_empty());
    }
}
