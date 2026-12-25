package com.nuvio.app.features.themestore

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.foldable.glass.FoldAmbienceLight
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.skin_bubbles_description
import nuvio.composeapp.generated.resources.skin_bubbles_tagline
import nuvio.composeapp.generated.resources.skin_binge_description
import nuvio.composeapp.generated.resources.skin_binge_tagline
import nuvio.composeapp.generated.resources.skin_blue_description
import nuvio.composeapp.generated.resources.skin_blue_tagline
import nuvio.composeapp.generated.resources.skin_channels_description
import nuvio.composeapp.generated.resources.skin_channels_tagline
import nuvio.composeapp.generated.resources.skin_glass_description
import nuvio.composeapp.generated.resources.skin_glass_tagline
import nuvio.composeapp.generated.resources.skin_group_consoles
import nuvio.composeapp.generated.resources.skin_group_devices
import nuvio.composeapp.generated.resources.skin_group_nuvio
import nuvio.composeapp.generated.resources.skin_coverflow_tagline
import nuvio.composeapp.generated.resources.skin_coverflow_description
import nuvio.composeapp.generated.resources.skin_crossbar_tagline
import nuvio.composeapp.generated.resources.skin_crossbar_description
import nuvio.composeapp.generated.resources.skin_livetiles_tagline
import nuvio.composeapp.generated.resources.skin_livetiles_description
import nuvio.composeapp.generated.resources.skin_dual_tagline
import nuvio.composeapp.generated.resources.skin_dual_description
import nuvio.composeapp.generated.resources.skin_picks_tagline
import nuvio.composeapp.generated.resources.skin_picks_description
import nuvio.composeapp.generated.resources.skin_pinboard_tagline
import nuvio.composeapp.generated.resources.skin_pinboard_description
import nuvio.composeapp.generated.resources.skin_spatial_tagline
import nuvio.composeapp.generated.resources.skin_spatial_description
import nuvio.composeapp.generated.resources.skin_group_streaming
import nuvio.composeapp.generated.resources.skin_handheld_description
import nuvio.composeapp.generated.resources.skin_handheld_tagline
import nuvio.composeapp.generated.resources.skin_nuvio_description
import nuvio.composeapp.generated.resources.skin_nuvio_tagline
import nuvio.composeapp.generated.resources.skin_plaza_description
import nuvio.composeapp.generated.resources.skin_plaza_tagline
import nuvio.composeapp.generated.resources.skin_storybook_description
import nuvio.composeapp.generated.resources.skin_storybook_tagline
import nuvio.composeapp.generated.resources.skin_spotlight_description
import nuvio.composeapp.generated.resources.skin_spotlight_tagline
import nuvio.composeapp.generated.resources.skin_mosaic_description
import nuvio.composeapp.generated.resources.skin_mosaic_tagline
import nuvio.composeapp.generated.resources.skin_swipe_description
import nuvio.composeapp.generated.resources.skin_swipe_tagline
import nuvio.composeapp.generated.resources.skin_mixtape_description
import nuvio.composeapp.generated.resources.skin_mixtape_tagline
import nuvio.composeapp.generated.resources.skin_rewind_description
import nuvio.composeapp.generated.resources.skin_rewind_tagline
import nuvio.composeapp.generated.resources.skin_greenroom_description
import nuvio.composeapp.generated.resources.skin_greenroom_tagline
import nuvio.composeapp.generated.resources.skin_marquee_description
import nuvio.composeapp.generated.resources.skin_marquee_tagline
import nuvio.composeapp.generated.resources.skin_uploads_description
import nuvio.composeapp.generated.resources.skin_uploads_tagline
import nuvio.composeapp.generated.resources.skin_screening_description
import nuvio.composeapp.generated.resources.skin_screening_tagline
import nuvio.composeapp.generated.resources.skin_tonal_description
import nuvio.composeapp.generated.resources.skin_tonal_tagline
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

/** How a skin moves between tabs. Each one but [Dock] has a narrow and a wide form in SkinNavigation.kt. */
internal enum class SkinNavigationKind { Dock, SplitCapsule, HeaderTabs, PillTabs, Rail, GlossyButtons, RoundButtons, ChannelBar, Symbols, Squares, SwipeBar, FadeBar, Tickets, Bubbles, Capsule, Toolbar, Frame, Bump, Scrubber, Gloss, Glow, Pivot, Keys, Flames, PinDots, Ornament }

/** Which Home a skin shows. [Nuvio] is the app's own HomeScreen. */
internal enum class SkinHomeKind { Nuvio, Panes, Billboard, Wide, Worlds, TileGrid, TileRow, Channels, Spotlight, Mosaic, Swipe, Shortcuts, Tapes, Bubbles, Screening, Tonal, Strips, Deck, Feed, Cover, Cross, Metro, Dual, Picks, Pins, Spatial }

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
    val palettes: List<SkinPalette> = emptyList(),
    val typeface: SkinTypeface = SkinTypeface.App,
    val navigation: SkinNavigationKind = SkinNavigationKind.Dock,
    val home: SkinHomeKind = SkinHomeKind.Nuvio,
    /** False draws every glass surface solid, in the theme's own colours. */
    val glass: Boolean = false,
    val cardCorner: Dp = 24.dp,
    val buttonCorner: Dp = 16.dp,
    val posterCorner: Dp = 12.dp,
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

internal object Skins {
    val Nuvio = Skin(
        id = "nuvio",
        group = SkinGroup.Nuvio,
        tagline = Res.string.skin_nuvio_tagline,
        description = Res.string.skin_nuvio_description,
        glass = true,
    )

    val LiquidGlass = Skin(
        id = "liquid-glass",
        group = SkinGroup.Nuvio,
        tagline = Res.string.skin_glass_tagline,
        description = Res.string.skin_glass_description,
        palettes = listOf(
            SkinPalette(
                name = "Aurora",
                background = Color(0xFF14245C),
                surface = Color(0xFF23306B),
                card = Color(0xFF2B3A7A),
                ink = Color.White,
                inkSoft = Color(0xFFD9DEF5),
                accent = Color(0xFF8FE3FF),
                onAccent = Color(0xFF06223A),
                accentAlt = Color(0xFFFFA8D9),
                border = Color(0x55FFFFFF),
            ),
        ),
        typeface = SkinTypeface.Glass,
        navigation = SkinNavigationKind.SplitCapsule,
        home = SkinHomeKind.Panes,
        glass = true,
        cardCorner = 32.dp,
        buttonCorner = 28.dp,
        posterCorner = 20.dp,
        lights = listOf(
            FoldAmbienceLight(Color(0xFF0B7C9E), Offset(0.95f, 0.02f), 0.62f),
            FoldAmbienceLight(Color(0xFF2E55D4), Offset(0.10f, 0.22f), 0.60f),
            FoldAmbienceLight(Color(0xFF9A2F9E), Offset(0.88f, 0.52f), 0.58f),
            FoldAmbienceLight(Color(0xFFB23A5E), Offset(0.08f, 0.82f), 0.55f),
            FoldAmbienceLight(Color(0xFF5B34B8), Offset(0.62f, 1.00f), 0.55f),
        ),
    )

    val Plaza = Skin(
        id = "plaza",
        group = SkinGroup.Consoles,
        tagline = Res.string.skin_plaza_tagline,
        description = Res.string.skin_plaza_description,
        palettes = listOf(
            SkinPalette(
                name = "Daylight",
                background = Color(0xFFF7FAFC),
                backgroundEnd = Color(0xFFCFE6F1),
                surface = Color.White,
                card = Color(0xFFEAF2F7),
                ink = Color(0xFF33424E),
                inkSoft = Color(0xFF55656F),
                accent = Color(0xFF00759A),
                onAccent = Color.White,
                accentAlt = Color(0xFF9BD9EE),
                border = Color(0xFFC3D3DD),
                light = true,
            ),
            SkinPalette(
                name = "Night",
                background = Color(0xFF16232E),
                backgroundEnd = Color(0xFF0B4058),
                surface = Color(0xFF223542),
                card = Color(0xFF2A414F),
                ink = Color(0xFFF2F8FB),
                inkSoft = Color(0xFFB9CBD6),
                accent = Color(0xFF5FD0F0),
                onAccent = Color(0xFF06222E),
                accentAlt = Color(0xFF2F7E9A),
                border = Color(0xFF45606F),
            ),
        ),
        typeface = SkinTypeface.Rounded,
        navigation = SkinNavigationKind.GlossyButtons,
        home = SkinHomeKind.TileGrid,
        cardCorner = 26.dp,
        buttonCorner = 24.dp,
        posterCorner = 18.dp,
        live = true,
        scene = SkinScene.Discs,
    )

    val Handheld = Skin(
        id = "handheld",
        group = SkinGroup.Consoles,
        tagline = Res.string.skin_handheld_tagline,
        description = Res.string.skin_handheld_description,
        palettes = listOf(
            SkinPalette(
                name = "White",
                background = Color(0xFFEBEBEB),
                surface = Color(0xFFF7F7F7),
                card = Color(0xFFFDFDFD),
                ink = Color(0xFF2D2D2D),
                inkSoft = Color(0xFF5E5E5E),
                accent = Color(0xFF2B50D8),
                onAccent = Color.White,
                accentAlt = Color(0xFF13B9D6),
                border = Color(0xFFCDCDCD),
                light = true,
            ),
            SkinPalette(
                name = "Black",
                background = Color(0xFF2D2D2D),
                surface = Color(0xFF383838),
                card = Color(0xFF434343),
                ink = Color.White,
                inkSoft = Color(0xFFC6C6C6),
                accent = Color(0xFF00FFCB),
                onAccent = Color(0xFF06312A),
                accentAlt = Color(0xFF22C3E6),
                border = Color(0xFF5A5A5A),
            ),
        ),
        typeface = SkinTypeface.Plain,
        navigation = SkinNavigationKind.RoundButtons,
        home = SkinHomeKind.TileRow,
        cardCorner = 14.dp,
        buttonCorner = 12.dp,
        posterCorner = 12.dp,
        live = true,
    )

    val BingeNight = Skin(
        id = "binge-night",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_binge_tagline,
        description = Res.string.skin_binge_description,
        palettes = listOf(
            SkinPalette(
                name = "Black",
                background = Color.Black,
                surface = Color(0xFF181818),
                card = Color(0xFF262626),
                ink = Color.White,
                inkSoft = Color(0xFFB8B8B8),
                accent = Color(0xFFE32636),
                onAccent = Color.White,
                accentAlt = Color(0xFF7A0F18),
                border = Color(0xFF3D3D3D),
            ),
        ),
        typeface = SkinTypeface.Condensed,
        navigation = SkinNavigationKind.HeaderTabs,
        home = SkinHomeKind.Billboard,
        cardCorner = 10.dp,
        buttonCorner = 6.dp,
        posterCorner = 8.dp,
        live = true,
        scene = SkinScene.Ribbons,
    )

    val BlueHour = Skin(
        id = "blue-hour",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_blue_tagline,
        description = Res.string.skin_blue_description,
        palettes = listOf(
            SkinPalette(
                name = "Dusk",
                background = Color(0xFF050B14),
                surface = Color(0xFF131F2D),
                card = Color(0xFF1D2C3D),
                ink = Color.White,
                inkSoft = Color(0xFFAFBFCD),
                accent = Color(0xFF2E9BFF),
                onAccent = Color(0xFF04192B),
                accentAlt = Color(0xFF1B5E95),
                border = Color(0xFF2C3F52),
            ),
        ),
        typeface = SkinTypeface.Source,
        navigation = SkinNavigationKind.PillTabs,
        home = SkinHomeKind.Wide,
        cardCorner = 12.dp,
        buttonCorner = 8.dp,
        posterCorner = 8.dp,
        live = true,
        scene = SkinScene.Ribbons,
    )

    val Storybook = Skin(
        id = "storybook",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_storybook_tagline,
        description = Res.string.skin_storybook_description,
        palettes = listOf(
            SkinPalette(
                name = "Midnight",
                background = Color(0xFF071A33),
                backgroundEnd = Color(0xFF0A4354),
                surface = Color(0xFF12304C),
                card = Color(0xFF1C3F5E),
                ink = Color(0xFFF9F9FF),
                inkSoft = Color(0xFFC3D8E6),
                accent = Color(0xFF9FE4F2),
                onAccent = Color(0xFF06263A),
                accentAlt = Color(0xFF8FB8FF),
                border = Color(0xFF3F6684),
            ),
        ),
        typeface = SkinTypeface.Commissioner,
        navigation = SkinNavigationKind.Rail,
        home = SkinHomeKind.Worlds,
        cardCorner = 20.dp,
        buttonCorner = 28.dp,
        posterCorner = 14.dp,
        live = true,
        scene = SkinScene.Stars,
    )

    val Channels = Skin(
        id = "channels",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_channels_tagline,
        description = Res.string.skin_channels_description,
        palettes = listOf(
            SkinPalette(
                name = "Dark",
                background = Color(0xFF0E0E10),
                surface = Color(0xFF18181B),
                card = Color(0xFF26262C),
                ink = Color(0xFFEFEFF1),
                inkSoft = Color(0xFFADADB8),
                accent = Color(0xFF8A3FFC),
                onAccent = Color.White,
                accentAlt = Color(0xFFBF94FF),
                border = Color(0xFF3A3A44),
            ),
            SkinPalette(
                name = "Light",
                background = Color(0xFFF7F7F8),
                surface = Color.White,
                card = Color(0xFFE9E9EE),
                ink = Color(0xFF0E0E10),
                inkSoft = Color(0xFF53535F),
                accent = Color(0xFF772CE8),
                onAccent = Color.White,
                accentAlt = Color(0xFF6A1FD6),
                border = Color(0xFFD3D3D9),
                light = true,
            ),
        ),
        typeface = SkinTypeface.Glass,
        navigation = SkinNavigationKind.ChannelBar,
        home = SkinHomeKind.Channels,
        cardCorner = 12.dp,
        buttonCorner = 20.dp,
        posterCorner = 8.dp,
        live = true,
        scene = SkinScene.Ribbons,
    )

    val Spotlight = Skin(
        id = "spotlight",
        group = SkinGroup.Consoles,
        tagline = Res.string.skin_spotlight_tagline,
        description = Res.string.skin_spotlight_description,
        palettes = listOf(
            SkinPalette(
                name = "Midnight",
                background = Color(0xFF05070D),
                surface = Color(0xFF10141E),
                card = Color(0xFF1B2130),
                ink = Color(0xFFFFFFFF),
                inkSoft = Color(0xFFB9C2D3),
                accent = Color(0xFF4DA6FF),
                onAccent = Color(0xFF03152B),
                accentAlt = Color(0xFF0070D1),
                border = Color(0xFF333C50),
            ),
        ),
        typeface = SkinTypeface.Source,
        navigation = SkinNavigationKind.Symbols,
        home = SkinHomeKind.Spotlight,
        cardCorner = 14.dp,
        buttonCorner = 28.dp,
        posterCorner = 12.dp,
        live = true,
        scene = SkinScene.Motes,
    )

    val Mosaic = Skin(
        id = "mosaic",
        group = SkinGroup.Consoles,
        tagline = Res.string.skin_mosaic_tagline,
        description = Res.string.skin_mosaic_description,
        palettes = listOf(
            SkinPalette(
                name = "Dark",
                background = Color(0xFF0E100E),
                surface = Color(0xFF1A1D1A),
                card = Color(0xFF272B27),
                ink = Color(0xFFFFFFFF),
                inkSoft = Color(0xFFBBC3BB),
                accent = Color(0xFF52B752),
                onAccent = Color(0xFF04140A),
                accentAlt = Color(0xFF107C10),
                border = Color(0xFF3A423A),
            ),
            SkinPalette(
                name = "Light",
                background = Color(0xFFF3F5F3),
                surface = Color(0xFFFFFFFF),
                card = Color(0xFFE4E9E4),
                ink = Color(0xFF14181A),
                inkSoft = Color(0xFF4B554C),
                accent = Color(0xFF107C10),
                onAccent = Color(0xFFFFFFFF),
                accentAlt = Color(0xFF54B054),
                border = Color(0xFFC4CDC4),
                light = true,
            ),
        ),
        typeface = SkinTypeface.Source,
        navigation = SkinNavigationKind.Squares,
        home = SkinHomeKind.Mosaic,
        cardCorner = 8.dp,
        buttonCorner = 6.dp,
        posterCorner = 6.dp,
        live = true,
        scene = SkinScene.Orbs,
    )

    val Swipe = Skin(
        id = "swipe",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_swipe_tagline,
        description = Res.string.skin_swipe_description,
        palettes = listOf(
            SkinPalette(
                name = "Black",
                background = Color(0xFF000000),
                surface = Color(0xFF161618),
                card = Color(0xFF28282C),
                ink = Color(0xFFFFFFFF),
                inkSoft = Color(0xFFBDBDC4),
                accent = Color(0xFFE0194A),
                onAccent = Color(0xFFFFFFFF),
                accentAlt = Color(0xFF25F4EE),
                border = Color(0xFF3C3C42),
            ),
        ),
        typeface = SkinTypeface.Commissioner,
        navigation = SkinNavigationKind.SwipeBar,
        home = SkinHomeKind.Swipe,
        cardCorner = 18.dp,
        buttonCorner = 10.dp,
        posterCorner = 8.dp,
        live = true,
        scene = SkinScene.TwoRibbons,
    )

    val Mixtape = Skin(
        id = "mixtape",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_mixtape_tagline,
        description = Res.string.skin_mixtape_description,
        palettes = listOf(
            SkinPalette(
                name = "Dark",
                background = Color(0xFF121212),
                surface = Color(0xFF1F1F1F),
                card = Color(0xFF2A2A2A),
                ink = Color(0xFFFFFFFF),
                inkSoft = Color(0xFFB8B8B8),
                accent = Color(0xFF1ED760),
                onAccent = Color(0xFF04160A),
                accentAlt = Color(0xFF1AA34A),
                border = Color(0xFF3E3E3E),
            ),
        ),
        typeface = SkinTypeface.Glass,
        navigation = SkinNavigationKind.FadeBar,
        home = SkinHomeKind.Shortcuts,
        cardCorner = 10.dp,
        buttonCorner = 24.dp,
        posterCorner = 6.dp,
        live = true,
        scene = SkinScene.Ribbons,
    )

    val Rewind = Skin(
        id = "rewind",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_rewind_tagline,
        description = Res.string.skin_rewind_description,
        palettes = listOf(
            SkinPalette(
                name = "Shop",
                background = Color(0xFF0A2566),
                backgroundEnd = Color(0xFF061740),
                surface = Color(0xFF12327F),
                card = Color(0xFF1B3F96),
                ink = Color(0xFFFFFFFF),
                inkSoft = Color(0xFFC6D3F5),
                accent = Color(0xFFFFC72C),
                onAccent = Color(0xFF1A1400),
                accentAlt = Color(0xFFF26B3A),
                border = Color(0xFF4563B4),
            ),
        ),
        typeface = SkinTypeface.Condensed,
        navigation = SkinNavigationKind.Tickets,
        home = SkinHomeKind.Tapes,
        cardCorner = 10.dp,
        buttonCorner = 6.dp,
        posterCorner = 3.dp,
        live = true,
        scene = SkinScene.Motes,
    )

    val Bubbles = Skin(
        id = "bubbles",
        group = SkinGroup.Consoles,
        tagline = Res.string.skin_bubbles_tagline,
        description = Res.string.skin_bubbles_description,
        palettes = listOf(
            SkinPalette(
                name = "Ocean",
                background = Color(0xFF0A2A66),
                backgroundEnd = Color(0xFF0A416E),
                surface = Color(0xFF12397C),
                card = Color(0xFF194690),
                ink = Color(0xFFFFFFFF),
                inkSoft = Color(0xFFD0DFF6),
                accent = Color(0xFF7FD8FF),
                onAccent = Color(0xFF04223A),
                accentAlt = Color(0xFFB9A6FF),
                border = Color(0xFF4A74BE),
            ),
        ),
        typeface = SkinTypeface.Rounded,
        navigation = SkinNavigationKind.Bubbles,
        home = SkinHomeKind.Bubbles,
        cardCorner = 26.dp,
        buttonCorner = 28.dp,
        posterCorner = 22.dp,
        live = true,
        scene = SkinScene.Waves,
    )

    val Screening = Skin(
        id = "screening",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_screening_tagline,
        description = Res.string.skin_screening_description,
        palettes = listOf(
            SkinPalette(
                name = "Black",
                background = Color(0xFF000000),
                surface = Color(0xFF161617),
                card = Color(0xFF272729),
                ink = Color(0xFFF5F5F7),
                inkSoft = Color(0xFFB4B4BA),
                accent = Color(0xFFF5F5F7),
                onAccent = Color(0xFF0B0B0C),
                accentAlt = Color(0xFF5E5E63),
                border = Color(0xFF3A3A3D),
            ),
        ),
        typeface = SkinTypeface.Glass,
        navigation = SkinNavigationKind.Capsule,
        home = SkinHomeKind.Screening,
        cardCorner = 22.dp,
        buttonCorner = 28.dp,
        posterCorner = 16.dp,
        live = true,
        scene = SkinScene.Ribbons,
    )

    val Tonal = Skin(
        id = "tonal",
        group = SkinGroup.Nuvio,
        tagline = Res.string.skin_tonal_tagline,
        description = Res.string.skin_tonal_description,
        palettes = listOf(
            SkinPalette(
                name = "Light",
                background = Color(0xFFF7FBF1),
                surface = Color(0xFFEBF0E5),
                card = Color(0xFFDDE5D6),
                ink = Color(0xFF181D16),
                inkSoft = Color(0xFF42493F),
                accent = Color(0xFF3B6939),
                onAccent = Color(0xFFFFFFFF),
                accentAlt = Color(0xFFBCF0B4),
                border = Color(0xFFC2C9BD),
                light = true,
            ),
            SkinPalette(
                name = "Dark",
                background = Color(0xFF10140F),
                surface = Color(0xFF1D211B),
                card = Color(0xFF2B3129),
                ink = Color(0xFFE1E4DB),
                inkSoft = Color(0xFFC2C9BD),
                accent = Color(0xFFA1D39A),
                onAccent = Color(0xFF0A390F),
                accentAlt = Color(0xFF235024),
                border = Color(0xFF42493F),
            ),
        ),
        typeface = SkinTypeface.Rounded,
        navigation = SkinNavigationKind.Toolbar,
        home = SkinHomeKind.Tonal,
        cardCorner = 28.dp,
        buttonCorner = 28.dp,
        posterCorner = 20.dp,
        live = true,
        scene = SkinScene.Shapes,
        deviceColors = true,
    )

    val Marquee = Skin(
        id = "marquee",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_marquee_tagline,
        description = Res.string.skin_marquee_description,
        palettes = listOf(
            SkinPalette(
                name = "Violet",
                background = Color(0xFF0B0618),
                backgroundEnd = Color(0xFF171040),
                surface = Color(0xFF1A1233),
                card = Color(0xFF281C4D),
                ink = Color(0xFFFFFFFF),
                inkSoft = Color(0xFFC4BBDD),
                accent = Color(0xFFA98BFF),
                onAccent = Color(0xFF160B33),
                accentAlt = Color(0xFF4D8DFF),
                border = Color(0xFF4A3B78),
            ),
        ),
        typeface = SkinTypeface.Commissioner,
        navigation = SkinNavigationKind.Frame,
        home = SkinHomeKind.Strips,
        cardCorner = 22.dp,
        buttonCorner = 14.dp,
        posterCorner = 14.dp,
        live = true,
        scene = SkinScene.Beams,
    )

    val GreenRoom = Skin(
        id = "greenroom",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_greenroom_tagline,
        description = Res.string.skin_greenroom_description,
        palettes = listOf(
            SkinPalette(
                name = "Night",
                background = Color(0xFF0B0C0F),
                backgroundEnd = Color(0xFF06291F),
                surface = Color(0xFF15191D),
                card = Color(0xFF212A2C),
                ink = Color(0xFFFFFFFF),
                inkSoft = Color(0xFFB4C2BF),
                accent = Color(0xFF1CE783),
                onAccent = Color(0xFF04170D),
                accentAlt = Color(0xFF0E7A56),
                border = Color(0xFF35433F),
            ),
        ),
        typeface = SkinTypeface.Plain,
        navigation = SkinNavigationKind.Bump,
        home = SkinHomeKind.Deck,
        cardCorner = 24.dp,
        buttonCorner = 12.dp,
        posterCorner = 12.dp,
        live = true,
        scene = SkinScene.TwoRibbons,
    )

    val Uploads = Skin(
        id = "uploads",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_uploads_tagline,
        description = Res.string.skin_uploads_description,
        palettes = listOf(
            SkinPalette(
                name = "Dark",
                background = Color(0xFF0F0F0F),
                surface = Color(0xFF1C1C1C),
                card = Color(0xFF2A2A2A),
                ink = Color(0xFFF1F1F1),
                inkSoft = Color(0xFFB0B0B0),
                accent = Color(0xFFFF4E45),
                onAccent = Color(0xFF1A0000),
                accentAlt = Color(0xFF8E1B17),
                border = Color(0xFF3D3D3D),
            ),
            SkinPalette(
                name = "Light",
                background = Color(0xFFFFFFFF),
                surface = Color(0xFFF6F6F6),
                card = Color(0xFFECECEC),
                ink = Color(0xFF0F0F0F),
                inkSoft = Color(0xFF555555),
                accent = Color(0xFFC4001A),
                onAccent = Color(0xFFFFFFFF),
                accentAlt = Color(0xFFFF8A80),
                border = Color(0xFFD5D5D5),
                light = true,
            ),
        ),
        typeface = SkinTypeface.Source,
        navigation = SkinNavigationKind.Scrubber,
        home = SkinHomeKind.Feed,
        cardCorner = 14.dp,
        buttonCorner = 24.dp,
        posterCorner = 10.dp,
    )

    val CoverWheel = Skin(
        id = "coverflow",
        group = SkinGroup.Devices,
        tagline = Res.string.skin_coverflow_tagline,
        description = Res.string.skin_coverflow_description,
        palettes = listOf(
            SkinPalette(
                name = "Black",
                background = Color(0xFF000000),
                backgroundEnd = Color(0xFF14161B),
                surface = Color(0xFF17181B),
                card = Color(0xFF26282D),
                ink = Color.White,
                inkSoft = Color(0xFFB9BDC6),
                accent = Color(0xFF6DB3FF),
                onAccent = Color(0xFF00172E),
                accentAlt = Color(0xFF9AA3B5),
                border = Color(0xFF3E424B),
            ),
            SkinPalette(
                name = "Silver",
                background = Color(0xFFFFFFFF),
                backgroundEnd = Color(0xFFDDE1E8),
                surface = Color(0xFFFFFFFF),
                card = Color(0xFFECEEF2),
                ink = Color(0xFF1A1B1F),
                inkSoft = Color(0xFF50545E),
                accent = Color(0xFF1360BD),
                onAccent = Color.White,
                accentAlt = Color(0xFFAFC9E8),
                border = Color(0xFFC3C8D1),
                light = true,
            ),
        ),
        typeface = SkinTypeface.Plain,
        navigation = SkinNavigationKind.Gloss,
        home = SkinHomeKind.Cover,
        cardCorner = 14.dp,
        buttonCorner = 24.dp,
        posterCorner = 4.dp,
        live = true,
        scene = SkinScene.Motes,
    )

    val Crossbar = Skin(
        id = "crossbar",
        group = SkinGroup.Consoles,
        tagline = Res.string.skin_crossbar_tagline,
        description = Res.string.skin_crossbar_description,
        palettes = listOf(
            SkinPalette(
                name = "Cobalt",
                background = Color(0xFF0B2F7A),
                backgroundEnd = Color(0xFF041033),
                surface = Color(0xFF0E2458),
                card = Color(0xFF17326F),
                ink = Color.White,
                inkSoft = Color(0xFFD5DEEE),
                accent = Color(0xFF9CC8FF),
                onAccent = Color(0xFF04173A),
                accentAlt = Color(0xFF4F8CF0),
                border = Color(0xFF4A6CB0),
            ),
            SkinPalette(
                name = "Crimson",
                background = Color(0xFF6B1022),
                backgroundEnd = Color(0xFF23040C),
                surface = Color(0xFF431019),
                card = Color(0xFF5A1824),
                ink = Color.White,
                inkSoft = Color(0xFFF0D7DB),
                accent = Color(0xFFFFB3BE),
                onAccent = Color(0xFF3A0410),
                accentAlt = Color(0xFFE0485F),
                border = Color(0xFFA8505F),
            ),
            SkinPalette(
                name = "Forest",
                background = Color(0xFF0C5040),
                backgroundEnd = Color(0xFF031B17),
                surface = Color(0xFF0B342B),
                card = Color(0xFF14473B),
                ink = Color.White,
                inkSoft = Color(0xFFD3E8E1),
                accent = Color(0xFF9BEBCB),
                onAccent = Color(0xFF03251B),
                accentAlt = Color(0xFF2FA37D),
                border = Color(0xFF47806F),
            ),
        ),
        typeface = SkinTypeface.Commissioner,
        navigation = SkinNavigationKind.Glow,
        home = SkinHomeKind.Cross,
        cardCorner = 10.dp,
        buttonCorner = 24.dp,
        posterCorner = 6.dp,
        live = true,
        scene = SkinScene.Silk,
    )

    val MetroTiles = Skin(
        id = "livetiles",
        group = SkinGroup.Devices,
        tagline = Res.string.skin_livetiles_tagline,
        description = Res.string.skin_livetiles_description,
        palettes = listOf(
            SkinPalette(
                name = "Dark",
                background = Color(0xFF000000),
                surface = Color(0xFF1A1A1A),
                card = Color(0xFF2B2B2B),
                ink = Color.White,
                inkSoft = Color(0xFFBDBDBD),
                accent = Color(0xFF2FB4F0),
                onAccent = Color(0xFF00141F),
                accentAlt = Color(0xFF0050EF),
                border = Color(0xFF5A5A5A),
            ),
            SkinPalette(
                name = "Light",
                background = Color(0xFFFFFFFF),
                surface = Color(0xFFF3F3F3),
                card = Color(0xFFE6E6E6),
                ink = Color(0xFF000000),
                inkSoft = Color(0xFF505050),
                accent = Color(0xFF0067A5),
                onAccent = Color.White,
                accentAlt = Color(0xFF7CC4EA),
                border = Color(0xFFB5B5B5),
                light = true,
            ),
        ),
        typeface = SkinTypeface.Source,
        navigation = SkinNavigationKind.Pivot,
        home = SkinHomeKind.Metro,
        cardCorner = 0.dp,
        buttonCorner = 0.dp,
        posterCorner = 0.dp,
        live = true,
    )

    val TwoScreens = Skin(
        id = "dual",
        group = SkinGroup.Consoles,
        tagline = Res.string.skin_dual_tagline,
        description = Res.string.skin_dual_description,
        palettes = listOf(
            SkinPalette(
                name = "Aqua",
                background = Color(0xFF06363F),
                backgroundEnd = Color(0xFF04161C),
                surface = Color(0xFF0E262C),
                card = Color(0xFF183A42),
                ink = Color.White,
                inkSoft = Color(0xFFC3DADF),
                accent = Color(0xFF5FE3F2),
                onAccent = Color(0xFF00262C),
                accentAlt = Color(0xFF1C8C9C),
                border = Color(0xFF3F6A73),
            ),
            SkinPalette(
                name = "White",
                background = Color(0xFFF4F6F8),
                backgroundEnd = Color(0xFFD5E3EA),
                surface = Color(0xFFFFFFFF),
                card = Color(0xFFE8EEF2),
                ink = Color(0xFF1F2A30),
                inkSoft = Color(0xFF4C5B64),
                accent = Color(0xFFA8152B),
                onAccent = Color.White,
                accentAlt = Color(0xFFF0AAB4),
                border = Color(0xFFBFCAD1),
                light = true,
            ),
        ),
        typeface = SkinTypeface.Rounded,
        navigation = SkinNavigationKind.Keys,
        home = SkinHomeKind.Dual,
        cardCorner = 20.dp,
        buttonCorner = 14.dp,
        posterCorner = 12.dp,
        live = true,
        scene = SkinScene.Dots,
    )

    val QuickPicks = Skin(
        id = "picks",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_picks_tagline,
        description = Res.string.skin_picks_description,
        palettes = listOf(
            SkinPalette(
                name = "Light",
                background = Color(0xFFFFFFFF),
                backgroundEnd = Color(0xFFFBEEF0),
                surface = Color(0xFFFFFFFF),
                card = Color(0xFFF5ECEE),
                ink = Color(0xFF21191C),
                inkSoft = Color(0xFF61545A),
                accent = Color(0xFFD01F52),
                onAccent = Color.White,
                accentAlt = Color(0xFFFF8152),
                border = Color(0xFFE3D5D9),
                light = true,
            ),
            SkinPalette(
                name = "Dark",
                background = Color(0xFF1A0E14),
                backgroundEnd = Color(0xFF0B0609),
                surface = Color(0xFF22151B),
                card = Color(0xFF332129),
                ink = Color.White,
                inkSoft = Color(0xFFD9C6CD),
                accent = Color(0xFFFF6F8B),
                onAccent = Color(0xFF32000F),
                accentAlt = Color(0xFFFFA05C),
                border = Color(0xFF553A45),
            ),
        ),
        typeface = SkinTypeface.Commissioner,
        navigation = SkinNavigationKind.Flames,
        home = SkinHomeKind.Picks,
        cardCorner = 28.dp,
        buttonCorner = 28.dp,
        posterCorner = 14.dp,
        live = true,
        scene = SkinScene.Motes,
    )

    val Pinboard = Skin(
        id = "pinboard",
        group = SkinGroup.Streaming,
        tagline = Res.string.skin_pinboard_tagline,
        description = Res.string.skin_pinboard_description,
        palettes = listOf(
            SkinPalette(
                name = "Light",
                background = Color(0xFFFFFFFF),
                surface = Color(0xFFF7F6F3),
                card = Color(0xFFEBE9E4),
                ink = Color(0xFF111111),
                inkSoft = Color(0xFF5A5A55),
                accent = Color(0xFFC4101F),
                onAccent = Color.White,
                accentAlt = Color(0xFFEFB3B8),
                border = Color(0xFFDAD8D2),
                light = true,
            ),
            SkinPalette(
                name = "Dark",
                background = Color(0xFF121212),
                surface = Color(0xFF1E1E1E),
                card = Color(0xFF2C2C2C),
                ink = Color.White,
                inkSoft = Color(0xFFC2C2BE),
                accent = Color(0xFFFF6A73),
                onAccent = Color(0xFF330006),
                accentAlt = Color(0xFF8C1C27),
                border = Color(0xFF454545),
            ),
        ),
        typeface = SkinTypeface.Glass,
        navigation = SkinNavigationKind.PinDots,
        home = SkinHomeKind.Pins,
        cardCorner = 24.dp,
        buttonCorner = 24.dp,
        posterCorner = 20.dp,
        live = true,
    )

    val OpenAir = Skin(
        id = "spatial",
        group = SkinGroup.Nuvio,
        tagline = Res.string.skin_spatial_tagline,
        description = Res.string.skin_spatial_description,
        palettes = listOf(
            SkinPalette(
                name = "Dusk",
                background = Color(0xFF3B4470),
                backgroundEnd = Color(0xFF151A2E),
                surface = Color(0xFF2B3252),
                card = Color(0xFF3A4263),
                ink = Color.White,
                inkSoft = Color(0xFFE0E4F0),
                accent = Color(0xFFFFFFFF),
                onAccent = Color(0xFF1B2136),
                accentAlt = Color(0xFFFFB38A),
                border = Color(0xFF7C86AB),
            ),
            SkinPalette(
                name = "Lagoon",
                background = Color(0xFF194B56),
                backgroundEnd = Color(0xFF07202A),
                surface = Color(0xFF16404B),
                card = Color(0xFF23505B),
                ink = Color.White,
                inkSoft = Color(0xFFD6E8EB),
                accent = Color(0xFFFFFFFF),
                onAccent = Color(0xFF07202A),
                accentAlt = Color(0xFF9FE8D2),
                border = Color(0xFF679AA3),
            ),
        ),
        typeface = SkinTypeface.Glass,
        navigation = SkinNavigationKind.Ornament,
        home = SkinHomeKind.Spatial,
        cardCorner = 34.dp,
        buttonCorner = 28.dp,
        posterCorner = 20.dp,
        live = true,
        scene = SkinScene.Hills,
    )

    val all: List<Skin> = listOf(Nuvio, LiquidGlass, OpenAir, Tonal, Bubbles, Plaza, Handheld, TwoScreens, Spotlight, Crossbar, Mosaic, Screening, BingeNight, BlueHour, Storybook, Marquee, GreenRoom, Uploads, Channels, Swipe, QuickPicks, Pinboard, Mixtape, Rewind, CoverWheel, MetroTiles)

    private const val DeviceVersion = "auto"

    /** The choice stored as `<skin>/<palette>`. Anything unknown is the app's own look. */
    fun decode(stored: String?): SkinChoice {
        val skin = all.firstOrNull { it.id == stored?.substringBefore('/') } ?: Nuvio
        val version = stored?.substringAfter('/', "")
        val palette = skin.palettes.firstOrNull { it.name == version } ?: skin.palettes.firstOrNull()
        return SkinChoice(skin, palette, followsDevice = version == DeviceVersion && skin.hasDayAndNight)
    }

    fun encode(choice: SkinChoice): String =
        listOfNotNull(choice.skin.id, if (choice.followsDevice) DeviceVersion else choice.palette?.name).joinToString("/")
}
