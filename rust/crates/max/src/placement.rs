//! The size of the desktop's window: as it was left, or one that suits the screen.

use crate::{MainWindow, Ui};
use serde::{Deserialize, Serialize};
use slint::winit_030::{EventResult, WinitWindowAccessor, winit};
use slint::{ComponentHandle, LogicalPosition, LogicalSize};
use std::cell::Cell;
use std::path::{Path, PathBuf};
use std::rc::Rc;

/// The layouts are drawn for this size.
const DRAWN: (f32, f32) = (1440.0, 810.0);

#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
struct Place {
    width: f32,
    height: f32,
    maximized: bool,
}

/// Large on a large screen, and never larger than the screen has room for.
fn suits(screen: (f32, f32), wanted: Option<(f32, f32)>) -> (f32, f32) {
    let side = |drawn: f32, screen: f32, wanted: Option<f32>, most: f32| {
        wanted.unwrap_or(drawn.max(screen * 0.72)).min(screen * most).round()
    };
    let wanted = wanted.unzip();
    // Panels and the title bar take some of the height.
    (side(DRAWN.0, screen.0, wanted.0, 0.94), side(DRAWN.1, screen.1, wanted.1, 0.88))
}

/// Where a window goes that would reach out of the screen or under the panel at its lower edge.
fn moved(at: (f32, f32), size: (f32, f32), screen: (f32, f32)) -> Option<(f32, f32)> {
    let fits = at.0 >= 0.0 && at.1 >= 0.0 && at.0 + size.0 <= screen.0 && at.1 + size.1 <= screen.1 * 0.94;
    // More of the room is left below, where most panels are.
    (!fits).then(|| (((screen.0 - size.0) / 2.0).max(0.0), ((screen.1 - size.1) / 3.0).max(0.0)))
}

/// Keeps the window's size from one start to the next.
pub struct Placement {
    file: PathBuf,
    now: Rc<Cell<Option<Place>>>,
}

impl Placement {
    pub fn restore(window: &MainWindow, data: &Path) -> Self {
        let file = data.join("window.json");
        let left: Option<Place> = std::fs::read(&file).ok().and_then(|bytes| serde_json::from_slice(&bytes).ok());
        let now = Rc::new(Cell::new(left));
        let (weak, resized) = (window.as_weak(), now.clone());
        window.window().on_winit_window_event(move |inner, event| {
            crate::immersion::frame::happened(event);
            crate::input::window_event(inner, event);
            if crate::touch::happened(&weak, event, inner.scale_factor()).0 {
                return EventResult::PreventDefault;
            }
            if let winit::event::WindowEvent::Resized(size) = event
                && let Some(window) = weak.upgrade()
            {
                let maximized = inner.with_winit_window(|window| window.is_maximized()).unwrap_or(false);
                let size = size.to_logical::<f32>(f64::from(inner.scale_factor()));
                let shown = window.get_full() || window.global::<Ui>().get_mini() || size.width < 1.0;
                if maximized {
                    let (width, height) = resized.get().map_or(DRAWN, |place| (place.width, place.height));
                    resized.set(Some(Place { width, height, maximized }));
                } else if !shown {
                    resized.set(Some(Place { width: size.width, height: size.height, maximized }));
                }
            }
            EventResult::Propagate
        });
        let weak = window.as_weak();
        let task = slint::spawn_local(async move {
            let Some(window) = weak.upgrade() else { return };
            let Ok(inner) = window.window().winit_window().await else { return };
            let screen = inner.current_monitor().or_else(|| inner.primary_monitor());
            let Some(screen) = screen.or_else(|| inner.available_monitors().next()) else { return };
            let corner = screen.position().to_logical::<f32>(inner.scale_factor());
            let screen = screen.size().to_logical::<f32>(inner.scale_factor());
            if window.get_full() || screen.width < 1.0 {
                return;
            }
            let (width, height) = suits((screen.width, screen.height), left.map(|place| (place.width, place.height)));
            window.window().set_size(LogicalSize::new(width, height));
            // Wayland doesn't tell where a window is, and places it well itself.
            if let Ok(at) = inner.outer_position() {
                let at = at.to_logical::<f32>(inner.scale_factor());
                if let Some((x, y)) =
                    moved((at.x - corner.x, at.y - corner.y), (width, height), (screen.width, screen.height))
                {
                    window.window().set_position(LogicalPosition::new(corner.x + x, corner.y + y));
                }
            }
            if left.is_some_and(|place| place.maximized) {
                window.window().set_maximized(true);
            }
        });
        if let Err(error) = task {
            eprintln!("The window keeps its first size: {error}");
        }
        Self { file, now }
    }

    pub fn keep(&self) {
        if let Some(bytes) = self.now.get().and_then(|place| serde_json::to_vec(&place).ok()) {
            let _ = crate::store::write_private(&self.file, &bytes);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::{moved, suits};

    #[test]
    fn fits_small_screens_and_grows_on_large_ones() {
        assert_eq!(suits((1366.0, 768.0), None), (1284.0, 676.0));
        assert_eq!(suits((1920.0, 1080.0), None), (1440.0, 810.0));
        assert_eq!(suits((2560.0, 1440.0), None), (1843.0, 1037.0));
    }

    #[test]
    fn a_window_that_reaches_too_far_is_moved() {
        let (small, size) = ((1366.0, 768.0), (1284.0, 676.0));
        // Windows puts each new window a little further down and to the right.
        assert_eq!(moved((104.0, 104.0), size, small), Some((41.0, 92.0 / 3.0)));
        assert_eq!(moved((26.0, 26.0), size, small), None);
        assert_eq!(moved((100.0, 100.0), (1440.0, 810.0), (1920.0, 1080.0)), None);
    }

    #[test]
    fn keeps_the_last_size_unless_the_screen_is_smaller() {
        assert_eq!(suits((1920.0, 1080.0), Some((1000.0, 600.0))), (1000.0, 600.0));
        assert_eq!(suits((1280.0, 800.0), Some((1800.0, 1000.0))), (1203.0, 704.0));
    }
}
