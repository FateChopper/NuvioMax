//! What moves while a video loads: our own animations, drawn by the graphics card over the finished frame.

use std::borrow::Cow;
use std::cell::OnceCell;
use std::ffi::{CStr, c_void};
use std::time::Instant;

use image::GenericImageView;
use serde::{Deserialize, Serialize};
use slint::{ComponentHandle, Image, SharedPixelBuffer};

use crate::boot::Glass;
use crate::{Look, MainWindow, Ui};

/// Shown as the glass logo where a page would say something. `Waiting.sign` in widgets.slint is the same.
pub const WAITS: &str = "…";

/// The pictures of the glass logo, once for all pages that show it.
#[cfg(not(target_os = "android"))]
fn packed() -> Cow<'static, [u8]> {
    include_bytes!("../ui/icons/waits.webp").into()
}

/// On Android the app's own screens show it too, so it is among the assets.
#[cfg(target_os = "android")]
fn packed() -> Cow<'static, [u8]> {
    crate::android::asset(c"waits.webp").unwrap_or_default().into()
}

/// Gives the pages the glass logo's pictures, which are only unpacked when the first page waits.
pub fn connect(window: &MainWindow) {
    let pictures = OnceCell::new();
    let unpack = || match crate::art::decode(&packed()) {
        Ok(picture) => {
            let (picture, (width, height)) = (picture.to_rgba8(), picture.dimensions());
            Image::from_rgba8(SharedPixelBuffer::clone_from_slice(&picture, width, height))
        }
        Err(_) => Image::default(),
    };
    window.global::<Ui>().on_waits(move || pictures.get_or_init(unpack).clone());
}

pub const SHADER: &str = include_str!("loading.glsl");

/// How long it takes to appear and to go, in seconds.
const FADE: f32 = 0.34;
/// The shape reaches this far out of the middle, as a share of the square it is drawn in.
const UNITS: f32 = 0.40;

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
pub enum Kind {
    /// The one that suits the theme. It was kept as `Theme` while it was what everyone started with.
    #[serde(rename = "Themed")]
    Theme,
    /// The logo.
    #[default]
    #[serde(alias = "Theme")]
    Pane,
    Ring,
    Liquid,
    Tiles,
    Bars,
    Orbit,
    Reel,
    Line,
    Off,
}

impl Kind {
    pub const ALL: [Self; 10] = [
        Self::Pane,
        Self::Theme,
        Self::Ring,
        Self::Liquid,
        Self::Tiles,
        Self::Bars,
        Self::Orbit,
        Self::Reel,
        Self::Line,
        Self::Off,
    ];

    pub fn name(self) -> &'static str {
        match self {
            Self::Theme => "Suits the theme",
            Self::Pane => "NUVIO logo",
            Self::Ring => "Glass ring",
            Self::Liquid => "Liquid",
            Self::Tiles => "Tiles",
            Self::Bars => "Bars",
            Self::Orbit => "Orbit",
            Self::Reel => "Film reel",
            Self::Line => "Thin line",
            Self::Off => "Off",
        }
    }

    /// The number the shader knows it by, or 0 for none.
    pub fn number(self, theme: &str) -> i32 {
        match self {
            Self::Theme => Self::of(theme).number(theme),
            Self::Pane => 1,
            Self::Ring => 2,
            Self::Liquid => 3,
            Self::Tiles => 4,
            Self::Bars => 5,
            Self::Orbit => 6,
            Self::Reel => 7,
            Self::Line => 8,
            Self::Off => 0,
        }
    }

    fn of(theme: &str) -> Self {
        match theme.split('/').next().unwrap_or_default() {
            "" | "nuvio" => Self::Pane,
            "liquid-glass" => Self::Liquid,
            "plaza" | "handheld" | "spotlight" | "mosaic" | "bubbles" => Self::Tiles,
            "binge-night" | "blue-hour" | "storybook" | "screening" | "marquee" | "greenroom" => Self::Ring,
            _ => Self::Orbit,
        }
    }
}

#[derive(Default)]
pub struct Loading {
    /// None inside when this graphics card can't draw it. Slint shows something simpler then.
    glass: Option<Option<Glass>>,
    last: Option<Instant>,
    time: f32,
    shown: f32,
    /// Where it was drawn last, for leaving from there.
    place: (f32, f32, f32),
}

impl Loading {
    /// Draws the next frame, as long as something loads or the animation is still fading out.
    pub fn draw(&mut self, window: &MainWindow, loader: Option<&dyn Fn(&CStr) -> *const c_void>) {
        let ui = window.global::<Ui>();
        let (page, small) = (ui.get_opening(), ui.get_buffering());
        if !page && !small && self.shown <= 0.0 {
            return;
        }
        let now = Instant::now();
        // A slow frame slows it down instead of making it jump.
        let step = self.last.map_or(0.0, |last| now.duration_since(last).as_secs_f32().min(1.0 / 12.0));
        self.last = Some(now);
        self.time += step;
        let by = if ui.get_reduce_motion() { 1.0 } else { step / FADE };
        self.shown = if page || small { (self.shown + by).min(1.0) } else { (self.shown - by).max(0.0) };
        let glass = self.glass.get_or_insert_with(|| loader.and_then(|loader| Glass::new(loader, SHADER)));
        let kind = ui.get_loading_kind();
        ui.set_loading_plain(glass.is_none() && kind > 0);
        let (size, scale) = (window.window().size(), window.window().scale_factor());
        let (width, height) = (size.width as f32, size.height as f32);
        if page {
            let side = ui.get_loading_size() * scale;
            self.place = ((width - side) / 2.0, ui.get_loading_top() * scale, side);
        } else if small {
            let side = ui.get_loading_size() * scale * 0.72;
            self.place = ((width - side) / 2.0, (height - side) / 2.0, side);
        }
        if let Some(glass) = glass.as_ref().filter(|_| kind > 0) {
            let look = window.global::<Look>();
            let color =
                |color: slint::Color| [color.red(), color.green(), color.blue()].map(|part| f32::from(part) / 255.0);
            // With one colour the shapes lose their depth, so the second is the art's when a theme has only one.
            let (first, second) = (color(look.get_accent()), color(look.get_accent_alt()));
            let second = if first == second { color(ui.get_tint_b()) } else { second };
            let (x, y, side) = self.place;
            // Eased, so it settles softly at both ends.
            let shown = self.shown * self.shown * (3.0 - 2.0 * self.shown);
            glass.draw(
                (width, height),
                self.place,
                &[
                    (c"uUnit", &[side * UNITS]),
                    (c"uCenter", &[x + side / 2.0, y + side / 2.0]),
                    (c"uTime", &[if ui.get_reduce_motion() { 0.9 } else { self.time }]),
                    (c"uKind", &[kind as f32]),
                    (c"uShow", &[shown]),
                    (c"uA", &first),
                    (c"uB", &second),
                ],
            );
        }
        if self.shown <= 0.0 && !page && !small {
            (self.time, self.last) = (0.0, None);
        }
        ui.set_loading_time(self.time);
        window.window().request_redraw();
    }

    /// Frees what it used, while the window's context is current.
    pub fn end(&mut self) {
        if let Some(Some(glass)) = self.glass.take() {
            glass.delete();
        }
    }
}

/// The loading screen for Android's player, which is a window of its own.
#[cfg(target_os = "android")]
#[derive(Debug, Clone, Default)]
pub struct Page {
    kind: i32,
    still: bool,
    cinematic: bool,
    colours: [u32; 2],
    art: Option<slint::SharedPixelBuffer<slint::Rgb8Pixel>>,
    file: std::path::PathBuf,
    pub fonts: (&'static str, &'static str),
}

#[cfg(target_os = "android")]
impl Page {
    /// What the app's own loading screen shows now.
    pub fn of(window: &MainWindow) -> Self {
        let (ui, look) = (window.global::<Ui>(), window.global::<Look>());
        let scene = if ui.get_scene_front() { ui.get_scene_b() } else { ui.get_scene_a() };
        let colour = |colour: slint::Color| {
            u32::from(colour.red()) << 16 | u32::from(colour.green()) << 8 | u32::from(colour.blue())
        };
        let (first, second) = (look.get_accent(), look.get_accent_alt());
        let second = if first == second { ui.get_tint_b() } else { second };
        Self {
            kind: ui.get_loading_kind(),
            still: ui.get_reduce_motion(),
            cinematic: look.get_cinematic(),
            colours: [colour(first), colour(second)],
            art: scene.to_rgb8(),
            file: Default::default(),
            fonts: Default::default(),
        }
    }

    /// Writes its picture where the player can read it. It takes a moment.
    pub fn save(&mut self, folder: &std::path::Path) {
        // The picture of the video before must not show up for this one.
        let file = folder.join("loading-art.jpg");
        let _ = std::fs::remove_file(&file);
        if let Some(art) = self.art.take() {
            let _ =
                image::save_buffer(&file, art.as_bytes(), art.width(), art.height(), image::ExtendedColorType::Rgb8);
        }
        self.file = file;
    }

    pub fn describe(&self) -> serde_json::Value {
        serde_json::json!({
            "kind": self.kind,
            "still": self.still,
            "cinematic": self.cinematic,
            "first": self.colours[0],
            "second": self.colours[1],
            "art": self.file,
            "font": self.fonts.0,
            "bold": self.fonts.1,
            "shader": SHADER,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_glass_logo_has_its_ninety_pictures() {
        let pictures = crate::art::decode(&packed()).expect("it is a picture");
        assert_eq!(pictures.dimensions(), (10 * 144, 9 * 144));
    }

    #[test]
    fn every_theme_has_an_animation() {
        assert_eq!(Kind::default(), Kind::Pane);
        // Who never picked one has the logo now, and can still pick what suits the theme.
        let read = |kept| serde_json::from_str::<Kind>(kept).unwrap();
        assert_eq!(read("\"Theme\""), Kind::Pane);
        assert_eq!(read("\"Ring\""), Kind::Ring);
        assert_eq!(read(&serde_json::to_string(&Kind::Theme).unwrap()), Kind::Theme);
        for theme in ["", "nuvio/", "mixtape/Dark", "no such theme"] {
            assert!((1..=8).contains(&Kind::Theme.number(theme)), "{theme}");
        }
        assert_eq!(Kind::Off.number("nuvio/"), 0);
    }
}
