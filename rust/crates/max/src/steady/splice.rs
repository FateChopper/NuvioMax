//! Joins two connections to the same channel (MPEG-TS). The new one mostly begins a few seconds before where the old
//! one broke off, or a little after. What was there already is left out, so nothing is seen twice.

use std::collections::HashMap;

pub const PACKET: usize = 188;
const SYNC: u8 = 0x47;
/// The clock of the stamps, and where it begins again.
const SECOND: i64 = 90_000;
const WRAP: i64 = 1 << 33;
/// Further away than this, it isn't the same clock any more.
const ELSEWHERE: i64 = 20 * SECOND;
/// Pictures this close follow each other, so nothing is missing between them.
const NEXT: i64 = SECOND / 5;
/// Waiting longer for a picture that needs no other one is worse than a broken picture for a moment.
const PATIENCE: i64 = 3 * SECOND;

/// The sound or the picture.
#[derive(Default)]
struct Track {
    video: bool,
    /// The part that is still arriving. Only whole ones go on, so that the next connection follows exactly.
    part: Vec<u8>,
    /// How much of it is still to come, if it says so. Subtitles are rare, so the next one would be long in coming.
    missing: Option<usize>,
    stamp: i64,
    /// The stamp of the last one that went on.
    last: Option<i64>,
    /// The new connection hasn't come to where the old one ended.
    behind: bool,
    /// The first stamp of the new connection.
    first: Option<i64>,
    /// The number of the last packet, also of the last one that went on, and what is added to those that come.
    counter: u8,
    sent: u8,
    shift: u8,
}

/// The new connection has another clock or other tracks.
#[derive(Debug, PartialEq)]
pub struct Elsewhere;

#[derive(Default)]
pub struct Splice {
    rest: Vec<u8>,
    tracks: HashMap<u16, Track>,
    joining: bool,
    /// The latest stamp of the old connection. That of a rare subtitle may be long ago.
    edge: Option<i64>,
    strangers: usize,
}

impl Splice {
    /// What comes from here on is from a new connection.
    pub fn join(&mut self) {
        self.rest.clear();
        self.strangers = 0;
        self.edge =
            self.tracks.values().filter_map(|track| track.last).reduce(|a, b| if since(a, b) > 0 { a } else { b });
        self.joining = self.edge.is_some();
        for track in self.tracks.values_mut() {
            track.part.clear();
            track.missing = None;
            track.counter = track.sent;
            track.first = None;
            track.behind = track.last.is_some();
        }
    }

    /// The new connection hasn't come to anything new yet.
    pub fn is_behind(&self) -> bool {
        self.joining
    }

    /// Adds to `out` what follows on what is there already.
    pub fn feed(&mut self, bytes: &[u8], out: &mut Vec<u8>) -> Result<(), Elsewhere> {
        self.rest.extend_from_slice(bytes);
        let rest = std::mem::take(&mut self.rest);
        let mut at = 0;
        while rest.len() - at >= PACKET {
            if rest[at] != SYNC {
                at += 1;
                continue;
            }
            self.packet(&rest[at..at + PACKET], out)?;
            at += PACKET;
        }
        self.rest = rest[at..].to_vec();
        Ok(())
    }

    fn packet(&mut self, packet: &[u8], out: &mut Vec<u8>) -> Result<(), Elsewhere> {
        let id = u16::from(packet[1] & 0x1F) << 8 | u16::from(packet[2]);
        let begins = packet[1] & 0x40 != 0;
        let head = begins.then(|| Head::read(packet)).flatten();
        if let Some(head) = &head {
            if self.joining && self.edge.is_some_and(|edge| since(head.stamp, edge).abs() > ELSEWHERE) {
                return Err(Elsewhere);
            }
            if self.joining && !self.tracks.contains_key(&id) {
                self.strangers += 1;
                if self.strangers > 20 {
                    return Err(Elsewhere);
                }
            }
            self.tracks.entry(id).or_default().begin(head, packet, out);
            if self.joining && self.tracks.values().any(|track| track.last.is_some() && !track.behind) {
                self.joining = false;
            }
        }
        match self.tracks.get_mut(&id) {
            // Lists of what the channel has, and everything before the first part.
            None => out.extend_from_slice(packet),
            Some(track) if track.behind => {}
            Some(track) => track.add(packet, out),
        }
        Ok(())
    }
}

impl Track {
    fn begin(&mut self, head: &Head, packet: &[u8], out: &mut Vec<u8>) {
        self.video = head.video;
        if !self.behind {
            self.pass(out);
            self.stamp = head.stamp;
            self.missing = head.length;
            return;
        }
        let ahead = since(head.stamp, self.last.unwrap_or(head.stamp));
        let first = *self.first.get_or_insert(head.stamp);
        if ahead <= 0 {
            return;
        }
        // After a gap, a picture that builds on missing ones would be broken.
        let follows = ahead <= NEXT || since(first, self.last.unwrap_or(first)) <= 0;
        if !self.video || follows || head.whole || since(head.stamp, first) > PATIENCE {
            self.behind = false;
            self.stamp = head.stamp;
            self.missing = head.length;
            self.shift = self.counter.wrapping_add(1).wrapping_sub(packet[3]) & 0x0F;
        }
    }

    /// The part is whole.
    fn pass(&mut self, out: &mut Vec<u8>) {
        if !self.part.is_empty() {
            out.append(&mut self.part);
            self.last = Some(self.stamp);
            self.sent = self.counter;
        }
    }

    fn add(&mut self, packet: &[u8], out: &mut Vec<u8>) {
        let from = self.part.len();
        self.part.extend_from_slice(packet);
        // The numbers of the packets go on too, or players take it for a loss.
        self.counter = packet[3].wrapping_add(self.shift) & 0x0F;
        self.part[from + 3] = packet[3] & 0xF0 | self.counter;
        if let Some(missing) = &mut self.missing {
            *missing = missing.saturating_sub(content(packet).map_or(0, <[u8]>::len));
            if *missing == 0 {
                self.missing = None;
                self.pass(out);
            }
        }
    }
}

/// How far `stamp` is after `other`, on a clock that begins again every 26 hours.
fn since(stamp: i64, other: i64) -> i64 {
    (stamp - other + WRAP / 2).rem_euclid(WRAP) - WRAP / 2
}

/// The beginning of a picture or a piece of sound.
struct Head {
    video: bool,
    /// When it is decoded.
    stamp: i64,
    /// It needs no other picture.
    whole: bool,
    /// How long all of it is with its beginning. Pictures mostly don't say.
    length: Option<usize>,
}

/// What a packet holds after its own beginning.
fn content(packet: &[u8]) -> Option<&[u8]> {
    match packet[3] & 0x30 {
        0x10 => packet.get(4..),
        0x30 => packet.get(5 + usize::from(packet[4])..),
        _ => None,
    }
}

impl Head {
    fn read(packet: &[u8]) -> Option<Self> {
        let whole = packet[3] & 0x20 != 0 && packet[4] > 0 && packet[5] & 0x40 != 0;
        let body = content(packet)?;
        let (&[0, 0, 1, kind, long, short, _, flags, _], times) = body.split_first_chunk::<9>()? else { return None };
        let video = matches!(kind, 0xE0..=0xEF);
        if !video && !matches!(kind, 0xBD | 0xC0..=0xDF | 0xFD) {
            return None;
        }
        // Pictures are sent in the order of the second time, if there is one.
        let time = match flags & 0xC0 {
            0x80 => times.get(..5)?,
            0xC0 => times.get(5..10)?,
            _ => return None,
        };
        let part = |at: usize| i64::from(time[at]);
        let stamp = (part(0) >> 1 & 7) << 30 | part(1) << 22 | (part(2) >> 1) << 15 | part(3) << 7 | part(4) >> 1;
        let length = usize::from(long) << 8 | usize::from(short);
        Some(Self { video, stamp, whole, length: (length > 0).then_some(length + 6) })
    }
}

#[cfg(test)]
pub mod tests {
    use super::*;

    const VIDEO: u16 = 0x100;
    const SOUND: u16 = 0x101;

    fn packet(id: u16, begins: Option<(u8, i64, bool)>, counter: u8, mark: u8) -> Vec<u8> {
        let mut packet = vec![SYNC, (id >> 8) as u8, id as u8, 0x10 | counter & 0x0F];
        if let Some((kind, stamp, whole)) = begins {
            packet[1] |= 0x40;
            packet[3] |= 0x20;
            packet.extend([1, if whole { 0x40 } else { 0 }]);
            packet.extend([0, 0, 1, kind, 0, 0, 0x80, 0x80, 5]);
            let time = [0x21 | (stamp >> 30 & 7) << 1, stamp >> 22, (stamp >> 14) | 1, stamp >> 7, (stamp << 1) | 1];
            packet.extend(time.map(|part| part as u8));
        }
        packet.resize(PACKET, mark);
        packet
    }

    /// The channel from one moment to another, in steps of 40 ms: a picture of two packets and one of sound.
    /// Every 25th picture needs no other.
    pub fn channel(from: i64, to: i64, clock: i64) -> Vec<u8> {
        let mut bytes = packet(0, None, 0, 0xFF);
        for step in from..to {
            let stamp = (clock + step * SECOND / 25).rem_euclid(WRAP);
            bytes.extend(packet(VIDEO, Some((0xE0, stamp, step % 25 == 0)), (step * 2) as u8, step as u8));
            bytes.extend(packet(VIDEO, None, (step * 2 + 1) as u8, step as u8));
            bytes.extend(packet(SOUND, Some((0xC0, stamp, false)), step as u8, step as u8));
        }
        bytes
    }

    /// The marks of the pictures or the sound, checking that the packets are numbered without a gap.
    fn seen(bytes: &[u8], id: u16) -> Vec<u8> {
        let of: Vec<&[u8]> = bytes
            .chunks(PACKET)
            .filter(|packet| packet[1] & 0x1F == (id >> 8) as u8 && packet[2] == id as u8)
            .collect();
        assert!(of.windows(2).all(|two| (two[0][3] + 1) & 0x0F == two[1][3] & 0x0F));
        of.iter().filter(|packet| packet[1] & 0x40 != 0).map(|packet| packet[187]).collect()
    }

    fn joined(old: &[u8], new: &[u8]) -> Result<Vec<u8>, Elsewhere> {
        let (mut splice, mut out) = (Splice::default(), Vec::new());
        for piece in old.chunks(1000) {
            splice.feed(piece, &mut out)?;
        }
        splice.join();
        for piece in new.chunks(777) {
            splice.feed(piece, &mut out)?;
        }
        Ok(out)
    }

    #[test]
    fn leaves_out_what_was_there_and_misses_nothing() {
        // The clock begins again in the middle.
        for clock in [0, WRAP - 2 * SECOND] {
            let old = channel(0, 100, clock);
            // It breaks off in the middle of a packet.
            let out = joined(&old[..old.len() - 250], &channel(40, 160, clock)).unwrap();
            let all: Vec<u8> = (0..159).collect();
            assert_eq!(seen(&out, VIDEO), all);
            assert_eq!(seen(&out, SOUND), all);
        }
    }

    #[test]
    fn after_a_gap_it_goes_on_with_a_whole_picture() {
        let out = joined(&channel(0, 50, 0), &channel(110, 160, 0)).unwrap();
        let pictures = seen(&out, VIDEO);
        assert_eq!((pictures[48], pictures[49], *pictures.last().unwrap()), (48, 125, 158));
        assert_eq!(seen(&out, SOUND)[49], 110);
    }

    /// A subtitle of two packets, which says how long it is.
    fn subtitle(step: i64) -> Vec<u8> {
        let stamp = step * SECOND / 25;
        let mut both = [packet(0x102, Some((0xBD, stamp, false)), 0, 7), packet(0x102, None, 1, 7)].concat();
        let length = (PACKET - 6 + PACKET - 4 - 6) as u16;
        both[10..12].copy_from_slice(&length.to_be_bytes());
        both
    }

    #[test]
    fn subtitles_go_on_at_once_and_may_be_rare() {
        let (mut splice, mut out) = (Splice::default(), Vec::new());
        splice.feed(&[channel(0, 5, 0), subtitle(5)].concat(), &mut out).unwrap();
        assert_eq!(out.chunks(PACKET).filter(|packet| packet[2] == 2).count(), 2);
        // The next one comes a minute later, right after the line broke.
        splice.feed(&channel(5, 1500, 0), &mut out).unwrap();
        splice.join();
        out.clear();
        splice.feed(&[channel(1450, 1505, 0), subtitle(1505), channel(1505, 1510, 0)].concat(), &mut out).unwrap();
        assert_eq!(out.chunks(PACKET).filter(|packet| packet[2] == 2).count(), 2);
        assert_eq!(seen(&out, SOUND).len(), 10);
    }

    #[test]
    fn notices_another_clock() {
        assert_eq!(joined(&channel(0, 50, 0), &channel(0, 50, 1000 * SECOND)), Err(Elsewhere));
    }
}
