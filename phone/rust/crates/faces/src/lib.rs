//! Tells which of a title's actors are in a picture of it, by comparing the faces in it with the actors' photos.
//!
//! Everything happens on the device, and only the few people a title names in its credits can be found. YuNet finds
//! the faces, and SFace turns each into numbers that are alike for pictures of the same person.

mod detect;
mod eyes;
mod recognise;

use std::sync::Arc;

use anyhow::{Result, ensure};
use rten::{RunOptions, ThreadPool};

pub use detect::{Face, Finder};
pub use eyes::Eyes;
pub use recognise::{Print, Recogniser};

/// The recogniser's file. It is too large to come with the app, so it is downloaded once. `tools/pack.py` makes it.
pub mod model {
    pub const NAME: &str = "faces-sface.onnx";
    pub const SHA256: &str = "c6edca2e3f130f308175f043b53ae424d4982417f734e632e742b3ab61bb99a1";
    pub const BYTES: usize = 9_922_326;
}

/// The processor cores the networks may use. One set can serve several of them.
#[derive(Clone)]
pub struct Threads(Arc<ThreadPool>);

impl Threads {
    pub fn new(most: usize) -> Self {
        let cores = std::thread::available_parallelism().map_or(1, usize::from);
        Self(Arc::new(ThreadPool::with_num_threads(most.clamp(1, cores))))
    }

    fn options(&self) -> RunOptions {
        RunOptions::default().with_thread_pool(Some(self.0.clone()))
    }
}

/// How alike a face and a photo have to be. SFace's authors tell two people apart at 0.363; here one face is compared
/// with a whole cast, so it takes more.
const ALIKE: f32 = 0.42;
/// How much closer the best photo has to be than that of any other person, unless it is beyond doubt.
const AHEAD: f32 = 0.06;
const BEYOND_DOUBT: f32 = 0.60;

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Order {
    Rgba,
    Bgra,
}

/// Four bytes for each pixel, the fourth unused.
#[derive(Clone, Copy)]
pub struct Picture<'a> {
    pixels: &'a [u8],
    width: usize,
    height: usize,
    stride: usize,
    order: Order,
    /// What each value stands for, when it isn't itself.
    values: Option<&'a [u8; 256]>,
}

impl<'a> Picture<'a> {
    /// `stride` is the bytes from one row to the next.
    pub fn new(pixels: &'a [u8], width: usize, height: usize, stride: usize, order: Order) -> Result<Self> {
        ensure!(width > 0 && height > 0 && width < 1 << 15 && height < 1 << 15, "an impossible size");
        ensure!(stride >= width * 4 && pixels.len() >= stride * (height - 1) + width * 4, "too few pixels");
        Ok(Self { pixels, width, height, stride, order, values: None })
    }

    /// Red, green and blue between pixels, black outside.
    fn at(&self, x: f32, y: f32) -> [f32; 3] {
        let (left, top) = (x.floor(), y.floor());
        let (right, low) = (x - left, y - top);
        let mut sum = [0.0; 3];
        for (row, across) in [(0, 1.0 - low), (1, low)] {
            for (column, share) in [(0, (1.0 - right) * across), (1, right * across)] {
                let (x, y) = (left as i32 + column, top as i32 + row);
                if x < 0 || y < 0 || x >= self.width as i32 || y >= self.height as i32 {
                    continue;
                }
                let start = y as usize * self.stride + x as usize * 4;
                let pixel = &self.pixels[start..start + 3];
                for (channel, sum) in sum.iter_mut().enumerate() {
                    let place = if self.order == Order::Rgba { channel } else { 2 - channel };
                    let value = self.values.map_or(pixel[place], |values| values[usize::from(pixel[place])]);
                    *sum += f32::from(value) * share;
                }
            }
        }
        sum
    }
}

/// Who a face belongs to: the place in `cast` of the person, who may have several photos or none. None when nobody is
/// clearly closer than the others.
pub fn who(face: &Print, cast: &[Vec<Print>]) -> Option<(usize, f32)> {
    let mut ranked: Vec<(usize, f32)> = cast
        .iter()
        .enumerate()
        .filter_map(|(person, photos)| Some((person, photos.iter().map(|photo| face.like(photo)).reduce(f32::max)?)))
        .collect();
    ranked.sort_by(|a, b| b.1.total_cmp(&a.1));
    let best = *ranked.first()?;
    let second = ranked.get(1).map_or(-1.0, |person| person.1);
    (best.1 >= BEYOND_DOUBT || best.1 >= ALIKE && best.1 - second >= AHEAD).then_some(best)
}

/// The people in several faces and how alike they are, the surest first, each once.
pub fn everyone(faces: &[Print], cast: &[Vec<Print>]) -> Vec<(usize, f32)> {
    let mut found: Vec<(usize, f32)> = faces.iter().filter_map(|face| who(face, cast)).collect();
    found.sort_by(|a, b| b.1.total_cmp(&a.1));
    let mut people: Vec<(usize, f32)> = Vec::new();
    for one in found {
        if people.iter().all(|(person, _)| *person != one.0) {
            people.push(one);
        }
    }
    people
}

#[cfg(test)]
mod tests {
    use super::*;

    fn print(angle: f32) -> Print {
        Print::of(&[angle.cos(), angle.sin()])
    }

    #[test]
    fn a_face_is_whoever_is_clearly_closest() {
        let cast = [vec![print(0.0)], vec![], vec![print(1.5), print(1.9)]];
        assert_eq!(who(&print(0.1), &cast).unwrap().0, 0);
        assert_eq!(who(&print(2.0), &cast).unwrap().0, 2);
        // Halfway between the two.
        assert_eq!(who(&print(1.0), &[vec![print(0.0)], vec![print(2.02)]]), None);
        assert_eq!(who(&print(3.0), &cast[..1]), None);
        assert_eq!(who(&print(0.0), &[]), None);
    }

    #[test]
    fn everyone_is_named_once() {
        let cast = [vec![print(0.0)], vec![print(1.5)]];
        let people = everyone(&[print(1.3), print(0.0), print(0.05)], &cast);
        assert_eq!(people.iter().map(|(person, _)| *person).collect::<Vec<_>>(), [0, 1]);
    }

    #[test]
    fn a_picture_needs_all_its_pixels() {
        assert!(Picture::new(&[0; 64], 4, 4, 16, Order::Rgba).is_ok());
        assert!(Picture::new(&[0; 63], 4, 4, 16, Order::Rgba).is_err());
        assert!(Picture::new(&[0; 64], 4, 4, 12, Order::Rgba).is_err());
        assert!(Picture::new(&[], 0, 0, 0, Order::Rgba).is_err());
    }

    #[test]
    fn colours_are_read_in_their_order() {
        let pixels = [10, 20, 30, 255];
        let read = |order| Picture::new(&pixels, 1, 1, 4, order).unwrap().at(0.0, 0.0);
        assert_eq!(read(Order::Rgba), [10.0, 20.0, 30.0]);
        assert_eq!(read(Order::Bgra), [30.0, 20.0, 10.0]);
    }
}
