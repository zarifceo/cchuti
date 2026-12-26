package app.chhuti

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

object ExportTrip {
    fun share(context: Context, trip: Trip, country: CountryFile?, pdf: Boolean = false) {
        try {
            send(context, trip, country, pdf)
        } catch (_: java.io.IOException) {
            android.widget.Toast.makeText(context, "Couldn’t write the export. Check free space.", android.widget.Toast.LENGTH_LONG).show()
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, "No sharing app available.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun send(context: Context, trip: Trip, country: CountryFile?, pdf: Boolean = false) {
        val text = render(trip, country)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safe = trip.name.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').take(80).ifBlank { "trip" }
        val file = File.createTempFile("trip-$safe-", if (pdf) ".pdf" else ".txt", dir)
        if (pdf) writePdf(file, text) else file.writeText(text)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (pdf) "application/pdf" else "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Chhuti trip: ${trip.name.take(120)}")
            if (!pdf && text.length <= 64_000) putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share trip"))
    }

    internal fun writePdf(file: File, text: String) {
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12f
            color = 0xff163039.toInt()
        }
        val layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, 515)
            .setLineSpacing(3f, 1f).build()
        val doc = android.graphics.pdf.PdfDocument()
        try {
            var line = 0
            var number = 0
            while (line < layout.lineCount) {
                val page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595,842,++number).create())
                val canvas = page.canvas
                val top = layout.getLineTop(line)
                do { line++ } while (line < layout.lineCount && layout.getLineBottom(line) - top <= 740)
                val brand = android.graphics.Paint(paint).apply { color = 0xff075d57.toInt(); isFakeBoldText = true }
                canvas.drawText("CHHUTI     /     TRAVEL PLAN                                      $number",40f,36f,brand)
                canvas.save()
                canvas.translate(40f,58f)
                canvas.clipRect(0,0,515,layout.getLineTop(line)-top)
                canvas.translate(0f,-top.toFloat())
                layout.draw(canvas)
                canvas.restore()
                doc.finishPage(page)
            }
            file.outputStream().use { doc.writeTo(it) }
        } finally { doc.close() }
    }

    fun render(trip: Trip, country: CountryFile?): String {
        val people = trip.travellers.joinToString(", ") { "${it.name} (${it.kind})" }
        val costs = trip.costs.sumOf { it.amountBdt }
        val visa = if (country != null) {
            VisaEngine.visaCostBdt(
                country,
                trip.travellers.size,
                trip.nepalFirstVisitThisYear,
                trip.sgdToBdt,
            )
        } else {
            null
        }
        val total = costs + (visa ?: 0L)
        return buildString {
            appendLine("Chhuti trip")
            appendLine(trip.name)
            appendLine("${Dates.pretty(trip.startDate)} to ${Dates.pretty(trip.endDate)}")
            appendLine("Travellers: $people")
            appendLine("Budget: ${VisaEngine.money(trip.budgetBdt)}")
            appendLine()
            trip.destination?.let { appendLine("Base: ${it.name} · ${it.area}") }
            if (country != null) {
                appendLine("Destination: ${country.name}")
                appendLine(country.visa.headline)
                appendLine(country.visa.summary)
                val assessment = VisaEngine.assess(
                    country,
                    trip.startDate,
                    trip.endDate,
                    trip.travellers.size,
                    trip.budgetBdt,
                    java.time.LocalDate.now(),
                    trip.nepalFirstVisitThisYear,
                    trip.sgdToBdt,
                )
                appendLine(assessment.latestApplyNote)
                appendLine("Visa cost: ${assessment.visaCostLabel}")
                appendLine("Visa information checked on ${country.checkedOn}. Confirm on the official links before you apply.")
                appendLine()
                appendLine("Documents")
                country.documents.forEach { doc ->
                    val mark = if (trip.checkedDocuments.contains(doc.id)) "[x]" else "[ ]"
                    appendLine("$mark ${doc.text}")
                }
                if (country.unconfirmed.isNotEmpty()) {
                    appendLine()
                    appendLine("Not confirmed")
                    country.unconfirmed.forEach { appendLine("- $it") }
                }
                appendLine()
                appendLine("Sources")
                country.sources.forEach { source ->
                    appendLine("- ${source.title} (checked ${source.checkedOn})")
                    appendLine("  ${source.url}")
                }
                appendLine()
            } else {
                if (trip.destination == null) appendLine("No destination chosen yet.") else appendLine("Visa rules not reviewed for this destination.")
                appendLine()
            }
            fun appendPlace(stop: Stop) {
                appendLine("  ${stop.time.ifBlank { "Flexible" }} · ${stop.place.name} (${stop.minutes} min)")
                appendLine("  https://www.google.com/maps/search/?api=1&query=${stop.place.lat},${stop.place.lon}")
                if (stop.notes.isNotBlank()) appendLine("  ${stop.notes}")
            }
            if (trip.memo.isNotBlank()) appendLine("Notes\n${trip.memo}")
            trip.ideas.forEach { appendLine("Idea · $it") }
            appendLine("Days")
            trip.days.forEach { day ->
                appendLine("${Dates.pretty(day.date)} — ${day.title.ifBlank { "Open day" }}")
                day.city?.let { appendLine("  ${day.transport} · ${it.name}, ${it.area}") }
                if (day.notes.isNotBlank()) appendLine("  ${day.notes}")
                trip.stops.filter { it.date == day.date }.forEach { appendPlace(it) }
            }
            if (trip.stops.any { it.date.isBlank() }) {
                appendLine("Saved places")
                trip.stops.filter { it.date.isBlank() }.forEach { appendPlace(it) }
            }
            if (trip.bookings.isNotEmpty()) {
                appendLine("Reservations")
                trip.bookings.sortedBy { it.date }.forEach { appendLine("${it.date} · ${it.kind} · ${it.name} · ${it.details}") }
            }
            if (trip.checklist.isNotEmpty()) {
                appendLine("Packing & tasks")
                trip.checklist.forEach { appendLine(if (it.done) "[x] ${it.name}" else "[ ] ${it.name}") }
            }
            appendLine()
            appendLine("Costs")
            if (visa != null) appendLine("Visa fees: ${VisaEngine.money(visa)}")
            if (country != null && visa == null) appendLine("Visa fees excluded from the taka total.")
            trip.costs.forEach { cost ->
                appendLine("${cost.label}: ${VisaEngine.money(cost.amountBdt)}")
                if (cost.currency != "BDT") appendLine("  ${cost.original} ${cost.currency} × ${cost.rate} BDT")
                trip.travellers.find { it.id == cost.payerId }?.let { appendLine("  Paid by ${it.name}") }
                if (cost.participants.isNotEmpty()) appendLine("  For " + trip.travellers.filter { it.id in cost.participants }.joinToString { it.name })
            }
            appendLine("Total entered: ${VisaEngine.money(total)}")
            trip.settlements().forEach { appendLine("${it.from.name} pays ${it.to.name} ${VisaEngine.money(it.amount)}") }
            appendLine()
            appendLine("Made with Chhuti. Visa rules change. This export is a planning note, not a visa decision.")
        }
    }
}
