package app.chhuti.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.math.BigDecimal
import java.time.temporal.ChronoUnit

@Composable internal fun MoneyTab(view: TripView) {
    val stage = stage()
    val trip = view.trip
    var converting by rememberSaveable { mutableStateOf(false) }
    Scrolling {
        BudgetCard(view)
        if (view.canEdit) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton(t(R.string.add_bill), Modifier.weight(1f), icon = Icons.Rounded.Add) { stage.nav.open(Page.OfBill(trip.id)) }
            FilledTonalIconButton({ stage.nav.open(Page.Import(trip.id)) }, Modifier.size(54.dp), shape = MaterialTheme.shapes.medium) { Icon(Icons.Rounded.DocumentScanner, t(R.string.trip_scan)) }
            FilledTonalIconButton({ converting = true }, Modifier.size(54.dp), shape = MaterialTheme.shapes.medium) { Icon(Icons.Rounded.CurrencyExchange, t(R.string.tool_converter)) }
        } else SoftButton(t(R.string.tool_converter), icon = Icons.Rounded.CurrencyExchange) { converting = true }
        val missing = view.visaFees.values.flatMap { it.missingRates }.distinct()
        // A rate counts from its first digit, so its field stays for as long as this page does.
        var asked by rememberSaveable { mutableStateOf(listOf<String>()) }
        LaunchedEffect(missing) { asked = (asked + missing).distinct() }
        if (missing.isNotEmpty()) Banner(t(R.string.visa_needs_rate, missing.joinToString(", ")), tone = Tone.WARN)
        if (view.canEdit) (asked + missing).distinct().forEach { RateField(view, it) }
        view.visaFees.values.let { fees -> fees.find { it.unknown } ?: fees.find { !it.confirmed } }?.let { feeDoubt(it) }?.let { Hint(it, color = MaterialTheme.colorScheme.tertiary) }
        Settling(view)
        Spending(view)
        Bills(view)
        Paybacks(view)
    }
    if (converting) ToolSheet(Tool.CONVERTER, trip) { converting = false }
}

/** How much of something is used up. The words beside it say the same, so it stays silent for a screen reader. */
@Composable internal fun Meter(part: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.secondary, height: Dp = 10.dp) =
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).clearAndSetSemantics { }) {
        Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().background(color, CircleShape))
    }

@Composable private fun BudgetCard(view: TripView) {
    val stage = stage()
    val trip = view.trip
    val left = trip.budgetBdt - view.spent
    val scheme = MaterialTheme.colorScheme
    val used = if (trip.budgetBdt > 0) view.spent.toFloat() / trip.budgetBdt else 0f
    @Composable fun words() {
        Hint(t(if (view.phase == Phase.BEFORE) R.string.planned_so_far else R.string.spent_so_far))
        Text(taka(view.spent), style = MaterialTheme.typography.displaySmall)
        if (trip.budgetBdt > 0) Text(if (left >= 0) t(R.string.left_of, taka(left), taka(trip.budgetBdt)) else t(R.string.over_by, taka(-left), taka(trip.budgetBdt)), style = MaterialTheme.typography.titleSmall, color = if (left < 0) scheme.error else scheme.onSurface)
    }
    Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(12.dp)) {
        if (trip.budgetBdt > 0 && !tight()) Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { words() }
            Ring(used, Modifier.clearAndSetSemantics { }, if (left < 0) scheme.error else scheme.secondary) { Text(t(R.string.trip_percent, (used * 100).toInt()), style = MaterialTheme.typography.titleMedium) }
        } else {
            Column { words() }
            if (trip.budgetBdt > 0) Meter(used, color = if (left < 0) scheme.error else scheme.secondary) else if (view.canEdit) SoftButton(t(R.string.set_budget)) { stage.nav.open(Page.EditTrip(trip.id)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val days = if (view.phase == Phase.DURING) ChronoUnit.DAYS.between(view.today, Dates.parse(trip.endDate)).toInt() + 1 else trip.days.size
            @Composable fun fact(icon: ImageVector, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(18.dp), tint = scheme.secondary); Text(text, style = MaterialTheme.typography.labelLarge) }
            if (left > 0 && view.phase != Phase.AFTER) fact(Icons.Rounded.CalendarMonth, t(if (view.phase == Phase.DURING) R.string.per_day_rest else R.string.per_day_left, taka(left / days)))
            if (trip.travellers.size > 1) fact(Icons.Rounded.Person, t(R.string.each_person, taka(view.spent / trip.travellers.size)))
        }
    }
}

/** The foot of a paper receipt, torn in small round bites. */
private val receiptShape = GenericShape { size, _ ->
    val bite = size.width / (size.width / 34f).toInt().coerceAtLeast(8)
    val round = bite * 0.36f
    moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height - round)
    var x = size.width
    while (x > bite * 0.5f) { quadraticTo(x - bite / 2, size.height + round, x - bite, size.height - round); x -= bite }
    close()
}
@Composable private fun Receipt(body: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth().lift(receiptShape, 10.dp), receiptShape, MaterialTheme.colorScheme.surfaceContainerLowest) { Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 26.dp), content = body) }

/** What was bought, with dots from its last word to the price beside it. */
@Composable private fun Leading(text: String, modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.outline
    var laid by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(text, modifier.drawBehind {
        val lines = laid ?: return@drawBehind
        val last = lines.lineCount - 1
        val y = lines.getLineBaseline(last) - 1.dp.toPx()
        val from = lines.getLineRight(last) + 8.dp.toPx()
        if (from < size.width) drawLine(ink, Offset(from, y), Offset(size.width, y), 1.8.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(0.1f, 6.dp.toPx())))
    }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, onTextLayout = { laid = it })
}

/** Where the money goes, largest first. One colour, because length already says how much. */
@Composable private fun Spending(view: TripView) {
    val visa = view.visaFees.values.sumOf { it.known }
    val parts = (view.trip.costs.groupBy { if (it.category in costKinds) it.category else "Other" }.mapValues { (_, list) -> list.sumOf { it.amountBdt } } +
        if (visa > 0) mapOf("Visa" to visa) else emptyMap()).entries.sortedByDescending { it.value }
    if (parts.isEmpty()) return
    val most = parts.first().value.coerceAtLeast(1)
    Section(t(R.string.where_it_goes))
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        parts.forEach { (kind, amount) ->
            Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.small), Alignment.Center) { Icon(costIcon(kind), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
                Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                    Row { Text(t(costName(kind)), Modifier.weight(1f)); Text(taka(amount), style = MaterialTheme.typography.titleSmall) }
                    Meter(amount.toFloat() / most, height = 8.dp)
                }
            }
        }
        if (visa > 0) Hint(t(R.string.visa_note))
    }
}

@Composable private fun Bills(view: TripView) {
    val stage = stage()
    val trip = view.trip
    Section(t(R.string.bills))
    if (trip.costs.isEmpty()) { Empty(Icons.AutoMirrored.Rounded.ReceiptLong, t(R.string.bills_empty), t(R.string.bills_empty_text)); return }
    val byDay = trip.costs.withIndex().sortedWith(compareByDescending<IndexedValue<CostItem>> { it.value.date }.thenByDescending { it.index }).map { it.value }.groupBy { it.date }
    Receipt {
        byDay.entries.forEachIndexed { i, (date, bills) ->
            Text(if (date.isBlank()) t(R.string.no_date) else longDate(date), Modifier.padding(top = if (i == 0) 0.dp else 14.dp, bottom = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            bills.forEach { bill ->
                val payer = trip.travellers.find { it.id == bill.payerId }
                val people = bill.parts(trip.travellers).size
                val detail = listOfNotNull(payer?.let { t(R.string.paid_by, it.name) }, if (payer != null && people < trip.travellers.size) many(R.plurals.for_people, people) else null).joinToString(" · ").ifBlank { t(costName(bill.category)) }
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall).clickable(role = Role.Button) { stage.nav.open(Page.OfBill(trip.id, bill.id)) }.heightIn(min = 48.dp).padding(vertical = 7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Icon(costIcon(bill.category), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.secondary)
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Leading(bill.label, Modifier.weight(1f).alignBy(LastBaseline)); Text(taka(bill.amountBdt), Modifier.alignBy(LastBaseline), style = MaterialTheme.typography.titleSmall) }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Hint(detail, Modifier.weight(1f)); if (bill.currency != "BDT") Hint(num(bill.original) + " " + bill.currency) }
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 10.dp), 2.dp, MaterialTheme.colorScheme.onSurface)
        Row { Text(t(R.string.trip_total), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(taka(trip.costs.sumOf { it.amountBdt }), style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable private fun Settling(view: TripView) {
    val context = LocalContext.current
    val trip = view.trip
    val today = Dates.format(view.today)
    if (trip.travellers.size < 2 || trip.costs.none { it.payerId != null } && trip.payments.isEmpty()) return
    val transfers = remember(trip) { trip.settlements() }
    val balances = remember(trip) { trip.balances() }
    val said = t(R.string.payment_added)
    val lines = transfers.map { t(R.string.pays, it.from.name, it.to.name) + ": " + taka(it.amount) }
    val title = t(R.string.settle_up)
    Section(title, action = if (transfers.isEmpty()) null else t(R.string.send_list)) { context.shareText((listOf(trip.name) + lines).joinToString("\n"), title) }
    if (transfers.isEmpty()) Banner(t(R.string.all_settled), tone = Tone.GOOD)
    transfers.forEach { transfer ->
        Card(padding = 16.dp, gap = 12.dp) {
            Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Avatar(transfer.from.name, 46.dp)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(taka(transfer.amount), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge.fitted(1.3f), maxLines = 1)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { HorizontalDivider(Modifier.weight(1f), 2.dp, MaterialTheme.colorScheme.primary); Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) }
                    Text(t(R.string.pays, transfer.from.name, transfer.to.name), Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
                Avatar(transfer.to.name, 46.dp)
            }
            if (view.canEdit) SoftButton(t(R.string.mark_paid), Modifier.fillMaxWidth(), icon = Icons.Rounded.Check) {
                view.edit(said) { it.copy(payments = it.payments + Payment(newId(), transfer.from.id, transfer.to.id, transfer.amount, today)) }
            }
        }
    }
    Card(gap = 12.dp) {
        balances.forEach { person ->
            Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(person.traveller.name)
                // What it comes to stands beside the name when both fit, and the smaller line always has the whole width.
                Column(Modifier.weight(1f)) {
                    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text(person.traveller.name, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleSmall)
                        Text(when { person.net > 0 -> t(R.string.gets_back, taka(person.net)); person.net < 0 -> t(R.string.owes, taka(-person.net)); else -> t(R.string.even) }, style = MaterialTheme.typography.labelLarge,
                            color = if (person.net < 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                    }
                    Hint(t(R.string.paid_share, taka(person.paid), taka(person.share)))
                }
            }
        }
    }
    Hint(t(R.string.settle_text))
}

@Composable private fun Paybacks(view: TripView) {
    val trip = view.trip
    val names = trip.travellers.associate { it.id to it.name }
    val list = trip.payments.filter { it.from in names && it.to in names }
    if (list.isEmpty()) return
    val gone = t(R.string.payment_removed)
    Section(t(R.string.paybacks))
    Card(padding = 4.dp, gap = 0.dp) {
        list.sortedByDescending { it.date }.forEach { payment ->
            Line(t(R.string.paid_to, names.getValue(payment.from), names.getValue(payment.to)), Modifier.padding(horizontal = 12.dp), payment.date.ifBlank { null }?.let { shortDate(it) }, Icons.Rounded.Handshake, end = {
                Text(taka(payment.amountBdt), style = MaterialTheme.typography.titleSmall)
                if (view.canEdit) IconButton({ view.edit(gone) { it.copy(payments = it.payments.filterNot { p -> p.id == payment.id }) } }) { Icon(Icons.Rounded.Close, t(R.string.remove)) }
            })
        }
    }
}

// One bill

@Composable internal fun BillPage(view: TripView, id: String?) {
    val stage = stage()
    val trip = view.trip
    val opened = remember { trip }
    val old = opened.costs.find { it.id == id }
    // What Astra read on a receipt fills the form of a new bill. Nothing is saved before the person says so.
    val given = old ?: remember { if (id == null) stage.astra.takeBill(opened.id) else null }
    // Chosen when the form opens, so that saving twice or syncing twice can never make two bills.
    val billId = rememberSaveable { id ?: newId() }
    val everyone = trip.travellers.map { it.id }
    val during = view.phase == Phase.DURING
    val me = trip.travellers.find { it.member != null && it.member == view.me }?.id ?: everyone.singleOrNull()
    val local = view.borders.firstNotNullOfOrNull { stage.atlas.country(it.id)?.facts?.code() } ?: stage.atlas.country(trip.mainCountry(stage.atlas))?.facts?.code()
    fun rateFor(code: String) = if (code == "BDT") "1" else trip.rates[code] ?: trip.costs.lastOrNull { it.currency == code && it.rate.isNotBlank() }?.rate.orEmpty()

    var label by rememberSaveable { mutableStateOf(given?.label.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(given?.let { it.original.ifBlank { it.amountBdt.toString() } }.orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(given?.currency ?: local?.takeIf { during } ?: "BDT") }
    var rate by rememberSaveable { mutableStateOf(given?.rate?.ifBlank { null } ?: rateFor(currency)) }
    var category by rememberSaveable { mutableStateOf(given?.category?.takeIf { it in costKinds } ?: if (during) "Food" else "Transport") }
    var date by rememberSaveable { mutableStateOf(given?.date?.takeIf { old != null || it.isNotBlank() } ?: if (during) Dates.format(view.today) else "") }
    var payer by rememberSaveable { mutableStateOf(if (old != null) old.payerId else me.takeIf { during }) }
    var people by rememberSaveable { mutableStateOf(ArrayList(old?.participants?.filter { it in everyone }?.ifEmpty { null } ?: everyone)) }
    var split by rememberSaveable { mutableStateOf(old?.split ?: "equal") }
    var shares by rememberSaveable { mutableStateOf(HashMap(old?.shares.orEmpty())) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }

    val inBill = everyone.filter { it in people }
    val weights = when (split) { "shares" -> inBill.associateWith { shares[it] ?: "1" }; "exact" -> inBill.associateWith { shares[it].orEmpty() }; else -> emptyMap() }
    val money = Money.convert(amount, if (currency == "BDT") "1" else rate)
    val bill = CostItem(billId, label.trim().ifBlank { t(costName(category)) }, money ?: 0, category, payer, currency, amount.asciiDigits().trim(), if (currency == "BDT") "1" else rate.asciiDigits().trim(),
        inBill, split, weights.filterValues { it.isNotBlank() }.mapValues { it.value.asciiDigits().trim() }, date)
    val parts = if (money == null) emptyMap() else bill.parts(trip.travellers)
    val rest = if (split == "exact") exactRemainder(amount, weights.values) else null
    val amountProblem = if (Money.parse(amount)?.signum() != 1) t(R.string.need_amount) else null
    val rateProblem = if (currency != "BDT" && Money.parse(rate)?.signum() != 1) t(R.string.rate_wrong) else null
    val problems = listOfNotNull(amountProblem, rateProblem,
        t(R.string.amount_range).takeIf { amountProblem == null && rateProblem == null && (money == null || money + trip.costs.filter { it.id != billId }.sumOf { it.amountBdt } > MOST_TAKA) },
        t(R.string.need_split_people).takeIf { inBill.isEmpty() || split != "equal" && parts.isEmpty() && money != null },
        rest?.takeIf { it.signum() != 0 }?.let { t(if (it.signum() > 0) R.string.exact_left else R.string.exact_over, num(it.abs().toPlainString()), currency) })
    val removed = t(R.string.bill_removed)

    fun save() {
        tried = true
        if (problems.isNotEmpty()) return
        val rates = if (currency == "BDT" || currency in opened.rates) opened.rates else opened.rates + (currency to bill.rate)
        val edited = opened.copy(costs = if (old == null) opened.costs + bill else opened.costs.map { if (it.id == billId) bill else it }, rates = rates)
        view.edit { it.saving(opened, edited) }
        stage.nav.back()
    }

    Page(t(if (old == null) R.string.add_bill else R.string.bill), stage.nav::back, actions = {
        if (old != null && view.canEdit) IconButton({ stage.nav.back(); view.edit(removed) { it.copy(costs = it.costs.filterNot { cost -> cost.id == billId }) } }) { Icon(Icons.Rounded.DeleteOutline, t(R.string.delete_bill)) }
    }, bottom = if (!view.canEdit) null else ({ BigButton(t(R.string.save_bill), onClick = ::save) })) {
        if (!view.canEdit && old != null) { BillFacts(view, old); Talk(view, billId); return@Page }
        val sum = @Composable { m: Modifier -> Input(t(R.string.amount), amount, m, typing = Typing.NUMBER, limit = 16, error = if (tried) amountProblem else null) { amount = it } }
        val unit = @Composable { m: Modifier -> PickField(t(R.string.currency), currency, m.padding(top = 8.dp), icon = Icons.Rounded.Payments) { choosing = true } }
        if (snug()) { sum(Modifier); unit(Modifier) } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { sum(Modifier.weight(1f)); unit(Modifier.weight(0.72f)) }
        if (currency != "BDT") {
            Input(t(R.string.rate_of, currency), rate, typing = Typing.NUMBER, limit = 14, error = if (tried) rateProblem else null, help = money?.let { "= " + taka(it) }) { rate = it }
            RateSource(currency) { rate = it }
        }
        Input(t(R.string.what_for), label, limit = 120) { label = it }
        WrapChips(costKinds, listOf(category), single = true, icon = ::costIcon, label = { t(costName(it)) }) { category = it }
        PickField(t(R.string.date), date.ifBlank { null }?.let { longDate(it) } ?: t(R.string.no_date), onClear = if (date.isBlank()) null else ({ date = "" })) { picking = true }

        if (trip.travellers.size > 1) {
            Section(t(R.string.who_paid))
            WrapChips(listOf(null) + everyone, listOf(payer), single = true, label = { who -> trip.travellers.find { it.id == who }?.name ?: t(R.string.nobody_yet) }) { payer = it }
            if (payer == null) Hint(t(R.string.nobody_yet_text))
            Section(t(R.string.split_between))
            WrapChips(listOf("equal", "shares", "exact"), listOf(split), single = true, label = { t(when (it) { "equal" -> R.string.split_equal; "shares" -> R.string.split_shares; else -> R.string.split_exact }) }) { split = it; shares = HashMap() }
            Card(padding = 12.dp, gap = 4.dp) {
                trip.travellers.forEach { person ->
                    val on = person.id in people
                    Ticked(person.name, on, if (on) parts[person.id]?.let { taka(it) } ?: taka(0).takeIf { money != null } else t(R.string.not_part), end = {
                        if (on && split == "shares") Shares(person.name, shares[person.id]?.toIntOrNull() ?: 1) { value -> shares = HashMap(shares + (person.id to value.toString())) }
                    }) { people = ArrayList(if (on) people - person.id else people + person.id) }
                    if (on && split == "exact") Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Input(t(R.string.part_of, person.name, currency), shares[person.id].orEmpty(), Modifier.weight(1f), typing = Typing.NUMBER, limit = 16) { shares = HashMap(shares + (person.id to it)) }
                        if (rest != null && rest.signum() > 0 && shares[person.id].isNullOrBlank()) TextButton({ shares = HashMap(shares + (person.id to rest.toPlainString())) }) { Text(t(R.string.the_rest)) }
                    }
                }
            }
            if (rest != null && rest.signum() != 0) Text(t(if (rest.signum() > 0) R.string.exact_left else R.string.exact_over, num(rest.abs().toPlainString()), currency), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
        }
        if (tried) problems.forEach { Banner(it, tone = Tone.ERROR) }
        if (old != null && view.shared) Talk(view, billId)
    }
    if (choosing) CurrencySheet(listOfNotNull("BDT", local) + trip.rates.keys, { choosing = false }) { code -> choosing = false; if (code != currency) { currency = code; rate = rateFor(code) } }
    if (picking) DayPicker(Dates.parseOrNull(date) ?: if (during) view.today else Dates.parse(trip.startDate), { picking = false }) { date = Dates.format(it) }
}

@Composable private fun Shares(name: String, value: Int, change: (Int) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    IconButton({ change(value - 1) }, enabled = value > 0) { Icon(Icons.Rounded.Remove, t(R.string.fewer, name)) }
    Text(t(R.string.times, value), Modifier.widthIn(min = 30.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
    IconButton({ change(value + 1) }, enabled = value < 20) { Icon(Icons.Rounded.Add, t(R.string.more_of, name)) }
}

/** The same bill for somebody who may only look. */
@Composable private fun BillFacts(view: TripView, bill: CostItem) {
    Strong(bill.label)
    Text(taka(bill.amountBdt), style = MaterialTheme.typography.displaySmall)
    if (bill.currency != "BDT") Hint(t(R.string.bill_rate, num(bill.original), bill.currency, num(bill.rate)))
    view.trip.travellers.find { it.id == bill.payerId }?.let { Text(t(R.string.paid_by, it.name)) }
    val parts = bill.parts(view.trip.travellers)
    Card { view.trip.travellers.filter { it.id in parts }.forEach { person -> Row { Text(person.name, Modifier.weight(1f)); Text(taka(parts.getValue(person.id)), style = MaterialTheme.typography.titleSmall) } } }
}
