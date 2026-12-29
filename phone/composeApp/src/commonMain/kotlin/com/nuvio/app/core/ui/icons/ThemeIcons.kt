package com.nuvio.app.core.ui.icons

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.themestore.LocalSkin
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.ui.graphics.vector.rememberVectorPainter as materialPainter

/** How a theme draws its icons (themes/icons). [Line] is the app's own. */
internal enum class IconSet { Line, Filled, Soft, Sharp }

/** Shapes that Material doesn't have. They exist only by name: a set draws them. */
internal object AppIcons {
    val Search = named("search")
    val Library = named("library")
    val Play = named("play")
    val Pause = named("pause")
    val Subtitles = named("subs")
    val Audio = named("audio")
    val Streams = named("streams")
    val Episodes = named("episodes")
    val AspectRatio = named("format")

    private fun named(name: String) = drawing(IconSet.Line, name, mirrored = false)!!
}

private const val OwnName = "Nuvio."

private val White = SolidColor(Color.White)

/** Below this a soft icon's small gaps close, so the lines take its place. */
private const val SmallestSoft = 18f

private val drawings = mutableMapOf<String, ImageVector>()

/** Made once, when a page first shows it. Only composition asks, which is one thread. */
private fun drawing(set: IconSet, name: String, mirrored: Boolean): ImageVector? {
    val key = "$set $name $mirrored"
    drawings[key]?.let { return it }
    val lines = when (set) {
        IconSet.Line -> lineDrawing(name)
        IconSet.Filled -> filledDrawing(name)
        IconSet.Soft -> softDrawing(name)
        IconSet.Sharp -> sharpDrawing(name)
    } ?: return null
    return ImageVector.Builder(OwnName + name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirrored).apply {
        lines.split('\n').forEach { line ->
            val (kind, path) = line.split(' ', limit = 2)
            if (kind == "F") {
                addPath(addPathNodes(path), PathFillType.EvenOdd, fill = White)
            } else {
                val square = set == IconSet.Sharp
                addPath(
                    addPathNodes(path),
                    stroke = White,
                    strokeLineWidth = kind.drop(1).toFloat(),
                    strokeLineCap = if (square) StrokeCap.Square else StrokeCap.Round,
                    strokeLineJoin = if (square) StrokeJoin.Miter else StrokeJoin.Round,
                )
            }
        }
    }.build().also { drawings[key] = it }
}

/** [source] as [set] draws it. A picture that isn't one of Material's icons, such as a service's logo, stays as it is. */
internal fun themed(source: ImageVector, set: IconSet, chosen: Boolean? = null): ImageVector {
    val name = source.name.substringAfterLast('.')
    val own = if (source.name.startsWith(OwnName)) name else drawingOf(name)
    if (own != null) {
        // A star that isn't chosen stays open in every set: often it stands alone, with no colour to tell the two apart.
        val from = if (own == "favourite" && set == IconSet.Filled) IconSet.Line else set
        return drawing(from, own.marked(chosen), source.autoMirror) ?: source
    }
    return materialIcon(if (source.name.startsWith("AutoMirrored.")) "AutoMirrored.$name" else name, set) ?: source
}

/** In a bar the chosen tab is filled and the others are not. */
private fun String.marked(chosen: Boolean?): String = when {
    chosen == null -> this
    chosen && this in FilledWhenChosen -> "${this}_fill"
    !chosen && this == "home_fill" -> "home"
    else -> this
}

private val FilledWhenChosen = setOf("library", "live", "music")

/** An icon in the style of the theme. Every page draws its icons with this one, so none has to ask which theme is on. */
@Composable
internal fun rememberVectorPainter(image: ImageVector, chosen: Boolean? = null): Painter {
    val set = LocalSkin.current.skin.pages.icons
    val shown = materialPainter(remember(image, set, chosen) { themed(image, set, chosen) })
    if (set != IconSet.Soft) return shown
    val small = materialPainter(remember(image, chosen) { themed(image, IconSet.Line, chosen) })
    return remember(shown, small) { PainterBySize(small, shown) }
}

@Composable
internal fun Icon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    chosen: Boolean? = null,
) = MaterialIcon(rememberVectorPainter(imageVector, chosen), contentDescription, modifier, tint)

@Composable
internal fun Icon(
    painter: Painter,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) = MaterialIcon(painter, contentDescription, modifier, tint)

private class PainterBySize(private val small: Painter, private val large: Painter) : Painter() {
    private var alpha = 1f
    private var filter: ColorFilter? = null

    override val intrinsicSize: Size get() = large.intrinsicSize

    override fun DrawScope.onDraw() {
        val painter = if (size.minDimension < SmallestSoft.dp.toPx()) small else large
        with(painter) { draw(size, alpha, filter) }
    }

    override fun applyAlpha(alpha: Float): Boolean {
        this.alpha = alpha
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        filter = colorFilter
        return true
    }
}
