package com.nuvio.app.features.themestore

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.icons.IconSet
import com.nuvio.app.foldable.glass.FoldAmbienceLight
import com.nuvio.app.foldable.motion.Movement
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.skin_group_consoles
import nuvio.composeapp.generated.resources.skin_group_devices
import nuvio.composeapp.generated.resources.skin_group_nuvio
import nuvio.composeapp.generated.resources.skin_group_streaming
import org.jetbrains.compose.resources.StringResource

/** The colours of one version of a skin. Text colours keep 4.5:1 on [background], [surface] and [card] (SkinContrastTest). */
@Immutable
internal data class SkinPalette(
    val name: String,
    val background: Color,
    val surface: Color,
    val card: Color,
    val ink: Color,
    val inkSoft: Color,
    val accent: Color,
    val onAccent: Color,
    val accentAlt: Color,
    val border: Color,
    /** The far end of a page's background gradient. */
    val backgroundEnd: Color = background,
    val light: Boolean = false,
)

internal enum class SkinTypeface { App, Glass, Rounded, Plain, Condensed, Source, Commissioner }

/** Where a skin's navigation goes in the window. */
internal enum class SkinNavigationPlace { FloatingBottom, Bottom, Top, Start }

/**
 * How a skin moves between tabs: its place on a [narrow] and on a [wide] page, and how [high] a bar at the bottom is with its
 * names, without the system's bar below it; a floating one counts the room it leaves there. SkinNavigation.kt picks what is drawn.
 */
internal enum class SkinNavigationKind(val narrow: SkinNavigationPlace?, val wide: SkinNavigationPlace?, val high: Dp) {
    Dock(null, null, 0.dp),
    SplitCapsule(SkinNavigationPlace.FloatingBottom, SkinNavigationPlace.FloatingBottom, 78.dp),
    HeaderTabs(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 62.dp),
    PillTabs(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 62.dp),
    Rail(SkinNavigationPlace.Bottom, SkinNavigationPlace.Start, 64.dp),
    GlossyButtons(SkinNavigationPlace.Bottom, SkinNavigationPlace.Bottom, 88.dp),
    RoundButtons(SkinNavigationPlace.Bottom, SkinNavigationPlace.Bottom, 92.dp),
    ChannelBar(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 66.dp),
    Symbols(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 66.dp),
    Squares(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 66.dp),
    SwipeBar(SkinNavigationPlace.Bottom, SkinNavigationPlace.Start, 62.dp),
    FadeBar(SkinNavigationPlace.Bottom, SkinNavigationPlace.Start, 60.dp),
    Tickets(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 62.dp),
    Bubbles(SkinNavigationPlace.FloatingBottom, SkinNavigationPlace.FloatingBottom, 86.dp),
    Capsule(SkinNavigationPlace.FloatingBottom, SkinNavigationPlace.Start, 74.dp),
    Toolbar(SkinNavigationPlace.FloatingBottom, SkinNavigationPlace.Start, 78.dp),
    Frame(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 66.dp),
    Bump(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 76.dp),
    Scrubber(SkinNavigationPlace.Bottom, SkinNavigationPlace.Start, 62.dp),
    Gloss(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 64.dp),
    Glow(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 64.dp),
    Pivot(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 58.dp),
    Keys(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 72.dp),
    Flames(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 62.dp),
    PinDots(SkinNavigationPlace.Bottom, SkinNavigationPlace.Top, 58.dp),
    Ornament(SkinNavigationPlace.FloatingBottom, SkinNavigationPlace.Start, 74.dp),
}

/** Which Home a skin shows. [Nuvio] is the app's own HomeScreen. */
internal enum class SkinHomeKind { Nuvio, Panes, Billboard, Wide, Worlds, TileGrid, TileRow, Channels, Spotlight, Mosaic, Swipe, Shortcuts, Tapes, Bubbles, Screening, Tonal, Strips, Deck, Feed, Cover, Cross, Metro, Dual, Picks, Pins, Spatial }

/** The colours of the Play button on a skin's title pages: the app's own white capsule, or a button in the skin's shape. */
internal enum class SkinPlayColors { App, Ink, Accent }

/** The head of a title page: over the picture, a framed picture, the cover beside facts, or a console's tiles. */
internal enum class SkinTitle { Over, Framed, Cover, Console }

/** The look of menus, sheets and choices. On a phone all of them come from the bottom. */
internal enum class SkinMenu { Side, Card, Column }

/** The controls over a film. */
internal enum class SkinPlayer { Line, Capsule, Bar }

/** How the library, search and collections show titles: a grid, a list with a preview, or shelves by kind. */
internal enum class SkinBrowse { Grid, List, Shelves }

/** The shape of a title on those pages. A tape is a poster in its case, and free pictures keep their own height. */
internal enum class SkinCard { Poster, Wide, Square, Tape, Round, Free }

/** The layouts a theme picks for the pages it shares with the others: the same picks on every system (themes/layouts.json). */
@Immutable
internal data class SkinPages(
    val title: SkinTitle,
    val menu: SkinMenu,
    val player: SkinPlayer,
    val browse: SkinBrowse,
    val card: SkinCard,
    val motion: Movement,
    val icons: IconSet,
)

internal enum class SkinGroup {
    Nuvio,
    Consoles,
    Streaming,
    Devices,
    ;

    // Not a constructor value: a text loads its entry for every language, too much work for a list the app reads as it starts.
    val title: StringResource
        get() = when (this) {
            Nuvio -> Res.string.skin_group_nuvio
            Consoles -> Res.string.skin_group_consoles
            Streaming -> Res.string.skin_group_streaming
            Devices -> Res.string.skin_group_devices
        }
}

/**
 * One theme of the theme store: colours, type, shapes, navigation and Home. The rest of the app follows through the theme
 * tokens (SkinTheme.kt). [id] is stored, so it never changes.
 *
 * Without [palettes] the skin takes its colours from Settings → Appearance, as the app does by itself.
 */
@Immutable
internal data class Skin(
    val id: String,
    val group: SkinGroup,
    val tagline: StringResource,
    val description: StringResource,
    val pages: SkinPages,
    val palettes: List<SkinPalette> = emptyList(),
    val typeface: SkinTypeface = SkinTypeface.App,
    val navigation: SkinNavigationKind = SkinNavigationKind.Dock,
    val home: SkinHomeKind = SkinHomeKind.Nuvio,
    /** False draws every glass surface solid, in the theme's own colours. */
    val glass: Boolean = false,
    val cardCorner: Dp = 24.dp,
    val buttonCorner: Dp = 16.dp,
    val posterCorner: Dp = 12.dp,
    val play: SkinPlayColors = SkinPlayColors.Accent,
    /** The lights behind every page of a glass skin; the app's own when null. */
    val lights: List<FoldAmbienceLight>? = null,
    /** Something on its Home moves by itself: see [SkinLive]. */
    val live: Boolean = false,
    /** What moves behind all its pages, in its dark version. */
    val scene: SkinScene? = null,
    /** Takes its colours from the device's wallpaper where the device offers them; [palettes] elsewhere. */
    val deviceColors: Boolean = false,
) {
    override fun equals(other: Any?): Boolean = other is Skin && other.id == id

    override fun hashCode(): Int = id.hashCode()

    val name: String get() = SkinNames.of(id)

    /** For pages that are always dark: title pages, the player and what leads to it. */
    val darkPalette: SkinPalette? get() = palettes.firstOrNull { !it.light }
}

internal val Skin.hasDayAndNight: Boolean get() = palettes.map { it.light }.distinct().size == 2

/** The skin in use and which of its palettes. With [followsDevice] it is light by day and dark by night, as the device is. */
@Immutable
internal data class SkinChoice(val skin: Skin, val palette: SkinPalette?, val followsDevice: Boolean = false) {
    /** The light or the dark version, as the device is, if the user wants that. */
    fun on(darkDevice: Boolean): SkinChoice =
        if (followsDevice) copy(palette = skin.palettes.firstOrNull { it.light != darkDevice } ?: palette) else this

    fun dark(): SkinChoice = if (palette?.light == true) copy(palette = skin.darkPalette) else this
}

internal val LocalSkin = staticCompositionLocalOf { SkinChoice(Skins.Nuvio, null) }

/** The three artwork-led layouts keep the source list dense and page changes short. */
internal val Skin.compactSources: Boolean
    get() = this === Skins.BingeNight || this === Skins.LiquidGlass || this === Skins.Screening
