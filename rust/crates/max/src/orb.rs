//! The glass orb that stands for a person, and the light behind it. Both are painted once for each person and size, so
//! that the screen only has to move finished pictures.

use slint::{Color, SharedPixelBuffer};

use crate::art::Picture;

type Rgb = [f32; 3];
/// Premultiplied, so that a stop without colour doesn't darken the way to it.
type Rgba = [f32; 4];

/// What the orb in the corner is made of.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Form {
    #[default]
    Glass,
    /// One colour, without light on it.
    Flat,
    /// A ticket with a notch at each side.
    Ticket,
}

/// How high a ticket is, and how deep its corners and notches are, as shares of its width.
const TICKET: [f32; 3] = [0.74, 0.07, 0.085];

/// How strong the edge of a flat one is. Ui draws the same one until the orbs are painted.
const EDGE: f32 = 0.2;

const WHITE: Rgb = [1.0; 3];
const BLACK: Rgb = [0.0; 3];

fn linear(x: f32) -> f32 {
    if x <= 0.04045 { x / 12.92 } else { ((x + 0.055) / 1.055).powf(2.4) }
}

fn gamma(x: f32) -> f32 {
    if x <= 0.003_130_8 { x * 12.92 } else { 1.055 * x.powf(1.0 / 2.4) - 0.055 }
}

fn to_oklab(color: Rgb) -> Rgb {
    let [r, g, b] = color.map(linear);
    let l = (0.412_221_46 * r + 0.536_332_55 * g + 0.051_445_995 * b).cbrt();
    let m = (0.211_903_5 * r + 0.680_699_5 * g + 0.107_396_96 * b).cbrt();
    let s = (0.088_302_46 * r + 0.281_718_85 * g + 0.629_978_7 * b).cbrt();
    [
        0.210_454_26 * l + 0.793_617_8 * m - 0.004_072_047 * s,
        1.977_998_5 * l - 2.428_592_2 * m + 0.450_593_7 * s,
        0.025_904_037 * l + 0.782_771_77 * m - 0.808_675_77 * s,
    ]
}

fn from_oklab([light, a, b]: Rgb) -> Rgb {
    let l = (light + 0.396_337_78 * a + 0.215_803_76 * b).powi(3);
    let m = (light - 0.105_561_346 * a - 0.063_854_17 * b).powi(3);
    let s = (light - 0.089_484_18 * a - 1.291_485_5 * b).powi(3);
    [
        4.076_741_7 * l - 3.307_711_6 * m + 0.230_969_94 * s,
        -1.268_438 * l + 2.609_757_4 * m - 0.341_319_4 * s,
        -0.004_196_086_3 * l - 0.703_418_6 * m + 1.707_614_7 * s,
    ]
    .map(|x| gamma(x.clamp(0.0, 1.0)))
}

/// A colour with a share of another in it, mixed the way eyes see it.
fn mix(color: Rgb, other: Rgb, share: f32) -> Rgb {
    let (from, to) = (to_oklab(color), to_oklab(other));
    from_oklab(std::array::from_fn(|at| from[at] + (to[at] - from[at]) * share))
}

fn rgb(color: Color) -> Rgb {
    [color.red(), color.green(), color.blue()].map(|x| f32::from(x) / 255.0)
}

fn seen([r, g, b]: Rgb, alpha: f32) -> Rgba {
    [r * alpha, g * alpha, b * alpha, alpha]
}

/// The colour at a place between the stops.
fn along(stops: &[(f32, Rgba)], at: f32) -> Rgba {
    let next = stops.partition_point(|stop| stop.0 <= at);
    match (next.checked_sub(1).map(|last| stops[last]), stops.get(next)) {
        (Some((from, a)), Some((to, b))) => {
            let share = (at - from) / (to - from);
            std::array::from_fn(|at| a[at] + (b[at] - a[at]) * share)
        }
        (Some((_, only)), None) => only,
        (None, _) => stops[0].1,
    }
}

fn over(below: Rgba, above: Rgba, share: f32) -> Rgba {
    std::array::from_fn(|at| above[at] * share + below[at] * (1.0 - above[3] * share))
}

/// Paints a square. `color` gets the place, from 0 to 1 each way.
fn painted(side: u32, color: impl Fn(f32, f32) -> Rgba) -> Picture {
    let mut buffer = SharedPixelBuffer::new(side, side);
    for (y, row) in buffer.make_mut_slice().chunks_mut(side as usize).enumerate() {
        for (x, pixel) in row.iter_mut().enumerate() {
            let [r, g, b, a] = color((x as f32 + 0.5) / side as f32, (y as f32 + 0.5) / side as f32);
            // Neighbours differ a little, or the long way from colour to nothing would show in steps.
            let grain = ((x * 5 + y * 3) % 8) as f32 / 8.0;
            let byte = |x: f32| (x * 255.0 + grain).min(255.0) as u8;
            *pixel = [byte(r / a.max(0.001)), byte(g / a.max(0.001)), byte(b / a.max(0.001)), byte(a)].into();
        }
    }
    buffer
}

fn away(x: f32, y: f32) -> f32 {
    (x * x + y * y).sqrt()
}

/// How much of a pixel lies in the round shape. `side` in pixels.
fn inside(x: f32, y: f32, side: u32) -> f32 {
    (deep(x, y) * side as f32 + 0.5).clamp(0.0, 1.0)
}

/// How far a place is from the edge of the round shape, where outside is below 0.
fn deep(x: f32, y: f32) -> f32 {
    0.5 - away(x - 0.5, y - 0.5)
}

/// The same for a ticket.
fn deep_in_ticket(x: f32, y: f32) -> f32 {
    let [height, corner, notch] = TICKET;
    let (across, up) = ((x - 0.5).abs(), (y - 0.5).abs());
    let (beyond_x, beyond_y) = (across - 0.5 + corner, up - height / 2.0 + corner);
    let edge = corner - away(beyond_x.max(0.0), beyond_y.max(0.0)) - beyond_x.max(beyond_y).min(0.0);
    let cut = away(across - 0.5, up) - notch;
    edge.min(cut)
}

/// The small orb of a theme and what shines on it. One without a shine has a thin edge, so that it can be seen on a page
/// of its own colour.
pub fn formed(form: Form, tint: Color, light: bool, side: u32) -> [Picture; 2] {
    let shape = match form {
        Form::Glass => return [body(tint, side), shine(tint, side)],
        Form::Flat => deep,
        Form::Ticket => deep_in_ticket,
    };
    let color = seen(rgb(tint), 1.0);
    let edged = over(color, seen(if light { BLACK } else { WHITE }, EDGE), 1.0);
    let thick = (side as f32 * 0.03).max(1.0);
    let paint = |x, y| {
        let deep = shape(x, y) * side as f32;
        let edge = (thick - deep + 0.5).clamp(0.0, 1.0);
        over(color, edged, edge).map(|part| part * (deep + 0.5).clamp(0.0, 1.0))
    };
    [painted(side, paint), Picture::new(0, 0)]
}

/// The orb without its shine: lit from below, and darker towards the top.
pub fn body(tint: Color, side: u32) -> Picture {
    let color = rgb(tint);
    let stops = [
        (0.0, seen(mix(color, WHITE, 0.30), 1.0)),
        (0.34, seen(color, 1.0)),
        (0.72, seen(mix(color, BLACK, 0.34), 1.0)),
        (1.0, seen(mix(color, BLACK, 0.52), 1.0)),
    ];
    let reach = away(0.5, 1.18);
    painted(side, |x, y| along(&stops, away(x - 0.5, y - 1.18) / reach).map(|part| part * inside(x, y, side)))
}

/// What lies over the letter or the picture: a thin edge that is lit from above and answers from below, a glow at the
/// foot, and an arc of light at the top.
pub fn shine(tint: Color, side: u32) -> Picture {
    let color = rgb(tint);
    let white = |alpha: f32| seen(WHITE, alpha);
    let edge = [
        (0.0, white(1.0)),
        (0.13, white(0.19)),
        (0.30, white(0.06)),
        (0.5, seen(mix(color, WHITE, 0.7), 1.0)),
        (0.7, white(0.06)),
        (0.87, white(0.19)),
        (1.0, white(1.0)),
    ];
    let foot = [(0.52, [0.0; 4]), (0.72, seen(mix(color, WHITE, 0.45), 1.0))];
    let arc = [(0.57, [0.0; 4]), (0.69, white(0.44)), (0.71, [0.0; 4])];
    // On a small orb the edge is still a pixel wide.
    let (starts, whole) = (0.482_f32.min(0.494 - 1.0 / side as f32), 0.488_f32.min(0.5 - 1.0 / side as f32));
    painted(side, |x, y| {
        let far = away(x - 0.5, y - 0.5);
        let turn = (x - 0.5).atan2(0.5 - y) / std::f32::consts::TAU;
        let mut seen = [0.0; 4];
        seen = over(seen, along(&edge, turn.rem_euclid(1.0)), ((far - starts) / (whole - starts)).clamp(0.0, 1.0));
        seen = over(seen, along(&foot, far / away(0.5, 0.5)), 0.55 * ((y - 0.6) / 0.4).clamp(0.0, 1.0));
        seen =
            over(seen, along(&arc, away(x - 0.5, y - 0.62) / away(0.5, 0.62)), 0.75 * (1.0 - y / 0.46).clamp(0.0, 1.0));
        seen.map(|part| part * inside(x, y, side))
    })
}

/// The colour of the letter: white, but dark on the few orbs that are nearly white themselves.
pub fn ink(tint: Color) -> Color {
    let [r, g, b] = rgb(tint).map(linear);
    let bright = 0.2126 * r + 0.7152 * g + 0.0722 * b;
    if bright > 0.7 { Color::from_rgb_u8(12, 10, 18) } else { Color::from_rgb_u8(255, 255, 255) }
}

/// How the light runs out: at the middle, at 26 and at 52 of the 70 hundredths where it ends.
fn glow(tint: Color, light: bool) -> [(f32, Rgba); 4] {
    let color = rgb(tint);
    let [near, middle, far] = if light {
        [seen(color, 0.5), seen(color, 0.26), seen(color, 0.07)]
    } else {
        [seen(mix(color, BLACK, 0.18), 1.0), seen(mix(color, BLACK, 0.58), 1.0), seen(color, 0.14)]
    };
    [(0.0, near), (0.26, middle), (0.52, far), (0.70, [0.0; 4])]
}

/// How strong the light is on the page.
pub const STRENGTH: f32 = 0.9;

/// The light behind the person who is chosen, to be shown very large.
pub fn light(tint: Color, light: bool, side: u32) -> Picture {
    let stops = glow(tint, light);
    painted(side, |x, y| along(&stops, away(x - 0.5, y - 0.5) / away(0.5, 0.5)))
}

/// The same light on the page's background, as three colours to draw it with.
pub fn lit(tint: Color, light: bool, page: Color) -> [Color; 3] {
    let page = seen(rgb(page), 1.0);
    let [near, middle, far, _] = glow(tint, light);
    [near, middle, far].map(|(_, color)| {
        let [r, g, b, _] = over(page, color, STRENGTH).map(|x| (x * 255.0).round() as u8);
        Color::from_rgb_u8(r, g, b)
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    const BLUE: Color = Color::from_rgb_u8(0x2f, 0x8b, 0xff);

    #[test]
    fn mixing_nothing_keeps_the_colour() {
        for (mixed, own) in mix(rgb(BLUE), WHITE, 0.0).into_iter().zip(rgb(BLUE)) {
            assert!((mixed - own).abs() < 0.004);
        }
        assert!(mix(rgb(BLUE), WHITE, 1.0).iter().all(|part| *part > 0.99));
    }

    #[test]
    fn the_orb_is_round_and_lit_from_below() {
        let picture = body(BLUE, 100);
        let at = |x: usize, y: usize| picture.as_slice()[y * 100 + x];
        assert_eq!((at(0, 0).a, at(99, 99).a, at(50, 50).a), (0, 0, 255));
        assert!(at(50, 90).b > at(50, 10).b);
        let shine = shine(BLUE, 100);
        assert!(shine.as_slice()[50].a > 100, "the edge is bright above");
        assert!(shine.as_slice()[50 * 100 + 50].a < 20, "the letter stays clear");
    }

    #[test]
    fn a_ticket_has_notches_and_flat_ones_no_light() {
        let [ticket, shine] = formed(Form::Ticket, BLUE, false, 100);
        let at = |x: usize, y: usize| ticket.as_slice()[y * 100 + x].a;
        assert_eq!((at(50, 50), at(50, 5), at(2, 50), at(97, 50), at(2, 30)), (255, 0, 0, 0, 255));
        assert_eq!(shine.width(), 0);
        let black = Color::from_rgb_u8(5, 6, 10);
        let [flat, _] = formed(Form::Flat, black, false, 100);
        let at = |x: usize, y: usize| flat.as_slice()[y * 100 + x];
        assert_eq!((at(50, 10), at(0, 0).a), (at(50, 90), 0));
        assert!(at(50, 1).r > 45 && at(50, 10).r < 8, "its edge can be seen on black");
        let [flat, _] = formed(Form::Flat, Color::from_rgb_u8(250, 250, 250), true, 100);
        assert!(flat.as_slice()[150].r < 210, "and on white");
    }

    #[test]
    fn the_letter_can_be_read() {
        let white = Color::from_rgb_u8(255, 255, 255);
        for tint in [BLUE, Color::from_rgb_u8(0xff, 0x9d, 0x1c), Color::from_rgb_u8(0x10, 0x14, 0x18)] {
            assert_eq!(ink(tint), white);
        }
        assert_ne!(ink(Color::from_rgb_u8(0xf4, 0xf4, 0xf0)), white);
    }

    #[test]
    fn the_light_ends_before_the_edge_of_its_picture() {
        let picture = light(BLUE, false, 64);
        assert!(picture.as_slice()[..64].iter().all(|pixel| pixel.a < 8));
        assert_eq!(picture.as_slice()[32 * 64 + 32].a, 255);
    }

    #[test]
    fn the_light_on_a_page_keeps_the_pages_kind() {
        let white = Color::from_rgb_u8(255, 255, 255);
        let sum = |color: Color| u32::from(color.red()) + u32::from(color.green()) + u32::from(color.blue());
        assert!(sum(lit(BLUE, true, white)[2]) > 700);
        assert!(sum(lit(BLUE, false, Color::from_rgb_u8(5, 6, 10))[2]) < 130);
    }
}
