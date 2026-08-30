package com.mohamedmontaser.splitease.core

/**
 * Pure Kotlin, Android-free debt-simplification engine.
 *
 * All money is represented as [Long] cents. Floating point is never used for money anywhere
 * in this file — every arithmetic operation here is exact integer arithmetic, which is what
 * lets the invariants below hold *exactly* (not "close enough").
 */

/** How an expense's total amount is divided among the participating members. */
sealed class SplitStrategy {
    /** Split [totalCents] evenly among [memberIds]. Any remainder cent(s) are distributed
     * deterministically (first members in the given order absorb one extra cent each) so that
     * the parts always sum EXACTLY to [totalCents]. */
    data class Equal(val memberIds: List<Long>) : SplitStrategy()

    /** Each member pays exactly the amount specified. The map's values MUST sum to the
     * expense's totalCents or the expense is rejected — see [ExpenseInput.validate]. */
    data class Exact(val amounts: Map<Long, Long>) : SplitStrategy()
}

/** One line-item expense: [payerId] fronted [totalCents], divided per [split]. */
data class ExpenseInput(
    val payerId: Long,
    val totalCents: Long,
    val split: SplitStrategy
) {
    init {
        require(totalCents > 0) { "Expense total must be a positive number of cents, got $totalCents" }
    }

    /**
     * Validates this expense and returns the per-member share (in cents) that resulted.
     * Throws [InvalidSplitException] with a clear message if the split is invalid.
     */
    fun resolveShares(): Map<Long, Long> = when (split) {
        is SplitStrategy.Equal -> {
            if (split.memberIds.isEmpty()) {
                throw InvalidSplitException("Equal split requires at least one member")
            }
            if (split.memberIds.toSet().size != split.memberIds.size) {
                throw InvalidSplitException("Equal split member list contains duplicates")
            }
            SettlementCalculator.splitEqually(split.memberIds, totalCents)
        }
        is SplitStrategy.Exact -> {
            if (split.amounts.isEmpty()) {
                throw InvalidSplitException("Exact split requires at least one member")
            }
            if (split.amounts.values.any { it < 0 }) {
                throw InvalidSplitException("Exact split amounts must not be negative")
            }
            val sum = split.amounts.values.sum()
            if (sum != totalCents) {
                throw InvalidSplitException(
                    "Exact split amounts sum to $sum cents but expense total is $totalCents cents"
                )
            }
            split.amounts
        }
    }
}

class InvalidSplitException(message: String) : IllegalArgumentException(message)

/** A single simplified payment: [fromPersonId] pays [amountCents] to [toPersonId]. */
data class Payment(val fromPersonId: Long, val toPersonId: Long, val amountCents: Long) {
    init {
        require(amountCents > 0) { "Payment amount must be positive, got $amountCents" }
        require(fromPersonId != toPersonId) { "A person cannot pay themselves" }
    }
}

object SettlementCalculator {

    /**
     * Splits [totalCents] evenly among [memberIds] (in the given order), guaranteeing the
     * returned shares sum to exactly [totalCents]. When the division isn't even, the leftover
     * cents (always fewer than memberIds.size) are handed out one-per-member, in list order,
     * starting from the first member — this is the deterministic remainder rule.
     *
     * Example: 1000 cents / 3 members -> base = 333, remainder = 1 -> [334, 333, 333].
     */
    fun splitEqually(memberIds: List<Long>, totalCents: Long): Map<Long, Long> {
        require(memberIds.isNotEmpty()) { "Cannot split among zero members" }
        val n = memberIds.size.toLong()
        val base = totalCents / n
        val remainder = (totalCents % n).toInt()
        val result = LinkedHashMap<Long, Long>()
        memberIds.forEachIndexed { index, id ->
            val share = if (index < remainder) base + 1 else base
            result[id] = result.getOrDefault(id, 0L) + share
        }
        return result
    }

    /**
     * Computes each person's net balance across all [expenses]: positive means they are owed
     * money overall, negative means they owe money overall. The map covers every id that
     * appears anywhere (as a payer or as a split participant) across [expenses], plus any id
     * in [allPersonIds] (useful so a person with zero expenses still shows up at 0).
     *
     * Invariant: the sum of all returned balances is always exactly 0.
     */
    fun computeBalances(
        expenses: List<ExpenseInput>,
        allPersonIds: Collection<Long> = emptyList()
    ): Map<Long, Long> {
        val balances = LinkedHashMap<Long, Long>()
        allPersonIds.forEach { balances[it] = balances.getOrDefault(it, 0L) }

        for (expense in expenses) {
            val shares = expense.resolveShares()
            // Payer fronted the whole amount, so credit them the full total up front...
            balances[expense.payerId] = balances.getOrDefault(expense.payerId, 0L) + expense.totalCents
            // ...then debit each participant (including the payer, if they're a participant)
            // their share. Net effect for the payer = totalCents - theirOwnShare.
            for ((personId, shareCents) in shares) {
                balances[personId] = balances.getOrDefault(personId, 0L) - shareCents
            }
        }
        return balances
    }

    /**
     * Greedy debt simplification: repeatedly match the largest debtor with the largest
     * creditor, settle the smaller of the two magnitudes between them, and repeat until every
     * balance is zero. This is the classic minimum-cash-flow-style greedy heuristic (not
     * provably minimum-transaction-count in all cases, but it never creates unnecessary
     * settlements beyond what the debt structure requires).
     *
     * Requires the input balances to already sum to exactly zero (i.e. produced by
     * [computeBalances] over a consistent set of expenses) — otherwise throws, since an
     * unbalanced ledger can never be fully settled to zero.
     */
    fun simplifyDebts(balances: Map<Long, Long>): List<Payment> {
        val total = balances.values.sum()
        require(total == 0L) {
            "Balances must sum to exactly zero to be settleable; got $total cents"
        }

        // Use a mutable working copy, dropping anyone already at zero.
        data class Bal(val personId: Long, var amount: Long)

        val debtors = balances.filter { it.value < 0 }
            .map { Bal(it.key, it.value) }
            .toMutableList()
        val creditors = balances.filter { it.value > 0 }
            .map { Bal(it.key, it.value) }
            .toMutableList()

        val payments = mutableListOf<Payment>()

        while (debtors.isNotEmpty() && creditors.isNotEmpty()) {
            // Largest debt (most negative) and largest credit (most positive).
            debtors.sortBy { it.amount }          // most negative first
            creditors.sortByDescending { it.amount } // most positive first

            val debtor = debtors.first()
            val creditor = creditors.first()

            val settleAmount = minOf(-debtor.amount, creditor.amount)
            if (settleAmount > 0) {
                payments.add(Payment(debtor.personId, creditor.personId, settleAmount))
            }

            debtor.amount += settleAmount
            creditor.amount -= settleAmount

            if (debtor.amount == 0L) debtors.removeAt(0)
            if (creditor.amount == 0L) creditors.removeAt(0)
        }

        return payments
    }

    /** Convenience: balances directly from expenses, straight into simplified payments. */
    fun settleUp(
        expenses: List<ExpenseInput>,
        allPersonIds: Collection<Long> = emptyList()
    ): List<Payment> = simplifyDebts(computeBalances(expenses, allPersonIds))
}
