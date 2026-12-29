package com.nuvio.app.features.collection.builtin

import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.features.collection.CollectionFolder
import kotlin.math.roundToInt

/**
 * The picture of a built-in folder: a still from a well-known title that belongs in it, and for a studio or a network
 * also its [logo]. They are TMDB's and are loaded from there, so none of them ships with the app.
 *
 * [title] is the title's IMDb id, to find another picture when TMDB no longer has this one. [focus] is where to look,
 * from 0 at the left to 1 at the right, for tiles that are narrower than the picture. [deep] and [mid] are the tile's
 * colours until the picture is there.
 */
internal class FolderPicture(
    private val backdrop: String,
    private val title: String,
    val deep: Color,
    val mid: Color,
    val focus: Float,
    private val logo: String?,
    private val keepsColours: Boolean,
) {
    val url: String get() = "$TmdbPictures/w1280/$backdrop.jpg"
    val smallUrl: String get() = "$TmdbPictures/w780/$backdrop.jpg"
    val backupUrl: String get() = "https://images.metahub.space/background/medium/$title/img"
    val logoUrl: String? get() = logo?.let { "$TmdbPictures/w500/$it.png" }

    /** Turns what is black in the logo white, because it stands on a dark picture. */
    val logoColours: ColorFilter? get() = if (keepsColours) null else BlackToWhite
}

private const val TmdbPictures = "https://image.tmdb.org/t/p"

/** Black becomes white while white and red stay as they are, which is all these logos have. */
private val BlackToWhite = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            0f, 0f, 0f, 0f, 255f,
            -1f, 1f, 0f, 0f, 255f,
            -1f, 0f, 1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

/** Keeps the point [focus] of a picture's width in the middle of a narrower frame, as far as the picture reaches. */
@Stable
internal data class FocusAlignment(private val focus: Float) : Alignment {
    override fun align(size: IntSize, space: IntSize, layoutDirection: LayoutDirection): IntOffset {
        val left = space.width / 2f - size.width * focus
        val furthest = (space.width - size.width).toFloat()
        return IntOffset(left.coerceIn(minOf(furthest, 0f), maxOf(furthest, 0f)).roundToInt(), (space.height - size.height) / 2)
    }
}

/** The picture for this folder, unless its owner chose a picture or an emoji for it. */
internal fun CollectionFolder.builtInPicture(): FolderPicture? {
    val builtIn = builtInFolder(id) ?: return null
    val keepsCover = coverImageUrl.isNullOrBlank() && focusGifUrl.isNullOrBlank() && coverEmoji == builtIn.emoji
    return if (keepsCover) FolderPictures[id] else null
}

/** Whether the folder is about what is popular now, and so shows that instead of a picture that stays. */
internal val CollectionFolder.showsTrends: Boolean get() = builtInFolder(id)?.query is BuiltInQuery.Live

/** A link to a wide picture of this folder: the one its owner chose, or the built-in one. */
internal fun CollectionFolder.pictureUrl(): String? = coverImageUrl?.takeIf { it.isNotBlank() } ?: builtInPicture()?.url

private fun picture(
    backdrop: String,
    title: String,
    deep: Long,
    mid: Long,
    focus: Float = 0.5f,
    logo: String? = null,
    keepsColours: Boolean = false,
) = FolderPicture(backdrop, title, Color(deep), Color(mid), focus, logo, keepsColours)

internal val FolderPictures: Map<String, FolderPicture> = mapOf(
    "trending-movies" to picture("b0PlSFdDwbyK0cf5RxwDpaOJQvQ", "tt1877830", 0xFF4F0A2A, 0xFFE2384D, focus = 0.32f), // The Batman
    "trending-series" to picture("tsRy63Mu5cu8etL1X7ZLyf7UP1M", "tt0903747", 0xFF150F4D, 0xFF4F46E5, focus = 0.72f), // Breaking Bad
    "trending-new-movies" to picture("raph7qjAGTMXaIjVxt6ZDSXRzUr", "tt12037194", 0xFF4A0D12, 0xFFB3252E), // Furiosa
    "trending-new-series" to picture("coaPCIqQBPUZsOnJcWZxhaORcDT", "tt12637874", 0xFF06394A, 0xFF1593A5), // Fallout
    "trending-soon" to picture("8rpDcsfLJypbO6vREc0547VKqEv", "tt1630029", 0xFF140B33, 0xFF5A35A8, focus = 0.55f), // Avatar: The Way of Water
    "trending-best" to picture("fm6KqXpk3M2HVveHwCrBSSBaO0V", "tt15398776", 0xFF3B2A08, 0xFFB98A21), // Oppenheimer
    "season-christmas-movies" to picture("bCFhGBYSLFSVdZmBZ6sENhMmi2Z", "tt0099785", 0xFF0A3323, 0xFF1C7A4A, focus = 0.55f), // Home Alone
    "season-christmas-family" to picture("vQuIi5iOCN3V6yg7nbP5HUiVnpK", "tt0338348", 0xFF5C0F16, 0xFFC4303A, focus = 0.42f), // The Polar Express
    "season-christmas-romance" to picture("9Ebn8atCcGk5OZrx4xmoTobAxoh", "tt0457939", 0xFF1B2A55, 0xFF5B7FC4, focus = 0.62f), // The Holiday
    "season-christmas-classics" to picture("ch3lDc4xQ9MpsNEpnRhvR8PIxxK", "tt0038650", 0xFF2D1B10, 0xFF8A5A2B), // It's a Wonderful Life
    "season-christmas-together" to picture("wqX1vVZnBWwb0E18kt4epWYL90z", "tt1109624", 0xFF0E3F4F, 0xFF2C93A0), // Paddington
    "season-christmas-fire" to picture("xUWf5xX0AnZgAnYXAMk03zTbsef", "tt0314331", 0xFF4A1207, 0xFFC4511C), // Love Actually
    "season-christmas-magic" to picture("9iRRfMZbnpgHDdKi2lczGGYZXDo", "tt0363771", 0xFF1D1450, 0xFF5B4BB8), // The Chronicles of Narnia: The Lion, the Witch and the Wardrobe
    "season-valentine-romance" to picture("qom1SZSENdmHFNZBXbtJAU0WTlC", "tt0332280", 0xFF5B0A2E, 0xFFE03A6B, focus = 0.45f), // The Notebook
    "season-valentine-comedy" to picture("kMeDACpkeCBYhWnkrdQvgCsOIgG", "tt0098635", 0xFF8A2A3A, 0xFFFF7D7D, focus = 0.65f), // When Harry Met Sally...
    "season-valentine-drama" to picture("pgEWI7yGYF0mM5Uf1YxSOHsBkJR", "tt0414387", 0xFF3A0618, 0xFF97163F), // Pride & Prejudice
    "season-valentine-classics" to picture("rrsG3xYrWifoduZtsIZ4ntoDfBY", "tt0034583", 0xFF2A1720, 0xFF80505F, focus = 0.55f), // Casablanca
    "season-awards-best" to picture("hiKmpZMGZsrkA3cdce8a7Dpos1j", "tt6751668", 0xFF33240A, 0xFFAD7F1E, focus = 0.72f), // Parasite
    "season-awards-drama" to picture("A9KPbYTQvWsp51Lgz85ukVkFrKf", "tt4975722", 0xFF3A0A1E, 0xFF9B1F42, focus = 0.52f), // Moonlight
    "season-awards-true" to picture("caQp2MhwfrTYGqVr7d9ayn8tqQ7", "tt2084970", 0xFF1D2B3A, 0xFF4E6E8E), // The Imitation Game
    "season-awards-documentary" to picture("z2uuQasY4gQJ8VDAFki746JWeQJ", "tt7775622", 0xFF15261E, 0xFF3F6B52, focus = 0.34f), // Free Solo
    "season-blockbusters-action" to picture("sODk4VuMTt8S56zYFOr1Kx8BFqu", "tt0120591", 0xFF5A1A05, 0xFFF0641E), // Armageddon
    "season-blockbusters-space" to picture("3dPhs7hUnQLphDFzdkD407VZDYo", "tt3659388", 0xFF081338, 0xFF2F55D4, focus = 0.47f), // The Martian
    "season-blockbusters-family" to picture("pYw10zrqfkdm3yD9JTO6vEGQhKy", "tt0113497", 0xFF0B5A73, 0xFF22B1C9), // Jumanji
    "season-blockbusters-laughs" to picture("lrAz6ayKlVBpClucdgXBmVUP6HG", "tt0119654", 0xFF7A2E00, 0xFFFFA22B, focus = 0.55f), // Men in Black
    "season-halloween-movies" to picture("aRka9neADW1M0Zf9lF8kW2jEgXe", "tt0077651", 0xFF1C0B2E, 0xFF5D2A8C, focus = 0.45f), // Halloween
    "season-halloween-horror" to picture("tcheoA2nPATCm2vvXw2hVQoaEFD", "tt1396484", 0xFF0C0708, 0xFF6B0F14), // It
    "season-halloween-family" to picture("c4Fl1cWiXcq4uJdOQudQClFjhho", "tt0107120", 0xFF3D1A02, 0xFFD9701A, focus = 0.6f), // Hocus Pocus
    "season-halloween-mystery" to picture("nVi8CINgtMbWmCQ0XxXgW2H1ZTW", "tt0162661", 0xFF0B1A14, 0xFF2C5C46, focus = 0.55f), // Sleepy Hollow
    "season-halloween-classics" to picture("tyGLg0Tw7xZPgnuR2ctjCNgbjlF", "tt0021884", 0xFF141414, 0xFF55505A, focus = 0.47f), // Frankenstein
    "genre-action" to picture("oIwfoUFfWfESn0Y8u8jv9lc8li1", "tt0095016", 0xFF5A0F12, 0xFFD8432B, focus = 0.72f), // Die Hard
    "genre-comedy" to picture("2o0PKGmnSgCGkzoSePNAqse8Ure", "tt1119646", 0xFF8A3A00, 0xFFF39B1F, focus = 0.45f), // The Hangover
    "genre-scifi" to picture("pbrkL804c8yAv3zBZR4QPEafpAR", "tt0816692", 0xFF0B1238, 0xFF3E4BC4, focus = 0.24f), // Interstellar
    "genre-thriller" to picture("mfwq2nMBzArzQ7Y9RKE8SKeeTkg", "tt0102926", 0xFF10181F, 0xFF1F5C63, focus = 0.67f), // The Silence of the Lambs
    "genre-drama" to picture("tmU7GeKVybMWFButWEGl2M4GeiP", "tt0068646", 0xFF3A0A1E, 0xFF9B1F42), // The Godfather
    "genre-animation" to picture("qGQf2OHIkoh89K8XeKQzhxczf96", "tt4633694", 0xFF28105E, 0xFF7A3FF2, focus = 0.47f), // Spider-Man: Into the Spider-Verse
    "genre-horror" to picture("AdKA2F1SzYPhSZdEbjH1Zh75UVQ", "tt0081505", 0xFF0C0708, 0xFF6B0F14), // The Shining
    "genre-romance" to picture("qJeU7KM4nT2C1WpOrwPcSDGFUWE", "tt3783958", 0xFF5B0F3A, 0xFFE0457B), // La La Land
    "genre-adventure" to picture("wW7Wt5bXzPy4VOEE4LTIUDyDgBo", "tt0325980", 0xFF0E3B3A, 0xFF2F8F6B, focus = 0.38f), // Pirates of the Caribbean: The Curse of the Black Pearl
    "genre-crime" to picture("sw7mordbZxgITU877yTpZCud90M", "tt0099685", 0xFF11141C, 0xFF39465F), // GoodFellas
    "genre-fantasy" to picture("o0IWa75BXyXryNDVqw0xoXZzy1J", "tt0457430", 0xFF1B1147, 0xFF5E3FA8, focus = 0.52f), // Pan's Labyrinth
    "genre-mystery" to picture("4HWAQu28e2yaWrtupFPGFkdNU7V", "tt8946378", 0xFF0D1F2D, 0xFF27566B), // Knives Out
    "genre-family" to picture("zbdBYpte1Crlfjs8jPVzplOQBpN", "tt4468740", 0xFF0B4A6F, 0xFF27A3C9, focus = 0.42f), // Paddington 2
    "genre-documentary" to picture("lPsKI7VR1FJY3w8iEOBZEhWAESc", "tt0428803", 0xFF15261E, 0xFF3F6B52, focus = 0.42f), // March of the Penguins
    "genre-war" to picture("2WgieNR1tGHlpJUsolbVzbUbE1O", "tt8579674", 0xFF23230F, 0xFF6A6432), // 1917
    "genre-western" to picture("rvRGFevvZK48onX0PYI1eQLbuJd", "tt0105695", 0xFF5C1F0B, 0xFFC9582A), // Unforgiven
    "mood-feel-good" to picture("xHDynIimfsgj0ZOs0j5ma8v1vmM", "tt2278388", 0xFFB24A12, 0xFFFF9D3C, focus = 0.47f), // The Grand Budapest Hotel
    "mood-edge" to picture("oVD3ClJBoomSQHtnJPAlMfes8YD", "tt3890160", 0xFF180B33, 0xFF6A1FB0, focus = 0.75f), // Baby Driver
    "mood-mind" to picture("8ZTVqvKDQ8emSGUEMjsS4yHAwrp", "tt1375666", 0xFF0A2540, 0xFF0F7C8A, focus = 0.52f), // Inception
    "mood-date" to picture("d7BzfMl7vtNAtXIBmS8oWzo5pVe", "tt1570728", 0xFF3D0C2E, 0xFFB3305F, focus = 0.4f), // Crazy, Stupid, Love.
    "mood-scare" to picture("roYyPiQDQKmIKUEhO912693tSja", "tt6644200", 0xFF050608, 0xFF25303A, focus = 0.3f), // A Quiet Place
    "mood-epic" to picture("vL5LR6WdxWPjLPFRLe133jXWsh5", "tt0499549", 0xFF1C2350, 0xFF6C5BB5, focus = 0.45f), // Avatar
    "mood-cry" to picture("rzdPqYx7Um4FUZeD8wpXqjAUcEm", "tt0120338", 0xFF10233F, 0xFF3C6796), // Titanic
    "mood-true" to picture("2BNKxbq4muNcwTjSDNCYnvr1dM8", "tt1285016", 0xFF33241A, 0xFF8A6546, focus = 0.45f), // The Social Network
    "decade-2020" to picture("ctMserH8g2SeOAnCw5gFjdQF8mo", "tt1517268", 0xFF111133, 0xFF5B4BFF, focus = 0.7f), // Barbie
    "decade-2010" to picture("8yACFuo4OaIiKr9hHFlmPcGalKx", "tt1392190", 0xFF0C2B45, 0xFF1E88C9), // Mad Max: Fury Road
    "decade-2000" to picture("3ZVEtQxVPpEp5LNpAULDcxadTU3", "tt0172495", 0xFF1D2A35, 0xFF5E8296, focus = 0.75f), // Gladiator
    "decade-1990" to picture("suaEOtk1N1sgg2MTM7oZd2cfVp3", "tt0110912", 0xFF07403F, 0xFF12A08E), // Pulp Fiction
    "decade-1980" to picture("9Kg322bGsEbmp94LjCCVGz3cpNw", "tt0083866", 0xFF1E0A4A, 0xFFC02BA5, focus = 0.53f), // E.T. the Extra-Terrestrial
    "decade-1970" to picture("kK9v1wclQxug6ZUJucD4DTaHgVF", "tt0075148", 0xFF4A1E0A, 0xFFC4561C, focus = 0.36f), // Rocky
    "decade-classics" to picture("n0MyuZW9WJBGCYhzhfCI3d4zlRo", "tt0046250", 0xFF161616, 0xFF5B5750, focus = 0.62f), // Roman Holiday
    "studio-420" to picture("cyecB7godJ6kNHGONFjUyVN9OX5", "tt0371746", 0xFF4B0A0E, 0xFFC2202B, focus = 0.72f, logo = "hUzeosd33nzE5MCNsZxCGEKTXaQ"), // Iron Man
    "studio-3" to picture("h3uqFk7sZRJvLZDdLiFB9qwbL07", "tt0266543", 0xFF0C3C66, 0xFF3C95D6, focus = 0.55f, logo = "1TjvGVDMYsj6JBxOAkUHpPEwLf7"), // Finding Nemo
    "studio-41077" to picture("ss0Os3uWJfQAENILHZUdX8Tt1OC", "tt6710474", 0xFF101010, 0xFF4A4A4A, logo = "1ZXsGaFPgrgS6ZZGS37AqD5uU12"), // Everything Everywhere All at Once
    "studio-10342" to picture("Ab8mkHmkYADjU7wQiOkia9BzGvS", "tt0245429", 0xFF1E4D3A, 0xFF62A86F, logo = "uFuxPEZRUcBTEiYIxjHJq62Vr77"), // Spirited Away
    "studio-174" to picture("hO7KbdvGOtDdeg0W4Y5nKEHeDDh", "tt7286456", 0xFF0F2352, 0xFF33599F, focus = 0.55f, logo = "zhD3hhtKB5qyv7ZeL4uLpNxgMVU", keepsColours = true), // Joker
    "studio-2" to picture("yDaMQbBfyGzGWKxUsPMxzWVuJlY", "tt0110357", 0xFF121C56, 0xFF4458C0, focus = 0.4f, logo = "wdrCwmRnLFJhEoH8GSfymY85KHT"), // The Lion King
    "studio-33" to picture("xgU3KkqiME9pGe5gGCNpUYkoSWg", "tt0073195", 0xFF07142B, 0xFF1F5B8F, logo = "3wwjVpkZtnog6lSKzWDjvw2Yi00"), // Jaws
    "studio-1" to picture("aJCtkxLLzkk1pECehVjKHA2lBgw", "tt0080684", 0xFF0D2016, 0xFF2E6E47, logo = "tlVSws0RvvtPBwViUyOFAO0vcQS"), // The Empire Strikes Back
    "network-49" to picture("suopoADq0k8YZr4dQXcU6pToj6s", "tt0944947", 0xFF17101F, 0xFF4F3A6B, logo = "tuomPhY2UtuPTqqFnKMVHvSb724"), // Game of Thrones
    "network-213" to picture("56v2KjBlU4XaOv9rVYEQypROD7P", "tt4574334", 0xFF1C0507, 0xFF97121B, focus = 0.42f, logo = "wwemzKWzjKYJFfCeiB57q3r4Bcm"), // Stranger Things
    "network-2552" to picture("ixgFmf1X59PUZam2qbAfskx2gQr", "tt11280740", 0xFF1B1D22, 0xFF59606E, focus = 0.52f, logo = "4KAy34EHvRM25Ih8wb82AuGU7zJ"), // Severance
    "franchise-10" to picture("zqkmTXzjkAgXmEWLRsY4UpTWCeo", "tt0076759", 0xFF07070F, 0xFF2B2F63, focus = 0.78f), // Star Wars
    "franchise-119" to picture("x2RS3uTcsJJ9IfjNPcgDmukoEcQ", "tt0120737", 0xFF1D2413, 0xFF66743A, focus = 0.45f), // The Lord of the Rings: The Fellowship of the Ring
    "franchise-1241" to picture("obKmfNexgL4ZP5cAmzdL4KbHHYX", "tt0304141", 0xFF1A1236, 0xFF5A3C78, focus = 0.45f), // Harry Potter and the Prisoner of Azkaban
    "franchise-726871" to picture("jYEW5xZkZk2WTrdbMGAPFuBqbDc", "tt1160419", 0xFF6A2F12, 0xFFD98440), // Dune
    "franchise-86311" to picture("9BBTo63ANSmhC4e6r62OJFuK2GL", "tt0848228", 0xFF14204A, 0xFF5146A8), // The Avengers
    "franchise-263" to picture("nMKdUUepR0i5zn0y1T4CsSB5chy", "tt0468569", 0xFF0A0E16, 0xFF27405F, focus = 0.64f), // The Dark Knight
    "franchise-2344" to picture("pxK1iK6anS6erGg4QePmMKbB1E7", "tt0234215", 0xFF020D07, 0xFF0E5A33), // The Matrix Reloaded
    "franchise-328" to picture("79bJL9ydAMYVltuNTt4VhxORqIz", "tt0107290", 0xFF1E2A10, 0xFF557A2B, focus = 0.64f), // Jurassic Park
    "franchise-645" to picture("hoQhlAskVNgLQhArnH7reWP4pUp", "tt1074638", 0xFF101114, 0xFF444A55, focus = 0.24f), // Skyfall
    "franchise-404609" to picture("7dzngS8pLkGJpyeskCFcjPO9qLF", "tt2911666", 0xFF12081F, 0xFF7A1E78), // John Wick
    "franchise-87359" to picture("aw4FOsWr2FY373nKSxbpNi3fz4F", "tt4912910", 0xFF3B0C0A, 0xFFB5321C, focus = 0.55f), // Mission: Impossible - Fallout
    "franchise-9485" to picture("lvSxooYCRuF3S2kHWXYTrcOtYco", "tt1596343", 0xFF0B1530, 0xFF1C4FA8), // Fast Five
    "franchise-84" to picture("f3XrGXd34Ru7o39LUwWvk5igEV7", "tt0082971", 0xFF3E2410, 0xFF9C6428, focus = 0.45f), // Raiders of the Lost Ark
    "franchise-264" to picture("5bzPWQ2dFUl2aZKkp7ILJVVkRed", "tt0088763", 0xFF1A0E44, 0xFF5B35C9, focus = 0.63f), // Back to the Future
    "franchise-8091" to picture("AmR3JG1VQVxU8TfAvljUhfSFUOx", "tt0078748", 0xFF050A08, 0xFF1F3B30), // Alien
    "franchise-10194" to picture("3Rfvhy1Nl6sSGJwyjb0QiZzZYlB", "tt0114709", 0xFF2A74B8, 0xFF6DB9EC, focus = 0.57f), // Toy Story
    "studio-521" to picture("59vDC1BuEQvti24OMr0ZvtAK6R1", "tt0892769", 0xFF1E2F38, 0xFF678C9E, focus = 0.45f, logo = "3BPX5VGBov8SDqTV7wC1L1xShAS"), // How to Train Your Dragon
    "network-1024" to picture("czffzEgaBko4mXW84B1J1EnQBzo", "tt1190634", 0xFF1A2138, 0xFF5C6B9E, focus = 0.45f, logo = "w7HfLNm9CWwRmAMU58udl2L7We7"), // The Boys
    "network-2739" to picture("kCGwvjpqM1owt9kI4pkYPJWJLvc", "tt9253284", 0xFF38291D, 0xFF9E7E64, focus = 0.52f, logo = "1edZOYAfoyZyZ3rklNSiUpXX30Q"), // Andor
    "studio-4" to picture("qdIMHd4sEfJSckfVJfKQvisL02a", "tt0109830", 0xFF202D38, 0xFF6E889E, logo = "fycMZt242LVjagMByZOLUGbCvv3"), // Forrest Gump
    "studio-5" to picture("c6yfABGVKuB5cjoOwdX4AJMlzUz", "tt0087332", 0xFF2A3824, 0xFF839E77, logo = "71BqEFAF4V3qjjMPCpLuyJFB9A"), // Ghostbusters
    "studio-25" to picture("rwcPe582tfTSVLwQzbO25InW3Hi", "tt0477347", 0xFF38210A, 0xFF9E672F, focus = 0.55f, logo = "h0rjX5vjW5r8yEnUBStFarjcLT4"), // Night at the Museum
    "network-453" to picture("wHNwlE6ftEpgjVbdhLXOtv1hLs0", "tt14452776", 0xFF38211C, 0xFF9E6E62, logo = "pqUTCleNUiTLAVlelGxUgWn1ELh", keepsColours = true), // The Bear
    "network-174" to picture("hPea3Qy5Gd6z4kJLUruBbwAH8Rm", "tt3032476", 0xFF2A381D, 0xFF819E64, focus = 0.52f, logo = "alqLicR1ZMHMaZGP3xRQxn9sq7p"), // Better Call Saul
    "studio-923" to picture("ig7qUy7drkEFZNCK7gi0hMn1WMN", "tt1663662", 0xFF383118, 0xFF9E8E56, logo = "5UQsZrfbfG2dYJbx8DxfoTr2Bvu"), // Pacific Rim
    "studio-3172" to picture("o8dPH0ZSIyyViP6rjRX1djwCUwI", "tt5052448", 0xFF20381D, 0xFF6B9E65, focus = 0.78f, logo = "rzKluDcRkIwHZK2pHsiT667A2Kw"), // Get Out
    "network-3353" to picture("enVrO8TRkdT8dmYXTfI4sEjR5Kp", "tt24053860", 0xFF380908, 0xFF9E2928, logo = "gIAcGTjKKr0KOHL5s4O36roJ8p7"), // The Day of the Jackal
    "studio-12" to picture("i5H7zusQGsysGQ8i6P361Vnr0n2", "tt0114369", 0xFF381A11, 0xFF9E5842, focus = 0.55f, logo = "2ycs64eqV5rqKYHyQK0GVoKGvfX"), // Se7en
    "studio-14" to picture("k9Ps0EsrTnqbQ4oTTWx628BQ2TW", "tt0266697", 0xFF382727, 0xFF9E8282, focus = 0.62f, logo = "m6AHu84oZQxvq7n1rsvMNJIAsMu"), // Kill Bill: Vol. 1
    "franchise-748" to picture("6RZZNx2irPBou7JyFGwOIoioPYK", "tt1877832", 0xFF382922, 0xFF9E8072), // X-Men: Days of Future Past
    "franchise-556" to picture("8HMHE8VpkWOTmkm3c9QyEL6h1cP", "tt0316654", 0xFF38121A, 0xFF9E4659, focus = 0.55f), // Spider-Man 2
    "franchise-295" to picture("vv5a8u6e40kyH0Hp6HuamAgzRai", "tt0383574", 0xFF383527, 0xFF9E9982, focus = 0.48f), // Pirates of the Caribbean: Dead Man's Chest
    "franchise-131635" to picture("dIi0De3LzEVSQHEUlh0Q2zUpmeW", "tt1951264", 0xFF381108, 0xFF9E3E2B, focus = 0.45f), // The Hunger Games: Catching Fire
    "franchise-173710" to picture("ulMscezy9YX0bhknvJbZoUgQxO5", "tt3450958", 0xFF382D25, 0xFF9E8A7C, focus = 0.65f), // War for the Planet of the Apes
    "franchise-535313" to picture("inJjDhCjfhh3RtrJWBmmDqeuSYC", "tt5034838", 0xFF382209, 0xFF9E682C, focus = 0.55f), // Godzilla vs. Kong
    "franchise-528" to picture("xKb6mtdfI5Qsggc44Hr9CCUDvaj", "tt0103064", 0xFF383527, 0xFF9E9A81, focus = 0.6f), // Terminator 2: Judgment Day
    "franchise-230" to picture("kGzFbGhp99zva6oZODW5atUtnqi", "tt0071562", 0xFF382A23, 0xFF9E8374), // The Godfather Part II
    "franchise-1575" to picture("ufUdEHvs31M8yw3HMFjhTaVJIVp", "tt0089927", 0xFF381E13, 0xFF9E624A), // Rocky IV
    "franchise-31562" to picture("vvlpIJOoEqkFkvHctmd5DbMAkTa", "tt0258463", 0xFF083829, 0xFF289E79, focus = 0.62f), // The Bourne Identity
    "franchise-2150" to picture("sRvXNDItGlWCqtO3j6wks52FmbD", "tt0126029", 0xFF38341E, 0xFF9E9567, focus = 0.55f), // Shrek
    "franchise-86066" to picture("euCnMxNRlHNxA4f9BMnWbmxPOse", "tt1323594", 0xFF0C2438, 0xFF346D9E), // Despicable Me
    "franchise-89137" to picture("sKTFNMsuSgyAcwbD0xXVUXvvbY", "tt1646971", 0xFF363820, 0xFF9B9E6D, focus = 0.6f), // How to Train Your Dragon 2
    "franchise-386382" to picture("fydUcbkqLyESCFa9U5XKqi8dIVj", "tt2294629", 0xFF081838, 0xFF284E9E, focus = 0.45f), // Frozen
    "franchise-8354" to picture("a9ykRAWtQnI3SsZDfh8sCJo5cWI", "tt0268380", 0xFF383023, 0xFF9E8E76), // Ice Age
    "franchise-77816" to picture("vndouqEyQqpvvk0FwIlkfceblrh", "tt0441773", 0xFF383821, 0xFF9E9E6F, focus = 0.62f), // Kung Fu Panda
    "franchise-87118" to picture("sd4xN5xi8tKRPrJOWwNiZEile7f", "tt0317219", 0xFF381F14, 0xFF9E654C, focus = 0.45f), // Cars
    "franchise-121938" to picture("xyXmtuvsoM5J3yNad0nvcetpBdY", "tt0903624", 0xFF382411, 0xFF9E7043), // The Hobbit: An Unexpected Journey
    "franchise-8650" to picture("77P56ZcL8M9Cw7FIptMIGjhNJoj", "tt0418279", 0xFF381B0C, 0xFF9E5835), // Transformers
    "franchise-399" to picture("YL3GPOiDcNraIJOVDCZsoOBoDy", "tt0093773", 0xFF1D382E, 0xFF649E88), // Predator
    "franchise-313086" to picture("4mfFtlGeInPrQVm1hpv7th02yjx", "tt3065204", 0xFF203638, 0xFF6E999E, focus = 0.55f), // The Conjuring 2
    "franchise-2602" to picture("4PPC7fKClu0u7NTbo5xgV4vb5VD", "tt0117571", 0xFF382117, 0xFF9E6A55, focus = 0.15f), // Scream
    "franchise-33514" to picture("mfFhgR9ILPWbYtvbdyAGUo6fbpT", "tt1099212", 0xFF382735, 0xFF9E829A, focus = 0.35f), // Twilight
    "best-films" to picture("qUq3QTr2KLvGIcN0GaaaYx9bbyH", "tt0073486", 0xFF382A22, 0xFF9E8274, focus = 0.4f), // One Flew Over the Cuckoo's Nest
    "best-series" to picture("3URK0z9PzpVNJrGE7XOuyy6KFzk", "tt7366338", 0xFF273831, 0xFF819E92, focus = 0.65f), // Chernobyl
    "best-hidden" to picture("mvUAo9ACgmLpS4Ofc2IwD4n7WCt", "tt1182345", 0xFF082C38, 0xFF28819E), // Moon
    "best-classics" to picture("qqHQsStV6exghCM7zbObuYBiYxw", "tt0050083", 0xFF382727, 0xFF9E8282, focus = 0.55f), // 12 Angry Men
    "best-animation" to picture("fK5ssgvtI43z19FoWigdlqgpLRE", "tt0910970", 0xFF0D2838, 0xFF39799E, focus = 0.65f), // WALL·E
    "best-documentary" to picture("2Nwbv0hrN8sThLvgooShcPqmFrO", "tt2395695", 0xFF382C0C, 0xFF9E8135, focus = 0.42f), // Cosmos
    "story-heist" to picture("boI3myFhWBvQcru4zZ15aJ0u3CX", "tt0240772", 0xFF382923, 0xFF9E8077, focus = 0.55f), // Ocean's Eleven
    "story-time-travel" to picture("4V1yIoAKPMRQwGBaSses8Bp2nsi", "tt1631867", 0xFF273738, 0xFF829C9E, focus = 0.65f), // Edge of Tomorrow
    "story-superhero" to picture("uLtVbjvS1O7gXL8lUOwsFOH4man", "tt2015381", 0xFF0D2038, 0xFF39659E), // Guardians of the Galaxy
    "story-spy" to picture("6ZwscHN0bSIueTVTo6mlTGUUP90", "tt1340800", 0xFF092A38, 0xFF2D7C9E, focus = 0.55f), // Tinker Tailor Soldier Spy
    "story-killer" to picture("cYU5msaAPbHRZ3Qm4Y36Fz8wkqX", "tt0443706", 0xFF183837, 0xFF569E9B), // Zodiac
    "story-ai" to picture("uqOuJ50EtTj7kkDIXP8LCg7G45D", "tt0470752", 0xFF383427, 0xFF9E9782, focus = 0.48f), // Ex Machina
    "story-dystopia" to picture("uKbX1ha7KWyTecvpPpRCB3iFfj3", "tt1856101", 0xFF082E38, 0xFF28859E, focus = 0.62f), // Blade Runner 2049
    "story-invasion" to picture("5B14ls1dftgOyTSRdzV9EPCa5pR", "tt2543164", 0xFF38371E, 0xFF9E9B67, focus = 0.62f), // Arrival
    "story-zombie" to picture("kg2FOT2Oe5PSCgs3L4vLel6B7ck", "tt0816711", 0xFF383127, 0xFF9E9382, focus = 0.6f), // World War Z
    "story-vampire" to picture("3fChciF2G1wXHsyTfJD9y7uN6Il", "tt0110148", 0xFF382616, 0xFF9E7550, focus = 0.35f), // Interview with the Vampire
    "story-survival" to picture("ioqaIhJSkwa9DGRHGtOOUTiGRs2", "tt0162222", 0xFF382814, 0xFF9E7A4A, focus = 0.42f), // Cast Away
    "story-martial" to picture("ylZ06kRUF2JKkrCG2E3qn5D9w8L", "tt0190332", 0xFF381A08, 0xFF9E5328), // Crouching Tiger, Hidden Dragon
    "story-whodunit" to picture("2J283YNxKhxAqHeVegUJ5mzLfGb", "tt3402236", 0xFF142538, 0xFF4C739E), // Murder on the Orient Express
    "story-musical" to picture("lrNKm3HNvGdZoAfiBKu7b04FLHN", "tt1485796", 0xFF081F38, 0xFF28619E, focus = 0.55f), // The Greatest Showman
    "story-game" to picture("stmYfCUGd8Iy6kAMBr6AmWqx8Bq", "tt3794354", 0xFF162238, 0xFF526B9E), // Sonic the Hedgehog
    "story-road" to picture("4YzGG8IPduUQRVnQ0vN5laHA1rH", "tt0449059", 0xFF382B08, 0xFF9E7D28, focus = 0.6f), // Little Miss Sunshine
    "world-ko" to picture("aKISIT8ir0UhHD4yRHDzpK4b6yS", "tt5700672", 0xFF273138, 0xFF82929E, focus = 0.45f), // Train to Busan
    "world-ja" to picture("qvZ91FwMq6O47VViAr8vZNQz3WI", "tt0047478", 0xFF272F38, 0xFF828E9E, focus = 0.4f), // Seven Samurai
    "world-gb" to picture("e9GbzPawXDFvLwSseCXpHkbCyAP", "tt0117951", 0xFF382319, 0xFF9E6F5A, focus = 0.45f), // Trainspotting
    "world-hi" to picture("u7kuUaySqXBVAtqEl9vkTkAzHV9", "tt1187043", 0xFF382F1A, 0xFF9E8A5C, focus = 0.45f), // 3 Idiots
    "world-fr" to picture("9TEUJy5aRP7LaM1LKTfcxVK34JK", "tt0211915", 0xFF08381B, 0xFF289E57, focus = 0.6f), // Amélie
    "world-es" to picture("6hA8eN37Ky8C6X6uJwKsBNTuj4t", "tt0441909", 0xFF382D1C, 0xFF9E8661, focus = 0.65f), // Volver
    "world-it" to picture("gavyCu1UaTaTNPsVaGXT6pe5u24", "tt0118799", 0xFF2A3820, 0xFF819E6D, focus = 0.65f), // Life Is Beautiful
    "world-de" to picture("3mxteiwtcCPjbYKlyC0WxY1G9J3", "tt0405094", 0xFF383827, 0xFF9E9E81, focus = 0.35f), // The Lives of Others
    "world-nordic" to picture("a2pPepVPtKY7E4XEkT7W3ZxUOY5", "tt10288566", 0xFF333822, 0xFF949E73, focus = 0.55f), // Another Round
    "world-el" to picture("98OOSRzIpH3AbRllrCgHfYLrQMw", "tt1379182", 0xFF382211, 0xFF9E6942, focus = 0.55f), // Dogtooth
    "world-tr" to picture("4YbHir4Ka4kG7WOdh0anXv1iT8s", "tt10431500", 0xFF383824, 0xFF9D9E79, focus = 0.55f), // Miracle in Cell No. 7
    "world-zh" to picture("jDz6RYN3nKYtlo7J9IMvGoJit7B", "tt0299977", 0xFF382008, 0xFF9E6128), // Hero
    "world-br" to picture("5p3aTxtUtZHCHwYsuycutmxIhND", "tt0317248", 0xFF382A25, 0xFF9E857C, focus = 0.45f), // City of God
    "world-mx" to picture("zl9uqCl5iUSb50sTk2BPzw6bJnU", "tt6155172", 0xFF382727, 0xFF9E8282), // Roma
    "time-short" to picture("lhsrT0SbPaqmBMHLd5N83j8XAFy", "tt0130827", 0xFF38241E, 0xFF9E7466, focus = 0.2f), // Run Lola Run
    "time-quick" to picture("wyspZaGs7CXceV3Ct7NJhcKNDkn", "tt2467372", 0xFF382025, 0xFF9E6D77), // Brooklyn Nine-Nine
    "time-mini" to picture("2yDV0xLyqW88dn5qE7YCRnoYmfy", "tt0185906", 0xFF382827, 0xFF9E8382), // Band of Brothers
    "time-long" to picture("mx2jS5Kaa5rmaldEFzKeKpDN9Q2", "tt0056172", 0xFF192238, 0xFF596E9E, focus = 0.55f), // Lawrence of Arabia
    "director-525" to picture("ddIkmH3TpR6XSc47jj0BrGK5Rbz", "tt5013056", 0xFF1F2E38, 0xFF6A8A9E), // Dunkirk
    "director-488" to picture("yBCekmb7vK70xUhtsRQBcTu65sB", "tt0075860", 0xFF1E1A38, 0xFF645D9E), // Close Encounters of the Third Kind
    "director-138" to picture("5Lbm0gpFDRAPIV1Cth6ln9iL1ou", "tt1853728", 0xFF382737, 0xFF9E829C, focus = 0.52f), // Django Unchained
    "director-1032" to picture("6aoyUbvu0419XLKLIMoH0TkEicH", "tt0075314", 0xFF380F08, 0xFF9E3728, focus = 0.62f), // Taxi Driver
    "director-137427" to picture("4NdAMnBwSAaSsUjoXkcU5aW28RF", "tt3397884", 0xFF383227, 0xFF9E9382, focus = 0.55f), // Sicario
    "director-7467" to picture("hZkgoQYus5vegHoetLkCJzb17zJ", "tt0137523", 0xFF213818, 0xFF6B9E56, focus = 0.3f), // Fight Club
    "director-608" to picture("nv5wwZou159v5OC61i4ElR7OqyY", "tt0347149", 0xFF0A2238, 0xFF30699E, focus = 0.52f), // Howl's Moving Castle
    "director-2636" to picture("zGs5tZOlvc9cprdcU6kDOVNpujf", "tt0047396", 0xFF383821, 0xFF9E9E71), // Rear Window
    "director-240" to picture("w5IDXtifKntw0ajv2co7jFlTQDM", "tt0062622", 0xFF38231B, 0xFF9E705F), // 2001: A Space Odyssey
    "director-578" to picture("eIi3klFf7mp3oL5EEF4mLIDs26r", "tt0083658", 0xFF252138, 0xFF77709E, focus = 0.62f), // Blade Runner
    "director-2710" to picture("jMBpJFRtrtIXymer93XLavPwI3P", "tt0090605", 0xFF202338, 0xFF6E739E, focus = 0.55f), // Aliens
    "director-5655" to picture("bsYv9IFIGfpAV0oUbe7YTiyxhox", "tt1748122", 0xFF38331E, 0xFF9E9367), // Moonrise Kingdom
    "director-45400" to picture("lqxxwTRk0l7CubY6JkJdhnwJEkn", "tt3281548", 0xFF382715, 0xFF9E764E), // Little Women
    "director-21684" to picture("55vkNtb83bSwbdWrQTVZTGLBcLx", "tt1706620", 0xFF383227, 0xFF9E9482, focus = 0.55f), // Snowpiercer
    "director-510" to picture("3Nn5BOM1EVw1IYrv6MsbOS6N1Ol", "tt0099487", 0xFF081738, 0xFF284C9E, focus = 0.75f), // Edward Scissorhands
    "director-1223" to picture("nevS6wjzCxZESvmjJZqdyZ3RNQ6", "tt0118715", 0xFF381A10, 0xFF9E573F, focus = 0.62f), // The Big Lebowski
    "star-31" to picture("bdD39MpSVhKjxarTxLSfX6baoMP", "tt0120815", 0xFF2F3827, 0xFF8E9E82), // Saving Private Ryan
    "star-6193" to picture("63y4XSVTZ7mRzAzkqwi3o0ajDZZ", "tt0993846", 0xFF38281A, 0xFF9E7A5B), // The Wolf of Wall Street
    "star-1245" to picture("ozVwXlfxqNsariipatGwa5px3Pm", "tt2872732", 0xFF38272A, 0xFF9E8287), // Lucy
    "star-500" to picture("AaV1YIdWKnjAIAOe8UUKBFm327v", "tt1745960", 0xFF382910, 0xFF9E7A41, focus = 0.6f), // Top Gun: Maverick
    "star-5064" to picture("CpLAfXgSNeNRRbRzPrTuzKmIHO", "tt0458352", 0xFF381715, 0xFF9E534E, focus = 0.25f), // The Devil Wears Prada
    "star-5292" to picture("wHytVsfAZsVDAcABd6iQGmE2j29", "tt0455944", 0xFF272F38, 0xFF828F9E, focus = 0.62f), // The Equalizer
    "star-287" to picture("qZitv5zrSXfJafGThxmvbvTsuu5", "tt0332452", 0xFF382C14, 0xFF9E834B), // Troy
    "star-54693" to picture("6MKr3KgOLmzOP6MSuZERO41Lpkt", "tt3228774", 0xFF382E27, 0xFF9E8D82, focus = 0.52f), // Cruella
    "star-192" to picture("kXfqcdQKsToO0OUXHcrrNCHDBzO", "tt0111161", 0xFF382738, 0xFF9E829E, focus = 0.55f), // The Shawshank Redemption
    "star-6384" to picture("tIG8FwHRiHLOlWJdizp2oxdkSL2", "tt0360486", 0xFF1A2838, 0xFF5D7B9E, focus = 0.48f), // Constantine
    "star-524" to picture("qxTw8OKJLRX1Xb5nR5CcIDnLKoq", "tt0947798", 0xFF38261E, 0xFF9E7866, focus = 0.62f), // Black Swan
    "star-1158" to picture("cCvp5Sni75agCtyJkNOMapORUQV", "tt0086250", 0xFF382F1F, 0xFF9E8C6B, focus = 0.52f), // Scarface
    "star-380" to picture("X7zKxmyrVmYCfcyvDgVLH8iNzA", "tt0113277", 0xFF082138, 0xFF28639E, focus = 0.62f), // Heat
    "star-112" to picture("fwhN9a0oRZvzc2tDuu5BZ59MOPz", "tt14444726", 0xFF382615, 0xFF9E744D, focus = 0.35f), // TÁR
    "star-30614" to picture("uslmOwQpdRRUwr6AmBP6JdzeHjS", "tt0780504", 0xFF201038, 0xFF65419E, focus = 0.6f), // Drive
    "star-234352" to picture("dUtZYAMoTSZ8GYrB0AIYsMe0LvN", "tt5580036", 0xFF382A27, 0xFF9E8682, focus = 0.55f), // I, Tonya
    "star-505710" to picture("uhUO7vQQKvCTfQWubOt5MAKokbL", "tt15239678", 0xFF381708, 0xFF9E4D29, focus = 0.55f), // Dune: Part Two
    "star-1373737" to picture("aAM3cQmYGjjLQ24m0F0RWfjKQ57", "tt8772262", 0xFF0C3823, 0xFF359E6B, focus = 0.15f), // Midsommar
    "anime-series" to picture("rqbCbjB19amtOtFQbb3K2lgm2zv", "tt2560140", 0xFF142738, 0xFF4B779E), // Attack on Titan
    "anime-films" to picture("fK40VGYIm7hmKrLJ26fgPQU0qRG", "tt0094625", 0xFF382614, 0xFF9E744C), // Akira
    "anime-action" to picture("5DUMPBSnHOZsbBv81GFXZXvDpo6", "tt13616990", 0xFF272638, 0xFF807F9E, focus = 0.55f), // Chainsaw Man
    "anime-fantasy" to picture("gl0jzn4BupSbL2qMVeqrjKkF9Js", "tt0119698", 0xFF1B3835, 0xFF5F9E97, focus = 0.45f), // Princess Mononoke
    "anime-scifi" to picture("jP8EBGemoBTZbZGl0mGMsdupByR", "tt0113568", 0xFF141F38, 0xFF4D669E, focus = 0.4f), // Ghost in the Shell
    "anime-romance" to picture("dIWwZW7dJJtqC6CgWzYkNVKIUm8", "tt5311514", 0xFF203438, 0xFF6E969E), // Your Name.
    "anime-comedy" to picture("c2bUvZG7uwdM4AmH0wT8HXXKeBg", "tt26684398", 0xFF233826, 0xFF759E7B, focus = 0.55f), // Spy x Family Code: White
    "live-mine" to picture("aCHn2TXYJfzPXQKA6r9mKPbMlUB", "tt0120382", 0xFF382617, 0xFF9E7555), // The Truman Show
    "live-sport" to picture("ydmZIafp66mHABs3QJDwvjRgZfE", "tt1950186", 0xFF38272D, 0xFF9E828B, focus = 0.78f), // Ford v Ferrari
    "live-news" to picture("5iHPV6M6aPKxXv3w8LTxsD6Zeot", "tt0357413", 0xFF370F38, 0xFF9C3F9E), // Anchorman
    "live-films" to picture("zoVeIgKzGJzpdG6Gwnr7iOYfIMU", "tt0095765", 0xFF382319, 0xFF9E7058, focus = 0.72f), // Cinema Paradiso
    "live-shows" to picture("l0qVZIpXtIo7km9u5Yqh0nKPOr5", "tt0108778", 0xFF38271C, 0xFF9E7963, focus = 0.55f), // Friends
    "live-kids" to picture("c7xTZ9EA6GpH72xJC5s0x0KKR1a", "tt2293640", 0xFF172638, 0xFF52759E), // Minions
    "live-documentary" to picture("sW7VOrkHKYIeV9PaYc5IqGU2XK8", "tt12888462", 0xFF083833, 0xFF289E90, focus = 0.62f), // My Octopus Teacher
    "live-music" to picture("dcvbs8z0GEXslC1kCT77x19XDeR", "tt1727824", 0xFF382608, 0xFF9E7228, focus = 0.42f), // Bohemian Rhapsody
    "live-country" to picture("8hSjOHRY4OUEpqxszYbMdem8z9C", "tt0359950", 0xFF182F38, 0xFF578A9E, focus = 0.45f), // The Secret Life of Walter Mitty
)
