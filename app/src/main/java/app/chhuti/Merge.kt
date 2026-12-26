package app.chhuti

import kotlinx.serialization.json.*
import java.time.LocalDate

/**
 * Combines two people's edits of one trip. Works on the raw JSON, so fields written by a newer version of the app
 * survive on phones that don't know them yet.
 *
 * - Different things changed by different people are both kept.
 * - The same thing changed by both keeps the shared value and reports the other as a [Clash].
 * - Something deleted by one person and edited by the other is kept.
 */
internal object Merge {
    class Result(val doc: JsonObject, val clashes: List<Clash>)

    /** Lists whose entries have their own identity, with the field that names them. */
    private val keyed = mapOf(
        "travellers" to "id", "days" to "date", "stops" to "id", "costs" to "id", "payments" to "id", "checklist" to "id",
        "bookings" to "id", "polls" to "id", "options" to "id", "comments" to "id",
    )
    /** Lists of plain values where order carries no meaning. */
    private val sets = setOf("ideas")
    /** Objects used as dictionaries: a missing key means it was removed, not that this version doesn't know it. */
    private val maps = setOf("votes", "rates", "shares")
    /** Fields that only make sense together. Mixing one person's amount with another's rate would invent a third bill. */
    private val units = mapOf(
        "" to listOf(setOf("startDate", "endDate"), setOf("countryId", "destination")),
        "costs" to listOf(setOf("amountBdt", "currency", "original", "rate", "split", "shares", "participants")),
        "days" to listOf(setOf("city", "transport")),
    )

    /** [base] and [theirs] must be [canonical]. */
    fun merge(base: JsonObject, mine: JsonObject, theirs: JsonObject, now: Long = 0): Result {
        val clashes = mutableListOf<Clash>()
        val merged = objects("", base, carry(mine, base), theirs, emptyList(), clashes)
        return Result(canonical(keepDates(keepPeople(merged, mine, theirs), clashes)), clashes.map { it.copy(at = now) })
    }

    /** Any shared document as this version would write it, so that only real edits look like edits. */
    fun canonical(doc: JsonObject): JsonObject =
        carry(tripJson.decodeFromJsonElement(Trip.serializer(), doc).repaired().sharedDoc(), doc)

    /** Adds whatever [mine] is missing because this version of the app doesn't know the field. */
    fun carry(mine: JsonObject, base: JsonObject): JsonObject = JsonObject(buildMap {
        putAll(mine)
        for ((key, old) in base) {
            val new = mine[key]
            when {
                new == null -> put(key, old)
                key in maps -> Unit
                new is JsonObject && old is JsonObject -> put(key, carry(new, old))
                key in keyed && new is JsonArray && old is JsonArray -> {
                    val before = old.byKey(keyed.getValue(key))
                    put(key, JsonArray(new.map { item ->
                        before[item.key(keyed.getValue(key))]?.let { carry(item.jsonObject, it) } ?: item
                    }))
                }
            }
        }
    })

    private fun objects(list: String, base: JsonObject, mine: JsonObject, theirs: JsonObject,
                        path: List<String>, clashes: MutableList<Clash>): JsonObject {
        val groups = units[list].orEmpty()
        val grouped = groups.flatten().toSet()
        val names = LinkedHashSet(theirs.keys + mine.keys + base.keys)
        return JsonObject(buildMap {
            for (group in groups + names.filter { it !in grouped }.map { setOf(it) }) {
                val b = base.only(group)
                val m = mine.only(group)
                val t = theirs.only(group)
                val name = group.singleOrNull()
                val both = name != null && m[name] != null && t[name] != null
                when {
                    m.same(b) || m.same(t) -> putAll(t)
                    t.same(b) -> putAll(m)
                    both && name in keyed && m[name] is JsonArray && t[name] is JsonArray ->
                        put(name!!, entries(name, base[name] as? JsonArray ?: JsonArray(emptyList()), m.getValue(name).jsonArray, t.getValue(name).jsonArray, path + name, clashes))
                    both && name in sets && m[name] is JsonArray && t[name] is JsonArray -> {
                        val old = (base[name] as? JsonArray).orEmpty()
                        val removed = old - m.getValue(name).jsonArray.toSet()
                        put(name!!, JsonArray((t.getValue(name).jsonArray - removed.toSet() + (m.getValue(name).jsonArray - old.toSet())).distinct()))
                    }
                    both && name in maps && m[name] is JsonObject && t[name] is JsonObject -> {
                        val old = base[name] as? JsonObject ?: JsonObject(emptyMap())
                        val my = m.getValue(name).jsonObject
                        val their = t.getValue(name).jsonObject
                        put(name!!, JsonObject((their.keys + my.keys).mapNotNull { key ->
                            val value = if (my[key].same(old[key])) their[key] else my[key]
                            value?.let { key to it }
                        }.toMap()))
                    }
                    else -> {
                        putAll(t)
                        val different = (m.keys + t.keys).filter { !m[it].same(t[it]) }.toSet()
                        clashes += Clash(path, m.only(if (name == null) group else different), t.only(if (name == null) group else different))
                    }
                }
            }
        })
    }

    private fun entries(list: String, base: JsonArray, mine: JsonArray, theirs: JsonArray,
                        path: List<String>, clashes: MutableList<Clash>): JsonArray {
        val field = keyed.getValue(list)
        val b = base.byKey(field)
        val m = mine.byKey(field)
        val t = theirs.byKey(field)
        val result = LinkedHashMap<String, JsonObject>()
        for (id in LinkedHashSet(t.keys + m.keys)) {
            val old = b[id]
            val my = m[id]
            val their = t[id]
            val value = when {
                // Without a common ancestor both sides hold my own earlier upload. My copy is the newer one.
                my != null && their != null -> objects(list, old ?: their, my, their, path + id, clashes)
                my != null -> my.takeIf { old == null || !it.same(old) }
                else -> their.takeIf { old == null || !it.same(old) }
            }
            if (value != null) result[id] = value
        }
        // Follow whichever side changed the order. When both did, the shared order stays.
        val common = b.keys.filter { it in m && it in t }.toSet()
        val theyMoved = t.keys.filter { it in common } != b.keys.filter { it in common }
        val lead = (if (theyMoved) t.keys else m.keys).filter { it in result }.toMutableList()
        val other = (if (theyMoved) m.keys else t.keys).toList()
        other.forEachIndexed { i, id ->
            if (id in result && id !in lead) {
                val before = other.take(i).lastOrNull { it in lead }
                lead.add(if (before == null) 0 else lead.indexOf(before) + 1, id)
            }
        }
        return JsonArray(lead.map { result.getValue(it) })
    }

    /** A traveller removed on one phone while another phone gave them a bill has to stay, or the bill loses its owner. */
    private fun keepPeople(doc: JsonObject, mine: JsonObject, theirs: JsonObject): JsonObject {
        val people = (doc["travellers"] as? JsonArray) ?: return doc
        val present = people.byKey("id")
        val named = buildSet {
            for (cost in (doc["costs"] as? JsonArray).orEmpty().objects()) {
                add(cost.text("payerId"))
                (cost["participants"] as? JsonArray)?.forEach { add((it as? JsonPrimitive)?.contentOrNull) }
                (cost["shares"] as? JsonObject)?.keys?.let(::addAll)
            }
            for (payment in (doc["payments"] as? JsonArray).orEmpty().objects()) { add(payment.text("from")); add(payment.text("to")) }
        }
        val known = (theirs["travellers"] as? JsonArray).orEmpty().objects() + (mine["travellers"] as? JsonArray).orEmpty().objects()
        val missing = known.filter { it.text("id") in named && it.text("id") !in present }.distinctBy { it.text("id") }
        return if (missing.isEmpty()) doc else JsonObject(doc + ("travellers" to JsonArray(people + missing)))
    }

    /** The trip's dates decide which days exist. A plan on a day that no longer does is reported, not dropped in silence. */
    private fun keepDates(doc: JsonObject, clashes: MutableList<Clash>): JsonObject {
        val start = doc.text("startDate")?.let(Dates::parseOrNull) ?: return doc
        val end = doc.text("endDate")?.let(Dates::parseOrNull) ?: return doc
        val days = (doc["days"] as? JsonArray) ?: return doc
        val (inside, outside) = days.partition { day ->
            val date = ((day as? JsonObject)?.text("date"))?.let(Dates::parseOrNull)
            date != null && date in start..maxOf(start, end)
        }
        for (day in outside.objects()) {
            val content = day.filter { (key, value) -> key != "date" && value !is JsonNull && (value as? JsonPrimitive)?.contentOrNull != "" }
            if (content.isNotEmpty()) clashes += Clash(listOf("days", day.text("date").orEmpty()), JsonObject(content), JsonObject(emptyMap()))
        }
        return JsonObject(doc + ("days" to JsonArray(inside.sortedBy { (it as JsonObject).text("date") })))
    }

    private fun JsonObject.only(names: Set<String>) = JsonObject(filterKeys { it in names })
}

internal fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
internal fun Collection<JsonElement>.objects() = filterIsInstance<JsonObject>()
private fun JsonElement.key(field: String) = (this as? JsonObject)?.text(field).orEmpty()
private fun JsonArray.byKey(field: String): Map<String, JsonObject> = objects().associateBy { it.key(field) }

/** Equal in meaning. PostgreSQL rewrites 1.0E-5 as 0.000010, and an empty default says the same as a missing field. */
internal fun JsonElement?.same(other: JsonElement?): Boolean = when {
    this === other -> true
    blank() && other.blank() -> true
    this is JsonObject && other is JsonObject -> (keys + other.keys).all { this[it].same(other[it]) }
    this is JsonArray && other is JsonArray -> size == other.size && indices.all { this[it].same(other[it]) }
    this is JsonPrimitive && other is JsonPrimitive -> when {
        isString || other.isString -> isString == other.isString && content == other.content
        content == other.content -> true
        else -> content.toBigDecimalOrNull()?.let { mine -> other.content.toBigDecimalOrNull()?.compareTo(mine) == 0 } == true
    }
    else -> false
}

private fun JsonElement?.blank(): Boolean = when (this) {
    null, JsonNull -> true
    is JsonObject -> isEmpty()
    is JsonArray -> isEmpty()
    is JsonPrimitive -> isString && content.isEmpty()
}

/** Fields that stay on the phone: the private journal, pictures and each person's own document checklist. */
internal fun Trip.sharedDoc(): JsonObject {
    val all = tripJson.encodeToJsonElement(Trip.serializer(), this).jsonObject
    return JsonObject(all.filterKeys { it !in setOf("checkedDocuments", "updatedAt", "sgdToBdt", "kept", "photos") } +
        ("stops" to JsonArray(all.getValue("stops").jsonArray.map { JsonObject(it.jsonObject.filterKeys { key -> key != "stars" && key != "reflection" }) })))
}

/** This phone's copy after a sync: the shared document plus what only this phone knows. */
internal fun Trip.withShared(doc: JsonObject): Trip {
    // Somebody else may take a place out of the plan, but not what this person wrote about it. It waits until the place returns.
    val written = kept + stops.filter { it.stars > 0 || it.reflection.isNotBlank() }.associate { it.id to KeptNote(it.place.name, it.stars, it.reflection, it.date) }
    val shared = tripJson.decodeFromJsonElement(Trip.serializer(), doc).repaired()
    return shared.copy(
        id = id,
        checkedDocuments = checkedDocuments,
        updatedAt = updatedAt,
        stops = shared.stops.map { it.copy(stars = written[it.id]?.stars ?: 0, reflection = written[it.id]?.reflection.orEmpty()) },
        kept = written - shared.stops.map { it.id }.toSet(),
        photos = photos,
    )
}

/** A trip that arrives from the server for the first time. Nothing in it can claim to be private to this phone. */
internal fun arrived(id: String, doc: JsonObject, now: Long): Trip =
    Trip(id, "", "", "", 0, emptyList()).withShared(doc).copy(updatedAt = now)

/** A short list of what an upload changed, for the trip's history. The app turns it into words in the reader's language. */
internal fun describe(before: JsonObject, after: JsonObject): JsonArray = buildJsonArray {
    val quiet = setOf("id", "days", "comments")
    fun entry(kind: String, action: String, name: String?, date: String? = null) = addJsonObject {
        put("kind", kind); put("do", action)
        if (!name.isNullOrBlank()) put("name", name.take(60))
        if (!date.isNullOrBlank()) put("date", date)
    }
    fun JsonObject.title() = text("name") ?: text("label") ?: text("question") ?: (this["place"] as? JsonObject)?.text("name") ?: text("title")
    for (list in listOf("stops", "days", "costs", "payments", "bookings", "checklist", "travellers", "polls", "comments")) {
        val field = if (list == "days") "date" else "id"
        val old = (before[list] as? JsonArray ?: JsonArray(emptyList())).byKey(field)
        val new = (after[list] as? JsonArray ?: JsonArray(emptyList())).byKey(field)
        for ((id, item) in new) when {
            id !in old -> if (list != "days") entry(list, "add", item.title(), item.text("date"))
            !item.same(old[id]) -> entry(list, "edit", item.title(), item.text("date"))
        }
        if (list != "days") for ((id, item) in old) if (id !in new) entry(list, "remove", item.title(), item.text("date"))
    }
    val edited = (before.keys + after.keys).filter { key -> before[key] !is JsonArray && after[key] !is JsonArray && key !in quiet && !before[key].same(after[key]) }
    if (edited.isNotEmpty()) addJsonObject { put("kind", "trip"); put("do", "edit"); putJsonArray("fields") { edited.sorted().take(8).forEach { add(it) } } }
    if (!before["ideas"].same(after["ideas"])) entry("ideas", "edit", null)
}.let { JsonArray(it.take(40)) }
