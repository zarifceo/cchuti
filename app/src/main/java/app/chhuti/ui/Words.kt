package app.chhuti.ui

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import app.chhuti.*
import app.chhuti.R
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

// Stored values and the words and icons that stand for them on screen.

@Composable internal fun Guide.label() = if (bengali()) nameBn else name
@Composable internal fun GuidePlace.label() = if (bengali()) nameBn else name
@Composable internal fun DestinationFile.label() = if (bengali()) nameBn else name
@Composable internal fun CountryFile.label() = if (bengali()) nameBn else name
@Composable internal fun GuideRoute.label() = if (bengali()) nameBn else name
@Composable internal fun GuideRoute.line() = if (bengali()) taglineBn else tagline
@Composable internal fun Guide.line() = if (bengali()) taglineBn else tagline

/** A saved place keeps the name it was added with. In Bengali the guide's own name is used when there is one. */
internal fun Atlas.nameOf(place: Place, bengali: Boolean): String = if (!bengali) place.name else
    point(place)?.nameBn ?: place.guide?.takeIf { '/' !in it }?.let { guide(it)?.nameBn } ?: pointFor(place)?.nameBn
        ?: guideFor(place)?.takeIf { plain(it.name) == plain(place.name) }?.nameBn ?: place.name

@Composable internal fun Place.label(): String {
    val bengali = bengali()
    if (!bengali) return name
    val atlas = stage().atlas
    return remember(this, atlas) { atlas.nameOf(this, true) }
}

/** Where a place is. In Bengali the city or country is named as in our guides when it is one of them. */
@Composable internal fun Place.areaLabel(): String {
    if (!bengali()) return area
    val atlas = stage().atlas
    return remember(this, atlas) {
        val city = atlas.pointFor(this)?.let { point -> atlas.guides.find { guide -> guide.places.any { it === point } } }
        if (city != null) city.nameBn else if (atlas.guideFor(this)?.place?.sameAs(this) == true) atlas.countryOf(this)?.nameBn ?: area else area
    }
}

/** The same wording outside of screens: in exports and notifications. */
internal class Words(val context: Context) {
    val locale: Locale = context.resources.configuration.locales[0]
    val bengali = locale.language == "bn"
    operator fun invoke(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)
    fun many(@PluralsRes id: Int, count: Int): String = context.resources.getQuantityString(id, count, count)
    fun taka(amount: Long) = Money.taka(amount).digits(locale)
    fun num(value: Any) = value.toString().digits(locale)
    fun date(day: String) = Dates.pretty(day, locale)
    fun day(day: String) = Dates.short(day, locale)
    fun clock(time: String): String? = Dates.minutes(time)?.let { clockText(it, context, locale) }
    fun step(step: EntryStep): String = Dates.format(step.date).let { day ->
        when (step.kind) {
            StepKind.PASSPORT -> this(R.string.passport_until, date(day)); StepKind.WINDOW_OPENS -> this(R.string.apply_from, date(day))
            StepKind.APPLY -> this(R.string.apply_visa_by, date(day)); StepKind.ARRIVAL_FORM -> if (step.opens) this(R.string.fill_form, step.name, date(day)) else this(R.string.step_form_before, step.name)
        }
    }
}

/** 🇹🇭 for "TH". */
internal fun flag(iso: String) = iso.uppercase().filter { it in 'A'..'Z' }.takeIf { it.length == 2 }?.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }?.joinToString("").orEmpty()

@Composable internal fun monthName(month: Int, short: Boolean = false): String = Month.of(month).getDisplayName(if (short) TextStyle.SHORT_STANDALONE else TextStyle.FULL_STANDALONE, locale())

@StringRes internal fun themeName(theme: String) = when (theme) {
    "beach" -> R.string.theme_beach; "nature" -> R.string.theme_nature; "mountains" -> R.string.theme_mountains; "culture" -> R.string.theme_culture
    "city" -> R.string.theme_city; "food" -> R.string.theme_food; "shopping" -> R.string.theme_shopping; "family" -> R.string.theme_family
    "faith" -> R.string.theme_faith; "wildlife" -> R.string.theme_wildlife; "adventure" -> R.string.theme_adventure; else -> R.string.theme_romance
}
internal fun themeIcon(theme: String): ImageVector = when (theme) {
    "beach" -> Icons.Rounded.BeachAccess; "nature" -> Icons.Rounded.Forest; "mountains" -> Icons.Rounded.Landscape; "culture" -> Icons.Rounded.AccountBalance
    "city" -> Icons.Rounded.LocationCity; "food" -> Icons.Rounded.RamenDining; "shopping" -> Icons.Rounded.ShoppingBag; "family" -> Icons.Rounded.FamilyRestroom
    "faith" -> Icons.Rounded.Mosque; "wildlife" -> Icons.Rounded.Pets; "adventure" -> Icons.Rounded.Hiking; else -> Icons.Rounded.Favorite
}
internal val themes = listOf("beach", "mountains", "nature", "city", "culture", "food", "faith", "family", "shopping", "adventure", "wildlife", "romance")

internal fun kindIcon(kind: String): ImageVector = when (kind) {
    "beach", "island" -> Icons.Rounded.BeachAccess; "viewpoint" -> Icons.Rounded.Landscape; "park", "nature" -> Icons.Rounded.Forest
    "mosque" -> Icons.Rounded.Mosque; "temple" -> Icons.Rounded.TempleBuddhist; "church" -> Icons.Rounded.Church; "museum" -> Icons.Rounded.Museum
    "palace", "fort" -> Icons.Rounded.Fort; "ruins" -> Icons.Rounded.AccountBalance; "market", "mall" -> Icons.Rounded.ShoppingBag
    "street", "square" -> Icons.Rounded.LocationCity; "themepark" -> Icons.Rounded.Attractions; "zoo" -> Icons.Rounded.Pets
    "lake", "waterfall" -> Icons.Rounded.Water; "cafe" -> Icons.Rounded.LocalCafe; "activity" -> Icons.Rounded.Hiking; else -> Icons.Rounded.Place
}

@StringRes internal fun visaName(kind: String) = when (kind) {
    "visa_free" -> R.string.visa_free; "on_arrival" -> R.string.visa_on_arrival; "eta" -> R.string.visa_eta; "evisa" -> R.string.visa_evisa; else -> R.string.visa_before
}
@StringRes internal fun fitName(fit: Fit) = when (fit) {
    Fit.CAN_GO -> R.string.fit_can_go; Fit.TIGHT -> R.string.fit_tight; Fit.TOO_LATE -> R.string.fit_too_late; Fit.STAY_TOO_LONG -> R.string.fit_stay
    Fit.OVER_BUDGET -> R.string.fit_over; Fit.NEEDS_RATE -> R.string.fit_rate; Fit.NOT_OPEN -> R.string.fit_not_open; Fit.LIMITED -> R.string.fit_limited
    Fit.NOT_CHECKED -> R.string.fit_not_checked
}
internal fun fitTone(fit: Fit) = when (fit) {
    Fit.CAN_GO -> Tone.GOOD
    Fit.TIGHT, Fit.NEEDS_RATE, Fit.LIMITED, Fit.NOT_CHECKED -> Tone.WARN
    else -> Tone.ERROR
}

/** How to travel between cities. The stored values are the ones version 3 wrote. */
internal val transports = listOf("Flight", "Train", "Bus", "Car", "Ferry", "Walk")
@StringRes internal fun transportName(mode: String) = when (mode) {
    "Flight" -> R.string.by_flight; "Train" -> R.string.by_train; "Bus" -> R.string.by_bus; "Car" -> R.string.by_car; "Ferry" -> R.string.by_ferry; "Walk" -> R.string.by_walk; else -> R.string.by_none
}
internal fun transportIcon(mode: String): ImageVector = when (mode) {
    "Flight" -> Icons.Rounded.Flight; "Train" -> Icons.Rounded.Train; "Bus" -> Icons.Rounded.DirectionsBus; "Car" -> Icons.Rounded.DirectionsCar; "Ferry" -> Icons.Rounded.DirectionsBoat
    "Walk" -> Icons.AutoMirrored.Rounded.DirectionsWalk; else -> Icons.Rounded.MoreHoriz
}

internal val bookingKinds = listOf("Flight", "Stay", "Train", "Bus", "Activity", "Other")
@StringRes internal fun bookingName(kind: String) = when (kind) {
    "Flight" -> R.string.booking_flight; "Stay" -> R.string.booking_stay; "Train" -> R.string.booking_train; "Bus" -> R.string.booking_bus; "Activity" -> R.string.booking_activity; else -> R.string.booking_other
}
internal fun bookingIcon(kind: String): ImageVector = when (kind) {
    "Flight" -> Icons.Rounded.Flight; "Stay" -> Icons.Rounded.Hotel; "Train" -> Icons.Rounded.Train; "Bus" -> Icons.Rounded.DirectionsBus; "Activity" -> Icons.Rounded.ConfirmationNumber; else -> Icons.AutoMirrored.Rounded.EventNote
}

internal val costKinds = listOf("Transport", "Stay", "Food", "Tickets", "Shopping", "Other")
@StringRes internal fun costName(kind: String) = when (kind) {
    "Transport" -> R.string.cost_transport; "Stay" -> R.string.cost_stay; "Food" -> R.string.cost_food; "Tickets" -> R.string.cost_tickets; "Shopping" -> R.string.theme_shopping; "Visa" -> R.string.cost_visa; else -> R.string.cost_other
}
internal fun costIcon(kind: String): ImageVector = when (kind) {
    "Transport" -> Icons.Rounded.DirectionsBus; "Stay" -> Icons.Rounded.Hotel; "Food" -> Icons.Rounded.Restaurant; "Tickets" -> Icons.Rounded.ConfirmationNumber
    "Shopping" -> Icons.Rounded.ShoppingBag; "Visa" -> Icons.Rounded.Badge; else -> Icons.AutoMirrored.Rounded.ReceiptLong
}

@StringRes internal fun roleName(role: String) = when (role) { "owner" -> R.string.role_owner; "editor" -> R.string.role_editor; else -> R.string.role_viewer }

@StringRes internal fun categoryName(category: Category) = when (category) {
    Category.Sights -> R.string.near_sights; Category.Restaurants -> R.string.near_restaurants; Category.Halal -> R.string.near_halal; Category.Cafes -> R.string.near_cafes
    Category.Prayer -> R.string.near_prayer; Category.Activities -> R.string.near_activities; Category.Outdoors -> R.string.near_outdoors; Category.Shopping -> R.string.theme_shopping
    Category.Stays -> R.string.near_stays; Category.Essentials -> R.string.near_essentials
}
internal fun categoryIcon(category: Category): ImageVector = when (category) {
    Category.Sights -> Icons.Rounded.Attractions; Category.Restaurants -> Icons.Rounded.Restaurant; Category.Halal -> Icons.Rounded.RamenDining; Category.Cafes -> Icons.Rounded.LocalCafe
    Category.Prayer -> Icons.Rounded.Mosque; Category.Activities -> Icons.Rounded.Hiking; Category.Outdoors -> Icons.Rounded.Forest; Category.Shopping -> Icons.Rounded.ShoppingBag
    Category.Stays -> Icons.Rounded.Hotel; Category.Essentials -> Icons.Rounded.LocalPharmacy
}

/** WMO weather codes, in the few words a traveller needs. */
@StringRes internal fun skyName(code: Int?) = when (code) {
    null -> R.string.sky_unknown; 0, 1 -> R.string.sky_clear; 2 -> R.string.sky_partly; 3 -> R.string.sky_cloudy; 45, 48 -> R.string.sky_fog
    in 51..57 -> R.string.sky_drizzle; in 61..67, in 80..82 -> R.string.sky_rain; in 71..77, 85, 86 -> R.string.sky_snow; in 95..99 -> R.string.sky_storm; else -> R.string.sky_cloudy
}
internal fun skyIcon(code: Int?): ImageVector = when (code) {
    0, 1 -> Icons.Rounded.WbSunny; 2 -> Icons.Rounded.WbCloudy; 45, 48 -> Icons.Rounded.Dehaze; in 51..67, in 80..82 -> Icons.Rounded.WaterDrop
    in 71..77, 85, 86 -> Icons.Rounded.AcUnit; in 95..99 -> Icons.Rounded.Thunderstorm; else -> Icons.Rounded.Cloud
}
