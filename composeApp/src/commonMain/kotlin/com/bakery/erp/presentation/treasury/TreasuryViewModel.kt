package com.bakery.erp.presentation.treasury

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.AuthRepository
import com.bakery.erp.domain.BankAccountRepository
import com.bakery.erp.domain.BankDepositRepository
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.CashSessionRepository
import com.bakery.erp.domain.ExpenseRepository
import com.bakery.erp.domain.PurchaseRepository
import com.bakery.erp.domain.TreasuryGap
import com.bakery.erp.domain.TreasuryRepository
import com.bakery.erp.domain.TreasurySources
import com.bakery.erp.domain.treasuryLedger
import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.CashSession
import com.bakery.erp.model.CostCenter
import com.bakery.erp.model.Expense
import com.bakery.erp.model.ExpenseCategory
import com.bakery.erp.model.ExpensePaidFrom
import com.bakery.erp.model.MoneyAccount
import com.bakery.erp.model.MoneyAccountKind
import com.bakery.erp.model.PendingPickup
import com.bakery.erp.model.PosTerminal
import com.bakery.erp.model.TreasuryMovement
import com.bakery.erp.model.toMonthlyExpense
import com.bakery.erp.model.TreasuryMovementType
import com.bakery.erp.model.TreasurySettings
import com.bakery.erp.model.User
import com.bakery.erp.model.UserRole
import com.bakery.erp.model.accountBalance
import com.bakery.erp.model.displayName
import com.bakery.erp.model.drawerPickupMovementId
import com.bakery.erp.model.formatPeriodLabel
import com.bakery.erp.model.nextPeriod
import com.bakery.erp.model.ownerSalaryExpenseId
import com.bakery.erp.model.ownerSalaryMovementId
import com.bakery.erp.model.pendingPickups
import com.bakery.erp.util.fmtMoney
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
import kotlin.time.Instant

data class AccountWithBalance(val account: MoneyAccount, val balance: Double, val bank: BankAccount? = null) {
    val name: String get() = account.displayName(bank)
}

data class TreasuryUiState(
    val isLoading: Boolean = true,
    val accounts: List<AccountWithBalance> = emptyList(),
    /** Anotados a mano y automáticos (compras, depósitos, tarjeta…), del más nuevo al más viejo. */
    val movements: List<TreasuryMovement> = emptyList(),
    val pendingPickups: List<PendingPickup> = emptyList(),
    /** Dinero que se movió y no se sabe a qué cuenta. */
    val gaps: List<TreasuryGap> = emptyList(),
    /** Cuentas de banco del catálogo que todavía no tienen saldo de inicio. */
    val banksWithoutOpening: List<BankAccount> = emptyList(),
    val settings: TreasurySettings = TreasurySettings(),
    /** El sueldo de este mes ya se pagó (hay movimiento con el id del mes). */
    val salaryPaidThisMonth: TreasuryMovement? = null,
    /** Costos fijos sin pagar desde que cuenta la tesorería (ver [fixedPayables]). */
    val fixedPayables: List<com.bakery.erp.model.FixedPayable> = emptyList(),
    /** Producto que se llevaron los dueños a costo, y lo que falta descontar del sueldo. */
    val adminAccount: com.bakery.erp.model.AdminAccountStatus? = null,
    /** Leyendo cajas, compras y depósitos para los movimientos automáticos. */
    val isRefreshing: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
    val message: String? = null
) {
    val activeAccounts: List<AccountWithBalance> get() = accounts.filter { it.account.active }
    val total: Double get() = activeAccounts.sumOf { it.balance }
    val cashTotal: Double get() = activeAccounts.filter { it.account.kind == MoneyAccountKind.CASH }.sumOf { it.balance }
    val bankTotal: Double get() = activeAccounts.filter { it.account.kind == MoneyAccountKind.BANK }.sumOf { it.balance }
    val pendingTotal: Double get() = pendingPickups.sumOf { it.amount }
    val payablesTotal: Double get() = fixedPayables.sumOf { it.amount }
    fun accountName(id: String): String = accounts.firstOrNull { it.account.id == id }?.name ?: "Cuenta borrada"
}

/**
 * Tesorería: caja general y bancos. Los movimientos anotados a mano se escuchan en vivo (el dueño
 * y su esposa la mueven); los automáticos se arman leyendo cajas, depósitos, compras y gastos
 * ([treasuryLedger]) al abrir y al tocar "Actualizar".
 */
class TreasuryViewModel(
    private val treasuryRepository: TreasuryRepository,
    private val cashSessionRepository: CashSessionRepository,
    private val branchRepository: BranchRepository,
    private val bankAccountRepository: BankAccountRepository,
    private val bankDepositRepository: BankDepositRepository,
    private val purchaseRepository: PurchaseRepository,
    private val expenseRepository: ExpenseRepository,
    private val authRepository: AuthRepository,
    /** Cobros con transferencia: a qué cuenta llegó cada una. */
    private val saleRepository: com.bakery.erp.domain.SaleRepository,
    /** Costos fijos: lo que queda "Por pagar" del mes. */
    private val fixedBudgetRepository: com.bakery.erp.domain.FixedBudgetRepository,
    /** Planilla pagada desde "Planilla del mes". */
    private val payrollRepository: com.bakery.erp.domain.PayrollRepository,
    /** "A cuenta del administrador": lo que se descuenta del sueldo del dueño. */
    private val counterRemovalRepository: com.bakery.erp.domain.CounterRemovalRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(TreasuryUiState())
    val uiState: StateFlow<TreasuryUiState> = _uiState.asStateFlow()

    private var companyId = ""
    private var listenJob: Job? = null
    private var latestAccounts: List<MoneyAccount> = emptyList()
    private var latestManual: List<TreasuryMovement> = emptyList()
    private var latestBanks: List<BankAccount> = emptyList()
    private var latestTerminals: List<PosTerminal> = emptyList()
    private var derived: List<TreasuryMovement> = emptyList()
    private var sessions: List<CashSession> = emptyList()
    private var ownerIds: Set<String> = emptySet()
    private var drawerFlows: List<com.bakery.erp.model.DrawerGeneralCash> = emptyList()
    private var expenses: List<Expense> = emptyList()
    private var fixedItems: List<com.bakery.erp.model.FixedBudgetItem> = emptyList()
    private var adminCharges: List<com.bakery.erp.model.CounterRemoval>? = null

    /** Todos los movimientos que cuentan para el saldo. */
    private val allMovements: List<TreasuryMovement> get() = latestManual + derived

    fun start(companyId: String) {
        if (companyId.isEmpty()) return
        if (this.companyId == companyId && listenJob != null) {
            refresh()
            return
        }
        this.companyId = companyId
        listenJob?.cancel()
        listenJob = viewModelScope.launch {
            combine(
                treasuryRepository.observeAccounts(companyId),
                treasuryRepository.observeMovements(companyId),
                bankAccountRepository.observeBankAccounts(companyId),
                bankAccountRepository.observeTerminals(companyId)
            ) { a, m, b, t -> Snapshot(a, m, b, t) }.collect { snap ->
                // Lo automático depende de las cuentas, terminales y bancos que reciben
                // transferencias: si eso cambia, se vuelve a armar.
                val setupChanged = derived.isEmpty() ||
                    latestAccounts.map { it.id to it.openingDate } != snap.accounts.map { it.id to it.openingDate } ||
                    latestTerminals != snap.terminals ||
                    latestBanks.map { it.id to it.receivesTransfers } != snap.banks.map { it.id to it.receivesTransfers }
                latestAccounts = snap.accounts
                latestManual = snap.movements
                latestBanks = snap.banks
                latestTerminals = snap.terminals
                publish()
                if (setupChanged) refresh()
            }
        }
        viewModelScope.launch {
            runCatching { treasuryRepository.getSettings(companyId) }
                .onSuccess { s -> _uiState.update { it.copy(settings = s) } }
        }
    }

    private data class Snapshot(
        val accounts: List<MoneyAccount>,
        val movements: List<TreasuryMovement>,
        val banks: List<BankAccount>,
        val terminals: List<PosTerminal>
    )

    private fun publish(gaps: List<TreasuryGap>? = null) {
        val movements = allMovements
        val period = currentPeriod()
        val since = openingSince()
        val received = latestManual.filter { it.type == TreasuryMovementType.DRAWER_PICKUP }
            .map { com.bakery.erp.model.receivedPickupKey(it) }.toSet()
        _uiState.update { st ->
            st.copy(
                isLoading = false,
                accounts = latestAccounts.map { a ->
                    AccountWithBalance(a, accountBalance(a, movements), latestBanks.firstOrNull { it.id == a.id })
                },
                movements = movements.sortedByDescending { it.date },
                salaryPaidThisMonth = latestManual.firstOrNull { it.id == ownerSalaryMovementId(period) },
                pendingPickups = if (since == null) emptyList() else pendingPickups(sessions, received, since, ownerIds, drawerFlows),
                fixedPayables = if (since == null) emptyList() else com.bakery.erp.model.fixedPayables(
                    fixedItems, expenses, periodsBetween(since, Clock.System.now().toEpochMilliseconds(), TimeZone.currentSystemDefault()), period
                ),
                adminAccount = adminCharges?.let { com.bakery.erp.model.adminAccountStatus(it, latestManual) },
                banksWithoutOpening = latestBanks.filter { b -> b.active && latestAccounts.none { it.id == b.id } },
                gaps = gaps ?: st.gaps
            )
        }
    }

    /** Desde cuándo cuenta la tesorería: la cuenta abierta primero. */
    private fun openingSince(): Long? = latestAccounts.filter { it.active }.minOfOrNull { it.openingDate }

    private var refreshJob: Job? = null

    /** Vuelve a leer cajas, depósitos, compras y gastos para los movimientos automáticos. */
    fun refresh() {
        val since = openingSince() ?: run { publish(emptyList()); return }
        loadAdminCharges()
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            runCatching { loadSources(since) }
                .onSuccess { sources ->
                    sessions = sources.sessions
                    ownerIds = sources.ownerUserIds
                    drawerFlows = sources.drawerFlows
                    expenses = sources.expenses
                    fixedItems = runCatching { fixedBudgetRepository.getFixedBudgetItems(companyId) }.getOrElse { fixedItems }
                    val ledger = treasuryLedger(sources)
                    derived = ledger.movements
                    publish(ledger.gaps)
                }
                .onFailure { e -> _uiState.update { it.copy(error = "No se pudo leer todo: ${e.message ?: "sin conexión"}") } }
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    /** Cargos a cuenta del administrador (de cualquier fecha: el saldo arrastra entre meses). */
    private fun loadAdminCharges() {
        viewModelScope.launch {
            runCatching { counterRemovalRepository.getByKind(companyId, com.bakery.erp.model.CounterRemovalKind.ADMIN_ACCOUNT) }
                .onSuccess { adminCharges = it; publish() }
        }
    }

    private suspend fun loadSources(since: Long): TreasurySources = coroutineScope {
        val tz = TimeZone.currentSystemDefault()
        val now = Clock.System.now().toEpochMilliseconds()
        val sessionsAsync = async {
            branchRepository.getBranches(companyId).map { b ->
                async { cashSessionRepository.getSessionsForBranch(companyId, b.id, fromMillis = since - SESSION_LOOKBACK_MS) }
            }.awaitAll().flatten()
        }
        val ownersAsync = async {
            authRepository.getUsersForOrg(companyId).filter { it.role == UserRole.OWNER }.map { it.id }.toSet()
        }
        val depositsAsync = async { bankDepositRepository.getSince(companyId, since) }
        val payrollAsync = async {
            runCatching { payrollRepository.getPayrollForPeriod(companyId, since, now + 86_400_000L) }.getOrElse { emptyList() }
        }
        // Desde un poco antes: una caja abierta antes de la apertura puede cerrar después.
        val transferSalesAsync = async { saleRepository.getTransferSalesSince(companyId, since - SESSION_LOOKBACK_MS) }
        val purchasesAsync = async { purchaseRepository.getPurchases(companyId) }
        val expensesAsync = async {
            periodsBetween(since, now, tz).map { p -> async { expenseRepository.getExpensesForPeriod(companyId, p) } }
                .awaitAll().flatten()
        }
        val sessions = sessionsAsync.await()
        // Movimientos de gaveta solo de los turnos que tuvieron alguno: fondo que bajó de la
        // caja general o retiros a medio turno.
        val drawerFlowsAsync = async {
            sessions.filter { (it.closedAt ?: now) >= since && (it.totalMovementsIn > 0.009 || it.totalMovementsOut > 0.009) }
                .map { ses -> async { com.bakery.erp.model.drawerGeneralCash(ses, cashSessionRepository.listMovements(companyId, ses.id)) } }
                .awaitAll().flatten()
        }
        val purchases = purchasesAsync.await()
        // Solo se abren los abonos de las compras que tuvieron abonos desde que cuenta la tesorería.
        val payments = purchases.filter { it.lastPaymentAt >= since }
            .map { p -> async { p.id to purchaseRepository.getPayments(companyId, p.id) } }
            .awaitAll().toMap()
        TreasurySources(
            cashAccountId = latestAccounts.firstOrNull { it.active && it.kind == MoneyAccountKind.CASH }?.id,
            bankAccounts = latestBanks,
            terminals = latestTerminals,
            sessions = sessions,
            ownerUserIds = ownersAsync.await(),
            deposits = depositsAsync.await(),
            purchases = purchases,
            payments = payments,
            expenses = expensesAsync.await(),
            since = since,
            now = now,
            timeZone = tz,
            transferSales = transferSalesAsync.await(),
            drawerFlows = drawerFlowsAsync.await(),
            payroll = payrollAsync.await()
        )
    }

    fun saveAccount(account: MoneyAccount) = write("Cuenta guardada") {
        val sortOrder = if (account.id.isEmpty()) (latestAccounts.maxOfOrNull { it.sortOrder } ?: 0) + 1 else account.sortOrder
        treasuryRepository.saveAccount(companyId, account.copy(sortOrder = sortOrder))
    }

    /** Pone el saldo de inicio a una cuenta de banco del catálogo. Cuenta desde este momento. */
    fun openBankAccount(bank: BankAccount, openingBalance: Double) = write("Saldo de inicio guardado") {
        treasuryRepository.saveAccount(
            companyId,
            MoneyAccount(
                id = bank.id,
                name = bank.label,
                kind = MoneyAccountKind.BANK,
                openingBalance = openingBalance,
                openingDate = Clock.System.now().toEpochMilliseconds(),
                sortOrder = (latestAccounts.maxOfOrNull { it.sortOrder } ?: 0) + 1
            )
        )
    }

    /** Ingreso o egreso simple: retiro, aporte, comisión, otro. [amount] siempre positivo. */
    fun addSimpleMovement(user: User, type: String, accountId: String, amount: Double, date: Long, description: String) =
        write("Movimiento anotado") {
            require(amount > 0) { "Escribe un monto mayor que cero." }
            requireAfterOpening(accountId, date)
            val sign = if (type in INCOMING_TYPES) 1 else -1
            val by = user.displayName.ifEmpty { user.email }
            val movement = TreasuryMovement(
                accountId = accountId,
                amount = sign * amount,
                date = date,
                type = type,
                description = description.trim(),
                createdByUserId = user.id,
                createdByUserName = by
            )
            if (type == TreasuryMovementType.BANK_FEE) {
                // El cargo del banco es gasto general del mes: sin su Expense bajaba el saldo del
                // banco pero no la ganancia. Ids fijos y compartidos: un reintento reescribe los
                // mismos dos documentos, y borrar el movimiento borra el gasto.
                val nowMs = Clock.System.now().toEpochMilliseconds()
                val id = "cargo_banco_${nowMs}_${accountId.take(6)}"
                val expense = Expense(
                    id = id,
                    orgId = companyId,
                    name = "Cargo del banco" + description.trim().takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty(),
                    category = ExpenseCategory.SERVICIOS,
                    amount = amount,
                    period = periodOf(date, TimeZone.currentSystemDefault()),
                    notes = "Cobrado en ${_uiState.value.accountName(accountId)}",
                    paidFrom = ExpensePaidFrom.GENERAL,
                    costCenter = CostCenter.GENERAL,
                    createdByUserId = user.id,
                    createdByUserName = by,
                    createdAt = date,
                    updatedAt = nowMs
                )
                treasuryRepository.addMovementWithExpense(companyId, movement.copy(id = id, expenseId = id), expense)
            } else {
                treasuryRepository.addMovements(companyId, listOf(movement))
            }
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
            val expected = accountBalance(account, allMovements)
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

    /** El dueño recibió el retiro del cierre que hizo otra persona. Si llegó otro monto, se anota lo que llegó. */
    fun receivePickup(user: User, pickup: PendingPickup, accountId: String, received: Double, note: String) =
        write("Retiro recibido") {
            require(received >= 0) { "El monto no puede ser negativo." }
            treasuryRepository.addMovements(companyId, listOf(
                TreasuryMovement(
                    id = drawerPickupMovementId(pickup.key),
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
        // Lo pendiente a cuenta del administrador, releído justo antes: un cargo de hace un
        // minuto también entra. Lo que no cabe en este sueldo queda para el siguiente.
        val charges = counterRemovalRepository.getByKind(companyId, com.bakery.erp.model.CounterRemovalKind.ADMIN_ACCOUNT)
        adminCharges = charges
        val pending = com.bakery.erp.model.adminAccountStatus(charges, latestManual).balance
        val deducted = com.bakery.erp.model.adminDeductionFor(amount, pending)
        val net = amount - deducted
        val period = currentPeriod()
        val nowMs = Clock.System.now().toEpochMilliseconds()
        val by = user.displayName.ifEmpty { user.email }
        val expense = Expense(
            id = ownerSalaryExpenseId(period),
            orgId = companyId,
            name = "Sueldo del dueño",
            category = ExpenseCategory.PLANILLA,
            // El gasto es lo que salió en dinero: el producto descontado ya está en las compras de
            // insumos y reventa; contarlo también aquí lo restaría dos veces de la ganancia.
            amount = net,
            period = period,
            notes = "Pagado desde ${_uiState.value.accountName(accountId)}" +
                if (deducted > 0.0) ". Sueldo Q${amount.fmtMoney()} − Q${deducted.fmtMoney()} a cuenta del administrador" else "",
            // GENERAL sin cuenta: el movimiento de la tesorería ya saca el dinero; con cuenta
            // aquí se contaría dos veces.
            paidFrom = ExpensePaidFrom.GENERAL,
            costCenter = CostCenter.GENERAL,
            createdByUserId = user.id,
            createdByUserName = by,
            createdAt = nowMs,
            updatedAt = nowMs
        )
        treasuryRepository.addMovementWithExpense(
            companyId,
            TreasuryMovement(
                id = ownerSalaryMovementId(period),
                accountId = accountId,
                amount = -net,
                date = nowMs,
                type = TreasuryMovementType.OWNER_SALARY,
                description = "Sueldo de ${formatPeriodLabel(period).lowercase()}" +
                    if (deducted > 0.0) " (Q${amount.fmtMoney()} − Q${deducted.fmtMoney()} a cuenta del administrador)" else "",
                expenseId = expense.id,
                adminAccountDeducted = deducted,
                createdByUserId = user.id,
                createdByUserName = by
            ),
            expense
        )
    }

    /**
     * Paga un costo fijo: escribe su gasto del mes (el mismo id que "Anotar los del mes", así
     * nunca quedan dos) con el monto del recibo, la cuenta y la fecha de pago. La tesorería lo
     * descuenta de esa cuenta al leerlo, como cualquier gasto pagado de la caja general.
     *
     * [accountId] vacío = ya se había pagado antes (o por fuera): queda pagado sin mover dinero.
     */
    fun payFixed(payable: com.bakery.erp.model.FixedPayable, accountId: String, amount: Double) = write("Pagado") {
        require(amount > 0) { "Escribe el monto que pagaste." }
        val nowMs = Clock.System.now().toEpochMilliseconds()
        if (accountId.isNotEmpty()) requireAfterOpening(accountId, nowMs)
        val base = payable.expense
            ?: payable.item?.toMonthlyExpense(payable.period, nowMs)?.copy(orgId = companyId)
            ?: error("Ese costo fijo ya no existe.")
        val paid = base.copy(
            amount = amount,
            paidFrom = ExpensePaidFrom.GENERAL,
            paidFromAccountId = accountId,
            paidAt = nowMs,
            notes = listOfNotNull(
                base.notes?.takeIf { it.isNotBlank() },
                if (accountId.isEmpty()) "Ya estaba pagado" else "Pagado desde ${_uiState.value.accountName(accountId)}"
            ).joinToString(" · "),
            updatedAt = nowMs
        )
        expenseRepository.addExpense(companyId, paid)
        expenses = expenses.filterNot { it.id == paid.id } + paid
        publish()
        refresh()
    }

    fun deleteMovement(movement: TreasuryMovement) = write("Movimiento borrado") {
        treasuryRepository.deleteMovement(companyId, movement)
    }

    /** Lo anterior a la apertura ya está dentro del saldo inicial: anotarlo no movería nada. */
    private fun requireAfterOpening(accountId: String, date: Long) {
        val account = latestAccounts.firstOrNull { it.id == accountId } ?: error("La cuenta ya no existe.")
        require(date >= account.openingDate) {
            "${_uiState.value.accountName(accountId)} empezó a contar después de esa fecha: eso ya está dentro de su saldo de apertura."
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
        /** Un turno abierto el día anterior puede cerrar después de abrir la tesorería. */
        private const val SESSION_LOOKBACK_MS = 2 * 86_400_000L
        val INCOMING_TYPES = setOf(TreasuryMovementType.OWNER_CONTRIBUTION, TreasuryMovementType.OTHER_IN)

        /** Los "YYYY-MM" entre dos fechas (los gastos se guardan por mes). */
        fun periodsBetween(from: Long, to: Long, tz: TimeZone): List<String> {
            var p = periodOf(from, tz)
            val last = periodOf(to, tz)
            val out = mutableListOf(p)
            while (p < last) { p = nextPeriod(p); out += p }
            return out
        }

        private fun periodOf(millis: Long, tz: TimeZone): String {
            val d = Instant.fromEpochMilliseconds(millis).toLocalDateTime(tz).date
            return "${d.year}-${d.monthNumber.toString().padStart(2, '0')}"
        }

        fun currentPeriod(): String = periodOf(Clock.System.now().toEpochMilliseconds(), TimeZone.currentSystemDefault())
    }
}
