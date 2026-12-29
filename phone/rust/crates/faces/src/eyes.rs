use anyhow::Result;

use crate::{Finder, Picture, Print, Recogniser, Threads, everyone};

/// Everything that looking at pictures takes.
pub struct Eyes {
    finder: Finder,
    recogniser: Recogniser,
}

impl Eyes {
    /// From the contents of the file that [`crate::model`] names.
    pub fn open(contents: Vec<u8>, threads: &Threads) -> Result<Self> {
        Ok(Self { finder: Finder::new(threads)?, recogniser: Recogniser::read(contents, threads)? })
    }

    /// The face in a photo of one person. None when there is none, or when several people pose for it, because nobody
    /// knows whose photo it is then.
    pub fn learn(&self, photo: &Picture) -> Result<Option<Print>> {
        match &self.finder.find(photo)?[..] {
            [first, second, ..] if second.width > first.width * 0.6 => Ok(None),
            [face, ..] => self.recogniser.print(photo, face),
            [] => Ok(None),
        }
    }

    /// Who of the cast is in a picture, the surest first, by their place in `cast`. `pq` says that it is of an HDR
    /// film. Its values may be those of the film, or already made plain: Android does that where the player told it
    /// what the film is. The copy doesn't say which, so it is read both ways and the surer one counts.
    pub fn people(&self, picture: &Picture, pq: bool, cast: &[Vec<Print>]) -> Result<Vec<usize>> {
        let mut people = self.read(picture, cast)?;
        if pq {
            let table = std::array::from_fn(|value| from_pq(value as u8));
            let others = self.read(&Picture { values: Some(&table), ..*picture }, cast)?;
            let sure = |people: &[(usize, f32)]| people.iter().map(|(_, alike)| alike).sum::<f32>();
            if sure(&others) > sure(&people) {
                people = others;
            }
        }
        Ok(people.into_iter().map(|(person, _)| person).collect())
    }

    fn read(&self, picture: &Picture, cast: &[Vec<Print>]) -> Result<Vec<(usize, f32)>> {
        let mut prints = Vec::new();
        for face in self.finder.find(picture)? {
            prints.extend(self.recogniser.print(picture, &face)?);
        }
        Ok(everyone(&prints, cast))
    }
}

/// What a value of an HDR film would be in a photo, by SMPTE ST 2084. White in a film is about 200 nits bright, and what is brighter is squeezed together.
fn from_pq(value: u8) -> u8 {
    let power = (f32::from(value) / 255.0).powf(1.0 / 78.843_75);
    let light = ((power - 0.835_937_5).max(0.0) / (18.851_563 - 18.6875 * power)).powf(1.0 / 0.159_301_76) * 10_000.0;
    let light = light / 203.0;
    let shown = light * (1.0 + light / 16.0) / (1.0 + light * 0.6) * 1.5;
    (shown.clamp(0.0, 1.0).powf(1.0 / 2.2) * 255.0) as u8
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hdr_becomes_plain() {
        let values = [0, 38, 90, 128, 148, 200, 255].map(from_pq);
        assert!(values.is_sorted(), "{values:?}");
        // White paper is almost white, and a face in a room is neither black nor white.
        assert!(values[0] == 0 && (70..190).contains(&values[2]) && values[4] > 215, "{values:?}");
    }
}
