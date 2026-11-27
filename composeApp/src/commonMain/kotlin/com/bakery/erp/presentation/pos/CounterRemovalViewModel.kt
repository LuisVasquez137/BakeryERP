package com.bakery.erp.presentation.pos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.CounterRemovalPhotoUploader
import com.bakery.erp.domain.CounterRemovalRepository
import com.bakery.erp.domain.EmployeeAccessRepository
import com.bakery.erp.domain.EmployeeRepository
import com.bakery.erp.domain.NotificationRepository
import com.bakery.erp.model.AppNotification
import com.bakery.erp.model.CashSession
import com.bakery.erp.model.CounterRemoval
import com.bakery.erp.model.CounterRemovalKind
import com.bakery.erp.model.Employee
import com.bakery.erp.model.EmployeePinStatus
import com.bakery.erp.model.EmployeeStatus
import com.bakery.erp.model.NotificationTarget
import com.bakery.erp.model.NotificationType
import com.bakery.erp.model.Permission
import com.bakery.erp.model.ResponsibleConfirmation
import com.bakery.erp.model.User
import com.bakery.erp.model.canAccessBranch
import com.bakery.erp.model.counterRemovalError
import com.bakery.erp.model.hasPermission
import com.bakery.erp.model.courtesyUsedOn
import com.bakery.erp.model.staffBreadUsedOn
import com.bakery.erp.util.fmtMoney
import com.bakery.erp.util.fmtTrim
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

data class CounterRemovalUiState(
    /** Colaboradores activos, los de la sucursal primero: a quién se le cayó. */
    val employees: List<Employee> = emptyList(),
    /** Cuota diaria de la sucursal, leída fresca al abrir (el dueño la puede haber cambiado). */
    val courtesyQuota: Double = 0.0,
    val courtesyUsedToday: Double = 0.0,
    /** Panes de colaborador por persona al día en esta sucursal (0 = no se da). */
    val staffBreadLimit: Double = 0.0,
    /** employeeId → panes de colaborador que ya tomó hoy, en cualquier sucursal. */
    val staffBreadToday: Map<String, Double> = emptyMap(),
    /**
     * La sucursal produce y tiene asignados estos productos: con uno de área Pachería es la planta
     * de los paches y se ofrece "Para paches".
     */
    val producingAssignedIds: Set<String> = emptySet(),
    val isPreparing: Boolean = false,
    val isBusy: Boolean = false,
    val error: String? = null,
    /** Registro guardado bien: cierra el diálogo y va al snackbar. */
    val notice: String? = null,
    /** Lista de la pantalla de salidas (sucursal + rango). */
    val list: List<CounterRemoval> = emptyList(),
    val isListLoading: Boolean = false,
    /** Salidas del turno, para el cierre de caja. */
    val sessionRemovals: List<CounterRemoval> = emptyList(),
    /** Sucursales que venden y el usuario puede ver (filtro de la lista). */
    val branches: List<com.bakery.erp.model.Branch> = emptyList()
)

/**
 * "Sacar del mostrador" (merma, accidente, regalo) y la pantalla que las lista. Ver
 * `model/CounterRemoval.kt` para el porqué de cada control.
 */
class CounterRemovalViewModel(
    private val repository: CounterRemovalRepository,
    private val photoUploader: CounterRemovalPhotoUploader,
    private val employeeRepository: EmployeeRepository,
    private val employeeAccessRepository: EmployeeAccessRepository,
    private val notificationRepository: NotificationRepository,
    private val branchRepository: BranchRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CounterRemovalUiState())
    val uiState: StateFlow<CounterRemovalUiState> = _uiState.asStateFlow()

    /** Al abrir el diálogo: colaboradores, cuota de la sucursal y lo regalado hoy. */
    fun prepare(companyId: String, branchId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isPreparing = true, error = null) }
            runCatching {
                val employees = employeeRepository.getEmployees(companyId)
                    .filter { it.active && it.status == EmployeeStatus.ACTIVE }
                    .sortedWith(compareBy<Employee> { it.branchId != branchId }.thenBy { it.name.lowercase() })
                employees to dayState(companyId, branchId)
            }.onSuccess { (employees, day) ->
                _uiState.update {
                    it.copy(
                        isPreparing = false, employees = employees,
                        courtesyQuota = day.courtesyQuota, courtesyUsedToday = day.courtesyUsed,
                        staffBreadLimit = day.staffBreadLimit, staffBreadToday = day.staffBreadToday,
                        producingAssignedIds = day.producingAssignedIds
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isPreparing = false, error = e.message) } }
        }
    }

    private data class DayState(
        val courtesyQuota: Double,
        val courtesyUsed: Double,
        val staffBreadLimit: Double,
        val staffBreadToday: Map<String, Double>,
        val producingAssignedIds: Set<String>
    )

    /**
     * Cuota y tope de la sucursal, y lo usado hoy. Las salidas se leen de TODAS las sucursales:
     * el pan de colaborador es por persona y se puede tomar en otra tienda.
     */
    private suspend fun dayState(companyId: String, branchId: String): DayState {
        val branch = branchRepository.getBranch(companyId, branchId)
        val now = Clock.System.now()
        val tz = TimeZone.currentSystemDefault()
        val startOfDay = now.toLocalDateTime(tz).date.atStartOfDayIn(tz).toEpochMilliseconds()
        val today = repository.getInRange(companyId, "", startOfDay, now.toEpochMilliseconds() + 60_000)
        val nowMs = now.toEpochMilliseconds()
        return DayState(
            courtesyQuota = branch?.dailyCourtesyQuota ?: 0.0,
            courtesyUsed = courtesyUsedOn(today, branchId, nowMs, tz),
            staffBreadLimit = branch?.dailyStaffBreadUnits ?: 0.0,
            staffBreadToday = today.filter { it.isStaffBread }.map { it.responsibleEmployeeId }.distinct()
                .associateWith { staffBreadUsedOn(today, it, nowMs, tz) },
            producingAssignedIds = branch
                ?.takeIf { it.active && com.bakery.erp.model.BranchCapability.CAN_PRODUCE in it.capabilities }
                ?.assignedProductIds?.toSet().orEmpty()
        )
    }

    /**
     * Registra la salida. [draft] trae tipo, líneas (con costo y precio ya resueltos), nota y
     * responsable; aquí se completa caja, sucursal y quién la registra.
     *
     * [responsiblePin]: el PIN de la responsable cuando no es quien está en la caja.
     */
    fun register(
        companyId: String,
        session: CashSession,
        draft: CounterRemoval,
        photo: ByteArray?,
        responsiblePin: String,
        currentUser: User
    ) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching {
                // Cuota y tope releídos justo antes: dos cajas a la vez no deben pasarlos.
                val day = if (draft.kind == CounterRemovalKind.COURTESY || draft.isStaffBread)
                    dayState(companyId, session.branchId) else null
                counterRemovalError(
                    draft, photo != null,
                    day?.courtesyQuota ?: 0.0, day?.courtesyUsed ?: 0.0,
                    day?.staffBreadLimit ?: 0.0, day?.staffBreadToday?.get(draft.responsibleEmployeeId) ?: 0.0
                )?.let { throw IllegalStateException(it) }
                if (draft.kind == CounterRemovalKind.TASTING && !currentUser.hasPermission(Permission.GIVE_TASTING_SAMPLES))
                    throw IllegalStateException("Para sacar degustación hace falta el permiso que da el dueño")


                var responsible: Employee? = null
                var confirmation = ""
                if (draft.isStaffBread) {
                    // Sin PIN: todas tienen derecho y no todas tienen PIN. Basta saber a nombre de quién.
                    val r = _uiState.value.employees.firstOrNull { it.id == draft.responsibleEmployeeId }
                        ?: employeeRepository.getEmployee(companyId, draft.responsibleEmployeeId)
                        ?: throw IllegalStateException("No se encontró a la colaboradora")
                    responsible = r
                    confirmation = if (r.id == selfEmployeeId(currentUser)) ResponsibleConfirmation.SELF else ""
                }
                if (draft.kind == CounterRemovalKind.ACCIDENT) {
                    val r = _uiState.value.employees.firstOrNull { it.id == draft.responsibleEmployeeId }
                        ?: employeeRepository.getEmployee(companyId, draft.responsibleEmployeeId)
                        ?: throw IllegalStateException("No se encontró a la colaboradora")
                    responsible = r
                    confirmation = when {
                        r.id == selfEmployeeId(currentUser) -> ResponsibleConfirmation.SELF
                        r.pinStatus == EmployeePinStatus.NONE -> ResponsibleConfirmation.NONE
                        responsiblePin.isBlank() -> throw IllegalStateException("${r.name} tiene que poner su PIN")
                        else -> {
                            // Lanza con el mensaje del servidor si el PIN no es suyo (o está bloqueado).
                            employeeAccessRepository.verifyPin(companyId, r.id, responsiblePin)
                            ResponsibleConfirmation.PIN
                        }
                    }
                }

                val id = repository.newId(companyId)
                val photoUrl = photo?.let { photoUploader.upload(it, companyId, id) }.orEmpty()
                if (CounterRemovalKind.requiresPhoto(draft.kind) && photoUrl.isBlank())
                    throw IllegalStateException("No se pudo subir la foto. Intenta de nuevo.")

                val saved = repository.register(companyId, draft.copy(
                    id = id,
                    branchId = session.branchId,
                    branchName = session.branchName,
                    sessionId = session.id,
                    registerId = session.registerId,
                    registerName = session.registerName,
                    note = draft.note.trim(),
                    photoUrl = photoUrl,
                    responsibleEmployeeName = responsible?.name.orEmpty(),
                    responsibleConfirmation = confirmation,
                    createdByUserId = currentUser.id,
                    createdByUserName = currentUser.displayName,
                    createdByEmployeeId = currentUser.operatorEmployeeId
                ), responsible)

                if (saved.isAccident && responsible != null) notifyAccidentIfNeeded(companyId, saved, responsible, currentUser)
                if (saved.isAdminAccount) notifyAdminAccount(companyId, saved, currentUser)
                saved
            }.onSuccess { saved ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        notice = noticeFor(saved),
                        sessionRemovals = listOf(saved) + it.sessionRemovals.filter { r -> r.id != saved.id },
                        courtesyUsedToday = if (saved.kind == CounterRemovalKind.COURTESY)
                            it.courtesyUsedToday + saved.totalPrice else it.courtesyUsedToday,
                        staffBreadToday = if (saved.isStaffBread) it.staffBreadToday + (saved.responsibleEmployeeId to
                            (it.staffBreadToday[saved.responsibleEmployeeId] ?: 0.0) + saved.groupUnits)
                        else it.staffBreadToday
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isBusy = false, error = e.message ?: "No se pudo registrar") } }
        }
    }

    private fun noticeFor(r: CounterRemoval): String {
        val units = "${r.totalUnits.fmtTrim()} u"
        return when (r.kind) {
            CounterRemovalKind.ACCIDENT ->
                "Accidente registrado: $units, Q ${r.chargeAmount.fmtMoney(2)} a la cuenta de ${r.responsibleEmployeeName}"
            CounterRemovalKind.COURTESY -> "Regalo registrado: $units (Q ${r.totalPrice.fmtMoney(2)})"
            CounterRemovalKind.STAFF_BREAD -> "Pan de colaborador: ${r.groupUnits.fmtTrim()} para ${r.responsibleEmployeeName}"
            CounterRemovalKind.ADMIN_ACCOUNT ->
                "A cuenta del administrador: $units, Q ${r.chargeAmount.fmtMoney(2)} a costo"
            CounterRemovalKind.RESTAURANT -> "Para el restaurante: $units (Q ${r.totalCost.fmtMoney(2)} a costo)"
            CounterRemovalKind.FOR_PACHES -> "Para paches: $units (Q ${r.totalCost.fmtMoney(2)} a costo)"
            CounterRemovalKind.TASTING -> "Degustación registrada: $units (Q ${r.totalCost.fmtMoney(2)} a costo)"
            else -> "Merma registrada: $units"
        }
    }

    /**
     * Al dueño, solo lo que tiene que decidir o saber: la responsable no pudo confirmar (sin
     * PIN), o es alguien que puede perdonar y no se puede perdonar a sí misma.
     */
    private suspend fun notifyAccidentIfNeeded(companyId: String, r: CounterRemoval, responsible: Employee, by: User) {
        val unconfirmed = r.responsibleConfirmation == ResponsibleConfirmation.NONE
        val canForgive = Permission.FORGIVE_STAFF_ACCIDENT.name in responsible.permissions
        if (!unconfirmed && !canForgive) return
        val why = if (unconfirmed) "${responsible.name} no tiene PIN: no confirmó" else "es de quien puede perdonar; lo decides tú"
        runCatching {
            notificationRepository.push(companyId, AppNotification(
                type = NotificationType.COUNTER_ACCIDENT,
                title = "Accidente en mostrador: Q ${r.chargeAmount.fmtMoney(2)}",
                body = "${r.branchName} · ${r.registerName} · ${responsible.name}: " +
                    r.lines.joinToString { "${it.quantity.fmtTrim()} ${it.productName}" } + ". $why.",
                targetBranchIds = listOf(r.branchId),
                requiredPermission = Permission.VIEW_CASH_AUDIT.name,
                targetScreen = NotificationTarget.COUNTER_REMOVALS,
                targetId = r.branchId,
                createdByUserId = by.id,
                createdByUserName = by.displayName
            ))
        }
    }

    /**
     * A los dueños, siempre: es la forma de que nadie saque producto a nombre de ellos sin que se
     * enteren. MANAGE_TREASURY = quien ve la cuenta en Tesorería (los OWNER lo tienen implícito).
     * Lo registra la cajera, así que les llega a todos los dueños (los que haya).
     */
    private suspend fun notifyAdminAccount(companyId: String, r: CounterRemoval, by: User) {
        runCatching {
            notificationRepository.push(companyId, AppNotification(
                type = NotificationType.ADMIN_ACCOUNT_CHARGE,
                title = "A cuenta del administrador: Q ${r.chargeAmount.fmtMoney(2)}",
                body = "${r.branchName} · ${r.registerName} · ${by.displayName} entregó " +
                    r.lines.joinToString { "${it.quantity.fmtTrim()} ${it.productName}" } +
                    " (a costo). Se descuenta del sueldo.",
                targetBranchIds = listOf(r.branchId),
                requiredPermission = Permission.MANAGE_TREASURY.name,
                targetScreen = NotificationTarget.COUNTER_REMOVALS,
                targetId = r.branchId,
                createdByUserId = by.id,
                createdByUserName = by.displayName
            ))
        }
    }

    /** Perdonar un accidente (no el propio). Avisa al dueño: perdonar es dar dinero de la empresa. */
    fun forgive(companyId: String, removal: CounterRemoval, reason: String, currentUser: User) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching {
                if (_uiState.value.employees.isEmpty()) {
                    val all = employeeRepository.getEmployees(companyId)
                    _uiState.update { it.copy(employees = all) }
                }
                val updated = repository.forgive(
                    companyId, removal.id, currentUser.id, currentUser.displayName,
                    selfEmployeeId(currentUser), reason
                )
                runCatching {
                    notificationRepository.push(companyId, AppNotification(
                        type = NotificationType.COUNTER_ACCIDENT,
                        title = "Accidente perdonado: Q ${updated.chargeAmount.fmtMoney(2)}",
                        body = "${updated.branchName} · ${currentUser.displayName} perdonó el accidente de " +
                            "${updated.responsibleEmployeeName}" + reason.trim().takeIf { it.isNotEmpty() }?.let { ": $it" }.orEmpty(),
                        targetBranchIds = listOf(updated.branchId),
                        requiredPermission = Permission.VIEW_CASH_AUDIT.name,
                        targetScreen = NotificationTarget.COUNTER_REMOVALS,
                        targetId = updated.branchId,
                        createdByUserId = currentUser.id,
                        createdByUserName = currentUser.displayName
                    ))
                }
                updated
            }.onSuccess { updated ->
                _uiState.update { s ->
                    s.copy(
                        isBusy = false,
                        notice = "Accidente de ${updated.responsibleEmployeeName} perdonado",
                        list = s.list.map { if (it.id == updated.id) updated else it },
                        sessionRemovals = s.sessionRemovals.map { if (it.id == updated.id) updated else it }
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isBusy = false, error = e.message ?: "No se pudo perdonar") } }
        }
    }

    /**
     * La ficha de colaborador de quien está usando la app: la persona identificada con PIN en
     * un equipo, o la ficha vinculada a su cuenta propia. Vacío = no tiene ficha.
     */
    fun selfEmployeeId(user: User): String =
        user.operatorEmployeeId.ifEmpty { _uiState.value.employees.firstOrNull { it.userId == user.id }?.id.orEmpty() }

    fun loadForSession(companyId: String, sessionId: String) {
        viewModelScope.launch {
            runCatching { repository.getForSession(companyId, sessionId) }
                .onSuccess { list -> _uiState.update { it.copy(sessionRemovals = list) } }
        }
    }

    fun loadList(companyId: String, branchId: String, fromMillis: Long, untilMillis: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isListLoading = true, error = null) }
            runCatching {
                if (_uiState.value.employees.isEmpty()) {
                    _uiState.update { it.copy(employees = employeeRepository.getEmployees(companyId)) }
                }
                repository.getInRange(companyId, branchId, fromMillis, untilMillis)
            }.onSuccess { list -> _uiState.update { it.copy(isListLoading = false, list = list) } }
                .onFailure { e -> _uiState.update { it.copy(isListLoading = false, error = e.message) } }
        }
    }

    fun loadBranches(companyId: String, user: User) {
        viewModelScope.launch {
            runCatching { branchRepository.getBranches(companyId) }
                .onSuccess { all ->
                    val visible = all.filter {
                        it.active && com.bakery.erp.model.BranchCapability.CAN_SELL in it.capabilities &&
                            user.canAccessBranch(it.id)
                    }.sortedBy { it.name }
                    _uiState.update { it.copy(branches = visible) }
                }
        }
    }

    fun clearNotice() { _uiState.update { it.copy(notice = null) } }
    fun clearError() { _uiState.update { it.copy(error = null) } }
}
