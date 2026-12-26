package app.chhuti.logic

import app.chhuti.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import kotlin.random.Random

class MoneyTest {
    private val party = List(4) { Traveller("$it", "Person $it", "Adult") }
    private val trip = Trip("a", "Trip", "2027-04-01", "2027-04-03", 250_000, party).repaired()

    @Test fun groupsTakaTheBangladeshiWay() {
        val shown = mapOf(0L to "৳0", 999L to "৳999", 1000L to "৳1,000", 24_200L to "৳24,200", 250_000L to "৳2,50,000",
            12_345_678L to "৳1,23,45,678", -50_000L to "-৳50,000")
        for ((amount, text) in shown) assertEquals(text, Money.taka(amount))
    }

    @Test fun everySplitAddsUpToTheBill() {
        val random = Random(7)
        repeat(3000) {
            val total = random.nextLong(1, 5_000_000)
            val weights = List(random.nextInt(1, 9)) { random.nextInt(1, 500).toBigDecimal().movePointLeft(random.nextInt(0, 3)) }
            val parts = Money.allocate(total, weights)
            assertEquals(total, parts.sum())
            val sum = weights.fold(BigDecimal.ZERO, BigDecimal::add).toDouble()
            parts.forEachIndexed { i, part -> assertEquals(total * weights[i].toDouble() / sum, part.toDouble(), 1.0) }
        }
        assertEquals(listOf(34L, 34L, 33L), Money.allocate(101, List(3) { BigDecimal.ONE }))
        assertEquals(listOf(0L, 0L), Money.allocate(101, List(2) { BigDecimal.ZERO }))
    }

    @Test fun mixedCurrencyBillWithUnevenSharesAndOnePersonLeftOut() {
        // JPY 15,000 at 0.82 is ৳12,300. Person 3 did not eat. Person 1 had twice as much as persons 0 and 2.
        val dinner = CostItem("1", "Dinner", convertTaka("15000", "0.82")!!, "Food", "0", "JPY", "15000", "0.82",
            listOf("0", "1", "2"), "shares", mapOf("0" to "1", "1" to "2", "2" to "1"))
        assertEquals(mapOf("0" to 3075L, "1" to 6150L, "2" to 3075L), dinner.parts(party))
        val exact = dinner.copy(split = "exact", shares = mapOf("0" to "4000", "1" to "7000", "2" to "4000"))
        assertEquals(mapOf("0" to 3280L, "1" to 5740L, "2" to 3280L), exact.parts(party))
        assertEquals(BigDecimal.ZERO, exactRemainder("15000", exact.shares.values)?.stripTrailingZeros())
        assertEquals("1000", exactRemainder("16000", exact.shares.values)?.toPlainString())
        val group = trip.copy(costs = listOf(dinner))
        assertEquals(listOf("1 pays 0 6150", "2 pays 0 3075"), group.settlements().map { "${it.from.id} pays ${it.to.id} ${it.amount}" })
    }

    @Test fun recordedPaymentsSettleDebts() {
        val hotel = CostItem("1", "Hotel", 40_000, "Stay", "0")
        val owed = trip.copy(costs = listOf(hotel))
        assertEquals(3, owed.settlements().size)
        val paid = owed.copy(payments = listOf(Payment("p", "1", "0", 10_000), Payment("q", "2", "0", 4_000)))
        assertEquals(listOf("2" to 6_000L, "3" to 10_000L), paid.settlements().map { it.from.id to it.amount })
        // Paying too much turns the debt around instead of disappearing.
        val over = owed.copy(payments = listOf(Payment("p", "1", "0", 12_000)))
        assertEquals(2_000L, over.balances()[1].net)
        assertEquals(0L, over.balances().sumOf { it.net })
    }

    @Test fun settlementsAlwaysClearEveryBalance() {
        val random = Random(11)
        repeat(500) {
            val costs = List(random.nextInt(0, 12)) { i ->
                val group = party.map { it.id }.filter { random.nextInt(4) > 0 }
                CostItem("$i", "Cost", random.nextLong(1, 90_000), "Food", party.random(random).id.takeIf { random.nextInt(5) > 0 }, participants = group,
                    split = listOf("equal", "shares").random(random), shares = group.associateWith { random.nextInt(1, 5).toString() })
            }
            val group = trip.copy(costs = costs, payments = List(random.nextInt(0, 3)) { Payment("$it", "${random.nextInt(4)}", "${random.nextInt(4)}", random.nextLong(1, 9000)) })
            assertEquals(0L, group.balances().sumOf { it.net })
            val transfers = group.settlements()
            assertTrue(transfers.size < party.size)
            val settled = group.copy(payments = group.payments + transfers.mapIndexed { i, t -> Payment("t$i", t.from.id, t.to.id, t.amount) })
            assertTrue(settled.balances().all { it.net == 0L })
            assertTrue(settled.settlements().isEmpty())
        }
    }

    @Test fun billsWithoutAPayerNeverCreateDebt() {
        val group = trip.copy(costs = listOf(CostItem("1", "Taxi", 420, "Transport"), CostItem("2", "Gone", 100, "Food", "someone who left")))
        assertTrue(group.settlements().isEmpty())
        assertTrue(group.balances().all { it.net == 0L && it.paid == 0L && it.share == 0L })
    }

    @Test fun refusesUnusableAmounts() {
        assertEquals(101L, convertTaka("125", "0.804"))
        for (bad in listOf("0", "-2", "0.00001", "2e9", "", "NaN", "999999999999", "1,000", ".5")) assertNull(bad, convertTaka(bad, "2"))
    }
}
