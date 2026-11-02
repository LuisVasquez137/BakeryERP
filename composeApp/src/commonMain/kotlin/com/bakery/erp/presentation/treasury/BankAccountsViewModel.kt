package com.bakery.erp.presentation.treasury

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BankAccountRepository
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.CashRegisterRepository
import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.Branch
import com.bakery.erp.model.CashRegister
import com.bakery.erp.model.PosTerminal
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BankAccountsUiState(
    val isLoading: Boolean = true,
    val accounts: List<BankAccount> = emptyList(),
    val terminals: List<PosTerminal> = emptyList(),
    val branches: List<Branch> = emptyList(),
    val registers: List<CashRegister> = emptyList(),
    val isSaving: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

/** "Cuentas bancarias": el catálogo de cuentas (banco y número) y las terminales POS de cada sucursal. */
class BankAccountsViewModel(
    private val bankAccountRepository: BankAccountRepository,
    private val branchRepository: BranchRepository,
    private val cashRegisterRepository: CashRegisterRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(BankAccountsUiState())
    val uiState: StateFlow<BankAccountsUiState> = _uiState.asStateFlow()

    private var companyId = ""
    private var listenJob: Job? = null

    fun start(companyId: String) {
        if (companyId.isEmpty() || (this.companyId == companyId && listenJob != null)) return
        this.companyId = companyId
        listenJob?.cancel()
        listenJob = viewModelScope.launch {
            combine(
                bankAccountRepository.observeBankAccounts(companyId),
                bankAccountRepository.observeTerminals(companyId)
            ) { a, t -> a to t }.collect { (a, t) ->
                _uiState.update { it.copy(isLoading = false, accounts = a, terminals = t) }
            }
        }
        viewModelScope.launch {
            runCatching {
                branchRepository.getBranches(companyId) to cashRegisterRepository.getAll(companyId)
            }.onSuccess { (b, r) ->
                _uiState.update { st -> st.copy(branches = b, registers = r.filter { !it.deleted }) }
            }
        }
    }

    fun saveAccount(account: BankAccount) = write("Cuenta guardada") {
        require(account.bankName.isNotBlank()) { "Escribe el banco." }
        val sortOrder = if (account.id.isEmpty()) (_uiState.value.accounts.maxOfOrNull { it.sortOrder } ?: 0) + 1 else account.sortOrder
        bankAccountRepository.saveBankAccount(companyId, account.copy(sortOrder = sortOrder))
    }

    fun saveTerminal(terminal: PosTerminal) = write("Terminal guardada") {
        require(terminal.name.isNotBlank()) { "Ponle un nombre a la terminal." }
        require(terminal.branchId.isNotEmpty()) { "Elige la sucursal donde está." }
        require(terminal.bankAccountId.isNotEmpty()) { "Elige la cuenta donde deposita." }
        require(terminal.rates.isNotEmpty()) { "Escribe la comisión." }
        bankAccountRepository.saveTerminal(companyId, terminal)
    }

    fun clearMessages() = _uiState.update { it.copy(error = null, message = null) }

    private fun write(okMessage: String, block: suspend () -> Unit) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, error = null, message = null) }
        viewModelScope.launch {
            runCatching { block() }
                .onSuccess { _uiState.update { it.copy(isSaving = false, message = okMessage) } }
                .onFailure { e -> _uiState.update { it.copy(isSaving = false, error = e.message ?: "No se pudo guardar") } }
        }
    }
}
