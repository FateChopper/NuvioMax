//! On a TV Android plays them: `Sounds.kt` holds them ready.

use std::sync::mpsc::Receiver;

use super::{Order, Sound};

#[derive(Default)]
pub struct Speaker;

impl Speaker {
    pub fn follow(self, due: &Receiver<Order>) {
        // Those that wait while the TV is busy are not played afterwards, one on top of the other.
        for order in due {
            let play = match order {
                // A place without a sound only opens `Sounds.kt`.
                Order::Prepare => {
                    crate::android::sound(usize::MAX, 0.0);
                    continue;
                }
                Order::Play(play) if !play.is_late() => play,
                _ => continue,
            };
            let at = match play.sound {
                Sound::Move => play.take,
                Sound::Choose => 4,
                Sound::Back => 5,
                Sound::On => 6,
                Sound::Off => 7,
                Sound::Error => 8,
                Sound::Done => 9,
            };
            crate::android::sound(at, play.gain);
        }
    }
}
