//! The collections every Home has, the same as in the phone app: genres, moods, decades and more.
//!
//! Add-ons that sort their catalogs by genre fill the genres and moods. The rest needs a TMDB key.

use std::sync::Arc;

use nuvio_core::addons::AddonCatalog;

use crate::airing::Event;
use crate::sources::{CatalogRequest, Source};
use crate::sports::Kind;
use crate::tmdb;
use crate::topics::{Topic, plain};

/// Where a list of titles is read from.
#[derive(Debug, Clone, PartialEq)]
pub enum List {
    AddOn(CatalogRequest),
    Tmdb(tmdb::List),
    /// Titles about a word, such as "christmas". TMDB is asked for its number first.
    Keyword(&'static str, tmdb::List),
    /// Titles that are known already, such as the videos of a download.
    Known(Vec<crate::titles::Title>),
    /// Channels, which `airing` keeps.
    Live(Topic),
    /// The sports that are on now.
    Sports,
    /// The games of a sport that are on now.
    Games(Kind),
    /// What comes later in one sport, or in all of them.
    Later(Option<Kind>),
    /// The channels that show a game.
    Game(Arc<Event>),
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Tile {
    Poster,
    Wide,
    Square,
}

#[derive(Debug, Clone, Copy)]
enum Query {
    /// Genre names of add-ons, TMDB's numbers for films and series, and whether TMDB mixes them better.
    Genres(&'static [&'static str], &'static str, Option<&'static str>, bool),
    Popular(&'static str),
    New(&'static str),
    Soon,
    Best,
    /// A word, genres, and the year it has to be older than.
    About(Option<&'static str>, Option<&'static str>, Option<i32>),
    Years(Option<i32>, i32),
    Company(i32),
    Network(i32),
    Franchise(i32),
    /// Films by a director and films with an actor, by TMDB's number for them.
    Director(i32),
    Star(i32),
    /// Films and series about a word.
    Story(&'static str),
    /// About a word and in a genre, such as documentaries about nature.
    Told(&'static str, &'static str),
    /// Languages and countries as TMDB writes them, with a line between two.
    Spoken(&'static str),
    From(&'static str),
    /// What people rate highest, `movie` or `tv`.
    Top(&'static str),
    /// TMDB's own filters for `movie`, `tv` or both.
    Ask(&'static [(&'static str, &'static [(&'static str, &'static str)])]),
    Live(Topic),
    Sport(Kind),
}

/// What TMDB says about a title, to find the collections it is in.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Marks {
    pub series: bool,
    pub franchise: Option<i64>,
    pub companies: Vec<i64>,
    pub networks: Vec<i64>,
    pub directors: Vec<i64>,
    pub cast: Vec<i64>,
    pub genres: Vec<i64>,
    pub words: Vec<String>,
    /// The names add-ons have for its genres, when TMDB said nothing.
    pub names: Vec<String>,
    pub language: String,
    pub countries: Vec<String>,
    pub year: i32,
}

pub struct Folder {
    pub id: &'static str,
    pub title: &'static str,
    query: Query,
}

pub struct Collection {
    pub id: &'static str,
    /// The name as the shelf shows it: a strong word and a light one.
    pub name: (&'static str, &'static str),
    pub tile: Tile,
    pub folders: &'static [Folder],
    /// The days, as month * 100 + day, on which it is there.
    season: Option<(u32, u32)>,
}

const fn folder(id: &'static str, title: &'static str, query: Query) -> Folder {
    Folder { id, title, query }
}

const fn genre(
    id: &'static str,
    title: &'static str,
    names: &'static [&'static str],
    film: &'static str,
    series: Option<&'static str>,
) -> Folder {
    folder(id, title, Query::Genres(names, film, series, false))
}

const fn mood(
    id: &'static str,
    title: &'static str,
    names: &'static [&'static str],
    film: &'static str,
    series: Option<&'static str>,
) -> Folder {
    folder(id, title, Query::Genres(names, film, series, true))
}

const fn collection(
    id: &'static str,
    name: (&'static str, &'static str),
    tile: Tile,
    folders: &'static [Folder],
) -> Collection {
    Collection { id, name, tile, folders, season: None }
}

const fn seasonal(
    id: &'static str,
    name: (&'static str, &'static str),
    days: (u32, u32),
    folders: &'static [Folder],
) -> Collection {
    Collection { id, name, tile: Tile::Wide, folders, season: Some(days) }
}

pub static ALL: &[Collection] = &[
    collection(
        "trending",
        ("Trending", "now"),
        Tile::Wide,
        &[
            folder("trending-movies", "Trending films", Query::Popular("movie")),
            folder("trending-series", "Trending series", Query::Popular("series")),
            folder("trending-new-movies", "New films", Query::New("movie")),
            folder("trending-new-series", "New series", Query::New("series")),
            folder("trending-soon", "Coming soon", Query::Soon),
            folder("trending-best", "Best of the year", Query::Best),
        ],
    ),
    seasonal(
        "season-christmas",
        ("Christmas", "time"),
        (1201, 1231),
        &[
            folder("season-christmas-movies", "Christmas films", Query::About(Some("christmas"), None, None)),
            folder(
                "season-christmas-family",
                "Christmas with the family",
                Query::About(Some("christmas"), Some("10751"), None),
            ),
            folder(
                "season-christmas-romance",
                "Snowed in together",
                Query::About(Some("christmas"), Some("10749"), None),
            ),
            folder(
                "season-christmas-classics",
                "Christmas classics",
                Query::About(Some("christmas"), None, Some(1990)),
            ),
            mood(
                "season-christmas-together",
                "For everyone on the sofa",
                &["Family", "Animation"],
                "10751,16",
                Some("10751"),
            ),
            mood("season-christmas-fire", "By the fire", &["Romance", "Comedy"], "10749,35", None),
            mood("season-christmas-magic", "A little magic", &["Fantasy", "Adventure"], "14,10751", None),
        ],
    ),
    seasonal(
        "season-valentine",
        ("Valentine's", "day"),
        (201, 214),
        &[
            mood("season-valentine-romance", "Love stories", &["Romance"], "10749", None),
            mood("season-valentine-comedy", "Romantic comedies", &["Romance", "Comedy"], "10749,35", None),
            mood("season-valentine-drama", "Big feelings", &["Romance", "Drama"], "10749,18", None),
            folder("season-valentine-classics", "Old romances", Query::About(None, Some("10749"), Some(1990))),
        ],
    ),
    seasonal(
        "season-awards",
        ("Awards", "season"),
        (101, 315),
        &[
            folder("season-awards-best", "Best of the year", Query::Best),
            mood("season-awards-drama", "Great dramas", &["Drama"], "18", Some("18")),
            mood("season-awards-true", "True stories", &["Biography", "History"], "36,18", None),
            mood("season-awards-documentary", "Documentaries", &["Documentary"], "99", Some("99")),
        ],
    ),
    seasonal(
        "season-blockbusters",
        ("Summer", "blockbusters"),
        (601, 831),
        &[
            mood("season-blockbusters-action", "Explosions", &["Action", "Adventure"], "28,12", Some("10759")),
            mood("season-blockbusters-space", "To the stars", &["Sci-Fi"], "878,12", Some("10765")),
            mood(
                "season-blockbusters-family",
                "For the whole family",
                &["Family", "Animation"],
                "10751,12",
                Some("10751"),
            ),
            mood("season-blockbusters-laughs", "Summer laughs", &["Comedy", "Action"], "35,28", None),
        ],
    ),
    seasonal(
        "season-halloween",
        ("Halloween", "nights"),
        (1001, 1031),
        &[
            folder("season-halloween-movies", "Halloween films", Query::About(Some("halloween"), None, None)),
            mood("season-halloween-horror", "Pure horror", &["Horror"], "27", None),
            folder(
                "season-halloween-family",
                "Spooky, not scary",
                Query::About(Some("halloween"), Some("10751"), None),
            ),
            mood("season-halloween-mystery", "Dark mysteries", &["Mystery", "Thriller"], "9648,27", Some("9648")),
            folder("season-halloween-classics", "Old monsters", Query::About(None, Some("27"), Some(1990))),
        ],
    ),
    collection(
        "streaming",
        ("Streaming services", ""),
        Tile::Wide,
        &[
            folder("network-213", "Netflix", Query::Network(213)),
            folder("network-1024", "Prime Video", Query::Network(1024)),
            folder("network-2739", "Disney+", Query::Network(2739)),
            folder("network-49", "HBO", Query::Network(49)),
            folder("network-2552", "Apple TV+", Query::Network(2552)),
            folder("network-453", "Hulu", Query::Network(453)),
            folder("network-4330", "Paramount+", Query::Network(4330)),
            folder("network-174", "AMC", Query::Network(174)),
            folder("network-3353", "Peacock", Query::Network(3353)),
            folder("network-88", "FX", Query::Network(88)),
            folder("network-4", "BBC One", Query::Network(4)),
            folder("network-67", "Showtime", Query::Network(67)),
            folder("network-56", "Cartoon Network", Query::Network(56)),
        ],
    ),
    collection(
        "genres",
        ("Genres", ""),
        Tile::Poster,
        &[
            genre("genre-action", "Action", &["Action"], "28", Some("10759")),
            genre("genre-comedy", "Comedy", &["Comedy"], "35", Some("35")),
            genre("genre-scifi", "Sci-Fi", &["Sci-Fi"], "878", Some("10765")),
            genre("genre-thriller", "Thriller", &["Thriller"], "53", None),
            genre("genre-drama", "Drama", &["Drama"], "18", Some("18")),
            genre("genre-animation", "Animation", &["Animation"], "16", Some("16")),
            genre("genre-horror", "Horror", &["Horror"], "27", None),
            genre("genre-romance", "Romance", &["Romance"], "10749", None),
            genre("genre-adventure", "Adventure", &["Adventure"], "12", Some("10759")),
            genre("genre-crime", "Crime", &["Crime"], "80", Some("80")),
            genre("genre-fantasy", "Fantasy", &["Fantasy"], "14", Some("10765")),
            genre("genre-mystery", "Mystery", &["Mystery"], "9648", Some("9648")),
            genre("genre-family", "Family", &["Family"], "10751", Some("10751")),
            genre("genre-documentary", "Documentary", &["Documentary"], "99", Some("99")),
            genre("genre-war", "War", &["War"], "10752", Some("10768")),
            genre("genre-western", "Western", &["Western"], "37", Some("37")),
        ],
    ),
    collection(
        "moods",
        ("In the mood", "for"),
        Tile::Wide,
        &[
            mood("mood-feel-good", "Feeling good", &["Comedy", "Family"], "35,10751", Some("35,10751")),
            mood("mood-edge", "Edge of your seat", &["Thriller", "Action"], "53,28", Some("80,9648")),
            mood("mood-mind", "Mind-bending", &["Sci-Fi", "Mystery"], "878,9648", Some("10765,9648")),
            mood("mood-date", "Date night", &["Romance", "Comedy"], "10749,35", None),
            mood("mood-scare", "A good scare", &["Horror", "Thriller"], "27,53", None),
            mood("mood-epic", "Epic journeys", &["Adventure", "Fantasy"], "12,14", Some("10759,10765")),
            mood("mood-cry", "A good cry", &["Drama", "Romance"], "18,10749", None),
            mood("mood-true", "True stories", &["Biography", "Documentary", "History"], "36,18", Some("99")),
        ],
    ),
    collection(
        "best",
        ("The best", "ever made"),
        Tile::Wide,
        &[
            folder("best-films", "The greatest films", Query::Top("movie")),
            folder("best-series", "The greatest series", Query::Top("tv")),
            folder(
                "best-hidden",
                "Hidden gems",
                Query::Ask(&[(
                    "movie",
                    &[("vote_average.gte", "7.3"), ("vote_count.gte", "200"), ("vote_count.lte", "1500")],
                )]),
            ),
            folder(
                "best-classics",
                "Old masterpieces",
                Query::Ask(&[(
                    "movie",
                    &[
                        ("vote_average.gte", "7.6"),
                        ("vote_count.gte", "500"),
                        ("primary_release_date.lte", "1975-12-31"),
                    ],
                )]),
            ),
            folder(
                "best-animation",
                "Animated wonders",
                Query::Ask(&[(
                    "movie",
                    &[("with_genres", "16"), ("vote_average.gte", "7.5"), ("vote_count.gte", "1000")],
                )]),
            ),
            folder(
                "best-documentary",
                "Documentaries to remember",
                Query::Ask(&[
                    ("movie", &[("with_genres", "99"), ("vote_average.gte", "7.4"), ("vote_count.gte", "150")]),
                    ("tv", &[("with_genres", "99"), ("vote_average.gte", "7.5"), ("vote_count.gte", "50")]),
                ]),
            ),
        ],
    ),
    collection(
        "stories",
        ("Stories", "about"),
        Tile::Wide,
        &[
            folder("story-heist", "The perfect heist", Query::Story("heist")),
            folder("story-time-travel", "Time travel", Query::Story("time travel")),
            folder("story-superhero", "Superheroes", Query::Story("superhero")),
            folder("story-spy", "Spies and secrets", Query::Story("spy")),
            folder("story-killer", "On the trail of a killer", Query::Story("serial killer")),
            folder("story-ai", "Thinking machines", Query::Story("artificial intelligence")),
            folder("story-dystopia", "Dark futures", Query::Story("dystopia")),
            folder("story-invasion", "Visitors from space", Query::Story("alien invasion")),
            folder("story-zombie", "The dead walk", Query::Story("zombie")),
            folder("story-vampire", "Vampires", Query::Story("vampire")),
            folder("story-survival", "Against all odds", Query::Story("survival")),
            folder("story-martial", "Martial arts", Query::Story("martial arts")),
            folder("story-whodunit", "Whodunits", Query::Story("whodunit")),
            folder("story-musical", "Musicals", Query::Story("musical")),
            folder("story-game", "From games to the screen", Query::Story("based on video game")),
            folder("story-road", "On the road", Query::Story("road trip")),
            folder("story-gangster", "Gangsters", Query::Story("gangster")),
            folder("story-prison", "Behind bars", Query::Story("prison")),
            folder("story-court", "In court", Query::Story("courtroom")),
            folder("story-haunted", "Haunted houses", Query::Story("haunted house")),
            folder("story-pirate", "Pirates", Query::Story("pirate")),
            folder("story-samurai", "Samurai", Query::Story("samurai")),
            folder("story-war", "The Second World War", Query::Story("world war ii")),
            folder("story-growing", "Growing up", Query::Story("coming of age")),
        ],
    ),
    collection(
        "franchises",
        ("Franchises", ""),
        Tile::Poster,
        &[
            folder("franchise-10", "Star Wars", Query::Franchise(10)),
            folder("franchise-119", "The Lord of the Rings", Query::Franchise(119)),
            folder("franchise-1241", "Harry Potter", Query::Franchise(1241)),
            folder("franchise-726871", "Dune", Query::Franchise(726_871)),
            folder("franchise-86311", "The Avengers", Query::Franchise(86311)),
            folder("franchise-263", "The Dark Knight", Query::Franchise(263)),
            folder("franchise-2344", "The Matrix", Query::Franchise(2344)),
            folder("franchise-328", "Jurassic Park", Query::Franchise(328)),
            folder("franchise-645", "James Bond", Query::Franchise(645)),
            folder("franchise-404609", "John Wick", Query::Franchise(404_609)),
            folder("franchise-87359", "Mission: Impossible", Query::Franchise(87359)),
            folder("franchise-9485", "Fast & Furious", Query::Franchise(9485)),
            folder("franchise-84", "Indiana Jones", Query::Franchise(84)),
            folder("franchise-264", "Back to the Future", Query::Franchise(264)),
            folder("franchise-8091", "Alien", Query::Franchise(8091)),
            folder("franchise-10194", "Toy Story", Query::Franchise(10194)),
            folder("franchise-748", "X-Men", Query::Franchise(748)),
            folder("franchise-556", "Spider-Man", Query::Franchise(556)),
            folder("franchise-295", "Pirates of the Caribbean", Query::Franchise(295)),
            folder("franchise-131635", "The Hunger Games", Query::Franchise(131_635)),
            folder("franchise-173710", "Planet of the Apes", Query::Franchise(173_710)),
            folder("franchise-535313", "MonsterVerse", Query::Franchise(535_313)),
            folder("franchise-528", "The Terminator", Query::Franchise(528)),
            folder("franchise-230", "The Godfather", Query::Franchise(230)),
            folder("franchise-1575", "Rocky", Query::Franchise(1575)),
            folder("franchise-31562", "Bourne", Query::Franchise(31562)),
            folder("franchise-2150", "Shrek", Query::Franchise(2150)),
            folder("franchise-86066", "Despicable Me", Query::Franchise(86066)),
            folder("franchise-89137", "How to Train Your Dragon", Query::Franchise(89137)),
            folder("franchise-386382", "Frozen", Query::Franchise(386_382)),
            folder("franchise-8354", "Ice Age", Query::Franchise(8354)),
            folder("franchise-77816", "Kung Fu Panda", Query::Franchise(77816)),
            folder("franchise-87118", "Cars", Query::Franchise(87118)),
            folder("franchise-121938", "The Hobbit", Query::Franchise(121_938)),
            folder("franchise-8650", "Transformers", Query::Franchise(8650)),
            folder("franchise-399", "Predator", Query::Franchise(399)),
            folder("franchise-313086", "The Conjuring", Query::Franchise(313_086)),
            folder("franchise-2602", "Scream", Query::Franchise(2602)),
            folder("franchise-33514", "Twilight", Query::Franchise(33514)),
            folder("franchise-284433", "Guardians of the Galaxy", Query::Franchise(284_433)),
            folder("franchise-87096", "Avatar", Query::Franchise(87096)),
            folder("franchise-131292", "Iron Man", Query::Franchise(131_292)),
            folder("franchise-131295", "Captain America", Query::Franchise(131_295)),
            folder("franchise-131296", "Thor", Query::Franchise(131_296)),
            folder("franchise-529892", "Black Panther", Query::Franchise(529_892)),
            folder("franchise-573436", "Spider-Verse", Query::Franchise(573_436)),
            folder("franchise-137697", "Finding Nemo", Query::Franchise(137_697)),
            folder("franchise-720879", "Sonic the Hedgehog", Query::Franchise(720_879)),
            folder("franchise-304", "Ocean's", Query::Franchise(304)),
            folder("franchise-14890", "Bad Boys", Query::Franchise(14890)),
            folder("franchise-8581", "A Nightmare on Elm Street", Query::Franchise(8581)),
            folder("franchise-9735", "Friday the 13th", Query::Franchise(9735)),
            folder("franchise-656", "Saw", Query::Franchise(656)),
        ],
    ),
    collection(
        "family",
        ("Family time", ""),
        Tile::Wide,
        &[
            folder(
                "family-animated",
                "Animated films",
                Query::Ask(&[("movie", &[("with_genres", "16,10751"), ("vote_count.gte", "500")])]),
            ),
            folder("family-tales", "Fairy tales", Query::Story("fairy tale")),
            folder("family-magic", "Witches and wizards", Query::Story("magic")),
            folder("family-dragons", "Dragons", Query::Story("dragon")),
            folder("family-dinosaurs", "Dinosaurs", Query::Story("dinosaur")),
            folder("family-dogs", "Dogs and their people", Query::Story("dog")),
            folder(
                "family-cartoons",
                "Cartoon series",
                Query::Ask(&[("tv", &[("with_genres", "16,10762"), ("vote_count.gte", "100")])]),
            ),
        ],
    ),
    collection(
        "sport",
        ("Sport on screen", ""),
        Tile::Wide,
        &[
            folder("sport-football", "Football", Query::Story("football (soccer)")),
            folder("sport-racing", "Fast cars", Query::Story("car race")),
            folder("sport-boxing", "In the ring", Query::Story("boxing")),
            folder("sport-basketball", "Basketball", Query::Story("basketball")),
            folder("sport-baseball", "Baseball", Query::Story("baseball")),
            folder("sport-american", "American football", Query::Story("american football")),
            folder("sport-hockey", "On the ice", Query::Story("ice hockey")),
        ],
    ),
    collection(
        "page",
        ("From page to screen", ""),
        Tile::Wide,
        &[
            folder("page-novel", "Read the book first", Query::Story("based on novel or book")),
            folder("page-true", "It really happened", Query::Story("based on true story")),
            folder("page-comic", "Out of the comics", Query::Story("based on comic")),
            folder("page-children", "Children's books", Query::Story("based on children's book")),
        ],
    ),
    collection(
        "decades",
        ("Through", "the decades"),
        Tile::Square,
        &[
            folder("decade-2020", "2020s", Query::Years(Some(2020), 2029)),
            folder("decade-2010", "2010s", Query::Years(Some(2010), 2019)),
            folder("decade-2000", "2000s", Query::Years(Some(2000), 2009)),
            folder("decade-1990", "1990s", Query::Years(Some(1990), 1999)),
            folder("decade-1980", "1980s", Query::Years(Some(1980), 1989)),
            folder("decade-1970", "1970s", Query::Years(Some(1970), 1979)),
            folder("decade-classics", "Classics", Query::Years(None, 1969)),
        ],
    ),
    collection(
        "world",
        ("Around", "the world"),
        Tile::Wide,
        &[
            folder("world-ko", "Korea", Query::Spoken("ko")),
            folder("world-ja", "Japan", Query::Spoken("ja")),
            folder("world-gb", "Britain", Query::From("GB")),
            folder("world-hi", "India", Query::From("IN")),
            folder("world-fr", "France", Query::Spoken("fr")),
            folder("world-es", "Spain", Query::From("ES")),
            folder("world-it", "Italy", Query::Spoken("it")),
            folder("world-de", "Germany", Query::Spoken("de")),
            folder("world-nordic", "The Nordics", Query::Spoken("sv|da|no|is|fi")),
            folder("world-el", "Greece", Query::Spoken("el")),
            folder("world-tr", "Turkey", Query::Spoken("tr")),
            folder("world-zh", "China and Hong Kong", Query::Spoken("zh|cn")),
            folder("world-br", "Brazil", Query::From("BR")),
            folder("world-mx", "Mexico", Query::From("MX")),
            folder("world-pl", "Poland", Query::From("PL")),
            folder("world-ie", "Ireland", Query::From("IE")),
            folder("world-au", "Australia", Query::From("AU")),
            folder("world-th", "Thailand", Query::From("TH")),
            folder("world-ar", "Argentina", Query::From("AR")),
            folder("world-ca", "Canada", Query::From("CA")),
        ],
    ),
    collection(
        "anime",
        ("Anime", ""),
        Tile::Wide,
        &[
            folder(
                "anime-series",
                "Anime series",
                Query::Ask(&[(
                    "tv",
                    &[("with_genres", "16"), ("with_original_language", "ja"), ("vote_count.gte", "100")],
                )]),
            ),
            folder(
                "anime-films",
                "Anime films",
                Query::Ask(&[(
                    "movie",
                    &[("with_genres", "16"), ("with_original_language", "ja"), ("vote_count.gte", "100")],
                )]),
            ),
            folder(
                "anime-action",
                "Fights and powers",
                Query::Ask(&[(
                    "tv",
                    &[("with_genres", "16,10759"), ("with_original_language", "ja"), ("vote_count.gte", "50")],
                )]),
            ),
            folder(
                "anime-fantasy",
                "Other worlds",
                Query::Ask(&[
                    ("movie", &[("with_genres", "16,14"), ("with_original_language", "ja"), ("vote_count.gte", "50")]),
                    ("tv", &[("with_genres", "16,10765"), ("with_original_language", "ja"), ("vote_count.gte", "50")]),
                ]),
            ),
            folder(
                "anime-scifi",
                "Cyber futures",
                Query::Ask(&[(
                    "movie",
                    &[("with_genres", "16,878"), ("with_original_language", "ja"), ("vote_count.gte", "30")],
                )]),
            ),
            folder(
                "anime-romance",
                "Falling in love",
                Query::Ask(&[(
                    "movie",
                    &[("with_genres", "16,10749"), ("with_original_language", "ja"), ("vote_count.gte", "30")],
                )]),
            ),
            folder(
                "anime-comedy",
                "Anime for a laugh",
                Query::Ask(&[(
                    "tv",
                    &[("with_genres", "16,35"), ("with_original_language", "ja"), ("vote_count.gte", "30")],
                )]),
            ),
        ],
    ),
    collection(
        "studios",
        ("Studios", ""),
        Tile::Wide,
        &[
            folder("studio-420", "Marvel Studios", Query::Company(420)),
            folder("studio-3", "Pixar", Query::Company(3)),
            folder("studio-41077", "A24", Query::Company(41077)),
            folder("studio-10342", "Studio Ghibli", Query::Company(10342)),
            folder("studio-174", "Warner Bros.", Query::Company(174)),
            folder("studio-2", "Walt Disney Pictures", Query::Company(2)),
            folder("studio-33", "Universal", Query::Company(33)),
            folder("studio-1", "Lucasfilm", Query::Company(1)),
            folder("studio-521", "DreamWorks", Query::Company(521)),
            folder("studio-4", "Paramount", Query::Company(4)),
            folder("studio-5", "Columbia Pictures", Query::Company(5)),
            folder("studio-25", "20th Century", Query::Company(25)),
            folder("studio-923", "Legendary", Query::Company(923)),
            folder("studio-3172", "Blumhouse", Query::Company(3172)),
            folder("studio-12", "New Line Cinema", Query::Company(12)),
            folder("studio-14", "Miramax", Query::Company(14)),
            folder("studio-6125", "Disney Animation", Query::Company(6125)),
            folder("studio-6704", "Illumination", Query::Company(6704)),
            folder("studio-34", "Sony Pictures", Query::Company(34)),
            folder("studio-9993", "DC", Query::Company(9993)),
            folder("studio-21", "MGM", Query::Company(21)),
            folder("studio-297", "Aardman", Query::Company(297)),
            folder("studio-43", "Searchlight Pictures", Query::Company(43)),
            folder("studio-10146", "Focus Features", Query::Company(10146)),
            folder("studio-90733", "Neon", Query::Company(90733)),
            folder("studio-694", "StudioCanal", Query::Company(694)),
            folder("studio-10163", "Working Title", Query::Company(10163)),
        ],
    ),
    collection(
        "stars",
        ("Big", "stars"),
        Tile::Poster,
        &[
            folder("star-31", "Tom Hanks", Query::Star(31)),
            folder("star-6193", "Leonardo DiCaprio", Query::Star(6193)),
            folder("star-1245", "Scarlett Johansson", Query::Star(1245)),
            folder("star-500", "Tom Cruise", Query::Star(500)),
            folder("star-5064", "Meryl Streep", Query::Star(5064)),
            folder("star-5292", "Denzel Washington", Query::Star(5292)),
            folder("star-287", "Brad Pitt", Query::Star(287)),
            folder("star-54693", "Emma Stone", Query::Star(54693)),
            folder("star-192", "Morgan Freeman", Query::Star(192)),
            folder("star-6384", "Keanu Reeves", Query::Star(6384)),
            folder("star-524", "Natalie Portman", Query::Star(524)),
            folder("star-1158", "Al Pacino", Query::Star(1158)),
            folder("star-380", "Robert De Niro", Query::Star(380)),
            folder("star-112", "Cate Blanchett", Query::Star(112)),
            folder("star-30614", "Ryan Gosling", Query::Star(30614)),
            folder("star-234352", "Margot Robbie", Query::Star(234_352)),
            folder("star-505710", "Zendaya", Query::Star(505_710)),
            folder("star-1373737", "Florence Pugh", Query::Star(1_373_737)),
            folder("star-85", "Johnny Depp", Query::Star(85)),
            folder("star-2888", "Will Smith", Query::Star(2888)),
            folder("star-3894", "Christian Bale", Query::Star(3894)),
            folder("star-1892", "Matt Damon", Query::Star(1892)),
            folder("star-2231", "Samuel L. Jackson", Query::Star(2231)),
            folder("star-3", "Harrison Ford", Query::Star(3)),
            folder("star-1204", "Julia Roberts", Query::Star(1204)),
            folder("star-72129", "Jennifer Lawrence", Query::Star(72129)),
            folder("star-1190668", "Timothée Chalamet", Query::Star(1_190_668)),
            folder("star-1813", "Anne Hathaway", Query::Star(1813)),
            folder("star-18277", "Sandra Bullock", Query::Star(18277)),
            folder("star-19492", "Viola Davis", Query::Star(19492)),
            folder("star-224513", "Ana de Armas", Query::Star(224_513)),
            folder("star-18897", "Jackie Chan", Query::Star(18897)),
            folder("star-2157", "Robin Williams", Query::Star(2157)),
            folder("star-1932", "Audrey Hepburn", Query::Star(1932)),
            folder("star-955", "Penélope Cruz", Query::Star(955)),
        ],
    ),
    collection(
        "directors",
        ("Great", "directors"),
        Tile::Square,
        &[
            folder("director-525", "Christopher Nolan", Query::Director(525)),
            folder("director-488", "Steven Spielberg", Query::Director(488)),
            folder("director-138", "Quentin Tarantino", Query::Director(138)),
            folder("director-1032", "Martin Scorsese", Query::Director(1032)),
            folder("director-137427", "Denis Villeneuve", Query::Director(137_427)),
            folder("director-7467", "David Fincher", Query::Director(7467)),
            folder("director-608", "Hayao Miyazaki", Query::Director(608)),
            folder("director-2636", "Alfred Hitchcock", Query::Director(2636)),
            folder("director-240", "Stanley Kubrick", Query::Director(240)),
            folder("director-578", "Ridley Scott", Query::Director(578)),
            folder("director-2710", "James Cameron", Query::Director(2710)),
            folder("director-5655", "Wes Anderson", Query::Director(5655)),
            folder("director-45400", "Greta Gerwig", Query::Director(45400)),
            folder("director-21684", "Bong Joon Ho", Query::Director(21684)),
            folder("director-510", "Tim Burton", Query::Director(510)),
            folder("director-1223", "Joel Coen", Query::Director(1223)),
            folder("director-1776", "Francis Ford Coppola", Query::Director(1776)),
            folder("director-108", "Peter Jackson", Query::Director(108)),
            folder("director-10828", "Guillermo del Toro", Query::Director(10828)),
            folder("director-1", "George Lucas", Query::Director(1)),
            folder("director-1769", "Sofia Coppola", Query::Director(1769)),
            folder("director-14392", "Kathryn Bigelow", Query::Director(14392)),
            folder("director-956", "Guy Ritchie", Query::Director(956)),
            folder("director-5026", "Akira Kurosawa", Query::Director(5026)),
            folder("director-309", "Pedro Almodóvar", Query::Director(309)),
            folder("director-291263", "Jordan Peele", Query::Director(291_263)),
            folder("director-11090", "Edgar Wright", Query::Director(11090)),
            folder("director-10099", "Park Chan-wook", Query::Director(10099)),
            folder("director-11218", "Alfonso Cuarón", Query::Director(11218)),
            folder("director-4385", "Sergio Leone", Query::Director(4385)),
            folder("director-122423", "Yorgos Lanthimos", Query::Director(122_423)),
            folder("director-2034", "Danny Boyle", Query::Director(2034)),
        ],
    ),
    collection(
        "real",
        ("Real life", ""),
        Tile::Wide,
        &[
            folder("real-nature", "Wild nature", Query::Told("nature", "99")),
            folder("real-crime", "True crime", Query::Told("true crime", "99")),
            folder(
                "real-music",
                "Music legends",
                Query::Ask(&[("movie", &[("with_genres", "99,10402"), ("vote_count.gte", "30")])]),
            ),
            folder(
                "real-history",
                "Moments in history",
                Query::Ask(&[("movie", &[("with_genres", "99,36"), ("vote_count.gte", "30")])]),
            ),
            folder("real-sport", "Champions", Query::Told("sports", "99")),
            folder("real-food", "Good food", Query::Told("cooking", "99")),
            folder("real-space", "The universe", Query::Told("space", "99")),
        ],
    ),
    collection(
        "time",
        ("How long", "do you have"),
        Tile::Wide,
        &[
            folder(
                "time-short",
                "Under 90 minutes",
                Query::Ask(&[(
                    "movie",
                    &[("with_runtime.gte", "60"), ("with_runtime.lte", "90"), ("vote_count.gte", "500")],
                )]),
            ),
            folder(
                "time-quick",
                "Half an hour",
                Query::Ask(&[(
                    "tv",
                    &[("with_runtime.gte", "15"), ("with_runtime.lte", "32"), ("vote_count.gte", "200")],
                )]),
            ),
            folder(
                "time-mini",
                "A series in a weekend",
                Query::Ask(&[("tv", &[("with_type", "2"), ("vote_count.gte", "100")])]),
            ),
            folder(
                "time-long",
                "The whole evening",
                Query::Ask(&[("movie", &[("with_runtime.gte", "150"), ("vote_count.gte", "500")])]),
            ),
        ],
    ),
    // The channels are put in their order by `airing`.
    collection(
        crate::airing::TILES,
        ("Live TV", ""),
        Tile::Wide,
        &[
            folder("live-mine", "Your channels", Query::Live(Topic::Mine)),
            folder("live-sport", "Sports", Query::Live(Topic::Sport)),
            folder("live-news", "News", Query::Live(Topic::News)),
            folder("live-films", "Films", Query::Live(Topic::Films)),
            folder("live-shows", "Series and shows", Query::Live(Topic::Shows)),
            folder("live-kids", "Kids", Query::Live(Topic::Kids)),
            folder("live-documentary", "Documentaries", Query::Live(Topic::Documentary)),
            folder("live-music", "Music", Query::Live(Topic::Music)),
            folder("live-country", "From your country", Query::Live(Topic::Country)),
        ],
    ),
];

/// The sports, inside the folder for sport of live TV. In the order of [`Kind`].
pub const SPORTS: &[Folder] = &[
    folder("on-american", "American football", Query::Sport(Kind::American)),
    folder("on-football", "Soccer", Query::Sport(Kind::Football)),
    folder("on-basketball", "Basketball", Query::Sport(Kind::Basketball)),
    folder("on-tennis", "Tennis", Query::Sport(Kind::Tennis)),
    folder("on-motor", "Motorsport", Query::Sport(Kind::Motor)),
    folder("on-baseball", "Baseball", Query::Sport(Kind::Baseball)),
    folder("on-hockey", "Ice hockey", Query::Sport(Kind::Hockey)),
    folder("on-cricket", "Cricket", Query::Sport(Kind::Cricket)),
    folder("on-rugby", "Rugby", Query::Sport(Kind::Rugby)),
    folder("on-golf", "Golf", Query::Sport(Kind::Golf)),
    folder("on-fighting", "Boxing and MMA", Query::Sport(Kind::Fighting)),
    folder("on-cycling", "Cycling", Query::Sport(Kind::Cycling)),
    folder("on-athletics", "Athletics", Query::Sport(Kind::Athletics)),
    folder("on-handball", "Handball", Query::Sport(Kind::Handball)),
    folder("on-volleyball", "Volleyball", Query::Sport(Kind::Volleyball)),
    folder("on-winter", "Winter sports", Query::Sport(Kind::Winter)),
    folder("on-horses", "Horse racing", Query::Sport(Kind::Horses)),
    folder("on-darts", "Darts and snooker", Query::Sport(Kind::Darts)),
    folder("on-other", "More sports", Query::Sport(Kind::Other)),
];

pub fn sport(kind: Kind) -> &'static Folder {
    &SPORTS[kind as usize]
}

/// The folder of a topic of live TV.
pub fn live(topic: Topic) -> Option<&'static Folder> {
    ALL.last()?.folders.iter().find(|folder| folder.topic() == Some(topic))
}

pub fn live_id(topic: Topic) -> Option<&'static str> {
    live(topic).map(|folder| folder.id)
}

/// The collections a title is in, the closest first: its franchise before its country, and its genres last.
pub fn with(marks: &Marks) -> Vec<&'static Folder> {
    let folders = ALL.iter().filter(|collection| collection.season.is_none()).flat_map(|collection| collection.folders);
    let mut found: Vec<_> = folders.filter_map(|folder| Some((folder.closeness(marks)?, folder))).collect();
    found.sort_by_key(|(closeness, _)| *closeness);
    found.into_iter().map(|(_, folder)| folder).take(14).collect()
}

/// Folders whose name, or the name of their collection, has every word in it.
pub fn named(text: &str, language: &str) -> Vec<&'static Folder> {
    let (asked, today) = (plain(text), crate::titles::today());
    let asked: Vec<&str> = asked.split_whitespace().collect();
    if asked.is_empty() {
        return Vec::new();
    }
    let mut found = Vec::new();
    for collection in ALL.iter().filter(|collection| collection.is_on(&today)) {
        let around = plain(&format!("{} {}", collection.name.0, collection.name.1));
        for folder in collection.folders.iter().filter(|folder| folder.topic().is_none()) {
            let name = plain(&format!("{} {}", folder.title, crate::tongues::say(folder.title, language)));
            let begins = |text: &str, word: &str| text.split_whitespace().any(|known| known.starts_with(word));
            if !asked.iter().all(|word| begins(&name, word) || begins(&around, word)) {
                continue;
            }
            // A word such as "best" alone would bring half of them, so the folder's own name comes first.
            found.push((!asked.iter().any(|word| begins(&name, word)), folder));
        }
    }
    found.sort_by_key(|(around, _)| *around);
    found.into_iter().map(|(_, folder)| folder).collect()
}

pub fn folder_by_id(id: &str) -> Option<&'static Folder> {
    ALL.iter().flat_map(|collection| collection.folders).find(|folder| folder.id == id)
}

/// The folders of the genres.
pub fn genres() -> &'static [Folder] {
    ALL.iter().find(|collection| collection.id == "genres").map_or(&[], |collection| collection.folders)
}

impl Collection {
    pub fn is_on(&self, today: &str) -> bool {
        let number =
            |range: std::ops::Range<usize>| today.get(range).and_then(|part| part.parse::<u32>().ok()).unwrap_or(0);
        let day = number(5..7) * 100 + number(8..10);
        self.season.is_none_or(|(from, to)| (from..=to).contains(&day))
    }

    /// The folders that something can fill now.
    pub fn filled(&self, sources: &[Source], tmdb: bool, today: &str) -> Vec<&'static Folder> {
        self.folders.iter().filter(|folder| !folder.lists(sources, tmdb, today).is_empty()).collect()
    }
}

fn discover(media: &'static str, filters: Vec<(&'static str, String)>) -> tmdb::List {
    tmdb::List { media, path: format!("/discover/{media}"), filters }
}

const FILMS: &str = "Films";
const SERIES: &str = "Series";

impl Folder {
    /// The topic of live TV that it holds, if it does.
    pub fn topic(&self) -> Option<Topic> {
        if let Query::Live(topic) = self.query { Some(topic) } else { None }
    }

    /// The sport whose games it holds, if it does.
    pub fn sport(&self) -> Option<Kind> {
        if let Query::Sport(kind) = self.query { Some(kind) } else { None }
    }

    /// How close a title is to this folder, from 0 for its franchise. None when it isn't in it.
    fn closeness(&self, marks: &Marks) -> Option<u8> {
        let has = |list: &[i64], id: i32| list.contains(&i64::from(id));
        // Anime has a genre of films and one of series for the same thing, so only the plainest folders count.
        let all = |genres: &str| genres.split(',').all(|id| id.parse().is_ok_and(|id| marks.genres.contains(&id)));
        let place = match self.query {
            Query::Franchise(id) => (marks.franchise == Some(id.into())).then_some(0),
            Query::Network(id) => has(&marks.networks, id).then_some(1),
            Query::Company(id) => has(&marks.companies, id).then_some(2),
            Query::Director(id) => has(&marks.directors, id).then_some(3),
            Query::Star(id) => has(&marks.cast, id).then_some(4),
            Query::Story(word) => marks.words.iter().any(|known| tmdb::same_word(known, word)).then_some(5),
            Query::Told(word, genre) => {
                let about = marks.words.iter().any(|known| tmdb::same_word(known, word));
                (about && genre.parse().is_ok_and(|genre| marks.genres.contains(&genre))).then_some(5)
            }
            Query::Ask(_) if self.id == "anime-series" || self.id == "anime-films" => {
                let anime = marks.language == "ja" && marks.genres.contains(&16);
                (anime && marks.series == (self.id == "anime-series")).then_some(6)
            }
            Query::Spoken(tongues) => tongues.split('|').any(|tongue| tongue == marks.language).then_some(7),
            Query::From(country) => {
                // A film that was only paid for in a country isn't from there.
                (marks.countries.first().is_some_and(|first| first == country)).then_some(7)
            }
            Query::Years(from, to) => (from.unwrap_or(1)..=to).contains(&marks.year).then_some(8),
            Query::Genres(names, film, series, false) => {
                let named = marks.names.iter().any(|known| names.contains(&known.as_str()));
                (named || if marks.series { series.is_some_and(all) } else { all(film) }).then_some(9)
            }
            _ => None,
        };
        place.filter(|_| marks != &Marks::default())
    }

    /// A link to the wide picture on its cover, for the background behind the rows.
    pub fn art(&self) -> Option<String> {
        crate::covers::link(self.id)
    }

    /// The names add-ons have for what is in it. Empty for all but the genres.
    pub fn genres(&self) -> &'static [&'static str] {
        if let Query::Genres(names, ..) = self.query { names } else { &[] }
    }

    /// The lists in this folder with their names. Empty when nothing can fill it.
    pub fn lists(&self, sources: &[Source], tmdb: bool, today: &str) -> Vec<(String, List)> {
        let mut lists = self.main_lists(sources, tmdb, today);
        if tmdb {
            lists.extend(self.sorted(&lists, today));
        }
        lists
    }

    /// The same titles in other orders, for folders that can be long.
    fn sorted(&self, lists: &[(String, List)], today: &str) -> Vec<(String, List)> {
        // A time has no newest titles of its own, and what was made for a list has its order already.
        let newest = match self.query {
            Query::Years(..) => false,
            Query::Genres(..)
            | Query::Company(_)
            | Query::Network(_)
            | Query::Director(_)
            | Query::Star(_)
            | Query::Story(_)
            | Query::Told(..)
            | Query::Spoken(_)
            | Query::From(_) => true,
            Query::Ask(asked) => asked.iter().all(|(_, filters)| {
                filters.iter().all(|(name, _)| !name.starts_with("vote_average") && !name.contains("date"))
            }),
            _ => return Vec::new(),
        };
        let mixed = match self.query {
            // Its own lists may come from add-ons, which can't sort.
            Query::Genres(_, film, ..) => List::Tmdb(discover("movie", vec![("with_genres", film.to_owned())])),
            _ => match lists.first() {
                Some((_, list @ (List::Tmdb(_) | List::Keyword(..)))) => list.clone(),
                _ => return Vec::new(),
            },
        };
        let again = |order: &'static str, votes: &'static str, until: Option<&str>| {
            let mut list = mixed.clone();
            let (List::Tmdb(asked) | List::Keyword(_, asked)) = &mut list else { return list };
            let date = if asked.media == "tv" { "first_air_date" } else { "primary_release_date" };
            asked.filters.retain(|(name, _)| *name != "vote_count.gte" && *name != "sort_by");
            asked.filters.push(("sort_by", if order == "date" { format!("{date}.desc") } else { order.into() }));
            asked.filters.push(("vote_count.gte", votes.into()));
            if let Some(day) = until {
                let last = if asked.media == "tv" { "first_air_date.lte" } else { "primary_release_date.lte" };
                asked.filters.push((last, day.to_owned()));
            }
            list
        };
        // Few people vote for what isn't in English, and few films of one person have thousands of votes.
        let votes = match self.query {
            Query::Told(..) => "20",
            Query::Spoken(_) | Query::From(_) | Query::Ask(_) | Query::Network(_) => "150",
            _ => "400",
        };
        let mut more = vec![("Best rated".to_owned(), again("vote_average.desc", votes, None))];
        if newest {
            more.push(("Newest".to_owned(), again("date", "10", Some(today))));
        }
        more
    }

    /// Without the other orders.
    pub fn main_lists(&self, sources: &[Source], tmdb: bool, today: &str) -> Vec<(String, List)> {
        let year: i32 = today.get(..4).and_then(|year| year.parse().ok()).unwrap_or(2026);
        let of = |media: &'static str| if media == "tv" { SERIES } else { FILMS };
        let ask = |media: &'static str, filters: Vec<(&'static str, String)>| {
            (of(media).to_owned(), List::Tmdb(discover(media, filters)))
        };
        let dates = |media: &str| {
            if media == "tv" {
                ("first_air_date.gte", "first_air_date.lte")
            } else {
                ("primary_release_date.gte", "primary_release_date.lte")
            }
        };
        let between = |media: &'static str, from: String, to: String| {
            let (gte, lte) = dates(media);
            vec![(gte, from), (lte, to)]
        };
        match self.query {
            Query::Genres(names, film, series, mixes) => {
                let found = by_genre(sources, names);
                if !tmdb || (!mixes && !found.is_empty()) {
                    return found;
                }
                let filters = |genres: &str| {
                    vec![
                        ("with_genres", genres.to_owned()),
                        ("vote_count.gte", if mixes { "200" } else { "50" }.into()),
                    ]
                };
                let mut lists = vec![ask("movie", filters(film))];
                lists.extend(series.map(|genres| ask("tv", filters(genres))));
                lists
            }
            Query::Popular(kind) if tmdb => {
                let media = if kind == "series" { "tv" } else { "movie" };
                vec![(
                    of(media).into(),
                    List::Tmdb(tmdb::List { media, path: format!("/trending/{media}/week"), filters: Vec::new() }),
                )]
            }
            Query::Popular(kind) => popular(sources, kind).into_iter().collect(),
            Query::New(kind) if tmdb => {
                let media = if kind == "series" { "tv" } else { "movie" };
                vec![ask(media, between(media, shift_day(today, -60), today.into()))]
            }
            Query::New(kind) => newest(sources, kind, &year.to_string()).into_iter().collect(),
            Query::Soon if tmdb => ["movie", "tv"]
                .map(|media| ask(media, between(media, shift_day(today, 1), shift_day(today, 120))))
                .into(),
            Query::Best if tmdb => {
                // Until April little of the new year is out.
                let year = if today.get(5..7).is_some_and(|month| month <= "03") { year - 1 } else { year };
                ["movie", "tv"]
                    .map(|media| {
                        let mut filters = between(media, format!("{year}-01-01"), format!("{year}-12-31"));
                        filters.extend([("sort_by", "vote_average.desc".into()), ("vote_count.gte", "200".into())]);
                        ask(media, filters)
                    })
                    .into()
            }
            Query::About(word, genres, before) if tmdb => {
                let mut filters: Vec<(&'static str, String)> = Vec::new();
                filters.extend(genres.map(|genres| ("with_genres", genres.to_owned())));
                filters.extend(before.map(|year| ("primary_release_date.lte", format!("{}-12-31", year - 1))));
                let list = discover("movie", filters);
                vec![(
                    FILMS.into(),
                    word.map_or_else(|| List::Tmdb(list.clone()), |word| List::Keyword(word, list.clone())),
                )]
            }
            Query::Years(from, to) if tmdb => ["movie", "tv"]
                .map(|media| {
                    let mut filters = between(media, format!("{}-01-01", from.unwrap_or(1900)), format!("{to}-12-31"));
                    filters.push(("vote_count.gte", "300".into()));
                    ask(media, filters)
                })
                .into(),
            // Without a key, the add-ons that sort by year give a list for each.
            Query::Years(from, to) => (from.unwrap_or(1960)..=to.min(year))
                .rev()
                .filter_map(|year| Some((year.to_string(), with_genre(sources, "movie", &year.to_string())?)))
                .collect(),
            Query::Company(id) if tmdb => {
                ["movie", "tv"].map(|media| ask(media, vec![("with_companies", id.to_string())])).into()
            }
            Query::Network(id) if tmdb => vec![ask("tv", vec![("with_networks", id.to_string())])],
            Query::Franchise(id) if tmdb => {
                vec![(
                    FILMS.into(),
                    List::Tmdb(tmdb::List { media: "movie", path: format!("/collection/{id}"), filters: Vec::new() }),
                )]
            }
            Query::Director(id) if tmdb => vec![(
                FILMS.into(),
                List::Tmdb(tmdb::List {
                    media: "movie",
                    path: format!("/person/{id}/movie_credits"),
                    filters: Vec::new(),
                }),
            )],
            Query::Star(id) if tmdb => vec![ask("movie", vec![("with_cast", id.to_string())])],
            Query::Story(word) if tmdb => ["movie", "tv"]
                .map(|media| (of(media).to_owned(), List::Keyword(word, discover(media, Vec::new()))))
                .into(),
            Query::Told(word, genre) if tmdb => ["movie", "tv"]
                .map(|media| {
                    let filters = vec![("with_genres", genre.to_owned())];
                    (of(media).to_owned(), List::Keyword(word, discover(media, filters)))
                })
                .into(),
            Query::Spoken(tongues) if tmdb => ["movie", "tv"]
                .map(|media| {
                    let mut filters =
                        vec![("with_original_language", tongues.to_owned()), ("vote_count.gte", "10".into())];
                    // Drawn series have a collection of their own.
                    if tongues == "ja" {
                        filters.push(("without_genres", "16".into()));
                    }
                    ask(media, filters)
                })
                .into(),
            Query::From(country) if tmdb => ["movie", "tv"]
                .map(|media| {
                    ask(media, vec![("with_origin_country", country.to_owned()), ("vote_count.gte", "10".into())])
                })
                .into(),
            Query::Top(media) if tmdb => vec![(
                of(media).into(),
                List::Tmdb(tmdb::List { media, path: format!("/{media}/top_rated"), filters: Vec::new() }),
            )],
            Query::Ask(asked) if tmdb => asked
                .iter()
                .map(|(media, filters)| {
                    ask(media, filters.iter().map(|(name, value)| (*name, (*value).to_owned())).collect())
                })
                .collect(),
            _ => Vec::new(),
        }
    }
}

fn shift_day(day: &str, by: i64) -> String {
    chrono::NaiveDate::parse_from_str(day, "%Y-%m-%d")
        .map(|day| (day + chrono::Duration::days(by)).format("%Y-%m-%d").to_string())
        .unwrap_or_default()
}

/// Other names add-ons use for a genre.
fn aliases(name: &str) -> &'static [&'static str] {
    match name {
        "Action" | "Adventure" => &["Action & Adventure"],
        "Sci-Fi" => &["Science Fiction", "SciFi", "Sci-Fi & Fantasy"],
        "Fantasy" => &["Sci-Fi & Fantasy"],
        "War" => &["War & Politics"],
        "Biography" => &["Biographical"],
        _ => &[],
    }
}

fn request(source: &Source, catalog: &AddonCatalog, genre: Option<String>) -> List {
    List::AddOn(CatalogRequest {
        addon: source.manifest.transport_url.clone(),
        kind: catalog.r#type.clone(),
        id: catalog.id.clone(),
        name: catalog.name.clone(),
        genre,
    })
}

fn catalogs(sources: &[Source]) -> impl Iterator<Item = (&Source, &AddonCatalog)> {
    let decent = sources.iter().filter(|source| !source.manifest.behavior_hints.adult);
    decent.flat_map(|source| source.manifest.catalogs.iter().map(move |catalog| (source, catalog)))
}

fn needs(catalog: &AddonCatalog, except: &str) -> bool {
    let named = catalog.extra.iter().filter(|extra| extra.is_required).map(|extra| &extra.name);
    named.chain(&catalog.extra_required).any(|name| name != except)
}

/// The option a catalog has for a genre.
fn option(catalog: &AddonCatalog, name: &str) -> Option<String> {
    let options = || {
        catalog.extra.iter().filter(|extra| extra.name.eq_ignore_ascii_case("genre")).flat_map(|extra| &extra.options)
    };
    std::iter::once(&name)
        .chain(aliases(name))
        .find_map(|name| options().find(|option| option.trim().eq_ignore_ascii_case(name)).cloned())
}

/// A catalog of this kind that can list one genre.
pub fn with_genre(sources: &[Source], kind: &str, name: &str) -> Option<List> {
    catalogs(sources)
        .filter(|(_, catalog)| catalog.r#type == kind && !needs(catalog, "genre"))
        .find_map(|(source, catalog)| Some(request(source, catalog, Some(option(catalog, name)?))))
}

pub fn by_genre(sources: &[Source], names: &[&str]) -> Vec<(String, List)> {
    let mut lists = Vec::new();
    for name in names {
        for (kind, label) in [("movie", FILMS), ("series", SERIES)] {
            if let Some(list) = with_genre(sources, kind, name) {
                let label = if names.len() > 1 { format!("{name} {}", label.to_lowercase()) } else { label.to_owned() };
                lists.push((label, list));
            }
        }
    }
    lists
}

fn words(catalog: &AddonCatalog) -> Vec<String> {
    let text = format!("{} {}", catalog.id, catalog.name).to_lowercase();
    text.split(|letter: char| !letter.is_ascii_lowercase()).map(str::to_owned).collect()
}

fn label(kind: &str) -> String {
    if kind == "series" { SERIES } else { FILMS }.to_owned()
}

pub fn popular(sources: &[Source], kind: &str) -> Option<(String, List)> {
    ["trending", "popular", "top"].iter().find_map(|word| {
        let (source, catalog) = catalogs(sources).find(|(_, catalog)| {
            catalog.r#type == kind && !needs(catalog, "") && words(catalog).iter().any(|known| known == word)
        })?;
        Some((label(kind), request(source, catalog, None)))
    })
}

fn newest(sources: &[Source], kind: &str, year: &str) -> Option<(String, List)> {
    let by_year = with_genre(sources, kind, year);
    let list = by_year.or_else(|| {
        let (source, catalog) = catalogs(sources).find(|(_, catalog)| {
            catalog.r#type == kind
                && !needs(catalog, "")
                && words(catalog).iter().any(|word| word == "new" || word == "latest")
        })?;
        Some(request(source, catalog, None))
    })?;
    Some((label(kind), list))
}

#[cfg(test)]
pub mod tests {
    use super::*;
    use nuvio_core::addons::AddonManifest;

    pub fn cinemeta() -> Vec<Source> {
        let manifest = r#"{"id":"c","name":"C","version":"1","resources":["catalog"],"types":["movie","series"],"catalogs":[
            {"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre","options":["Action","Family","Comedy"]},{"name":"skip"}]},
            {"type":"series","id":"top","name":"Popular","extra":[{"name":"genre","options":["Action","Comedy"]}]},
            {"type":"movie","id":"year","name":"New","extra":[{"name":"genre","options":["2026","2025"],"isRequired":true}]}]}"#;
        vec![Source { manifest: AddonManifest::parse("https://a.test/manifest.json", manifest).unwrap() }]
    }

    #[test]
    fn add_ons_fill_genres_and_a_key_fills_the_rest() {
        let filled = |id: &str, tmdb: bool| {
            let collection = ALL.iter().find(|collection| collection.id == id).unwrap();
            collection.filled(&cinemeta(), tmdb, "2026-12-25").iter().map(|folder| folder.title).collect::<Vec<_>>()
        };
        assert_eq!(filled("genres", false), ["Action", "Comedy", "Family"]);
        assert_eq!(filled("trending", false), ["Trending films", "Trending series", "New films"]);
        assert!(filled("studios", false).is_empty());
        assert_eq!(filled("studios", true).len(), 27);
        assert_eq!(filled("streaming", true).len(), 13);
        assert_eq!(filled("decades", false), ["2020s"]);
        let new = folder_by_id("trending-new-movies").unwrap().lists(&cinemeta(), false, "2026-12-25");
        assert!(matches!(&new[0].1, List::AddOn(request) if request.genre.as_deref() == Some("2026")));
    }

    #[test]
    fn long_folders_can_be_sorted() {
        let tabs = |id: &str| -> Vec<String> {
            folder_by_id(id).unwrap().lists(&[], true, "2026-12-25").into_iter().map(|(name, _)| name).collect()
        };
        assert_eq!(tabs("star-31"), ["Films", "Best rated", "Newest"]);
        assert_eq!(tabs("story-heist"), ["Films", "Series", "Best rated", "Newest"]);
        assert_eq!(tabs("decade-1990"), ["Films", "Series", "Best rated"]);
        assert_eq!(tabs("best-films"), ["Films"]);
        assert_eq!(tabs("franchise-10"), ["Films"]);
        let lists = folder_by_id("network-49").unwrap().lists(&[], true, "2026-12-25");
        let List::Tmdb(newest) = &lists.last().unwrap().1 else { panic!("No list") };
        assert!(newest.filters.contains(&("sort_by", "first_air_date.desc".into())));
        assert!(newest.filters.contains(&("first_air_date.lte", "2026-12-25".into())));
    }

    #[test]
    fn a_title_knows_its_collections() {
        let ids = |marks: &Marks| with(marks).iter().map(|folder| folder.id).collect::<Vec<_>>();
        let film = Marks {
            franchise: Some(263),
            companies: vec![174, 923],
            directors: vec![525],
            cast: vec![192],
            genres: vec![28, 80, 18],
            words: vec!["superhero".into()],
            language: "en".into(),
            countries: vec!["US".into(), "GB".into()],
            year: 2008,
            ..Marks::default()
        };
        assert_eq!(
            ids(&film),
            [
                "franchise-263",
                "studio-174",
                "studio-923",
                "director-525",
                "star-192",
                "story-superhero",
                "decade-2000",
                "genre-action",
                "genre-drama",
                "genre-crime"
            ]
        );
        let anime =
            Marks { series: true, genres: vec![16, 10759], language: "ja".into(), year: 2019, ..Marks::default() };
        assert_eq!(ids(&anime)[..2], ["anime-series", "world-ja"]);
        let plain = Marks { names: vec!["Comedy".into()], year: 1994, ..Marks::default() };
        assert_eq!(ids(&plain), ["decade-1990", "genre-comedy"]);
        assert!(ids(&Marks::default()).is_empty());
    }

    #[test]
    fn collections_are_found_by_name() {
        let ids = |text: &str| named(text, "en").iter().map(|folder| folder.id).collect::<Vec<_>>();
        assert_eq!(ids("nolan"), ["director-525"]);
        assert!(ids("star wars").contains(&"franchise-10"));
        assert_eq!(ids("korea"), ["world-ko"]);
        assert!(ids("anime").len() >= 7);
        assert!(ids("").is_empty() && ids("qqq").is_empty());
    }

    #[test]
    fn seasons_come_and_go() {
        let christmas = ALL.iter().find(|collection| collection.id == "season-christmas").unwrap();
        assert!(christmas.is_on("2026-12-25") && !christmas.is_on("2026-06-25"));
    }
}
