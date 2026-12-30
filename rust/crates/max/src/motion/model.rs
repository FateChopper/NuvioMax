//! The AI model for smooth motion, which the viewer downloads: RIFE 4.6 by hzwer, under the MIT licence.
//! `tools/motion_model.py` makes the file.

use std::path::{Path, PathBuf};

use crate::app::{App, post};
use crate::fetch;
use crate::models::PLACE;

/// Its place under the models on the website, and on this device under those for upscaling.
const FILE: &str = "motion-rife-4.6.bin";
pub const SIZE: u64 = 10_050_976;
const SUM: &str = "7ade253ec8481ca04208923c175f9a8ad37560fc7be58788c615540409c68082";

fn place(folder: &Path) -> PathBuf {
    folder.join("motion").join(FILE)
}

/// The file, once it is here.
pub fn file(folder: &Path) -> Option<PathBuf> {
    Some(place(folder)).filter(|file| std::fs::metadata(file).is_ok_and(|facts| facts.len() == SIZE))
}

impl App {
    /// The model when the viewer wants it and it is here.
    pub fn motion_model(&self) -> Option<PathBuf> {
        self.store.data.settings.motion_ai.then(|| file(&self.data_folder)).flatten()
    }

    /// Gets the model when it is wanted and missing.
    pub fn load_motion_model(&mut self) {
        let wanted = self.store.data.settings.motion_ai && file(&self.data_folder).is_none();
        if !wanted || self.motion_loading.is_some() {
            return;
        }
        self.motion_loading = Some(0);
        let (client, folder) = (self.client.clone(), self.data_folder.clone());
        self.spawn(async move {
            let tell = |percent| post(move |app| app.motion_loads(Some(percent)));
            let url = format!("{PLACE}models/{FILE}");
            let loaded = fetch::get(&client, &url, &place(&folder), (SIZE, SUM), fetch::BROKE_OFF, tell).await;
            post(move |app| {
                if loaded.is_err() {
                    // Turning it on again is how to try once more.
                    app.store.data.settings.motion_ai = false;
                    app.store.save();
                    app.toast(fetch::BROKE_OFF);
                }
                app.motion_loads(None);
            });
        });
    }

    fn motion_loads(&mut self, percent: Option<u64>) {
        self.motion_loading = percent;
        if self.screen == crate::Screen::Settings && !self.typing_key {
            self.show_setting_rows();
        }
    }
}
