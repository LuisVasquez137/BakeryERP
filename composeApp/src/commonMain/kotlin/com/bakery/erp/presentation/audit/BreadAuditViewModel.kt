package com.bakery.erp.presentation.audit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.BreadAuditRepository
import com.bakery.erp.domain.BreadCountRepository
import com.bakery.erp.domain.DeliveryRepository
import com.bakery.erp.domain.DispatchRepository
import com.bakery.erp.domain.ProductionRepository
import com.bakery.erp.model.BranchAuditRow
import com.bakery.erp.model.BranchCapability
import com.bakery.erp.model.BreadAuditReview
import com.bakery.erp.model.BreadCountStatus
import com.bakery.erp.model.DispatchStatus
import com.bakery.erp.model.PlantAudit
import com.bakery.erp.model.ProductionLotLine
import com.bakery.erp.model.ProductionOrderStatus
import com.bakery.erp.model.User
import com.bakery.erp.model.auditProgressOf
import com.bakery.erp.model.buildDeliveryJourney
import com.bakery.erp.model.buildProductTrails
import com.bakery.erp.model.canAccessBranch
import com.bakery.erp.model.isVoided
import com.bakery.erp.model.sortForAudit
import com.bakery.erp.presentation.reports.branchsupply.loadBranchSupplyData
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

data class BreadAuditUiState(
    val date: LocalDate = LocalDate(2026, 1, 1),
    val isLoading: Boolean = false,
    val error: String? = null,
    val rows: List<BranchAuditRow> = emptyList(),
    /** Cuándo se leyó: a mediodía todo cambia, el dueño tiene que saber qué tan fresco es. */
    val loadedAt: Long? = null,
    val history: List<BreadAuditReview> = emptyList(),
    val historyBranchId: String? = null,
    val isSaving: Boolean = false,
    val message: String? = null,
    /** El conteo de la noche abierto en solo lectura. */
    val countView: com.bakery.erp.model.NightCountView? = null,
    val isCountLoading: Boolean = false
) {
    val isToday: Boolean
        get() = date == Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    fun row(branchId: String): BranchAuditRow? = rows.firstOrNull { it.branchId == branchId }
}

/**
 * Auditoría del pan: todas las sucursales de un día, en cualquier momento del día.
 * Una lectura arma la lista y el detalle de cada sucursal (no se vuelve a leer al entrar).
 *
 * Lecturas por apertura: pedidos del día (rango), sus líneas y notas, las líneas de cada
 * lote, una consulta al Kardex por nota contada, los conteos del día y las revisiones del
 * día (las dos por igualdad de fecha). Nada de colecciones enteras.
 */
class BreadAuditViewModel(
    private val productionRepository: ProductionRepository,
    private val dispatchRepository: DispatchRepository,
    private val branchRepository: BranchRepository,
    private val breadCountRepository: BreadCountRepository,
    private val auditRepository: BreadAuditRepository,
    private val deliveryRepository: DeliveryRepository
) : ViewModel() {

    private val tz = TimeZone.currentSystemDefault()
    private val _uiState = MutableStateFlow(BreadAuditUiState(date = today()))
    val uiState: StateFlow<BreadAuditUiState> = _uiState.asStateFlow()

    private fun today() = Clock.System.now().toLocalDateTime(tz).date

    /** Al entrar: siempre vuelve a leer, porque a mediodía cada minuto cambia algo. */
    fun open(user: User) = reload(user)

    fun prev(user: User) { _uiState.update { it.copy(date = it.date.minus(DatePeriod(days = 1))) }; reload(user) }
    fun next(user: User) { _uiState.update { it.copy(date = it.date.plus(DatePeriod(days = 1))) }; reload(user) }
    fun goToday(user: User) { _uiState.update { it.copy(date = today()) }; reload(user) }

    fun reload(user: User) {
        val date = _uiState.value.date
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            runCatching { load(user, date) }
                .onSuccess { rows ->
                    // Si mientras leía se cambió de día, esta lectura ya no sirve.
                    if (_uiState.value.date != date) return@onSuccess
                    _uiState.update {
                        it.copy(isLoading = false, rows = rows, loadedAt = Clock.System.now().toEpochMilliseconds())
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.message ?: "No se pudo leer") } }
        }
    }

    private suspend fun load(user: User, date: LocalDate): List<BranchAuditRow> = coroutineScope {
        val companyId = user.orgId
        val dateStr = date.toString()
        val from = date.atStartOfDayIn(tz).toEpochMilliseconds()
        val until = date.plus(DatePeriod(days = 1)).atStartOfDayIn(tz).toEpochMilliseconds()

        val branchesD = async {
            branchRepository.getBranches(companyId)
                .filter { it.active && user.canAccessBranch(it.id) }
                .filter { it.capabilities.isEmpty() || BranchCapability.CAN_SELL in it.capabilities }
        }
        val countsD = async { runCatching { breadCountRepository.getCountsForDate(companyId, dateStr) }.getOrDefault(emptyList()) }
        val reviewsD = async { runCatching { auditRepository.getReviewsForDate(companyId, dateStr) }.getOrDefault(emptyList()) }
        val orders = productionRepository.observeOrders(companyId, from, until).first()
            .filter {
                it.status != ProductionOrderStatus.CANCELLED && !it.isForCustomer &&
                    it.requestedDate in from until until
            }
        val branches = branchesD.await()

        val supply = branches.map { b ->
            async {
                b to loadBranchSupplyData(
                    companyId = companyId,
                    orders = orders.filter { it.sellingBranchId == b.id },
                    productionRepository = productionRepository,
                    dispatchRepository = dispatchRepository,
                    soldByProduct = null
                )
            }
        }.awaitAll()

        val allNotes = supply.flatMap { it.second.notes }.distinctBy { it.id }
        val lotIds = allNotes.map { it.lotId }.filter { it.isNotEmpty() }.distinct()
        val lotsD = lotIds.map { id ->
            async { runCatching { id to productionRepository.getLotLines(companyId, id) }.getOrNull() }
        }
        // Encabezado del lote (quién lo armó, inició y cerró) y hoja de reparto (quién manejó):
        // un documento cada uno, para decir quién hizo cada paso.
        val lotHeadersD = lotIds.map { id -> async { runCatching { productionRepository.getLot(companyId, id) }.getOrNull() } }
        val runsD = allNotes.map { it.deliveryRunId }.filter { it.isNotEmpty() }.distinct().map { id ->
            async { runCatching { deliveryRepository.getRun(companyId, id) }.getOrNull() }
        }
        val stockD = allNotes.filter {
            it.status == DispatchStatus.DELIVERED || it.status == DispatchStatus.DELIVERED_WITH_DISCREPANCY
        }.map { n ->
            async { runCatching { n.id to dispatchRepository.getReceptionStockByProduct(companyId, n.id) }.getOrNull() }
        }
        val lotLines: Map<String, Map<String, ProductionLotLine>> = lotsD.awaitAll().filterNotNull()
            .associate { (id, lines) -> id to lines.filter { !it.isSpecial }.associateBy { it.productId } }
        val stockByNote = stockD.awaitAll().filterNotNull().toMap()
        val lots = lotHeadersD.awaitAll().filterNotNull().associateBy { it.id }
        val runs = runsD.awaitAll().filterNotNull().associateBy { it.id }
        val counts = countsD.await()
        val reviews = reviewsD.await().associateBy { it.branchId }

        val rows = supply.map { (branch, data) ->
            val plants = data.plants.map { p ->
                val notes = data.notes.filter { it.sourceOrderId in p.orderIds }
                PlantAudit(
                    plantId = p.plantId,
                    plantName = p.plantName,
                    journey = buildDeliveryJourney(
                        p.report, notes, lotLines, stockByNote, showPeople = true,
                        orders = orders.filter { it.id in p.orderIds }, lots = lots, runs = runs
                    ),
                    products = buildProductTrails(p.report, notes, stockByNote)
                )
            }
            val night = counts.firstOrNull {
                it.branchId == branch.id && it.status == BreadCountStatus.CLOSED && !it.isVoided
            }
            BranchAuditRow(
                branchId = branch.id,
                branchName = branch.name,
                plants = plants,
                progress = auditProgressOf(
                    hasOrders = data.plants.isNotEmpty(),
                    notes = data.notes,
                    hasNotYetPlanned = data.plants.any { p -> p.report.rows.any { it.notYetPlanned > 0.001 } },
                    nightCounted = night != null
                ),
                nightCount = night,
                review = reviews[branch.id]
            )
        }
        sortForAudit(rows)
    }

    fun loadHistory(user: User, branchId: String) {
        val date = _uiState.value.date.toString()
        _uiState.update { it.copy(historyBranchId = branchId, history = emptyList()) }
        viewModelScope.launch {
            val list = runCatching { auditRepository.getReviewHistory(user.orgId, date, branchId) }.getOrDefault(emptyList())
            if (_uiState.value.historyBranchId == branchId) _uiState.update { it.copy(history = list) }
        }
    }

    /** "Revisado": guarda cómo estaba la sucursal en este momento, con la nota del dueño. */
    fun markReviewed(user: User, branchId: String, note: String) {
        val s = _uiState.value
        if (s.isSaving) return
        val row = s.row(branchId) ?: return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            runCatching {
                auditRepository.markReviewed(
                    user.orgId,
                    BreadAuditReview(
                        date = s.date.toString(),
                        branchId = row.branchId,
                        branchName = row.branchName,
                        reviewedByUserId = user.id,
                        reviewedByName = user.displayName,
                        note = note.trim(),
                        lostAtReview = row.lost,
                        progressAtReview = row.progress.label,
                        signature = row.signature,
                        reviewCount = (row.review?.reviewCount ?: 0) + 1
                    )
                )
            }.onSuccess { saved ->
                _uiState.update { st ->
                    st.copy(
                        isSaving = false,
                        rows = sortForAudit(st.rows.map { if (it.branchId == branchId) it.copy(review = saved) else it }),
                        history = if (st.historyBranchId == branchId) listOf(saved) + st.history else st.history,
                        message = "${row.branchName} revisada"
                    )
                }
            }.onFailure { e ->
                _uiState.update { it.copy(isSaving = false, error = e.message ?: "No se pudo guardar la revisión") }
            }
        }
    }

    /** Lee un conteo de la noche (encabezado + líneas) para verlo en solo lectura. */
    fun openCount(user: User, countId: String) {
        if (_uiState.value.countView?.count?.id == countId) return
        _uiState.update { it.copy(isCountLoading = true, countView = null) }
        viewModelScope.launch {
            runCatching {
                coroutineScope {
                    val header = async { breadCountRepository.getCount(user.orgId, countId) }
                    val lines = async { breadCountRepository.getLines(user.orgId, countId) }
                    val count = header.await() ?: error("No se encontró el conteo")
                    com.bakery.erp.model.buildNightCountView(count, lines.await())
                }
            }.onSuccess { view -> _uiState.update { it.copy(isCountLoading = false, countView = view) } }
                .onFailure { e -> _uiState.update { it.copy(isCountLoading = false, error = e.message ?: "No se pudo leer el conteo") } }
        }
    }

    fun clearMessage() { _uiState.update { it.copy(message = null) } }
    fun clearError() { _uiState.update { it.copy(error = null) } }
}
