//! Finds channels by name, number and group, whatever group is open. The phone app has the same rules.

use std::collections::{HashMap, HashSet};

use unicode_normalization::UnicodeNormalization;
use unicode_normalization::char::is_combining_mark;

use crate::live::Channel;

/// The names as a search compares them. Making them takes a moment with tens of thousands of channels, and each search
/// after that a few milliseconds.
#[derive(Default)]
pub struct Names {
    names: Vec<String>,
    /// For each channel, its group's place in `groups`.
    group: Vec<usize>,
    groups: Vec<String>,
}

/// How well a channel fits, the best first.
#[derive(Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
enum Match {
    Number,
    /// By how much longer the channel's number is.
    NumberStart(usize),
    NameStart,
    Name,
    Group,
}

/// Without capitals and accents, so that "telé" finds "TELE". A Greek s at a word's end is one like any other.
pub fn searchable(text: &str) -> String {
    let small = text.trim().to_lowercase();
    if small.is_ascii() {
        return small;
    }
    let letters = small.nfd().filter(|letter| !is_combining_mark(*letter));
    letters.map(|letter| if letter == 'ς' { 'σ' } else { letter }).collect()
}

/// 007 is channel 7.
fn plain(number: &str) -> &str {
    let plain = number.trim().trim_start_matches('0');
    if plain.is_empty() { "0" } else { plain }
}

impl Names {
    pub fn of(channels: &[Channel]) -> Self {
        let mut known: HashMap<&str, usize> = HashMap::new();
        let mut found = Self::default();
        for channel in channels {
            found.names.push(searchable(&channel.name));
            let group = *known.entry(&channel.group).or_insert_with(|| {
                found.groups.push(searchable(&channel.group));
                found.groups.len() - 1
            });
            found.group.push(group);
        }
        found
    }

    /// The places of the channels that hold every word in their name or group, the best first and favourites before
    /// others. Only digits also find the channel's number. `channels` are those the names are of.
    pub fn find(&self, channels: &[Channel], query: &str, favourites: &[String]) -> Vec<usize> {
        let query = searchable(query);
        let words: Vec<&str> = query.split_whitespace().collect();
        let text = words.join(" ");
        if text.is_empty() {
            return (0..self.names.len()).collect();
        }
        let number = text.bytes().all(|letter| letter.is_ascii_digit()).then(|| plain(&text));
        let favourites: HashSet<&str> = favourites.iter().map(String::as_str).collect();
        let fits = |at: usize, channel: &Channel| {
            if let Some(number) = number.filter(|_| !channel.number.is_empty()) {
                match plain(&channel.number).strip_prefix(number) {
                    Some("") => return Some(Match::Number),
                    Some(rest) => return Some(Match::NumberStart(rest.len())),
                    None => {}
                }
            }
            let (name, group) = (&self.names[at], &self.groups[self.group[at]]);
            if name.starts_with(&text) {
                Some(Match::NameStart)
            } else if words.iter().all(|word| name.contains(word)) {
                Some(Match::Name)
            } else {
                words.iter().all(|word| name.contains(word) || group.contains(word)).then_some(Match::Group)
            }
        };
        let mut found: Vec<_> = channels
            .iter()
            .enumerate()
            .take(self.names.len())
            .filter_map(|(at, channel)| Some((fits(at, channel)?, !favourites.contains(channel.id.as_str()), at)))
            .collect();
        // Favourites come before a shorter number, as on the phone, and those that fit equally keep the playlist's order.
        found.sort_by_key(|(fits, other, at)| match fits {
            Match::NumberStart(longer) => (Match::NumberStart(0), *other, *longer, *at),
            fits => (*fits, *other, 0, *at),
        });
        found.into_iter().map(|(.., at)| at).collect()
    }
}

/// Whether a group's name holds every word.
pub fn is_group(name: &str, query: &str) -> bool {
    let (name, query) = (searchable(name), searchable(query));
    query.split_whitespace().all(|word| name.contains(word))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn channel(name: &str, number: &str, group: &str) -> Channel {
        Channel { id: name.into(), name: name.into(), number: number.into(), group: group.into(), ..Channel::default() }
    }

    fn found(channels: &[Channel], query: &str, favourites: &[&str]) -> Vec<String> {
        let favourites: Vec<String> = favourites.iter().map(|&id| id.into()).collect();
        let found = Names::of(channels).find(channels, query, &favourites);
        found.into_iter().map(|at| channels[at].name.clone()).collect()
    }

    #[test]
    fn a_name_that_begins_so_comes_first_and_a_group_last() {
        let channels = [
            channel("Quiz", "", "UK Sport"),
            channel("Summit Sport", "", "UK"),
            channel("Sport One", "", "UK"),
            channel("Sport Two", "", "UK"),
            channel("Kite", "", "Kids"),
        ];
        assert_eq!(found(&channels, " SPORT ", &["Sport Two"]), ["Sport Two", "Sport One", "Summit Sport", "Quiz"]);
        assert_eq!(found(&channels, "uk two", &[]), ["Sport Two"], "each word may be in the name or the group");
        assert_eq!(found(&channels, "", &[]).len(), 5);
        assert!(found(&channels, "nothing", &[]).is_empty());
    }

    #[test]
    fn capitals_and_accents_make_no_difference() {
        let channels = [channel("TÉLÉ Québec", "", ""), channel("ΕΡΤ Ειδήσεις", "", ""), channel("Việt Nam", "", "")];
        for (query, name) in [
            ("tele que", "TÉLÉ Québec"),
            ("ΕΡΤ ΕΙΔΗΣ", "ΕΡΤ Ειδήσεις"),
            ("ειδησεις", "ΕΡΤ Ειδήσεις"),
            ("viet", "Việt Nam"),
        ] {
            assert_eq!(found(&channels, query, &[]), [name]);
        }
    }

    #[test]
    fn digits_find_the_number_first() {
        let channels = [
            channel("Channel 7", "", ""),
            channel("Late", "700", ""),
            channel("Early", "71", ""),
            channel("Loved", "777", ""),
            channel("Seven", "007", ""),
        ];
        assert_eq!(found(&channels, "7", &["Loved"]), ["Seven", "Loved", "Early", "Late", "Channel 7"]);
        assert_eq!(found(&channels, "07", &[])[0], "Seven");
        assert_eq!(found(&channels, "7 7", &[]), ["Channel 7"], "two numbers are a name");
        assert!(found(&channels, "0", &[]).is_empty());
    }

    #[test]
    fn a_group_is_found_by_its_words() {
        assert!(is_group("UK | Sport", "sport uk") && !is_group("UK | Sport", "news"));
    }
}
