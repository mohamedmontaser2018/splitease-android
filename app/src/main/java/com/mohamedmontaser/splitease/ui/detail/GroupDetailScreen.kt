package com.mohamedmontaser.splitease.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mohamedmontaser.splitease.data.PersonEntity
import com.mohamedmontaser.splitease.ui.SplitEaseViewModel

private enum class DetailTab(val label: String) {
    MEMBERS("Members"), EXPENSES("Expenses"), BALANCES("Balances"), SETTLE("Settle Up")
}

@Composable
fun GroupDetailScreen(groupId: Long, viewModel: SplitEaseViewModel, onBack: () -> Unit) {
    val people by viewModel.peopleFor(groupId).collectAsState(initial = emptyList())
    val expenses by viewModel.expensesFor(groupId).collectAsState(initial = emptyList())
    val balances by viewModel.balances.collectAsState()
    val settlement by viewModel.settlement.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()

    var selectedTab by remember { mutableStateOf(DetailTab.MEMBERS) }

    LaunchedEffect(groupId, expenses.size) {
        viewModel.refreshBalancesAndSettlement(groupId)
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Group") }) }) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = selectedTab.ordinal) {
                DetailTab.entries.forEach { tab ->
                    Tab(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        text = { Text(tab.label) }
                    )
                }
            }

            errorMessage?.let { msg ->
                Card(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                    Row(modifier = Modifier.padding(12.dp)) {
                        Text(msg, modifier = Modifier.weight(1f))
                        IconButton(onClick = { viewModel.clearError() }) { Text("x") }
                    }
                }
            }

            when (selectedTab) {
                DetailTab.MEMBERS -> MembersTab(people = people, onAddPerson = { name -> viewModel.addPerson(groupId, name) })
                DetailTab.EXPENSES -> ExpensesTab(
                    people = people,
                    onAddEqual = { payer, desc, cents, members ->
                        viewModel.addEqualExpense(groupId, payer, desc, cents, members)
                    },
                    onAddExact = { payer, desc, cents, amounts ->
                        viewModel.addExactExpense(groupId, payer, desc, cents, amounts)
                    },
                    expenseCount = expenses.size
                )
                DetailTab.BALANCES -> BalancesTab(people = people, balances = balances)
                DetailTab.SETTLE -> SettleTab(people = people, payments = settlement)
            }
        }
    }
}

@Composable
private fun MembersTab(people: List<PersonEntity>, onAddPerson: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Member name") }, modifier = Modifier.weight(1f))
            Button(onClick = { onAddPerson(name); name = "" }) { Text("Add") }
        }
        LazyColumn(modifier = Modifier.padding(top = 16.dp)) {
            items(people, key = { it.id }) { person ->
                Text(person.name, modifier = Modifier.padding(vertical = 8.dp))
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun ExpensesTab(
    people: List<PersonEntity>,
    onAddEqual: (payerId: Long, description: String, totalCents: Long, memberIds: List<Long>) -> Unit,
    onAddExact: (payerId: Long, description: String, totalCents: Long, amounts: Map<Long, Long>) -> Unit,
    expenseCount: Int
) {
    var description by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") } // dollars, converted to cents on submit
    var payerId by remember { mutableStateOf<Long?>(null) }
    var useEqualSplit by remember { mutableStateOf(true) }
    val selectedMembers = remember { mutableStateOf(setOf<Long>()) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Expenses recorded: $expenseCount")
        OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        OutlinedTextField(value = amountText, onValueChange = { amountText = it }, label = { Text("Amount (e.g. 10.00)") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))

        Text("Payer:", modifier = Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            people.forEach { person ->
                FilterChip(
                    selected = payerId == person.id,
                    onClick = { payerId = person.id },
                    label = { Text(person.name) }
                )
            }
        }

        Row(modifier = Modifier.padding(top = 8.dp)) {
            Checkbox(checked = useEqualSplit, onCheckedChange = { useEqualSplit = it })
            Text("Split equally among selected members", modifier = Modifier.padding(top = 12.dp))
        }

        Text("Split among:", modifier = Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            people.forEach { person ->
                FilterChip(
                    selected = person.id in selectedMembers.value,
                    onClick = {
                        selectedMembers.value = if (person.id in selectedMembers.value) {
                            selectedMembers.value - person.id
                        } else {
                            selectedMembers.value + person.id
                        }
                    },
                    label = { Text(person.name) }
                )
            }
        }

        Button(
            modifier = Modifier.padding(top = 16.dp),
            onClick = {
                val payer = payerId ?: return@Button
                val cents = dollarsToCents(amountText) ?: return@Button
                val members = selectedMembers.value.toList()
                if (members.isEmpty()) return@Button
                if (useEqualSplit) {
                    onAddEqual(payer, description, cents, members)
                } else {
                    // Simple exact split UI: divide equally as a starting suggestion the user
                    // could edit in a fuller UI; kept simple here since the validated engine
                    // is what matters for correctness, not a fancy per-member amount editor.
                    val equalCents = com.mohamedmontaser.splitease.core.SettlementCalculator
                        .splitEqually(members, cents)
                    onAddExact(payer, description, cents, equalCents)
                }
                description = ""
                amountText = ""
                selectedMembers.value = emptySet()
            }
        ) {
            Text("Add Expense")
        }
    }
}

private fun dollarsToCents(text: String): Long? {
    val value = text.trim().toDoubleOrNull() ?: return null
    if (value <= 0) return null
    return Math.round(value * 100)
}

@Composable
private fun BalancesTab(people: List<PersonEntity>, balances: Map<Long, Long>) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        items(people, key = { it.id }) { person ->
            val cents = balances[person.id] ?: 0L
            val label = when {
                cents > 0 -> "${person.name} is owed ${formatCents(cents)}"
                cents < 0 -> "${person.name} owes ${formatCents(-cents)}"
                else -> "${person.name} is settled up"
            }
            Text(label, modifier = Modifier.padding(vertical = 8.dp))
            HorizontalDivider()
        }
    }
}

@Composable
private fun SettleTab(people: List<PersonEntity>, payments: List<com.mohamedmontaser.splitease.core.Payment>) {
    val nameOf = people.associateBy { it.id }
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        if (payments.isEmpty()) {
            item { Text("Everyone is settled up. No payments needed.") }
        }
        items(payments) { payment ->
            val fromName = nameOf[payment.fromPersonId]?.name ?: "?"
            val toName = nameOf[payment.toPersonId]?.name ?: "?"
            Text("$fromName pays $toName ${formatCents(payment.amountCents)}", modifier = Modifier.padding(vertical = 8.dp))
            HorizontalDivider()
        }
    }
}

private fun formatCents(cents: Long): String {
    val dollars = cents / 100
    val remainder = cents % 100
    return "$%d.%02d".format(dollars, remainder)
}
