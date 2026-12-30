//! The graphics cards of TVs draw a picture in small tiles and read what was there back from memory, unless the first thing
//! they are told is to clear it. The backgrounds are drawn after the window was cleared, so it needs that once more.

use std::ffi::{CStr, c_void};

use slint::ComponentHandle;

use crate::boot::gl;
use crate::{Look, MainWindow};

gl! {
    bind_framebuffer = c"glBindFramebuffer"(u32, u32);
    disable = c"glDisable"(u32);
    color_mask = c"glColorMask"(u8, u8, u8, u8);
    depth_mask = c"glDepthMask"(u8);
    clear_color = c"glClearColor"(f32, f32, f32, f32);
    clear = c"glClear"(u32);
}

#[derive(Default)]
pub struct Tiles(Option<Gl>);

impl Tiles {
    /// Right before the window is drawn, with nothing in it yet.
    pub fn start(&mut self, window: &MainWindow, loader: &dyn Fn(&CStr) -> *const c_void) {
        if self.0.is_none() {
            self.0 = Gl::read(loader);
        }
        let Some(gl) = &self.0 else { return };
        let colour = window.global::<Look>().get_background();
        let [red, green, blue] = [colour.red(), colour.green(), colour.blue()].map(|part| f32::from(part) / 255.0);
        // SAFETY: the context is current.
        unsafe {
            (gl.bind_framebuffer)(0x8D40, 0);
            (gl.disable)(0x0C11);
            (gl.color_mask)(1, 1, 1, 1);
            (gl.depth_mask)(1);
            (gl.clear_color)(red, green, blue, 1.0);
            // The colours, the stencil, and the depth where the window has one. What is left out would still be read.
            (gl.clear)(0x4500);
        }
    }

    pub fn end(&mut self) {
        self.0 = None;
    }
}
