//! One search for everything to listen to: all sources are asked at the same time, and what several have is shown once.

use std::collections::{BTreeSet, HashMap, HashSet};
use std::time::Duration;

use futures_util::StreamExt;
use futures_util::future::BoxFuture;
use futures_util::stream::FuturesUnordered;

use super::addons::label_key;
use super::catalogue::{self, Named};
use super::find::{Finder, in_time, same_book, same_song, words};
use super::free;
use super::page::Row;
use super::song::{Album, Entry, Group, Song};
use super::sources::conflicting;

/// What is there by then is shown. The slower sources add theirs after it, at most once in each `NEXT_LOOK`.
const FIRST_LOOK: Duration = Duration::from_millis(1800);
const NEXT_LOOK: Duration = Duration::from_millis(1500);
const MOST: usize = 80;
/// Songs of the catalogue that the add-ons are asked for by name.
const MOST_ASKED: usize = 12;

/// Where something was found, in the order in which it is preferred.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
enum Source {
    Cloud,
    Device,
    AddOn(usize),
    Discover,
    OpenAudio,
    Openverse,
    Audius,
    Archive,
    Wolne,
    /// Apple knows that it exists, and nothing more.
    Names,
}

/// What came from everyone until now.
#[derive(Default)]
struct Answers {
    songs: Vec<(Source, Vec<Song>)>,
    albums: Vec<(Source, Vec<Album>)>,
    artists: Vec<Entry>,
    podcasts: Vec<Entry>,
    stations: Vec<Entry>,
    /// How many answered at all.
    answered: usize,
}

/// One answer: songs and albums, or a list that nothing else has.
enum Answer {
    Mixed(Source, Vec<Song>, Vec<Album>),
    Artists(Vec<Entry>),
    Podcasts(Vec<Entry>),
    Stations(Vec<Entry>),
}

/// What the user wants of a search.
#[derive(Debug, Clone, Copy)]
pub struct Wish {
    /// Of a song that several have, the lossless one.
    pub whole: bool,
    /// Music that isn't lossless is left out.
    pub only: bool,
}

fn holds(asked: &[String], title: &str, artist: &str) -> bool {
    let name: Vec<String> = words(title).into_iter().chain(words(artist)).collect();
    asked.iter().all(|word| name.iter().any(|known| known.starts_with(word)))
}

/// Takes over what only the other copy of a song says about it.
fn learn(song: &mut Song, other: &Song) {
    song.art = song.art.take().or_else(|| other.art.clone());
    if song.album.is_empty() {
        song.album.clone_from(&other.album);
    }
}

/// The songs of all sources, each once. The lossless one stays when that is wanted, else the one of the first source.
/// What holds every word of the search goes first.
fn merged_songs<'a>(query: &str, sources: impl IntoIterator<Item = &'a Song>, whole: bool) -> Vec<Song> {
    let mut merged: Vec<Song> = Vec::new();
    let mut by_title: HashMap<Vec<String>, Vec<usize>> = HashMap::new();
    let mut ids = HashSet::new();
    let sources: Vec<_> = sources.into_iter().filter(|song| ids.insert(song.id.as_str())).collect();
    // Detect conflicting versions before a higher-quality filename can absorb either one.
    let mut groups = HashMap::<_, Vec<_>>::new();
    for &song in &sources {
        groups.entry((label_key(&song.title), label_key(&song.artist))).or_default().push(song);
    }
    let ambiguous: HashSet<_> = groups
        .into_values()
        .filter(|group| conflicting(group.iter().copied()))
        .flatten()
        .map(|song| song.id.as_str())
        .collect();
    for song in sources {
        let same = by_title.entry(words(&song.title)).or_default();
        match same.iter().find(|at| {
            let other = &merged[**at];
            if ambiguous.contains(song.id.as_str()) && ambiguous.contains(other.id.as_str()) {
                !song.isrc.is_empty() && song.isrc == other.isrc && song.seconds == other.seconds
            } else {
                same_song(other, song)
            }
        }) {
            Some(at) if whole && song.fidelity() > merged[*at].fidelity() => {
                let small = std::mem::replace(&mut merged[*at], song.clone());
                learn(&mut merged[*at], &small);
            }
            Some(at) => learn(&mut merged[*at], song),
            None => {
                same.push(merged.len());
                merged.push(song.clone());
            }
        }
    }
    let asked = words(query);
    merged.sort_by_key(|song| !holds(&asked, &song.title, &song.artist));
    merged
}

/// The albums of all sources. One that an earlier source has is left out, unless only the later one is lossless.
fn merged_albums<'a>(sources: impl IntoIterator<Item = &'a [Album]>, whole: bool) -> Vec<Album> {
    let name = |album: &Album| (words(&album.title), words(&album.artist).into_iter().collect::<BTreeSet<_>>());
    let mut merged: Vec<Album> = Vec::new();
    for albums in sources {
        // A concert that was recorded twice is two concerts to its own source, so only earlier ones count.
        let before: HashMap<_, usize> = merged.iter().enumerate().map(|(at, album)| (name(album), at)).collect();
        for album in albums {
            match before.get(&name(album)) {
                Some(at) if whole && album.lossless && !merged[*at].lossless => merged[*at] = album.clone(),
                Some(_) => {}
                None => merged.push(album.clone()),
            }
        }
    }
    let mut ids = HashSet::new();
    merged.retain(|album| ids.insert(album.id.clone()));
    merged
}

/// The books of all sources. Two readings from one source both stay.
fn merged_books<'a>(sources: impl IntoIterator<Item = &'a [Album]>) -> Vec<Album> {
    let mut merged: Vec<Album> = Vec::new();
    for books in sources {
        let before = merged.len();
        for book in books {
            if !merged[..before].iter().any(|known| same_book(known, book) || same_book(book, known)) {
                merged.push(book.clone());
            }
        }
    }
    merged
}

impl Answers {
    fn add(&mut self, answer: Answer) {
        self.answered += 1;
        match answer {
            Answer::Mixed(source, songs, albums) => {
                self.songs.push((source, songs));
                self.albums.push((source, albums));
                self.songs.sort_by_key(|(source, _)| *source);
                self.albums.sort_by_key(|(source, _)| *source);
            }
            Answer::Artists(artists) => self.artists = artists,
            Answer::Podcasts(podcasts) => self.podcasts = podcasts,
            Answer::Stations(stations) => self.stations = stations,
        }
    }

    /// The songs that play, and then those of the catalogue that nobody was found to have.
    fn songs(&self, query: &str, wish: Wish) -> (Vec<Song>, Vec<Song>) {
        let of = |names: bool| {
            let lists = self.songs.iter().filter(move |(source, _)| (*source == Source::Names) == names);
            lists.flat_map(|(_, songs)| songs)
        };
        let mut here = merged_songs(query, of(false), wish.whole);
        let mut missing = Vec::new();
        for song in of(true) {
            match here.iter_mut().find(|other| same_song(song, other)) {
                Some(other) => learn(other, song),
                None => missing.push(song.clone()),
            }
        }
        (here, missing)
    }

    fn rows(&self, query: &str, wish: Wish) -> Vec<Row> {
        let (mut songs, named) = self.songs(query, wish);
        let of = |names: bool, group: &'static [Group]| {
            let lists = self.albums.iter().filter(move |(source, _)| (*source == Source::Names) == names);
            let lists = lists.map(|(_, albums)| {
                albums.iter().filter(|album| group.contains(&album.group)).cloned().collect::<Vec<_>>()
            });
            lists.collect::<Vec<_>>()
        };
        let mut albums = merged_albums(of(false, &[Group::Album]).iter().map(Vec::as_slice), wish.whole);
        let books = merged_books(of(false, &[Group::Book]).iter().map(Vec::as_slice));
        let unknown = |lists: Vec<Vec<Album>>, known: &[Album]| {
            let named = lists.into_iter().flatten();
            named.filter(|album| !known.iter().any(|other| same_book(album, other))).collect::<Vec<_>>()
        };
        let named_albums = unknown(of(true, &[Group::Album]), &albums);
        let named_books = unknown(of(true, &[Group::Book]), &books);
        if wish.only {
            songs.retain(|song| song.lossless);
            albums.retain(|album| album.lossless);
        }
        let songs_of = |songs: Vec<Song>| songs.into_iter().take(MOST).map(Entry::Song).collect::<Vec<_>>();
        let albums_of = |albums: Vec<Album>| albums.into_iter().take(MOST).map(Entry::Album).collect::<Vec<_>>();
        let mut podcasts = self.podcasts.clone();
        podcasts.extend(albums_of(of(false, &[Group::Podcast]).into_iter().flatten().collect()));
        let mut artists = self.artists.clone();
        artists.extend(albums_of(of(false, &[Group::Artist]).into_iter().flatten().collect()));
        const MISSING: &str = "Not in your sources yet";
        let mut rows = vec![
            Row::new("Songs", "", songs_of(songs)),
            Row::new("Albums and concerts", "", albums_of(albums)),
            Row::new("Artists", "", artists),
            Row::new("Audiobooks", "", albums_of(books)),
            Row::new("Podcasts", "", podcasts),
            Row::new("Stations", "", self.stations.clone()),
        ];
        rows.push(Row::faint(MISSING, "songs", songs_of(named)));
        rows.push(Row::faint(MISSING, "albums", albums_of(named_albums)));
        rows.push(Row::faint(MISSING, "audiobooks", albums_of(named_books)));
        rows.retain(|row| row.len() > 0);
        rows
    }
}

pub(super) fn from_addon(query: &str, found: super::addons::Found, wish: Wish) -> Vec<Row> {
    let mut answers = Answers::default();
    answers.add(Answer::Mixed(Source::AddOn(0), found.songs, found.albums));
    answers.rows(query, wish)
}

/// Asks everyone, and tells `show` what there is: after a moment, whenever more came, and when all have answered.
/// The second value is false while some are still looking. The third says that nobody could be reached.
pub async fn search(
    finder: &Finder,
    kept_here: Vec<Song>,
    query: &str,
    wish: Wish,
    show: impl Fn(Vec<Row>, bool, bool),
) {
    let client = &finder.client;
    let asked_words = &words(query);
    let mut asked: FuturesUnordered<BoxFuture<anyhow::Result<Answer>>> = FuturesUnordered::new();
    let songs = |source: Source, songs: Vec<Song>| Answer::Mixed(source, songs, Vec::new());
    let albums = |source: Source, albums: Vec<Album>| Answer::Mixed(source, Vec::new(), albums);

    let mut answers = Answers::default();
    let here = kept_here.into_iter().filter(|song| holds(asked_words, &song.title, &song.artist)).collect();
    answers.add(songs(Source::Device, here));
    answers.answered = 0;
    if !finder.accounts.is_empty() {
        asked.push(Box::pin(async {
            let (songs, albums) = finder.held_like(|title, artist| holds(asked_words, title, artist)).await;
            Ok(Answer::Mixed(Source::Cloud, songs, albums))
        }));
    }
    for (at, addon) in finder.addons.iter().filter(|addon| addon.enabled).enumerate() {
        asked.push(Box::pin(in_time(async move {
            let found = addon.search(client, query).await?;
            Ok(Answer::Mixed(Source::AddOn(at), found.songs, found.albums))
        })));
    }
    if query.chars().count() >= 3 {
        asked.push(Box::pin(in_time(async move {
            Ok(albums(Source::Discover, super::discover::albums(client, query, wish.only).await?))
        })));
        asked.push(Box::pin(in_time(async move {
            Ok(songs(Source::Discover, super::discover::songs(client, query, wish.only).await?))
        })));
    }
    asked.push(Box::pin(in_time(
        async move { Ok(songs(Source::OpenAudio, free::open_audio_songs(client, query).await?)) },
    )));
    asked.push(Box::pin(in_time(
        async move { Ok(songs(Source::Openverse, free::openverse_songs(client, query).await?)) },
    )));
    asked.push(Box::pin(in_time(
        async move { Ok(songs(Source::Audius, catalogue::audius_songs(client, query).await?)) },
    )));
    asked.push(Box::pin(in_time(async move {
        Ok(albums(Source::Archive, catalogue::archive_albums(client, query, wish.only).await?))
    })));
    asked.push(Box::pin(in_time(async move {
        Ok(albums(Source::Archive, catalogue::archive_books(client, query).await?))
    })));
    asked.push(Box::pin(in_time(async move {
        let all = free::wolne_books(client).await?.iter();
        Ok(albums(Source::Wolne, all.filter(|book| holds(asked_words, &book.title, &book.artist)).cloned().collect()))
    })));
    for what in [Named::Songs, Named::Albums, Named::Artists, Named::Podcasts, Named::Books] {
        asked.push(Box::pin(in_time(async move {
            let found = catalogue::named(client, query, what).await?;
            Ok(match what {
                Named::Songs => songs(Source::Names, free::songs_in(found)),
                Named::Albums | Named::Books => albums(Source::Names, free::albums_in(found)),
                Named::Artists => Answer::Artists(found),
                Named::Podcasts => Answer::Podcasts(found),
            })
        })));
    }
    asked.push(Box::pin(in_time(async move { Ok(Answer::Stations(catalogue::stations_named(client, query).await?)) })));

    let began = tokio::time::Instant::now() + FIRST_LOOK;
    let mut looks = tokio::time::interval_at(began, NEXT_LOOK);
    looks.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
    let mut news = false;
    loop {
        tokio::select! {
            answer = asked.next() => match answer {
                Some(Ok(answer)) => {
                    answers.add(answer);
                    news = true;
                }
                Some(Err(_)) => {}
                None => break,
            },
            _ = looks.tick(), if news => {
                news = false;
                let rows = answers.rows(query, wish);
                if !rows.is_empty() {
                    show(rows, false, false);
                }
            }
        }
    }
    // Add-ons list a few answers for a search, but may well have a song that they are asked for by name.
    if finder.addons.iter().any(|addon| addon.music()) {
        let (_, missing) = answers.songs(query, wish);
        let asked: Vec<Song> =
            missing.into_iter().filter(|song| holds(asked_words, &song.title, &song.artist)).take(MOST_ASKED).collect();
        if !asked.is_empty() {
            show(answers.rows(query, wish), false, false);
            let looked = futures_util::stream::iter(asked).map(async |song| finder.who_has(&song).await).buffered(3);
            let found: Vec<Song> = looked.filter_map(async |found| found.ok()?.map(|found| found.song)).collect().await;
            answers.add(songs(Source::AddOn(usize::MAX), found));
        }
    }
    show(answers.rows(query, wish), true, answers.answered == 0);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn song(title: &str, artist: &str, id: &str, lossless: bool, seconds: f64) -> Song {
        Song { id: id.into(), title: title.into(), artist: artist.into(), seconds, lossless, ..Song::default() }
    }

    fn album(title: &str, artist: &str, id: &str, lossless: bool) -> Album {
        Album { id: id.into(), title: title.into(), artist: artist.into(), lossless, ..Album::default() }
    }

    fn ids(songs: &[Song]) -> Vec<&str> {
        songs.iter().map(|song| song.id.as_str()).collect()
    }

    #[test]
    fn a_song_is_listed_once_and_lossless() {
        let all = [
            song("Slow Tide", "Mira Vale", "cloud", false, 187.0),
            song("Slow Tide (Remastered 2019)", "Mira Vale & Juno", "web", true, 188.0),
            song("Slow Tide", "Mira Vale", "live", false, 400.0),
            song("Other", "Mira Vale", "other", false, 0.0),
        ];
        assert_eq!(ids(&merged_songs("slow tide", &all, true)), ["web", "live", "other"]);
        assert_eq!(ids(&merged_songs("slow tide", &all, false)), ["cloud", "live", "other"]);
        // What has all the words comes before what only has some, whoever it is from.
        assert_eq!(merged_songs("tide", [&all[3], &all[2]], true)[0].id, "live");
    }

    #[test]
    fn a_cloud_filename_does_not_hide_distinct_recordings() {
        let cloud = song("Slow Tide", "Mira Vale", "cloud", true, 0.0);
        let short = Song { isrc: "XXABC0000001".into(), ..song("Slow Tide", "Mira Vale", "a", false, 180.0) };
        let long = Song { isrc: "XXABC0000002".into(), ..song("Slow Tide", "Mira Vale", "b", false, 210.0) };
        assert_eq!(ids(&merged_songs("tide", [&cloud, &short, &long], true)), ["cloud", "a", "b"]);
        assert_eq!(ids(&merged_songs("tide", [&long, &cloud, &short], true)), ["b", "cloud", "a"]);
        assert_eq!(ids(&merged_songs("tide", [&short, &cloud], true)), ["cloud"]);
    }

    #[test]
    fn an_album_is_listed_once_but_two_concerts_are_two() {
        let own = [album("Night Harbour", "Mira Vale", "own", false)];
        let web = [
            album("Night harbour", "Mira Vale", "web", true),
            album("Live at the pier", "Kestrel", "a", false),
            album("Live at the pier", "Kestrel", "b", false),
        ];
        let read =
            |whole| merged_albums([&own[..], &web[..]], whole).into_iter().map(|album| album.id).collect::<Vec<_>>();
        assert_eq!(read(true), ["web", "a", "b"]);
        assert_eq!(read(false), ["own", "a", "b"]);
    }

    #[test]
    fn what_nobody_has_stands_apart() {
        let mut answers = Answers::default();
        let names = vec![
            song("Slow Tide", "Mira Vale", "apple:1", false, 187.0),
            song("Ember", "Kestrel", "apple:2", false, 0.0),
        ];
        answers.add(Answer::Mixed(Source::Names, names, Vec::new()));
        answers.add(Answer::Mixed(
            Source::Audius,
            vec![song("Slow Tide", "Mira Vale", "audius:1", false, 187.0)],
            Vec::new(),
        ));
        let wish = Wish { whole: true, only: false };
        let (here, missing) = answers.songs("tide", wish);
        assert_eq!((ids(&here), ids(&missing)), (vec!["audius:1"], vec!["apple:2"]));
        assert_eq!(answers.rows("tide", wish).len(), 2);
        // Only the lossless ones: what is left is what nobody has.
        assert_eq!(answers.rows("tide", Wish { whole: true, only: true }).len(), 1);
    }

    /// Prints what the free services on the internet have, and the first bytes of a few songs.
    #[test]
    #[ignore = "asks the real services"]
    fn real_services_answer() {
        let finder = Finder {
            client: crate::sources::client(),
            accounts: Vec::new(),
            addons: Vec::new(),
            whole: true,
            held: std::sync::Arc::default(),
        };
        let runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
        runtime.block_on(async {
            let client = &finder.client;
            let told = async |name: &str, asked: BoxFuture<'_, anyhow::Result<usize>>| {
                let began = std::time::Instant::now();
                let answer = in_time(asked).await;
                println!("{name}: {:?} {answer:?}", began.elapsed());
            };
            let query = "moonlight sonata";
            tokio::join!(
                told("open.audio", Box::pin(async { Ok(free::open_audio_songs(client, query).await?.len()) })),
                told("openverse", Box::pin(async { Ok(free::openverse_songs(client, query).await?.len()) })),
                told("audius", Box::pin(async { Ok(catalogue::audius_songs(client, query).await?.len()) })),
                told(
                    "archive albums",
                    Box::pin(async { Ok(catalogue::archive_albums(client, query, false).await?.len()) })
                ),
                told("archive books", Box::pin(async { Ok(catalogue::archive_books(client, query).await?.len()) })),
                told("wolne", Box::pin(async { Ok(free::wolne_books(client).await?.len()) })),
                told("stations", Box::pin(async { Ok(catalogue::stations_named(client, query).await?.len()) })),
                told("names", Box::pin(async { Ok(catalogue::named(client, query, Named::Songs).await?.len()) })),
                told("artists", Box::pin(async { Ok(catalogue::named(client, query, Named::Artists).await?.len()) })),
            );
            for query in ["bach cello suite", "alice in wonderland", "brad sucks"] {
                let began = std::time::Instant::now();
                let last = std::cell::RefCell::new(Vec::new());
                let wish = Wish { whole: true, only: false };
                search(&finder, Vec::new(), query, wish, |rows, _, _| *last.borrow_mut() = rows).await;
                println!("== {query}: {:?}", began.elapsed());
                for row in last.into_inner() {
                    let entries: Vec<&Entry> = (0..row.len()).filter_map(|col| row.entry(col)).collect();
                    println!("   {} ({}), first {:?}", row.title(), row.len(), entries[0].id());
                    let song = match entries[0] {
                        Entry::Song(song) => Some(song.clone()),
                        Entry::Album(album) => finder.songs(album).await.ok().and_then(|songs| songs.first().cloned()),
                        Entry::Link(_) => None,
                    };
                    let Some(song) = song else { continue };
                    let answer = match finder.link(&song).await {
                        Ok((link, lossless)) => {
                            let asked = finder.client.get(&link).header("range", "bytes=0-99").send().await;
                            asked.map_or_else(
                                |error| error.to_string(),
                                |a| format!("{} {:?} {lossless}", a.status(), a.headers().get("content-type")),
                            )
                        }
                        Err(error) => error.to_string(),
                    };
                    println!("      {} by {}: {answer}", song.title, song.artist);
                }
            }
        });
    }
}
