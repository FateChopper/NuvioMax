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
)
