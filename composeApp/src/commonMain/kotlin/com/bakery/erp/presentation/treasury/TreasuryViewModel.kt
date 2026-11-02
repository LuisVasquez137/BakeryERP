package com.bakery.erp.presentation.treasury

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.CashSessionRepository
import com.bakery.erp.domain.TreasuryRepository
import com.bakery.erp.model.CostCenter
import com.bakery.erp.model.Expense
import com.bakery.erp.model.ExpenseCategory
import com.bakery.erp.model.ExpensePaidFrom
import com.bakery.erp.model.MoneyAccount
import com.bakery.erp.model.MoneyAccountKind
import com.bakery.erp.model.PendingPickup
import com.bakery.erp.model.TreasuryMovement
import com.bakery.erp.model.TreasuryMovementType
import com.bakery.erp.model.TreasurySettings
import com.bakery.erp.model.User
import com.bakery.erp.model.accountBalance
import com.bakery.erp.model.drawerPickupMovementId
import com.bakery.erp.model.formatPeriodLabel
import com.bakery.erp.model.ownerSalaryExpenseId
import com.bakery.erp.model.ownerSalaryMovementId
import com.bakery.erp.model.pendingPickups
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

data class AccountWithBalance(val account: MoneyAccount, val balance: Double)

data class TreasuryUiState(
    val isLoading: Boolean = true,
    val accounts: List<AccountWithBalance> = emptyList(),
    val movements: List<TreasuryMovement> = emptyList(),
    val pendingPickups: List<PendingPickup> = emptyList(),
    val settings: TreasurySettings = TreasurySettings(),
    /** El sueldo de este mes ya se pagó (hay movimiento con el id del mes). */
    val salaryPaidThisMonth: TreasuryMovement? = null,
    val isSaving: Boolean = false,
    val error: String? = null,
    val message: String? = null
) {
    val activeAccounts: List<AccountWithBalance> get() = accounts.filter { it.account.active }
    val total: Double get() = activeAccounts.sumOf { it.balance }
    val cashTotal: Double get() = activeAccounts.filter { it.account.kind == MoneyAccountKind.CASH }.sumOf { it.balance }
    val bankTotal: Double get() = activeAccounts.filter { it.account.kind == MoneyAccountKind.BANK }.sumOf { it.balance }
    val pendingTotal: Double get() = pendingPickups.sumOf { it.amount }
    fun accountName(id: String): String = accounts.firstOrNull { it.account.id == id }?.account?.name ?: "Cuenta borrada"
}

/**
 * Tesorería: caja general y bancos. Los saldos se escuchan en vivo (dos personas —el dueño y su
 * esposa— la mueven) y los retiros "en camino" se leen de los turnos cerrados.
 */
class TreasuryViewModel(
    private val treasuryRepository: TreasuryRepository,
    private val cashSessionRepository: CashSessionRepository,
    private val branchRepository: BranchRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(TreasuryUiState())
    val uiState: StateFlow<TreasuryUiState> = _uiState.asStateFlow()

    private var companyId = ""
    private var listenJob: Job? = null
    private var latestAccounts: List<MoneyAccount> = emptyList()
    private var latestMovements: List<TreasuryMovement> = emptyList()

    fun start(companyId: String) {
        if (companyId.isEmpty()) return
        if (this.companyId == companyId && listenJob != null) {
            refreshPickups()
            return
        }
        this.companyId = companyId
        listenJob?.cancel()
        listenJob = viewModelScope.launch {
            combine(
                treasuryRepository.observeAccounts(companyId),
                treasuryRepository.observeMovements(companyId)
            ) { a, m -> a to m }.collect { (accounts, movements) ->
                latestAccounts = accounts
                latestMovements = movements
                val period = currentPeriod()
                _uiState.update { st ->
                    st.copy(
                        isLoading = false,
                        accounts = accounts.map { AccountWithBalance(it, accountBalance(it, movements)) },
                        movements = movements,
                        salaryPaidThisMonth = movements.firstOrNull { it.id == ownerSalaryMovementId(period) },
                        pendingPickups = st.pendingPickups.filter { p ->
                            movements.none { it.id == drawerPickupMovementId(p.sessionId) }
                        }
                    )
                }
                refreshPickups()
            }
        }
        viewModelScope.launch {
            runCatching { treasuryRepository.getSettings(companyId) }
                .onSuccess { s -> _uiState.update { it.copy(settings = s) } }
        }
    }

    private var pickupsJob: Job? = null

    /** Los retiros del cierre que todavía nadie recibió, desde que se abrió la caja general. */
    private fun refreshPickups() {
        val since = latestAccounts.filter { it.kind == MoneyAccountKind.CASH && it.active }
            .minOfOrNull { it.openingDate } ?: run {
            _uiState.update { it.copy(pendingPickups = emptyList()) }
            return
        }
        pickupsJob?.cancel()
        pickupsJob = viewModelScope.launch {
            runCatching {
                coroutineScope {
                    branchRepository.getBranches(companyId).map { b ->
                        async { cashSessionRepository.getSessionsForBranch(companyId, b.id, fromMillis = since - DAY_MS) }
                    }.awaitAll().flatten()
                }
            }.onSuccess { sessions ->
                val received = latestMovements.filter { it.type == TreasuryMovementType.DRAWER_PICKUP }
                    .map { it.sourceSessionId }.toSet()
                _uiState.update { it.copy(pendingPickups = pendingPickups(sessions, received, since)) }
            }
        }
    }

    fun saveAccount(account: MoneyAccount) = write("Cuenta guardada") {
        val sortOrder = if (account.id.isEmpty()) (latestAccounts.maxOfOrNull { it.sortOrder } ?: 0) + 1 else account.sortOrder
        treasuryRepository.saveAccount(companyId, account.copy(sortOrder = sortOrder))
    }

    /** Ingreso o egreso simple: retiro, aporte, comisión, otro. [amount] siempre positivo. */
    fun addSimpleMovement(user: User, type: String, accountId: String, amount: Double, date: Long, description: String) =
        write("Movimiento anotado") {
            require(amount > 0) { "Escribe un monto mayor que cero." }
            requireAfterOpening(accountId, date)
            val sign = if (type in INCOMING_TYPES) 1 else -1
            treasuryRepository.addMovements(companyId, listOf(
                TreasuryMovement(
                    accountId = accountId,
                    amount = sign * amount,
                    date = date,
                    type = type,
                    description = description.trim(),
                    createdByUserId = user.id,
                    createdByUserName = user.displayName.ifEmpty { user.email }
                )
            ))
        }

    fun transfer(user: User, fromId: String, toId: String, amount: Double, date: Long, description: String) =
        write("Traslado anotado") {
            require(amount > 0) { "Escribe un monto mayor que cero." }
            require(fromId != toId) { "Elige dos cuentas distintas." }
            requireAfterOpening(fromId, date)
            requireAfterOpening(toId, date)
            val transferId = "tr_${Clock.System.now().toEpochMilliseconds()}_${fromId.take(4)}"
            val by = user.displayName.ifEmpty { user.email }
            val base = TreasuryMovement(
                date = date, type = TreasuryMovementType.TRANSFER, description = description.trim(),
                transferId = transferId, createdByUserId = user.id, createdByUserName = by
            )
            treasuryRepository.addMovements(companyId, listOf(
                base.copy(accountId = fromId, amount = -amount, counterpartAccountId = toId),
                base.copy(accountId = toId, amount = amount, counterpartAccountId = fromId)
            ))
        }

    /** Arqueo: se contó [counted]; la diferencia contra el saldo del sistema queda anotada. */
    fun recordCount(user: User, accountId: String, counted: Double, date: Long, description: String) =
        write("Arqueo anotado") {
            val account = latestAccounts.first { it.id == accountId }
            val expected = accountBalance(account, latestMovements)
            treasuryRepository.addMovements(companyId, listOf(
                TreasuryMovement(
                    accountId = accountId,
                    amount = counted - expected,
                    date = date,
                    type = TreasuryMovementType.COUNT_ADJUSTMENT,
                    description = description.trim(),
                    expectedAmount = expected,
                    countedAmount = counted,
                    createdByUserId = user.id,
                    createdByUserName = user.displayName.ifEmpty { user.email }
                )
            ))
        }

    /** El dueño recibió el retiro del cierre. Si llegó otro monto, se anota lo que llegó. */
    fun receivePickup(user: User, pickup: PendingPickup, accountId: String, received: Double, note: String) =
        write("Retiro recibido") {
            require(received >= 0) { "El monto no puede ser negativo." }
            treasuryRepository.addMovements(companyId, listOf(
                TreasuryMovement(
                    id = drawerPickupMovementId(pickup.sessionId),
                    accountId = accountId,
                    amount = received,
                    date = Clock.System.now().toEpochMilliseconds(),
                    type = TreasuryMovementType.DRAWER_PICKUP,
                    description = note.trim(),
                    sourceSessionId = pickup.sessionId,
                    sourceLabel = pickup.label,
                    expectedAmount = pickup.amount,
                    createdByUserId = user.id,
                    createdByUserName = user.displayName.ifEmpty { user.email }
                )
            ))
        }

    fun saveOwnerSalary(amount: Double) = write("Sueldo guardado") {
        require(amount >= 0) { "El sueldo no puede ser negativo." }
        val s = TreasurySettings(ownerSalary = amount)
        treasuryRepository.saveSettings(companyId, s)
        _uiState.update { it.copy(settings = s) }
    }

    /**
     * Paga el sueldo del mes en curso: sale de [accountId] y queda como gasto general del mes
     * (así cuenta en la ganancia). Un mes, un pago: los dos documentos tienen id del mes.
     */
    fun payOwnerSalary(user: User, accountId: String, amount: Double) = write("Sueldo pagado") {
        require(amount > 0) { "Escribe el monto del sueldo." }
        val period = currentPeriod()
        val nowMs = Clock.System.now().toEpochMilliseconds()
        val by = user.displayName.ifEmpty { user.email }
        val expense = Expense(
            id = ownerSalaryExpenseId(period),
            orgId = companyId,
            name = "Sueldo del dueño",
            category = ExpenseCategory.PLANILLA,
            amount = amount,
            period = period,
            notes = "Pagado desde ${_uiState.value.accountName(accountId)}",
            paidFrom = ExpensePaidFrom.GENERAL,
            costCenter = CostCenter.GENERAL,
            createdByUserId = user.id,
            createdByUserName = by,
            createdAt = nowMs,
            updatedAt = nowMs
        )
        treasuryRepository.payOwnerSalary(
            companyId,
            TreasuryMovement(
                id = ownerSalaryMovementId(period),
                accountId = accountId,
                amount = -amount,
                date = nowMs,
                type = TreasuryMovementType.OWNER_SALARY,
                description = "Sueldo de ${formatPeriodLabel(period).lowercase()}",
                expenseId = expense.id,
                createdByUserId = user.id,
                createdByUserName = by
            ),
            expense
        )
    }

    fun deleteMovement(movement: TreasuryMovement) = write("Movimiento borrado") {
        treasuryRepository.deleteMovement(companyId, movement)
    }

    /** Lo anterior a la apertura ya está dentro del saldo inicial: anotarlo no movería nada. */
    private fun requireAfterOpening(accountId: String, date: Long) {
        val account = latestAccounts.firstOrNull { it.id == accountId } ?: error("La cuenta ya no existe.")
        require(date >= account.openingDate) {
            "${account.name} empezó a contar después de esa fecha: eso ya está dentro de su saldo de apertura."
        }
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

    companion object {
        private const val DAY_MS = 86_400_000L
        val INCOMING_TYPES = setOf(TreasuryMovementType.OWNER_CONTRIBUTION, TreasuryMovementType.OTHER_IN)

        fun currentPeriod(): String {
            val d = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
            return "${d.year}-${d.monthNumber.toString().padStart(2, '0')}"
        }
    }
}
