package com.bakery.erp.presentation.employees

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BankAccountRepository
import com.bakery.erp.domain.CreditRepository
import com.bakery.erp.domain.EmployeeRepository
import com.bakery.erp.domain.PayrollRepository
import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.Employee
import com.bakery.erp.model.PayrollLine
import com.bakery.erp.model.PayrollRecord
import com.bakery.erp.model.PayrollRun
import com.bakery.erp.model.TREASURY_CASH_GENERAL
import com.bakery.erp.model.payrollLines
import com.bakery.erp.model.payrollRunRecordId
import com.bakery.erp.model.payrollRunsFor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

data class PayrollRunUiState(
    /** Pagos del mes pasado y de éste, del más viejo al más nuevo. */
    val runs: List<PayrollRun> = emptyList(),
    val selected: PayrollRun? = null,
    /** Lo que falta pagar en [selected], ya con las correcciones del dueño. */
    val lines: List<PayrollLine> = emptyList(),
    /** Lo ya pagado en [selected] (por id de colaborador). */
    val paid: Map<String, PayrollRecord> = emptyMap(),
    /** Cuentas de banco para las transferencias (y por si el efectivo no sale de la caja general). */
    val accounts: List<BankAccount> = emptyList(),
    val isLoading: Boolean = false,
    val isPaying: Boolean = false,
    val error: String? = null,
    val message: String? = null
) {
    val toPay: List<PayrollLine> get() = lines.filter { it.included }
    val cashTotal: Double get() = toPay.filter { !it.byTransfer }.sumOf { it.net }
    val transferTotal: Double get() = toPay.filter { it.byTransfer }.sumOf { it.net }
    val employerIgss: Double get() = toPay.sumOf { it.igssEmployer }
}

/**
 * "Planilla del mes": todos los que cobran en una quincena (o semana) en una sola lista, con su
 * salario y su crédito ya puestos. Pagar escribe la planilla PAGADA de cada uno con id fijo
 * ([payrollRunRecordId]) y de qué cuenta salió; la tesorería la descuenta al leerla.
 */
class PayrollRunViewModel(
    private val employeeRepository: EmployeeRepository,
    private val payrollRepository: PayrollRepository,
    private val creditRepository: CreditRepository,
    private val bankAccountRepository: BankAccountRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PayrollRunUiState())
    val uiState: StateFlow<PayrollRunUiState> = _uiState.asStateFlow()

    private var companyId = ""
    private var employees: List<Employee> = emptyList()
    private val tz get() = TimeZone.currentSystemDefault()

    fun start(companyId: String) {
        if (companyId.isEmpty()) return
        this.companyId = companyId
        val today = Clock.System.now().toLocalDateTime(tz).date
        val lastMonth = today.minus(DatePeriod(months = 1))
        val runs = payrollRunsFor(lastMonth.year, lastMonth.monthNumber) + payrollRunsFor(today.year, today.monthNumber)
        // Abre en el pago que toca: el primero que termina hoy o después.
        val current = runs.firstOrNull { it.end >= today } ?: runs.last()
        _uiState.update { it.copy(runs = runs) }
        viewModelScope.launch {
            runCatching { bankAccountRepository.getBankAccounts(companyId) }
                .onSuccess { list -> _uiState.update { it.copy(accounts = list.filter { a -> a.active }) } }
        }
        select(current)
    }

    fun select(run: PayrollRun) {
        _uiState.update { it.copy(selected = run, isLoading = true, error = null) }
        viewModelScope.launch {
            runCatching { load(run) }
                .onSuccess { (lines, paid) ->
                    if (_uiState.value.selected == run) _uiState.update { it.copy(lines = lines, paid = paid, isLoading = false) }
                }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.message ?: "No se pudo leer la planilla") } }
        }
    }

    private suspend fun load(run: PayrollRun): Pair<List<PayrollLine>, Map<String, PayrollRecord>> = coroutineScope {
        employees = employeeRepository.getEmployees(companyId, setOf(EmployeeRepository.PrivatePart.PAY))
        val balances = runCatching { creditRepository.getAccounts(companyId) }.getOrElse { emptyList() }
            .filter { it.employeeId.isNotEmpty() }
            .associate { it.employeeId to it.balance }
        val candidates = payrollLines(run, employees, balances)
        val paid = candidates.map { l ->
            async { l.employee.id to payrollRepository.getPayrollRecord(companyId, l.employee.id, payrollRunRecordId(run, l.employee.id)) }
        }.awaitAll().mapNotNull { (id, r) -> r?.let { id to it } }.toMap()
        candidates.filter { it.employee.id !in paid } to paid
    }

    fun updateLine(employeeId: String, change: (PayrollLine) -> PayrollLine) {
        _uiState.update { s -> s.copy(lines = s.lines.map { if (it.employee.id == employeeId) change(it) else it }) }
    }

    /**
     * Paga lo marcado: lo de efectivo sale de [cashSourceId] (la caja general, o una cuenta) y lo de
     * transferencia de [transferAccountId]. Uno por uno: si se corta a medias, lo pagado queda
     * pagado y al volver solo aparece lo que faltó.
     */
    fun pay(cashSourceId: String, transferAccountId: String) {
        val s = _uiState.value
        val run = s.selected ?: return
        if (s.isPaying) return
        val lines = s.toPay
        if (lines.isEmpty()) return
        if (lines.any { it.byTransfer } && transferAccountId.isEmpty()) {
            _uiState.update { it.copy(error = "Elige de qué cuenta salen las transferencias.") }; return
        }
        if (lines.any { it.net < 0 }) {
            _uiState.update { it.copy(error = "Hay un neto negativo: baja el descuento de créditos.") }; return
        }
        _uiState.update { it.copy(isPaying = true, error = null) }
        viewModelScope.launch {
            var done = 0
            runCatching {
                val now = Clock.System.now().toEpochMilliseconds()
                lines.forEach { l ->
                    val from = if (l.byTransfer) transferAccountId else cashSourceId.ifEmpty { TREASURY_CASH_GENERAL }
                    val saved = payrollRepository.savePayroll(companyId, l.employee.id, l.toRecord(run, tz, now, from))
                    syncPayrollCreditDeduction(creditRepository, companyId, l.employee.id, saved) { l.employee }
                    done++
                }
            }.onSuccess {
                _uiState.update { it.copy(isPaying = false, message = "Planilla pagada: $done colaboradores.") }
            }.onFailure { e ->
                _uiState.update { it.copy(isPaying = false, error = "Se pagaron $done; falló el resto: ${e.message ?: "sin conexión"}") }
            }
            select(run)
        }
    }

    fun clearMessages() = _uiState.update { it.copy(error = null, message = null) }

    companion object {
        fun today(): LocalDate = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    }
}
