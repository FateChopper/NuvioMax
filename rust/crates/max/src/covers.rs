//! The pictures on the collections: a still from a well-known title that belongs in each, and on a studio or a network
//! also its logo. They are TMDB's and are loaded from there, so none of them comes with the app.

use std::path::Path;

use anyhow::{Context, Result};
use reqwest::Client;

use crate::art::{self, Picture, Shape};
use crate::pictures::{by_hand, download};

const TMDB: &str = "https://image.tmdb.org/t/p";

#[derive(Debug, Clone, Copy, PartialEq)]
enum Logo {
    None,
    /// What is black in it becomes white, because it lies on a dark picture.
    Dark(&'static str),
    Coloured(&'static str),
}

struct Cover {
    id: &'static str,
    backdrop: &'static str,
    /// IMDb's number of the title, to find another picture when TMDB no longer has this one.
    title: &'static str,
    /// Where to look, from 0 at the left to 1 at the right, on cards that are narrower than the picture.
    focus: f64,
    logo: Logo,
}

const fn cover(id: &'static str, backdrop: &'static str, title: &'static str, focus: f64, logo: Logo) -> Cover {
    Cover { id, backdrop, title, focus, logo }
}

fn find(id: &str) -> Option<&'static Cover> {
    ALL.iter().find(|cover| cover.id == id)
}

/// A link to the wide picture of a collection's folder.
pub fn link(id: &str) -> Option<String> {
    find(id).map(|cover| cover.link(1280))
}

/// Whether the folder's name is on its picture as a logo.
pub fn has_logo(id: &str) -> bool {
    find(id).is_some_and(|cover| cover.logo != Logo::None)
}

impl Cover {
    fn link(&self, width: u32) -> String {
        format!("{TMDB}/w{width}/{}.jpg", self.backdrop)
    }
}

/// The picture of a folder's card, `width` pixels wide. Fails without its logo, so that the card writes the name.
pub async fn load(client: &Client, folder: &Path, id: &str, shape: Shape, width: u32) -> Result<Picture> {
    let cover = find(id).context("There is no such cover")?;
    let (units, high) = shape.size();
    // A tall card shows a part of the picture, which has to be larger then.
    let drawn = (width as f32).max(width as f32 * high / units * 16.0 / 9.0);
    let still = match download(client, folder, &cover.link(if drawn > 780.0 { 1280 } else { 780 })).await {
        Ok(still) => still,
        Err(_) => {
            let other = format!("https://images.metahub.space/background/medium/{}/img", cover.title);
            download(client, folder, &other).await?
        }
    };
    let logo = match cover.logo {
        Logo::None => None,
        Logo::Dark(name) | Logo::Coloured(name) => {
            Some(download(client, folder, &format!("{TMDB}/w500/{name}.png")).await?)
        }
    };
    let whiten = matches!(cover.logo, Logo::Dark(_));
    by_hand(move || art::collection(&still, cover.focus, logo.as_deref(), whiten, shape, width)).await?
}

static ALL: &[Cover] = &[
    // The Batman
    cover("trending-movies", "b0PlSFdDwbyK0cf5RxwDpaOJQvQ", "tt1877830", 0.32, Logo::None),
    // Breaking Bad
    cover("trending-series", "tsRy63Mu5cu8etL1X7ZLyf7UP1M", "tt0903747", 0.72, Logo::None),
    // Furiosa
    cover("trending-new-movies", "raph7qjAGTMXaIjVxt6ZDSXRzUr", "tt12037194", 0.5, Logo::None),
    // Fallout
    cover("trending-new-series", "coaPCIqQBPUZsOnJcWZxhaORcDT", "tt12637874", 0.5, Logo::None),
    // Avatar: The Way of Water
    cover("trending-soon", "8rpDcsfLJypbO6vREc0547VKqEv", "tt1630029", 0.55, Logo::None),
    // Oppenheimer
    cover("trending-best", "fm6KqXpk3M2HVveHwCrBSSBaO0V", "tt15398776", 0.5, Logo::None),
    // Home Alone
    cover("season-christmas-movies", "bCFhGBYSLFSVdZmBZ6sENhMmi2Z", "tt0099785", 0.55, Logo::None),
    // The Polar Express
    cover("season-christmas-family", "vQuIi5iOCN3V6yg7nbP5HUiVnpK", "tt0338348", 0.42, Logo::None),
    // The Holiday
    cover("season-christmas-romance", "9Ebn8atCcGk5OZrx4xmoTobAxoh", "tt0457939", 0.62, Logo::None),
    // It's a Wonderful Life
    cover("season-christmas-classics", "ch3lDc4xQ9MpsNEpnRhvR8PIxxK", "tt0038650", 0.5, Logo::None),
    // Paddington
    cover("season-christmas-together", "wqX1vVZnBWwb0E18kt4epWYL90z", "tt1109624", 0.5, Logo::None),
    // Love Actually
    cover("season-christmas-fire", "xUWf5xX0AnZgAnYXAMk03zTbsef", "tt0314331", 0.5, Logo::None),
    // The Chronicles of Narnia: The Lion, the Witch and the Wardrobe
    cover("season-christmas-magic", "9iRRfMZbnpgHDdKi2lczGGYZXDo", "tt0363771", 0.5, Logo::None),
    // The Notebook
    cover("season-valentine-romance", "qom1SZSENdmHFNZBXbtJAU0WTlC", "tt0332280", 0.45, Logo::None),
    // When Harry Met Sally...
    cover("season-valentine-comedy", "kMeDACpkeCBYhWnkrdQvgCsOIgG", "tt0098635", 0.65, Logo::None),
    // Pride & Prejudice
    cover("season-valentine-drama", "pgEWI7yGYF0mM5Uf1YxSOHsBkJR", "tt0414387", 0.5, Logo::None),
    // Casablanca
    cover("season-valentine-classics", "rrsG3xYrWifoduZtsIZ4ntoDfBY", "tt0034583", 0.55, Logo::None),
    // Parasite
    cover("season-awards-best", "hiKmpZMGZsrkA3cdce8a7Dpos1j", "tt6751668", 0.72, Logo::None),
    // Moonlight
    cover("season-awards-drama", "A9KPbYTQvWsp51Lgz85ukVkFrKf", "tt4975722", 0.52, Logo::None),
    // The Imitation Game
    cover("season-awards-true", "caQp2MhwfrTYGqVr7d9ayn8tqQ7", "tt2084970", 0.5, Logo::None),
    // Free Solo
    cover("season-awards-documentary", "z2uuQasY4gQJ8VDAFki746JWeQJ", "tt7775622", 0.34, Logo::None),
    // Armageddon
    cover("season-blockbusters-action", "sODk4VuMTt8S56zYFOr1Kx8BFqu", "tt0120591", 0.5, Logo::None),
    // The Martian
    cover("season-blockbusters-space", "3dPhs7hUnQLphDFzdkD407VZDYo", "tt3659388", 0.47, Logo::None),
    // Jumanji
    cover("season-blockbusters-family", "pYw10zrqfkdm3yD9JTO6vEGQhKy", "tt0113497", 0.5, Logo::None),
    // Men in Black
    cover("season-blockbusters-laughs", "lrAz6ayKlVBpClucdgXBmVUP6HG", "tt0119654", 0.55, Logo::None),
    // Halloween
    cover("season-halloween-movies", "aRka9neADW1M0Zf9lF8kW2jEgXe", "tt0077651", 0.45, Logo::None),
    // It
    cover("season-halloween-horror", "tcheoA2nPATCm2vvXw2hVQoaEFD", "tt1396484", 0.5, Logo::None),
    // Hocus Pocus
    cover("season-halloween-family", "c4Fl1cWiXcq4uJdOQudQClFjhho", "tt0107120", 0.6, Logo::None),
    // Sleepy Hollow
    cover("season-halloween-mystery", "nVi8CINgtMbWmCQ0XxXgW2H1ZTW", "tt0162661", 0.55, Logo::None),
    // Frankenstein
    cover("season-halloween-classics", "tyGLg0Tw7xZPgnuR2ctjCNgbjlF", "tt0021884", 0.47, Logo::None),
    // Die Hard
    cover("genre-action", "oIwfoUFfWfESn0Y8u8jv9lc8li1", "tt0095016", 0.72, Logo::None),
    // The Hangover
    cover("genre-comedy", "2o0PKGmnSgCGkzoSePNAqse8Ure", "tt1119646", 0.45, Logo::None),
    // Interstellar
    cover("genre-scifi", "pbrkL804c8yAv3zBZR4QPEafpAR", "tt0816692", 0.24, Logo::None),
    // The Silence of the Lambs
    cover("genre-thriller", "mfwq2nMBzArzQ7Y9RKE8SKeeTkg", "tt0102926", 0.67, Logo::None),
    // The Godfather
    cover("genre-drama", "tmU7GeKVybMWFButWEGl2M4GeiP", "tt0068646", 0.5, Logo::None),
    // Spider-Man: Into the Spider-Verse
    cover("genre-animation", "qGQf2OHIkoh89K8XeKQzhxczf96", "tt4633694", 0.47, Logo::None),
    // The Shining
    cover("genre-horror", "AdKA2F1SzYPhSZdEbjH1Zh75UVQ", "tt0081505", 0.5, Logo::None),
    // La La Land
    cover("genre-romance", "qJeU7KM4nT2C1WpOrwPcSDGFUWE", "tt3783958", 0.5, Logo::None),
    // Pirates of the Caribbean: The Curse of the Black Pearl
    cover("genre-adventure", "wW7Wt5bXzPy4VOEE4LTIUDyDgBo", "tt0325980", 0.38, Logo::None),
    // GoodFellas
    cover("genre-crime", "sw7mordbZxgITU877yTpZCud90M", "tt0099685", 0.5, Logo::None),
    // Pan's Labyrinth
    cover("genre-fantasy", "o0IWa75BXyXryNDVqw0xoXZzy1J", "tt0457430", 0.52, Logo::None),
    // Knives Out
    cover("genre-mystery", "4HWAQu28e2yaWrtupFPGFkdNU7V", "tt8946378", 0.5, Logo::None),
    // Paddington 2
    cover("genre-family", "zbdBYpte1Crlfjs8jPVzplOQBpN", "tt4468740", 0.42, Logo::None),
    // March of the Penguins
    cover("genre-documentary", "lPsKI7VR1FJY3w8iEOBZEhWAESc", "tt0428803", 0.42, Logo::None),
    // 1917
    cover("genre-war", "2WgieNR1tGHlpJUsolbVzbUbE1O", "tt8579674", 0.5, Logo::None),
    // Unforgiven
    cover("genre-western", "rvRGFevvZK48onX0PYI1eQLbuJd", "tt0105695", 0.5, Logo::None),
    // The Grand Budapest Hotel
    cover("mood-feel-good", "xHDynIimfsgj0ZOs0j5ma8v1vmM", "tt2278388", 0.47, Logo::None),
    // Baby Driver
    cover("mood-edge", "oVD3ClJBoomSQHtnJPAlMfes8YD", "tt3890160", 0.75, Logo::None),
    // Inception
    cover("mood-mind", "8ZTVqvKDQ8emSGUEMjsS4yHAwrp", "tt1375666", 0.52, Logo::None),
    // Crazy, Stupid, Love.
    cover("mood-date", "d7BzfMl7vtNAtXIBmS8oWzo5pVe", "tt1570728", 0.4, Logo::None),
    // A Quiet Place
    cover("mood-scare", "roYyPiQDQKmIKUEhO912693tSja", "tt6644200", 0.3, Logo::None),
    // 300
    cover("mood-epic", "xojLztOWoPax76UY4lrmS1M2Bwu", "tt0416449", 0.5, Logo::None),
    // Titanic
    cover("mood-cry", "rzdPqYx7Um4FUZeD8wpXqjAUcEm", "tt0120338", 0.5, Logo::None),
    // The Social Network
    cover("mood-true", "2BNKxbq4muNcwTjSDNCYnvr1dM8", "tt1285016", 0.45, Logo::None),
    // Barbie
    cover("decade-2020", "ctMserH8g2SeOAnCw5gFjdQF8mo", "tt1517268", 0.7, Logo::None),
    // Mad Max: Fury Road
    cover("decade-2010", "8yACFuo4OaIiKr9hHFlmPcGalKx", "tt1392190", 0.5, Logo::None),
    // Gladiator
    cover("decade-2000", "3ZVEtQxVPpEp5LNpAULDcxadTU3", "tt0172495", 0.75, Logo::None),
    // Pulp Fiction
    cover("decade-1990", "suaEOtk1N1sgg2MTM7oZd2cfVp3", "tt0110912", 0.5, Logo::None),
    // E.T. the Extra-Terrestrial
    cover("decade-1980", "9Kg322bGsEbmp94LjCCVGz3cpNw", "tt0083866", 0.53, Logo::None),
    // Rocky
    cover("decade-1970", "kK9v1wclQxug6ZUJucD4DTaHgVF", "tt0075148", 0.36, Logo::None),
    // Roman Holiday
    cover("decade-classics", "n0MyuZW9WJBGCYhzhfCI3d4zlRo", "tt0046250", 0.62, Logo::None),
    // Iron Man
    cover("studio-420", "cyecB7godJ6kNHGONFjUyVN9OX5", "tt0371746", 0.72, Logo::Dark("hUzeosd33nzE5MCNsZxCGEKTXaQ")),
    // Finding Nemo
    cover("studio-3", "h3uqFk7sZRJvLZDdLiFB9qwbL07", "tt0266543", 0.55, Logo::Dark("1TjvGVDMYsj6JBxOAkUHpPEwLf7")),
    // Everything Everywhere All at Once
    cover("studio-41077", "ss0Os3uWJfQAENILHZUdX8Tt1OC", "tt6710474", 0.5, Logo::Dark("1ZXsGaFPgrgS6ZZGS37AqD5uU12")),
    // Spirited Away
    cover("studio-10342", "Ab8mkHmkYADjU7wQiOkia9BzGvS", "tt0245429", 0.5, Logo::Dark("uFuxPEZRUcBTEiYIxjHJq62Vr77")),
    // Joker
    cover(
        "studio-174",
        "hO7KbdvGOtDdeg0W4Y5nKEHeDDh",
        "tt7286456",
        0.55,
        Logo::Coloured("zhD3hhtKB5qyv7ZeL4uLpNxgMVU"),
    ),
    // The Lion King
    cover("studio-2", "yDaMQbBfyGzGWKxUsPMxzWVuJlY", "tt0110357", 0.4, Logo::Dark("wdrCwmRnLFJhEoH8GSfymY85KHT")),
    // Jaws
    cover("studio-33", "xgU3KkqiME9pGe5gGCNpUYkoSWg", "tt0073195", 0.5, Logo::Dark("3wwjVpkZtnog6lSKzWDjvw2Yi00")),
    // The Empire Strikes Back
    cover("studio-1", "aJCtkxLLzkk1pECehVjKHA2lBgw", "tt0080684", 0.5, Logo::Dark("tlVSws0RvvtPBwViUyOFAO0vcQS")),
    // Game of Thrones
    cover("network-49", "suopoADq0k8YZr4dQXcU6pToj6s", "tt0944947", 0.5, Logo::Dark("tuomPhY2UtuPTqqFnKMVHvSb724")),
    // Stranger Things
    cover("network-213", "56v2KjBlU4XaOv9rVYEQypROD7P", "tt4574334", 0.42, Logo::Dark("wwemzKWzjKYJFfCeiB57q3r4Bcm")),
    // Severance
    cover("network-2552", "ixgFmf1X59PUZam2qbAfskx2gQr", "tt11280740", 0.52, Logo::Dark("4KAy34EHvRM25Ih8wb82AuGU7zJ")),
    // Star Wars
    cover("franchise-10", "zqkmTXzjkAgXmEWLRsY4UpTWCeo", "tt0076759", 0.78, Logo::None),
    // The Lord of the Rings: The Fellowship of the Ring
    cover("franchise-119", "x2RS3uTcsJJ9IfjNPcgDmukoEcQ", "tt0120737", 0.45, Logo::None),
    // Harry Potter and the Prisoner of Azkaban
    cover("franchise-1241", "obKmfNexgL4ZP5cAmzdL4KbHHYX", "tt0304141", 0.45, Logo::None),
    // Dune
    cover("franchise-726871", "jYEW5xZkZk2WTrdbMGAPFuBqbDc", "tt1160419", 0.5, Logo::None),
    // The Avengers
    cover("franchise-86311", "9BBTo63ANSmhC4e6r62OJFuK2GL", "tt0848228", 0.5, Logo::None),
    // The Dark Knight
    cover("franchise-263", "nMKdUUepR0i5zn0y1T4CsSB5chy", "tt0468569", 0.64, Logo::None),
    // The Matrix Reloaded
    cover("franchise-2344", "pxK1iK6anS6erGg4QePmMKbB1E7", "tt0234215", 0.5, Logo::None),
    // Jurassic Park
    cover("franchise-328", "79bJL9ydAMYVltuNTt4VhxORqIz", "tt0107290", 0.64, Logo::None),
    // Skyfall
    cover("franchise-645", "hoQhlAskVNgLQhArnH7reWP4pUp", "tt1074638", 0.24, Logo::None),
    // John Wick
    cover("franchise-404609", "7dzngS8pLkGJpyeskCFcjPO9qLF", "tt2911666", 0.5, Logo::None),
    // Mission: Impossible - Fallout
    cover("franchise-87359", "aw4FOsWr2FY373nKSxbpNi3fz4F", "tt4912910", 0.55, Logo::None),
    // Fast Five
    cover("franchise-9485", "lvSxooYCRuF3S2kHWXYTrcOtYco", "tt1596343", 0.5, Logo::None),
    // Raiders of the Lost Ark
    cover("franchise-84", "f3XrGXd34Ru7o39LUwWvk5igEV7", "tt0082971", 0.45, Logo::None),
    // Back to the Future
    cover("franchise-264", "5bzPWQ2dFUl2aZKkp7ILJVVkRed", "tt0088763", 0.63, Logo::None),
    // Alien
    cover("franchise-8091", "AmR3JG1VQVxU8TfAvljUhfSFUOx", "tt0078748", 0.5, Logo::None),
    // Toy Story
    cover("franchise-10194", "3Rfvhy1Nl6sSGJwyjb0QiZzZYlB", "tt0114709", 0.57, Logo::None),
    // How to Train Your Dragon
    cover("studio-521", "59vDC1BuEQvti24OMr0ZvtAK6R1", "tt0892769", 0.45, Logo::Dark("3BPX5VGBov8SDqTV7wC1L1xShAS")),
    // The Boys
    cover("network-1024", "czffzEgaBko4mXW84B1J1EnQBzo", "tt1190634", 0.45, Logo::Dark("w7HfLNm9CWwRmAMU58udl2L7We7")),
    // Andor
    cover("network-2739", "kCGwvjpqM1owt9kI4pkYPJWJLvc", "tt9253284", 0.52, Logo::Dark("1edZOYAfoyZyZ3rklNSiUpXX30Q")),
    // Forrest Gump
    cover("studio-4", "qdIMHd4sEfJSckfVJfKQvisL02a", "tt0109830", 0.5, Logo::Dark("fycMZt242LVjagMByZOLUGbCvv3")),
    // Ghostbusters
    cover("studio-5", "c6yfABGVKuB5cjoOwdX4AJMlzUz", "tt0087332", 0.5, Logo::Dark("71BqEFAF4V3qjjMPCpLuyJFB9A")),
    // Night at the Museum
    cover("studio-25", "rwcPe582tfTSVLwQzbO25InW3Hi", "tt0477347", 0.55, Logo::Dark("h0rjX5vjW5r8yEnUBStFarjcLT4")),
    // The Bear
    cover(
        "network-453",
        "wHNwlE6ftEpgjVbdhLXOtv1hLs0",
        "tt14452776",
        0.5,
        Logo::Coloured("pqUTCleNUiTLAVlelGxUgWn1ELh"),
    ),
    // Better Call Saul
    cover("network-174", "hPea3Qy5Gd6z4kJLUruBbwAH8Rm", "tt3032476", 0.52, Logo::Dark("alqLicR1ZMHMaZGP3xRQxn9sq7p")),
    // Pacific Rim
    cover("studio-923", "ig7qUy7drkEFZNCK7gi0hMn1WMN", "tt1663662", 0.5, Logo::Dark("5UQsZrfbfG2dYJbx8DxfoTr2Bvu")),
    // Get Out
    cover("studio-3172", "o8dPH0ZSIyyViP6rjRX1djwCUwI", "tt5052448", 0.78, Logo::Dark("rzKluDcRkIwHZK2pHsiT667A2Kw")),
    // The Day of the Jackal
    cover("network-3353", "enVrO8TRkdT8dmYXTfI4sEjR5Kp", "tt24053860", 0.5, Logo::Dark("gIAcGTjKKr0KOHL5s4O36roJ8p7")),
    // Se7en
    cover("studio-12", "i5H7zusQGsysGQ8i6P361Vnr0n2", "tt0114369", 0.55, Logo::Dark("2ycs64eqV5rqKYHyQK0GVoKGvfX")),
    // Kill Bill: Vol. 1
    cover("studio-14", "k9Ps0EsrTnqbQ4oTTWx628BQ2TW", "tt0266697", 0.62, Logo::Dark("m6AHu84oZQxvq7n1rsvMNJIAsMu")),
    // X-Men: Days of Future Past
    cover("franchise-748", "6RZZNx2irPBou7JyFGwOIoioPYK", "tt1877832", 0.5, Logo::None),
    // Spider-Man 2
    cover("franchise-556", "8HMHE8VpkWOTmkm3c9QyEL6h1cP", "tt0316654", 0.55, Logo::None),
    // Pirates of the Caribbean: Dead Man's Chest
    cover("franchise-295", "vv5a8u6e40kyH0Hp6HuamAgzRai", "tt0383574", 0.48, Logo::None),
    // The Hunger Games: Catching Fire
    cover("franchise-131635", "dIi0De3LzEVSQHEUlh0Q2zUpmeW", "tt1951264", 0.45, Logo::None),
    // War for the Planet of the Apes
    cover("franchise-173710", "ulMscezy9YX0bhknvJbZoUgQxO5", "tt3450958", 0.65, Logo::None),
    // Godzilla vs. Kong
    cover("franchise-535313", "inJjDhCjfhh3RtrJWBmmDqeuSYC", "tt5034838", 0.55, Logo::None),
    // Terminator 2: Judgment Day
    cover("franchise-528", "xKb6mtdfI5Qsggc44Hr9CCUDvaj", "tt0103064", 0.6, Logo::None),
    // The Godfather Part II
    cover("franchise-230", "kGzFbGhp99zva6oZODW5atUtnqi", "tt0071562", 0.5, Logo::None),
    // Rocky IV
    cover("franchise-1575", "ufUdEHvs31M8yw3HMFjhTaVJIVp", "tt0089927", 0.5, Logo::None),
    // The Bourne Identity
    cover("franchise-31562", "vvlpIJOoEqkFkvHctmd5DbMAkTa", "tt0258463", 0.62, Logo::None),
    // Shrek
    cover("franchise-2150", "sRvXNDItGlWCqtO3j6wks52FmbD", "tt0126029", 0.55, Logo::None),
    // Despicable Me
    cover("franchise-86066", "euCnMxNRlHNxA4f9BMnWbmxPOse", "tt1323594", 0.5, Logo::None),
    // How to Train Your Dragon 2
    cover("franchise-89137", "sKTFNMsuSgyAcwbD0xXVUXvvbY", "tt1646971", 0.6, Logo::None),
    // Frozen
    cover("franchise-386382", "fydUcbkqLyESCFa9U5XKqi8dIVj", "tt2294629", 0.45, Logo::None),
    // Ice Age
    cover("franchise-8354", "a9ykRAWtQnI3SsZDfh8sCJo5cWI", "tt0268380", 0.5, Logo::None),
    // Kung Fu Panda
    cover("franchise-77816", "vndouqEyQqpvvk0FwIlkfceblrh", "tt0441773", 0.62, Logo::None),
    // Cars
    cover("franchise-87118", "sd4xN5xi8tKRPrJOWwNiZEile7f", "tt0317219", 0.45, Logo::None),
    // The Hobbit: An Unexpected Journey
    cover("franchise-121938", "xyXmtuvsoM5J3yNad0nvcetpBdY", "tt0903624", 0.5, Logo::None),
    // Transformers
    cover("franchise-8650", "77P56ZcL8M9Cw7FIptMIGjhNJoj", "tt0418279", 0.5, Logo::None),
    // Predator
    cover("franchise-399", "YL3GPOiDcNraIJOVDCZsoOBoDy", "tt0093773", 0.5, Logo::None),
    // The Conjuring 2
    cover("franchise-313086", "4mfFtlGeInPrQVm1hpv7th02yjx", "tt3065204", 0.55, Logo::None),
    // Scream
    cover("franchise-2602", "4PPC7fKClu0u7NTbo5xgV4vb5VD", "tt0117571", 0.15, Logo::None),
    // Twilight
    cover("franchise-33514", "mfFhgR9ILPWbYtvbdyAGUo6fbpT", "tt1099212", 0.35, Logo::None),
    // One Flew Over the Cuckoo's Nest
    cover("best-films", "qUq3QTr2KLvGIcN0GaaaYx9bbyH", "tt0073486", 0.4, Logo::None),
    // Chernobyl
    cover("best-series", "3URK0z9PzpVNJrGE7XOuyy6KFzk", "tt7366338", 0.65, Logo::None),
    // Moon
    cover("best-hidden", "mvUAo9ACgmLpS4Ofc2IwD4n7WCt", "tt1182345", 0.5, Logo::None),
    // 12 Angry Men
    cover("best-classics", "qqHQsStV6exghCM7zbObuYBiYxw", "tt0050083", 0.55, Logo::None),
    // WALL·E
    cover("best-animation", "fK5ssgvtI43z19FoWigdlqgpLRE", "tt0910970", 0.65, Logo::None),
    // Cosmos
    cover("best-documentary", "2Nwbv0hrN8sThLvgooShcPqmFrO", "tt2395695", 0.42, Logo::None),
    // Ocean's Eleven
    cover("story-heist", "boI3myFhWBvQcru4zZ15aJ0u3CX", "tt0240772", 0.55, Logo::None),
    // Edge of Tomorrow
    cover("story-time-travel", "4V1yIoAKPMRQwGBaSses8Bp2nsi", "tt1631867", 0.65, Logo::None),
    // Guardians of the Galaxy
    cover("story-superhero", "uLtVbjvS1O7gXL8lUOwsFOH4man", "tt2015381", 0.5, Logo::None),
    // Tinker Tailor Soldier Spy
    cover("story-spy", "6ZwscHN0bSIueTVTo6mlTGUUP90", "tt1340800", 0.55, Logo::None),
    // Zodiac
    cover("story-killer", "cYU5msaAPbHRZ3Qm4Y36Fz8wkqX", "tt0443706", 0.5, Logo::None),
    // Ex Machina
    cover("story-ai", "uqOuJ50EtTj7kkDIXP8LCg7G45D", "tt0470752", 0.48, Logo::None),
    // Blade Runner 2049
    cover("story-dystopia", "uKbX1ha7KWyTecvpPpRCB3iFfj3", "tt1856101", 0.62, Logo::None),
    // Arrival
    cover("story-invasion", "5B14ls1dftgOyTSRdzV9EPCa5pR", "tt2543164", 0.62, Logo::None),
    // World War Z
    cover("story-zombie", "kg2FOT2Oe5PSCgs3L4vLel6B7ck", "tt0816711", 0.6, Logo::None),
    // Interview with the Vampire
    cover("story-vampire", "3fChciF2G1wXHsyTfJD9y7uN6Il", "tt0110148", 0.35, Logo::None),
    // Cast Away
    cover("story-survival", "ioqaIhJSkwa9DGRHGtOOUTiGRs2", "tt0162222", 0.42, Logo::None),
    // Crouching Tiger, Hidden Dragon
    cover("story-martial", "ylZ06kRUF2JKkrCG2E3qn5D9w8L", "tt0190332", 0.5, Logo::None),
    // Murder on the Orient Express
    cover("story-whodunit", "2J283YNxKhxAqHeVegUJ5mzLfGb", "tt3402236", 0.5, Logo::None),
    // The Greatest Showman
    cover("story-musical", "lrNKm3HNvGdZoAfiBKu7b04FLHN", "tt1485796", 0.55, Logo::None),
    // Sonic the Hedgehog
    cover("story-game", "stmYfCUGd8Iy6kAMBr6AmWqx8Bq", "tt3794354", 0.5, Logo::None),
    // Little Miss Sunshine
    cover("story-road", "4YzGG8IPduUQRVnQ0vN5laHA1rH", "tt0449059", 0.6, Logo::None),
    // Train to Busan
    cover("world-ko", "aKISIT8ir0UhHD4yRHDzpK4b6yS", "tt5700672", 0.45, Logo::None),
    // Seven Samurai
    cover("world-ja", "qvZ91FwMq6O47VViAr8vZNQz3WI", "tt0047478", 0.4, Logo::None),
    // Trainspotting
    cover("world-gb", "e9GbzPawXDFvLwSseCXpHkbCyAP", "tt0117951", 0.45, Logo::None),
    // 3 Idiots
    cover("world-hi", "u7kuUaySqXBVAtqEl9vkTkAzHV9", "tt1187043", 0.45, Logo::None),
    // Amélie
    cover("world-fr", "9TEUJy5aRP7LaM1LKTfcxVK34JK", "tt0211915", 0.6, Logo::None),
    // Volver
    cover("world-es", "6hA8eN37Ky8C6X6uJwKsBNTuj4t", "tt0441909", 0.65, Logo::None),
    // Life Is Beautiful
    cover("world-it", "gavyCu1UaTaTNPsVaGXT6pe5u24", "tt0118799", 0.65, Logo::None),
    // The Lives of Others
    cover("world-de", "3mxteiwtcCPjbYKlyC0WxY1G9J3", "tt0405094", 0.35, Logo::None),
    // Another Round
    cover("world-nordic", "a2pPepVPtKY7E4XEkT7W3ZxUOY5", "tt10288566", 0.55, Logo::None),
    // Dogtooth
    cover("world-el", "98OOSRzIpH3AbRllrCgHfYLrQMw", "tt1379182", 0.55, Logo::None),
    // Miracle in Cell No. 7
    cover("world-tr", "4YbHir4Ka4kG7WOdh0anXv1iT8s", "tt10431500", 0.55, Logo::None),
    // Hero
    cover("world-zh", "jDz6RYN3nKYtlo7J9IMvGoJit7B", "tt0299977", 0.5, Logo::None),
    // City of God
    cover("world-br", "5p3aTxtUtZHCHwYsuycutmxIhND", "tt0317248", 0.45, Logo::None),
    // Roma
    cover("world-mx", "zl9uqCl5iUSb50sTk2BPzw6bJnU", "tt6155172", 0.5, Logo::None),
    // Run Lola Run
    cover("time-short", "lhsrT0SbPaqmBMHLd5N83j8XAFy", "tt0130827", 0.2, Logo::None),
    // Brooklyn Nine-Nine
    cover("time-quick", "wyspZaGs7CXceV3Ct7NJhcKNDkn", "tt2467372", 0.5, Logo::None),
    // Band of Brothers
    cover("time-mini", "2yDV0xLyqW88dn5qE7YCRnoYmfy", "tt0185906", 0.5, Logo::None),
    // Lawrence of Arabia
    cover("time-long", "mx2jS5Kaa5rmaldEFzKeKpDN9Q2", "tt0056172", 0.55, Logo::None),
    // Dunkirk
    cover("director-525", "ddIkmH3TpR6XSc47jj0BrGK5Rbz", "tt5013056", 0.5, Logo::None),
    // Close Encounters of the Third Kind
    cover("director-488", "yBCekmb7vK70xUhtsRQBcTu65sB", "tt0075860", 0.5, Logo::None),
    // Django Unchained
    cover("director-138", "5Lbm0gpFDRAPIV1Cth6ln9iL1ou", "tt1853728", 0.52, Logo::None),
    // Taxi Driver
    cover("director-1032", "6aoyUbvu0419XLKLIMoH0TkEicH", "tt0075314", 0.62, Logo::None),
    // Sicario
    cover("director-137427", "4NdAMnBwSAaSsUjoXkcU5aW28RF", "tt3397884", 0.55, Logo::None),
    // Fight Club
    cover("director-7467", "hZkgoQYus5vegHoetLkCJzb17zJ", "tt0137523", 0.3, Logo::None),
    // Howl's Moving Castle
    cover("director-608", "nv5wwZou159v5OC61i4ElR7OqyY", "tt0347149", 0.52, Logo::None),
    // Rear Window
    cover("director-2636", "zGs5tZOlvc9cprdcU6kDOVNpujf", "tt0047396", 0.5, Logo::None),
    // 2001: A Space Odyssey
    cover("director-240", "w5IDXtifKntw0ajv2co7jFlTQDM", "tt0062622", 0.5, Logo::None),
    // Blade Runner
    cover("director-578", "eIi3klFf7mp3oL5EEF4mLIDs26r", "tt0083658", 0.62, Logo::None),
    // Aliens
    cover("director-2710", "jMBpJFRtrtIXymer93XLavPwI3P", "tt0090605", 0.55, Logo::None),
    // Moonrise Kingdom
    cover("director-5655", "bsYv9IFIGfpAV0oUbe7YTiyxhox", "tt1748122", 0.5, Logo::None),
    // Little Women
    cover("director-45400", "lqxxwTRk0l7CubY6JkJdhnwJEkn", "tt3281548", 0.5, Logo::None),
    // Snowpiercer
    cover("director-21684", "55vkNtb83bSwbdWrQTVZTGLBcLx", "tt1706620", 0.55, Logo::None),
    // Edward Scissorhands
    cover("director-510", "3Nn5BOM1EVw1IYrv6MsbOS6N1Ol", "tt0099487", 0.75, Logo::None),
    // The Big Lebowski
    cover("director-1223", "nevS6wjzCxZESvmjJZqdyZ3RNQ6", "tt0118715", 0.62, Logo::None),
    // Saving Private Ryan
    cover("star-31", "bdD39MpSVhKjxarTxLSfX6baoMP", "tt0120815", 0.5, Logo::None),
    // The Wolf of Wall Street
    cover("star-6193", "63y4XSVTZ7mRzAzkqwi3o0ajDZZ", "tt0993846", 0.5, Logo::None),
    // Lucy
    cover("star-1245", "ozVwXlfxqNsariipatGwa5px3Pm", "tt2872732", 0.5, Logo::None),
    // Top Gun: Maverick
    cover("star-500", "AaV1YIdWKnjAIAOe8UUKBFm327v", "tt1745960", 0.6, Logo::None),
    // The Devil Wears Prada
    cover("star-5064", "CpLAfXgSNeNRRbRzPrTuzKmIHO", "tt0458352", 0.25, Logo::None),
    // The Equalizer
    cover("star-5292", "wHytVsfAZsVDAcABd6iQGmE2j29", "tt0455944", 0.62, Logo::None),
    // Troy
    cover("star-287", "qZitv5zrSXfJafGThxmvbvTsuu5", "tt0332452", 0.5, Logo::None),
    // Cruella
    cover("star-54693", "6MKr3KgOLmzOP6MSuZERO41Lpkt", "tt3228774", 0.52, Logo::None),
    // The Shawshank Redemption
    cover("star-192", "kXfqcdQKsToO0OUXHcrrNCHDBzO", "tt0111161", 0.55, Logo::None),
    // Constantine
    cover("star-6384", "tIG8FwHRiHLOlWJdizp2oxdkSL2", "tt0360486", 0.48, Logo::None),
    // Black Swan
    cover("star-524", "qxTw8OKJLRX1Xb5nR5CcIDnLKoq", "tt0947798", 0.62, Logo::None),
    // Scarface
    cover("star-1158", "cCvp5Sni75agCtyJkNOMapORUQV", "tt0086250", 0.52, Logo::None),
    // Heat
    cover("star-380", "X7zKxmyrVmYCfcyvDgVLH8iNzA", "tt0113277", 0.62, Logo::None),
    // TÁR
    cover("star-112", "fwhN9a0oRZvzc2tDuu5BZ59MOPz", "tt14444726", 0.35, Logo::None),
    // Drive
    cover("star-30614", "uslmOwQpdRRUwr6AmBP6JdzeHjS", "tt0780504", 0.6, Logo::None),
    // I, Tonya
    cover("star-234352", "dUtZYAMoTSZ8GYrB0AIYsMe0LvN", "tt5580036", 0.55, Logo::None),
    // Dune: Part Two
    cover("star-505710", "uhUO7vQQKvCTfQWubOt5MAKokbL", "tt15239678", 0.55, Logo::None),
    // Midsommar
    cover("star-1373737", "aAM3cQmYGjjLQ24m0F0RWfjKQ57", "tt8772262", 0.15, Logo::None),
    // Attack on Titan
    cover("anime-series", "rqbCbjB19amtOtFQbb3K2lgm2zv", "tt2560140", 0.5, Logo::None),
    // Akira
    cover("anime-films", "fK40VGYIm7hmKrLJ26fgPQU0qRG", "tt0094625", 0.5, Logo::None),
    // Chainsaw Man
    cover("anime-action", "5DUMPBSnHOZsbBv81GFXZXvDpo6", "tt13616990", 0.55, Logo::None),
    // Princess Mononoke
    cover("anime-fantasy", "gl0jzn4BupSbL2qMVeqrjKkF9Js", "tt0119698", 0.45, Logo::None),
    // Ghost in the Shell
    cover("anime-scifi", "jP8EBGemoBTZbZGl0mGMsdupByR", "tt0113568", 0.4, Logo::None),
    // Your Name.
    cover("anime-romance", "dIWwZW7dJJtqC6CgWzYkNVKIUm8", "tt5311514", 0.5, Logo::None),
    // Spy x Family Code: White
    cover("anime-comedy", "c2bUvZG7uwdM4AmH0wT8HXXKeBg", "tt26684398", 0.55, Logo::None),
    // Star Trek Beyond
    cover("network-4330", "m4F1KRK5jAoQHi2mKDFE2jFKEIb", "tt2660888", 0.38, Logo::None),
    // Atlanta
    cover("network-88", "vN84JlTvOZvZzxi0D2SJQNFvtjS", "tt4288182", 0.5, Logo::None),
    // And Then There Were None
    cover("network-4", "iM6t3rNQNmUJgIzNCF1aPiD6A5j", "tt3581932", 0.5, Logo::None),
    // Dexter
    cover("network-67", "aSGSxGMTP893DPMCvMl9AdnEICE", "tt0773262", 0.78, Logo::None),
    // The Amazing World of Gumball
    cover("network-56", "gmO3aezFgDcrhcymhNSJLGZ3CT", "tt1942683", 0.5, Logo::None),
    // Zootopia
    cover("studio-6125", "p2fRZzxla6NoRbIH2KOZq0gHb5S", "tt2948356", 0.55, Logo::None),
    // Sing
    cover("studio-6704", "59CCw4EtiahW0E5cfTrvdbqPQTo", "tt3470600", 0.55, Logo::None),
    // Ghostbusters: Afterlife
    cover("studio-34", "zplzc6jxO3SK7Pa4yxVoRY5VflT", "tt4513678", 0.55, Logo::None),
    // Wonder Woman
    cover("studio-9993", "AaABt75ZzfMGrscUR2seabz4PEX", "tt0451279", 0.48, Logo::None),
    // The Wizard of Oz
    cover("studio-21", "qAvou7F5P4VcIR72JzzrnKEQSN3", "tt0032138", 0.55, Logo::None),
    // Chicken Run
    cover("studio-297", "xWG7emUlBPhsJ2MyQHqH0poeXwm", "tt0120630", 0.4, Logo::None),
    // The French Dispatch
    cover("studio-43", "4XKqxgjRJs3YtH5j1Eli5y6gtno", "tt8847712", 0.5, Logo::None),
    // Eternal Sunshine of the Spotless Mind
    cover("studio-10146", "jz9Kep0xWjiA6QDHSsd43ASxNfj", "tt0338013", 0.62, Logo::None),
    // Triangle of Sadness
    cover("studio-90733", "jENycYiYGr5NvMs789zj06JkW5l", "tt7322224", 0.5, Logo::None),
    // Legend
    cover("studio-694", "xPq3LDgamUT1aKLTeGJk9ccwfwr", "tt3569230", 0.4, Logo::None),
    // Shaun of the Dead
    cover("studio-10163", "ysUbm8qcKLaUiMf0H82mE5ujvVQ", "tt0365748", 0.75, Logo::None),
    // Guardians of the Galaxy Vol. 2
    cover("franchise-284433", "aJn9XeesqsrSLKcHfHP4u5985hn", "tt3896198", 0.55, Logo::None),
    // Avatar
    cover("franchise-87096", "vL5LR6WdxWPjLPFRLe133jXWsh5", "tt0499549", 0.45, Logo::None),
    // Iron Man 3
    cover("franchise-131292", "aFTYFqrWp4RS46Twm87l5e0ItYb", "tt1300854", 0.75, Logo::None),
    // Captain America: The Winter Soldier
    cover("franchise-131295", "1RWLMyC9KcFfcaoViMiJGSSZzzr", "tt1843866", 0.5, Logo::None),
    // Thor: Ragnarok
    cover("franchise-131296", "kaIfm5ryEOwYg8mLbq8HkPuM1Fo", "tt3501632", 0.5, Logo::None),
    // Black Panther
    cover("franchise-529892", "b6ZJZHUdMEFECvGiDpJjlfUWela", "tt1825683", 0.5, Logo::None),
    // Spider-Man: Across the Spider-Verse
    cover("franchise-573436", "4HodYYKEIsGOdinkGi2Ucz6X9i0", "tt9362722", 0.75, Logo::None),
    // Finding Dory
    cover("franchise-137697", "8yYuFjRsozwOckhAaTHRLTiDwml", "tt2277860", 0.45, Logo::None),
    // Sonic the Hedgehog 2
    cover("franchise-720879", "yEQqrW61rwNuVRHTjgHOAU4dXNE", "tt12412888", 0.35, Logo::None),
    // Ocean's Twelve
    cover("franchise-304", "5b5HrewiViLWEdMR4dmbd7ajQ8Q", "tt0349903", 0.5, Logo::None),
    // Bad Boys for Life
    cover("franchise-14890", "4J1Vu6oGzt60fakP4delEPDqEhI", "tt1502397", 0.4, Logo::None),
    // Freddy vs. Jason
    cover("franchise-8581", "2d6Ms1gdvFKZJBvpGUWxmmQcfEd", "tt0329101", 0.5, Logo::None),
    // Friday the 13th
    cover("franchise-9735", "90f4YD4Je0N0ay6qBR1Zonlkzdz", "tt0080761", 0.5, Logo::None),
    // Saw
    cover("franchise-656", "ok4ot3YbfDYZcINXf91JUfq3maB", "tt0387564", 0.4, Logo::None),
    // Sweeney Todd: The Demon Barber of Fleet Street
    cover("star-85", "obYVvi6eD4rjFeC7g4uoZQPIh7F", "tt0408236", 0.5, Logo::None),
    // I Am Legend
    cover("star-2888", "lhVVIWKR13khBvjFz8XyZ2GM0JS", "tt0480249", 0.5, Logo::None),
    // American Psycho
    cover("star-3894", "bneUTWFAcVCdsb0O5UwZbJd8xqZ", "tt0144084", 0.7, Logo::None),
    // Elysium
    cover("star-1892", "xjnxyYqsgRDF9NmuNF19kHHu0Yg", "tt1535108", 0.75, Logo::None),
    // The Hitman's Bodyguard
    cover("star-2231", "7KsqfXDECZMryX1Rv4RKsT7SIjQ", "tt1959563", 0.4, Logo::None),
    // The Fugitive
    cover("star-3", "tN7ZVNWLgh57iZzMyvuhunIuUVd", "tt0106977", 0.78, Logo::None),
    // Pretty Woman
    cover("star-1204", "3tuWpnCTe14zZZPt6sI1W9ByOXx", "tt0100405", 0.7, Logo::None),
    // Silver Linings Playbook
    cover("star-72129", "92Ppi99LkZFHUgpxwYRxcKZVZNH", "tt1045658", 0.75, Logo::None),
    // The King
    cover("star-1190668", "urwWVsciRiNSmhtMJcck0noWAXr", "tt7984766", 0.6, Logo::None),
    // The Intern
    cover("star-1813", "qMTmw6DSHqOXNYXKw2rkZRfU7Y4", "tt2361509", 0.8, Logo::None),
    // Miss Congeniality
    cover("star-18277", "tBOLfpP25TgqnWvhvsWocEXOoYS", "tt0212346", 0.65, Logo::None),
    // The Woman King
    cover("star-19492", "xTsERrOCW15OIYl5aPX7Jbj38wu", "tt8093700", 0.5, Logo::None),
    // Deep Water
    cover("star-224513", "lcITbesmy0IBO6TXTAgQHJE6Asx", "tt2180339", 0.66, Logo::None),
    // Rush Hour
    cover("star-18897", "9FrpAtF87VKblKkDEiIZzYgO40K", "tt0120812", 0.4, Logo::None),
    // Good Will Hunting
    cover("star-2157", "bpV8wn48s82au37QyUJ51S7X2Vf", "tt0119217", 0.35, Logo::None),
    // Breakfast at Tiffany's
    cover("star-1932", "jXZ2tyJl44yKvh22I6ooQwU5rFM", "tt0054698", 0.45, Logo::None),
    // Vicky Cristina Barcelona
    cover("star-955", "ebSJ7RBicfONHjtEVdOhAqPuFS8", "tt0497465", 0.35, Logo::None),
    // Apocalypse Now
    cover("director-1776", "9Qs9oyn4iE8QtQjGZ0Hp2WyYNXT", "tt0078788", 0.5, Logo::None),
    // King Kong
    cover("director-108", "14xx5Tf58mD8FRJ1B3BspiLiRxz", "tt0360717", 0.75, Logo::None),
    // The Shape of Water
    cover("director-10828", "hVYhrKuQNFro6jXHZMn60uYjrIP", "tt5580390", 0.75, Logo::None),
    // American Graffiti
    cover("director-1", "6kzYm1u9DOVhKZ2DyqZNUZ9yLdy", "tt0069704", 0.5, Logo::None),
    // Lost in Translation
    cover("director-1769", "45He7gApNQyDbqCDjxew9BnHzjf", "tt0335266", 0.5, Logo::None),
    // The Hurt Locker
    cover("director-14392", "off0xgvtfHY82l3MC4mDpCk1APY", "tt0887912", 0.5, Logo::None),
    // Sherlock Holmes
    cover("director-956", "veXdzn7LL0bFIDGmE7tTkvRg0qV", "tt0988045", 0.5, Logo::None),
    // Ran
    cover("director-5026", "gfR3GEClL7WrNpQOg8mcPhM8fx6", "tt0089881", 0.5, Logo::None),
    // All About My Mother
    cover("director-309", "tilClWjFZeUTGJu0pxgF72fvUmN", "tt0185125", 0.7, Logo::None),
    // Nope
    cover("director-291263", "5N8LOeRzt7LcZIhPbNVaCsVOPdT", "tt10954984", 0.5, Logo::None),
    // Scott Pilgrim vs. the World
    cover("director-11090", "7zwngyl6Cg4NeD4AIOfpXgrcDv6", "tt0446029", 0.5, Logo::None),
    // Oldboy
    cover("director-10099", "sdwjQEM869JFwMytTmvr6ggvaUl", "tt0364569", 0.55, Logo::None),
    // Gravity
    cover("director-11218", "a2n6bKD7qhCPCAEALgsAhWOAQcc", "tt1454468", 0.35, Logo::None),
    // The Good, the Bad and the Ugly
    cover("director-4385", "eoCSp75lxatmIa6aGqfnzwtbttd", "tt0060196", 0.4, Logo::None),
    // The Favourite
    cover("director-122423", "ph5fElfh4U7O3jwhFljxz2LDp1l", "tt5083738", 0.6, Logo::None),
    // Slumdog Millionaire
    cover("director-2034", "9IZvClXvhSxlp41eT0CyUEsyjqy", "tt1010048", 0.75, Logo::None),
    // Coco
    cover("family-animated", "askg3SMvhqEl4OL52YuvdtY40Yb", "tt2380307", 0.5, Logo::None),
    // Tangled
    cover("family-tales", "cWczNud8Y8i8ab0Z4bxos4myWYO", "tt0398286", 0.65, Logo::None),
    // Fantastic Beasts and Where to Find Them
    cover("family-magic", "8Qsr8pvDL3s1jNZQ4HK1d1Xlvnh", "tt3183660", 0.5, Logo::None),
    // Raya and the Last Dragon
    cover("family-dragons", "rcUcYzGGicDvhDs58uM44tJKB9F", "tt5109280", 0.6, Logo::None),
    // The Good Dinosaur
    cover("family-dinosaurs", "fMdtO9Vk5VG42xi6QUMlaobR44W", "tt1979388", 0.75, Logo::None),
    // Hachi: A Dog's Tale
    cover("family-dogs", "x8JRhQnQpanaSjQK3UaHDUKE29m", "tt1028532", 0.65, Logo::None),
    // The SpongeBob Movie: Sponge Out of Water
    cover("family-cartoons", "sqcqFzAj3IPSFprQSLHr5JOBU4m", "tt2279373", 0.4, Logo::None),
    // Earth
    cover("real-nature", "4ADZ2iiATjoKxZwjJRiEo1x6Fk0", "tt0393597", 0.45, Logo::None),
    // Capote
    cover("real-crime", "gBn3af5QvQARNZEFlvYjFO268I7", "tt0379725", 0.45, Logo::None),
    // Rocketman
    cover("real-music", "isnJGDrfR9dIrHMsPTvHtJaGEpc", "tt2066051", 0.65, Logo::None),
    // They Shall Not Grow Old
    cover("real-history", "d1WK4WyqjX2WqtCOLD5pn4jxLQN", "tt7905466", 0.5, Logo::None),
    // Senna
    cover("real-sport", "ycNyvi9gk4ZI2NLk4KBbseNZbfN", "tt1424432", 0.65, Logo::None),
    // Julie & Julia
    cover("real-food", "1tWpsnSelznXfkdssCWQGgavRZM", "tt1135503", 0.25, Logo::None),
    // Apollo 11
    cover("real-space", "7KuGLqB3NcK0WPiDsfrUwrOqzDe", "tt8760684", 0.3, Logo::None),
    // Goal!
    cover("sport-football", "hpuWR2rfcjRMni6HLtxPet4o4P4", "tt0380389", 0.45, Logo::None),
    // Rush
    cover("sport-racing", "caKZWDGmv5iW2U99skHs75MmOmU", "tt1979320", 0.6, Logo::None),
    // Million Dollar Baby
    cover("sport-boxing", "oGMomeS7bE43eN8SGJUaKvQnmud", "tt0405159", 0.55, Logo::None),
    // Space Jam
    cover("sport-basketball", "xIoWDHSA2ymOewcCpoUID4PpDb3", "tt0117705", 0.5, Logo::None),
    // Moneyball
    cover("sport-baseball", "uiHHEFQJLP5dnPe84BU4ZB7j5PL", "tt1210166", 0.5, Logo::None),
    // Remember the Titans
    cover("sport-american", "cMUReq46MSz6WWsdW1Gu8oecJlc", "tt0210945", 0.5, Logo::None),
    // Miracle
    cover("sport-hockey", "wCcz89uLIjZ7PKwGvrsQTz0vqe2", "tt0349825", 0.5, Logo::None),
    // The Great Gatsby
    cover("page-novel", "tb440cwQMRoVHnhYJlzlxfv1ikm", "tt1343092", 0.5, Logo::None),
    // Catch Me If You Can
    cover("page-true", "Ag6qhzsJd3k1NKuNrG9RmhZDMh7", "tt0264464", 0.5, Logo::None),
    // Watchmen
    cover("page-comic", "uOvNJMVy3VzEfS75hXroITSsdWY", "tt0409459", 0.5, Logo::None),
    // Charlie and the Chocolate Factory
    cover("page-children", "bSvUW4JQ6g4QiKvwejcfcPRd4Ke", "tt0367594", 0.45, Logo::None),
    // The Irishman
    cover("story-gangster", "1RDto0tLo8Fhq7OcwgDaM7nECb7", "tt1302006", 0.5, Logo::None),
    // The Green Mile
    cover("story-prison", "l6hQWH9eDksNJNiXWYRkWqikOdu", "tt0120689", 0.6, Logo::None),
    // A Few Good Men
    cover("story-court", "H40nWdJngUc6gtytMAbElm9HOu", "tt0104257", 0.3, Logo::None),
    // The Others
    cover("story-haunted", "y5hbHJbERDFurustaqcVamN84Y0", "tt0230600", 0.6, Logo::None),
    // Pirates of the Caribbean: At World's End
    cover("story-pirate", "kPcHuPYqzkSo4bmPHtH82GaeEgX", "tt0449088", 0.4, Logo::None),
    // The Last Samurai
    cover("story-samurai", "mxlXUzriCrR51C1o4gSJalU1NNk", "tt0325710", 0.6, Logo::None),
    // Fury
    cover("story-war", "kdbLf3aTQsEXqYlH9vA4fzmnSFz", "tt2713180", 0.35, Logo::None),
    // Stand by Me
    cover("story-growing", "yjGllQUm28R4X9xD9T5xMszirgw", "tt0092005", 0.4, Logo::None),
    // Cold War
    cover("world-pl", "n7vcKtvScHPJREEaLIuRk41mMot", "tt6543652", 0.5, Logo::None),
    // The Banshees of Inisherin
    cover("world-ie", "1vXD5HXqkhvsXFHE7KmCPZGPR1e", "tt11813216", 0.5, Logo::None),
    // Mad Max 2
    cover("world-au", "jEuwsmFS8JPzkDIhRL3B2BVYbU4", "tt0082694", 0.6, Logo::None),
    // Ong Bak 2
    cover("world-th", "3ZH69oLWaAmnR0WNGnTQkituwSF", "tt0785035", 0.35, Logo::None),
    // The Secret in Their Eyes
    cover("world-ar", "fNHCogWhABNAmzk0IFdzQP5XLYj", "tt1305806", 0.3, Logo::None),
    // Room
    cover("world-ca", "i8aK8cGt5iYfMmUJiAe5AKIqYE5", "tt3170832", 0.45, Logo::None),
    // The Truman Show
    cover("live-mine", "aCHn2TXYJfzPXQKA6r9mKPbMlUB", "tt0120382", 0.5, Logo::None),
    // Ford v Ferrari
    cover("live-sport", "ydmZIafp66mHABs3QJDwvjRgZfE", "tt1950186", 0.78, Logo::None),
    // Anchorman
    cover("live-news", "5iHPV6M6aPKxXv3w8LTxsD6Zeot", "tt0357413", 0.5, Logo::None),
    // Cinema Paradiso
    cover("live-films", "zoVeIgKzGJzpdG6Gwnr7iOYfIMU", "tt0095765", 0.72, Logo::None),
    // Friends
    cover("live-shows", "l0qVZIpXtIo7km9u5Yqh0nKPOr5", "tt0108778", 0.55, Logo::None),
    // Minions
    cover("live-kids", "c7xTZ9EA6GpH72xJC5s0x0KKR1a", "tt2293640", 0.5, Logo::None),
    // My Octopus Teacher
    cover("live-documentary", "sW7VOrkHKYIeV9PaYc5IqGU2XK8", "tt12888462", 0.62, Logo::None),
    // Bohemian Rhapsody
    cover("live-music", "dcvbs8z0GEXslC1kCT77x19XDeR", "tt1727824", 0.42, Logo::None),
    // The Secret Life of Walter Mitty
    cover("live-country", "8hSjOHRY4OUEpqxszYbMdem8z9C", "tt0359950", 0.45, Logo::None),
    // Any Given Sunday
    cover("on-american", "lqASDYSyYMgC1gYY7VHqK9Tnv0I", "tt0146838", 0.35, Logo::None),
    // The Damned United
    cover("on-football", "sFJMkNc3uOpZ5JG2EA9NWvzWzGG", "tt1226271", 0.4, Logo::None),
    // Coach Carter
    cover("on-basketball", "n4CvA50GBtIPrSqCl8nMNZCliYI", "tt0393162", 0.65, Logo::None),
    // Borg vs McEnroe
    cover("on-tennis", "led6mPvEAMsF5fpJUqiUy07ZPty", "tt5727282", 0.55, Logo::None),
    // Grand Prix
    cover("on-motor", "96etD6qTLBfoGYZsLb9AAcSETjE", "tt0060472", 0.6, Logo::None),
    // 42
    cover("on-baseball", "eyjWwMOgkq4nh0wMtyW8XPJ749H", "tt0453562", 0.5, Logo::None),
    // Goon
    cover("on-hockey", "ph1TNGpHcyeZFZH7hbLqQ3oISXx", "tt1456635", 0.5, Logo::None),
    // 83
    cover("on-cricket", "h2mMP0V8HSbVKYgCWZlhGRtL3aP", "tt7518786", 0.4, Logo::None),
    // Invictus
    cover("on-rugby", "g7j2tg39BDrkjbPhfo637oCaq60", "tt1057500", 0.68, Logo::None),
    // The Greatest Game Ever Played
    cover("on-golf", "nCzfXkipK6LCg9JAPkrYw2QA0GO", "tt0388980", 0.55, Logo::None),
    // Creed II
    cover("on-fighting", "9il7qNbeYnPMYlutsVYDsj4hRyb", "tt6343314", 0.35, Logo::None),
    // Breaking Away
    cover("on-cycling", "fOfLYvd2BTKsOzbC3cz8ZpjDdFa", "tt0078902", 0.7, Logo::None),
    // Race
    cover("on-athletics", "rF5o00SF2OnISy69FKWaNX9BSI6", "tt3499096", 0.65, Logo::None),
    // Forever the Moment
    cover("on-handball", "lg4cPCracmm5GKTGo0CK1HG36vZ", "tt1232162", 0.5, Logo::None),
    // The Miracle Season
    cover("on-volleyball", "sxj8EsehEt295QcqoF7g6VzX36p", "tt5427194", 0.45, Logo::None),
    // Eddie the Eagle
    cover("on-winter", "a8Gsjp2GZ8NVvSg0BmkBDOv7Kz1", "tt1083452", 0.8, Logo::None),
    // Seabiscuit
    cover("on-horses", "9mxDXwoNLLX1SOeq2uiqEfGg4sN", "tt0329575", 0.35, Logo::None),
    // The Color of Money
    cover("on-darts", "hhCp6ZLDjS5wUHkGg7k3VGvH3Xm", "tt0090863", 0.4, Logo::None),
    // Chariots of Fire
    cover("on-other", "qgPYU8xDYiZPKapK0sOvfIEKRtH", "tt0082158", 0.5, Logo::None),
];

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_folder_has_its_own_picture() {
        let folders = crate::collections::ALL.iter().flat_map(|collection| collection.folders);
        let folders: Vec<_> = folders.chain(crate::collections::SPORTS).collect();
        for folder in &folders {
            assert!(folder.art().is_some(), "{} has no picture", folder.id);
        }
        assert_eq!(folders.len(), ALL.len());
        let mut stills: Vec<_> = ALL.iter().map(|cover| cover.backdrop).collect();
        stills.sort_unstable();
        stills.dedup();
        assert_eq!(stills.len(), ALL.len());
    }

    #[test]
    fn only_studios_and_services_have_a_logo() {
        for collection in crate::collections::ALL {
            for folder in collection.folders {
                // The others say their name in letters.
                let may = collection.id == "studios" || collection.id == "streaming";
                assert!(may || !has_logo(folder.id), "{}", folder.id);
            }
        }
    }
}
