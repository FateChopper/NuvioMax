//! Runs the AI model of `models/motion-ai.glsl`, which explains the steps, in the window's own OpenGL context.

use std::ffi::{CStr, CString, c_int};
use std::time::Instant;

use super::{COLOR, FRAMEBUFFER, Gl, KEPT, RGBA8, RGBA16F, TEXTURE, Texture};
use crate::boot::first_lines;

const SHADERS: &str = include_str!("../../../models/motion-ai.glsl");

/// What the model may look at, best first. It needs whole sixteenths.
const SIZES: [(c_int, c_int); 3] = [(640, 384), (448, 256), (320, 192)];
/// The part of the small size each round works on, and the channels of its first layer and of all others.
const ROUNDS: [(c_int, [usize; 2]); 3] = [(4, [96, 192]), (2, [64, 128]), (1, [48, 96])];
/// Layers of a round that keep its size.
const SAME: usize = 8;
/// Four textures hold sixteen channels in every tile.
const TILE: usize = 16;
/// How far apart parts of a buffer have to begin on every graphics card.
const APART: usize = 256;

const UNIFORMS: u32 = 0x8A11;

const NAMES: [&CStr; 20] = [
    c"FRAME",
    c"BEFORE",
    c"AFTER",
    c"MOVES",
    c"SIDE",
    c"MORE",
    c"MORESIDE",
    c"MARKS",
    c"WHOLE",
    c"IN0",
    c"IN1",
    c"IN2",
    c"IN3",
    c"SMALL",
    c"SCALE",
    c"FIRST",
    c"TIME",
    c"FROM",
    c"STEP",
    c"TILE",
];

/// How many bytes the file with the model's numbers has.
pub fn file_size() -> usize {
    layers().iter().map(|layer| layer.numbers() * layer.parts() * 2).sum()
}

#[derive(Debug, Clone, Copy, PartialEq)]
enum Kind {
    /// Halves the size.
    Halve,
    Same,
    /// Doubles the size.
    Double,
}

/// One layer of the model.
#[derive(Debug, Clone, Copy, PartialEq)]
struct Layer {
    round: usize,
    kind: Kind,
    /// Tiles that go in and come out.
    tiles: (usize, usize),
}

impl Layer {
    fn taps(self) -> usize {
        if self.kind == Kind::Double { 16 } else { 9 }
    }

    /// Four channels out of all that go in, and what is added to them.
    fn numbers(self) -> usize {
        self.tiles.0 * 4 * self.taps() * 16 + 4
    }

    fn parts(self) -> usize {
        self.tiles.1 * 4
    }
}

fn layers() -> Vec<Layer> {
    let mut all = Vec::new();
    for (round, (_, [first, others])) in ROUNDS.into_iter().enumerate() {
        let (first, others) = (first / TILE, others / TILE);
        all.push(Layer { round, kind: Kind::Halve, tiles: (1, first) });
        all.push(Layer { round, kind: Kind::Halve, tiles: (first, others) });
        all.extend([Layer { round, kind: Kind::Same, tiles: (others, others) }; SAME]);
        all.push(Layer { round, kind: Kind::Double, tiles: (others, 2) });
    }
    all
}

/// A number of sixteen bits.
fn whole_number(half: u16) -> f32 {
    let sign = if half >> 15 == 1 { -1.0 } else { 1.0 };
    let (power, rest) = (i32::from(half >> 10 & 31), f32::from(half & 1023) / 1024.0);
    sign * if power == 0 { rest * 2.0_f32.powi(-14) } else { (1.0 + rest) * 2.0_f32.powi(power - 15) }
}

#[derive(Default)]
struct Program {
    id: u32,
    places: [c_int; NAMES.len()],
}

/// Textures that are drawn together.
#[derive(Default, Clone)]
struct Set {
    textures: Vec<Texture>,
    framebuffer: u32,
    /// Of one tile, without the line around it.
    size: (c_int, c_int),
}

impl Set {
    fn step(&self) -> [c_int; 2] {
        [self.size.0 + 2, self.size.1 + 2]
    }

    fn corner(&self, tile: usize) -> (c_int, c_int) {
        let [across, down] = self.step();
        (tile as c_int % 4 * across + 1, tile as c_int / 4 * down + 1)
    }
}

/// What one round works in: what goes in, after the first layer, twice the others, what comes out, and that in its places.
struct Round {
    input: Set,
    half: Set,
    others: [Set; 2],
    wide: Set,
    unfolded: Set,
}

enum Value {
    Number(f32),
    Pair(f32, f32),
    Wholes([c_int; 2]),
}

pub struct Ai {
    size: (c_int, c_int),
    layers: Vec<(Layer, usize, isize)>,
    programs: Vec<Program>,
    /// By name, and each kind of layer after them.
    steps: [usize; 7],
    numbers: u32,
    small: [Texture; KEPT],
    small_framebuffer: u32,
    rounds: Vec<Round>,
    sums: [Set; 2],
    moved: Set,
    whole: Texture,
}

const STEPS: [&str; 7] = ["Small", "Look", "Unfold", "Add", "Fit", "Shift", "Between"];
const SMALL: usize = 0;
const LOOK: usize = 1;
const UNFOLD: usize = 2;
const ADD: usize = 3;
const FIT: usize = 4;
const SHIFT: usize = 5;
const BETWEEN: usize = 6;

impl Ai {
    /// `None` when this graphics card can't run it, or not within `longest` milliseconds, or `file` isn't the model.
    /// The context must be current and ready to draw, as for all others here.
    pub fn new(gl: &Gl, version: &str, file: &[u8], longest: f64) -> Option<Self> {
        const LARGEST_BLOCK: u32 = 0x8A30;
        const TARGETS: u32 = 0x8824;
        if file.len() != file_size() {
            return None;
        }
        let (mut block, mut targets) = (0, 0);
        // SAFETY: the context is current, and the pointers outlive their calls.
        unsafe {
            (gl.get_number)(LARGEST_BLOCK, &mut block);
            (gl.get_number)(TARGETS, &mut targets);
        }
        if block < 60_000 || targets < 4 {
            return None;
        }
        let mut ai = Self {
            size: (0, 0),
            layers: Vec::new(),
            programs: Vec::new(),
            steps: [0; 7],
            numbers: 0,
            small: Default::default(),
            small_framebuffer: 0,
            rounds: Vec::new(),
            sums: Default::default(),
            moved: Set::default(),
            whole: Texture::default(),
        };
        if ai.link(gl, version).is_none() {
            ai.end(gl);
            return None;
        }
        ai.take_numbers(gl, file);
        for size in SIZES {
            if !ai.resize(gl, size) {
                break;
            }
            // The first time also finishes the programs.
            let times: [f64; 3] = std::array::from_fn(|_| {
                let start = Instant::now();
                ai.search(gl, 0, 1, Texture::default());
                // SAFETY: the context is current.
                unsafe { (gl.finish)() };
                start.elapsed().as_secs_f64() * 1000.0
            });
            let best = times.into_iter().fold(f64::MAX, f64::min);
            if best <= longest {
                return Some(ai);
            }
        }
        ai.end(gl);
        None
    }

    fn link(&mut self, gl: &Gl, version: &str) -> Option<()> {
        let parts: Vec<(&str, &str)> =
            SHADERS.split("//!STEP ").skip(1).filter_map(|part| part.split_once('\n')).collect();
        let find = |name: &str| parts.iter().find(|(called, _)| *called == name).map(|(_, body)| *body);
        for (at, name) in STEPS.into_iter().enumerate() {
            self.steps[at] = self.programs.len();
            self.programs.push(Program::link(gl, version, "", find(name)?)?);
        }
        let mut made: Vec<(Kind, usize, usize)> = Vec::new();
        for layer in layers() {
            let known = made.iter().find(|(kind, tiles, _)| (*kind, *tiles) == (layer.kind, layer.tiles.0));
            let program = match known {
                Some((.., program)) => *program,
                None => {
                    let stride = if layer.kind == Kind::Same { 1 } else { 2 };
                    let more = format!("#define TILES {}\n#define STRIDE {stride}\n", layer.tiles.0);
                    let body = find(if layer.kind == Kind::Double { "Wider" } else { "Layer" })?;
                    self.programs.push(Program::link(gl, version, &more, body)?);
                    made.push((layer.kind, layer.tiles.0, self.programs.len() - 1));
                    self.programs.len() - 1
                }
            };
            self.layers.push((layer, program, 0));
        }
        Some(())
    }

    /// Brings the model's numbers to the graphics card.
    fn take_numbers(&mut self, gl: &Gl, file: &[u8]) {
        const STATIC: u32 = 0x88E4;
        let mut all: Vec<f32> = Vec::new();
        let mut file = file.as_chunks().0.iter().map(|pair| whole_number(u16::from_le_bytes(*pair)));
        for (layer, _, start) in &mut self.layers {
            *start = (all.len() * 4) as isize;
            for _ in 0..layer.parts() {
                all.extend(file.by_ref().take(layer.numbers()));
                all.resize(all.len().next_multiple_of(APART / 4), 0.0);
            }
        }
        // SAFETY: the context is current, and the buffer copies the numbers.
        unsafe {
            (gl.gen_buffers)(1, &mut self.numbers);
            (gl.bind_buffer)(UNIFORMS, self.numbers);
            (gl.buffer_data)(UNIFORMS, (all.len() * 4) as isize, all.as_ptr().cast(), STATIC);
            (gl.bind_buffer)(UNIFORMS, 0);
        }
    }

    fn resize(&mut self, gl: &Gl, size: (c_int, c_int)) -> bool {
        self.free(gl);
        self.size = size;
        let mut good = true;
        let mut set = |size: (c_int, c_int), tiles: usize, border: c_int, textures: usize| {
            let (columns, rows) = (tiles.min(4) as c_int, tiles.div_ceil(4) as c_int);
            let all = ((size.0 + 2 * border) * columns, (size.1 + 2 * border) * rows);
            let set = Set::new(gl, size, all, textures);
            good &= set.is_some();
            set.unwrap_or_default()
        };
        for (scale, [first, others]) in ROUNDS {
            let part = |by: c_int| (size.0 / scale / by, size.1 / scale / by);
            let mut other = || set(part(4), others / TILE, 1, 4);
            let others = [other(), other()];
            self.rounds.push(Round {
                input: set(part(1), 1, 1, 4),
                half: set(part(2), first / TILE, 1, 4),
                others,
                wide: set(part(2), 2, 1, 4),
                unfolded: set(part(1), 1, 0, 2),
            });
        }
        self.sums = [(); 2].map(|()| set(size, 1, 0, 2));
        self.moved = set(size, 1, 0, 2);
        self.small = [(); KEPT].map(|()| gl.texture(size, RGBA8, false));
        self.whole = gl.texture((1, 1), RGBA16F, false);
        // SAFETY: the context is current, and the pointer outlives its call.
        unsafe { (gl.gen_framebuffers)(1, &mut self.small_framebuffer) };
        good
    }

    /// Takes the frame for place `at`. `marks` says whether there are subtitles in it.
    pub fn arrived(&self, gl: &Gl, at: usize, picture: Texture, marks: Texture) {
        gl.aim(self.small_framebuffer, self.small[at]);
        self.run(gl, SMALL, self.small[at].place(), &[(c"FRAME", picture), (c"MARKS", marks)], &[]);
    }

    /// Works out how things move between two frames. `marks` are those of the second.
    pub fn search(&mut self, gl: &Gl, before: usize, after: usize, marks: Texture) {
        let frames = [(c"BEFORE", self.small[before]), (c"AFTER", self.small[after])];
        for (round, (scale, _)) in ROUNDS.into_iter().enumerate() {
            let work = &self.rounds[round];
            let facts = [(c"SCALE", Value::Number(scale as f32)), (c"FIRST", Value::Number(f32::from(round == 0)))];
            let known = [(c"MOVES", self.sums[0].textures[0]), (c"SIDE", self.sums[0].textures[1])];
            work.input.aim(gl);
            let input = work.input.size;
            self.run(gl, LOOK, (1, 1, input.0, input.1), &[frames[0], frames[1], known[0], known[1]], &facts);
            let mut same = 0;
            for (layer, program, start) in self.layers.iter().filter(|(layer, ..)| layer.round == round) {
                let others = &work.others;
                let (from, to) = match layer.kind {
                    Kind::Halve if layer.tiles.0 == 1 => (&work.input, &work.half),
                    Kind::Halve => (&work.half, &others[0]),
                    Kind::Same => (&others[same % 2], &others[(same + 1) % 2]),
                    Kind::Double => (&others[same % 2], &work.wide),
                };
                same += usize::from(layer.kind == Kind::Same);
                self.layer(gl, *layer, *program, *start, from, to);
            }
            work.unfolded.aim(gl);
            let step = [(c"STEP", Value::Wholes(work.wide.step()))];
            self.run(gl, UNFOLD, (0, 0, input.0, input.1), &work.wide.inputs(), &step);
            let [more, more_side] = [work.unfolded.textures[0], work.unfolded.textures[1]];
            self.sums[1].aim(gl);
            let inputs = [known[0], known[1], (c"MORE", more), (c"MORESIDE", more_side)];
            self.run(gl, ADD, (0, 0, self.size.0, self.size.1), &inputs, &facts);
            self.sums.swap(0, 1);
        }
        gl.aim(self.small_framebuffer, self.whole);
        let moves = (c"MOVES", self.sums[0].textures[0]);
        self.run(gl, FIT, (0, 0, 1, 1), &[frames[0], frames[1], moves, (c"MARKS", marks)], &[]);
    }

    fn layer(&self, gl: &Gl, layer: Layer, program: usize, start: isize, from: &Set, to: &Set) {
        const TRIANGLES: u32 = 4;
        let program = &self.programs[program];
        to.aim(gl);
        // SAFETY: the context is current, and every part lies within the buffer.
        unsafe {
            (gl.use_program)(program.id);
            program.take(gl, &from.inputs());
            (gl.uniform_wholes)(program.place(c"STEP"), from.step()[0], from.step()[1]);
            let bytes = layer.numbers() * 4;
            let apart = bytes.next_multiple_of(APART) as isize;
            for tile in 0..layer.tiles.1 {
                let (left, top) = to.corner(tile);
                (gl.viewport)(left, top, to.size.0, to.size.1);
                (gl.uniform_wholes)(program.place(c"FROM"), left, top);
                (gl.uniform_unit)(program.place(c"TILE"), tile as c_int);
                for part in 0..4 {
                    let at = start + (tile * 4 + part) as isize * apart;
                    (gl.bind_part)(UNIFORMS, part as u32, self.numbers, at, bytes as isize);
                }
                (gl.draw)(TRIANGLES, 0, 3);
            }
        }
    }

    /// Gets ready for the picture at `time`.
    pub fn shift(&self, gl: &Gl, time: f32) {
        self.moved.aim(gl);
        let sum = &self.sums[0].textures;
        let place = (0, 0, self.size.0, self.size.1);
        self.run(gl, SHIFT, place, &[(c"MOVES", sum[0]), (c"SIDE", sum[1])], &[(c"TIME", Value::Number(time))]);
    }

    /// Draws that picture into the framebuffer in use, from the full frames.
    pub fn draw(&self, gl: &Gl, size: (c_int, c_int), before: Texture, after: Texture, time: f32) {
        let moved = &self.moved.textures;
        let inputs =
            [(c"BEFORE", before), (c"AFTER", after), (c"MOVES", moved[0]), (c"SIDE", moved[1]), (c"WHOLE", self.whole)];
        self.run(gl, BETWEEN, (0, 0, size.0, size.1), &inputs, &[(c"TIME", Value::Number(time))]);
    }

    fn run(
        &self,
        gl: &Gl,
        step: usize,
        (left, top, width, height): (c_int, c_int, c_int, c_int),
        inputs: &[(&CStr, Texture)],
        values: &[(&CStr, Value)],
    ) {
        const TRIANGLES: u32 = 4;
        let program = &self.programs[self.steps[step]];
        // SAFETY: the context is current.
        unsafe {
            (gl.viewport)(left, top, width, height);
            (gl.use_program)(program.id);
            program.take(gl, inputs);
            program.set(gl, c"SMALL", &Value::Pair(self.size.0 as f32, self.size.1 as f32));
            for (name, value) in values {
                program.set(gl, name, value);
            }
            (gl.draw)(TRIANGLES, 0, 3);
        }
    }

    fn free(&mut self, gl: &Gl) {
        let rounds = std::mem::take(&mut self.rounds);
        let rounds = rounds.into_iter().flat_map(|round| {
            let [one, two] = round.others;
            [round.input, round.half, one, two, round.wide, round.unfolded]
        });
        for set in rounds.chain(std::mem::take(&mut self.sums)).chain([std::mem::take(&mut self.moved)]) {
            set.free(gl);
        }
        let ids = std::mem::take(&mut self.small).map(|texture| texture.id);
        let whole = std::mem::take(&mut self.whole).id;
        let framebuffer = std::mem::take(&mut self.small_framebuffer);
        // SAFETY: the context is current, and the lists outlive their calls. A zero in them is passed over.
        unsafe {
            (gl.delete_textures)(ids.len() as c_int, ids.as_ptr());
            (gl.delete_textures)(1, &whole);
            (gl.delete_framebuffers)(1, &framebuffer);
        }
    }

    /// Frees everything.
    pub fn end(mut self, gl: &Gl) {
        self.free(gl);
        // SAFETY: made by this context, and freed once.
        unsafe {
            for program in &self.programs {
                (gl.delete_program)(program.id);
            }
            (gl.delete_buffers)(1, &self.numbers);
        }
    }
}

impl Program {
    fn link(gl: &Gl, version: &str, more: &str, body: &str) -> Option<Self> {
        let many = body.contains("OUT(");
        let embedded = version.contains("OpenGL ES");
        let mut first = first_lines(version, true);
        if many {
            // They have places of their own instead of the one output.
            first = first.replace("out vec4 color;\n", "");
        }
        // The older version can't say which texture an output goes to. Without the newer one there is no AI.
        let first = first.replace("#version 150", "#version 330");
        let exact = if embedded { "precision highp int;\nprecision highp sampler2D;\n" } else { "" };
        const OUT: &str = "#define OUT(n) layout(location = n) out\n";
        let id = gl.program(version, &[&first, exact, OUT, more, "in vec2 at;\n", body].concat())?;
        // SAFETY: the context is current, and the names outlive their calls.
        let places = NAMES.map(|name| unsafe { (gl.uniform_location)(id, name.as_ptr()) });
        for part in 0..4 {
            let name = CString::new(format!("Weights{part}")).unwrap_or_default();
            // SAFETY: as above.
            unsafe {
                let block = (gl.block_index)(id, name.as_ptr());
                if block != u32::MAX {
                    (gl.block_place)(id, block, part);
                }
            }
        }
        Some(Self { id, places })
    }

    fn place(&self, name: &CStr) -> c_int {
        NAMES.iter().position(|known| *known == name).map_or(-1, |at| self.places[at])
    }

    /// The program must be in use, as below.
    unsafe fn take(&self, gl: &Gl, inputs: &[(&CStr, Texture)]) {
        const TEXTURE0: u32 = 0x84C0;
        for (unit, (name, texture)) in inputs.iter().enumerate() {
            // SAFETY: the context is current.
            unsafe {
                (gl.active_texture)(TEXTURE0 + unit as u32);
                (gl.bind_texture)(TEXTURE, texture.id);
                (gl.uniform_unit)(self.place(name), unit as c_int);
            }
        }
    }

    unsafe fn set(&self, gl: &Gl, name: &CStr, value: &Value) {
        let place = self.place(name);
        // SAFETY: the context is current. Places that a program doesn't have are passed over.
        unsafe {
            match value {
                Value::Number(value) => (gl.uniform_number)(place, *value),
                Value::Pair(one, two) => (gl.uniform_pair)(place, *one, *two),
                Value::Wholes([one, two]) => (gl.uniform_wholes)(place, *one, *two),
            }
        }
    }
}

impl Set {
    fn new(gl: &Gl, size: (c_int, c_int), all: (c_int, c_int), textures: usize) -> Option<Self> {
        const COMPLETE: u32 = 0x8CD5;
        const COLOUR_BUFFER: u32 = 0x4000;
        const PLACES: [u32; 4] = [COLOR, COLOR + 1, COLOR + 2, COLOR + 3];
        let textures: Vec<Texture> = (0..textures).map(|_| gl.texture(all, RGBA16F, false)).collect();
        let mut set = Self { textures, framebuffer: 0, size };
        // SAFETY: the context is current, and the pointers outlive their calls.
        let complete = unsafe {
            (gl.gen_framebuffers)(1, &mut set.framebuffer);
            (gl.bind_framebuffer)(FRAMEBUFFER, set.framebuffer);
            for (place, texture) in PLACES.iter().zip(&set.textures) {
                (gl.framebuffer_texture)(FRAMEBUFFER, *place, TEXTURE, texture.id, 0);
            }
            (gl.draw_buffers)(set.textures.len() as c_int, PLACES.as_ptr());
            // The lines around the tiles stay empty.
            (gl.clear_color)(0.0, 0.0, 0.0, 0.0);
            (gl.clear)(COLOUR_BUFFER);
            (gl.framebuffer_status)(FRAMEBUFFER) == COMPLETE
        };
        if !complete {
            set.free(gl);
            return None;
        }
        Some(set)
    }

    fn aim(&self, gl: &Gl) {
        // SAFETY: the context is current.
        unsafe { (gl.bind_framebuffer)(FRAMEBUFFER, self.framebuffer) };
    }

    fn inputs(&self) -> [(&'static CStr, Texture); 4] {
        const INPUTS: [&CStr; 4] = [c"IN0", c"IN1", c"IN2", c"IN3"];
        std::array::from_fn(|at| (INPUTS[at], self.textures[at]))
    }

    fn free(self, gl: &Gl) {
        let ids: Vec<u32> = self.textures.iter().map(|texture| texture.id).collect();
        // SAFETY: made by this context, and freed once.
        unsafe {
            (gl.delete_textures)(ids.len() as c_int, ids.as_ptr());
            (gl.delete_framebuffers)(1, &self.framebuffer);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_file_holds_every_layer() {
        assert_eq!(layers().len(), 33);
        assert_eq!(file_size() as u64, crate::motion::model::SIZE);
    }

    #[test]
    fn halves_are_read_as_they_are() {
        for (half, number) in [(0x3C00, 1.0), (0xC000, -2.0), (0x3555, 0.333_251_95), (0, 0.0), (1, 5.960_464_5e-8)] {
            assert_eq!(whole_number(half), number);
        }
    }
}
