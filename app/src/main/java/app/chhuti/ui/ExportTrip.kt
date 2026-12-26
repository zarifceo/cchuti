package app.chhuti.ui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.withTranslation
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate

/** One line of an exported plan. [side] is its time or amount, and [link] is only written out where it can be read or tapped. */
internal data class Piece(val kind: Kind, val text: String, val side: String = "", val link: String = "", val done: Boolean = false) {
    enum class Kind { TITLE, HEADING, DAY, TEXT, SMALL, TIMED, PRICED, CHECK }
}

/** A trip as text or as a PDF to print, send, or hand in with a visa application. The private journal stays out. */
internal object ExportTrip {
    suspend fun share(context: Context, trip: Trip, content: Content, pdf: Boolean) {
        val words = Words(context)
        try {
            val pieces = pieces(words, trip, content, LocalDate.now())
            val file = withContext(Dispatchers.IO) {
                val folder = File(context.cacheDir, "exports")
                folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.deleteRecursively() }
                val name = trip.name.replace(Regex("[^\\p{L}\\p{N}\\p{M}]+"), "-").trim('-').take(50).ifBlank { "trip" }
                File(File(folder, System.nanoTime().toString()).apply { mkdirs() }, name + if (pdf) ".pdf" else ".txt")
                    .also { if (pdf) writePdf(it, pieces, words, trip.name) else it.writeText(render(pieces)) }
            }
            val send = Intent(Intent.ACTION_SEND).setType(if (pdf) "application/pdf" else "text/plain").putExtra(Intent.EXTRA_SUBJECT, trip.name)
                .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context, "${context.packageName}.files", file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (!pdf) render(pieces).takeIf { it.length <= 64_000 }?.let { send.putExtra(Intent.EXTRA_TEXT, it) }
            context.start(Intent.createChooser(send, words(if (pdf) R.string.export_pdf else R.string.export_text)))
        } catch (_: IOException) { Toast.makeText(context, R.string.export_failed, Toast.LENGTH_LONG).show() }
    }

    internal fun pieces(words: Words, trip: Trip, content: Content, today: LocalDate): List<Piece> = buildList {
        val atlas = content.atlas
        fun name(place: Place) = atlas.nameOf(place, words.bengali)
        fun put(kind: Piece.Kind, text: String, side: String = "", link: String = "", done: Boolean = false) { if (text.isNotBlank()) add(Piece(kind, text.trim(), side, link, done)) }
        val home = trip.travellers.associate { it.id to it.name }

        put(Piece.Kind.TITLE, trip.name)
        put(Piece.Kind.TEXT, words(R.string.export_dates, words.date(trip.startDate), words.date(trip.endDate)) + " · " + words.many(R.plurals.days, trip.days.size))
        put(Piece.Kind.TEXT, words(R.string.export_travellers, trip.travellers.joinToString(", ") { if (it.kind == "Child") it.name + " (" + words(R.string.child) + ")" else it.name }))
        if (trip.budgetBdt > 0) put(Piece.Kind.TEXT, words(R.string.export_budget, words.taka(trip.budgetBdt)))
        val stays = trip.stays().filter { it.city != null }
        if (stays.isNotEmpty()) {
            put(Piece.Kind.HEADING, words(R.string.route))
            stays.forEach { stay ->
                val how = if (stay.arriveBy.isBlank() || stay.arriveBy == "None") "" else " · " + words(transportName(stay.arriveBy))
                put(Piece.Kind.PRICED, name(stay.city!!) + (if (stay.city.area.isNotBlank()) ", " + stay.city.area else "") + how,
                    if (stay.first == stay.last) words.day(trip.days[stay.first].date) else words.day(trip.days[stay.first].date) + " – " + words.day(trip.days[stay.last].date))
            }
        }

        fun stop(stop: Stop) {
            put(Piece.Kind.TIMED, name(stop.place), words.clock(stop.time) ?: words(R.string.export_open_time), stop.place.pinUrl())
            put(Piece.Kind.SMALL, stop.notes)
        }
        put(Piece.Kind.HEADING, words(R.string.export_days))
        trip.days.forEachIndexed { i, day ->
            put(Piece.Kind.DAY, words(R.string.day_number, i + 1) + " · " + words.day(day.date) + if (day.title.isBlank()) "" else " — " + day.title)
            put(Piece.Kind.SMALL, day.notes)
            trip.bookings.filter { it.date == day.date }.sortedBy { it.time }.forEach { put(Piece.Kind.TIMED, words(bookingName(it.kind)) + ": " + it.name, words.clock(it.time) ?: words(R.string.export_open_time)) }
            trip.stops.filter { it.date == day.date }.forEach(::stop)
        }
        trip.stops.filter { it.date.isBlank() }.takeIf { it.isNotEmpty() }?.let { loose -> put(Piece.Kind.HEADING, words(R.string.unplanned)); loose.forEach { put(Piece.Kind.TEXT, name(it.place), link = it.place.pinUrl()); put(Piece.Kind.SMALL, it.notes) } }
        if (trip.bookings.isNotEmpty()) {
            put(Piece.Kind.HEADING, words(R.string.bookings))
            trip.bookings.sortedBy { it.date + it.time }.forEach {
                put(Piece.Kind.PRICED, words(bookingName(it.kind)) + ": " + it.name, listOfNotNull(words.day(it.date), words.clock(it.time)).joinToString(", "))
                put(Piece.Kind.SMALL, listOf(it.address, it.details).filter { text -> text.isNotBlank() }.joinToString("\n"))
            }
        }
        if (trip.memo.isNotBlank() || trip.ideas.isNotEmpty()) { put(Piece.Kind.HEADING, words(R.string.notes)); put(Piece.Kind.TEXT, trip.memo); trip.ideas.forEach { put(Piece.Kind.TEXT, "• $it") } }

        val visits = trip.visits(atlas)
        val borders = visits.map { it.country }.distinct().mapNotNull(content::country)
        borders.forEach { rules ->
            val visit = visits.first { it.country == rules.id }
            put(Piece.Kind.HEADING, words(R.string.entry_to, if (words.bengali) rules.nameBn else rules.name))
            if (!trip.rulesApply) { put(Piece.Kind.TEXT, words(R.string.rules_other_passports)); return@forEach }
            put(Piece.Kind.DAY, words(visaName(rules.visa.kind)) + " · " + rules.visa.headline)
            put(Piece.Kind.TEXT, rules.visa.summary)
            VisaEngine.steps(rules, Dates.parse(visit.first), Dates.parse(visit.last)).sortedBy { it.date }.forEach { put(Piece.Kind.CHECK, words.step(it), done = rules.tick(it) in trip.checkedDocuments) }
            rules.documents.forEach { put(Piece.Kind.CHECK, it.text + if (it.confirmed) "" else " (" + words(R.string.not_confirmed) + ")", done = rules.tick(it) in trip.checkedDocuments) }
            rules.unconfirmed.forEach { put(Piece.Kind.SMALL, words(R.string.not_confirmed) + ": " + it) }
            put(Piece.Kind.SMALL, words(R.string.export_checked, words.date(rules.checkedOn)))
            rules.sources.forEach { put(Piece.Kind.SMALL, it.title + "\n" + it.url) }
        }
        if (borders.isEmpty() && trip.basePlace() != null && trip.mainCountry(atlas) != HOME_COUNTRY) { put(Piece.Kind.HEADING, words(R.string.entry)); put(Piece.Kind.TEXT, words(R.string.no_rules_text)) }

        if (trip.checklist.isNotEmpty()) { put(Piece.Kind.HEADING, words(R.string.packing)); trip.checklist.forEach { put(Piece.Kind.CHECK, it.name + (home[it.who]?.let { who -> " ($who)" } ?: ""), done = it.done) } }

        val fees = borders.associateWith { trip.visaCost(it, visits)!! }.filterValues { it.charges.isNotEmpty() }
        if (trip.costs.isNotEmpty() || fees.isNotEmpty()) {
            put(Piece.Kind.HEADING, words(R.string.part_money))
            fees.forEach { (rules, fee) -> put(Piece.Kind.PRICED, words(R.string.export_visa_fee, if (words.bengali) rules.nameBn else rules.name), (fee.taka?.let { words.taka(it) } ?: words(if (fee.unknown) R.string.not_published else R.string.export_no_rate)) + if (fee.confirmed || fee.unknown) "" else " (" + words(R.string.not_confirmed) + ")") }
            trip.costs.forEach { bill ->
                put(Piece.Kind.PRICED, bill.label, words.taka(bill.amountBdt))
                val parts = bill.parts(trip.travellers)
                put(Piece.Kind.SMALL, listOfNotNull(
                    if (bill.currency == "BDT") null else words(R.string.bill_rate, words.num(bill.original), bill.currency, words.num(bill.rate)),
                    home[bill.payerId]?.let { words(R.string.paid_by, it) },
                    if (bill.split != "equal" || parts.size < trip.travellers.size) parts.entries.joinToString { (id, part) -> home[id] + " " + words.taka(part) } else null).joinToString(" · "))
            }
            put(Piece.Kind.DAY, words(R.string.export_total, words.taka(trip.costs.sumOf { it.amountBdt } + fees.values.sumOf { it.known })))
            trip.payments.filter { it.from in home && it.to in home }.forEach { put(Piece.Kind.PRICED, words(R.string.paid_to, home.getValue(it.from), home.getValue(it.to)), words.taka(it.amountBdt)) }
            trip.settlements().forEach { put(Piece.Kind.PRICED, words(R.string.pays, it.from.name, it.to.name), words.taka(it.amount)) }
        }
        visits.map { it.country }.distinct().mapNotNull(atlas::country).forEach { country ->
            if (country.facts.emergency.isEmpty() && country.facts.mission == null) return@forEach
            put(Piece.Kind.HEADING, words(R.string.emergency_in, if (words.bengali) country.nameBn else country.name))
            country.facts.emergency.forEach { put(Piece.Kind.PRICED, if (words.bengali) it.labelBn ?: it.label else it.label, it.number) }
            country.facts.mission?.let { put(Piece.Kind.TEXT, it.name); put(Piece.Kind.SMALL, listOfNotNull(it.address, it.phone, it.url).joinToString("\n")) }
        }
        put(Piece.Kind.SMALL, words(R.string.export_note, words.date(Dates.format(today))))
    }

    internal fun render(pieces: List<Piece>): String = buildString {
        for (piece in pieces) {
            when (piece.kind) {
                Piece.Kind.HEADING -> append("\n" + piece.text.uppercase())
                Piece.Kind.DAY -> append("\n" + piece.text)
                Piece.Kind.TITLE, Piece.Kind.TEXT -> append(piece.text)
                Piece.Kind.SMALL -> append(piece.text.prependIndent("  "))
                Piece.Kind.TIMED -> append("${piece.side} · ${piece.text}")
                Piece.Kind.PRICED -> append("${piece.text}: ${piece.side}")
                Piece.Kind.CHECK -> append((if (piece.done) "[x] " else "[ ] ") + piece.text)
            }
            append('\n')
            if (piece.link.isNotEmpty()) append("  " + piece.link + "\n")
        }
    }.trim() + "\n"

    // A4 in points, with room for a printer's margins.
    private const val WIDTH = 595
    private const val HEIGHT = 842
    private const val LEFT = 46f
    private const val RIGHT = WIDTH - 46f
    private const val TOP = 52f
    private const val BOTTOM = HEIGHT - 58f

    internal fun writePdf(file: File, pieces: List<Piece>, words: Words, title: String) {
        fun font(id: Int) = ResourcesCompat.getFont(words.context, id)
        val regular = font(R.font.anek_bangla_regular)
        val strong = font(R.font.anek_bangla_semibold)
        fun ink(size: Float, color: Long, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color.toInt(); typeface = if (bold) strong else regular }
        val body = ink(11f, 0xFF152B2F)
        val bold = ink(11.5f, 0xFF152B2F, true)
        val small = ink(9.5f, 0xFF526568)
        val heading = ink(15f, 0xFF0A6259, true)
        val big = ink(27f, 0xFF152B2F, true)
        val rule = Paint().apply { color = 0xFFE1DED5.toInt(); strokeWidth = 1f }
        val red = Paint().apply { color = 0xFFC83A25.toInt() }
        val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A6259.toInt(); strokeWidth = 1.2f; style = Paint.Style.STROKE }

        val doc = PdfDocument()
        try {
            var number = 0
            var page: PdfDocument.Page? = null
            var y = TOP
            fun close() = page?.let { open ->
                open.canvas.drawText(TextUtils.ellipsize("Chhuti · $title", small, 380f, TextUtils.TruncateAt.END).toString(), LEFT, HEIGHT - 30f, small)
                words.num(number).let { open.canvas.drawText(it, RIGHT - small.measureText(it), HEIGHT - 30f, small) }
                doc.finishPage(open)
            }
            fun turn(): Canvas { close(); page = doc.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, ++number).create()); y = TOP; page!!.canvas.drawRect(0f, 0f, WIDTH.toFloat(), 7f, red); return page!!.canvas }
            turn()
            for (piece in pieces) {
                val paint = when (piece.kind) { Piece.Kind.TITLE -> big; Piece.Kind.HEADING -> heading; Piece.Kind.DAY -> bold; Piece.Kind.SMALL -> small; else -> body }
                val indent = when (piece.kind) { Piece.Kind.TIMED -> 62f; Piece.Kind.CHECK -> 20f; Piece.Kind.SMALL -> if (pieces.any { it.kind == Piece.Kind.TIMED }) 20f else 0f; else -> 0f }
                val aside = if (piece.kind == Piece.Kind.PRICED) minOf(230f, body.measureText(piece.side) + 14f) else 0f
                val layout = StaticLayout.Builder.obtain(piece.text, 0, piece.text.length, paint, (RIGHT - LEFT - indent - aside).toInt()).setLineSpacing(1.5f, 1f).setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY).build()
                y += when (piece.kind) { Piece.Kind.HEADING -> 20f; Piece.Kind.DAY -> 10f; Piece.Kind.TITLE -> 2f; else -> 3.5f }
                // A heading never stands alone at the foot of a page.
                val needed = when (piece.kind) { Piece.Kind.HEADING -> layout.height + 70f; Piece.Kind.DAY -> layout.height + 26f; else -> minOf(layout.height.toFloat(), layout.getLineBottom(0).toFloat()) }
                if (y + needed > BOTTOM) turn()
                var line = 0
                while (line < layout.lineCount) {
                    val from = line
                    while (line < layout.lineCount && y + layout.getLineBottom(line) - layout.getLineTop(from) <= BOTTOM) line++
                    // Only a single line taller than a whole page could stay behind, and none is.
                    if (line == from) { turn(); if (layout.getLineBottom(from) - layout.getLineTop(from) > BOTTOM - TOP) break; continue }
                    val canvas = page!!.canvas
                    val height = (layout.getLineTop(line) - layout.getLineTop(from)).toFloat()
                    canvas.withTranslation(LEFT + indent, y) { clipRect(0f, 0f, layout.width.toFloat(), height); translate(0f, -layout.getLineTop(from).toFloat()); layout.draw(this) }
                    if (from == 0) {
                        val base = y + layout.getLineBaseline(0)
                        when (piece.kind) {
                            Piece.Kind.TIMED -> canvas.drawText(TextUtils.ellipsize(piece.side, bold, indent - 6f, TextUtils.TruncateAt.END).toString(), LEFT, base, bold)
                            Piece.Kind.PRICED -> TextUtils.ellipsize(piece.side, bold, 230f, TextUtils.TruncateAt.END).toString().let { canvas.drawText(it, RIGHT - bold.measureText(it), base, bold) }
                            Piece.Kind.CHECK -> { canvas.drawRoundRect(LEFT, base - 9f, LEFT + 10f, base + 1f, 2f, 2f, box); if (piece.done) { canvas.drawLine(LEFT + 2.2f, base - 4f, LEFT + 4.4f, base - 1.6f, box); canvas.drawLine(LEFT + 4.4f, base - 1.6f, LEFT + 8f, base - 7f, box) } }
                            else -> Unit
                        }
                    }
                    y += height
                    if (line < layout.lineCount) turn()
                }
                if (piece.kind == Piece.Kind.HEADING) { page!!.canvas.drawLine(LEFT, y + 3f, RIGHT, y + 3f, rule); y += 5f }
            }
            close()
            file.outputStream().use(doc::writeTo)
        } finally { doc.close() }
    }
}
