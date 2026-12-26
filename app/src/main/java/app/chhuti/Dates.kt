package app.chhuti

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Bengali keyboards type ০-৯. Everything that gets calculated or sent uses 0-9. */
internal fun String.asciiDigits(): String = map { c -> if (c in '০'..'৯') '0' + (c - '০') else c }.joinToString("")

object Dates {
    val iso: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val clock = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")

    fun parse(value: String): LocalDate = LocalDate.parse(value, iso)

    fun parseOrNull(value: String): LocalDate? = runCatching { parse(value) }.getOrNull()?.takeIf { it.year in 1900..2200 }

    fun format(date: LocalDate): String = date.format(iso)

    fun show(date: LocalDate, pattern: String, locale: Locale = Locale.getDefault()): String =
        date.format(DateTimeFormatter.ofPattern(pattern, locale).withDecimalStyle(DecimalStyle.of(locale)))

    /** 8 Feb 2027 */
    fun pretty(value: String, locale: Locale = Locale.getDefault()): String = show(parse(value), "d MMM yyyy", locale)

    /** Mon 8 Feb */
    fun short(value: String, locale: Locale = Locale.getDefault()): String = show(parse(value), "EEE d MMM", locale)

    fun tripDays(start: String, end: String): Int {
        val days = ChronoUnit.DAYS.between(parse(start), parse(end)).toInt() + 1
        return days.coerceAtLeast(1)
    }

    fun eachDate(start: String, end: String): List<String> = eachDate(parse(start), parse(end)).map(::format)

    fun eachDate(from: LocalDate, to: LocalDate): List<LocalDate> =
        (0..ChronoUnit.DAYS.between(from, to).coerceAtLeast(0)).map { from.plusDays(it) }

    fun isTime(value: String) = clock.matches(value)

    /** Minutes since midnight, or null when the traveller left the time open. */
    fun minutes(time: String): Int? = if (isTime(time)) LocalTime.parse(time).toSecondOfDay() / 60 else null

    fun clock(minutes: Int): String = "%02d:%02d".format(Locale.ROOT, Math.floorMod(minutes, 1440) / 60, Math.floorMod(minutes, 60))
}
