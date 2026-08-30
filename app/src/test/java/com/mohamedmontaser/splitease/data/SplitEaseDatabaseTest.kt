package com.mohamedmontaser.splitease.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mohamedmontaser.splitease.core.SplitStrategy
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric-backed Room tests: Robolectric runs a real Android framework shadow on the JVM,
 * and Room's actual code path runs against a genuine (in-memory) SQLite database through that
 * shadow — this is real persistence behavior, not a mock, verified without an emulator/device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SplitEaseDatabaseTest {

    private lateinit var db: SplitEaseDatabase
    private lateinit var repository: SplitEaseRepository

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        db = Room.inMemoryDatabaseBuilder(context, SplitEaseDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = SplitEaseRepository(db.groupDao(), db.personDao(), db.expenseDao())
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun `inserting a group and people round-trips correctly`() = runBlocking {
        val groupId = repository.createGroup("Roommates")
        repository.addPerson(groupId, "Alice")
        repository.addPerson(groupId, "Bob")

        val group = db.groupDao().getGroup(groupId)
        assertEquals("Roommates", group?.name)

        val people = db.personDao().getPeopleForGroup(groupId)
        assertEquals(2, people.size)
        assertEquals(setOf("Alice", "Bob"), people.map { it.name }.toSet())
    }

    @Test
    fun `inserting an expense with equal split persists correctly-summed splits`() = runBlocking {
        val groupId = repository.createGroup("Trip")
        val aliceId = repository.addPerson(groupId, "Alice")
        val bobId = repository.addPerson(groupId, "Bob")
        val carolId = repository.addPerson(groupId, "Carol")

        repository.addExpense(
            groupId = groupId,
            payerId = aliceId,
            description = "Dinner",
            totalCents = 1000L,
            split = SplitStrategy.Equal(listOf(aliceId, bobId, carolId))
        )

        val expenses = db.expenseDao().getExpensesForGroup(groupId)
        assertEquals(1, expenses.size)
        assertEquals(1000L, expenses[0].totalCents)

        val splits = db.expenseDao().getSplitsForExpense(expenses[0].id)
        assertEquals(3, splits.size)
        assertEquals(1000L, splits.sumOf { it.shareCents }) // exact sum, no lost/extra cents
    }

    @Test
    fun `addExpense rejects an exact split that does not sum to the total and persists nothing`() = runBlocking {
        val groupId = repository.createGroup("Trip")
        val aliceId = repository.addPerson(groupId, "Alice")
        val bobId = repository.addPerson(groupId, "Bob")

        var threw = false
        try {
            repository.addExpense(
                groupId = groupId,
                payerId = aliceId,
                description = "Bad split",
                totalCents = 1000L,
                split = SplitStrategy.Exact(mapOf(aliceId to 400L, bobId to 550L)) // sums to 950
            )
        } catch (e: com.mohamedmontaser.splitease.core.InvalidSplitException) {
            threw = true
        }
        assertTrue("Expected InvalidSplitException", threw)

        val expenses = db.expenseDao().getExpensesForGroup(groupId)
        assertTrue("No expense should have been persisted", expenses.isEmpty())
    }

    @Test
    fun `deleting a group cascades to delete its expenses and splits`() = runBlocking {
        val groupId = repository.createGroup("Trip")
        val aliceId = repository.addPerson(groupId, "Alice")
        val bobId = repository.addPerson(groupId, "Bob")
        repository.addExpense(
            groupId = groupId,
            payerId = aliceId,
            description = "Dinner",
            totalCents = 2000L,
            split = SplitStrategy.Equal(listOf(aliceId, bobId))
        )

        val expenseBefore = db.expenseDao().getExpensesForGroup(groupId).single()
        assertEquals(2, db.expenseDao().getSplitsForExpense(expenseBefore.id).size)

        val group = db.groupDao().getGroup(groupId)!!
        db.groupDao().deleteGroup(group)

        assertNull(db.groupDao().getGroup(groupId))
        assertTrue(db.personDao().getPeopleForGroup(groupId).isEmpty())
        assertTrue(db.expenseDao().getExpensesForGroup(groupId).isEmpty())
        assertTrue(db.expenseDao().getSplitsForExpense(expenseBefore.id).isEmpty())
    }

    @Test
    fun `balances computed over persisted data match the pure algorithm's expectations`() = runBlocking {
        // Same scenario as SettlementCalculatorTest's "single payer paying equally" case,
        // but this time driven entirely through Room persistence.
        val groupId = repository.createGroup("Trio")
        val aliceId = repository.addPerson(groupId, "Alice")
        val bobId = repository.addPerson(groupId, "Bob")
        val carolId = repository.addPerson(groupId, "Carol")

        repository.addExpense(
            groupId = groupId,
            payerId = aliceId,
            description = "Groceries",
            totalCents = 3000L,
            split = SplitStrategy.Equal(listOf(aliceId, bobId, carolId))
        )

        val balances = repository.computeBalances(groupId)
        assertEquals(2000L, balances[aliceId])
        assertEquals(-1000L, balances[bobId])
        assertEquals(-1000L, balances[carolId])
        assertEquals(0L, balances.values.sum())

        val payments = repository.settleUp(groupId)
        assertEquals(2, payments.size)
        payments.forEach { payment ->
            assertEquals(aliceId, payment.toPersonId)
            assertEquals(1000L, payment.amountCents)
        }
    }

    @Test
    fun `already-settled group persisted through Room produces zero settlement transactions`() = runBlocking {
        val groupId = repository.createGroup("Even")
        val aliceId = repository.addPerson(groupId, "Alice")
        val bobId = repository.addPerson(groupId, "Bob")

        // Two expenses of equal size, alternating payer, split equally -> nets to zero.
        repository.addExpense(groupId, aliceId, "Lunch", 1000L, SplitStrategy.Equal(listOf(aliceId, bobId)))
        repository.addExpense(groupId, bobId, "Coffee", 1000L, SplitStrategy.Equal(listOf(aliceId, bobId)))

        val balances = repository.computeBalances(groupId)
        assertEquals(0L, balances[aliceId])
        assertEquals(0L, balances[bobId])

        val payments = repository.settleUp(groupId)
        assertTrue(payments.isEmpty())
    }
}
