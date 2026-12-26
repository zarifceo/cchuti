package app.chhuti.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import app.chhuti.*
import app.chhuti.R
import java.text.BreakIterator
import java.time.LocalDate
import java.util.Locale
import kotlin.math.*
import kotlin.random.Random

/** What a stamp or sticker says. Everything about its look follows from [id], so it never changes between two visits to a screen. */
@Immutable internal data class StampArt(
    val place: String, val country: String, val iso: String, val from: String, val to: String, val themes: List<String> = emptyList(), val id: String = "$iso/$place/$from",
)

/** Shapes of our own. None follows the stamp of a real border. */
internal enum class StampShape { ROUND, OVAL, TICKET, OCTAGON, ARCH, POSTAGE }

internal val StampArt.shape get() = StampShape.entries[Random(id.hashCode()).nextInt(StampShape.entries.size)]
/** Degrees it is turned by, as if put down by hand. */
internal val StampArt.tilt get() = (Random(id.hashCode() + 7).nextFloat() - 0.5f) * 22f

/** A stamp for every city these trips have reached by [today], the first one first. */
internal fun List<Trip>.stamps(atlas: Atlas, bengali: Boolean, today: LocalDate, locale: Locale, locate: (Place) -> String? = { null }): List<StampArt> =
    flatMap { it.visited(atlas, today, locate) }.sortedBy { it.from }.map { visit ->
        val guide = atlas.guideFor(visit.city)
        val country = atlas.countries.find { it.iso == visit.iso }?.let { if (bengali) it.nameBn else it.name } ?: visit.iso?.let { countryName(it, locale) }.orEmpty()
        StampArt(atlas.nameOf(visit.city, bengali), country, visit.iso.orEmpty(), visit.from, visit.to, guide?.themes.orEmpty(), "${visit.iso}/${guide?.id ?: visit.city.name}/${visit.from}")
    }

/** An ink stamp. It is square, [size] wide and high, and brings its own small rotation. */
@Composable internal fun Stamp(art: StampArt, modifier: Modifier = Modifier, size: Dp = 148.dp, shape: StampShape = art.shape, ink: Color = stampInk(art), tilt: Float = art.tilt) {
    val words = Words(LocalContext.current)
    val brush = remember(words.context) { ArtFonts(words.context) }
    val label = t(R.string.art_stamp, art.place, art.country, dates(art.from, art.to))
    Spacer(modifier.size(size).rotate(tilt).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.semantics { contentDescription = label; role = Role.Image }
        .drawWithCache { onDrawBehind { drawIntoCanvas { drawStamp(it.nativeCanvas, this.size.width, art, shape, ink.toArgb(), brush, words) } } })
}

@Composable internal fun stampInk(art: StampArt): Color = MaterialTheme.colorScheme.inks().let { it[Random(art.id.hashCode() + 3).nextInt(it.size)] }
internal fun ColorScheme.inks() = listOf(primary, secondary, tertiary, lerp(secondary, onSurface, 0.45f), lerp(primary, secondary, 0.5f).tuned(0.42f, if (onSurface.red > 0.5f) 0.86f else 0.46f))

/** A die-cut sticker of a place: a small drawn view that fits its themes, with its name on a ribbon. */
@Composable internal fun Sticker(art: StampArt, modifier: Modifier = Modifier, size: Dp = 148.dp, tilt: Float = art.tilt * 0.6f) {
    val context = LocalContext.current
    val fonts = remember(context) { ArtFonts(context) }
    val label = t(R.string.art_sticker, art.place)
    val scheme = MaterialTheme.colorScheme
    Spacer(modifier.size(size).rotate(tilt).semantics { contentDescription = label; role = Role.Image }
        .drawWithCache { onDrawBehind { drawIntoCanvas { drawSticker(it.nativeCanvas, this.size.width, art, scheme, fonts) } } })
}

/**
 * A page of a travel diary with a stamp for every visit, and a [sticker] here and there. They are laid out row by row and
 * then pushed about a little, so that they look put down by hand and still never hide each other's words.
 */
@Composable internal fun StampPage(stamps: List<StampArt>, modifier: Modifier = Modifier, sticker: (Int) -> Boolean = { it % 5 == 2 }, onStamp: ((StampArt) -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val wave = scheme.secondary.copy(alpha = 0.10f)
    val fold = scheme.outlineVariant
    Layout(modifier = modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).drawBehind {
        drawRect(scheme.surfaceContainerLow)
        // Fine crossing waves, as on any security paper.
        val line = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx() * 0.8f)
        val gap = 13.dp.toPx(); val swing = 9.dp.toPx(); val length = 96.dp.toPx()
        val path = androidx.compose.ui.graphics.Path()
        for (side in 0..1) for (i in -1..(size.height / gap).toInt() + 1) {
            var x = 0f
            while (x <= size.width + 8) { val y = i * gap + swing * sin(x / length * 2 * PI.toFloat() + side * PI.toFloat() + i * 0.22f); if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y); x += 7f }
        }
        drawPath(path, wave, style = line)
        drawRect(fold, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    }.padding(horizontal = 6.dp, vertical = 14.dp), content = {
        stamps.forEachIndexed { i, art ->
            val touch = if (onStamp == null) Modifier else Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { onStamp(art) }
            if (sticker(i)) Sticker(art, touch) else Stamp(art, touch)
        }
    }) { items, limits ->
        val width = limits.maxWidth
        val columns = (width / 160.dp.roundToPx()).coerceIn(1, 6)
        val cell = width / columns
        val side = (cell * 0.96f).roundToInt()
        val step = (side * 0.93f).roundToInt()
        val placed = items.map { it.measure(Constraints(maxWidth = side, maxHeight = side)) }
        val rows = (stamps.size + columns - 1) / columns
        layout(width, if (rows == 0) 0 else step * (rows - 1) + side + (cell * 0.12f).roundToInt()) {
            placed.forEachIndexed { i, item ->
                val row = i / columns
                val shift = Random(stamps[i].id.hashCode() + 11)
                // A last row that isn't full stands in the middle.
                val short = if (row == rows - 1) (columns * rows - stamps.size) * cell / 2 else 0
                val x = short + i % columns * cell + (cell - item.width) / 2 + ((shift.nextFloat() - 0.5f) * cell * 0.07f).roundToInt()
                val y = row * step + (if (i % columns % 2 == 1) cell * 0.09f else 0f).roundToInt() + (shift.nextFloat() * cell * 0.03f).roundToInt()
                item.place(x, y)
            }
        }
    }
}

// The drawing itself works on any Android canvas, so that a picture to share can carry the same stamps.

internal class ArtFonts(context: android.content.Context) {
    val regular: Typeface? = ResourcesCompat.getFont(context, R.font.anek_bangla_regular)
    val medium: Typeface? = ResourcesCompat.getFont(context, R.font.anek_bangla_medium)
    val strong: Typeface? = ResourcesCompat.getFont(context, R.font.anek_bangla_semibold)
    val bold: Typeface? = ResourcesCompat.getFont(context, R.font.anek_bangla_bold)
}

private fun isBengali(text: String) = text.any { it in 'ঀ'..'৿' }
private fun shownIn(text: String) = if (isBengali(text)) text else text.uppercase()

/** Draws a stamp into a square [side] wide. The canvas needs a layer of its own, because worn spots are cut out of the ink. */
internal fun drawStamp(canvas: Canvas, side: Float, art: StampArt, shape: StampShape, ink: Int, fonts: ArtFonts, words: Words) {
    canvas.save()
    canvas.scale(side / 200f, side / 200f)
    val pen = StampPen(canvas, ink, fonts)
    val place = shownIn(art.place); val country = shownIn(art.country)
    val from = Dates.parse(art.from); val to = Dates.parse(art.to)
    val days = shownIn(when {
        art.from == art.to -> Dates.show(from, "d MMM", words.locale)
        from.month == to.month && from.year == to.year -> Dates.show(from, "d", words.locale) + "–" + Dates.show(to, "d MMM", words.locale)
        else -> Dates.show(from, "d MMM", words.locale) + " – " + Dates.show(to, "d MMM", words.locale)
    })
    val year = Dates.show(to, "yyyy", words.locale)
    val motif = motifOf(art.themes, art.iso)
    when (shape) {
        StampShape.ROUND -> {
            canvas.drawCircle(100f, 100f, 92f, pen.line(4.5f)); canvas.drawCircle(100f, 100f, 86f, pen.line(1.3f)); canvas.drawCircle(100f, 100f, 60f, pen.line(1.3f))
            pen.around(place, 100f, 100f, 65.5f, 25f, 156f, true); pen.around(country, 100f, 100f, 66.5f, 14f, 130f, false)
            pen.star(28f, 108f); pen.star(172f, 108f)
            pen.motif(motif, 100f, 74f, 38f); pen.write(days, 100f, 116f, 23f, 108f, fonts.bold); pen.write(year, 100f, 136f, 16f, 70f, fonts.medium)
        }
        StampShape.OVAL -> {
            canvas.drawOval(5f, 34f, 195f, 166f, pen.line(4.5f)); canvas.drawOval(11f, 40f, 189f, 160f, pen.line(1.3f))
            pen.motif(motif, 100f, 62f, 30f)
            pen.write(place, 100f, 105f, 30f, 150f, fonts.bold); pen.rule(30f, 112f, 170f); pen.write("$days $year", 100f, 130f, 16f, 122f, fonts.strong); pen.write(country, 100f, 147f, 12f, 92f, fonts.medium)
        }
        StampShape.TICKET -> {
            val edge = Path().apply {
                // Bites out of the corners and out of the middle of both short sides.
                moveTo(16f, 32f); lineTo(184f, 32f); arcTo(RectF(184f, 22f, 204f, 42f), 180f, -90f); lineTo(194f, 85f); arcTo(RectF(184f, 85f, 204f, 105f), 270f, -180f); lineTo(194f, 148f); arcTo(RectF(184f, 148f, 204f, 168f), 270f, -90f)
                lineTo(16f, 158f); arcTo(RectF(-4f, 148f, 16f, 168f), 0f, -90f); lineTo(6f, 105f); arcTo(RectF(-4f, 85f, 16f, 105f), 90f, -180f); lineTo(6f, 42f); arcTo(RectF(-4f, 22f, 16f, 42f), 90f, -90f); close()
            }
            canvas.drawPath(edge, pen.line(4f))
            canvas.drawLine(135f, 42f, 135f, 149f, pen.dashed(1.6f))
            pen.write(country, 74f, 58f, 13f, 104f, fonts.medium); pen.write(place, 74f, 91f, 27f, 108f, fonts.bold); pen.rule(24f, 101f, 124f); pen.write(days, 74f, 123f, 18f, 106f, fonts.strong); pen.write(year, 74f, 142f, 15f, 70f, fonts.medium)
            pen.motif(motif, 162f, 78f, 34f); pen.write(art.iso.ifBlank { "★" }, 162f, 129f, 25f, 40f, fonts.bold)
        }
        StampShape.OCTAGON -> {
            for ((inset, wide) in listOf(8f to 4.5f, 15f to 1.3f)) canvas.drawPath(Path().apply {
                val a = inset; val b = 200 - inset; val cut = 54f - inset * 0.4f
                moveTo(a + cut, a); lineTo(b - cut, a); lineTo(b, a + cut); lineTo(b, b - cut); lineTo(b - cut, b); lineTo(a + cut, b); lineTo(a, b - cut); lineTo(a, a + cut); close()
            }, pen.line(wide))
            pen.motif(motif, 100f, 48f, 38f)
            canvas.drawRect(17f, 76f, 183f, 116f, pen.fill)
            pen.write(place, 100f, 105f, 27f, 154f, fonts.bold, hollow = true)
            pen.write(days, 100f, 139f, 20f, 140f, fonts.bold); pen.write(country, 100f, 157f, 13f, 116f, fonts.medium); pen.write(year, 100f, 175f, 14f, 74f, fonts.strong)
        }
        StampShape.ARCH -> {
            for ((inset, wide) in listOf(0f to 4.5f, 7f to 1.3f)) canvas.drawPath(Path().apply {
                moveTo(28f + inset, 190f - inset); lineTo(28f + inset, 82f); arcTo(RectF(28f + inset, 10f + inset, 172f - inset, 154f - inset), 180f, 180f); lineTo(172f - inset, 190f - inset); close()
            }, pen.line(wide))
            pen.around(country, 100f, 82f, 50f, 12.5f, 138f, true)
            pen.motif(motif, 100f, 77f, 46f)
            pen.rule(35f, 112f, 165f); pen.write(place, 100f, 137f, 25f, 120f, fonts.bold); pen.rule(35f, 145f, 165f); pen.write(days, 100f, 163f, 16f, 118f, fonts.strong); pen.write(year, 100f, 179f, 13f, 70f, fonts.medium)
        }
        StampShape.POSTAGE -> {
            val edge = Path().apply {
                // Eight holes along the short side, ten along the long one.
                val l = 26f; val t = 8f; val r = 174f; val b = 192f; val h = (r - l) / 16; val v = (b - t) / 20
                moveTo(l, t)
                for (i in 0 until 8) { lineTo(l + h * (2 * i + 0.5f), t); arcTo(RectF(l + h * (2 * i + 0.5f), t - h / 2, l + h * (2 * i + 1.5f), t + h / 2), 180f, -180f) }; lineTo(r, t)
                for (i in 0 until 10) { lineTo(r, t + v * (2 * i + 0.5f)); arcTo(RectF(r - v / 2, t + v * (2 * i + 0.5f), r + v / 2, t + v * (2 * i + 1.5f)), 270f, -180f) }; lineTo(r, b)
                for (i in 0 until 8) { lineTo(r - h * (2 * i + 0.5f), b); arcTo(RectF(r - h * (2 * i + 1.5f), b - h / 2, r - h * (2 * i + 0.5f), b + h / 2), 0f, -180f) }; lineTo(l, b)
                for (i in 0 until 10) { lineTo(l, b - v * (2 * i + 0.5f)); arcTo(RectF(l - v / 2, b - v * (2 * i + 1.5f), l + v / 2, b - v * (2 * i + 0.5f)), 90f, -180f) }; close()
            }
            canvas.drawPath(edge, pen.line(2.4f)); canvas.drawRect(38f, 20f, 162f, 180f, pen.line(1.3f))
            canvas.drawRect(44f, 26f, 156f, 112f, pen.fill)
            pen.motif(motif, 100f, 70f, 66f, hollow = true)
            pen.write(place, 100f, 139f, 24f, 112f, fonts.bold); pen.write(country, 100f, 154f, 12f, 108f, fonts.medium); pen.write("$days $year", 100f, 172f, 13f, 110f, fonts.strong)
        }
    }
    canvas.restore()
    wear(canvas, side, art.id.hashCode())
}

private class StampPen(val canvas: Canvas, val ink: Int, val fonts: ArtFonts) {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val cut = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    fun line(wide: Float) = Paint(fill).apply { style = Paint.Style.STROKE; strokeWidth = wide; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    fun dashed(wide: Float) = line(wide).apply { strokeCap = Paint.Cap.BUTT; pathEffect = android.graphics.DashPathEffect(floatArrayOf(5f, 4f), 0f) }
    fun rule(from: Float, y: Float, to: Float) = canvas.drawLine(from, y, to, y, line(1.3f))
    fun star(x: Float, y: Float) = canvas.drawPath(Path().apply { for (i in 0 until 10) { val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5; val r = if (i % 2 == 0) 5.5f else 2.4f; if (i == 0) moveTo(x + r * cos(a), y + r * sin(a)) else lineTo(x + r * cos(a), y + r * sin(a)) }; close() }, fill)

    fun write(text: String, x: Float, base: Float, size: Float, room: Float, font: Typeface?, hollow: Boolean = false) {
        val paint = Paint(fill).apply { typeface = font; textAlign = Paint.Align.CENTER; if (hollow) xfermode = cut }
        // Bengali letters reach further up and down at the same size.
        canvas.drawText(paint.fitted(text, if (isBengali(text)) size * 0.88f else size, room), x, base, paint)
    }

    /**
     * Writes along a circle, over the top or under the bottom, over at most [sweep] degrees. Letters go one by one, but
     * a Bengali consonant keeps its signs, which must never be turned apart.
     */
    fun around(text: String, x: Float, y: Float, radius: Float, size: Float, sweep: Float, top: Boolean) {
        if (text.isBlank()) return
        val paint = Paint(fill).apply { typeface = fonts.bold; textAlign = Paint.Align.CENTER }
        val bengali = isBengali(text)
        val space = if (bengali) 0f else size * 0.12f
        val room = radius * sweep / 57.2958f
        val shown = paint.fitted(text, if (bengali) size * 0.84f else size, room - space * text.length)
        val parts = clusters(shown)
        val wide = parts.map { paint.measureText(it) + space }
        val reach = if (top) radius else radius + paint.textSize * 0.72f
        // Bengali letters hang from a line, and it is there that they have to touch.
        val along = if (!bengali) reach else if (top) reach + paint.textSize * 0.42f else reach - paint.textSize * 0.42f
        var at = -wide.sum() / 2
        parts.forEachIndexed { i, part ->
            val angle = (at + wide[i] / 2) / along * 57.2958f; at += wide[i]
            canvas.save(); canvas.translate(x, y)
            if (top) { canvas.rotate(angle); canvas.drawText(part, 0f, -radius, paint) } else { canvas.rotate(-angle); canvas.drawText(part, 0f, reach, paint) }
            canvas.restore()
        }
    }

    fun motif(motif: Motif, x: Float, y: Float, size: Float, hollow: Boolean = false) {
        canvas.save(); canvas.translate(x, y); canvas.scale(size / 60f, size / 60f)
        val solid = Paint(fill).apply { if (hollow) xfermode = cut }
        drawMotif(canvas, motif, solid, Paint(solid).apply { style = Paint.Style.STROKE; strokeWidth = 3.4f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND })
        canvas.restore()
    }
}

/** Sets the size so that [text] fits into [room]. What would get too small to read is shortened instead. */
internal fun Paint.fitted(text: String, size: Float, room: Float, least: Float = 0.5f): String {
    textSize = size
    val wide = measureText(text)
    if (wide <= room) return text
    textSize = size * max(least, room / wide)
    // Letters don't shrink quite evenly, so the first guess can be a hair too wide.
    while (measureText(text) > room && textSize > size * least) textSize *= 0.97f
    if (measureText(text) <= room) return text
    val parts = clusters(text).toMutableList()
    while (parts.size > 1 && measureText(parts.joinToString("").trimEnd() + "…") > room) parts.removeAt(parts.lastIndex)
    return parts.joinToString("").trimEnd() + "…"
}

internal fun clusters(text: String): List<String> = buildList {
    val breaks = BreakIterator.getCharacterInstance().apply { setText(text) }
    var from = breaks.first(); var to = breaks.next()
    while (to != BreakIterator.DONE) {
        val part = text.substring(from, to)
        // Java ends a cluster after a hasanta, although the next consonant joins it.
        if (isNotEmpty() && last().endsWith('্')) this[lastIndex] = last() + part else add(part)
        from = to; to = breaks.next()
    }
}

/** Spots the ink didn't reach, and a side that was pressed less. */
private fun wear(canvas: Canvas, side: Float, seed: Int) {
    val random = Random(seed + 5)
    val out = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    canvas.drawRect(0f, 0f, side, side, Paint().apply {
        xfermode = out
        shader = BitmapShader(Worn.tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply { setLocalMatrix(Matrix().apply { setRotate(random.nextInt(360).toFloat()); postScale(side / 260f, side / 260f); postTranslate(random.nextFloat() * side, random.nextFloat() * side) }) }
    })
    val a = random.nextFloat() * 2 * PI.toFloat(); val half = side / 2
    canvas.drawRect(0f, 0f, side, side, Paint().apply {
        xfermode = out
        shader = LinearGradient(half - half * cos(a), half - half * sin(a), half + half * cos(a), half + half * sin(a), intArrayOf(0x00000000, 0x08000000, 0x4A000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    })
}

private object Worn {
    /** Soft patches with a fine grain, repeating without a seam. Made once. */
    val tile: Bitmap by lazy {
        val n = 256; val random = Random(20)
        fun noise(cells: Int): (Int, Int) -> Float {
            val grid = FloatArray(cells * cells) { random.nextFloat() }
            return { x, y ->
                val fx = x * cells / n.toFloat(); val fy = y * cells / n.toFloat(); val ix = fx.toInt(); val iy = fy.toInt()
                fun at(a: Int, b: Int) = grid[a % cells + b % cells * cells]
                val u = (fx - ix).let { it * it * (3 - 2 * it) }; val v = (fy - iy).let { it * it * (3 - 2 * it) }
                (at(ix, iy) * (1 - u) + at(ix + 1, iy) * u) * (1 - v) + (at(ix, iy + 1) * (1 - u) + at(ix + 1, iy + 1) * u) * v
            }
        }
        val patches = noise(6); val spots = noise(48); val grain = noise(128)
        val pixels = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val bare = (patches(x, y) * 0.55f + spots(x, y) * 0.3f + grain(x, y) * 0.35f - 0.74f) * 4f
            val fleck = (grain(x, y) * 0.6f + spots(x, y) * 0.5f - 0.88f) * 7f
            (max(bare, fleck).coerceIn(0f, 0.68f) * 255).toInt() shl 24
        }
        Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
    }
}

internal enum class Motif { PLANE, BEACH, PEAKS, SKYLINE, LEAF, DOME, PAGODA, COLUMNS, WHEEL }

private val tiered = setOf("JP", "CN", "KR", "TW", "NP", "BT", "TH", "LA", "KH", "VN", "MM", "ID", "LK")
private val domed = setOf("BD", "PK", "TR", "SA", "AE", "QA", "OM", "MA", "UZ", "AZ", "IN", "MY", "MV", "BH", "KW", "IR")

/** A sign that fits what a place is known for. For culture and food it follows how people build there. */
internal fun motifOf(themes: List<String>, iso: String = ""): Motif = when (themes.firstOrNull()) {
    "beach", "romance" -> Motif.BEACH; "mountains", "adventure" -> Motif.PEAKS; "city", "shopping" -> Motif.SKYLINE; "nature", "wildlife" -> Motif.LEAF
    "faith" -> if (iso in tiered - "ID") Motif.PAGODA else Motif.DOME; "culture", "food" -> when (iso) { in tiered -> Motif.PAGODA; in domed -> Motif.DOME; else -> Motif.COLUMNS } "family" -> Motif.WHEEL; else -> Motif.PLANE
}

/** Small signs around 0, 0 that fit into 60 × 44. */
private fun drawMotif(canvas: Canvas, motif: Motif, fill: Paint, line: Paint) {
    fun path(vararg p: Float) = Path().apply { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]); close() }
    fun waves(y: Float) = Path().apply { moveTo(-28f, y); for (i in 0 until 4) { val x = -28f + i * 14; quadTo(x + 3.5f, y - 6, x + 7, y); quadTo(x + 10.5f, y + 6, x + 14, y) } }
    when (motif) {
        Motif.PLANE -> { canvas.save(); canvas.rotate(58f); canvas.scale(2.1f, 2.1f); canvas.drawPath(planeShape(), fill); canvas.restore() }
        Motif.BEACH -> {
            canvas.drawArc(-13f, -18f, 13f, 8f, 180f, 180f, true, fill)
            for (i in 0..4) { val a = PI.toFloat() * (1 + i / 4f); canvas.drawLine(17 * cos(a), -5 + 17 * sin(a), 22 * cos(a), -5 + 22 * sin(a), line) }
            canvas.drawPath(waves(5f), line); canvas.drawPath(waves(14f), line)
        }
        Motif.PEAKS -> { canvas.drawPath(path(-30f, 20f, -8f, -18f, 2f, -2f, 9f, -11f, 30f, 20f), line); canvas.drawPath(path(-16f, -4f, -8f, -18f, 0.5f, -4.5f, -4f, -1f, -8f, -5f, -12f, -0.5f), fill); canvas.drawCircle(21f, -15f, 4.5f, fill) }
        Motif.SKYLINE -> {
            canvas.drawRect(-28f, -2f, -17f, 20f, fill); canvas.drawRect(-14f, -14f, -4f, 20f, fill); canvas.drawPath(path(-1f, 20f, -1f, -10f, 5f, -20f, 11f, -10f, 11f, 20f), fill); canvas.drawRect(14f, 2f, 28f, 20f, fill)
            canvas.drawLine(5f, -20f, 5f, -25f, line)
        }
        Motif.LEAF -> { canvas.drawPath(Path().apply { moveTo(-20f, 18f); cubicTo(-28f, -14f, 4f, -26f, 26f, -20f); cubicTo(28f, 6f, 8f, 28f, -20f, 18f); close() }, line); canvas.drawPath(Path().apply { moveTo(-27f, 23f); quadTo(-8f, 0f, 14f, -10f); moveTo(-8f, 4f); lineTo(-9f, -9f); moveTo(-4f, 1f); lineTo(9f, 3f) }, line) }
        Motif.DOME -> {
            canvas.drawPath(Path().apply { moveTo(-14f, 4f); cubicTo(-20f, -9f, -5f, -11f, 0f, -20f); cubicTo(5f, -11f, 20f, -9f, 14f, 4f); close() }, fill); canvas.drawRect(-17f, 7f, 17f, 20f, fill)
            for (x in listOf(-25f, 25f)) { canvas.drawRect(x - 2.6f, -8f, x + 2.6f, 20f, fill); canvas.drawPath(path(x - 4f, -8f, x, -17f, x + 4f, -8f), fill) }
        }
        Motif.COLUMNS -> { canvas.drawPath(path(-26f, -8f, 0f, -22f, 26f, -8f), fill); for (x in listOf(-19f, -6.5f, 6.5f, 19f)) canvas.drawRect(x - 2.6f, -5f, x + 2.6f, 15f, fill); canvas.drawRect(-26f, 16f, 26f, 20f, fill) }
        Motif.PAGODA -> {
            for ((half, y) in listOf(12f to -12f, 19f to 0f, 26f to 12f)) {
                canvas.drawPath(Path().apply { moveTo(-half, y - 1); quadTo(-half * 0.45f, y - 1.5f, -half * 0.36f, y - 8); lineTo(half * 0.36f, y - 8); quadTo(half * 0.45f, y - 1.5f, half, y - 1); lineTo(half - 2, y + 1.6f); lineTo(2 - half, y + 1.6f); close() }, fill)
                canvas.drawRect(-half * 0.55f, y + 1f, half * 0.55f, y + 5f, fill)
            }
            canvas.drawRect(-14f, 14f, -8f, 21f, fill); canvas.drawRect(8f, 14f, 14f, 21f, fill); canvas.drawRect(-3f, 14f, 3f, 21f, fill); canvas.drawLine(0f, -20f, 0f, -26f, line)
        }
        Motif.WHEEL -> { canvas.drawCircle(0f, -4f, 17f, line); for (i in 0 until 8) { val a = i * PI.toFloat() / 4; canvas.drawLine(0f, -4f, 17 * cos(a), -4 + 17 * sin(a), Paint(line).apply { strokeWidth = 1.8f }); canvas.drawCircle(17 * cos(a), -4 + 17 * sin(a), 3.6f, fill) }; canvas.drawPath(Path().apply { moveTo(-13f, 21f); lineTo(0f, -4f); lineTo(13f, 21f) }, line) }
    }
}

/** A plane seen from above, pointing up, 20 across. */
internal fun planeShape() = Path().apply {
    moveTo(0f, -10f); cubicTo(1.3f, -10f, 1.6f, -7.5f, 1.6f, -5.5f); lineTo(1.6f, -2.6f); lineTo(10f, 2.6f); lineTo(10f, 4.6f); lineTo(1.6f, 2.2f); lineTo(1.3f, 6.6f)
    lineTo(4f, 8.6f); lineTo(4f, 10f); lineTo(0f, 8.9f); lineTo(-4f, 10f); lineTo(-4f, 8.6f); lineTo(-1.3f, 6.6f); lineTo(-1.6f, 2.2f); lineTo(-10f, 4.6f); lineTo(-10f, 2.6f)
    lineTo(-1.6f, -2.6f); lineTo(-1.6f, -5.5f); cubicTo(-1.6f, -7.5f, -1.3f, -10f, 0f, -10f); close()
}

/** The view on a sticker, in hues of the theme. It looks the same by day and by night, like a printed thing. */
internal fun drawSticker(canvas: Canvas, side: Float, art: StampArt, scheme: ColorScheme, fonts: ArtFonts) {
    val random = Random(art.id.hashCode() + 1)
    canvas.save(); canvas.scale(side / 200f, side / 200f)
    val cut = Path().apply { when (random.nextInt(3)) {
        0 -> addCircle(100f, 94f, 78f, Path.Direction.CW)
        1 -> addRoundRect(RectF(26f, 18f, 174f, 168f), 40f, 40f, Path.Direction.CW)
        else -> { moveTo(28f, 168f); lineTo(28f, 88f); arcTo(RectF(28f, 16f, 172f, 160f), 180f, 180f); lineTo(172f, 168f); close() }
    } }
    val ribbon = RectF(12f, 134f, 188f, 172f)
    val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; style = Paint.Style.FILL_AND_STROKE; strokeWidth = 13f; strokeJoin = Paint.Join.ROUND }
    val whole = Path(cut).apply { op(Path().apply { addRoundRect(ribbon, 14f, 14f, Path.Direction.CW) }, Path.Op.UNION) }
    canvas.drawPath(whole, Paint(paper).apply { setShadowLayer(5f, 0f, 2.5f, 0x55000000) })
    canvas.drawPath(whole, paper)
    canvas.save(); canvas.clipPath(cut)
    drawView(canvas, RectF(20f, 12f, 180f, 172f), motifOf(art.themes, art.iso), scheme, random)
    canvas.restore()
    canvas.drawRoundRect(ribbon, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = scheme.primary.tuned(0.80f, 0.74f).toArgb() })
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; typeface = fonts.bold; textAlign = Paint.Align.CENTER }
    val name = text.fitted(shownIn(art.place), 25f, 160f)
    canvas.drawText(name, 100f, 153f + text.textSize * 0.36f, text)
    canvas.restore()
}

/** A drawn view for places without a photo: sun, sky and what the [motif] stands for. */
internal fun drawView(canvas: Canvas, box: RectF, motif: Motif, scheme: ColorScheme, random: Random) {
    val red = scheme.primary; val green = scheme.secondary; val gold = scheme.tertiary
    val dusk = random.nextBoolean()
    val sky = if (dusk) red.tuned(0.62f, 0.90f) to gold.tuned(0.40f, 1f) else green.tuned(0.55f, 0.72f) to gold.tuned(0.22f, 1f)
    val far = if (dusk) red.tuned(0.52f, 0.62f) else green.tuned(0.46f, 0.66f)
    val near = if (dusk) red.tuned(0.62f, 0.34f) else green.tuned(0.82f, 0.36f)
    val w = box.width(); val h = box.height()
    canvas.save(); canvas.translate(box.left, box.top)
    fun fill(color: Color) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toArgb() }
    canvas.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h * 0.72f, sky.first.toArgb(), sky.second.toArgb(), Shader.TileMode.CLAMP) })
    val sun = w * (0.28f + random.nextFloat() * 0.44f)
    val s = min(w, h)
    canvas.drawCircle(sun, h * 0.42f, s * 0.21f, fill(Color.White.copy(alpha = 0.22f))); canvas.drawCircle(sun, h * 0.42f, s * 0.145f, fill(Color(0xFFFFF6DC)))
    fun hills(level: Float, swing: Float, turn: Float, waves: Float, color: Color) = canvas.drawPath(Path().apply {
        moveTo(0f, h); for (i in 0..48) { val x = i / 48f; lineTo(x * w, h * (level - swing * (sin(x * waves + turn) * 0.7f + sin(x * waves * 2.3f + turn) * 0.3f))) }; lineTo(w, h); close()
    }, fill(color))
    fun shape(color: Color, vararg p: Float) = canvas.drawPath(Path().apply { moveTo(p[0] * w, p[1] * h); for (i in 2 until p.size step 2) lineTo(p[i] * w, p[i + 1] * h); close() }, fill(color))
    val turn = random.nextFloat() * 6
    when (motif) {
        Motif.BEACH, Motif.PLANE -> {
            hills(0.60f, 0.05f, turn, 5f, lerp(far, sky.second, 0.35f))
            canvas.drawRect(0f, h * 0.60f, w, h, Paint().apply { shader = LinearGradient(0f, h * 0.6f, 0f, h, green.tuned(0.50f, 0.74f).toArgb(), green.tuned(0.78f, 0.50f).toArgb(), Shader.TileMode.CLAMP) })
            for (i in 0..5) { val y = h * (0.635f + i * 0.045f); val half = w * (0.10f - i * 0.012f); canvas.drawRoundRect(sun - half, y, sun + half, y + h * 0.012f, h, h, fill(Color.White.copy(alpha = 0.55f))) }
            canvas.drawPath(Path().apply { moveTo(0f, h * 0.88f); quadTo(w * 0.35f, h * 0.70f, w, h * 0.90f); lineTo(w, h); lineTo(0f, h); close() }, fill(gold.tuned(0.36f, 0.98f)))
            palm(canvas, w * 0.20f, h * 0.84f, s * 0.46f, fill(near))
        }
        Motif.PEAKS -> {
            shape(lerp(far, sky.second, 0.4f), 0f, 0.66f, 0.18f, 0.44f, 0.34f, 0.58f, 0.52f, 0.36f, 0.76f, 0.60f, 1f, 0.42f, 1f, 1f, 0f, 1f)
            shape(far, 0f, 0.80f, 0.30f, 0.40f, 0.46f, 0.60f, 0.64f, 0.34f, 1f, 0.78f, 1f, 1f, 0f, 1f)
            shape(Color(0xFFFFFAF0), 0.64f, 0.34f, 0.735f, 0.457f, 0.69f, 0.49f, 0.645f, 0.455f, 0.60f, 0.49f, 0.555f, 0.464f); shape(Color(0xFFFFFAF0), 0.30f, 0.40f, 0.38f, 0.50f, 0.335f, 0.53f, 0.295f, 0.495f, 0.25f, 0.53f, 0.225f, 0.50f)
            hills(0.80f, 0.045f, turn, 5f, near)
        }
        Motif.SKYLINE, Motif.WHEEL -> {
            for (row in 0..1) { var x = -0.02f; while (x < 1f) { val wide = 0.07f + random.nextFloat() * 0.07f; val top = (if (row == 0) 0.40f else 0.56f) + random.nextFloat() * 0.20f; canvas.drawRect(x * w, top * h, (x + wide) * w, h, fill(if (row == 0) lerp(far, sky.second, 0.25f) else near))
                if (row == 1) for (i in 0..5) if (random.nextInt(3) > 0) canvas.drawRect((x + 0.018f) * w, (top + 0.03f + i * 0.05f) * h, (x + 0.034f) * w, (top + 0.05f + i * 0.05f) * h, fill(gold.tuned(0.45f, 1f)))
                x += wide + 0.012f } }
            if (motif == Motif.WHEEL) { canvas.save(); canvas.translate(w * 0.62f, h * 0.52f); canvas.scale(s / 75f, s / 75f); val dark = fill(red.tuned(0.75f, 0.80f)); drawMotif(canvas, motif, dark, Paint(dark).apply { style = Paint.Style.STROKE; strokeWidth = 2.6f; strokeCap = Paint.Cap.ROUND }); canvas.restore() }
        }
        Motif.LEAF -> { hills(0.62f, 0.06f, turn, 4f, lerp(far, sky.second, 0.3f)); hills(0.72f, 0.06f, turn + 2, 5f, far)
            for (i in 0..8) { val x = i / 8f + random.nextFloat() * 0.05f; val tall = 0.20f + random.nextFloat() * 0.16f; for (k in 0..2) shape(near, x - 0.075f + k * 0.014f, 0.86f - k * tall * 0.27f, x, 0.86f - tall * 0.55f - k * tall * 0.27f, x + 0.075f - k * 0.014f, 0.86f - k * tall * 0.27f) }
            hills(0.86f, 0.02f, turn, 5f, near) }
        Motif.DOME, Motif.PAGODA, Motif.COLUMNS -> { hills(0.68f, 0.04f, turn, 5f, lerp(far, sky.second, 0.3f)); canvas.save(); canvas.translate(w * 0.5f, h * 0.60f); canvas.scale(s / 68f, s / 68f); val dark = fill(near); drawMotif(canvas, motif, dark, Paint(dark).apply { style = Paint.Style.STROKE; strokeWidth = 3.4f }); canvas.restore(); hills(0.84f, 0.015f, turn, 5f, near) }
    }
    canvas.restore()
}

private fun palm(canvas: Canvas, x: Float, y: Float, tall: Float, fill: Paint) {
    canvas.save(); canvas.translate(x, y); canvas.scale(tall / 100, tall / 100)
    canvas.drawPath(Path().apply { moveTo(-4f, 6f); quadTo(4f, -45f, 21f, -88f); lineTo(26f, -86f); quadTo(12f, -44f, 6f, 6f); close() }, fill)
    for ((dx, dy, bend) in listOf(Triple(44f, 12f, -26f), Triple(36f, -22f, -20f), Triple(-32f, -22f, -26f), Triple(-42f, 10f, -28f), Triple(-24f, 32f, -12f), Triple(30f, 32f, -10f)))
        canvas.drawPath(Path().apply { moveTo(23f, -88f); quadTo(23 + dx * 0.5f, -88 + dy * 0.5f + bend, 23 + dx, -88 + dy); quadTo(23 + dx * 0.45f, -88 + dy * 0.5f + bend * 0.35f, 23f, -84f); close() }, fill)
    canvas.restore()
}
