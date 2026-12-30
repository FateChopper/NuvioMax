//! Pictures: posters with their corners already cut, and the scene behind each title.
//!
//! The scene is the title's art melting into its own blurred colour. It is made once, off the UI
//! thread, so drawing it costs a TV one picture instead of several blurred layers.

use std::io::Cursor;
use std::sync::RwLock;

use anyhow::Result;
use fast_image_resize::images::{Image, ImageRef};
use fast_image_resize::{FilterType, PixelType, ResizeAlg, ResizeOptions, Resizer};
use image::imageops;
use image::{ImageReader, Limits, Rgb, RgbImage, Rgba, RgbaImage};
use slint::{Rgb8Pixel, Rgba8Pixel, SharedPixelBuffer};

pub type Picture = SharedPixelBuffer<Rgba8Pixel>;
pub type Backdrop = SharedPixelBuffer<Rgb8Pixel>;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, serde::Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Shape {
    Poster,
    /// A smaller poster, below a large picture.
    Slim,
    Wide,
    /// A larger wide one, for a Home of few and large cards.
    Broad,
    /// Wide, for a single picture that has the page to itself.
    Large,
    Square,
    /// A large square card.
    Tile,
    /// A small one, beside a title that fills the screen.
    Small,
    /// The tiles of a wall: one of its places, two beside each other, and three by two.
    Cell,
    Pair,
    Block,
    /// The tiles of the wall below a greeting: the large one and the wide one.
    Hall,
    Bay,
    /// The posters there: with round corners, and with round ends.
    Soft,
    Arch,
    /// A wide one in a grid of three.
    Clip,
    /// A wide one with its name on it beside a list, and the large one of that Home.
    Stream,
    Preview,
    /// A way into a whole kind of titles. It has no picture.
    World,
    /// A title of a shelf of strips: closed, and the wide picture of the open one.
    Strip,
    Opened,
    /// A title that has a page to itself.
    Page,
    /// A small square at the left end of its title's name, and the square covers of that Home.
    Shortcut,
    Album,
    /// The poster on the counter of a video shop.
    Tape,
    Logo,
    /// A small logo in a list, in its own shape.
    Mark,
    /// A person's face, cut to a circle.
    Face,
    /// The same, for the page that asks who is watching.
    Person,
    /// A large square, for the album that is open and the song that plays.
    Cover,
}

/// What the theme wants of every picture.
#[derive(Debug, Clone, Copy)]
pub struct Style {
    /// How round a card's corners are, in design units.
    pub corner: f32,
    /// The colours behind everything, or the art's own when there are none.
    pub field: Option<([u8; 3], [u8; 3])>,
    pub light: bool,
}

static STYLE: RwLock<Style> = RwLock::new(Style { corner: 14.0, field: None, light: false });

pub fn set_style(style: Style) {
    *STYLE.write().unwrap_or_else(std::sync::PoisonError::into_inner) = style;
}

fn style() -> Style {
    *STYLE.read().unwrap_or_else(std::sync::PoisonError::into_inner)
}

impl Shape {
    /// The card's width and its picture's height, in design units.
    pub fn size(self) -> (f32, f32) {
        match self {
            Self::Poster => (148.0, 222.0),
            Self::Slim => (126.0, 189.0),
            Self::Wide | Self::Large => (268.0, 151.0),
            Self::Broad => (276.0, 169.0),
            Self::Square => (178.0, 178.0),
            Self::Tile => (245.0, 245.0),
            Self::Small => (92.0, 92.0),
            // As wide as six of them make a TV, with 8 between them.
            Self::Cell => (182.7, 167.0),
            Self::Pair => (373.3, 167.0),
            Self::Block => (564.0, 342.0),
            Self::Hall => (672.0, 312.0),
            Self::Bay => (402.0, 149.0),
            Self::Soft | Self::Arch => (166.0, 204.0),
            Self::Clip => (351.0, 197.0),
            Self::Stream => (293.0, 165.0),
            Self::Preview => (608.0, 342.0),
            // As wide as five of them make a TV beside a rail.
            Self::World => (204.0, 92.0),
            Self::Strip => (90.0, 454.0),
            Self::Opened => (850.0, 478.0),
            Self::Page => (551.0, 635.0),
            Self::Shortcut => (80.0, 80.0),
            Self::Album => (161.0, 161.0),
            Self::Tape => (218.0, 320.0),
            Self::Logo => (440.0, 220.0),
            Self::Mark => (150.0, 90.0),
            Self::Face => (116.0, 116.0),
            Self::Person => (204.0, 204.0),
            Self::Cover => (400.0, 400.0),
        }
    }
}

impl Shape {
    pub fn is_poster(self) -> bool {
        matches!(self, Self::Poster | Self::Slim | Self::Soft | Self::Arch | Self::Tape)
    }

    /// Wide enough for a film's wide picture instead of its poster.
    pub fn is_wide(self) -> bool {
        use Shape::{Bay, Block, Broad, Clip, Hall, Large, Opened, Pair, Preview, Stream, Wide};
        matches!(self, Wide | Broad | Large | Clip | Pair | Block | Hall | Bay | Stream | Preview | Opened)
    }

    /// How round a card's corners are, in design units.
    fn corner(self) -> f32 {
        match self {
            // The open strip cuts its corners itself, because its width changes.
            Self::Opened | Self::Page => 0.0,
            Self::Face | Self::Person | Self::Arch => self.size().0,
            Self::Hall | Self::Bay => 36.0,
            Self::Soft => 25.0,
            Self::Shortcut => 10.0,
            _ => style().corner,
        }
    }
}

/// How much of the art is left behind a screen full of posters.
const TRACE: f32 = 0.42;

#[derive(Clone)]
pub struct Scene {
    pub picture: Backdrop,
    /// The scene blurred, for the glass panels.
    pub glass: Backdrop,
    /// The same with how near each place is, for the moving background.
    pub near: Picture,
    /// Two colours for the lights that move behind the screens, if the art has any.
    pub lights: Option<[[u8; 3]; 2]>,
}

pub fn decode(bytes: &[u8]) -> Result<image::DynamicImage> {
    let mut reader = ImageReader::new(Cursor::new(bytes)).with_guessed_format()?;
    let mut limits = Limits::default();
    limits.max_image_width = Some(8192);
    limits.max_image_height = Some(8192);
    limits.max_alloc = Some(256 * 1024 * 1024);
    reader.limits(limits);
    Ok(reader.decode()?)
}

/// The part of a picture from `left` and `top`, in another size.
struct Part {
    left: f64,
    top: f64,
    width: f64,
    height: f64,
}

/// Works out another size of a picture with the processor's vector instructions. A TV's processor would need a second
/// for each scene without them.
fn resized(
    pixels: &[u8],
    (width, height): (u32, u32),
    part: Option<Part>,
    (to_width, to_height): (u32, u32),
) -> Vec<u8> {
    let kind = if pixels.len() == (width * height * 4) as usize { PixelType::U8x4 } else { PixelType::U8x3 };
    let source = ImageRef::new(width, height, pixels, kind).expect("the pixels fit the size");
    let mut out = Image::new(to_width.max(1), to_height.max(1), kind);
    let options = ResizeOptions::new().resize_alg(ResizeAlg::Convolution(FilterType::Bilinear));
    let options = match part {
        Some(part) => options.crop(part.left, part.top, part.width, part.height),
        None => options,
    };
    Resizer::new().resize(&source, &mut out, &options).expect("the part lies inside the picture");
    out.into_vec()
}

fn resized_rgb(source: &RgbImage, part: Option<Part>, width: u32, height: u32) -> RgbImage {
    let pixels = resized(source.as_raw(), source.dimensions(), part, (width, height));
    RgbImage::from_raw(width.max(1), height.max(1), pixels).expect("the size matches")
}

fn resized_rgba(source: &RgbaImage, part: Option<Part>, width: u32, height: u32) -> RgbaImage {
    let pixels = resized(source.as_raw(), source.dimensions(), part, (width, height));
    RgbaImage::from_raw(width.max(1), height.max(1), pixels).expect("the size matches")
}

/// The part that fills a size, with `above` of what is cut off taken from the top.
fn filling(source: (u32, u32), (width, height): (u32, u32), above: f64) -> Part {
    let (source_w, source_h) = (f64::from(source.0), f64::from(source.1));
    let scale = (f64::from(width) / source_w).max(f64::from(height) / source_h);
    let (part_w, part_h) = ((f64::from(width) / scale).min(source_w), (f64::from(height) / scale).min(source_h));
    Part { left: (source_w - part_w) / 2.0, top: (source_h - part_h) * above, width: part_w, height: part_h }
}

/// The whole picture in its own shape, as large as fits.
fn fitted(source: &RgbaImage, width: u32, height: u32) -> RgbaImage {
    let (source_w, source_h) = (source.width() as f32, source.height() as f32);
    let scale = (width as f32 / source_w).min(height as f32 / source_h);
    resized_rgba(source, None, (source_w * scale).round() as u32, (source_h * scale).round() as u32)
}

/// A small logo that stands on something dark. One that is dark itself gets a light plate.
fn mark(logo: &RgbaImage, width: u32, height: u32) -> RgbaImage {
    let plate = Plate::of(logo);
    if plate.flat || plate.colour != Plate::LIGHT {
        return fitted(logo, width, height);
    }
    let [r, g, b] = plate.colour;
    let mut card = RgbaImage::from_pixel(width, height, Rgba([r, g, b, 255]));
    let logo = fitted(logo, width * 84 / 100, height * 76 / 100);
    let (left, top) = ((width - logo.width()) / 2, (height - logo.height()) / 2);
    imageops::overlay(&mut card, &logo, i64::from(left), i64::from(top));
    round(&mut card, height as f32 * 0.16);
    card
}

/// A picture `width` pixels wide in its shape, filled and with round corners. Logos keep their own shape.
pub fn picture(bytes: &[u8], shape: Shape, width: u32) -> Result<Picture> {
    let source = decode(bytes)?;
    let picture = match shape {
        Shape::Logo => fitted(&source.into_rgba8(), width, width / 2),
        Shape::Mark => mark(&source.into_rgba8(), width, width * 3 / 5),
        _ => {
            let (units, high) = shape.size();
            let height = (width as f32 * high / units).round() as u32;
            let round_one = matches!(shape, Shape::Face | Shape::Person);
            let source = if round_one { upper(source) } else { source };
            let source = source.into_rgba8();
            let part = filling(source.dimensions(), (width, height), 0.5);
            let mut filled = resized_rgba(&source, Some(part), width, height);
            // The name stands at the right of this one, so only its left corners are cut.
            let right = (shape == Shape::Shortcut)
                .then(|| imageops::crop_imm(&filled, width / 2, 0, width - width / 2, height).to_image());
            round(&mut filled, (width as f32 * shape.corner() / units).min(width.min(height) as f32 / 2.0));
            if let Some(right) = right {
                imageops::replace(&mut filled, &right, i64::from(width / 2), 0);
            }
            filled
        }
    };
    Ok(Picture::clone_from_slice(picture.as_raw(), picture.width(), picture.height()))
}

/// A collection's cover: the part of a wide picture around `focus`, darker below, where the name or the logo lies.
pub fn collection(
    still: &[u8],
    focus: f64,
    logo: Option<&[u8]>,
    whiten: bool,
    shape: Shape,
    width: u32,
) -> Result<Picture> {
    let (units, high) = shape.size();
    let height = (width as f32 * high / units).round() as u32;
    let still = decode(still)?.into_rgba8();
    let mut part = filling(still.dimensions(), (width, height), 0.5);
    let furthest = f64::from(still.width()) - part.width;
    part.left = (f64::from(still.width()) * focus - part.width / 2.0).clamp(0.0, furthest.max(0.0));
    let mut card = resized_rgba(&still, Some(part), width, height);
    for (y, row) in card.enumerate_rows_mut() {
        let left = 1.0 - 0.82 * smooth(0.35, 1.0, y as f32 / height as f32);
        for (_, _, pixel) in row {
            for channel in &mut pixel.0[..3] {
                *channel = (f32::from(*channel) * left) as u8;
            }
        }
    }
    if let Some(logo) = logo {
        let mut logo = decode(logo)?.into_rgba8();
        if whiten {
            logo.pixels_mut().for_each(black_to_white);
        }
        let logo = fitted(&logo, width * 55 / 100, height * 36 / 100);
        let edge = (width as f32 * 16.0 / units).round() as i64;
        // Between round ends it stands in the middle, and higher.
        let (left, below) = match shape {
            Shape::Arch => (i64::from(width - logo.width()) / 2, edge * 2),
            _ => (edge, edge),
        };
        imageops::overlay(&mut card, &logo, left, i64::from(height - logo.height()) - below);
    }
    round(&mut card, (width as f32 * shape.corner() / units).min(width.min(height) as f32 / 2.0));
    Ok(Picture::clone_from_slice(card.as_raw(), width, height))
}

/// A channel's logo in the middle of a card, on a plate that suits its colours.
pub fn channel(logo: &[u8], shape: Shape, width: u32) -> Result<Picture> {
    let (units, high) = shape.size();
    let height = (width as f32 * high / units).round() as u32;
    let logo = decode(logo)?.into_rgba8();
    let plate = Plate::of(&logo);
    let logo = trimmed(logo);
    let mut card = RgbaImage::new(width, height);
    for (x, y, pixel) in card.enumerate_pixels_mut() {
        let (x, y) = (x as f32 / width as f32, y as f32 / height as f32);
        // Lit from above, like the other plates.
        let light = 1.0 - smooth(0.0, 1.3, (x - 0.5).hypot(y + 0.1));
        let share = if plate.flat { 1.0 } else { plate.least + (1.0 - plate.least) * light };
        let [r, g, b] = plate.colour.map(|channel| (f32::from(channel) * share) as u8);
        *pixel = Rgba([r, g, b, 255]);
    }
    // A wide card has room at the sides, a tall one above and below.
    let share = if height > width { 0.74 } else { 0.58 };
    let logo = fitted(&logo, (width as f32 * share) as u32, (height as f32 * 0.52) as u32);
    let left = i64::from(width.saturating_sub(logo.width()) / 2);
    imageops::overlay(&mut card, &logo, left, i64::from(height.saturating_sub(logo.height()) / 2));
    round(&mut card, (width as f32 * shape.corner() / units).min(width.min(height) as f32 / 2.0));
    Ok(Picture::clone_from_slice(card.as_raw(), width, height))
}

/// Without the empty edges that many logos come with.
fn trimmed(logo: RgbaImage) -> RgbaImage {
    let (mut left, mut top, mut right, mut bottom) = (u32::MAX, u32::MAX, 0, 0);
    for (x, y, _) in logo.enumerate_pixels().filter(|(_, _, pixel)| pixel.0[3] > 24) {
        (left, top, right, bottom) = (left.min(x), top.min(y), right.max(x), bottom.max(y));
    }
    if left > right || top > bottom {
        return logo;
    }
    imageops::crop_imm(&logo, left, top, right - left + 1, bottom - top + 1).to_image()
}

/// What a logo lies on.
struct Plate {
    colour: [u8; 3],
    /// How much of the colour is left at the bottom.
    least: f32,
    /// The logo is a picture with its own background, which goes on around it.
    flat: bool,
}

impl Plate {
    const LIGHT: [u8; 3] = [238, 239, 243];

    fn of(logo: &RgbaImage) -> Self {
        let (width, height) = logo.dimensions();
        let corners = [(0, 0), (width - 1, 0), (0, height - 1), (width - 1, height - 1)];
        let corners = corners.map(|(x, y)| logo.get_pixel(x, y).0);
        let near = |a: [u8; 4], b: [u8; 4]| (0..3).all(|at| a[at].abs_diff(b[at]) < 24);
        if corners.iter().all(|corner| corner[3] > 240 && near(*corner, corners[0])) {
            let [r, g, b, _] = corners[0];
            return Self { colour: [r, g, b], least: 1.0, flat: true };
        }
        let (mut sum, mut many, mut bright, mut vivid) = ([0.0f32; 3], 0.0f32, 0.0f32, 0.0f32);
        for pixel in logo.pixels().filter(|pixel| pixel.0[3] > 128) {
            let colour = [0, 1, 2].map(|at| f32::from(pixel.0[at]));
            let (most, least) =
                (colour.iter().copied().fold(0.0, f32::max), colour.iter().copied().fold(255.0, f32::min));
            // Red stands out from a dark red better than its light tells, and blue from a dark blue worse.
            bright += 0.55 * colour[0] + 0.587 * colour[1] + 0.114 * colour[2];
            many += 1.0;
            // White and black parts say nothing about the logo's own colour.
            let weight = most - least;
            vivid += weight;
            (0..3).for_each(|at| sum[at] += colour[at] * weight);
        }
        let bright = bright / many.max(1.0);
        if many > 0.0 && bright < 125.0 {
            return Self { colour: Self::LIGHT, least: 0.86, flat: false };
        }
        let own = if vivid / many.max(1.0) > 12.0 { sum.map(|part| part / vivid) } else { [120.0, 126.0, 150.0] };
        // Dark enough for the logo to stand out, whatever its colour.
        let light = 0.299 * own[0] + 0.587 * own[1] + 0.114 * own[2];
        let colour = own.map(|channel| (channel * (58.0 / light.max(1.0)).min(0.55)) as u8);
        Self { colour, least: 0.42, flat: false }
    }
}

/// A square of one colour that lies in a light from above, for a card without a picture. Its name stands on it.
pub fn tint(colour: [u8; 3], width: u32) -> Picture {
    let mut card = RgbaImage::new(width, width);
    let size = width as f32;
    for (x, y, pixel) in card.enumerate_pixels_mut() {
        let (x, y) = (x as f32 / size, y as f32 / size);
        let light = 0.34 + 0.86 * (1.0 - smooth(0.0, 1.25, (x - 0.85).hypot(y + 0.05)));
        let [r, g, b] = colour.map(|channel| (f32::from(channel) * light).min(255.0) as u8);
        *pixel = Rgba([r, g, b, 255]);
    }
    round(&mut card, (size * style().corner / Shape::Square.size().0).min(size / 2.0));
    Picture::clone_from_slice(card.as_raw(), width, width)
}

/// Turns black white and leaves white and red as they are, which is all the dark logos have.
fn black_to_white(pixel: &mut Rgba<u8>) {
    let [r, g, b, alpha] = pixel.0;
    let other = |channel: u8| (255 - i16::from(r) + i16::from(channel)).clamp(0, 255) as u8;
    pixel.0 = [255, other(g), other(b), alpha];
}

/// The upper square of a portrait, where the face is.
fn upper(source: image::DynamicImage) -> image::DynamicImage {
    let side = source.width().min(source.height());
    source.crop_imm((source.width() - side) / 2, (source.height() - side) / 8, side, side)
}

fn round(picture: &mut RgbaImage, radius: f32) {
    let (width, height) = picture.dimensions();
    let edge = radius.ceil() as u32;
    for y in (0..edge.min(height)).chain(height.saturating_sub(edge)..height) {
        for x in (0..edge.min(width)).chain(width.saturating_sub(edge)..width) {
            let beyond = |at: u32, size: u32| {
                let at = at as f32 + 0.5;
                (radius - at).max(at - (size as f32 - radius)).max(0.0)
            };
            let cover = (radius - beyond(x, width).hypot(beyond(y, height)) + 0.5).clamp(0.0, 1.0);
            let alpha = &mut picture.get_pixel_mut(x, y).0[3];
            *alpha = (f32::from(*alpha) * cover) as u8;
        }
    }
}

fn smooth(from: f32, to: f32, at: f32) -> f32 {
    let t = ((at - from) / (to - from)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

/// Fills the size with the middle of a picture.
fn cover(source: &RgbImage, width: u32, height: u32) -> RgbImage {
    // Faces are usually in the upper part.
    resized_rgb(source, Some(filling(source.dimensions(), (width, height), 0.25)), width, height)
}

/// Without wide art, the poster fills the right side and melts into its own colours.
fn poster_side(source: &RgbImage, field: &RgbImage, width: u32, height: u32) -> RgbImage {
    let start = width * 46 / 100;
    let poster = cover(source, width - start, height);
    let mut art = resized_rgb(field, None, width, height);
    for (x, y, pixel) in poster.enumerate_pixels() {
        let share = smooth(0.0, 0.66, x as f32 / poster.width() as f32);
        let out = art.get_pixel_mut(start + x, y);
        for (out, new) in out.0.iter_mut().zip(pixel.0) {
            *out = (f32::from(*out) + (f32::from(new) - f32::from(*out)) * share) as u8;
        }
    }
    art
}

/// Where a scene is dark, so that what lies on it can be read.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Shade {
    /// At the left and along the bottom, for words with shelves below them.
    Page,
    /// Everywhere, which leaves a faint trace of the art, for screens full of posters and their names.
    Trace,
    /// Only at the left, for a picture in a frame with nothing below the words.
    Side,
    /// The same but fainter, for a picture that comes over a plain copy of itself without a visible change.
    Faint,
    /// Only its colours are left, for a page with a picture of its own on it.
    Ground,
}

/// The scene for a title's art. Text sits on the left and shelves along the bottom, so the art
/// melts away there, as far as `shade` says.
pub fn scene(bytes: &[u8], width: u32, shade: Shade) -> Result<Scene> {
    let height = width * 9 / 16;
    let source = decode(bytes)?;
    let wide = source.width() > source.height();
    let source = source.into_rgb8();
    let own = ambient(&source);
    let lights = lights(&own);
    if shade == Shade::Ground {
        // Nothing on it is sharp, so it is as small as the picture for glass.
        return Ok(Scene { lights, ..finish(None, &own, 480, 270, Shade::Trace) });
    }
    let field = themed_field().unwrap_or(own);
    let art = if wide { cover(&source, width, height) } else { poster_side(&source, &field, width, height) };
    Ok(Scene { lights, ..finish(Some(&art), &field, width, height, shade) })
}

/// The art alone, filling a wide screen, for when nothing lies on it.
pub fn whole(bytes: &[u8], width: u32) -> Result<Backdrop> {
    let height = width * 9 / 16;
    let source = decode(bytes)?.into_rgb8();
    let wide = source.width() > source.height();
    let art = if wide { cover(&source, width, height) } else { poster_side(&source, &ambient(&source), width, height) };
    Ok(Backdrop::clone_from_slice(art.as_raw(), width, height))
}

/// The scene shown before any art, in the app's own colours.
pub fn brand_scene(width: u32) -> Scene {
    let field = themed_field().unwrap_or_else(brand_field);
    finish(None, &field, width, width * 9 / 16, Shade::Page)
}

/// Blue, violet and pink lights on the theme's own background, for panes of glass to lie on.
pub fn aurora_scene(width: u32) -> Scene {
    let (from, _) = style().field.unwrap_or(([20, 36, 92], [20, 36, 92]));
    let lights = [
        ((0.12, 0.22), (0.49, 0.64), [40.0, 128.0, 240.0], 0.75),
        ((0.88, 0.12), (0.53, 0.69), [172.0, 78.0, 246.0], 0.6),
        ((0.60, 1.05), (0.63, 0.74), [238.0, 84.0, 172.0], 0.5),
    ];
    let field = RgbImage::from_fn(96, 54, |x, y| {
        let (x, y) = (x as f32 / 95.0, y as f32 / 53.0);
        Rgb(lights
            .iter()
            .fold(from.map(f32::from), |ground, ((cx, cy), (w, h), colour, strength)| {
                let far = (((x - cx) / w).powi(2) + ((y - cy) / h).powi(2)).sqrt();
                let share = strength * (1.0 - smooth(0.0, 0.75, far));
                [0, 1, 2].map(|at| ground[at] + (colour[at] - ground[at]) * share)
            })
            .map(|channel| channel as u8))
    });
    finish(None, &field, width, width * 9 / 16, Shade::Page)
}

/// Two colours of the art, from its small blurred copy.
fn lights(field: &RgbImage) -> Option<[[u8; 3]; 2]> {
    // Brighter than the background they lie on.
    let bright = |x: u32| {
        let pixel = field.get_pixel(x, 20).0.map(f32::from);
        let top = pixel.iter().copied().fold(1.0, f32::max);
        pixel.map(|channel| (channel * 200.0 / top) as u8)
    };
    // Grey art gives dull lights. The app's own colours suit it better.
    let vivid = |colour: &[u8; 3]| colour.iter().max() > colour.iter().min().map(|low| low.saturating_add(45)).as_ref();
    let pair = [bright(18), bright(78)];
    pair.iter().all(vivid).then_some(pair)
}

/// The theme's own background, corner to corner.
fn themed_field() -> Option<RgbImage> {
    let (from, to) = style().field?;
    Some(RgbImage::from_fn(96, 54, |x, y| {
        let share = (x as f32 / 96.0 * 0.25 + y as f32 / 54.0 * 0.75).clamp(0.0, 1.0);
        Rgb([0, 1, 2].map(|at| (f32::from(from[at]) + (f32::from(to[at]) - f32::from(from[at])) * share) as u8))
    }))
}

fn brand_field() -> RgbImage {
    RgbImage::from_fn(96, 54, |x, y| {
        let (x, y) = (x as f32 / 96.0, y as f32 / 54.0);
        let glow = |cx: f32, cy: f32, size: f32| (-((x - cx).powi(2) + (y - cy).powi(2) * 0.5) / size).exp();
        let (blue, violet, cyan) = (glow(0.15, 0.1, 0.16), glow(0.85, 0.55, 0.12), glow(0.55, -0.1, 0.05));
        let mix = |base: f32, b: f32, v: f32, c: f32| (base + blue * b + violet * v + cyan * c).min(255.0) as u8;
        Rgb([mix(8.0, 10.0, 62.0, 8.0), mix(8.0, 34.0, 18.0, 52.0), mix(18.0, 84.0, 92.0, 62.0)])
    })
}

/// The art's own colours: small, blurred, richer and dark enough for white text.
fn ambient(source: &RgbImage) -> RgbImage {
    let small = resized_rgb(source, None, 96, 54);
    let mut field = imageops::blur(&small, 9.0);
    for pixel in field.pixels_mut() {
        let [r, g, b] = pixel.0.map(f32::from);
        let grey = 0.299 * r + 0.587 * g + 0.114 * b;
        let rich = [r, g, b].map(|channel| (grey + (channel - grey) * 1.5).max(0.0) * 0.40);
        let light = 0.299 * rich[0] + 0.587 * rich[1] + 0.114 * rich[2];
        let cap = (74.0 / light.max(1.0)).min(1.0);
        pixel.0 = rich.map(|channel| (channel * cap).min(255.0) as u8);
    }
    field
}

fn finish(art: Option<&RgbImage>, field: &RgbImage, width: u32, height: u32, shade: Shade) -> Scene {
    let quiet = shade == Shade::Trace;
    let field = resized_rgb(field, None, width, height);
    let mut picture = Backdrop::new(width, height);
    let most = if shade == Shade::Faint { 0.3 } else { 0.86 };
    let columns: Vec<f32> = (0..width)
        .map(|x| if quiet { 1.0 - TRACE } else { most * (1.0 - smooth(0.10, 0.62, x as f32 / width as f32)) })
        .collect();
    // Where the title and story sit, bright art is held down enough for white text.
    let caps: Vec<f32> = (0..width)
        .map(|x| if quiet { 78.0 } else { 96.0 + 160.0 * smooth(0.50, 0.74, x as f32 / width as f32) })
        .collect();
    let light = style().light;
    // How bright the art is around a place. Bright parts are turned down together, so that they keep their shapes.
    let around = art.map(|art| {
        let small = imageops::blur(&resized_rgb(art, None, 96, 54), 2.5);
        resized_rgb(&small, None, width, height)
    });
    let grey = |[r, g, b]: [f32; 3]| 0.299 * r + 0.587 * g + 0.114 * b;
    let mut seed = 0x9E37_79B9u32;
    for (y, row) in picture.make_mut_slice().chunks_exact_mut(width as usize).enumerate() {
        let down = if shade == Shade::Page { smooth(0.34, 0.74, y as f32 / height as f32) } else { 0.0 };
        for (x, out) in row.iter_mut().enumerate() {
            let base = field.get_pixel(x as u32, y as u32).0;
            let melt = 1.0 - (1.0 - columns[x]) * (1.0 - down);
            // A little noise hides the steps a smooth dark gradient would show on a TV.
            seed ^= seed << 13;
            seed ^= seed >> 17;
            seed ^= seed << 5;
            let noise = (seed & 0xFF) as f32 / 255.0;
            let mix = |channel: usize| {
                let base = f32::from(base[channel]);
                let art = art.map_or(base, |art| f32::from(art.get_pixel(x as u32, y as u32).0[channel]) * 0.94);
                art + (base - art) * melt
            };
            let [r, g, b] = [mix(0), mix(1), mix(2)];
            let brightness = grey([r, g, b]);
            let [r, g, b] = if light {
                // Dark text needs the opposite: dark art is lifted towards white.
                let floor = 256.0 - caps[x] * 0.9;
                let lift = ((floor - brightness) / (255.0 - brightness).max(1.0)).clamp(0.0, 1.0);
                [r, g, b].map(|channel| (channel + (255.0 - channel) * lift).min(254.0))
            } else {
                let nearby = around.as_ref().map_or(brightness, |around| {
                    let art = grey(around.get_pixel(x as u32, y as u32).0.map(f32::from));
                    art + (grey(base.map(f32::from)) - art) * melt
                });
                // Where no words lie, the art keeps its light.
                let knee = caps[x] * (0.80 + 0.19 * smooth(120.0, 250.0, caps[x]));
                let left = brightness * (knee / nearby.max(1.0)).min(1.0);
                // What still stands out is only bent down, not cut off.
                let room = caps[x] - knee;
                let bent = if left > knee { knee + room * (1.0 - ((knee - left) / room).exp()) } else { left };
                [r, g, b].map(|channel| channel * bent / brightness.max(1.0))
            };
            let [r, g, b] = [r, g, b].map(|channel| (channel + noise) as u8);
            *out = Rgb8Pixel::new(r, g, b);
        }
    }
    let flat = RgbImage::from_raw(width, height, picture.as_bytes().to_vec()).expect("the size matches");
    let mut glass = imageops::blur(&resized_rgb(&flat, None, 320, 180), 2.6);
    if !light {
        for channel in glass.iter_mut() {
            *channel = (f32::from(*channel) * 0.92 + 9.0) as u8;
        }
    }
    let colours: Vec<[u8; 3]> = glass.pixels().map(|pixel| pixel.0).collect();
    let near = crate::wallpaper::depth::with_depth(&colours, 320, 180);
    Scene {
        picture,
        glass: Backdrop::clone_from_slice(glass.as_raw(), 320, 180),
        near: Picture::clone_from_slice(&near, 320, 180),
        lights: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn png(width: u32, height: u32, colour: [u8; 3]) -> Vec<u8> {
        let mut bytes = Vec::new();
        RgbImage::from_pixel(width, height, Rgb(colour))
            .write_to(&mut Cursor::new(&mut bytes), image::ImageFormat::Png)
            .unwrap();
        bytes
    }

    #[test]
    fn a_dark_logo_stands_on_a_light_plate() {
        // A line of one colour with nothing around it.
        let logo = |colour: [u8; 3]| {
            let [r, g, b] = colour;
            let line = |y: u32| (20..40).contains(&y);
            let logo = RgbaImage::from_fn(100, 60, |_, y| Rgba([r, g, b, if line(y) { 255 } else { 0 }]));
            let logo = mark(&logo, 150, 90);
            assert_eq!(logo.dimensions(), (150, 90));
            logo.get_pixel(75, 10).0
        };
        assert_eq!(logo([10, 10, 30]), [238, 239, 243, 255]);
        assert_eq!(logo([240, 240, 240])[3], 0);
    }

    #[test]
    fn a_cover_shows_the_part_around_its_focus() {
        // Red at the left, blue at the right.
        let still = RgbImage::from_fn(160, 90, |x, _| if x < 80 { Rgb([200, 0, 0]) } else { Rgb([0, 0, 200]) });
        let mut bytes = Cursor::new(Vec::new());
        still.write_to(&mut bytes, image::ImageFormat::Png).unwrap();
        let middle = |focus: f64| {
            let card = collection(bytes.get_ref(), focus, None, false, Shape::Poster, 100).unwrap();
            assert_eq!((card.width(), card.height()), (100, 150));
            card.as_slice()[20 * 100 + 50]
        };
        assert!(middle(0.0).r > 150 && middle(0.0).b < 20);
        assert!(middle(1.0).b > 150 && middle(1.0).r < 20);
    }

    #[test]
    fn a_channel_s_logo_stands_out_from_its_plate() {
        let card = |ink: [u8; 4], around: [u8; 4]| {
            let logo = RgbaImage::from_fn(200, 100, |x, y| {
                Rgba(if (60..140).contains(&x) && (30..70).contains(&y) { ink } else { around })
            });
            let mut bytes = Cursor::new(Vec::new());
            logo.write_to(&mut bytes, image::ImageFormat::Png).unwrap();
            let card = channel(bytes.get_ref(), Shape::Wide, 268).unwrap();
            assert_eq!((card.width(), card.height()), (268, 151));
            let at = |x: usize, y: usize| card.as_slice()[y * 268 + x];
            (at(134, 75), at(12, 75))
        };
        let none = [0, 0, 0, 0];
        let (logo, plate) = card([255, 255, 255, 255], none);
        assert!(logo.r > 240 && plate.r < 90, "a white logo lies on a dark plate");
        let (logo, plate) = card([10, 10, 20, 255], none);
        assert!(logo.r < 30 && plate.r > 190, "a dark logo lies on a light plate");
        let (logo, plate) = card([220, 20, 30, 255], none);
        assert!(logo.r > 200 && plate.r < 110 && plate.r > plate.b, "a red logo lies on dark red");
        let (_, plate) = card([255, 255, 255, 255], [0, 90, 200, 255]);
        assert_eq!((plate.r, plate.g, plate.b), (0, 90, 200), "a logo's own background goes on");
    }

    #[test]
    fn dark_logos_turn_white_and_keep_their_red() {
        let turned = |colour: [u8; 4]| {
            let mut pixel = Rgba(colour);
            black_to_white(&mut pixel);
            pixel.0
        };
        assert_eq!(turned([0, 0, 0, 90]), [255, 255, 255, 90]);
        assert_eq!(turned([255, 255, 255, 255]), [255, 255, 255, 255]);
        assert_eq!(turned([255, 0, 0, 255]), [255, 0, 0, 255]);
    }

    #[test]
    fn posters_are_filled_and_rounded() {
        let poster = picture(&png(300, 300, [200, 0, 0]), Shape::Poster, 100).unwrap();
        assert_eq!((poster.width(), poster.height()), (100, 150));
        assert_eq!(poster.as_slice()[0].a, 0);
        assert_eq!(poster.as_slice()[75 * 100 + 50].a, 255);
    }

    /// White text over the brightest possible art keeps a 4.5:1 contrast where text sits.
    #[test]
    fn text_stays_readable_on_white_art() {
        let scene = scene(&png(640, 360, [255, 255, 255]), 640, Shade::Page).unwrap();
        let light = |x: usize, y: usize, white: f64| {
            let pixel = scene.picture.as_slice()[y * 640 + x];
            let linear = |channel: u8| (white + (1.0 - white) * f64::from(channel) / 255.0).powf(2.2);
            0.2126 * linear(pixel.r) + 0.7152 * linear(pixel.g) + 0.0722 * linear(pixel.b)
        };
        // The faintest text is white at 84 %. The spots are the title, the overview and the shelf names.
        for (x, y) in [(60, 80), (200, 150), (60, 190), (600, 280), (320, 340)] {
            let ratio = (light(x, y, 0.84) + 0.05) / (light(x, y, 0.0) + 0.05);
            assert!(ratio >= 4.5, "contrast is {ratio:.1} at {x},{y}");
        }
        assert!(light(600, 40, 0.0) > 0.6, "the art itself stays bright");
    }

    /// Names stand under posters all over a grid.
    #[test]
    fn names_stay_readable_everywhere_on_a_grid() {
        let scene = scene(&png(640, 360, [255, 255, 255]), 640, Shade::Trace).unwrap();
        for pixel in scene.picture.as_slice() {
            let light = |white: f64| {
                let linear = |channel: u8| (white + (1.0 - white) * f64::from(channel) / 255.0).powf(2.2);
                0.2126 * linear(pixel.r) + 0.7152 * linear(pixel.g) + 0.0722 * linear(pixel.b)
            };
            let ratio = (light(0.84) + 0.05) / (light(0.0) + 0.05);
            assert!(ratio >= 4.5, "contrast is {ratio:.1}");
        }
    }

    #[test]
    fn damaged_pictures_are_refused() {
        assert!(picture(b"not a picture", Shape::Poster, 100).is_err());
        assert!(scene(b"", 640, Shade::Page).is_err());
    }
}
