use anyhow::{Context, Result};
use rten::{Model, ValueOrView};
use rten_tensor::NdTensor;
use rten_tensor::prelude::*;

use crate::{Face, Picture, Threads};

const SIDE: usize = 112;
/// Where the network expects the marks of a face.
const MARKS: [(f32, f32); 5] =
    [(38.2946, 51.6963), (73.5318, 51.5014), (56.0252, 71.7366), (41.5493, 92.3655), (70.7299, 92.2041)];
/// Smaller faces say too little about whose they are.
const SMALLEST: f32 = 26.0;

/// What a face looks like, in numbers. Nothing but another print can be compared with it.
#[derive(Debug, Clone, PartialEq)]
pub struct Print(Vec<f32>);

impl Print {
    pub fn of(values: &[f32]) -> Self {
        let length = values.iter().map(|value| value * value).sum::<f32>().sqrt().max(1e-6);
        Self(values.iter().map(|value| value / length).collect())
    }

    pub fn values(&self) -> &[f32] {
        &self.0
    }

    /// From -1 to 1.
    pub fn like(&self, other: &Self) -> f32 {
        self.0.iter().zip(&other.0).map(|(a, b)| a * b).sum()
    }
}

/// Makes prints of faces.
pub struct Recogniser {
    model: Model,
    threads: Threads,
}

impl Recogniser {
    /// From the contents of the file that [`crate::model`] names.
    pub fn read(contents: Vec<u8>, threads: &Threads) -> Result<Self> {
        Ok(Self { model: Model::load(contents)?, threads: threads.clone() })
    }

    /// None for a face that is too small.
    pub fn print(&self, picture: &Picture, face: &Face) -> Result<Option<Print>> {
        if face.width.min(face.height) < SMALLEST {
            return Ok(None);
        }
        let turn = Turn::between(&MARKS, &face.marks);
        let steps = (turn.scale().ceil() as usize).clamp(1, 6);
        let mut input = NdTensor::<f32, 4>::zeros([1, 3, SIDE, SIDE]);
        let values = input.data_mut().context("a tensor in pieces")?;
        for y in 0..SIDE {
            for x in 0..SIDE {
                let mut sum = [0.0; 3];
                for step in 0..steps * steps {
                    let inside = |at: usize, step: usize| at as f32 + (step as f32 + 0.5) / steps as f32 - 0.5;
                    let (from_x, from_y) = turn.apply(inside(x, step % steps), inside(y, step / steps));
                    sum.iter_mut().zip(picture.at(from_x, from_y)).for_each(|(sum, value)| *sum += value);
                }
                for (channel, sum) in sum.into_iter().enumerate() {
                    values[(channel * SIDE + y) * SIDE + x] = sum / (steps * steps) as f32;
                }
            }
        }
        let [start, end] = [self.model.input_ids().first(), self.model.output_ids().first()];
        let (start, end) = start.zip(end).context("a network without ends")?;
        let [out] =
            self.model.run_n(vec![(*start, ValueOrView::from(input.view()))], [*end], Some(self.threads.options()))?;
        let out: NdTensor<f32, 2> = out.try_into()?;
        Ok(Some(Print::of(&out.to_vec())))
    }
}

/// Turns, scales and moves points.
struct Turn {
    a: f32,
    b: f32,
    x: f32,
    y: f32,
}

impl Turn {
    /// The one that brings `from` closest to `to`.
    fn between(from: &[(f32, f32); 5], to: &[(f32, f32); 5]) -> Self {
        let middle = |points: &[(f32, f32); 5]| {
            let sum = points.iter().fold((0.0, 0.0), |sum, point| (sum.0 + point.0, sum.1 + point.1));
            (sum.0 / 5.0, sum.1 / 5.0)
        };
        let (start, end) = (middle(from), middle(to));
        let (mut along, mut across, mut size) = (0.0, 0.0, 0.0);
        for (from, to) in from.iter().zip(to) {
            let (fx, fy, tx, ty) = (from.0 - start.0, from.1 - start.1, to.0 - end.0, to.1 - end.1);
            along += fx * tx + fy * ty;
            across += fx * ty - fy * tx;
            size += fx * fx + fy * fy;
        }
        let (a, b) = (along / size, across / size);
        Self { a, b, x: end.0 - a * start.0 + b * start.1, y: end.1 - b * start.0 - a * start.1 }
    }

    fn scale(&self) -> f32 {
        self.a.hypot(self.b)
    }

    fn apply(&self, x: f32, y: f32) -> (f32, f32) {
        (self.a * x - self.b * y + self.x, self.b * x + self.a * y + self.y)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn finds_how_a_face_is_turned() {
        let known = Turn { a: 1.2, b: -0.7, x: 40.0, y: -8.0 };
        let turn = Turn::between(&MARKS, &MARKS.map(|(x, y)| known.apply(x, y)));
        for (found, known) in [(turn.a, known.a), (turn.b, known.b), (turn.x, known.x), (turn.y, known.y)] {
            assert!((found - known).abs() < 1e-3, "{found} {known}");
        }
    }

    #[test]
    fn prints_compare_by_direction() {
        let print = Print::of(&[3.0, 4.0]);
        assert!((print.like(&Print::of(&[6.0, 8.0])) - 1.0).abs() < 1e-6);
        assert!((print.like(&Print::of(&[-3.0, -4.0])) + 1.0).abs() < 1e-6);
    }

    #[test]
    fn a_damaged_file_is_refused() {
        assert!(Recogniser::read(vec![1; 100], &Threads::new(1)).is_err());
    }
}
