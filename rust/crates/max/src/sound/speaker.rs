//! Plays them on a computer. The loudspeaker is opened for the first sound and let go of after a few quiet seconds, so
//! that the computer can sleep, headphones can switch, and a film can have it for itself.

use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{Receiver, RecvTimeoutError, Sender, channel};
use std::time::{Duration, Instant};

use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use cpal::{BufferSize, FromSample, Sample, SampleFormat, SizedSample, Stream, StreamConfig};

use super::{Order, Play, Sound};

/// How long the loudspeaker stays open without a sound.
const IDLE: Duration = Duration::from_secs(5);
/// A computer without a loudspeaker is asked again after this.
const PATIENCE: Duration = Duration::from_secs(20);
/// No sound is longer.
#[cfg(test)]
const RINGS: Duration = Duration::from_millis(1100);
/// After the end of a sound the loudspeaker still holds the last of it for this long.
const HOLDS: Duration = Duration::from_millis(60);
/// The files' samples a second.
const RATE: u32 = 48_000;
/// A small buffer, so that a tap comes with the press. 512 at 48 kHz are 11 ms.
const BUFFERS: [BufferSize; 2] = [BufferSize::Fixed(512), BufferSize::Default];
/// More than this at once are not told apart, and the oldest makes room.
const VOICES: usize = 6;

const MOVES: [&[u8]; 4] = [
    include_bytes!("../../sounds/move.wav"),
    include_bytes!("../../sounds/move-2.wav"),
    include_bytes!("../../sounds/move-3.wav"),
    include_bytes!("../../sounds/move-4.wav"),
];

fn file(sound: Sound, take: usize) -> &'static [u8] {
    match sound {
        Sound::Move => MOVES[take % MOVES.len()],
        Sound::Choose => include_bytes!("../../sounds/choose.wav"),
        Sound::Back => include_bytes!("../../sounds/back.wav"),
        Sound::On => include_bytes!("../../sounds/on.wav"),
        Sound::Off => include_bytes!("../../sounds/off.wav"),
        Sound::Error => include_bytes!("../../sounds/error.wav"),
        Sound::Done => include_bytes!("../../sounds/done.wav"),
    }
}

type Wave = Arc<[[f32; 2]]>;

/// The samples of a file: 16 bits, left and right, after the 44 bytes that `sounds/make.py` writes first.
fn read(file: &[u8]) -> Vec<[f32; 2]> {
    let sample = |bytes| f32::from(i16::from_le_bytes(bytes)) / 32768.0;
    file[44..].as_chunks::<4>().0.iter().map(|&[a, b, c, d]| [sample([a, b]), sample([c, d])]).collect()
}

/// The same sound for a loudspeaker with another pace, along a curve through the four samples around each new one.
fn at_rate(wave: &[[f32; 2]], rate: u32) -> Vec<[f32; 2]> {
    if rate == RATE {
        return wave.to_vec();
    }
    let step = f64::from(RATE) / f64::from(rate);
    let at = |index: isize, side: usize| {
        usize::try_from(index).ok().and_then(|index| wave.get(index)).map_or(0.0, |both| both[side])
    };
    let count = (wave.len() as f64 / step) as usize;
    let mixed = |index: usize, side: usize| {
        let place = index as f64 * step;
        let (whole, part) = (place as isize, place.fract() as f32);
        let [a, b, c, d] = [-1, 0, 1, 2].map(|by| at(whole + by, side));
        b + 0.5 * part * (c - a + part * (2.0 * a - 5.0 * b + 4.0 * c - d + part * (3.0 * (b - c) + d - a)))
    };
    (0..count).map(|index| [mixed(index, 0), mixed(index, 1)]).collect()
}

struct Voice {
    wave: Wave,
    at: usize,
    gain: f32,
}

/// Adds up what sounds now. It runs in the system's own thread for sound, which must never wait.
struct Mixer {
    due: Receiver<Voice>,
    voices: Vec<Voice>,
}

impl Mixer {
    fn new(due: Receiver<Voice>) -> Self {
        Self { due, voices: Vec::with_capacity(VOICES + 1) }
    }

    fn fill<T: Sample + FromSample<f32>>(&mut self, out: &mut [T], channels: usize) {
        while let Ok(voice) = self.due.try_recv() {
            if self.voices.len() == VOICES {
                // The oldest is nearly over, as they are all short.
                self.voices.remove(0);
            }
            self.voices.push(voice);
        }
        for frame in out.chunks_mut(channels.max(1)) {
            let mut sum = [0.0f32; 2];
            for voice in &mut self.voices {
                if let Some(both) = voice.wave.get(voice.at) {
                    sum[0] += both[0] * voice.gain;
                    sum[1] += both[1] * voice.gain;
                    voice.at += 1;
                }
            }
            if channels == 1 {
                sum[0] = (sum[0] + sum[1]) / 2.0;
            }
            for (side, sample) in frame.iter_mut().enumerate() {
                // Of surround loudspeakers only the two in front.
                *sample = T::from_sample(sum.get(side).copied().unwrap_or(0.0).clamp(-1.0, 1.0));
            }
        }
        self.voices.retain(|voice| voice.at < voice.wave.len());
    }
}

struct Open {
    /// Sounds for as long as it is kept.
    _stream: Stream,
    voices: Sender<Voice>,
    waves: Vec<((Sound, usize), Wave)>,
    rate: u32,
    /// The headphones were pulled out, or the system took it away.
    lost: Arc<AtomicBool>,
}

fn stream<T: SizedSample + FromSample<f32>>(
    device: &cpal::Device,
    config: StreamConfig,
    due: Receiver<Voice>,
    lost: &Arc<AtomicBool>,
) -> Result<Stream, cpal::Error> {
    let (channels, lost, mut mixer) = (usize::from(config.channels), lost.clone(), Mixer::new(due));
    device.build_output_stream(
        config,
        move |out: &mut [T], _| mixer.fill(out, channels),
        // A gap in the sound mends itself. Everything else is opened anew with the next one.
        move |error| {
            if !matches!(error.kind(), cpal::ErrorKind::Xrun | cpal::ErrorKind::RealtimeDenied) {
                lost.store(true, Ordering::Relaxed);
                super::send(Order::Lost);
            }
        },
        None,
    )
}

fn open() -> Option<Open> {
    // The default host ends the thread where ALSA has no settings.
    #[cfg(target_os = "linux")]
    let host = cpal::host_from_id(cpal::HostId::Alsa).ok()?;
    #[cfg(not(target_os = "linux"))]
    let host = cpal::default_host();
    let device = host.default_output_device()?;
    let offered = device.default_output_config().ok()?;
    let format = offered.sample_format();
    let lost = Arc::new(AtomicBool::new(false));
    for buffer_size in BUFFERS {
        let config = StreamConfig { buffer_size, ..offered.config() };
        let (voices, due) = channel();
        let made = match format {
            SampleFormat::F32 => stream::<f32>(&device, config, due, &lost),
            SampleFormat::I32 => stream::<i32>(&device, config, due, &lost),
            SampleFormat::I16 => stream::<i16>(&device, config, due, &lost),
            SampleFormat::U16 => stream::<u16>(&device, config, due, &lost),
            SampleFormat::I24 => stream::<cpal::I24>(&device, config, due, &lost),
            SampleFormat::U24 => stream::<cpal::U24>(&device, config, due, &lost),
            SampleFormat::U32 => stream::<u32>(&device, config, due, &lost),
            SampleFormat::F64 => stream::<f64>(&device, config, due, &lost),
            SampleFormat::U8 => stream::<u8>(&device, config, due, &lost),
            _ => return None,
        };
        if let Ok(stream) = made
            && stream.play().is_ok()
        {
            let all = (0..MOVES.len()).map(|take| (Sound::Move, take)).chain(
                [Sound::Choose, Sound::Back, Sound::On, Sound::Off, Sound::Error, Sound::Done].map(|sound| (sound, 0)),
            );
            let waves =
                all.map(|(sound, take)| ((sound, take), at_rate(&read(file(sound, take)), config.sample_rate).into()));
            let rate = config.sample_rate;
            return Some(Open { _stream: stream, voices, waves: waves.collect(), rate, lost });
        }
    }
    None
}

#[derive(Default)]
pub struct Speaker {
    open: Option<Open>,
    /// When there was none.
    failed: Option<Instant>,
    /// When the last sound began.
    played: Option<Instant>,
    /// When every sound will have ended.
    quiet: Option<Instant>,
    resting: bool,
}

impl Speaker {
    pub fn follow(mut self, due: &Receiver<Order>) {
        loop {
            let order = match self.closes_in() {
                Some(left) => match due.recv_timeout(left) {
                    Err(RecvTimeoutError::Timeout) => {
                        self.open = None;
                        continue;
                    }
                    order => order.ok(),
                },
                None => due.recv().ok(),
            };
            match order {
                Some(Order::Play(play)) => self.play(play),
                Some(Order::Rest) => self.resting = true,
                Some(Order::Stop) => self.open = None,
                Some(Order::Lost) => self.let_go_if_lost(),
                None => return,
            }
        }
    }

    fn closes_in(&self) -> Option<Duration> {
        self.open.as_ref()?;
        if self.resting {
            return Some(self.quiet.map_or(Duration::ZERO, |quiet| quiet.saturating_duration_since(Instant::now())));
        }
        Some(self.played.map_or(Duration::ZERO, |played| IDLE.saturating_sub(played.elapsed())))
    }

    fn let_go_if_lost(&mut self) {
        if self.open.as_ref().is_some_and(|open| open.lost.load(Ordering::Relaxed)) {
            self.open = None;
        }
    }

    fn play(&mut self, play: Play) {
        if play.is_late() {
            return;
        }
        self.resting = false;
        self.let_go_if_lost();
        if self.open.is_none() {
            if self.failed.is_some_and(|failed| failed.elapsed() < PATIENCE) {
                return;
            }
            self.open = open();
            self.failed = self.open.is_none().then(Instant::now);
            if play.is_late() {
                self.played = Some(Instant::now());
                return;
            }
        }
        let Some(open) = &self.open else { return };
        let Some((_, wave)) = open.waves.iter().find(|(known, _)| *known == (play.sound, play.take)) else { return };
        let now = Instant::now();
        let ends = now + Duration::from_secs_f64(wave.len() as f64 / f64::from(open.rate)) + HOLDS;
        (self.played, self.quiet) = (Some(now), self.quiet.max(Some(ends)));
        if open.voices.send(Voice { wave: wave.clone(), at: 0, gain: play.gain }).is_err() {
            self.open = None;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const ALL: [Sound; 7] = [Sound::Move, Sound::Choose, Sound::Back, Sound::On, Sound::Off, Sound::Error, Sound::Done];

    #[test]
    fn every_file_is_whole_and_ends_quietly() {
        for sound in ALL {
            for take in 0..MOVES.len() {
                let bytes = file(sound, take);
                assert_eq!(
                    (&bytes[..4], &bytes[8..16], &bytes[36..40]),
                    (&b"RIFF"[..], &b"WAVEfmt "[..], &b"data"[..])
                );
                assert_eq!(u16::from_le_bytes([bytes[22], bytes[23]]), 2, "left and right");
                assert_eq!(u32::from_le_bytes([bytes[24], bytes[25], bytes[26], bytes[27]]), RATE);
                let wave = read(bytes);
                assert!(wave.len() < (RINGS.as_secs_f32() * RATE as f32) as usize, "{sound:?} is too long");
                let peak = wave.iter().flatten().fold(0.0f32, |most, sample| most.max(sample.abs()));
                assert!((0.05..0.3).contains(&peak), "{sound:?} peaks at {peak}");
                assert!(wave.last().unwrap().iter().all(|sample| sample.abs() < 0.001));
            }
        }
    }

    #[test]
    fn another_pace_keeps_length_and_loudness() {
        let wave = read(file(Sound::Choose, 0));
        let power =
            |wave: &[[f32; 2]]| wave.iter().flatten().map(|sample| sample * sample).sum::<f32>() / wave.len() as f32;
        for rate in [44_100, 96_000, 192_000] {
            let other = at_rate(&wave, rate);
            let seconds = |count: usize, rate: u32| count as f32 / rate as f32;
            assert!((seconds(other.len(), rate) - seconds(wave.len(), RATE)).abs() < 0.001);
            assert!((power(&other) / power(&wave) - 1.0).abs() < 0.03, "at {rate}");
        }
    }

    #[test]
    fn many_at_once_neither_pile_up_nor_clip() {
        let (voices, due) = channel();
        let mut mixer = Mixer::new(due);
        let wave: Wave = read(file(Sound::Choose, 0)).into();
        for _ in 0..40 {
            voices.send(Voice { wave: wave.clone(), at: 0, gain: 1.0 }).unwrap();
        }
        let mut out = vec![0.0f32; 6 * 512];
        mixer.fill(&mut out, 6);
        assert_eq!(mixer.voices.len(), VOICES);
        assert!(out.iter().all(|sample| sample.abs() <= 1.0) && out.iter().any(|sample| *sample != 0.0));
        assert!(out.chunks(6).all(|frame| frame[2..].iter().all(|sample| *sample == 0.0)), "only in front");
        for _ in 0..200 {
            mixer.fill(&mut out, 6);
        }
        assert!(mixer.voices.is_empty());
        assert!(out.iter().all(|sample| *sample == 0.0));
    }
}
