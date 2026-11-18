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
import com.bakery.erp.model.VACATION_DAYS_PER_YEAR
import com.bakery.erp.model.BenefitKind
import com.bakery.erp.model.BenefitLine
import com.bakery.erp.model.BenefitPeriod
import com.bakery.erp.model.PayrollSettings
import com.bakery.erp.model.benefitLines
import com.bakery.erp.model.benefitPeriod
import com.bakery.erp.model.toRecord
import com.bakery.erp.model.VacationYear
import com.bakery.erp.model.dailySalary
import com.bakery.erp.model.hireLocalDate
import com.bakery.erp.model.lastCompletedVacationYear
import com.bakery.erp.model.nextVacationDue
import com.bakery.erp.model.vacationRecord
import com.bakery.erp.model.vacationRecordId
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
import kotlinx.datetime.atStartOfDayIn
import com.bakery.erp.model.EmployeeStatus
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
    /** Pestaña Vacaciones: una fila por colaborador activo con salario. */
    val showVacations: Boolean = false,
    val vacations: List<VacationRow> = emptyList(),
    val isVacationsLoading: Boolean = false,
    /** Pestaña Aguinaldo / Bono 14 (null = otra pestaña). */
    val benefit: BenefitKind? = null,
    val benefitPeriod: BenefitPeriod? = null,
    val benefitLines: List<BenefitLine> = emptyList(),
    val benefitPaid: List<PayrollRecord> = emptyList(),
    /** Lo que diría la ley para los ya pagados (para el total de la diferencia). */
    val benefitPaidLegal: Double = 0.0,
    val isBenefitLoading: Boolean = false,
    val settings: PayrollSettings = PayrollSettings(),
    val error: String? = null,
    val message: String? = null
) {
    val toPay: List<PayrollLine> get() = lines.filter { it.included }
    val cashTotal: Double get() = toPay.filter { !it.byTransfer }.sumOf { it.net }
    val transferTotal: Double get() = toPay.filter { it.byTransfer }.sumOf { it.net }
    val employerIgss: Double get() = toPay.sumOf { it.igssEmployer }
    val benefitToPay: List<BenefitLine> get() = benefitLines.filter { it.included }
    val benefitCash: Double get() = benefitToPay.filter { !it.byTransfer }.sumOf { it.amount }
    val benefitTransfer: Double get() = benefitToPay.filter { it.byTransfer }.sumOf { it.amount }
    /** Toda la lista, pagados y no: lo acordado, lo de ley y la diferencia. */
    val benefitAgreedTotal: Double get() = benefitLines.sumOf { it.amount } + benefitPaid.sumOf { it.totalGross }
    val benefitLegalTotal: Double get() = benefitLines.sumOf { it.legal } + benefitPaidLegal
}

/**
 * Las vacaciones de una persona: [year] es el último año cumplido (el que toca resolver) y
 * [record] cómo se resolvió (null = pendiente). Sin fecha de ingreso, [hire] es null.
 */
data class VacationRow(
    val employee: Employee,
    val hire: LocalDate?,
    val year: VacationYear?,
    val record: PayrollRecord?,
    val nextDue: LocalDate?
) {
    val isPending: Boolean get() = year != null && record == null
    /** 15 días a su salario de un día. */
    val proposed: Double get() = kotlin.math.round(VACATION_DAYS_PER_YEAR * employee.dailySalary() * 100) / 100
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
        // El ViewModel vive toda la sesión: al volver (p. ej. de la ficha) la lista se relee.
        if (_uiState.value.showVacations) loadVacations()
        _uiState.value.benefit?.let { loadBenefit(it) }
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
        candidates.filter { it.employee.id !in paid }.map { it.copy(included = false) } to paid
    }

    fun updateLine(employeeId: String, change: (PayrollLine) -> PayrollLine) {
        _uiState.update { s -> s.copy(lines = s.lines.map { if (it.employee.id == employeeId) change(it) else it }) }
    }

    /**
     * Paga lo marcado: lo de efectivo sale de [cashSourceId] (la caja general, o una cuenta) y lo de
     * transferencia de [transferAccountId]. Uno por uno: si se corta a medias, lo pagado queda
     * pagado y al volver solo aparece lo que faltó.
     */
    fun pay(cashSourceId: String, transferAccountId: String, onlyEmployeeId: String? = null) {
        val s = _uiState.value
        val run = s.selected ?: return
        if (s.isPaying) return
        // Una persona (su botón "Pagar") o las marcadas.
        val lines = onlyEmployeeId?.let { id -> s.lines.filter { it.employee.id == id } } ?: s.toPay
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
                val who = if (onlyEmployeeId != null) lines.first().employee.name else "$done colaboradores"
                _uiState.update { it.copy(isPaying = false, message = "Planilla pagada: $who.") }
            }.onFailure { e ->
                _uiState.update { it.copy(isPaying = false, error = "Se pagaron $done; falló el resto: ${e.message ?: "sin conexión"}") }
            }
            select(run)
        }
    }

    // ── Vacaciones ───────────────────────────────────────────────────────────

    fun showVacations(show: Boolean) {
        _uiState.update { it.copy(showVacations = show, benefit = null) }
        if (show) loadVacations()
    }

    // ── Aguinaldo y Bono 14 ──────────────────────────────────────────────────

    fun showBenefit(kind: BenefitKind?) {
        _uiState.update { it.copy(benefit = kind, showVacations = false) }
        kind?.let { loadBenefit(it) }
    }

    private fun loadBenefit(kind: BenefitKind) {
        if (companyId.isEmpty()) return
        val period = benefitPeriod(kind, today())
        _uiState.update { it.copy(isBenefitLoading = true, benefitPeriod = period) }
        viewModelScope.launch {
            runCatching {
                val settings = employeeRepository.getPayrollSettings(companyId)
                employees = employeeRepository.getEmployees(companyId, setOf(EmployeeRepository.PrivatePart.PAY))
                val all = benefitLines(kind, period, employees, settings, tz)
                val paid = coroutineScope {
                    all.map { l -> async { payrollRepository.getPayrollRecord(companyId, l.employee.id, period.recordId) } }
                        .awaitAll()
                }.filterNotNull()
                val paidIds = paid.map { it.employeeId }.toSet()
                val legalPaid = all.filter { it.employee.id in paidIds }.sumOf { it.legal }
                Triple(settings, all.filter { it.employee.id !in paidIds }.map { it.copy(included = false) }, paid) to legalPaid
            }.onSuccess { (t, legalPaid) ->
                if (_uiState.value.benefit != kind) return@onSuccess
                _uiState.update { it.copy(settings = t.first, benefitLines = t.second,
                    benefitPaid = t.third.sortedBy { r -> r.employeeName.lowercase() },
                    benefitPaidLegal = legalPaid, isBenefitLoading = false) }
            }.onFailure { e ->
                _uiState.update { it.copy(isBenefitLoading = false, error = e.message ?: "No se pudo leer la planilla") }
            }
        }
    }

    fun updateBenefitLine(employeeId: String, change: (BenefitLine) -> BenefitLine) {
        _uiState.update { s -> s.copy(benefitLines = s.benefitLines.map { if (it.employee.id == employeeId) change(it) else it }) }
    }

    fun saveSettings(settings: PayrollSettings) {
        viewModelScope.launch {
            runCatching { employeeRepository.savePayrollSettings(companyId, settings) }
                .onSuccess {
                    _uiState.update { it.copy(settings = settings, message = "Datos de planilla guardados.") }
                    _uiState.value.benefit?.let { loadBenefit(it) }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.message ?: "No se pudo guardar") } }
        }
    }

    /** Uno por uno con id fijo por año: un corte deja lo pagado pagado; un reintento no duplica. */
    fun payBenefit(cashSourceId: String, transferAccountId: String, onlyEmployeeId: String? = null) {
        val s = _uiState.value
        val kind = s.benefit ?: return
        val period = s.benefitPeriod ?: return
        if (s.isPaying) return
        val lines = (onlyEmployeeId?.let { id -> s.benefitLines.filter { it.employee.id == id } } ?: s.benefitToPay)
            .filter { it.amount > 0 }
        if (lines.isEmpty()) return
        if (lines.any { it.byTransfer } && transferAccountId.isEmpty()) {
            _uiState.update { it.copy(error = "Elige de qué cuenta salen las transferencias.") }; return
        }
        _uiState.update { it.copy(isPaying = true, error = null) }
        viewModelScope.launch {
            var done = 0
            runCatching {
                val now = Clock.System.now().toEpochMilliseconds()
                lines.forEach { l ->
                    val from = if (l.byTransfer) transferAccountId else cashSourceId.ifEmpty { TREASURY_CASH_GENERAL }
                    payrollRepository.savePayroll(companyId, l.employee.id, l.toRecord(period, now, from, tz))
                    done++
                }
            }.onSuccess {
                val who = if (onlyEmployeeId != null) lines.first().employee.name else "$done colaboradores"
                _uiState.update { it.copy(isPaying = false, message = "${kind.label} pagado: $who.") }
            }.onFailure { e ->
                _uiState.update { it.copy(isPaying = false, error = "Se pagaron $done; falló el resto: ${e.message ?: "sin conexión"}") }
            }
            loadBenefit(kind)
        }
    }

    fun loadVacations() {
        if (companyId.isEmpty()) return
        _uiState.update { it.copy(isVacationsLoading = true) }
        viewModelScope.launch {
            runCatching {
                // Siempre fresco: la fecha de ingreso también se edita en la ficha.
                employees = employeeRepository.getEmployees(companyId, setOf(EmployeeRepository.PrivatePart.PAY))
                val today = today()
                coroutineScope {
                    employees
                        .filter { it.active && it.status != EmployeeStatus.FIRED && it.status != EmployeeStatus.RESIGNED && it.baseSalary > 0 && it.receivesBenefits }
                        .map { e ->
                            async {
                                val year = e.lastCompletedVacationYear(today, tz)
                                val record = year?.let { payrollRepository.getPayrollRecord(companyId, e.id, vacationRecordId(it)) }
                                VacationRow(e, e.hireLocalDate(tz), year, record, e.nextVacationDue(today, tz))
                            }
                        }.awaitAll()
                }
            }.onSuccess { rows ->
                // Primero lo pendiente, luego sin fecha, luego lo resuelto / lo que todavía no toca.
                val sorted = rows.sortedWith(compareBy<VacationRow>(
                    { if (it.isPending) 0 else if (it.hire == null) 1 else 2 },
                    { it.employee.name.lowercase() }
                ))
                _uiState.update { it.copy(vacations = sorted, isVacationsLoading = false) }
            }.onFailure { e ->
                _uiState.update { it.copy(isVacationsLoading = false, error = e.message ?: "No se pudieron leer las vacaciones") }
            }
        }
    }

    fun setHireDate(employeeId: String, date: LocalDate) {
        viewModelScope.launch {
            runCatching {
                val millis = com.bakery.erp.model.hireDateMillis(date)
                employeeRepository.updateHireDate(companyId, employeeId, millis)
                employees = employees.map { if (it.id == employeeId) it.copy(hireDate = millis) else it }
            }.onSuccess { loadVacations() }
                .onFailure { e -> _uiState.update { it.copy(error = e.message ?: "No se pudo guardar la fecha") } }
        }
    }

    /**
     * Cierra el año de vacaciones de [row]. [amount] > 0: se le pagan porque no descansa (sale de
     * [accountId]). [amount] = 0: las gozó; su salario de esos días va en la planilla normal.
     */
    fun resolveVacation(
        row: VacationRow, days: Double, amount: Double, accountId: String, byTransfer: Boolean,
        paidBeforeOn: LocalDate? = null
    ) {
        val year = row.year ?: return
        if (_uiState.value.isPaying) return
        val alreadyPaid = paidBeforeOn != null
        if (amount > 0 && !alreadyPaid && accountId.isEmpty()) {
            _uiState.update { it.copy(error = "Elige de qué cuenta sale el pago.") }; return
        }
        _uiState.update { it.copy(isPaying = true, error = null) }
        viewModelScope.launch {
            runCatching {
                // Ya pagadas: la fecha del pago real, para que el costo caiga en ese mes.
                val paidAt = paidBeforeOn?.atStartOfDayIn(tz)?.toEpochMilliseconds()
                    ?: Clock.System.now().toEpochMilliseconds()
                payrollRepository.savePayroll(companyId, row.employee.id,
                    vacationRecord(row.employee, year, days, amount, paidAt, accountId, byTransfer, tz, alreadyPaid))
            }.onSuccess {
                _uiState.update { it.copy(isPaying = false,
                    message = when {
                        amount > 0 && alreadyPaid -> "Anotado: vacaciones ya pagadas a ${row.employee.name}."
                        amount > 0 -> "Vacaciones pagadas a ${row.employee.name}."
                        else -> "Vacaciones gozadas anotadas."
                    }) }
                loadVacations()
            }.onFailure { e ->
                _uiState.update { it.copy(isPaying = false, error = e.message ?: "No se pudo guardar (¿sin conexión?)") }
            }
        }
    }

    fun clearMessages() = _uiState.update { it.copy(error = null, message = null) }

    companion object {
        fun today(): LocalDate = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    }
}
