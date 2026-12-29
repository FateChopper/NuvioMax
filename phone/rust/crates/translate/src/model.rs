//! The network itself: a small transformer whose decoder remembers with a simple recurrent unit (SSRU), stored with
//! 8-bit weights in Marian's file format. The larger ones look back at the words with attention instead, and come in the
//! format of `tools/pack_large.py`.

use std::borrow::Cow;
use std::collections::HashMap;
use std::io::Read;

use anyhow::{Context, Result, bail, ensure};

use crate::kernel::multiply;
use crate::vocabulary::{END, UNKNOWN};

const HEADS: usize = 8;
const LARGE: &[u8] = b"NUVIOMT1";
const FLOATS: u64 = 0x0404;
const WEIGHTS: u64 = 0x4101;
const SETTINGS: &str = "special:model.yml";

/// What a weight file holds under each name.
struct Files<'a>(HashMap<&'a str, Item<'a>>);

struct Item<'a> {
    kind: u64,
    rows: usize,
    columns: usize,
    data: &'a [u8],
}

impl<'a> Files<'a> {
    fn read(file: &'a [u8]) -> Result<Self> {
        let mut rest = file;
        let mut take = |length: u64| -> Result<&'a [u8]> {
            let (taken, left) = usize::try_from(length)
                .ok()
                .and_then(|length| rest.split_at_checked(length))
                .context("This model is cut off")?;
            rest = left;
            Ok(taken)
        };
        let number = |bytes: &[u8]| u64::from_le_bytes(bytes.try_into().unwrap_or_default());
        ensure!(number(take(8)?) == 1, "This isn't a model");
        let count = number(take(8)?);
        ensure!(count < 10_000, "This isn't a model");
        let mut headers = Vec::new();
        for _ in 0..count {
            headers.push(take(32)?.as_chunks::<8>().0.iter().map(|part| number(part)).collect::<Vec<_>>());
        }
        let mut names = Vec::new();
        for header in &headers {
            names.push(std::str::from_utf8(take(header[0])?)?.trim_end_matches('\0'));
        }
        let mut shapes = Vec::new();
        for header in &headers {
            ensure!(header[2] <= 4, "This isn't a model");
            let shape = take(header[2] * 4)?;
            shapes.push(
                shape.as_chunks::<4>().0.iter().map(|size| u32::from_le_bytes(*size) as usize).collect::<Vec<_>>(),
            );
        }
        let padding = number(take(8)?);
        take(padding)?;
        let mut items = HashMap::new();
        for ((header, name), shape) in headers.iter().zip(names).zip(shapes) {
            let data = take(header[3])?;
            let columns = shape.last().copied().unwrap_or(0);
            let rows = shape.iter().rev().skip(1).product();
            items.insert(name, Item { kind: header[1], rows, columns, data });
        }
        Ok(Self(items))
    }

    fn get(&self, name: &str) -> Result<&Item<'a>> {
        self.0.get(name).with_context(|| format!("The model lacks {name}"))
    }

    fn floats(&self, name: &str) -> Result<Vec<f32>> {
        let item = self.get(name)?;
        ensure!(item.kind == FLOATS, "{name} is of another kind");
        let values = item.data.as_chunks::<4>().0.get(..item.rows * item.columns).context("This model is cut off")?;
        Ok(values.iter().map(|value| f32::from_le_bytes(*value)).collect())
    }

    /// The file holds them turned already: first all that the first output needs, then the second's.
    fn weights(&self, name: &str) -> Result<Weights> {
        let (columns, data, scale) = self.small_numbers(name)?;
        let input = self.input_scale(&format!("{name}_QuantMultA"))?;
        Ok(Weights {
            width: data.len() / columns,
            data: data.iter().map(|value| *value as i8).collect(),
            input: Some(input),
            output: Scales::Same(scale),
        })
    }

    /// The scale that was measured for what goes into a multiplication. Older files keep it with the weights' kind.
    fn input_scale(&self, name: &str) -> Result<f32> {
        let bytes = self.get(name)?.data.first_chunk::<4>().context("This model is cut off")?;
        let scale = f32::from_le_bytes(*bytes);
        ensure!(scale.is_finite() && scale > 0.0, "{name} makes no sense");
        Ok(scale)
    }

    /// The columns, the numbers and what they were multiplied by.
    fn small_numbers(&self, name: &str) -> Result<(usize, &'a [u8], f32)> {
        let item = self.get(name)?;
        ensure!(item.kind == WEIGHTS, "{name} is of another kind");
        let size = item.rows * item.columns;
        ensure!(size > 0, "{name} is empty");
        let data = item.data.get(..size).context("This model is cut off")?;
        let scale = item.data.get(size..).and_then(|rest| rest.first_chunk::<4>()).context("This model is cut off")?;
        Ok((item.columns, data, f32::from_le_bytes(*scale)))
    }
}

/// Reads a large model part by part, in the order that they were packed in, so that it is never in memory twice.
struct Large<R> {
    file: R,
    depth: usize,
    heads: usize,
}

impl<R: Read> Large<R> {
    fn open(mut file: R) -> Result<Self> {
        let mut start = [0; 20];
        file.read_exact(&mut start).context("This model is cut off")?;
        let number = |at: usize| start[at..at + 4].iter().rev().fold(0, |sum, byte| sum << 8 | usize::from(*byte));
        let (depth, heads) = (number(8), number(12));
        ensure!(
            start.starts_with(LARGE) && (1..=24).contains(&depth) && (1..=64).contains(&heads),
            "This isn't a model"
        );
        Ok(Self { file, depth, heads })
    }

    fn take(&mut self, length: usize) -> Result<Vec<u8>> {
        let mut data = Vec::new();
        self.file.by_ref().take(length as u64).read_to_end(&mut data)?;
        ensure!(data.len() == length, "This model is cut off");
        Ok(data)
    }

    /// The rows and columns of the next part, which has to be `name`.
    fn next(&mut self, name: &str, kind: u8) -> Result<(usize, usize)> {
        let start = self.take(2 + name.len() + 8)?;
        let known = usize::from(start[0]) == name.len() && start[1] == kind && start[2..].starts_with(name.as_bytes());
        ensure!(known, "The model lacks {name}");
        let sizes = start[2 + name.len()..].as_chunks::<4>().0;
        let (rows, columns) = (u32::from_le_bytes(sizes[0]) as usize, u32::from_le_bytes(sizes[1]) as usize);
        ensure!((1..1 << 20).contains(&rows) && (1..1 << 20).contains(&columns), "{name} makes no sense");
        Ok((rows, columns))
    }

    fn numbers(&mut self, count: usize) -> Result<Vec<f32>> {
        Ok(self.take(count * 4)?.as_chunks::<4>().0.iter().map(|value| f32::from_le_bytes(*value)).collect())
    }

    fn floats(&mut self, name: &str) -> Result<Vec<f32>> {
        let (rows, columns) = self.next(name, 0)?;
        self.numbers(rows * columns)
    }

    fn small(&mut self, name: &str) -> Result<(usize, Vec<i8>, Scales)> {
        let (rows, columns) = self.next(name, 1)?;
        let scales = self.numbers(rows)?;
        let data = self.take(rows * columns)?.into_iter().map(|value| value as i8).collect();
        Ok((columns, data, Scales::Each(scales)))
    }

    fn words(&mut self, name: &str) -> Result<(Words, usize)> {
        let (size, data, scales) = self.small(name)?;
        Ok((Words { data, scales }, size))
    }

    fn layer(&mut self, name: &str) -> Result<Layer> {
        let (width, data, output) = self.small(name)?;
        let bias = self.floats(&format!("{name}.bias"))?;
        ensure!(data.len() == bias.len() * width, "{name} makes no sense");
        Ok(Layer { weights: Weights { width, data, input: None, output }, bias })
    }

    fn norm(&mut self, layer: &str, name: &str) -> Result<Norm> {
        let name = format!("{layer}.{name}.norm");
        Ok(Norm { scale: self.floats(&name)?, bias: self.floats(&format!("{name}.bias"))? })
    }

    /// Without its norm, which comes later.
    fn attention(&mut self, layer: &str, name: &str) -> Result<Attention> {
        let mut part = |part: &str| self.layer(&format!("{layer}.{name}.{part}"));
        let (query, key, value, output) = (part("q")?, part("k")?, part("v")?, part("o")?);
        Ok(Attention { query, key, value, output, norm: Norm::default(), heads: self.heads })
    }

    /// Without its norm, which comes later.
    fn forward(&mut self, layer: &str) -> Result<FeedForward> {
        let mut part = |part: &str| self.layer(&format!("{layer}.{part}"));
        Ok(FeedForward { first: part("fc1")?, second: part("fc2")?, norm: Norm::default() })
    }
}

/// A matrix of 8-bit weights, one row for each output.
struct Weights {
    width: usize,
    data: Vec<i8>,
    /// What the input is multiplied by before rounding. None when it goes by the input itself.
    input: Option<f32>,
    output: Scales,
}

enum Scales {
    /// What every number was multiplied by.
    Same(f32),
    /// What the numbers of each row have to be multiplied by.
    Each(Vec<f32>),
}

impl Scales {
    /// What brings a row back that was multiplied with something `scale` times too large.
    fn back(&self, row: usize, scale: f32) -> f32 {
        match self {
            Self::Same(same) => 1.0 / (scale * same),
            Self::Each(each) => each[row] / scale,
        }
    }
}

/// Room for the numbers in between, kept so that it isn't asked for thousands of times.
#[derive(Default)]
struct Room {
    small: Vec<i8>,
    scales: Vec<f32>,
    products: Vec<i32>,
}

fn shrink(input: &[f32], scale: f32, small: &mut Vec<i8>) {
    small.extend(input.iter().map(|value| (value * scale).round_ties_even().clamp(-127.0, 127.0) as i8));
}

/// What the largest number is multiplied by to just fit.
fn fitting(input: &[f32]) -> f32 {
    127.0 / input.iter().fold(f32::MIN_POSITIVE, |most, value| value.abs().max(most))
}

impl Weights {
    fn apply(&self, input: &[f32], bias: Option<&[f32]>, room: &mut Room) -> Vec<f32> {
        room.small.clear();
        room.scales.clear();
        for row in input.chunks_exact(self.width) {
            let scale = self.input.unwrap_or_else(|| fitting(row));
            shrink(row, scale, &mut room.small);
            room.scales.push(scale);
        }
        multiply(&room.small, &self.data, self.width, &mut room.products);
        let rows = self.data.len() / self.width;
        let mut output = Vec::with_capacity(room.products.len());
        for (products, scale) in room.products.chunks_exact(rows).zip(&room.scales) {
            let back = |(row, product): (usize, &i32)| *product as f32 * self.output.back(row, *scale);
            output.extend(products.iter().enumerate().map(back));
        }
        if let Some(bias) = bias {
            for row in output.chunks_exact_mut(bias.len()) {
                add(row, bias);
            }
        }
        output
    }
}

struct Layer {
    weights: Weights,
    bias: Vec<f32>,
}

impl Layer {
    fn apply(&self, input: &[f32], room: &mut Room) -> Vec<f32> {
        self.weights.apply(input, Some(&self.bias), room)
    }
}

fn add(to: &mut [f32], from: &[f32]) {
    for (to, from) in to.iter_mut().zip(from) {
        *to += from;
    }
}

#[derive(Default)]
struct Norm {
    scale: Vec<f32>,
    bias: Vec<f32>,
}

impl Norm {
    fn read(files: &Files, name: &str) -> Result<Self> {
        Ok(Self { scale: files.floats(&format!("{name}_ln_scale"))?, bias: files.floats(&format!("{name}_ln_bias"))? })
    }

    /// Adds what a part of the network worked out to what it was given, and evens the sum out.
    fn join(&self, given: &mut [f32], found: &[f32]) {
        add(given, found);
        let size = self.scale.len();
        for row in given.chunks_exact_mut(size) {
            let mean = row.iter().sum::<f32>() / size as f32;
            let spread = row.iter().map(|value| (value - mean).powi(2)).sum::<f32>() / size as f32;
            let by = 1.0 / (spread + 1e-6).sqrt();
            for ((value, scale), bias) in row.iter_mut().zip(&self.scale).zip(&self.bias) {
                *value = (*value - mean) * by * scale + bias;
            }
        }
    }
}

struct Attention {
    query: Layer,
    key: Layer,
    value: Layer,
    output: Layer,
    norm: Norm,
    heads: usize,
}

/// The words looked at, prepared once for all the words that look at them.
#[derive(Default)]
struct Seen {
    keys: Vec<f32>,
    values: Vec<f32>,
}

impl Attention {
    fn read(files: &Files, name: &str) -> Result<Self> {
        let layer = |part: &str| -> Result<Layer> {
            Ok(Layer {
                weights: files.weights(&format!("{name}_W{part}"))?,
                bias: files.floats(&format!("{name}_b{part}"))?,
            })
        };
        let norm = Norm::read(files, &format!("{name}_Wo"))?;
        Ok(Self { query: layer("q")?, key: layer("k")?, value: layer("v")?, output: layer("o")?, norm, heads: HEADS })
    }

    fn look_at(&self, words: &[f32], room: &mut Room) -> Seen {
        Seen { keys: self.key.apply(words, room), values: self.value.apply(words, room) }
    }

    /// `seen` has what each of the words looks at.
    fn apply(&self, words: &mut [f32], seen: &[&Seen], room: &mut Room) {
        let size = self.norm.scale.len();
        let head = size / self.heads;
        let queries = self.query.apply(words, room);
        let mut mixed = vec![0.0; queries.len()];
        let mut shares = Vec::new();
        let calm = 1.0 / (head as f32).sqrt();
        for ((query, mixed), seen) in queries.chunks_exact(size).zip(mixed.chunks_exact_mut(size)).zip(seen) {
            for part in (0..size).step_by(head) {
                let query = &query[part..part + head];
                shares.clear();
                shares.extend(
                    seen.keys
                        .chunks_exact(size)
                        .map(|key| query.iter().zip(&key[part..part + head]).map(|(a, b)| a * b).sum::<f32>() * calm),
                );
                softmax(&mut shares);
                for (share, value) in shares.iter().zip(seen.values.chunks_exact(size)) {
                    for (to, from) in mixed[part..part + head].iter_mut().zip(&value[part..part + head]) {
                        *to += share * from;
                    }
                }
            }
        }
        self.norm.join(words, &self.output.apply(&mixed, room));
    }
}

fn softmax(values: &mut [f32]) {
    let most = values.iter().copied().fold(f32::NEG_INFINITY, f32::max);
    let mut sum = 0.0;
    for value in values.iter_mut() {
        *value = (*value - most).exp();
        sum += *value;
    }
    for value in values {
        *value /= sum;
    }
}

struct FeedForward {
    first: Layer,
    second: Layer,
    norm: Norm,
}

impl FeedForward {
    fn read(files: &Files, name: &str) -> Result<Self> {
        let layer = |part: u8| -> Result<Layer> {
            Ok(Layer {
                weights: files.weights(&format!("{name}_ffn_W{part}"))?,
                bias: files.floats(&format!("{name}_ffn_b{part}"))?,
            })
        };
        Ok(Self { first: layer(1)?, second: layer(2)?, norm: Norm::read(files, &format!("{name}_ffn_ffn"))? })
    }

    fn apply(&self, words: &mut [f32], room: &mut Room) {
        let mut wide = self.first.apply(words, room);
        for value in &mut wide {
            *value = value.max(0.0);
        }
        self.norm.join(words, &self.second.apply(&wide, room));
    }
}

/// Remembers the words so far.
struct Memory {
    input: Weights,
    forget: Layer,
    norm: Norm,
}

impl Memory {
    fn apply(&self, words: &mut [f32], known: &mut [Known], room: &mut Room) {
        let size = self.norm.scale.len();
        let forget = self.forget.apply(words, room);
        let input = self.input.apply(words, None, room);
        let mut shown = Vec::with_capacity(words.len());
        for ((known, forget), input) in known.iter_mut().zip(forget.chunks_exact(size)).zip(input.chunks_exact(size)) {
            known.cell.resize(size, 0.0);
            for ((cell, forget), input) in known.cell.iter_mut().zip(forget).zip(input) {
                let keep = 1.0 / (1.0 + (-forget).exp());
                *cell = keep * *cell + (1.0 - keep) * input;
                shown.push(cell.max(0.0));
            }
        }
        self.norm.join(words, &shown);
    }
}

/// How a decoder knows the words so far.
enum Past {
    Memory(Memory),
    Attention(Box<Attention>),
}

/// What is known of them after some words.
#[derive(Default)]
struct Known {
    cell: Vec<f32>,
    seen: Seen,
}

impl Past {
    /// Takes the next word of each sentence.
    fn apply(&self, words: &mut [f32], known: &mut [Known], room: &mut Room) {
        match self {
            Self::Memory(memory) => memory.apply(words, known, room),
            Self::Attention(attention) => {
                let new = attention.look_at(words, room);
                let size = words.len() / known.len().max(1);
                let new = new.keys.chunks_exact(size).zip(new.values.chunks_exact(size));
                for (known, (key, value)) in known.iter_mut().zip(new) {
                    known.seen.keys.extend_from_slice(key);
                    known.seen.values.extend_from_slice(value);
                }
                let seen: Vec<&Seen> = known.iter().map(|known| &known.seen).collect();
                attention.apply(words, &seen, room);
            }
        }
    }
}

struct EncoderLayer {
    attention: Attention,
    forward: FeedForward,
}

struct DecoderLayer {
    past: Past,
    attention: Attention,
    forward: FeedForward,
}

/// What each word means, as one row of small numbers.
struct Words {
    data: Vec<i8>,
    scales: Scales,
}

impl Words {
    fn read(files: &Files, name: &str) -> Result<(Self, usize)> {
        let (size, data, scale) = files.small_numbers(name)?;
        Ok((Self { data: data.iter().map(|value| *value as i8).collect(), scales: Scales::Same(scale) }, size))
    }
}

pub struct Model {
    size: usize,
    source: Words,
    /// None when both languages share the words of `source`.
    target: Option<Words>,
    encoder: Vec<EncoderLayer>,
    decoder: Vec<DecoderLayer>,
    /// What the last step's input is multiplied by before rounding. Models with two vocabularies don't say.
    output_scale: Option<f32>,
    /// How likely each word is by itself.
    output_bias: Vec<f32>,
    /// How the waves that tell a word's place get longer.
    step: f32,
}

impl Model {
    pub fn read(file: &[u8]) -> Result<Self> {
        let files = Files::read(file)?;
        let settings = std::str::from_utf8(files.get(SETTINGS)?.data)?;
        let setting = |name: &str| {
            settings
                .lines()
                .find_map(|line| line.strip_prefix(name)?.strip_prefix(':'))
                .map(str::trim)
                .unwrap_or_default()
        };
        // Anything else would be worked out wrongly without an error.
        for (name, wanted) in [
            ("type", "transformer"),
            ("dec-cell", "ssru"),
            ("transformer-decoder-autoreg", "rnn"),
            ("transformer-heads", "8"),
            ("transformer-postprocess", "dan"),
            ("transformer-preprocess", "\"\""),
            ("transformer-ffn-activation", "relu"),
            ("transformer-ffn-depth", "2"),
        ] {
            if setting(name) != wanted {
                bail!("This kind of model isn't known: {name} is {}", setting(name));
            }
        }
        let depth = |name: &str| {
            setting(name)
                .parse::<usize>()
                .ok()
                .filter(|depth| (1..=24).contains(depth))
                .context("The model has no depth")
        };
        let shared = files.0.contains_key("Wemb");
        let (source, size) = Words::read(&files, if shared { "Wemb" } else { "encoder_Wemb" })?;
        ensure!(size.is_multiple_of(2 * HEADS), "This kind of model isn't known");
        let target = if shared { None } else { Some(Words::read(&files, "decoder_Wemb")?.0) };
        let encoder = (1..=depth("enc-depth")?)
            .map(|layer| {
                Ok(EncoderLayer {
                    attention: Attention::read(&files, &format!("encoder_l{layer}_self"))?,
                    forward: FeedForward::read(&files, &format!("encoder_l{layer}"))?,
                })
            })
            .collect::<Result<_>>()?;
        let decoder = (1..=depth("dec-depth")?)
            .map(|layer| {
                let name = format!("decoder_l{layer}");
                Ok(DecoderLayer {
                    past: Past::Memory(Memory {
                        input: files.weights(&format!("{name}_rnn_W"))?,
                        forget: Layer {
                            weights: files.weights(&format!("{name}_rnn_Wf"))?,
                            bias: files.floats(&format!("{name}_rnn_bf"))?,
                        },
                        norm: Norm::read(&files, &format!("{name}_rnn_ffn"))?,
                    }),
                    attention: Attention::read(&files, &format!("{name}_context"))?,
                    forward: FeedForward::read(&files, &name)?,
                })
            })
            .collect::<Result<_>>()?;
        Ok(Self {
            size,
            source,
            target,
            encoder,
            decoder,
            output_scale: files.input_scale("none_QuantMultA").ok(),
            output_bias: files.floats("decoder_ff_logit_out_b")?,
            step: 10_000_f32.ln() / (size as f32 / 2.0 - 1.0),
        })
    }

    /// One of `tools/pack_large.py`, from its contents.
    pub fn read_large(file: impl Read) -> Result<Self> {
        let mut file = Large::open(file)?;
        let (source, size) = file.words("source")?;
        let target = file.words("target")?.0;
        let output_bias = file.floats("target.bias")?;
        ensure!(size > 0 && size.is_multiple_of(2 * file.heads), "This kind of model isn't known");
        ensure!(target.data.len() == output_bias.len() * size, "The model and its words don't belong together");
        let encoder = (0..file.depth)
            .map(|layer| {
                let name = format!("encoder.{layer}");
                let mut attention = file.attention(&name, "self_attn")?;
                let mut forward = file.forward(&name)?;
                attention.norm = file.norm(&name, "self_attn")?;
                forward.norm = file.norm(&name, "final")?;
                Ok(EncoderLayer { attention, forward })
            })
            .collect::<Result<_>>()?;
        let decoder = (0..file.depth)
            .map(|layer| {
                let name = format!("decoder.{layer}");
                let mut past = file.attention(&name, "self_attn")?;
                let mut attention = file.attention(&name, "encoder_attn")?;
                let mut forward = file.forward(&name)?;
                past.norm = file.norm(&name, "self_attn")?;
                forward.norm = file.norm(&name, "final")?;
                attention.norm = file.norm(&name, "encoder_attn")?;
                Ok(DecoderLayer { past: Past::Attention(Box::new(past)), attention, forward })
            })
            .collect::<Result<_>>()?;
        let step = 10_000_f32.ln() / (size as f32 / 2.0);
        Ok(Self { size, source, target: Some(target), encoder, decoder, output_scale: None, output_bias, step })
    }

    pub fn shares_words(&self) -> bool {
        self.target.is_none()
    }

    /// How many words the translation is made of.
    pub fn words(&self) -> usize {
        self.output_bias.len()
    }

    fn target(&self) -> &Words {
        self.target.as_ref().unwrap_or(&self.source)
    }

    /// What a word means and where it stands.
    fn place(&self, words: &Words, word: Option<u32>, position: usize) -> Vec<f32> {
        let mut row = vec![0.0; self.size];
        if let Some(word) = word {
            let by = (self.size as f32).sqrt() * words.scales.back(word as usize, 1.0);
            let start = word as usize * self.size;
            for (value, small) in row.iter_mut().zip(&words.data[start..start + self.size]) {
                *value = f32::from(*small) * by;
            }
        }
        let half = self.size / 2;
        for index in 0..half {
            let angle = position as f32 * (index as f32 * -self.step).exp();
            row[index] += angle.sin();
            row[half + index] += angle.cos();
        }
        row
    }

    /// What the decoder looks at of a sentence, for each of its layers.
    fn understand(&self, sentence: &[u32], room: &mut Room) -> Vec<Seen> {
        let known = self.source.data.len() / self.size;
        let mut words: Vec<f32> = Vec::with_capacity((sentence.len() + 1) * self.size);
        for (position, word) in sentence.iter().chain([&END]).enumerate() {
            let word = if (*word as usize) < known { *word } else { UNKNOWN };
            words.extend(self.place(&self.source, Some(word), position));
        }
        for layer in &self.encoder {
            let seen = layer.attention.look_at(&words, room);
            layer.attention.apply(&mut words, &vec![&seen; sentence.len() + 1], room);
            layer.forward.apply(&mut words, room);
        }
        self.decoder.iter().map(|layer| layer.attention.look_at(&words, room)).collect()
    }

    /// The likeliest translation of each sentence into words out of `choice`, one word after another. The sentences go
    /// side by side, because most of the time goes into getting the weights from memory.
    pub fn translate(&self, sentences: &[&[u32]], choice: &[u32]) -> Vec<Vec<u32>> {
        let mut room = Room::default();
        let target = self.target();
        // All of them are where they are needed already.
        let offered = if choice.len() == self.words() {
            Cow::Borrowed(&target.data[..])
        } else {
            let row = |word: &u32| &target.data[*word as usize * self.size..][..self.size];
            Cow::Owned(choice.iter().flat_map(row).copied().collect())
        };
        let seen: Vec<Vec<Seen>> = sentences.iter().map(|sentence| self.understand(sentence, &mut room)).collect();
        let mut translations = vec![Vec::new(); sentences.len()];
        // The sentences that aren't finished, and what each layer knows of them.
        let mut open: Vec<usize> = (0..sentences.len()).collect();
        let known = || open.iter().map(|_| Known::default()).collect();
        let mut known: Vec<Vec<Known>> = self.decoder.iter().map(|_| known()).collect();
        while !open.is_empty() {
            let mut states: Vec<f32> = Vec::with_capacity(open.len() * self.size);
            for sentence in &open {
                let translation: &Vec<u32> = &translations[*sentence];
                states.extend(self.place(target, translation.last().copied(), translation.len()));
            }
            for (index, (layer, known)) in self.decoder.iter().zip(&mut known).enumerate() {
                layer.past.apply(&mut states, known, &mut room);
                let seen: Vec<&Seen> = open.iter().map(|sentence| &seen[*sentence][index]).collect();
                layer.attention.apply(&mut states, &seen, &mut room);
                layer.forward.apply(&mut states, &mut room);
            }
            room.small.clear();
            let mut scales = Vec::with_capacity(open.len());
            for state in states.chunks_exact(self.size) {
                let scale = self.output_scale.unwrap_or_else(|| fitting(state));
                shrink(state, scale, &mut room.small);
                scales.push(scale);
            }
            multiply(&room.small, &offered, self.size, &mut room.products);
            let mut goes_on = Vec::with_capacity(open.len());
            for ((products, scale), sentence) in room.products.chunks_exact(choice.len()).zip(scales).zip(&open) {
                let likely = |(product, word): (&i32, &u32)| {
                    let word = *word as usize;
                    *product as f32 * target.scales.back(word, scale) + self.output_bias[word]
                };
                let next = products
                    .iter()
                    .zip(choice)
                    .filter(|(_, word)| **word != UNKNOWN)
                    .map(|both| (likely(both), *both.1))
                    .max_by(|a, b| a.0.total_cmp(&b.0));
                let next = next.map(|(_, word)| word).filter(|word| *word != END);
                let translation = &mut translations[*sentence];
                translation.extend(next);
                goes_on.push(next.is_some() && translation.len() < 3 * sentences[*sentence].len() + 8);
            }
            let keep = |index: usize| goes_on[index];
            for known in &mut known {
                retain(known, keep);
            }
            retain(&mut open, keep);
        }
        translations
    }
}

fn retain<T>(all: &mut Vec<T>, keep: impl Fn(usize) -> bool) {
    let mut index = 0;
    all.retain(|_| {
        index += 1;
        keep(index - 1)
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A large model of one layer for four words, which only its liking for word 2 tells what to say.
    fn large() -> Vec<u8> {
        let mut file = LARGE.to_vec();
        [1_u32, 2, 0].iter().for_each(|number| file.extend(number.to_le_bytes()));
        let mut part = |name: &str, kind: u8, rows: usize, columns: usize, floats: &[f32]| {
            file.extend([name.len() as u8, kind]);
            file.extend(name.as_bytes());
            [rows as u32, columns as u32].iter().for_each(|size| file.extend(size.to_le_bytes()));
            floats.iter().for_each(|number| file.extend(number.to_le_bytes()));
            file.extend(vec![1; if kind == 1 { rows * columns } else { 0 }]);
        };
        part("source", 1, 4, 4, &[0.1; 4]);
        part("target", 1, 4, 4, &[0.1; 4]);
        part("target.bias", 0, 1, 4, &[0.0, 9.0, 5.0, 1.0]);
        for (side, attentions) in [("encoder", &["self_attn"][..]), ("decoder", &["self_attn", "encoder_attn"])] {
            let heads = attentions.iter().flat_map(|name| ["q", "k", "v", "o"].map(|part| format!("{name}.{part}")));
            for name in heads.chain(["fc1".to_owned(), "fc2".to_owned()]) {
                part(&format!("{side}.0.{name}"), 1, 4, 4, &[0.1; 4]);
                part(&format!("{side}.0.{name}.bias"), 0, 1, 4, &[0.0; 4]);
            }
            for name in ["self_attn", "final", "encoder_attn"] {
                if name == "final" || attentions.contains(&name) {
                    part(&format!("{side}.0.{name}.norm"), 0, 1, 4, &[1.0; 4]);
                    part(&format!("{side}.0.{name}.norm.bias"), 0, 1, 4, &[0.0; 4]);
                }
            }
        }
        file
    }

    #[test]
    fn a_large_model_is_read_and_says_something() {
        let file = large();
        let model = Model::read_large(&file[..]).unwrap();
        assert_eq!((model.words(), model.shares_words()), (4, false));
        // It never says that it doesn't know a word, and never goes on for ever.
        let said = model.translate(&[&[3], &[3, 2, 3]], &[0, 1, 2, 3]);
        assert_eq!(said, [vec![2; 11], vec![2; 17]]);
    }

    #[test]
    fn a_large_model_that_is_cut_off_is_refused() {
        let file = large();
        for length in [0, 7, 19, 40, file.len() / 2, file.len() - 1] {
            assert!(Model::read_large(&file[..length]).is_err(), "{length} bytes");
        }
    }
}
