package app.chhuti

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.util.UUID

// Everything here is written to phones, backups and shared trips. New fields need a default, and released names never change.

@Serializable
data class CountryFile(
    val id: String,
    val name: String,
    val nameBn: String,
    val hub: String,
    val tripIdea: String,
    val passport: String,
    val checkedOn: String,
    val visa: VisaInfo,
    val documents: List<DocumentItem>,
    val unconfirmed: List<String>,
    val sources: List<SourceItem>,
    val iso: String = "",
    val arrival: List<ArrivalForm> = emptyList(),
)

@Serializable
data class VisaInfo(
    val kind: String,
    val headline: String,
    val summary: String,
    val stayDays: Int? = null,
    val stayNote: String,
    val stayConfirmed: Boolean,
    val fee: FeeInfo,
    val processing: ProcessingInfo,
    val applyLeadCalendarDays: Int? = null,
    val applyLeadNote: String,
    val applyEarliestCalendarDays: Int? = null,
    val applyUrl: String,
    val applyHow: String,
    val status: String = "open",
    val statusNote: String = "",
    val extraFees: List<ExtraFee> = emptyList(),
    val passportMonths: Int? = null,
    /** Set when those months count from leaving the country instead of arriving. */
    val passportFromDeparture: Boolean = false,
    /** How many separate visits one visa covers. */
    val entries: Int = 1,
)

@Serializable
data class FeeInfo(
    val label: String,
    /** Null when there is a fee that nobody has published. A fee of 0 means free. */
    val amount: Double?,
    val currency: String,
    val perPerson: Boolean,
    val confirmed: Boolean,
    val note: String,
    val approxBdtPerPerson: Int? = null,
    val laterFeeBdt: Int? = null,
    /** What a child under 12 pays, when that differs. */
    val childAmount: Double? = null,
)

@Serializable
data class ExtraFee(
    val label: String,
    val amount: Double,
    val currency: String,
    val confirmed: Boolean,
    val note: String = "",
    /** Charged again for every night in the country. */
    val perNight: Boolean = false,
)

@Serializable
data class ArrivalForm(
    val name: String,
    val url: String,
    val openDays: Int? = null,
    val confirmed: Boolean,
    val note: String = "",
)

@Serializable
data class ProcessingInfo(
    val workingDaysMin: Int,
    val workingDaysMax: Int,
    val weekend: String,
    val confirmed: Boolean,
    val note: String,
)

@Serializable
data class DocumentItem(
    val id: String,
    val text: String,
    val confirmed: Boolean,
)

@Serializable
data class SourceItem(
    val title: String,
    val url: String,
    val checkedOn: String,
)

/** [guide] is "krabi" for a guide's city and "krabi/railay-west" for a place inside it. Searched places have none. */
@Serializable
data class Place(
    val name: String,
    val area: String,
    val lat: Double,
    val lon: Double,
    val country: String? = null,
    val guide: String? = null,
) : java.io.Serializable

/** [member] is the account of the person this traveller is, once someone in a shared trip has said "that's me". */
@Serializable
data class Traveller(
    val id: String,
    val name: String,
    val kind: String,
    val passport: String = "BD",
    val member: String? = null,
) : java.io.Serializable

@Serializable
data class DayPlan(
    val date: String,
    val title: String = "",
    val notes: String = "",
    val city: Place? = null,
    val transport: String = "",
)

/** [by] is how to get here from the previous stop: "walk", "car", or empty to let the app choose by distance. */
@Serializable
data class Stop(
    val place: Place,
    val date: String = "",
    val time: String = "",
    val minutes: Int = 60,
    val notes: String = "",
    val id: String = UUID.randomUUID().toString(),
    val stars: Int = 0,
    val reflection: String = "",
    val by: String = "",
    val votes: Map<String, Int> = emptyMap(),
    /** Why Astra suggested it. Kept apart from [notes], which people write themselves. */
    val why: String = "",
) : java.io.Serializable

/** The private rating and words of a place that is no longer in the plan. */
@Serializable
data class KeptNote(val name: String, val stars: Int = 0, val reflection: String = "", val date: String = "")

/** A picture on this phone, kept as [id].jpg in the account's own folder. */
@Serializable
data class DayPhoto(val id: String = "", val date: String = "", val at: Long = 0)

@Serializable
data class PackingItem(
    val name: String,
    val done: Boolean = false,
    val id: String = "",
    val who: String? = null,
)

@Serializable
data class Booking(
    val kind: String,
    val name: String,
    val date: String,
    val details: String,
    val id: String = "",
    val time: String = "",
    val address: String = "",
)

/**
 * A bill. [participants] empty means everyone. [split] is "equal", "shares" or "exact", and [shares] then holds each
 * person's weight, or their exact part in the bill's own currency.
 */
@Serializable
data class CostItem(
    val id: String,
    val label: String,
    val amountBdt: Long,
    val category: String,
    val payerId: String? = null,
    val currency: String = "BDT",
    val original: String = "",
    val rate: String = "",
    val participants: List<String> = emptyList(),
    val split: String = "equal",
    val shares: Map<String, String> = emptyMap(),
    val date: String = "",
)

/** Money one traveller has already handed to another outside the app. */
@Serializable
data class Payment(
    val id: String,
    val from: String,
    val to: String,
    val amountBdt: Long,
    val date: String = "",
)

@Serializable
data class PollOption(val id: String, val text: String)

/** [votes] maps an account to the option it chose. */
@Serializable
data class Poll(
    val id: String,
    val question: String,
    val options: List<PollOption>,
    val votes: Map<String, String> = emptyMap(),
    val closed: Boolean = false,
)

/** [about] is the id of a stop, poll or cost, or empty for the whole trip. */
@Serializable
data class Comment(
    val id: String,
    val by: String,
    val name: String,
    val text: String,
    val at: Long,
    val about: String = "",
)

@Serializable
data class Trip(
    val id: String,
    val name: String,
    val startDate: String,
    val endDate: String,
    val budgetBdt: Long,
    val travellers: List<Traveller>,
    val countryId: String? = null,
    val nepalFirstVisitThisYear: Boolean = false,
    val sgdToBdt: Double? = null,
    val days: List<DayPlan> = emptyList(),
    val costs: List<CostItem> = emptyList(),
    val checkedDocuments: List<String> = emptyList(),
    val updatedAt: Long = 0L,
    val destination: Place? = null,
    val stops: List<Stop> = emptyList(),
    val checklist: List<PackingItem> = emptyList(),
    val bookings: List<Booking> = emptyList(),
    val memo: String = "",
    val ideas: List<String> = emptyList(),
    /** Taka for one unit of a currency, as the travellers entered or loaded it. */
    val rates: Map<String, String> = emptyMap(),
    val payments: List<Payment> = emptyList(),
    val polls: List<Poll> = emptyList(),
    val comments: List<Comment> = emptyList(),
    /** Stays on this phone: journal entries by stop id, for places somebody else took out of the plan. */
    val kept: Map<String, KeptNote> = emptyMap(),
    /** Stays on this phone: pictures picked for a day. The files can't follow a shared trip or a backup, so neither do these. */
    val photos: List<DayPhoto> = emptyList(),
)

@Serializable
data class DeletedTrip(val trip: Trip, val at: Long)

@Serializable
data class Member(val id: String, val role: String, val name: String)

/** Two people changed the same thing. The shared value stays in the trip and [mine] is offered back. */
@Serializable
data class Clash(val path: List<String>, val mine: JsonObject, val theirs: JsonObject, val at: Long = 0)

/**
 * What this phone knows about the shared copy of a trip. [base] is the shared document at [revision], and [sent] is
 * the last document this phone tried to upload. Revision 0 means no upload has been confirmed yet.
 */
@Serializable
data class ShareLink(
    val revision: Int = 0,
    val base: JsonObject? = null,
    val sent: JsonObject? = null,
    val role: String = "owner",
    val members: List<Member> = emptyList(),
    val syncedAt: Long = 0,
    val clashes: List<Clash> = emptyList(),
    val seenAt: Long = 0,
    /** What this account calls itself in this trip. */
    val name: String = "",
    /** Empty while shared. "removed" or "stopped" once this account can no longer reach it. */
    val ended: String = "",
)

@Serializable
data class AppState(
    val trips: List<Trip> = emptyList(),
    val deleted: List<DeletedTrip> = emptyList(),
    val links: Map<String, ShareLink> = emptyMap(),
    val saved: List<Place> = emptyList(),
    /** Shared trips this phone was told to forget, so that a sync doesn't bring them back. */
    val hidden: List<String> = emptyList(),
    /** 0 in files written before 4.0. */
    val format: Int = 0,
)

enum class Fit {
    CAN_GO,
    TIGHT,
    TOO_LATE,
    STAY_TOO_LONG,
    OVER_BUDGET,
    NEEDS_RATE,
    NOT_OPEN,
    LIMITED,
    /** Nobody in the group travels on a passport these rules were reviewed for. */
    NOT_CHECKED,
}
