package app.chhuti

import kotlinx.serialization.Serializable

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
)

@Serializable
data class FeeInfo(
    val label: String,
    val amount: Double,
    val currency: String,
    val perPerson: Boolean,
    val confirmed: Boolean,
    val note: String,
    val approxBdtPerPerson: Int? = null,
    val laterFeeBdt: Int? = null,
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

@Serializable
data class Traveller(
    val id: String,
    val name: String,
    val kind: String,
) : java.io.Serializable

@Serializable
data class DayPlan(
    val date: String,
    val title: String = "",
    val notes: String = "",
    val city: Place? = null,
    val transport: String = "",
)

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
)

@Serializable
data class AppState(
    val trips: List<Trip> = emptyList(),
)

enum class Fit {
    CAN_GO,
    TIGHT,
    TOO_LATE,
    STAY_TOO_LONG,
    OVER_BUDGET,
    NEEDS_RATE,
}

data class Assessment(
    val country: CountryFile,
    val fit: Fit,
    val fitLabel: String,
    val latestApplyDate: String?,
    val latestApplyNote: String,
    val latestApplyShort: String,
    val visaCostBdt: Long?,
    val visaCostLabel: String,
    val tripDays: Int,
    val reasons: List<String>,
)
