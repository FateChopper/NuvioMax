package com.nuvio.app.features.livetv

import androidx.compose.ui.graphics.Color
import com.nuvio.app.features.collection.builtin.FolderPicture

/** A still from a film about each sport, as every other collection has one. The TV and computer apps have the same in `covers.rs`. */
internal val LiveSportPictures: Map<LiveSportKind, FolderPicture> = mapOf(
    LiveSportKind.AmericanFootball to picture("lqASDYSyYMgC1gYY7VHqK9Tnv0I", "tt0146838", 18f, 0.35f), // Any Given Sunday
    LiveSportKind.Football to picture("sFJMkNc3uOpZ5JG2EA9NWvzWzGG", "tt1226271", 145f, 0.4f), // The Damned United
    LiveSportKind.Basketball to picture("n4CvA50GBtIPrSqCl8nMNZCliYI", "tt0393162", 28f, 0.65f), // Coach Carter
    LiveSportKind.Tennis to picture("led6mPvEAMsF5fpJUqiUy07ZPty", "tt5727282", 72f, 0.55f), // Borg vs McEnroe
    LiveSportKind.Motorsport to picture("96etD6qTLBfoGYZsLb9AAcSETjE", "tt0060472", 0f, 0.6f), // Grand Prix
    LiveSportKind.Baseball to picture("eyjWwMOgkq4nh0wMtyW8XPJ749H", "tt0453562", 215f, 0.5f), // 42
    LiveSportKind.IceHockey to picture("ph1TNGpHcyeZFZH7hbLqQ3oISXx", "tt1456635", 198f, 0.5f), // Goon
    LiveSportKind.Cricket to picture("h2mMP0V8HSbVKYgCWZlhGRtL3aP", "tt7518786", 95f, 0.4f), // 83
    LiveSportKind.Rugby to picture("g7j2tg39BDrkjbPhfo637oCaq60", "tt1057500", 160f, 0.68f), // Invictus
    LiveSportKind.Golf to picture("nCzfXkipK6LCg9JAPkrYw2QA0GO", "tt0388980", 120f, 0.55f), // The Greatest Game Ever Played
    LiveSportKind.Fighting to picture("9il7qNbeYnPMYlutsVYDsj4hRyb", "tt6343314", 350f, 0.35f), // Creed II
    LiveSportKind.Cycling to picture("fOfLYvd2BTKsOzbC3cz8ZpjDdFa", "tt0078902", 48f, 0.7f), // Breaking Away
    LiveSportKind.Athletics to picture("rF5o00SF2OnISy69FKWaNX9BSI6", "tt3499096", 12f, 0.65f), // Race
    LiveSportKind.Handball to picture("lg4cPCracmm5GKTGo0CK1HG36vZ", "tt1232162", 265f, 0.5f), // Forever the Moment
    LiveSportKind.Volleyball to picture("sxj8EsehEt295QcqoF7g6VzX36p", "tt5427194", 235f, 0.45f), // The Miracle Season
    LiveSportKind.WinterSports to picture("a8Gsjp2GZ8NVvSg0BmkBDOv7Kz1", "tt1083452", 205f, 0.8f), // Eddie the Eagle
    LiveSportKind.HorseRacing to picture("9mxDXwoNLLX1SOeq2uiqEfGg4sN", "tt0329575", 38f, 0.35f), // Seabiscuit
    LiveSportKind.Darts to picture("hhCp6ZLDjS5wUHkGg7k3VGvH3Xm", "tt0090863", 320f, 0.4f), // The Color of Money
    LiveSportKind.Other to picture("qgPYU8xDYiZPKapK0sOvfIEKRtH", "tt0082158", 250f, 0.5f), // Chariots of Fire
)

/** [hue] is the colour of the grass, the hall, the clay or the ice, for as long as the picture isn't there. */
private fun picture(backdrop: String, title: String, hue: Float, focus: Float) = FolderPicture(
    backdrop, title, deep = Color.hsl((hue + 18f) % 360f, 0.62f, 0.13f), mid = Color.hsl(hue, 0.58f, 0.36f), focus, logo = null, keepsColours = false,
)
