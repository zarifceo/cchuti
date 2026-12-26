package app.chhuti.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.widget.Toast
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.core.content.FileProvider
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.*
import kotlin.random.Random

/** A city on a picture to share. [by] is how one gets there from the city before, as in the plan. */
@Immutable internal data class ShareStop(val name: String, val lat: Double, val lon: Double, val code: String = "", val by: String = "")

/** Everything a picture says. It holds no traveller's name, no cost and no booking, so nothing private can slip out. */
@Immutable internal data class ShareCard(
    val title: String, val country: String, val iso: String, val from: ShareStop?, val stops: List<ShareStop>, val start: String, val end: String,
    val people: Int, val places: Int, val themes: List<String> = emptyList(), val photo: Bitmap? = null,
    /** The finished line that names the photographer and the license. It has to be there whenever the photo's license asks for it. */
    val credit: String = "", val note: String = "",
) {
    val days get() = Dates.tripDays(start, end)
    /** From home through every city in straight lines, one way. */
    val km get() = (listOfNotNull(from) + stops).zipWithNext { a, b -> Place("", "", a.lat, a.lon).distance(Place("", "", b.lat, b.lon)) }.sum().roundToInt()
    /** A route needs two ends. */
    val styles get() = ShareStyle.entries.filter { it != ShareStyle.ROUTE || stops.size + (if (from == null) 0 else 1) >= 2 }
}

internal enum class ShareStyle(@StringRes val label: Int) { PASS(R.string.art_style_pass), POSTCARD(R.string.art_style_postcard), ROUTE(R.string.art_style_route) }

/** What a trip's picture says, in the language of [words]. [credit] is the line for [photo], see R.string.photo_by. */
internal fun Trip.shareCard(atlas: Atlas, words: Words, photo: Bitmap? = null, credit: String = "", note: String = "", home: Place? = atlas.guide("dhaka")?.place): ShareCard {
    fun stop(place: Place, by: String) = ShareStop(atlas.nameOf(place, words.bengali), place.lat, place.lon, atlas.guideFor(place)?.airport.orEmpty(), by.takeUnless { it == "None" }.orEmpty())
    val stays = stays().filter { it.city != null }
    val stops = if (stays.isEmpty()) listOfNotNull(basePlace()?.let { stop(it, "") }) else stays.map { stop(it.city!!, it.arriveBy) }
    val country = atlas.country(mainCountry(atlas)) ?: atlas.countryOf(basePlace())
    val first = stays.firstOrNull()?.city ?: basePlace()
    return ShareCard(name, country?.let { if (words.bengali) it.nameBn else it.name } ?: basePlace()?.area.orEmpty(), country?.iso.orEmpty(),
        home?.takeIf { first != null && it.distance(first) > 30 }?.let { stop(it, "") }, stops, startDate, endDate, travellers.size, this.stops.map { it.place }.distinct().size,
        atlas.guideFor(basePlace())?.themes.orEmpty(), photo, credit, note)
}

/** The picture as it will be sent, at any size. */
@Composable internal fun ShareCardPicture(card: ShareCard, style: ShareStyle, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val world by produceState<World?>(null, style) { if (style == ShareStyle.ROUTE) value = World.region(context.assets) }
    val painter = remember(card, style, scheme, context, world) { SharePainter(card, scheme, Words(context), world) }
    val label = t(R.string.art_card, t(style.label), card.title)
    Canvas(modifier.aspectRatio(ShareCards.WIDTH / ShareCards.HEIGHT.toFloat()).semantics { contentDescription = label; role = Role.Image }) {
        drawIntoCanvas { it.nativeCanvas.withSave { scale(size.width / ShareCards.WIDTH, size.width / ShareCards.WIDTH); clipRect(0f, 0f, ShareCards.WIDTH.toFloat(), ShareCards.HEIGHT.toFloat()); painter.draw(this, style) } }
    }
}

internal object ShareCards {
    const val WIDTH = 1080
    const val HEIGHT = 1920

    suspend fun render(context: Context, card: ShareCard, style: ShareStyle, scheme: ColorScheme): Bitmap {
        val world = if (style == ShareStyle.ROUTE) World.region(context.assets) else null
        return withContext(Dispatchers.Default) { Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888).also { SharePainter(card, scheme, Words(context), world).draw(Canvas(it), style) } }
    }

    /** Writes the picture where the app's FileProvider can hand it out. Pictures older than a day are removed. */
    suspend fun save(context: Context, picture: Bitmap, title: String): File = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "exports")
        folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.deleteRecursively() }
        val name = title.replace(Regex("[^\\p{L}\\p{N}\\p{M}]+"), "-").trim('-').take(50).ifBlank { "trip" }
        val own = File(folder, System.nanoTime().toString())
        if (!own.mkdirs()) throw IOException("No folder for the picture")
        File(own, "$name.png").also { file -> file.outputStream().use { if (!picture.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("No picture") } }
    }

    /** Makes the picture and opens the phone's share sheet. Says so when there is no room for it. */
    suspend fun share(context: Context, card: ShareCard, style: ShareStyle, scheme: ColorScheme) {
        try {
            val picture = render(context, card, style, scheme)
            val file = save(context, picture, card.title)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, card.title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // The share sheet shows a preview of what is in the clip.
            send.clipData = ClipData.newUri(context.contentResolver, card.title, uri)
            context.start(Intent.createChooser(send, context.getString(R.string.art_share)))
        } catch (_: IOException) { Toast.makeText(context, R.string.art_failed, Toast.LENGTH_LONG).show() }
    }
}

/** Draws on a canvas of 1080 × 1920. */
internal class SharePainter(private val card: ShareCard, private val scheme: ColorScheme, private val words: Words, private val world: World?) {
    private val fonts = ArtFonts(words.context)
    private val wide = ShareCards.WIDTH.toFloat()
    private val high = ShareCards.HEIGHT.toFloat()
    private val gold = scheme.tertiary.tuned(0.72f, 0.95f)
    private val red = scheme.primary.tuned(0.82f, 0.72f)
    private val ink = scheme.onSurface
    private val soft = scheme.onSurfaceVariant
    private val paper = scheme.surfaceContainerLowest
    private val stamp = StampArt(card.stops.firstOrNull()?.name ?: card.title, card.country, card.iso, card.start, card.end, card.themes, "${card.iso}/${card.title}/${card.start}")
    private val dates = run {
        val from = Dates.parse(card.start); val to = Dates.parse(card.end)
        fun show(day: java.time.LocalDate, pattern: String) = Dates.show(day, pattern, words.locale)
        when {
            from == to -> words.date(card.start)
            from.year == to.year && from.month == to.month -> show(from, "d") + "–" + words.date(card.end)
            from.year == to.year -> show(from, "d MMM") + " – " + words.date(card.end)
            else -> words.date(card.start) + " – " + words.date(card.end)
        }
    }
    private fun counted(@PluralsRes name: Int, count: Int) = words.context.resources.getQuantityString(name, count) to words.num(count)

    fun draw(canvas: Canvas, style: ShareStyle) = when (style) { ShareStyle.PASS -> pass(canvas); ShareStyle.POSTCARD -> postcard(canvas); ShareStyle.ROUTE -> route(canvas) }

    private fun fill(color: Color) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toArgb() }
    private fun line(color: Color, width: Float) = fill(color).apply { style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private fun text(size: Float, color: Color, font: Typeface? = fonts.regular) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color.toArgb(); typeface = font }
    /** Latin small capitals need air between them. Bengali letters must stay joined. */
    private fun TextPaint.spaced() = apply { if (!words.bengali) letterSpacing = 0.12f }

    private fun Canvas.write(text: String, x: Float, base: Float, paint: TextPaint, room: Float, align: Paint.Align = Paint.Align.LEFT) {
        paint.textAlign = align
        drawText(paint.fitted(text, paint.textSize, room), x, base, paint)
    }

    private fun layout(text: String, paint: TextPaint, room: Float, lines: Int, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL) =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, room.toInt()).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setAlignment(align).setIncludePad(false).setLineSpacing(0f, 0.76f).build()

    /** Wraps [text] and takes smaller letters rather than cutting it off. Returns the height used. */
    private fun Canvas.block(text: String, x: Float, top: Float, paint: TextPaint, room: Float, lines: Int, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL, bottom: Boolean = false): Float {
        paint.textAlign = Paint.Align.LEFT
        val largest = paint.textSize
        var shown = layout(text, paint, room, lines, align)
        while (shown.getEllipsisCount(shown.lineCount - 1) > 0 && paint.textSize > largest * 0.6f) { paint.textSize *= 0.92f; shown = layout(text, paint, room, lines, align) }
        withTranslation(x, if (bottom) top - shown.height else top) { shown.draw(this) }
        return shown.height.toFloat()
    }

    /** The photo, filling [box], or a drawn view when there is none. */
    private fun Canvas.view(box: RectF, corner: Float) {
        withSave {
            clipPath(Path().apply { addRoundRect(box, corner, corner, Path.Direction.CW) })
            val photo = card.photo
            if (photo == null) drawView(this, box, motifOf(card.themes, card.iso), scheme, Random(card.title.hashCode()))
            else drawRect(box, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                val scale = max(box.width() / photo.width, box.height() / photo.height)
                val soft = if (photo.config == Bitmap.Config.HARDWARE) photo.copy(Bitmap.Config.ARGB_8888, false) else photo
                shader = BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate(box.centerX() - photo.width * scale / 2, box.centerY() - photo.height * scale / 2) }) }
            })
        }
    }

    private fun Canvas.stamped(x: Float, y: Float, side: Float, turn: Float, color: Color, shape: StampShape) {
        withTranslation(x, y) { withRotation(turn, side / 2, side / 2) {
            val layer = saveLayer(0f, 0f, side, side, null)
            drawStamp(this, side, stamp, shape, color.toArgb(), fonts, words)
            restoreToCount(layer)
        } }
    }

    private fun Canvas.waves(color: Color) {
        val path = Path()
        for (side in 0..1) for (i in -1..44) { var x = 0f; while (x <= wide + 20) { val y = i * 46f + 30f * sin(x / 170f + side * PI.toFloat() + i * 0.25f); if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y); x += 14f } }
        drawPath(path, line(color, 2f))
    }

    private fun Canvas.brand(x: Float, base: Float, color: Color) { drawText("Chhuti", x, base, text(50f, color, fonts.bold)); drawText("ছুটি", x + text(50f, color, fonts.bold).measureText("Chhuti") + 18f, base, text(42f, color.copy(alpha = 0.75f), fonts.medium)) }

    // A boarding card

    private fun pass(canvas: Canvas) = canvas.run {
        drawRect(0f, 0f, wide, high, Paint().apply { shader = LinearGradient(0f, 0f, wide * 0.4f, high, red.toArgb(), scheme.primary.tuned(0.86f, 0.40f).toArgb(), Shader.TileMode.CLAMP) })
        waves(Color.White.copy(alpha = 0.06f))
        brand(76f, 180f, Color.White)
        write(words(R.string.art_pass), wide - 76f, 176f, text(34f, Color.White.copy(alpha = 0.9f), fonts.strong).spaced(), 420f, Paint.Align.RIGHT)

        val l = 60f; val r = wide - 60f; val t = 250f; val b = 1700f; val tear = 1236f; val bite = 34f
        val card = Path().apply { addRoundRect(RectF(l, t, r, b), 52f, 52f, Path.Direction.CW); op(Path().apply { addCircle(l, tear, bite, Path.Direction.CW); addCircle(r, tear, bite, Path.Direction.CW) }, Path.Op.DIFFERENCE) }
        drawPath(card, fill(paper).apply { setShadowLayer(40f, 0f, 18f, 0x59000000) })
        val view = RectF(l, t, r, 800f)
        withSave { clipPath(card); view(view, 0f); drawRect(view, Paint().apply { shader = LinearGradient(0f, view.top + 150f, 0f, view.bottom, intArrayOf(0, 0x8C000000.toInt(), 0xC4000000.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP) }) }
        val under = this@SharePainter.card.country
        if (under.isNotBlank()) write(under, l + 52f, view.bottom - 46f, text(38f, Color.White.copy(alpha = 0.92f), fonts.medium), 850f)
        block(this@SharePainter.card.title, l + 52f, view.bottom - (if (under.isBlank()) 44f else 98f), text(84f, Color.White, fonts.bold), r - l - 104f, 2, bottom = true)

        val stops = this@SharePainter.card.stops; val from = this@SharePainter.card.from ?: stops.firstOrNull(); val to = (if (this@SharePainter.card.from == null) stops.lastOrNull() else stops.firstOrNull())
        val far = from != null && to != null && from != to
        if (from != null && to != null) {
            // Codes only when both ends have one. Nobody should have to guess at an invented one.
            val by = if (this@SharePainter.card.from == null) "" else to.by
            val codes = (by == "Flight" || by.isBlank()) && far && from.code.isNotBlank() && to.code.isNotBlank()
            val half = 330f
            write(words(R.string.art_from), l + 52f, 878f, text(30f, soft, fonts.medium), half)
            if (far) write(words(R.string.art_to), r - 52f, 878f, text(30f, soft, fonts.medium), half, Paint.Align.RIGHT)
            if (codes) {
                write(from.code, l + 52f, 990f, text(122f, ink, fonts.bold), half); write(to.code, r - 52f, 990f, text(122f, ink, fonts.bold), half, Paint.Align.RIGHT)
                write(from.name, l + 52f, 1044f, text(38f, soft, fonts.medium), half); write(to.name, r - 52f, 1044f, text(38f, soft, fonts.medium), half, Paint.Align.RIGHT)
            } else {
                write(from.name, l + 52f, 958f, text(72f, ink, fonts.bold), if (far) 410f else 850f)
                if (far) write(to.name, r - 52f, 958f, text(72f, ink, fonts.bold), 410f, Paint.Align.RIGHT)
            }
            if (far) {
                // Between the codes there is room for the way. Names need the whole width, so it runs underneath.
                val a = if (codes) 422f else l + 64f; val b = if (codes) 658f else r - 64f; val y = if (codes) 966f else 1046f; val lift = if (codes) 86f else 40f
                drawPath(Path().apply { moveTo(a, y); quadTo((a + b) / 2, y - lift, b, y) }, line(scheme.primary, 5f).apply { pathEffect = DashPathEffect(floatArrayOf(2f, 15f), 0f) })
                drawCircle(a, y, 9f, fill(scheme.primary)); drawCircle(b, y, 9f, fill(scheme.primary))
                vehicle((a + b) / 2, y - lift / 2, by, 90f)
            }
            if (stops.size > 1) write(stops.joinToString("  ›  ") { it.name }, wide / 2, 1140f, text(38f, scheme.secondary, fonts.strong), r - l - 104f, Paint.Align.CENTER)
            else if (this@SharePainter.card.note.isNotBlank()) write(this@SharePainter.card.note, wide / 2, 1140f, text(38f, scheme.secondary, fonts.medium), r - l - 104f, Paint.Align.CENTER)
        }
        drawLine(l + bite + 18f, tear, r - bite - 18f, tear, line(scheme.outlineVariant, 5f).apply { pathEffect = DashPathEffect(floatArrayOf(4f, 18f), 0f) })

        fun fact(said: Pair<String, String>, x: Float, y: Float, room: Float) { val (name, value) = said; write(name, x, y, text(30f, soft, fonts.medium), room); write(value, x, y + 58f, text(50f, ink, fonts.strong), room) }
        fact(words(R.string.art_when) to dates, l + 52f, 1322f, 850f)
        fact(counted(R.plurals.art_days, this@SharePainter.card.days), l + 52f, 1448f, 150f)
        fact(counted(R.plurals.art_travellers, this@SharePainter.card.people), l + 212f, 1448f, 220f)
        if (this@SharePainter.card.places > 0) fact(counted(R.plurals.art_stops, this@SharePainter.card.places), l + 430f, 1448f, 150f)
        // Stripes for the look of it. They hold nothing to scan.
        val random = Random(stamp.id.hashCode()); var x = l + 52f
        while (x < 610f) { val bar = 3f + random.nextInt(4) * 3f; drawRect(x, 1556f, x + bar, 1632f, fill(ink.copy(alpha = 0.85f))); x += bar + 4f + random.nextInt(3) * 4f }
        stamped(672f, 1372f, 300f, -11f, scheme.primary, StampShape.ROUND)

        write(words(R.string.art_keepsake), wide / 2, 1776f, text(29f, Color.White.copy(alpha = 0.88f), fonts.medium), 960f, Paint.Align.CENTER)
        if (this@SharePainter.card.photo != null && this@SharePainter.card.credit.isNotBlank()) write(this@SharePainter.card.credit, wide / 2, 1826f, text(26f, Color.White.copy(alpha = 0.8f)), 960f, Paint.Align.CENTER)
    }

    // A postcard

    private fun postcard(canvas: Canvas) = canvas.run {
        drawRect(0f, 0f, wide, high, Paint().apply { shader = LinearGradient(0f, 0f, 0f, high, (if (scheme.background.red < 0.5f) scheme.surfaceContainerHigh else lerp(scheme.secondaryContainer, scheme.background, 0.45f)).toArgb(), scheme.background.toArgb(), Shader.TileMode.CLAMP) })
        waves(scheme.secondary.copy(alpha = 0.08f))
        withRotation(-2.2f, wide / 2, 700f) {
            val print = RectF(74f, 150f, wide - 74f, 1200f)
            drawRoundRect(print, 14f, 14f, fill(Color(0xFFFFFEFB)).apply { setShadowLayer(44f, 0f, 20f, 0x57000000) })
            view(RectF(print.left + 34f, print.top + 34f, print.right - 34f, print.bottom - 92f), 6f)
            val line = if (card.photo != null && card.credit.isNotBlank()) card.credit else card.country
            write(line, print.left + 40f, print.bottom - 36f, text(28f, Color(0xFF5A6664), fonts.medium), print.width() - 80f)
        }
        // A postage stamp of our own in the corner, cancelled with the ink one.
        withRotation(5f, 850f, 230f) {
            val s = RectF(738f, 84f, 966f, 366f)
            val edge = Path().apply { addRect(s, Path.Direction.CW); val holes = Path(); for (i in 0..8) { val x = s.left + s.width() * i / 8; holes.addCircle(x, s.top, 9f, Path.Direction.CW); holes.addCircle(x, s.bottom, 9f, Path.Direction.CW) }; for (i in 0..10) { val y = s.top + s.height() * i / 10; holes.addCircle(s.left, y, 9f, Path.Direction.CW); holes.addCircle(s.right, y, 9f, Path.Direction.CW) }; op(holes, Path.Op.DIFFERENCE) }
            drawPath(edge, fill(Color(0xFFFFFDF6)).apply { setShadowLayer(16f, 0f, 6f, 0x59000000) })
            val picture = RectF(s.left + 22f, s.top + 22f, s.right - 22f, s.bottom - 62f)
            withSave { clipRect(picture); drawView(this, picture, motifOf(card.themes, card.iso), scheme, Random(card.title.hashCode() + 9)) }
            write("ছুটি", s.left + 24f, s.bottom - 26f, text(30f, red, fonts.bold), 90f); write(card.iso, s.right - 24f, s.bottom - 26f, text(30f, Color(0xFF33504C), fonts.bold), 80f, Paint.Align.RIGHT)
        }
        stamped(520f, 84f, 300f, -14f, Color(0xD9142B2A), StampShape.ROUND)

        val name = card.stops.firstOrNull()?.name ?: card.title
        // In Bengali the greeting follows the name.
        write(words(R.string.art_greetings), wide / 2, if (words.bengali) 1518f else 1318f, text(56f, scheme.primary, fonts.medium), 900f, Paint.Align.CENTER)
        val big = text(188f, ink, fonts.bold); val shown = if (words.bengali) name else name.uppercase()
        if (words.bengali) big.textSize = 150f
        write(shown, wide / 2, if (words.bengali) 1420f else 1490f, big, 920f, Paint.Align.CENTER)
        val sub = listOf(card.title.takeIf { it != name }, dates).filterNotNull().joinToString("  ·  ")
        write(sub, wide / 2, 1596f, text(44f, soft, fonts.medium), 920f, Paint.Align.CENTER)
        if (card.note.isNotBlank()) block(card.note, 120f, 1642f, text(44f, scheme.secondary, fonts.medium), wide - 240f, 2, Layout.Alignment.ALIGN_CENTER)
        val mark = text(32f, soft, fonts.medium); write(words(R.string.art_made), wide / 2, 1832f, mark, 700f, Paint.Align.CENTER)
    }

    // A map of the way

    private fun route(canvas: Canvas) = canvas.run {
        val sea = if (scheme.background.red > 0.5f) lerp(scheme.secondaryContainer, scheme.secondary, 0.16f) else scheme.surfaceContainer
        val map = RectF(0f, 0f, wide, 1240f)
        drawRect(map, fill(sea))
        val all = listOfNotNull(card.from) + card.stops
        if (all.isNotEmpty()) withSave { clipRect(map); chart(this, map, all) }

        drawRect(0f, 0f, wide, 260f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, 260f, sea.copy(alpha = 0.92f).toArgb(), sea.copy(alpha = 0f).toArgb(), Shader.TileMode.CLAMP) })
        brand(70f, 150f, ink)
        write(words(R.string.art_route), wide - 70f, 146f, text(34f, ink, fonts.strong).spaced(), 420f, Paint.Align.RIGHT)

        drawRoundRect(RectF(0f, 1180f, wide, high + 80f), 60f, 60f, fill(paper).apply { setShadowLayer(40f, 0f, -10f, 0x40000000) })
        val title = block(card.title, 70f, 1236f, text(82f, ink, fonts.bold), wide - 140f, 2)
        var y = 1236f + title + 56f
        write(listOf(card.country, dates).filter { it.isNotBlank() }.joinToString("  ·  "), 70f, y, text(42f, soft, fonts.medium), wide - 140f)
        y += 44f
        // The numbers belong to the points on the map.
        val chip = text(36f, ink, fonts.strong); var x = 70f; var row = 0
        for ((i, stop) in all.withIndex()) {
            val name = chip.fitted(stop.name, 36f, 420f); chip.textSize = 36f
            val room = chip.measureText(name) + 96f; val rest = all.size - i
            val more = if (rest > 1) 150f else 0f
            if (x + room > wide - 70f - (if (row == 1) more else 0f)) { if (row == 1) { write(words(R.string.art_more, words.num(rest)), x + 6f, y + 46f, text(34f, soft, fonts.medium), 150f); break }; row++; x = 70f; y += 82f }
            drawRoundRect(x, y, x + room - 14f, y + 66f, 33f, 33f, fill(scheme.surfaceContainerHigh))
            dot(x + 33f, y + 33f, 22f, i); chip.textAlign = Paint.Align.LEFT; drawText(name, x + 64f, y + 46f, chip)
            x += room
        }
        val facts = listOfNotNull(counted(R.plurals.art_days, card.days), counted(R.plurals.art_cities, card.stops.size), if (card.places > 0) counted(R.plurals.art_stops, card.places) else null, words(R.string.art_distance) to words(R.string.art_km, words.num("%,d".format(java.util.Locale.ROOT, card.km))))
        val slot = (wide - 140f) / (facts.size + 0.6f)
        drawLine(70f, 1700f, wide - 70f, 1700f, line(scheme.outlineVariant, 3f))
        facts.forEachIndexed { i, (name, value) -> write(value, 70f + slot * i, 1776f, text(56f, scheme.primary, fonts.bold), slot * (if (i == facts.lastIndex) 1.6f else 0.92f)); write(name, 70f + slot * i, 1818f, text(30f, soft, fonts.medium), slot * 0.92f) }
        write(words(R.string.art_map_note), 70f, 1876f, text(26f, soft), wide - 140f)
    }

    /** What one travels with: a plane turned to [heading], a boat, or something with windows. Nothing when the plan doesn't say. */
    private fun Canvas.vehicle(x: Float, y: Float, by: String, heading: Float) = withTranslation(x, y) {
        val body = fill(scheme.primary); val edge = line(paper, 20f)
        when (by) {
            "Flight" -> { rotate(heading); scale(3.7f, 3.7f); edge.strokeWidth = 5.5f; drawPath(planeShape(), edge); drawPath(planeShape(), body) }
            "Ferry" -> { val hull = Path().apply { moveTo(-36f, 4f); lineTo(36f, 4f); lineTo(24f, 26f); lineTo(-24f, 26f); close(); addRect(-18f, -10f, 16f, 4f, Path.Direction.CW); addRect(-4f, -26f, 8f, -10f, Path.Direction.CW) }; drawPath(hull, edge); drawPath(hull, body) }
            "Bus", "Train", "Car" -> { val box = RectF(-40f, -24f, 40f, 18f); drawRoundRect(box, 10f, 10f, edge); drawRoundRect(box, 10f, 10f, body); for (i in 0..2) drawRoundRect(-32f + i * 23, -15f, -14f + i * 23, 0f, 3f, 3f, fill(paper)); for (wheel in listOf(-21f, 21f)) { drawCircle(wheel, 19f, 11f, fill(paper)); drawCircle(wheel, 19f, 7.5f, body) } }
            else -> Unit
        }
    }

    private fun Canvas.dot(x: Float, y: Float, r: Float, i: Int) {
        val home = i == 0 && card.from != null
        drawCircle(x, y, r, fill(if (home) scheme.secondary else scheme.primary))
        val number = text(r * 1.25f, if (home) scheme.onSecondary else scheme.onPrimary, fonts.bold); number.textAlign = Paint.Align.CENTER
        drawText(words.num(i + 1), x, y + r * 0.44f, number)
    }

    private fun chart(canvas: Canvas, map: RectF, all: List<ShareStop>) = canvas.run {
        // Longitudes run on over the date line, so that a way across it stays in one piece.
        val lon = FloatArray(all.size); all.forEachIndexed { i, stop -> lon[i] = if (i == 0) stop.lon.toFloat() else lon[i - 1] + GlobeState.wrap(stop.lon.toFloat() - lon[i - 1]) }
        fun tall(lat: Double) = Math.toDegrees(ln(tan(PI / 4 + Math.toRadians(lat.coerceIn(-80.0, 80.0)) / 2))).toFloat()
        val lat = FloatArray(all.size) { tall(all[it].lat) }
        val inner = RectF(map.left + 150f, map.top + 300f, map.right - 190f, map.bottom - 200f)
        val scale = min(min(inner.width() / (lon.max() - lon.min()).coerceAtLeast(0.01f), inner.height() / (lat.max() - lat.min()).coerceAtLeast(0.01f)), 190f)
        val midX = (lon.max() + lon.min()) / 2; val midY = (lat.max() + lat.min()) / 2
        fun px(x: Float) = inner.centerX() + (x - midX) * scale
        fun py(y: Float) = inner.centerY() - (y - midY) * scale
        fun back(y: Float) = Math.toDegrees(2 * atan(exp(Math.toRadians(y.toDouble()))) - PI / 2).toFloat()
        val west = midX - (inner.centerX() - map.left) / scale; val east = midX + (map.right - inner.centerX()) / scale
        val south = back(midY - (map.bottom - inner.centerY()) / scale); val north = back(midY + (inner.centerY() - map.top) / scale)

        world?.let { world ->
            val gone = all.drop(if (card.from == null) 0 else 1).mapNotNull { world.countryAt(it.lat, it.lon, 0.4f) }.toSet()
            val dark = scheme.background.red < 0.5f
            val land = if (dark) lerp(scheme.surfaceContainerHighest, scheme.outline, 0.35f) else scheme.surfaceContainerLow
            fun add(path: Path, ring: Ring, close: Boolean) { for (turn in -1..1) { val by = turn * 360f; if (!ring.touches(west - by, south, east - by, north)) continue
                for (i in 0 until ring.size) { val x = px(ring.lon[i] + by); val y = py(tall(ring.lat[i].toDouble())); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }; if (close) path.close() } }
            val coast = Path().apply { fillType = Path.FillType.EVEN_ODD }; world.land.forEach { add(coast, it, true) }
            drawPath(coast, line(land.copy(alpha = 0.28f), 26f)); drawPath(coast, line(land.copy(alpha = 0.35f), 12f)); drawPath(coast, fill(land))
            val been = Path().apply { fillType = Path.FillType.EVEN_ODD }; world.lands.filter { it.iso in gone }.forEach { it.rings.forEach { ring -> add(been, ring, true) } }
            drawPath(been, fill(if (dark) lerp(scheme.primaryContainer, scheme.primary, 0.22f) else lerp(scheme.primaryContainer, scheme.primary, 0.20f)))
            val borders = Path(); world.borders.forEach { add(borders, it, false) }
            drawPath(borders, line(if (dark) scheme.surfaceContainerLow else scheme.outlineVariant, 3f))
        }

        val xs = FloatArray(all.size) { px(lon[it]) }; val ys = FloatArray(all.size) { py(lat[it]) }
        // Cities close together on a large map are moved apart just far enough for their numbers to be read.
        repeat(24) { for (i in all.indices) for (k in i + 1 until all.size) {
            val dx = xs[k] - xs[i]; val dy = ys[k] - ys[i]; val apart = hypot(dx, dy)
            if (apart < 0.5f || apart >= 64f) continue
            val push = (64f - apart) / 2 / apart
            xs[k] += dx * push; ys[k] += dy * push; xs[i] -= dx * push; ys[i] -= dy * push
        } }
        for (i in 1 until all.size) {
            val ax = xs[i - 1]; val ay = ys[i - 1]; val bx = xs[i]; val by = ys[i]; val length = hypot(bx - ax, by - ay)
            val flight = all[i].by == "Flight" || all[i].by.isBlank() && i == 1 && card.from != null
            // A flight swings out, always to the side that points up.
            val swing = if (flight) length * 0.18f * (if (bx >= ax) 1 else -1) else 0f
            val way = Path().apply { moveTo(ax, ay); quadTo((ax + bx) / 2 + (by - ay) / length.coerceAtLeast(1f) * swing, (ay + by) / 2 - (bx - ax) / length.coerceAtLeast(1f) * swing, bx, by) }
            drawPath(way, line(paper, 15f))
            // Where the plan doesn't say how, the line is dotted.
            drawPath(way, line(scheme.primary, 8f).apply { if (all[i].by.isBlank()) pathEffect = DashPathEffect(floatArrayOf(1f, 19f), 0f) })
            if (length > 190f) { val at = FloatArray(2); val to = FloatArray(2); PathMeasure(way, false).run { getPosTan(this.length / 2, at, to) }; vehicle(at[0], at[1], all[i].by, Math.toDegrees(atan2(to[1], to[0]).toDouble()).toFloat() + 90f) }
        }
        val taken = ArrayList<RectF>(); for (i in all.indices) taken += RectF(xs[i] - 30f, ys[i] - 30f, xs[i] + 30f, ys[i] + 30f)
        for (i in all.indices.reversed()) { drawCircle(xs[i], ys[i], 34f, fill(paper)); dot(xs[i], ys[i], 27f, i) }
        val name = text(44f, ink, fonts.bold); name.textAlign = Paint.Align.LEFT
        val edge = TextPaint(name).apply { style = Paint.Style.STROKE; strokeWidth = 12f; strokeJoin = Paint.Join.ROUND; color = paper.toArgb() }
        for (i in all.indices) {
            val long = name.measureText(all[i].name)
            // Right, left, below or above the point, wherever it is free. The list underneath has the ones that don't fit.
            val middle = (xs[i] - long / 2).coerceIn(24f, max(24f, wide - 24f - long))
            val spot = listOf(xs[i] + 46f to ys[i] + 15f, xs[i] - 46f - long to ys[i] + 15f, middle to ys[i] + 80f, middle to ys[i] - 48f, middle to ys[i] - 92f, middle to ys[i] + 124f)
                .firstOrNull { (x, y) -> x > 20f && x + long < wide - 20f && RectF(x, y - 40f, x + long, y + 12f).let { box -> taken.none { RectF.intersects(it, box) } } } ?: continue
            taken += RectF(spot.first, spot.second - 40f, spot.first + long, spot.second + 12f)
            drawText(all[i].name, spot.first, spot.second, edge); drawText(all[i].name, spot.first, spot.second, name)
        }
    }
}
