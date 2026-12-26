package app.chhuti

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.min

object Money {
    /** Groups digits the Bangladeshi way: ৳12,34,567. */
    fun taka(amount: Long): String {
        val digits = abs(amount).toString()
        val head = digits.dropLast(3)
        val grouped = if (head.isEmpty()) digits
            else head.reversed().chunked(2).joinToString(",").reversed() + "," + digits.takeLast(3)
        return (if (amount < 0) "-৳" else "৳") + grouped
    }

    private val decimal = Regex("[0-9]{1,12}([.][0-9]{1,12})?")

    fun parse(value: String): BigDecimal? = value.trim().asciiDigits().takeIf(decimal::matches)?.toBigDecimal()

    /** Whole taka for an amount at a rate, or null when either is unusable or the result is out of range. */
    fun convert(amount: String, rate: String): Long? {
        val taka = (parse(amount) ?: return null).multiply(parse(rate) ?: return null).setScale(0, RoundingMode.HALF_UP)
        return if (taka.signum() > 0 && taka.precision() <= 12) taka.longValueExact() else null
    }

    /**
     * Splits [total] whole taka by weight. Everyone first gets their part rounded down. The taka left over go one each
     * to the largest remainders, earlier people first, so the parts always add up to the total.
     */
    fun allocate(total: Long, weights: List<BigDecimal>): List<Long> {
        val sum = weights.fold(BigDecimal.ZERO, BigDecimal::add)
        if (sum.signum() <= 0) return weights.map { 0L }
        val parts = weights.map { (total.toBigDecimal() * it).divideAndRemainder(sum) }
        val result = parts.map { it[0].toLong() }.toMutableList()
        val left = (total - result.sum()).toInt()
        parts.indices.sortedByDescending { parts[it][1] }.take(left).forEach { result[it] += 1 }
        return result
    }
}

fun convertTaka(amount: String, rate: String): Long? = Money.convert(amount, rate)

/** What each traveller owes for this bill, in whole taka. People outside the split are absent. */
fun CostItem.parts(travellers: List<Traveller>): Map<String, Long> {
    val group = travellers.map { it.id }.filter { participants.isEmpty() || it in participants }
    if (split == "equal") return group.zip(Money.allocate(amountBdt, group.map { BigDecimal.ONE })).toMap()
    val weighted = group.map { it to (shares[it]?.let(Money::parse) ?: BigDecimal.ZERO) }.filter { it.second.signum() > 0 }
    return weighted.map { it.first }.zip(Money.allocate(amountBdt, weighted.map { it.second })).toMap()
}

/** For an exact split: how much of the bill is still unassigned, in the bill's own currency. Negative when over. */
fun exactRemainder(original: String, shares: Collection<String>): BigDecimal? =
    Money.parse(original)?.subtract(shares.mapNotNull(Money::parse).fold(BigDecimal.ZERO, BigDecimal::add))?.stripTrailingZeros()

data class Transfer(val from: Traveller, val to: Traveller, val amount: Long)

/** [net] is positive when the group owes this person. */
data class Balance(val traveller: Traveller, val paid: Long, val share: Long, val sent: Long, val received: Long) {
    val net get() = paid - share + sent - received
}

/** Bills without a payer belong to the budget only, so they never create a debt. */
fun Trip.balances(): List<Balance> {
    val ids = travellers.map { it.id }.toSet()
    val settled = costs.filter { it.payerId in ids }.map { it to it.parts(travellers) }.filter { it.second.isNotEmpty() }
    val moves = payments.filter { it.from in ids && it.to in ids && it.from != it.to }
    return travellers.map { person ->
        Balance(
            person,
            paid = settled.filter { it.first.payerId == person.id }.sumOf { it.first.amountBdt },
            share = settled.sumOf { it.second[person.id] ?: 0 },
            sent = moves.filter { it.from == person.id }.sumOf { it.amountBdt },
            received = moves.filter { it.to == person.id }.sumOf { it.amountBdt },
        )
    }
}

/** The payments that would clear every balance, at most one fewer than there are travellers. */
fun Trip.settlements(): List<Transfer> {
    val people = balances()
    val balance = people.map { it.net }.toMutableList()
    return buildList {
        for (i in balance.indices) for (j in balance.indices) {
            val amount = min(-balance[i], balance[j])
            if (amount > 0) {
                add(Transfer(people[i].traveller, people[j].traveller, amount))
                balance[i] += amount
                balance[j] -= amount
            }
        }
    }
}
