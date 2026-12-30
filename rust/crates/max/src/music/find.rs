//! From a song's name to its sound: the user's own cloud, their add-ons and what is free, all asked at the same time.

use std::collections::{BTreeSet, HashMap};
use std::time::Duration;

use anyhow::{Result, bail};
use futures_util::StreamExt;
use futures_util::future::BoxFuture;
use futures_util::stream::{FuturesOrdered, FuturesUnordered};
use reqwest::Client;

use super::addons::{self, AddOn};
use super::cloud::Held;
use super::song::{Album, Entry, Group, Song, Sound};
use super::sources::recording;
use super::{catalogue, cloud, free};
use crate::debrid::Account;

/// How long each source may take.
const PATIENCE: Duration = Duration::from_secs(12);
/// How long a song that could play already waits for a better copy of itself.
const MOMENT: Duration = Duration::from_secs(2);
/// Two recordings that differ by more are not the same.
const APART: f64 = 15.0;

/// Whom to ask, as things stand when the song is due.
#[derive(Clone)]
pub struct Finder {
    pub client: Client,
    pub accounts: Vec<Account>,
    pub addons: Vec<AddOn>,
    /// Rather the sound as it was recorded than a small file.
    pub whole: bool,
    /// What the accounts hold, once it was read.
    pub(super) held: SharedLibrary,
}

pub(super) type SharedLibrary = std::sync::Arc<tokio::sync::OnceCell<CloudLibrary>>;

/// Rows and their index have one lifetime. A refresh or account change replaces both, even if an old
/// lookup is still finishing. The index stores offsets only, without copying song metadata or links.
pub(super) struct CloudLibrary {
    rows: Vec<Held>,
    by_title: HashMap<String, Vec<(usize, usize)>>,
}

impl From<Vec<Held>> for CloudLibrary {
    fn from(rows: Vec<Held>) -> Self {
        let mut by_title: HashMap<_, Vec<_>> = HashMap::new();
        for (album, (_, songs)) in rows.iter().enumerate() {
            for (track, song) in songs.iter().enumerate() {
                if song.kind == super::song::Kind::Song {
                    by_title.entry(addons::label_key(&song.title)).or_default().push((album, track));
                }
            }
        }
        Self { rows, by_title }
    }
}

impl CloudLibrary {
    fn matches<'a>(&'a self, song: &Song) -> Vec<&'a Song> {
        self.by_title
            .get(&addons::label_key(&song.title))
            .into_iter()
            .flatten()
            .map(|&(album, track)| &self.rows[album].1[track])
            .filter(|copy| recording(song, copy))
            .collect()
    }
}

/// Whether a note in brackets says nothing about which song it is.
fn is_note(note: &str) -> bool {
    const STARTS: [&str; 15] = [
        "feat",
        "ft",
        "featuring",
        "with",
        "prod",
        "explicit",
        "clean",
        "official",
        "lyric",
        "audio",
        "hd",
        "hq",
        "bonus",
        "single version",
        "radio edit",
    ];
    let inside = note.trim_matches(['(', ')', '[', ']', '{', '}']).trim();
    STARTS.iter().any(|start| inside.starts_with(start))
        || ["remaster", "anniversary", "deluxe", "edition", "album version"].iter().any(|word| inside.contains(word))
}

fn plain(letter: char) -> char {
    const FROM: &str = "àáâãäåèéêëìíîïòóôõöøùúûüçñýÿάέήίόύώϊϋΐΰς";
    const TO: &str = "aaaaaaeeeeiiiioooooouuuucnyyαεηιουωιυιυσ";
    FROM.chars().position(|from| from == letter).and_then(|at| TO.chars().nth(at)).unwrap_or(letter)
}

/// A name in small letters without its notes: "Slow Tide (feat. Juno) [2019 Remaster]" is "slow tide".
pub fn without_notes(name: &str) -> String {
    let mut text = name.to_lowercase();
    while let Some((start, end)) = text.find(['(', '[']).and_then(|start| {
        // The first note that says nothing, wherever it stands.
        let mut from = start;
        loop {
            let end = from + text[from..].find([')', ']'])?;
            if is_note(&text[from..=end]) {
                return Some((from, end));
            }
            from = end + text[end..].find(['(', '['])?;
        }
    }) {
        text.replace_range(start..=end, " ");
    }
    for mark in [" feat. ", " feat ", " ft. ", " ft ", " featuring "] {
        text.truncate(text.find(mark).unwrap_or(text.len()));
    }
    // "Song - 2011 Remaster".
    if let Some((before, after)) = text.clone().rsplit_once(" - ")
        && after.contains("remaster")
    {
        text = before.to_owned();
    }
    text.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// The words that make up a name, to compare it with another one.
pub fn words(name: &str) -> Vec<String> {
    let text = without_notes(name);
    let text: String = text.chars().filter(|letter| !matches!(letter, '\'' | '’')).map(plain).collect();
    let all = text.split(|letter: char| !letter.is_alphanumeric());
    let kept: Vec<String> =
        all.filter(|word| !word.is_empty() && *word != "and" && *word != "the").map(str::to_owned).collect();
    if kept.is_empty() { vec![name.trim().to_lowercase()] } else { kept }
}

pub fn same_song(wanted: &Song, other: &Song) -> bool {
    if !wanted.isrc.is_empty() && !other.isrc.is_empty() {
        return wanted.isrc == other.isrc;
    }
    if wanted.seconds > 0.0 && other.seconds > 0.0 && (wanted.seconds - other.seconds).abs() > APART {
        return false;
    }
    let set = |name: &str| if name.trim().is_empty() { BTreeSet::new() } else { words(name).into_iter().collect() };
    let (artist, their_artist): (BTreeSet<String>, BTreeSet<String>) = (set(&wanted.artist), set(&other.artist));
    let (title, their_title) = (words(&wanted.title), words(&other.title));
    let same_artist = artist.is_empty()
        || (!their_artist.is_empty() && (artist.is_superset(&their_artist) || their_artist.is_superset(&artist)));
    if same_artist && title == their_title {
        return true;
    }
    // Files are often named after both, with nothing to tell which is which.
    let both = |title: Vec<String>, artist: BTreeSet<String>| title.into_iter().chain(artist).collect::<BTreeSet<_>>();
    !artist.is_empty() && both(title, artist) == both(their_title, their_artist)
}

pub fn without_subtitle(title: &str) -> &str {
    let short = title.split([':', '(']).next().unwrap_or(title).trim();
    if short.is_empty() { title } else { short }
}

/// The titles agree up to a subtitle, and the author has the same last name.
pub fn same_book(wanted: &Album, other: &Album) -> bool {
    let (title, theirs) = (words(without_subtitle(&wanted.title)), words(without_subtitle(&other.title)));
    let author = (!wanted.artist.is_empty()).then(|| words(&wanted.artist).pop()).flatten();
    let their_author = if other.artist.is_empty() { Vec::new() } else { words(&other.artist) };
    if title == theirs {
        return author.is_none_or(|name| their_author.contains(&name) || (their_author.is_empty() && title.len() > 1));
    }
    // A file named after both: "The Lamp Keeper by E Marsh".
    author.is_some_and(|name| {
        their_author.is_empty()
            && theirs.contains(&name)
            && title.iter().all(|word| theirs.contains(word))
            && theirs.len() <= title.len() + 4
    })
}

/// A song where it was found, and the address it plays from if that was asked for.
type Heard = (Song, String);

/// Who has a song of the catalogue.
#[derive(Debug, Clone, PartialEq)]
pub struct Found {
    pub song: Song,
    /// The user's own cloud has it too, so it may be kept, whoever plays it.
    pub in_cloud: bool,
}

/// The better of two answers: as it was recorded when that is wanted, then the source that comes first.
fn beats(whole: bool, one: (usize, bool), other: (usize, bool)) -> bool {
    if whole && one.1 != other.1 { one.1 } else { one.0 < other.0 }
}

impl Finder {
    async fn library(&self) -> Result<&CloudLibrary> {
        self.held
            .get_or_try_init(|| async { cloud::everything(&self.client, &self.accounts).await.map(CloudLibrary::from) })
            .await
    }

    async fn held(&self) -> &[Held] {
        self.library().await.map(|library| library.rows.as_slice()).unwrap_or_default()
    }

    /// Reads what the accounts hold before the first song needs it.
    pub async fn get_ready(&self) {
        if !self.accounts.is_empty() {
            self.held().await;
        }
    }

    /// Distinguish an unavailable cloud from a completed lookup with no matching recordings.
    pub(super) async fn cloud_copies<'a>(&'a self, song: &Song) -> Result<Vec<&'a Song>> {
        if self.accounts.is_empty() {
            return Ok(Vec::new());
        }
        Ok(self.library().await?.matches(song))
    }

    /// What the accounts hold of what somebody looks for, by title and artist.
    pub async fn held_like(&self, wanted: impl Fn(&str, &str) -> bool) -> (Vec<Song>, Vec<Album>) {
        let held = self.held().await;
        let songs = held.iter().flat_map(|(_, songs)| songs).filter(|song| wanted(&song.title, &song.artist));
        let albums = held.iter().map(|(album, _)| album).filter(|album| wanted(&album.title, &album.artist));
        (songs.cloned().collect(), albums.cloned().collect())
    }

    /// The address that a song plays from now, and whether it sounds as it was recorded.
    pub async fn link(&self, song: &Song) -> Result<(String, bool)> {
        if song.sound == Sound::Find {
            return self.look(song).await.map(|(found, link)| (link, found.lossless));
        }
        Ok((self.link_of(song).await?, song.lossless))
    }

    async fn link_of(&self, song: &Song) -> Result<String> {
        match &song.sound {
            Sound::Link(_) if song.id.starts_with("addon:") && self.provider_name(song).is_none() => {
                bail!("The add-on of this song is gone")
            }
            Sound::Link(link) => Ok(link.clone()),
            Sound::Cloud(place) => crate::cloud::link_to(&self.client, &self.accounts, place).await,
            Sound::AddOn { addon, song } => {
                let Some(addon) = self.addons.iter().find(|known| known.enabled && known.id == *addon) else {
                    bail!("The add-on of this song is gone")
                };
                addon.link(&self.client, song).await
            }
            Sound::Find => bail!("Nobody was asked for this song"),
        }
    }

    /// The same song somewhere it may be kept from: the user's own cloud, or a maker who gives it to everyone.
    pub async fn to_keep(&self, song: &Song) -> Result<Heard> {
        let mine = async { self.in_cloud(song).await.unwrap_or_default() };
        let free = async {
            let asked = self.given_away(song, true).into_iter().map(in_time);
            let answers = futures_util::future::join_all(asked).await.into_iter();
            let found: Vec<Song> =
                answers.filter_map(|answer| answer.ok().flatten()).filter(|song| song.shared).collect();
            found.iter().find(|song| self.whole && song.lossless).or(found.first()).cloned()
        };
        let (mine, free) = tokio::join!(mine, free);
        let first = match (&mine, &free) {
            (Some(mine), Some(free)) if self.whole && free.lossless && !mine.lossless => [free, mine].to_vec(),
            _ => mine.iter().chain(&free).collect(),
        };
        for found in first {
            if let Ok(link) = self.link_of(found).await {
                return Ok((found.clone(), link));
            }
        }
        bail!("Nobody was asked for this song")
    }

    async fn in_cloud(&self, song: &Song) -> Result<Option<Song>> {
        let copies = self.cloud_copies(song).await?;
        let best = copies.into_iter().min_by_key(|copy| std::cmp::Reverse(self.whole.then(|| copy.fidelity())));
        Ok(best.cloned())
    }

    async fn ask_addon(&self, addon: &AddOn, song: &Song) -> Result<Option<Song>> {
        let asked = format!("{} {}", song.artist, song.title);
        let found = addon.search(&self.client, asked.trim()).await?;
        let mut matching = found.songs.into_iter().filter(|other| recording(song, other));
        let best = if self.whole { matching.max_by_key(Song::fidelity) } else { matching.next() };
        match best {
            None => Ok(addon.by_isrc(&self.client, song).await),
            some => Ok(some),
        }
    }

    /// The makers' own copies of a song that anyone may have, asked one by one so that a slow place holds up nobody.
    /// Openverse and the Archive are only asked for a song that somebody plays: one answers a few questions a minute,
    /// and the other has to be asked for whole albums.
    pub(super) fn given_away<'a>(&'a self, song: &'a Song, played: bool) -> Vec<BoxFuture<'a, Result<Option<Song>>>> {
        let words = format!("{} {}", without_notes(&song.artist), without_notes(&song.title)).trim().to_owned();
        let same = |found: Vec<Song>| {
            found
                .into_iter()
                .filter(|other| recording(song, other))
                .min_by_key(|copy| std::cmp::Reverse(self.whole.then(|| copy.fidelity())))
        };
        let (client, asked) = (&self.client, words.clone());
        let mut all: Vec<BoxFuture<'a, _>> =
            vec![Box::pin(async move { Ok(same(free::open_audio_songs(client, &asked).await?)) })];
        if played {
            let asked = words.clone();
            all.push(Box::pin(async move { Ok(same(free::openverse_songs(client, &asked).await?)) }));
            all.push(Box::pin(async move { Ok(same(catalogue::archive_songs(client, song, self.whole).await?)) }));
        }
        all.push(Box::pin(async move { Ok(same(catalogue::audius_songs(client, &words).await?)) }));
        all
    }

    /// Asks everyone at the same time. `played` is for a song that is due, which needs an address too.
    /// `None` means that nobody has it, and an error that not everybody could be asked.
    async fn ask_all(&self, song: &Song, played: bool) -> Result<Option<Heard>> {
        let ready = async |found: Option<Song>| match found {
            Some(found) if played => {
                let link = self.link_of(&found).await?;
                Ok(Some((found, link)))
            }
            found => Ok(found.map(|found| (found, String::new()))),
        };
        let mut asked: FuturesUnordered<BoxFuture<(usize, Result<Option<Heard>>)>> = FuturesUnordered::new();
        let ready = &ready;
        asked.push(Box::pin(async move { (0, in_time(async { ready(self.in_cloud(song).await?).await }).await) }));
        for (at, addon) in self.addons.iter().filter(|addon| addon.music()).enumerate() {
            let found = async move { ready(self.ask_addon(addon, song).await?).await };
            asked.push(Box::pin(async move { (1 + at, in_time(found).await) }));
        }
        for (at, found) in self.given_away(song, played).into_iter().enumerate() {
            let found = async move { ready(found.await?).await };
            asked.push(Box::pin(async move { (self.addons.len() + 1 + at, in_time(found).await) }));
        }

        let (mut best, mut missed): (Option<(usize, Heard)>, bool) = (None, false);
        let mut until = None;
        loop {
            let next = match until {
                Some(until) => tokio::time::timeout_at(until, asked.next()).await.unwrap_or_default(),
                None => asked.next().await,
            };
            let Some((rank, answer)) = next else { break };
            match answer {
                Ok(Some(heard)) => {
                    let better = best
                        .as_ref()
                        .is_none_or(|(at, known)| beats(self.whole, (rank, heard.0.lossless), (*at, known.0.lossless)));
                    if better {
                        best = Some((rank, heard));
                    }
                    if !self.whole || best.as_ref().is_some_and(|(_, known)| known.0.lossless) {
                        break;
                    }
                    // Something plays already. A better copy gets a moment longer.
                    until.get_or_insert_with(|| tokio::time::Instant::now() + MOMENT);
                }
                Ok(None) => {}
                Err(_) => missed = true,
            }
        }
        match best {
            Some((_, heard)) => Ok(Some(heard)),
            None if missed => bail!("Not everybody answered"),
            None => Ok(None),
        }
    }

    async fn look(&self, song: &Song) -> Result<Heard> {
        match self.ask_all(song, true).await {
            Ok(Some(heard)) => Ok(heard),
            _ => bail!("None of your sources has \u{201c}{}\u{201d}", song.title),
        }
    }

    /// Whether anybody has a song of the catalogue, without getting it ready.
    pub async fn who_has(&self, song: &Song) -> Result<Option<Found>> {
        let Some((found, _)) = self.ask_all(song, false).await? else { return Ok(None) };
        // A slow cloud holds up nobody. `is_mine` tells once its list is there.
        let in_cloud = self.held.initialized() && self.is_mine(song).await;
        Ok(Some(Found { song: found, in_cloud }))
    }

    /// Whether the user's own cloud has a song. Waits for the list of what it holds.
    pub async fn is_mine(&self, song: &Song) -> bool {
        self.cloud_copies(song).await.is_ok_and(|copies| !copies.is_empty())
    }

    /// The songs, episodes or chapters of something.
    pub async fn songs(&self, album: &Album) -> Result<Vec<Song>> {
        if album.id.starts_with("cloud:") {
            let held = self.held().await.iter().find(|(known, _)| known.id == album.id);
            return Ok(held.map(|(_, songs)| songs.clone()).unwrap_or_default());
        }
        if album.id.starts_with("addon:") {
            let Some(addon) = addons::owner(&self.addons, &album.id) else { bail!("The add-on of this list is gone") };
            return addon.songs_of(&self.client, album).await;
        }
        if album.group == Group::Book && album.id.starts_with("apple:") {
            return self.chapters(album).await;
        }
        catalogue::songs(&self.client, album, self.whole).await
    }

    /// A book of the catalogue is only a name too. Everyone is asked at once, and the first in the row who has it reads.
    async fn chapters(&self, book: &Album) -> Result<Vec<Song>> {
        let mut asked: FuturesOrdered<BoxFuture<Result<Option<Vec<Song>>>>> = FuturesOrdered::new();
        asked.push_back(Box::pin(in_time(async {
            if self.accounts.is_empty() {
                return Ok(None);
            }
            Ok(self.held().await.iter().find(|(mine, _)| same_book(book, mine)).map(|(_, songs)| songs.clone()))
        })));
        for addon in self.addons.iter().filter(|addon| addon.enabled && addon.books) {
            asked.push_back(Box::pin(in_time(async move {
                let found = addon.search(&self.client, without_subtitle(&book.title)).await?;
                let Some(same) = found.albums.into_iter().find(|other| same_book(book, other)) else { return Ok(None) };
                addon.songs_of(&self.client, &same).await.map(Some)
            })));
        }
        asked.push_back(Box::pin(in_time(catalogue::free_reading(&self.client, book))));
        asked.push_back(Box::pin(in_time(async {
            let Some(same) = free::wolne_books(&self.client).await?.iter().find(|other| same_book(book, other)) else {
                return Ok(None);
            };
            free::wolne_chapters(&self.client, same).await.map(Some)
        })));
        while let Some(answer) = asked.next().await {
            if let Ok(Some(songs)) = answer
                && !songs.is_empty()
            {
                return Ok(songs);
            }
        }
        bail!("Nobody here can read this book to you. Add it to your cloud, or an add-on for audiobooks")
    }

    /// What the accounts hold, for a row.
    pub async fn shelf(&self, books: bool) -> Vec<Entry> {
        let held = self.held().await.iter().map(|(album, _)| album);
        held.filter(|album| (album.group == Group::Book) == books).cloned().map(Entry::Album).collect()
    }
}

/// Nobody is waited for longer than this.
pub async fn in_time<T>(asked: impl Future<Output = Result<T>>) -> Result<T> {
    tokio::time::timeout(PATIENCE, asked).await.map_err(|_| anyhow::anyhow!("It takes too long"))?
}

#[cfg(test)]
mod tests {
    use super::*;

    fn song(title: &str, artist: &str, seconds: f64) -> Song {
        Song { title: title.into(), artist: artist.into(), seconds, ..Song::default() }
    }

    #[test]
    fn only_the_words_of_a_name_count() {
        assert_eq!(words("Slow Tide (feat. Juno) [2019 Remaster]"), ["slow", "tide"]);
        assert_eq!(words("Café – Don’t Stop"), ["cafe", "dont", "stop"]);
        assert_eq!(words("Glasshouse (Live) (Remastered 2011)"), ["glasshouse", "live"]);
        assert_eq!(words("Copper Sky - 2011 Remaster"), ["copper", "sky"]);
        assert_eq!(words("The The"), ["the the"]);
    }

    #[test]
    fn the_same_song_in_other_words() {
        let wanted = song("Slow Tide", "The Quiet Pier", 187.0);
        assert!(same_song(&wanted, &song("Slow Tide (Official Audio)", "Quiet Pier", 190.0)));
        assert!(same_song(&wanted, &song("Quiet Pier Slow Tide", "", 0.0)));
        assert!(same_song(&wanted, &song("Slow Tide", "Quiet Pier & Juno Hart", 187.0)));
        assert!(!same_song(&wanted, &song("Slow Tide (Live)", "Quiet Pier", 187.0)));
        assert!(!same_song(&wanted, &song("Slow Tide", "Quiet Pier", 240.0)));
        assert!(!same_song(&wanted, &song("Slow Tide", "Someone", 187.0)));
    }

    /// The phone app has the same list, so that both choose the same songs.
    #[test]
    fn the_phone_agrees_on_the_same_song() {
        let wanted = song("Slow Tide (feat. Juno Hart)", "Mira Vale & Kestrel", 187.0);
        assert!(same_song(&wanted, &song("Slow Tide [2019 Remaster]", "Mira Vale", 0.0)));
        assert!(same_song(&wanted, &song("Slow Tide - Remastered 2011", "mira vale", 190.0)));
        assert!(!same_song(&wanted, &song("Slow Tide (Live)", "Mira Vale", 0.0)));
        assert!(!same_song(&wanted, &song("Slow Tide", "Mira Vale", 260.0)));
        assert!(!same_song(&wanted, &song("Slow Tide", "Somebody Else", 0.0)));
        assert!(!same_song(&wanted, &song("Slow Tide", "", 0.0)));
        assert!(same_song(&song("Hélène", "The Quiet Pier", 0.0), &song("Quiet Pier Helene", "", 0.0)));
    }

    #[test]
    fn a_lossless_copy_beats_an_earlier_source() {
        assert!(beats(true, (4, true), (0, false)));
        assert!(!beats(false, (4, true), (0, false)));
        assert!(beats(true, (0, false), (1, false)));
    }

    #[test]
    fn the_same_book_by_the_same_author() {
        let book = |title: &str, artist: &str| Album { title: title.into(), artist: artist.into(), ..Album::default() };
        let wanted = book("The Lamp Keeper: A Novel", "Elena Marsh");
        assert!(same_book(&wanted, &book("Lamp Keeper", "E. Marsh")));
        assert!(same_book(&wanted, &book("The Lamp Keeper by E Marsh", "")));
        assert!(!same_book(&wanted, &book("The Lamp Keeper", "John Doe")));
    }
}
