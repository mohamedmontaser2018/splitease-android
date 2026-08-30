package com.mohamedmontaser.splitease.data

import com.mohamedmontaser.splitease.core.ExpenseInput
import com.mohamedmontaser.splitease.core.Payment
import com.mohamedmontaser.splitease.core.SettlementCalculator
import com.mohamedmontaser.splitease.core.SplitStrategy
import kotlinx.coroutines.flow.Flow

/**
 * Bridges Room-persisted data to the pure [SettlementCalculator] engine. This is the only
 * place that translates between database rows and the algorithm's plain-Kotlin input/output
 * types, so the algorithm itself stays entirely free of Android/Room dependencies.
 */
class SplitEaseRepository(
    private val groupDao: GroupDao,
    private val personDao: PersonDao,
    private val expenseDao: ExpenseDao
) {
    fun observeGroups(): Flow<List<GroupEntity>> = groupDao.observeGroups()

    suspend fun createGroup(name: String): Long = groupDao.insertGroup(GroupEntity(name = name))

    suspend fun deleteGroup(group: GroupEntity) = groupDao.deleteGroup(group)

    fun observePeople(groupId: Long): Flow<List<PersonEntity>> = personDao.observePeopleForGroup(groupId)

    suspend fun addPerson(groupId: Long, name: String): Long =
        personDao.insertPerson(PersonEntity(groupId = groupId, name = name))

    fun observeExpenses(groupId: Long): Flow<List<ExpenseEntity>> = expenseDao.observeExpensesForGroup(groupId)

    /**
     * Validates the split via [ExpenseInput.resolveShares] (throws
     * [com.mohamedmontaser.splitease.core.InvalidSplitException] on a bad custom split) and,
     * only if valid, persists the expense and its splits atomically.
     */
    suspend fun addExpense(
        groupId: Long,
        payerId: Long,
        description: String,
        totalCents: Long,
        split: SplitStrategy
    ): Long {
        val shares = ExpenseInput(payerId, totalCents, split).resolveShares()
        val expense = ExpenseEntity(
            groupId = groupId,
            payerId = payerId,
            description = description,
            totalCents = totalCents
        )
        return expenseDao.insertExpenseWithSplits(expense, shares)
    }

    /** Net balance per person for the group, straight from persisted data. */
    suspend fun computeBalances(groupId: Long): Map<Long, Long> {
        val people = personDao.getPeopleForGroup(groupId)
        val expenseInputs = toExpenseInputs(groupId)
        return SettlementCalculator.computeBalances(expenseInputs, people.map { it.id })
    }

    /** Simplified settle-up payment list for the group. */
    suspend fun settleUp(groupId: Long): List<Payment> {
        val people = personDao.getPeopleForGroup(groupId)
        val expenseInputs = toExpenseInputs(groupId)
        return SettlementCalculator.settleUp(expenseInputs, people.map { it.id })
    }

    private suspend fun toExpenseInputs(groupId: Long): List<ExpenseInput> {
        val withSplits = expenseDao.getExpensesWithSplitsForGroup(groupId)
        return withSplits.map { (expense, splits) ->
            // Persisted splits are already-resolved exact amounts, so re-express them as an
            // Exact split — this round-trips through the same validated engine used at write
            // time, without needing to know whether the original entry was Equal or Exact.
            val amounts = splits.associate { it.personId to it.shareCents }
            ExpenseInput(expense.payerId, expense.totalCents, SplitStrategy.Exact(amounts))
        }
    }
}
