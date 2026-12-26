package app.chhuti.ui

import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

// Confirmations and receipts. Astra reads them, the person ticks what is right, and only then something is saved.

/** A photo taken here is only for reading, so it goes as soon as it was read or isn't wanted any more. */
internal fun android.content.Context.dropPapers(keep: List<Uri> = emptyList(), before: Long = Long.MAX_VALUE) {
    File(cacheDir, "exports").listFiles { file -> file.name.startsWith("paper-") && file.lastModified() < before && keep.none { it.lastPathSegment == file.name } }?.forEach { it.delete() }
}
private fun Uri.isPaper() = lastPathSegment.orEmpty().startsWith("paper-")

/** Removes the photos taken on [page] once [read] or when it is left for good. */
@Composable internal fun PapersGo(page: Page, busy: Boolean, read: Boolean, files: List<Uri>, change: (List<Uri>) -> Unit) {
    val context = LocalContext.current
    val nav = stage().nav
    val working by rememberUpdatedState(busy)
    LaunchedEffect(read) { if (read) { context.dropPapers(); if (files.any(Uri::isPaper)) change(files.filterNot(Uri::isPaper)) } }
    DisposableEffect(Unit) { onDispose { if (!working && !nav.holds(page)) context.dropPapers() } }
}

/** The ways to bring a picture or a file, three at most. */
@Composable internal fun Sources(have: List<Uri>, change: (List<Uri>) -> Unit, pdf: Boolean = true) {
    val context = LocalContext.current
    val now by rememberUpdatedState(have)
    val put by rememberUpdatedState(change)
    fun add(more: List<Uri>) = put((now + more).distinct().take(3))
    var taking by rememberSaveable { mutableStateOf("") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok && taking.isNotEmpty()) add(listOf(Uri.parse(taking))) else context.dropPapers(now) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(3)) { add(it) }
    val papers = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> add(listOf(uri)) } }
    val none = t(R.string.no_app)
    val stage = stage()
    fun open(action: () -> Unit) = try { action() } catch (_: android.content.ActivityNotFoundException) { stage.say(none) }
    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Source(Icons.Rounded.PhotoCamera, t(R.string.astra_camera), have.size < 3) {
            val folder = File(context.cacheDir, "exports").apply { mkdirs() }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(folder, "paper-${System.currentTimeMillis()}.jpg"))
            taking = uri.toString()
            open { camera.launch(uri) }
        }
        Source(Icons.Rounded.PhotoLibrary, t(R.string.astra_gallery), have.size < 3) { open { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
        if (pdf) Source(Icons.Rounded.PictureAsPdf, t(R.string.astra_pdf), have.size < 3) { open { papers.launch(arrayOf("application/pdf")) } }
    }
    if (have.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { have.forEach { uri -> Paper(uri) { val rest = now - uri; put(rest); context.dropPapers(rest) } } }
}

@Composable private fun RowScope.Source(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) =
    Surface(onClick, Modifier.weight(1f).fillMaxHeight().lift(MaterialTheme.shapes.medium).alpha(if (enabled) 1f else 0.5f), enabled, MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(vertical = 18.dp, horizontal = 6.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Icon(icon, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.secondary); Text(label, style = MaterialTheme.typography.labelMedium.fitted(1.5f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    }

/** A small look at a chosen photo or the first page of a PDF. */
@Composable private fun Paper(uri: Uri, remove: () -> Unit) {
    val files = LocalContext.current.contentResolver
    val look by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching {
            if (files.isPdf(uri)) files.openFileDescriptor(uri, "r")!!.use { file -> PdfRenderer(file).use { pdf -> pdf.openPage(0).use { page ->
                createBitmap(240, (240L * page.height / page.width.coerceAtLeast(1)).coerceIn(1, 480).toInt()).also { it.eraseColor(android.graphics.Color.WHITE); page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } } }
            // Never larger than this, whatever another app shared. A huge bitmap ends the app when it is drawn.
            else shot(files, uri, 360).jpeg.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }.getOrNull()?.asImageBitmap() }
    }
    Box(Modifier.size(96.dp, 118.dp)) {
        Box(Modifier.fillMaxSize().padding(top = 6.dp, end = 6.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh), Alignment.Center) { look?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Icon(Icons.Rounded.Description, null) }
        RoundButton(Icons.Rounded.Close, t(R.string.astra_remove_file), Modifier.align(Alignment.TopEnd), onClick = remove)
    }
}

@Composable internal fun ImportPage(page: Page.Import) {
    val stage = stage()
    val desk = stage.astra
    val nav = stage.nav
    val context = LocalContext.current
    val bengali = bengali()
    var receipt by rememberSaveable { mutableStateOf(page.receipt) }
    var text by rememberSaveable { mutableStateOf(page.text) }
    var files by rememberSaveable { mutableStateOf(ArrayList(page.files)) }
    val gate = rememberGate()
    val work by desk.importing.state.collectAsState()
    val bill by desk.receipt.state.collectAsState()
    val given = page.trip?.let(stage.book::trip)
    // What was read for the last visit doesn't belong to this one.
    var begun by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (begun) return@LaunchedEffect
        // Something new was brought, so the answer about the one before would be taken for this one.
        val new = page.text.isNotEmpty() || page.files.isNotEmpty()
        if (new || work != Work.Busy) desk.importing.clear()
        if (new || bill != Work.Busy) desk.receipt.clear()
        begun = true
    }

    fun read() = gate.pass {
        val uris = files.map(Uri::parse)
        val load = suspend { context.contentResolver.forAstra(uris) }
        if (receipt) desk.receipt(bengali, load) else desk.import(text, load, given, stage.atlas, bengali, stage.home.fetch)
    }
    val now = if (receipt) bill else work
    val brought = work.value
    val paid = bill.value
    PapersGo(page, now == Work.Busy, begun && (if (receipt) paid else brought) != null, files.map(Uri::parse)) { files = ArrayList(it.map(Uri::toString)) }
    if (begun && !receipt && brought != null) { Found(brought, given, { desk.importing.clear() }); return }
    Page(t(if (receipt) R.string.astra_way_receipt else R.string.astra_way_import), nav::back, gap = 18.dp, bottom = if (now == Work.Busy || paid != null && receipt) null else ({
        BigButton(t(R.string.astra_read_it), enabled = files.isNotEmpty() || !receipt && text.isNotBlank(), icon = Icons.Rounded.AutoAwesome, onClick = ::read)
    })) {
        if (now == Work.Busy) { Thinking(listOf(t(R.string.astra_reading_paper), t(if (receipt) R.string.astra_adding_up else R.string.astra_finding_places))); return@Page }
        if (receipt && paid != null) { Bill(paid, given) { desk.receipt.clear(); files = arrayListOf() }; return@Page }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(t(R.string.astra_kind_booking), icon = Icons.Rounded.ConfirmationNumber, on = !receipt) { receipt = false }
            Pill(t(R.string.astra_kind_receipt), icon = Icons.AutoMirrored.Rounded.ReceiptLong, on = receipt) { receipt = true }
        }
        Text(t(if (receipt) R.string.astra_receipt_text else R.string.astra_import_text), style = MaterialTheme.typography.bodyLarge)
        now.problem?.let { Trouble(it, retry = ::read, other = t(R.string.astra_by_hand)) { by(receipt, given, nav) } }
        Sources(files.map(Uri::parse), { files = ArrayList(it.map(Uri::toString)) }, pdf = !receipt)
        if (!receipt) Input(t(R.string.astra_paste), text, lines = 4, limit = 30_000, help = t(R.string.astra_paste_help)) { text = it }
        Hint(t(R.string.astra_nothing_saved))
    }
}

private fun by(receipt: Boolean, trip: Trip?, nav: Nav) = if (trip == null) nav.home(Tab.HOME) else nav.replace(if (receipt) Page.OfBill(trip.id) else Page.OfTrip(trip.id, "book"))

/** The trips somebody may add to: the [given] one first, then the one the dates belong to. */
private fun Stage.openTrips(dates: List<String>, given: Trip?): List<Trip> = book.state?.trips.orEmpty().filter { trip -> book.link(trip.id).let { it == null || it.ended.isNotEmpty() || it.role != "viewer" } }
    .sortedWith(compareByDescending<Trip> { it.id == given?.id }.thenByDescending { trip -> dates.count { it in trip.startDate..trip.endDate } }.thenByDescending { it.endDate >= Dates.format(LocalDate.now()) }.thenBy { it.startDate })

@Composable private fun Bill(paid: AstraReceipt, given: Trip?, again: () -> Unit) {
    val stage = stage()
    val trips = remember { stage.openTrips(listOf(paid.date), given) }
    var chosen by rememberSaveable { mutableStateOf(trips.firstOrNull()?.id) }
    Ticket(foot = {
        Row(verticalAlignment = Alignment.CenterVertically) { Text(t(R.string.astra_total), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(paid.total?.let { num(plainAmount(it)) + " " + paid.currency } ?: t(R.string.astra_no_total), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineSmall) }
    }) {
        Hint(listOfNotNull(paid.date.takeIf { Dates.parseOrNull(it) != null }?.let { longDate(it) }, t(costName(paid.category))).joinToString(" · "))
        Text(paid.merchant.ifBlank { t(R.string.astra_kind_receipt) }, style = MaterialTheme.typography.headlineMedium)
        paid.items.take(8).forEach { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Text(it.name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant); Text(num(plainAmount(it.amount))) } }
    }
    if (paid.unclear.isNotBlank()) Banner(paid.unclear, tone = Tone.WARN)
    if (trips.isEmpty()) { Banner(t(R.string.no_open_trips)); return }
    Section(t(R.string.astra_which_trip))
    WrapChips(trips.take(6), trips.filter { it.id == chosen }, single = true, label = { it.name }) { chosen = it.id }
    BigButton(t(R.string.astra_make_bill), enabled = chosen != null) {
        val code = paid.currency.ifBlank { "BDT" }
        stage.astra.giveBill(chosen!!, CostItem("", paid.merchant, 0, paid.category, currency = code, original = paid.total?.let(::plainAmount).orEmpty(),
            rate = if (code == "BDT") "1" else stage.book.trip(chosen!!)?.rates?.get(code) ?: stage.home.rates.table.value?.taka?.get(code)?.toPlainString().orEmpty(), date = paid.date))
        stage.nav.replace(Page.OfBill(chosen!!))
    }
    SoftButton(t(R.string.astra_other_photo), Modifier.fillMaxWidth(), onClick = again)
}

@androidx.annotation.StringRes private fun ticketKind(kind: String) = when (kind) { "Ferry" -> R.string.by_ferry; "Transfer" -> R.string.astra_transfer; "Insurance" -> R.string.astra_insurance; else -> bookingName(kind) }

/** What was read, as tickets, places and costs. Everything ticked is saved together, with one way back. */
@Composable private fun Found(brought: Brought, given: Trip?, again: () -> Unit) {
    val stage = stage()
    val found = brought.found
    val trips = remember { stage.openTrips(found.bookings.map { it.date }, given) }
    val fits = trips.firstOrNull { trip -> found.bookings.any { it.date in trip.startDate..trip.endDate } }
    var target by rememberSaveable { mutableStateOf(trips.find { it.id == given?.id }?.id ?: fits?.id ?: "new") }
    val shelf by stage.book.view.collectAsState()
    val trip = (shelf as? Shelf.Open)?.state?.trips?.find { it.id == target }
    val table by stage.home.rates.table.collectAsState()
    val rates = remember(trip, table) { table?.taka.orEmpty().mapValues { it.value.toPlainString() } + trip?.rates.orEmpty() }
    val bills = found.costs.map { it.toCost(rates, t(costName(it.category))) }
    // The same thing on two papers.
    fun again(booking: Int) = found.bookings.take(booking).any { found.bookings[booking].repeats(it) }
    fun known(place: Int) = brought.places[place].second?.let { here -> trip?.stops.orEmpty().any { it.place.sameAs(here) } || brought.places.take(place).any { it.second?.sameAs(here) == true } } == true
    // Keyed by the trip, because what is double depends on it.
    var bookings by rememberSaveable(target) { mutableStateOf(found.bookings.indices.filter { i -> trip?.twin(found.bookings[i]) == null && !again(i) }) }
    var places by rememberSaveable(target) { mutableStateOf(brought.places.indices.filter { !known(it) }) }
    var costs by rememberSaveable(target) { mutableStateOf(found.costs.indices.filter { trip?.twin(found.costs[it]) == null }) }
    var days by rememberSaveable { mutableStateOf(mapOf<Int, String>()) }
    var dating by rememberSaveable { mutableStateOf<Int?>(null) }
    val kinds = found.bookings.map { t(ticketKind(it.kind)) }
    val here = brought.places.firstNotNullOfOrNull { it.second }
    val city = remember(here) { here?.let { stage.atlas.guideFor(it)?.place } ?: here }
    val newName = city?.let { t(R.string.trip_name_for, it.label()) } ?: t(R.string.astra_new_trip)
    val me = stage.home.settings.name.ifBlank { t(R.string.me) }
    fun FoundBooking.day(i: Int) = date.ifBlank { days[i].orEmpty() }
    val undated = bookings.any { found.bookings[it].day(it).isBlank() }
    val kept = costs.filter { bills[it] != null }
    val count = bookings.size + places.size + kept.size
    val said = many(R.plurals.astra_saved, count)

    // Days of travelling are in the bookings. What was paid when only helps where there are none.
    val used = (bookings.map { found.bookings[it].day(it) }.ifEmpty { kept.map { found.costs[it].date } }).filter { Dates.parseOrNull(it) != null }.sorted()
    val start = used.firstOrNull() ?: Dates.format(LocalDate.now().plusDays(30))
    val end = minOf(maxOf(used.lastOrNull() ?: Dates.format(Dates.parse(start).plusDays(3)), Dates.format(Dates.parse(start).plusDays((places.maxOfOrNull { brought.places[it].first.day ?: 1 } ?: 1).coerceIn(1, 60) - 1L))), Dates.format(Dates.parse(start).plusDays(59)))

    var saving by remember { mutableStateOf(false) }
    fun save() {
        if (saving) return
        saving = true
        val all = bookings.map { i -> found.bookings[i].copy(date = found.bookings[i].day(i)).toBooking(kinds[i]) }
        fun Trip.filled(): Trip {
            val stops = places.mapNotNull { i -> brought.places[i].let { (from, place) -> place?.let { Stop(it, from.day?.let { day -> this.days.getOrNull(day - 1)?.date }.orEmpty(), minutes = stage.atlas.pointFor(it)?.minutes ?: 60, notes = from.note) } } }
            val names = places.mapNotNull { i -> brought.places[i].takeIf { it.second == null }?.first?.let { listOf(it.name, it.city, it.note).filter(String::isNotBlank).joinToString(", ") } }
            val new = kept.mapNotNull { bills[it] }
            return copy(bookings = this.bookings + all, stops = (this.stops + stops).ordered(), ideas = (ideas + names).distinct(), costs = this.costs + new, rates = new.filter { it.currency != "BDT" }.associate { it.currency to it.rate } + this.rates)
        }
        if (trip != null) { stage.change(trip.id, said) { it.filled() }; stage.nav.replace(Page.OfTrip(trip.id)) }
        else {
            val made = Trip(newId(), newName, start, end, 0, listOf(Traveller(newId(), me, "Adult")), destination = city, countryId = stage.atlas.countryOf(city)?.id).onDates(start, end).filled()
            stage.book.put(made)
            stage.nav.replace(Page.OfTrip(made.id))
        }
    }

    PageFrame(t(R.string.astra_found), again, bottom = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (undated) Hint(t(R.string.astra_needs_date))
            BigButton(if (count == 0) t(R.string.astra_nothing_ticked) else many(R.plurals.astra_save, count), enabled = count > 0 && !undated, icon = Icons.Rounded.Check, onClick = ::save)
        }
    }) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(inside), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (count == 0 && found.bookings.isEmpty() && found.places.isEmpty() && found.costs.isEmpty()) item { Empty(Icons.Rounded.SearchOff, t(R.string.astra_found_none), t(R.string.astra_found_none_text), t(R.string.astra_other_photo), again) }
            else item(key = "where") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Section(t(R.string.astra_which_trip))
                    WrapChips(trips.take(6).map { it.id } + "new", listOf(target), single = true, label = { id -> trips.find { it.id == id }?.name ?: t(R.string.astra_new_trip) }) { target = it }
                    if (trip == null) Hint(newName + " · " + dates(start, end))
                }
            }
            if (found.bookings.isNotEmpty()) item(key = "b") { Text(t(R.string.astra_bookings), Modifier.padding(top = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge) }
            itemsIndexed(found.bookings, key = { i, _ -> "b$i" }) { i, booking ->
                val double = trip?.twin(booking)
                val on = i in bookings
                Ticket(Modifier.alpha(if (on) 1f else 0.62f), { bookings = if (on) bookings - i else bookings + i }, foot = {
                    Ticked(t(if (double != null || again(i)) R.string.astra_double else R.string.astra_keep_this), on, double?.name) { bookings = if (it) bookings + i else bookings - i }
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Icon(bookingIcon(booking.kind), null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.secondary); Hint(kinds[i]) }
                    Text(booking.name, style = MaterialTheme.typography.titleLarge)
                    val day = booking.day(i)
                    if (day.isBlank()) SoftButton(t(R.string.astra_set_date), icon = Icons.Rounded.CalendarMonth) { dating = i }
                    else Text(listOfNotNull(longDate(day), Dates.minutes(booking.time)?.let { clock(it) }).joinToString(" · "), style = MaterialTheme.typography.titleSmall)
                    if (trip != null && day.isNotBlank() && day !in trip.startDate..trip.endDate) Hint(t(R.string.astra_outside), color = MaterialTheme.colorScheme.tertiary)
                    listOf(booking.address, booking.details).filter { it.isNotBlank() }.forEach { Hint(it) }
                    if (booking.code.isNotBlank()) Text(t(R.string.astra_code, booking.code), style = MaterialTheme.typography.labelLarge)
                }
            }
            if (brought.places.isNotEmpty()) item(key = "p") { Text(t(R.string.astra_found_places), Modifier.padding(top = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge) }
            itemsIndexed(brought.places, key = { i, _ -> "p$i" }) { i, (from, place) ->
                Card(padding = 10.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (place != null) PlacePhoto(place, Modifier.size(72.dp).clip(MaterialTheme.shapes.small), 330) else KindTile("sight", from.name, Modifier.size(72.dp).clip(MaterialTheme.shapes.small))
                        Box(Modifier.weight(1f)) {
                            Ticked(place?.label() ?: from.name, i in places, when { place == null -> t(R.string.astra_not_on_map); known(i) -> t(R.string.astra_double); else -> listOf(place.area, from.note).filter { it.isNotBlank() }.joinToString(" · ") }) { places = if (it) places + i else places - i }
                        }
                    }
                }
            }
            if (found.costs.isNotEmpty()) item(key = "c") {
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t(R.string.astra_costs), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Card(gap = 0.dp) {
                        found.costs.forEachIndexed { i, cost ->
                            val bill = bills[i]
                            Ticked(cost.label.ifBlank { t(costName(cost.category)) }, i in costs && bill != null, when { bill == null -> t(R.string.astra_no_rate, cost.currency); trip?.twin(cost) != null -> t(R.string.astra_double); cost.currency == "BDT" -> null; else -> num(plainAmount(cost.amount)) + " " + cost.currency }, bill != null, end = {
                                if (bill != null) Text(taka(bill.amountBdt), style = MaterialTheme.typography.titleSmall)
                            }) { costs = if (it) costs + i else costs - i }
                        }
                    }
                }
            }
            if (found.unclear.isNotEmpty()) item(key = "u") { Banner(found.unclear.joinToString("\n"), tone = Tone.WARN, title = t(R.string.astra_unclear)) }
        }
    }
    dating?.let { i -> DayPicker(trip?.let { Dates.parse(it.startDate) }, { dating = null }) { days = days + (i to Dates.format(it)) } }
}
