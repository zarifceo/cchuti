package app.chhuti.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.Locale

// Words

@Composable internal fun t(@StringRes id: Int, vararg args: Any): String = stringResource(id, *args)
@Composable internal fun many(@PluralsRes id: Int, count: Int, vararg args: Any = arrayOf(count)): String = pluralStringResource(id, count, *args)
@Composable internal fun locale(): Locale = LocalConfiguration.current.locales[0]
@Composable internal fun bengali(): Boolean = locale().language == "bn"

/** Shows 0-9 the way the language writes them. */
internal fun String.digits(locale: Locale) = if (locale.language != "bn") this else map { if (it in '0'..'9') '০' + (it - '0') else it }.joinToString("")
@Composable internal fun num(value: Any): String = value.toString().digits(locale())
@Composable internal fun taka(amount: Long): String = Money.taka(amount).digits(locale())
@Composable internal fun shortDate(date: String): String = Dates.short(date, locale())
@Composable internal fun longDate(date: String): String = Dates.pretty(date, locale())
@Composable internal fun dates(from: String, to: String): String = when {
    from == to -> longDate(from)
    from.take(7) == to.take(7) -> Dates.show(Dates.parse(from), "d", locale()) + "–" + longDate(to)
    from.take(4) == to.take(4) -> Dates.show(Dates.parse(from), "d MMM", locale()) + " – " + longDate(to)
    else -> longDate(from) + " – " + longDate(to)
}

@Composable internal fun duration(minutes: Int): String = when {
    minutes < 60 -> t(R.string.minutes_short, minutes)
    minutes % 60 == 0 -> t(R.string.hours_short, minutes / 60)
    else -> t(R.string.hours_minutes, minutes / 60, minutes % 60)
}
@Composable internal fun distance(km: Double): String =
    if (km < 0.95) t(R.string.metres, (km * 20).toInt().coerceAtLeast(1) * 50) else t(R.string.kilometres, num("%.${if (km < 10) 1 else 0}f".format(Locale.ROOT, km)))

// Leaving the app

internal fun Context.start(intent: Intent) {
    try { startActivity(intent) } catch (_: ActivityNotFoundException) { Toast.makeText(this, R.string.no_app, Toast.LENGTH_LONG).show() }
}
internal fun Context.openPage(url: String) {
    if (url.startsWith("https://") || url.startsWith("http://")) start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}
internal fun Context.shareText(text: String, title: String) =
    start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), title))

// Text

@Composable internal fun Section(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (action != null) TextButton(onAction, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(action) }
    }
}
@Composable internal fun Hint(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, align: TextAlign? = null, live: Boolean = false) =
    Text(text, if (live) modifier.semantics { liveRegion = LiveRegionMode.Polite } else modifier, color = color, style = MaterialTheme.typography.bodySmall, textAlign = align)
@Composable internal fun Strong(text: String, modifier: Modifier = Modifier, lines: Int = 3) =
    Text(text, modifier, style = MaterialTheme.typography.titleMedium, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable internal fun WebLink(label: String, url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { context.openPage(url) }.heightIn(min = 44.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelLarge)
        Icon(Icons.Rounded.ArrowOutward, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
    }
}

// Containers

@Composable internal fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
                              padding: Dp = 16.dp, gap: Dp = 8.dp, body: @Composable ColumnScope.() -> Unit) {
    val plain = color == MaterialTheme.colorScheme.surfaceContainerLowest
    val shape = MaterialTheme.shapes.medium
    val lifted = modifier.fillMaxWidth().then(if (plain) Modifier.lift(shape) else Modifier)
    val content = @Composable { Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(gap), content = body) }
    if (onClick == null) Surface(lifted, shape, color, contentColorFor(color), content = content)
    else Surface(onClick, lifted, shape = shape, color = color, contentColor = contentColorFor(color), content = content)
}

internal enum class Tone { INFO, WARN, ERROR, GOOD }

@Composable internal fun Banner(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.INFO, title: String? = null, action: String? = null,
                                second: String? = null, onSecond: () -> Unit = {}, onAction: () -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    val (back, front, icon) = when (tone) {
        Tone.INFO -> Triple(scheme.surfaceContainerHigh, scheme.onSurface, Icons.Rounded.Info)
        Tone.WARN -> Triple(scheme.tertiaryContainer, scheme.onTertiaryContainer, Icons.Rounded.ErrorOutline)
        Tone.ERROR -> Triple(scheme.errorContainer, scheme.onErrorContainer, Icons.Rounded.ErrorOutline)
        Tone.GOOD -> Triple(scheme.secondaryContainer, scheme.onSecondaryContainer, Icons.Rounded.CheckCircle)
    }
    Surface(modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, MaterialTheme.shapes.medium, back, front) {
        Row(Modifier.padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodySmall)
                if (action != null || second != null) FlowRow(Modifier.offset(x = (-10).dp)) {
                    if (action != null) TextButton(onAction, colors = ButtonDefaults.textButtonColors(contentColor = front), contentPadding = PaddingValues(horizontal = 10.dp)) { Text(action, fontWeight = FontWeight.Bold) }
                    if (second != null) TextButton(onSecond, colors = ButtonDefaults.textButtonColors(contentColor = front), contentPadding = PaddingValues(horizontal = 10.dp)) { Text(second) }
                }
            }
        }
    }
}

@Composable internal fun Tag(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, back: Color = MaterialTheme.colorScheme.surfaceContainerHigh, front: Color = MaterialTheme.colorScheme.onSurface) {
    Row(modifier.background(back, CircleShape).padding(horizontal = 11.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(15.dp), tint = front)
        Text(text, color = front, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable internal fun Empty(icon: ImageVector, title: String, text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), Alignment.Center) {
            Icon(icon, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Hint(text, align = TextAlign.Center)
        if (action != null) SoftButton(action, onClick = onAction)
    }
}

/** A tappable line with an icon, used for menus and lists. In a list of choices [selected] says whether this is the current one. */
@Composable internal fun Line(title: String, modifier: Modifier = Modifier, detail: String? = null, icon: ImageVector? = null, tint: Color = MaterialTheme.colorScheme.secondary,
                              end: (@Composable () -> Unit)? = null, selected: Boolean? = null, onClick: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).then(if (onClick == null) Modifier else if (selected != null) Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick) else Modifier.clickable(role = Role.Button, onClick = onClick))
        .heightIn(min = 52.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(23.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) Hint(detail)
        }
        if (end != null) end() else if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Rows between thin lines in one card. */
@Composable internal fun Rows(modifier: Modifier = Modifier, vararg rows: @Composable () -> Unit) = Card(modifier, padding = 0.dp, gap = 0.dp) {
    rows.forEachIndexed { i, row ->
        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) { row() }
    }
}

@Composable internal fun Avatar(name: String, size: Dp = 34.dp, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (back, front) = listOf(scheme.primaryContainer to scheme.onPrimaryContainer, scheme.secondaryContainer to scheme.onSecondaryContainer,
        scheme.tertiaryContainer to scheme.onTertiaryContainer)[Math.floorMod(name.hashCode(), 3)]
    Box(modifier.size(size).clip(CircleShape).background(back), Alignment.Center) {
        Text(initials(name), color = front, fontWeight = FontWeight.SemiBold, style = if (size < 30.dp) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** First letters of the first and last word. A Bengali letter keeps the vowel sign that belongs to it. */
internal fun initials(name: String): String {
    fun first(word: String) = java.text.BreakIterator.getCharacterInstance().run { setText(word); word.substring(0, next().coerceAtLeast(0)) }
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when (words.size) { 0 -> "?"; 1 -> first(words[0]).uppercase(); else -> (first(words.first()) + first(words.last())).uppercase() }
}

@Composable internal fun Faces(names: List<String>, size: Dp = 32.dp) {
    Row(horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
        names.take(4).forEach { Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape).padding(2.dp)) { Avatar(it, size) } }
        if (names.size > 4) Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape).padding(2.dp)) {
            Box(Modifier.size(size).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape), Alignment.Center) { Text("+" + num(names.size - 4), style = MaterialTheme.typography.labelSmall) }
        }
    }
}

// Buttons

@Composable internal fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 54.dp), enabled && !busy, MaterialTheme.shapes.medium) {
        if (busy) { CircularProgressIndicator(Modifier.size(20.dp), LocalContentColor.current, 2.dp); Spacer(Modifier.width(10.dp)) }
        else if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
    }
}

@Composable internal fun SoftButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    FilledTonalButton(onClick, modifier.heightIn(min = 48.dp), enabled && !busy, MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        if (busy) { CircularProgressIndicator(Modifier.size(18.dp), LocalContentColor.current, 2.dp); Spacer(Modifier.width(8.dp)) }
        else if (icon != null) { Icon(icon, null, Modifier.size(19.dp)); Spacer(Modifier.width(7.dp)) }
        Text(text, textAlign = TextAlign.Center)
    }
}

@Composable internal fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, back: Color = MaterialTheme.colorScheme.surfaceContainerLowest, front: Color = MaterialTheme.colorScheme.onSurface, enabled: Boolean = true, onClick: () -> Unit) =
    FilledIconButton(onClick, modifier.size(44.dp), enabled, colors = IconButtonDefaults.filledIconButtonColors(back, front)) { Icon(icon, label, Modifier.size(22.dp)) }

// Choices

@Composable internal fun <T> Chips(options: List<T>, selected: T?, modifier: Modifier = Modifier, icon: (T) -> ImageVector? = { null }, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { Chip(label(it), it == selected, icon(it), single = true) { onPick(it) } }
    }
}

@Composable internal fun <T> WrapChips(options: List<T>, selected: Collection<T>, modifier: Modifier = Modifier, single: Boolean = false, icon: (T) -> ImageVector? = { null }, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { Chip(label(it), it in selected, icon(it), single) { onPick(it) } } }
}

@Composable internal fun Chip(text: String, on: Boolean, icon: ImageVector? = null, single: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    FilterChip(on, onClick, { Text(text, Modifier.padding(vertical = 7.dp)) }, Modifier.then(if (single) Modifier.semantics { role = Role.RadioButton } else Modifier), enabled,
        leadingIcon = if (icon != null) { { Icon(icon, null, Modifier.size(18.dp)) } } else if (on && !single) { { Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) } } else null,
        shape = CircleShape, colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            selectedContainerColor = MaterialTheme.colorScheme.secondary, selectedLabelColor = MaterialTheme.colorScheme.onSecondary, selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondary))
}

@Composable internal fun Switched(title: String, on: Boolean, detail: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).toggleable(on, enabled, Role.Switch, onValueChange = onChange).heightIn(min = 52.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall); if (detail != null) Hint(detail) }
        Switch(on, null, enabled = enabled)
    }
}

@Composable internal fun Ticked(title: String, on: Boolean, detail: String? = null, enabled: Boolean = true, struck: Boolean = false, end: @Composable () -> Unit = {}, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(MaterialTheme.shapes.small).toggleable(on, enabled, Role.Checkbox, onValueChange = onChange).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Checkbox(on, null, Modifier.padding(vertical = 10.dp), enabled)
            Column(Modifier.weight(1f)) {
                Text(title, color = if (on && struck) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current,
                    textDecoration = if (on && struck) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                if (!detail.isNullOrBlank()) Hint(detail)
            }
        }
        end()
    }
}

@Composable internal fun Counter(label: String, value: Int, range: IntRange, detail: String? = null, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.titleSmall); if (detail != null) Hint(detail) }
        FilledTonalIconButton({ onChange(value - 1) }, enabled = value > range.first) { Icon(Icons.Rounded.Remove, t(R.string.fewer, label)) }
        Text(num(value), Modifier.widthIn(min = 40.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        FilledTonalIconButton({ onChange(value + 1) }, enabled = value < range.last) { Icon(Icons.Rounded.Add, t(R.string.more_of, label)) }
    }
}

// Typing

internal enum class Typing { TEXT, NAME, NUMBER, EMAIL, PASSWORD, NEW_PASSWORD, CODE, URL, INVITE }

@Composable internal fun Input(label: String, value: String, modifier: Modifier = Modifier, typing: Typing = Typing.TEXT, lines: Int = 1, help: String? = null, error: String? = null,
                               enabled: Boolean = true, prefix: String? = null, limit: Int = 2000, icon: ImageVector? = null, done: (() -> Unit)? = null, onChange: (String) -> Unit) {
    var hidden by remember { mutableStateOf(true) }
    val secret = typing == Typing.PASSWORD || typing == Typing.NEW_PASSWORD
    OutlinedTextField(value, { onChange(it.take(limit)) }, modifier.fillMaxWidth().then(when (typing) {
        Typing.EMAIL -> Modifier.semantics { contentType = ContentType.EmailAddress + ContentType.Username }
        Typing.PASSWORD -> Modifier.semantics { contentType = ContentType.Password }
        Typing.NEW_PASSWORD -> Modifier.semantics { contentType = ContentType.NewPassword }
        Typing.CODE -> Modifier.semantics { contentType = ContentType.SmsOtpCode }
        else -> Modifier
    }), enabled, label = { Text(label) }, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 10, isError = error != null,
        supportingText = (error ?: help)?.let { { Text(it) } }, prefix = prefix?.let { { Text(it) } }, leadingIcon = icon?.let { { Icon(it, null) } },
        shape = MaterialTheme.shapes.small, textStyle = MaterialTheme.typography.bodyLarge,
        // The brand red would look like an error here.
        colors = MaterialTheme.colorScheme.secondary.let { OutlinedTextFieldDefaults.colors(focusedBorderColor = it, focusedLabelColor = it, cursorColor = it) },
        visualTransformation = if (secret && hidden) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (secret) { { IconButton({ hidden = !hidden }) { Icon(if (hidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, t(if (hidden) R.string.show_password else R.string.hide_password)) } } } else null,
        keyboardOptions = KeyboardOptions(
            capitalization = when (typing) { Typing.TEXT -> KeyboardCapitalization.Sentences; Typing.NAME -> KeyboardCapitalization.Words; Typing.INVITE -> KeyboardCapitalization.Characters; else -> KeyboardCapitalization.None },
            autoCorrectEnabled = typing == Typing.TEXT, keyboardType = when (typing) {
                Typing.NUMBER -> KeyboardType.Decimal; Typing.EMAIL -> KeyboardType.Email; Typing.PASSWORD, Typing.NEW_PASSWORD -> KeyboardType.Password
                Typing.CODE -> KeyboardType.Number; Typing.URL -> KeyboardType.Uri; else -> KeyboardType.Text },
            imeAction = if (done != null) ImeAction.Done else if (lines > 1) ImeAction.Default else ImeAction.Next),
        keyboardActions = KeyboardActions(onDone = { done?.invoke() }))
}

/** Looks like a text field and opens a picker. */
@Composable internal fun PickField(label: String, value: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Rounded.CalendarMonth, onClear: (() -> Unit)? = null, onClick: () -> Unit) {
    Surface(onClick, modifier.fillMaxWidth().heightIn(min = 60.dp), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Row(Modifier.padding(start = 14.dp, end = if (onClear == null) 14.dp else 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f)) { Hint(label); Text(value, style = MaterialTheme.typography.titleSmall) }
            if (onClear != null) IconButton(onClear) { Icon(Icons.Rounded.Close, t(R.string.clear_field, label)) }
        }
    }
}

// On top of the screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun Sheet(title: String, close: () -> Unit, locked: () -> Boolean = { false }, body: @Composable ColumnScope.() -> Unit) {
    // While it is locked the sheet doesn't slide away at all, because by the time [close] is asked it would already be gone.
    val held by rememberUpdatedState(locked)
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = remember { { it != SheetValue.Hidden || !held() } })
    ModalBottomSheet(close, sheetState = state, containerColor = MaterialTheme.colorScheme.run { if (surface == Color.Black) surfaceContainer else surface }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                IconButton(close) { Icon(Icons.Rounded.Close, t(R.string.close)) }
            }
            body()
        }
    }
}

@Composable internal fun Ask(title: String, text: String, yes: String, danger: Boolean = false, no: String = t(R.string.cancel), enabled: Boolean = true, dismiss: () -> Unit, extra: @Composable () -> Unit = {}, confirm: () -> Unit) {
    AlertDialog(dismiss, confirmButton = {
        TextButton(confirm, enabled = enabled, colors = if (danger) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors()) { Text(yes) }
    }, dismissButton = { TextButton(dismiss) { Text(no) } }, title = { Text(title) }, text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text(text); extra() } })
}

private fun LocalDate.millis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.date() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun DayPicker(day: LocalDate?, close: () -> Unit, from: LocalDate? = null, to: LocalDate? = null, pick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(day?.millis(), (day ?: from)?.millis(), selectableDates = object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.date().let { (from == null || it >= from) && (to == null || it <= to) }
    })
    DatePickerDialog(close, confirmButton = { TextButton({ state.selectedDateMillis?.let { pick(it.date()) }; close() }, enabled = state.selectedDateMillis != null) { Text(t(R.string.choose)) } },
        dismissButton = { TextButton(close) { Text(t(R.string.cancel)) } }) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun RangePicker(start: LocalDate, end: LocalDate, close: () -> Unit, from: LocalDate? = null, to: LocalDate? = null, pick: (LocalDate, LocalDate) -> Unit) {
    val state = rememberDateRangePickerState(start.millis(), end.millis(), start.millis(), selectableDates = object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.date().let { (from == null || it >= from) && (to == null || it <= to) }
    })
    DatePickerDialog(close, confirmButton = {
        TextButton({ state.selectedStartDateMillis?.let { first -> pick(first.date(), (state.selectedEndDateMillis ?: first).date()) }; close() }, enabled = state.selectedStartDateMillis != null) { Text(t(R.string.choose)) }
    }, dismissButton = { TextButton(close) { Text(t(R.string.cancel)) } }) {
        DateRangePicker(state, Modifier.weight(1f), title = { Text(t(R.string.when_travel), Modifier.padding(start = 24.dp, top = 20.dp)) }, headline = {
            Text(state.selectedStartDateMillis?.let { first -> dates(Dates.format(first.date()), Dates.format((state.selectedEndDateMillis ?: first).date())) }.orEmpty(), Modifier.padding(start = 24.dp, end = 16.dp, top = 6.dp, bottom = 14.dp), style = MaterialTheme.typography.titleLarge)
        }, showModeToggle = false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ClockPicker(time: String, close: () -> Unit, pick: (String) -> Unit) {
    val start = Dates.minutes(time) ?: 540
    val state = rememberTimePickerState(start / 60, start % 60, is24Hour = android.text.format.DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(close, confirmButton = { TextButton({ pick(LocalTime.of(state.hour, state.minute).toString().take(5)); close() }) { Text(t(R.string.choose)) } },
        dismissButton = { TextButton(close) { Text(t(R.string.cancel)) } }, text = { TimePicker(state) })
}

/** "14:30", or "2:30 pm" when the phone is set to a 12-hour clock. */
@Composable internal fun clock(minutes: Int): String = clockText(minutes, LocalContext.current, locale())
internal fun clockText(minutes: Int, context: Context, locale: Locale): String {
    val time = LocalTime.of(Math.floorMod(minutes, 1440) / 60, Math.floorMod(minutes, 60))
    val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    return time.format(java.time.format.DateTimeFormatter.ofPattern(pattern, locale).withDecimalStyle(java.time.format.DecimalStyle.of(locale)))
}

// Whole screens

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun Page(title: String, back: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}, bottom: (@Composable () -> Unit)? = null,
                              gap: Dp = 14.dp, body: @Composable ColumnScope.() -> Unit) {
    PageFrame(title, back, modifier, actions, bottom) { inside ->
        Column(Modifier.fillMaxSize().padding(inside).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp).widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(gap), content = body)
    }
}

/** The bar on top grows with the text in it. */
@Composable internal fun barHeight(): Dp = 64.dp * LocalConfiguration.current.fontScale.coerceIn(1f, 2f)

/** The same frame for bodies that scroll by themselves. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun PageFrame(title: String, back: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}, bottom: (@Composable () -> Unit)? = null, body: @Composable (PaddingValues) -> Unit) {
    val bar = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(modifier.imePadding(), topBar = {
        TopAppBar({ Text(title, Modifier.semantics { heading() }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) }, expandedHeight = barHeight(),
            navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back)) } }, actions = actions, scrollBehavior = bar,
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface, scrolledContainerColor = MaterialTheme.colorScheme.surface))
    }, bottomBar = {
        if (bottom != null) Surface(color = MaterialTheme.colorScheme.surface) {
            Column { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant); Box(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) { bottom() } }
        }
    }) { inside -> body(inside) }
}
