use anyhow::{Context, Result};
use rten::{Model, ValueOrView};
use rten_tensor::NdTensor;
use rten_tensor::prelude::*;

use crate::{Picture, Threads};

/// The network reads squares of this size.
const SIDE: usize = 640;
const STRIDES: [usize; 3] = [8, 16, 32];
const SURE: f32 = 0.75;
/// Two finds that share this much of their area are the same face.
const SAME: f32 = 0.3;
const MOST: usize = 12;

/// In pixels of the picture.
#[derive(Debug, Clone, PartialEq)]
pub struct Face {
    pub x: f32,
    pub y: f32,
    pub width: f32,
    pub height: f32,
    pub score: f32,
    /// The eye on the left of the picture, the other, the nose, and the corners of the mouth from the left.
    pub marks: [(f32, f32); 5],
}

impl Face {
    fn shared(&self, other: &Self) -> f32 {
        let across = (self.x + self.width).min(other.x + other.width) - self.x.max(other.x);
        let down = (self.y + self.height).min(other.y + other.height) - self.y.max(other.y);
        let both = across.max(0.0) * down.max(0.0);
        both / (self.width * self.height + other.width * other.height - both).max(1e-6)
    }
}

/// Finds faces.
pub struct Finder {
    model: Model,
    threads: Threads,
}

impl Finder {
    pub fn new(threads: &Threads) -> Result<Self> {
        let model = Model::load_static_slice(include_bytes!("../models/yunet-2023mar.onnx"))?;
        Ok(Self { model, threads: threads.clone() })
    }

    /// The faces in a picture, the largest first.
    pub fn find(&self, picture: &Picture) -> Result<Vec<Face>> {
        let scale = picture.width.max(picture.height) as f32 / SIDE as f32;
        let mut input = NdTensor::<f32, 4>::zeros([1, 3, SIDE, SIDE]);
        let (wide, high) = (picture.width as f32 / scale, picture.height as f32 / scale);
        {
            let plane = SIDE * SIDE;
            let values = input.data_mut().context("a tensor in pieces")?;
            for y in 0..(high.ceil() as usize).min(SIDE) {
                for x in 0..(wide.ceil() as usize).min(SIDE) {
                    let colour = soft(picture, x as f32, y as f32, scale);
                    // Blue comes first.
                    for (channel, value) in colour.into_iter().rev().enumerate() {
                        values[channel * plane + y * SIDE + x] = value;
                    }
                }
            }
        }
        let node = |name: &str| self.model.node_id(name).with_context(|| format!("no {name}"));
        let mut names = Vec::new();
        for kind in ["cls", "obj", "bbox", "kps"] {
            for stride in STRIDES {
                names.push(node(&format!("{kind}_{stride}"))?);
            }
        }
        let out = self.model.run(
            vec![(node("input")?, ValueOrView::from(input.view()))],
            &names,
            Some(self.threads.options()),
        )?;
        let mut tables = Vec::new();
        for value in out {
            let table: NdTensor<f32, 3> = value.try_into()?;
            tables.push(table.to_vec());
        }
        let mut faces = Vec::new();
        for (level, stride) in STRIDES.into_iter().enumerate() {
            let [sure, there, place, marks] = [0, 1, 2, 3].map(|kind| &tables[kind * STRIDES.len() + level]);
            let (step, columns) = (stride as f32, SIDE / stride);
            for (cell, (sure, there)) in sure.iter().zip(there).enumerate() {
                let score = (sure.clamp(0.0, 1.0) * there.clamp(0.0, 1.0)).sqrt();
                if score < SURE {
                    continue;
                }
                let (column, row) = ((cell % columns) as f32, (cell / columns) as f32);
                let place = &place[cell * 4..cell * 4 + 4];
                let (width, height) = (place[2].exp() * step, place[3].exp() * step);
                let point = |mark: usize| {
                    let at = &marks[cell * 10 + mark * 2..][..2];
                    ((at[0] + column) * step * scale, (at[1] + row) * step * scale)
                };
                faces.push(Face {
                    x: ((column + place[0]) * step - width / 2.0) * scale,
                    y: ((row + place[1]) * step - height / 2.0) * scale,
                    width: width * scale,
                    height: height * scale,
                    score,
                    marks: [0, 1, 2, 3, 4].map(point),
                });
            }
        }
        Ok(distinct(faces))
    }
}

/// The middle of the pixels that one of the small picture stands for.
fn soft(picture: &Picture, x: f32, y: f32, scale: f32) -> [f32; 3] {
    let steps = (scale.ceil() as usize).clamp(1, 4);
    let mut sum = [0.0; 3];
    for down in 0..steps {
        for across in 0..steps {
            let place = |at: f32, step: usize| (at + (step as f32 + 0.5) / steps as f32) * scale - 0.5;
            let colour = picture.at(place(x, across), place(y, down));
            sum.iter_mut().zip(colour).for_each(|(sum, value)| *sum += value);
        }
    }
    sum.map(|value| value / (steps * steps) as f32)
}

fn distinct(mut faces: Vec<Face>) -> Vec<Face> {
    faces.sort_by(|a, b| b.score.total_cmp(&a.score));
    let mut kept: Vec<Face> = Vec::new();
    for face in faces {
        if kept.iter().all(|other| other.shared(&face) < SAME) {
            kept.push(face);
        }
    }
    kept.sort_by(|a, b| (b.width * b.height).total_cmp(&(a.width * a.height)));
    kept.truncate(MOST);
    kept
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::Order;

    fn face(x: f32, size: f32, score: f32) -> Face {
        Face { x, y: 0.0, width: size, height: size, score, marks: [(0.0, 0.0); 5] }
    }

    #[test]
    fn keeps_one_of_each_and_the_largest_first() {
        let kept = distinct(vec![face(0.0, 10.0, 0.8), face(1.0, 10.0, 0.9), face(50.0, 20.0, 0.8)]);
        assert_eq!(kept.iter().map(|face| face.x).collect::<Vec<_>>(), [50.0, 1.0]);
    }

    #[test]
    fn an_empty_picture_has_no_faces() {
        let pixels = vec![90; 320 * 180 * 4];
        let picture = Picture::new(&pixels, 320, 180, 320 * 4, Order::Bgra).unwrap();
        assert!(Finder::new(&Threads::new(2)).unwrap().find(&picture).unwrap().is_empty());
    }
}
