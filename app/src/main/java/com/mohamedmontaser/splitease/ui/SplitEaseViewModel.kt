package com.mohamedmontaser.splitease.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mohamedmontaser.splitease.core.InvalidSplitException
import com.mohamedmontaser.splitease.core.Payment
import com.mohamedmontaser.splitease.core.SplitStrategy
import com.mohamedmontaser.splitease.data.ExpenseEntity
import com.mohamedmontaser.splitease.data.GroupEntity
import com.mohamedmontaser.splitease.data.PersonEntity
import com.mohamedmontaser.splitease.data.SplitEaseRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SplitEaseViewModel(private val repository: SplitEaseRepository) : ViewModel() {

    val groups: StateFlow<List<GroupEntity>> = repository.observeGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedGroupId = MutableStateFlow<Long?>(null)
    val selectedGroupId: StateFlow<Long?> = _selectedGroupId

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage

    fun selectGroup(groupId: Long?) {
        _selectedGroupId.value = groupId
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun createGroup(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repository.createGroup(name) }
    }

    fun addPerson(groupId: Long, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repository.addPerson(groupId, name) }
    }

    fun peopleFor(groupId: Long) = repository.observePeople(groupId)
    fun expensesFor(groupId: Long) = repository.observeExpenses(groupId)

    fun addEqualExpense(groupId: Long, payerId: Long, description: String, totalCents: Long, memberIds: List<Long>) {
        viewModelScope.launch {
            runCatching {
                repository.addExpense(groupId, payerId, description, totalCents, SplitStrategy.Equal(memberIds))
            }.onFailure { handleExpenseFailure(it) }
        }
    }

    fun addExactExpense(groupId: Long, payerId: Long, description: String, totalCents: Long, amounts: Map<Long, Long>) {
        viewModelScope.launch {
            runCatching {
                repository.addExpense(groupId, payerId, description, totalCents, SplitStrategy.Exact(amounts))
            }.onFailure { handleExpenseFailure(it) }
        }
    }

    private fun handleExpenseFailure(t: Throwable) {
        _errorMessage.value = when (t) {
            is InvalidSplitException -> t.message ?: "Invalid split"
            is IllegalArgumentException -> t.message ?: "Invalid expense"
            else -> "Failed to add expense: ${t.message}"
        }
    }

    private val _balances = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val balances: StateFlow<Map<Long, Long>> = _balances

    private val _settlement = MutableStateFlow<List<Payment>>(emptyList())
    val settlement: StateFlow<List<Payment>> = _settlement

    fun refreshBalancesAndSettlement(groupId: Long) {
        viewModelScope.launch {
            _balances.value = repository.computeBalances(groupId)
            _settlement.value = repository.settleUp(groupId)
        }
    }

    companion object {
        fun factory(repository: SplitEaseRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SplitEaseViewModel(repository) as T
                }
            }
    }
}
