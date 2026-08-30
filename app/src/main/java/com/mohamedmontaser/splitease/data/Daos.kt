package com.mohamedmontaser.splitease.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** A fully-hydrated expense: the header plus all its per-person splits. */
data class ExpenseWithSplits(
    val expense: ExpenseEntity,
    val splits: List<ExpenseSplitEntity>
)

@Dao
interface GroupDao {
    @Insert
    suspend fun insertGroup(group: GroupEntity): Long

    @Query("SELECT * FROM groups ORDER BY createdAtEpochMillis DESC")
    fun observeGroups(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM groups WHERE id = :groupId")
    suspend fun getGroup(groupId: Long): GroupEntity?

    @Delete
    suspend fun deleteGroup(group: GroupEntity)
}

@Dao
interface PersonDao {
    @Insert
    suspend fun insertPerson(person: PersonEntity): Long

    @Query("SELECT * FROM people WHERE groupId = :groupId ORDER BY id ASC")
    fun observePeopleForGroup(groupId: Long): Flow<List<PersonEntity>>

    @Query("SELECT * FROM people WHERE groupId = :groupId ORDER BY id ASC")
    suspend fun getPeopleForGroup(groupId: Long): List<PersonEntity>
}

@Dao
interface ExpenseDao {
    @Insert
    suspend fun insertExpense(expense: ExpenseEntity): Long

    @Insert
    suspend fun insertSplits(splits: List<ExpenseSplitEntity>)

    /** Inserts an expense together with its splits atomically. */
    @Transaction
    suspend fun insertExpenseWithSplits(expense: ExpenseEntity, shares: Map<Long, Long>): Long {
        val expenseId = insertExpense(expense)
        val splits = shares.map { (personId, shareCents) ->
            ExpenseSplitEntity(expenseId = expenseId, personId = personId, shareCents = shareCents)
        }
        insertSplits(splits)
        return expenseId
    }

    @Query("SELECT * FROM expenses WHERE groupId = :groupId ORDER BY createdAtEpochMillis DESC")
    fun observeExpensesForGroup(groupId: Long): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE groupId = :groupId ORDER BY createdAtEpochMillis DESC")
    suspend fun getExpensesForGroup(groupId: Long): List<ExpenseEntity>

    @Query("SELECT * FROM expense_splits WHERE expenseId = :expenseId")
    suspend fun getSplitsForExpense(expenseId: Long): List<ExpenseSplitEntity>

    /** Every expense in the group, hydrated with its splits — the shape the settlement
     * calculator consumes. */
    @Transaction
    suspend fun getExpensesWithSplitsForGroup(groupId: Long): List<ExpenseWithSplits> {
        val expenses = getExpensesForGroup(groupId)
        return expenses.map { expense -> ExpenseWithSplits(expense, getSplitsForExpense(expense.id)) }
    }
}
