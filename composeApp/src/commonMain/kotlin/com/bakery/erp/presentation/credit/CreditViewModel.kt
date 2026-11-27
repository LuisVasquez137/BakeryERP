package com.bakery.erp.presentation.credit

import kotlinx.coroutines.flow.first
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.CreditRepository
import com.bakery.erp.domain.EmployeeRepository
import com.bakery.erp.model.CreditAccount
import com.bakery.erp.model.CreditAccountType
import com.bakery.erp.model.CreditMovement
import com.bakery.erp.model.CreditMovementType
import com.bakery.erp.model.EmployeeStatus
import com.bakery.erp.model.User
import com.bakery.erp.model.employeeCreditAccountId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CreditUiState(
    val accounts: List<CreditAccount> = emptyList(),
    /** Caja general y bancos: a dónde entra un pago cobrado por administración. Vacío = sin acceso. */
    val moneyAccounts: List<com.bakery.erp.model.MoneyAccount> = emptyList(),
    /** Cuenta de colaborador → sucursal donde trabaja (de su ficha). La caja filtra con esto. */
    val employeeBranchByAccountId: Map<String, String> = emptyMap(),
    val selected: CreditAccount? = null,
    /** Estado de cuenta de [selected], del más nuevo al más viejo. */
    val movements: List<CreditMovement> = emptyList(),
    val isLoading: Boolean = false,
    val isDetailLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    /**
     * "Mi cuenta": de qué colaborador es la cuenta que se cargó para quien está usando la app.
     * "" = todavía no se sabe; [MY_ACCOUNT_NO_PROFILE] = esa persona no tiene ficha.
     */
    val myEmployeeId: String = ""
)

const val MY_ACCOUNT_NO_PROFILE = "-"

/**
 * Módulo de créditos: cuentas, personas autorizadas y lo que se registra fuera de una caja
 * (pagos por transferencia, saldo anterior del cuaderno, adelantos de caja general).
 *
 * Lo que pasa EN una caja —vender a crédito, cobrar un abono, dar un adelanto desde la
 * gaveta— lo hace `POSViewModel`, que es quien conoce la sesión abierta. Este ViewModel lo
 * usa además el POS para buscar cuentas.
 */
class CreditViewModel(
    private val creditRepository: CreditRepository,
    private val employeeRepository: EmployeeRepository,
    /** Para que un pago cobrado por administración entre a caja general o a un banco. */
    private val treasuryRepository: com.bakery.erp.domain.TreasuryRepository? = null
) : ViewModel() {

    /** Lee la caja general y los bancos (si quien mira puede); sin permiso queda vacío. */
    fun loadMoneyAccounts(companyId: String) {
        val repo = treasuryRepository ?: return
        viewModelScope.launch {
            val list = runCatching { repo.observeAccounts(companyId).first() }.getOrElse { emptyList() }
                .filter { it.active }
                .sortedWith(compareBy({ if (it.kind == com.bakery.erp.model.MoneyAccountKind.CASH) 0 else 1 }, { it.sortOrder }))
            _uiState.update { it.copy(moneyAccounts = list) }
        }
    }

    private val _uiState = MutableStateFlow(CreditUiState())
    val uiState: StateFlow<CreditUiState> = _uiState.asStateFlow()

    /**
     * Cuentas de clientes e instituciones + una por colaborador activo. Las de colaborador se
     * crean acá la primera vez: salen de Colaboradores y nadie tiene que darlas de alta.
     */
    fun load(companyId: String) {
        viewModelScope.launch {
            var branches = emptyMap<String, String>()
            _uiState.update { it.copy(isLoading = true, error = null) }
            runCatching {
                val accounts = creditRepository.getAccounts(companyId).associateBy { it.id }.toMutableMap()
                val employees = employeeRepository.getEmployees(companyId)
                    .filter { it.active && it.status != EmployeeStatus.FIRED && it.status != EmployeeStatus.RESIGNED }
                branches = employees.associate { employeeCreditAccountId(it.id) to it.branchId }
                employees.forEach { emp ->
                    val existing = accounts[employeeCreditAccountId(emp.id)]
                    if (existing == null || existing.name != emp.name) {
                        accounts[employeeCreditAccountId(emp.id)] =
                            creditRepository.ensureEmployeeAccount(companyId, emp)
                    }
                }
                // Cuentas con saldo de antes de que existiera el cálculo de antigüedad: se
                // rehacen una vez, si no el reporte las mostraría sin antigüedad.
                accounts.values.filter { it.balance > 0.005 && it.openChargeDates.isEmpty() }.forEach { acc ->
                    creditRepository.recalculate(companyId, acc.id)
                    creditRepository.getAccount(companyId, acc.id)?.let { accounts[acc.id] = it }
                }
                accounts.values.sortedBy { it.name.lowercase() }
            }.onSuccess { list ->
                _uiState.update { st ->
                    st.copy(
                        isLoading = false,
                        accounts = list,
                        employeeBranchByAccountId = branches,
                        selected = st.selected?.let { sel -> list.firstOrNull { it.id == sel.id } ?: sel }
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.message) } }
        }
    }

    fun loadAccount(companyId: String, accountId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isDetailLoading = true, error = null) }
            runCatching {
                creditRepository.getAccount(companyId, accountId) to
                    creditRepository.getMovements(companyId, accountId)
            }.onSuccess { (account, movements) ->
                _uiState.update {
                    it.copy(isDetailLoading = false, selected = account, movements = movements,
                        accounts = if (account == null) it.accounts
                                   else it.accounts.map { a -> if (a.id == account.id) account else a })
                }
            }.onFailure { e -> _uiState.update { it.copy(isDetailLoading = false, error = e.message) } }
        }
    }

    /** Abre la cuenta del colaborador (creándola si hace falta) — la usa su ficha. */
    fun loadEmployeeAccount(companyId: String, employeeId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isDetailLoading = true, error = null) }
            runCatching {
                val employee = employeeRepository.getEmployee(companyId, employeeId)
                    ?: throw IllegalStateException("Colaborador no encontrado")
                val account = creditRepository.ensureEmployeeAccount(companyId, employee)
                account to creditRepository.getMovements(companyId, account.id)
            }.onSuccess { (account, movements) ->
                _uiState.update { it.copy(isDetailLoading = false, selected = account, movements = movements) }
            }.onFailure { e -> _uiState.update { it.copy(isDetailLoading = false, error = e.message) } }
        }
    }

    /**
     * "Mi cuenta" (nov 2026): cada colaborador ve SOLO lo que debe él. Quién es sale de con
     * quién entró: la persona identificada con PIN en un equipo de sucursal, o la ficha ligada
     * a su usuario. Nunca se recibe un id de afuera: así nadie abre la cuenta de otro.
     */
    fun loadMyAccount(companyId: String, user: User) {
        viewModelScope.launch {
            _uiState.update { it.copy(isDetailLoading = true, error = null, myEmployeeId = "") }
            runCatching {
                val employee = if (user.operatorEmployeeId.isNotBlank())
                    employeeRepository.getEmployee(companyId, user.operatorEmployeeId)
                else employeeRepository.getEmployees(companyId).firstOrNull { it.userId == user.id }
                employee?.let { emp ->
                    val account = creditRepository.ensureEmployeeAccount(companyId, emp)
                    Triple(emp.id, account, creditRepository.getMovements(companyId, account.id))
                }
            }.onSuccess { found ->
                _uiState.update {
                    if (found == null) it.copy(isDetailLoading = false, myEmployeeId = MY_ACCOUNT_NO_PROFILE)
                    else it.copy(isDetailLoading = false, myEmployeeId = found.first, selected = found.second,
                        movements = found.third)
                }
            }.onFailure { e -> _uiState.update { it.copy(isDetailLoading = false, error = e.message) } }
        }
    }

    fun clearSelected() { _uiState.update { it.copy(selected = null, movements = emptyList()) } }

    fun saveAccount(companyId: String, account: CreditAccount) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            runCatching { creditRepository.saveAccount(companyId, account) }
                .onSuccess { saved ->
                    _uiState.update { st ->
                        st.copy(
                            isSaving = false,
                            isSaved = true,
                            selected = saved,
                            accounts = (st.accounts.filterNot { it.id == saved.id } + saved)
                                .sortedBy { it.name.lowercase() }
                        )
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(isSaving = false, error = e.message) } }
        }
    }

    /**
     * Pago registrado fuera de una caja: una transferencia al banco, un cheque, o efectivo que
     * recibió administración. No toca ninguna gaveta — para eso está "Cobrar crédito" en el POS.
     */
    fun registerPayment(
        companyId: String, account: CreditAccount, amount: Double, method: String,
        note: String, user: User,
        /** Caja general o banco donde entra el dinero; null = no entra a ninguna (ya se anotó). */
        moneyAccount: com.bakery.erp.model.MoneyAccount? = null
    ) = write(companyId, account, CreditMovement(
        accountId = account.id,
        accountName = account.name,
        type = CreditMovementType.PAYMENT,
        amount = -amount,
        method = method,
        description = note.ifBlank { "Pago registrado por administración" } +
            (moneyAccount?.let { " · entró a ${it.name}" } ?: ""),
        createdByUserId = user.id,
        createdByUserName = user.displayName,
        createdByEmployeeId = user.operatorEmployeeId
    ), "Pago registrado" + (moneyAccount?.let { " · entró a ${it.name}" } ?: "")) { saved ->
        val repo = treasuryRepository ?: return@write
        if (moneyAccount == null) return@write
        // Mismo id que el pago: un reintento reescribe el mismo ingreso.
        repo.addMovements(companyId, listOf(com.bakery.erp.model.TreasuryMovement(
            id = "cobro_${saved.id}",
            accountId = moneyAccount.id,
            amount = amount,
            date = kotlin.time.Clock.System.now().toEpochMilliseconds(),
            type = com.bakery.erp.model.TreasuryMovementType.CREDIT_COLLECTION,
            description = "Pago de ${account.name}" + note.ifBlank { null }?.let { " · $it" }.orEmpty(),
            createdByUserId = user.id,
            createdByUserName = user.displayName
        )))
    }

    /**
     * Ajuste con signo: positivo aumenta la deuda (el saldo que traía del cuaderno), negativo
     * la baja (una corrección, una condonación). La razón es obligatoria: es lo único que
     * explica el renglón en el estado de cuenta.
     */
    fun registerAdjustment(
        companyId: String, account: CreditAccount, signedAmount: Double, reason: String, user: User
    ) = write(companyId, account, CreditMovement(
        accountId = account.id,
        accountName = account.name,
        type = CreditMovementType.ADJUSTMENT,
        amount = signedAmount,
        description = reason,
        createdByUserId = user.id,
        createdByUserName = user.displayName,
        createdByEmployeeId = user.operatorEmployeeId
    ), "Ajuste registrado")

    /** Adelanto entregado por administración, de caja general (no de una gaveta del POS). */
    fun registerAdvance(
        companyId: String, account: CreditAccount, amount: Double, note: String, user: User
    ) = write(companyId, account, CreditMovement(
        accountId = account.id,
        accountName = account.name,
        type = CreditMovementType.ADVANCE,
        amount = amount,
        description = note.ifBlank { "Adelanto de caja general" },
        personName = account.name,
        createdByUserId = user.id,
        createdByUserName = user.displayName,
        createdByEmployeeId = user.operatorEmployeeId
    ), "Adelanto registrado")

    /**
     * Faltante, multa o vale que se le apunta a un colaborador fuera del cierre de una caja.
     * Es un cargo: sube lo que debe y la planilla lo descuenta con el resto del saldo. El
     * motivo es obligatorio, porque es lo que el colaborador lee en "Mi cuenta".
     */
    fun registerEmployeeCharge(
        companyId: String, account: CreditAccount, type: String, amount: Double, reason: String, user: User
    ) {
        require(type in CreditMovementType.employeeChargeTypes) { "Tipo de cargo no válido: $type" }
        write(companyId, account, CreditMovement(
            accountId = account.id,
            accountName = account.name,
            type = type,
            amount = amount,
            description = reason,
            personName = account.name,
            createdByUserId = user.id,
            createdByUserName = user.displayName,
            createdByEmployeeId = user.operatorEmployeeId
        ), "${CreditMovementType.label(type)} apuntado a ${account.name}")
    }

    private fun write(
        companyId: String, account: CreditAccount, movement: CreditMovement, okMessage: String,
        after: suspend (CreditMovement) -> Unit = {}
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            runCatching {
                val saved = creditRepository.addMovement(companyId, movement)
                after(saved)
                creditRepository.getAccount(companyId, account.id) to
                    creditRepository.getMovements(companyId, account.id)
            }.onSuccess { (fresh, movements) ->
                _uiState.update { st ->
                    st.copy(
                        isSaving = false,
                        message = okMessage,
                        selected = fresh ?: st.selected,
                        movements = movements,
                        accounts = if (fresh == null) st.accounts
                                   else st.accounts.map { if (it.id == fresh.id) fresh else it }
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isSaving = false, error = e.message) } }
        }
    }

    fun clearSaved() { _uiState.update { it.copy(isSaved = false) } }
    fun clearError() { _uiState.update { it.copy(error = null) } }
    fun clearMessage() { _uiState.update { it.copy(message = null) } }

    companion object {
        /** Tipos que se crean a mano; el de colaborador sale solo de Colaboradores. */
        val MANUAL_TYPES = listOf(CreditAccountType.PERSON, CreditAccountType.ORGANIZATION)
    }
}
