//! Names the people in pictures: `who model.onnx folder-of-photos picture...`. Photos are called `Name.jpg`.

use std::time::Instant;

use nuvio_faces::{Finder, Order, Picture, Print, Recogniser, Threads, who};

fn main() -> anyhow::Result<()> {
    let mut asked = std::env::args().skip(1);
    let threads = Threads::new(4);
    let recogniser = Recogniser::read(std::fs::read(asked.next().expect("the model"))?, &threads)?;
    let finder = Finder::new(&threads)?;
    let look = |path: &std::path::Path| -> anyhow::Result<Vec<(f32, Print)>> {
        let image = image::open(path)?.to_rgba8();
        let (width, height) = (image.width() as usize, image.height() as usize);
        let picture = Picture::new(&image, width, height, width * 4, Order::Rgba)?;
        let faces = finder.find(&picture)?;
        let mut prints = Vec::new();
        for face in &faces {
            prints.extend(recogniser.print(&picture, face)?.map(|print| (face.width, print)));
        }
        Ok(prints)
    };
    let (mut names, mut cast) = (Vec::new(), Vec::new());
    for file in std::fs::read_dir(asked.next().expect("the photos"))? {
        let path = file?.path();
        names.push(path.file_stem().unwrap_or_default().to_string_lossy().into_owned());
        cast.push(look(&path)?.into_iter().take(1).map(|(_, print)| print).collect::<Vec<_>>());
    }
    for path in asked {
        let started = Instant::now();
        let prints = look(path.as_ref())?;
        println!("{path}: {} faces in {} ms", prints.len(), started.elapsed().as_millis());
        for (width, print) in &prints {
            let mut all: Vec<(f32, &str)> = cast
                .iter()
                .zip(&names)
                .filter_map(|(photos, name)| Some((print.like(photos.first()?), name.as_str())))
                .collect();
            all.sort_by(|a, b| b.0.total_cmp(&a.0));
            all.truncate(3);
            println!("  {width:.0} px: {:?}, closest {all:.2?}", who(print, &cast).map(|(person, _)| &names[person]));
        }
    }
    Ok(())
}
