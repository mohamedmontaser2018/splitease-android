package com.mohamedmontaser.splitease.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

/**
 * Pure JUnit tests for the settlement algorithm — no Android framework, no emulator, runs in
 * milliseconds on the plain JVM. This is the fastest and most important test suite in the
 * project since it's where all the money-correctness invariants live.
 */
class SettlementCalculatorTest {

    // ---------- splitEqually: remainder distribution ----------

    @Test
    fun `splitEqually distributes remainder cents deterministically and sums exactly`() {
        // 1000 cents / 3 members: 333, 333, 334 -> but our rule gives first member the extra cent
        val shares = SettlementCalculator.splitEqually(listOf(1L, 2L, 3L), 1000)
        assertEquals(3, shares.size)
        assertEquals(334L, shares[1L]) // first member absorbs the remainder cent
        assertEquals(333L, shares[2L])
        assertEquals(333L, shares[3L])
        assertEquals(1000L, shares.values.sum())
    }

    @Test
    fun `splitEqually with no remainder splits evenly`() {
        val shares = SettlementCalculator.splitEqually(listOf(1L, 2L, 4L, 5L), 400)
        shares.values.forEach { assertEquals(100L, it) }
        assertEquals(400L, shares.values.sum())
    }

    @Test
    fun `splitEqually single member gets the whole amount`() {
        val shares = SettlementCalculator.splitEqually(listOf(9L), 12345)
        assertEquals(12345L, shares[9L])
    }

    @Test
    fun `splitEqually handles remainder larger than one cent across many members`() {
        // 107 cents across 10 members: base=10, remainder=7 -> first 7 members get 11, rest get 10
        val members = (1L..10L).toList()
        val shares = SettlementCalculator.splitEqually(members, 107)
        val elevens = shares.values.count { it == 11L }
        val tens = shares.values.count { it == 10L }
        assertEquals(7, elevens)
        assertEquals(3, tens)
        assertEquals(107L, shares.values.sum())
    }

    // ---------- ExpenseInput / split validation ----------

    @Test
    fun `exact split that sums correctly is accepted`() {
        val expense = ExpenseInput(
            payerId = 1L,
            totalCents = 1000L,
            split = SplitStrategy.Exact(mapOf(1L to 400L, 2L to 600L))
        )
        val shares = expense.resolveShares()
        assertEquals(400L, shares[1L])
        assertEquals(600L, shares[2L])
    }

    @Test
    fun `exact split that does not sum to total is rejected`() {
        val expense = ExpenseInput(
            payerId = 1L,
            totalCents = 1000L,
            split = SplitStrategy.Exact(mapOf(1L to 400L, 2L to 550L)) // sums to 950, not 1000
        )
        try {
            expense.resolveShares()
            fail("Expected InvalidSplitException for a mis-summed exact split")
        } catch (e: InvalidSplitException) {
            assertTrue(e.message!!.contains("950"))
            assertTrue(e.message!!.contains("1000"))
        }
    }

    @Test
    fun `exact split with negative amount is rejected`() {
        val expense = ExpenseInput(
            payerId = 1L,
            totalCents = 1000L,
            split = SplitStrategy.Exact(mapOf(1L to 1200L, 2L to -200L))
        )
        try {
            expense.resolveShares()
            fail("Expected InvalidSplitException for a negative exact amount")
        } catch (e: InvalidSplitException) {
            // expected
        }
    }

    @Test
    fun `equal split with empty member list is rejected`() {
        val expense = ExpenseInput(payerId = 1L, totalCents = 500L, split = SplitStrategy.Equal(emptyList()))
        try {
            expense.resolveShares()
            fail("Expected InvalidSplitException for empty equal-split member list")
        } catch (e: InvalidSplitException) {
            // expected
        }
    }

    @Test
    fun `expense with non-positive total is rejected at construction`() {
        try {
            ExpenseInput(payerId = 1L, totalCents = 0L, split = SplitStrategy.Equal(listOf(1L)))
            fail("Expected IllegalArgumentException for zero total")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    // ---------- computeBalances ----------

    @Test
    fun `single payer paying equally for group leaves others owing exactly their share`() {
        // Alice pays 3000 cents for herself + Bob + Carol, split equally (1000 each)
        val expenses = listOf(
            ExpenseInput(payerId = 1L, totalCents = 3000L, split = SplitStrategy.Equal(listOf(1L, 2L, 3L)))
        )
        val balances = SettlementCalculator.computeBalances(expenses, listOf(1L, 2L, 3L))
        assertEquals(2000L, balances[1L]) // paid 3000, owes back 1000 -> net +2000
        assertEquals(-1000L, balances[2L])
        assertEquals(-1000L, balances[3L])
        assertEquals(0L, balances.values.sum())
    }

    @Test
    fun `zero expenses leaves everyone at exactly zero`() {
        val balances = SettlementCalculator.computeBalances(emptyList(), listOf(1L, 2L, 3L))
        assertEquals(mapOf(1L to 0L, 2L to 0L, 3L to 0L), balances)
    }

    // ---------- Edge case: everyone already settled ----------

    @Test
    fun `already settled group produces zero settlement transactions`() {
        // No expenses at all
        val payments1 = SettlementCalculator.settleUp(emptyList(), listOf(1L, 2L, 3L))
        assertTrue(payments1.isEmpty())

        // Expenses that net out to precisely zero for everyone: two expenses that cancel out
        val expenses = listOf(
            ExpenseInput(payerId = 1L, totalCents = 1000L, split = SplitStrategy.Equal(listOf(1L, 2L))),
            ExpenseInput(payerId = 2L, totalCents = 1000L, split = SplitStrategy.Equal(listOf(1L, 2L)))
        )
        val payments2 = SettlementCalculator.settleUp(expenses, listOf(1L, 2L))
        assertTrue("Expected no settlement transactions, got $payments2", payments2.isEmpty())
    }

    // ---------- Edge case: single payer for everyone ----------

    @Test
    fun `single payer for everyone settles via minimal direct payments to that payer`() {
        val expenses = listOf(
            ExpenseInput(payerId = 1L, totalCents = 4000L, split = SplitStrategy.Equal(listOf(1L, 2L, 3L, 4L)))
        )
        val payments = SettlementCalculator.settleUp(expenses, listOf(1L, 2L, 3L, 4L))

        // Each of 2, 3, 4 owes exactly 1000 and should pay person 1 directly - no one else
        // should need more than one transaction.
        assertEquals(3, payments.size)
        payments.forEach { payment ->
            assertEquals(1L, payment.toPersonId)
            assertEquals(1000L, payment.amountCents)
            assertTrue(payment.fromPersonId in listOf(2L, 3L, 4L))
        }
        // No duplicate payers
        assertEquals(3, payments.map { it.fromPersonId }.toSet().size)
    }

    // ---------- Edge case: uneven split remainder sums exactly ----------

    @Test
    fun `10 dollars split 3 ways sums exactly to 1000 cents with deterministic remainder`() {
        val expense = ExpenseInput(
            payerId = 1L,
            totalCents = 1000L, // $10.00
            split = SplitStrategy.Equal(listOf(1L, 2L, 3L))
        )
        val shares = expense.resolveShares()
        assertEquals(1000L, shares.values.sum())
        // 1000 / 3 = 333 remainder 1 -> {334, 333, 333}
        assertEquals(setOf(334L, 333L, 333L), shares.values.toSet())
        assertEquals(2, shares.values.count { it == 333L })
        assertEquals(1, shares.values.count { it == 334L })
    }

    // ---------- Edge case: mix of many expenses, invariant sum == 0 always ----------

    @Test
    fun `sum of all balances is exactly zero before and after simplification across many hand-built expenses`() {
        val people = listOf(1L, 2L, 3L, 4L, 5L)
        val expenses = listOf(
            ExpenseInput(1L, 12345L, SplitStrategy.Equal(listOf(1L, 2L, 3L, 4L, 5L))),
            ExpenseInput(2L, 999L, SplitStrategy.Equal(listOf(2L, 3L))),
            ExpenseInput(3L, 5000L, SplitStrategy.Exact(mapOf(3L to 2500L, 4L to 1500L, 5L to 1000L))),
            ExpenseInput(4L, 111L, SplitStrategy.Equal(listOf(1L, 2L, 3L, 4L, 5L))),
            ExpenseInput(5L, 7777L, SplitStrategy.Equal(listOf(1L, 5L))),
            ExpenseInput(1L, 333L, SplitStrategy.Equal(listOf(1L, 2L, 3L)))
        )
        val balances = SettlementCalculator.computeBalances(expenses, people)
        assertEquals(0L, balances.values.sum())

        val payments = SettlementCalculator.simplifyDebts(balances)
        assertNoSelfPaymentsOrZeroAmounts(payments)
        assertSettlesToZero(balances, payments)
    }

    @Test
    fun `randomized scenario always nets to zero and simplifies exactly`() {
        val random = Random(42) // fixed seed for reproducibility
        repeat(25) { trial ->
            val personCount = random.nextInt(2, 9)
            val people = (1L..personCount.toLong()).toList()
            val expenseCount = random.nextInt(1, 15)
            val expenses = (0 until expenseCount).map {
                val payer = people.random(random)
                val total = random.nextLong(1, 100_000)
                val participants = people.shuffled(random).take(random.nextInt(1, personCount + 1))
                ExpenseInput(payer, total, SplitStrategy.Equal(participants))
            }

            val balances = SettlementCalculator.computeBalances(expenses, people)
            assertEquals("Trial $trial: balances must sum to zero", 0L, balances.values.sum())

            val payments = SettlementCalculator.simplifyDebts(balances)
            assertNoSelfPaymentsOrZeroAmounts(payments)
            assertSettlesToZero(balances, payments)
        }
    }

    // ---------- Invariants: no self-payments, no zero-amount payments ----------

    @Test
    fun `simplification never produces self-payments or zero-amount payments`() {
        val expenses = listOf(
            ExpenseInput(1L, 1000L, SplitStrategy.Equal(listOf(1L, 2L))),
            ExpenseInput(2L, 1000L, SplitStrategy.Equal(listOf(1L, 3L))),
            ExpenseInput(3L, 1000L, SplitStrategy.Equal(listOf(2L, 3L)))
        )
        val balances = SettlementCalculator.computeBalances(expenses, listOf(1L, 2L, 3L))
        val payments = SettlementCalculator.simplifyDebts(balances)
        assertNoSelfPaymentsOrZeroAmounts(payments)
        assertSettlesToZero(balances, payments)
    }

    @Test
    fun `simplifyDebts rejects an unbalanced ledger`() {
        try {
            SettlementCalculator.simplifyDebts(mapOf(1L to 100L, 2L to -50L)) // sums to 50, not 0
            fail("Expected IllegalArgumentException for unbalanced balances")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("50"))
        }
    }

    @Test
    fun `Payment rejects self payment and non-positive amount at construction`() {
        try {
            Payment(1L, 1L, 100L)
            fail("Expected IllegalArgumentException for self-payment")
        } catch (e: IllegalArgumentException) {
            // expected
        }
        try {
            Payment(1L, 2L, 0L)
            fail("Expected IllegalArgumentException for zero amount")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    // ---------- Helpers ----------

    private fun assertNoSelfPaymentsOrZeroAmounts(payments: List<Payment>) {
        payments.forEach { payment ->
            assertTrue("Self-payment detected: $payment", payment.fromPersonId != payment.toPersonId)
            assertTrue("Non-positive payment detected: $payment", payment.amountCents > 0)
        }
    }

    /** Replays [payments] against [balances] and asserts every person lands exactly at zero. */
    private fun assertSettlesToZero(balances: Map<Long, Long>, payments: List<Payment>) {
        val working = balances.toMutableMap()
        payments.forEach { payment ->
            working[payment.fromPersonId] = working.getOrDefault(payment.fromPersonId, 0L) + payment.amountCents
            working[payment.toPersonId] = working.getOrDefault(payment.toPersonId, 0L) - payment.amountCents
        }
        working.forEach { (personId, amount) ->
            assertEquals("Person $personId did not settle to exactly zero", 0L, amount)
        }
    }
}
