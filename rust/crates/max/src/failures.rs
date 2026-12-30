//! Streams that just didn't open. For a few hours they go behind the others, so that choosing by itself doesn't begin
//! with the same dead link again. None is hidden, and one that plays after all is forgotten here. Only a number stands
//! for a stream, never its link or name. The idea is from Nuviofy and Nuvio Alpha (GPL-3.0).

use std::collections::BTreeMap;

use nuvio_core::streams::Stream;

use crate::ranking::Facts;

const KEPT: u64 = 6 * 60 * 60;
const MOST: usize = 200;

/// Which streams failed, and when in seconds.
pub type Failures = BTreeMap<String, u64>;

/// What stays the same each time an add-on lists the stream for a film or an episode. Its link often doesn't.
fn key(video: &str, stream: &Stream) -> String {
    let hints = &stream.behavior_hints;
    let file = hints
        .filename
        .clone()
        .or_else(|| {
            stream.torrent_info_hash().map(|hash| hash.to_lowercase() + ":" + &format!("{:?}", stream.file_idx))
        })
        .unwrap_or_else(|| {
            let told = [&stream.name, &stream.title, &stream.description];
            told.into_iter().flatten().map(String::as_str).collect::<Vec<_>>().join("|")
        });
    let bytes = [video, "|", &stream.addon_id, "|", &file].into_iter().flat_map(str::bytes);
    let hash =
        bytes.fold(0xcbf2_9ce4_8422_2325_u64, |hash, byte| (hash ^ u64::from(byte)).wrapping_mul(0x100_0000_01b3));
    format!("{hash:x}")
}

pub fn note(failures: &mut Failures, video: &str, stream: &Stream, now: u64) {
    // A clock that was ahead must not keep a stream back for longer.
    failures.retain(|_, when| now.abs_diff(*when) < KEPT);
    while failures.len() >= MOST {
        let Some(oldest) = failures.iter().min_by_key(|(_, when)| **when).map(|(key, _)| key.clone()) else { break };
        failures.remove(&oldest);
    }
    failures.insert(key(video, stream), now);
}

/// It plays after all. Says whether that is news.
pub fn forgive(failures: &mut Failures, video: &str, stream: &Stream) -> bool {
    !failures.is_empty() && failures.remove(&key(video, stream)).is_some()
}

pub fn failed(failures: &Failures, video: &str, stream: &Stream, now: u64) -> bool {
    !failures.is_empty() && failures.get(&key(video, stream)).is_some_and(|when| now.abs_diff(*when) < KEPT)
}

/// Puts the streams that failed after the others, and otherwise leaves the order alone.
pub fn last(streams: &mut [(Stream, Facts)], failures: &Failures, video: &str, now: u64) {
    if !failures.is_empty() {
        streams.sort_by_cached_key(|(stream, _)| failed(failures, video, stream, now));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const NOW: u64 = 1_800_000_000;
    const HOUR: u64 = 60 * 60;

    fn stream(name: &str, link: &str) -> Stream {
        Stream { name: Some(name.into()), url: Some(link.into()), addon_id: "addon".into(), ..Stream::default() }
    }

    fn names(failures: &Failures, now: u64) -> Vec<String> {
        let mut all: Vec<_> =
            ["a", "b", "c"].map(|name| (stream(name, "https://x/2"), Facts::default())).into_iter().collect();
        last(&mut all, failures, "tt1", now);
        all.into_iter().filter_map(|(stream, _)| stream.name).collect()
    }

    #[test]
    fn what_failed_goes_last_for_six_hours_whatever_its_link() {
        let mut failures = Failures::new();
        note(&mut failures, "tt1", &stream("a", "https://x/1"), NOW);
        assert_eq!(names(&failures, NOW + 5 * HOUR), ["b", "c", "a"]);
        assert_eq!(names(&failures, NOW + 7 * HOUR), ["a", "b", "c"]);
        // The clock was set back since.
        assert_eq!(names(&failures, NOW - 7 * HOUR), ["a", "b", "c"]);
    }

    #[test]
    fn a_stream_that_plays_after_all_is_forgiven() {
        let mut failures = Failures::new();
        note(&mut failures, "tt1", &stream("a", "https://x/1"), NOW);
        assert!(forgive(&mut failures, "tt1", &stream("a", "https://x/3")));
        assert!(!forgive(&mut failures, "tt1", &stream("a", "https://x/3")));
        assert_eq!(names(&failures, NOW), ["a", "b", "c"]);
    }

    #[test]
    fn old_ones_and_too_many_are_dropped() {
        let mut failures = Failures::from([("old".to_owned(), NOW - 9 * HOUR)]);
        for number in 0..300 {
            note(&mut failures, "tt1", &stream(&number.to_string(), ""), NOW + number);
        }
        assert_eq!(failures.len(), MOST);
        let known = |name: &str| failed(&failures, "tt1", &stream(name, ""), NOW + 300);
        assert!(known("299") && !known("0"));
    }

    #[test]
    fn the_same_name_at_another_film_is_not_the_same_stream() {
        let mut failures = Failures::new();
        note(&mut failures, "tt1", &stream("1080p", "https://x/one"), NOW);
        assert!(failed(&failures, "tt1", &stream("1080p", "https://x/one"), NOW));
        assert!(!failed(&failures, "tt2", &stream("1080p", "https://x/two"), NOW));
    }
}
