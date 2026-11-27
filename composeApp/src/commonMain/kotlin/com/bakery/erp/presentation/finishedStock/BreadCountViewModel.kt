package com.bakery.erp.presentation.finishedStock

import com.bakery.erp.model.isPresentation
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.BreadCountRepository
import com.bakery.erp.domain.NotificationRepository
import com.bakery.erp.domain.report.COUNT_SHORTAGE_ALERT_THRESHOLD
import com.bakery.erp.model.AppNotification
import com.bakery.erp.model.BreadCountReason
import com.bakery.erp.model.NotificationTarget
import com.bakery.erp.model.NotificationType
import com.bakery.erp.model.Permission
import com.bakery.erp.model.effectiveWaste
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtMoney
import com.bakery.erp.domain.ProductRepository
import com.bakery.erp.model.Branch
import com.bakery.erp.model.BranchCapability
import com.bakery.erp.model.BreadCount
import com.bakery.erp.model.BreadCountLine
import com.bakery.erp.model.GroupSalesWindow
import com.bakery.erp.model.User
import com.bakery.erp.model.canAccessBranch
import kotlin.time.Clock
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

data class BreadCountUiState(
    val branches: List<Branch> = emptyList(),
    val selectedBranchId: String = "",
    val monthlyCounts: List<BreadCount> = emptyList(),
    val currentCount: BreadCount? = null,
    val currentLines: List<BreadCountLine> = emptyList(),
    /**
     * Ventas por grupo de precio ("Pan de Q0.50") que le tocan al conteo abierto. La pantalla
     * las reparte en vivo para mostrar cuánto del faltante es venta y cuánto merma.
     */
    val groupWindow: GroupSalesWindow? = null,
    val isGroupWindowLoading: Boolean = false,
    /** Foto de cada producto (id → url) para reconocerlo de un vistazo al contar. */
    val productImages: Map<String, String> = emptyMap(),
    /** productId → nombre actual en el catálogo (manda sobre el guardado en la línea). */
    val productNames: Map<String, String> = emptyMap(),
    /**
     * Presentaciones de cada pan base (id del base → [nombre corto, unidades]): "Bolsa x5", 5.
     * Con esto se cuenta "3 bolsas + 2 sueltas" y el conteo guarda 17 unidades.
     */
    val packSizes: Map<String, List<Pair<String, Double>>> = emptyMap(),
    val yearMonth: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val createdOrResumedId: String? = null,
    val isClosed: Boolean = false
)

/** "Bolsa x5" a partir de la presentación: su unidad si la tiene, si no "Paquete". */
private fun presentationShortName(p: com.bakery.erp.model.Product): String {
    val unit = p.unit.trim().trimEnd('.').ifBlank { "Paquete" }.replaceFirstChar { it.uppercase() }
    return "$unit x${p.stockUnitsPerSale.fmt(0)}"
}

class BreadCountViewModel(
    private val repo: BreadCountRepository,
    private val branchRepository: BranchRepository,
    private val productRepository: ProductRepository,
    private val notificationRepository: NotificationRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(BreadCountUiState())
    val uiState: StateFlow<BreadCountUiState> = _uiState.asStateFlow()

    private var headerJob: Job? = null
    private var linesJob: Job? = null

    init {
        val tz = TimeZone.currentSystemDefault()
        val now = Clock.System.now().toLocalDateTime(tz).date
        val ym = "${now.year.toString().padStart(4, '0')}-${now.monthNumber.toString().padStart(2, '0')}"
        _uiState.update { it.copy(yearMonth = ym) }
    }

    fun loadBranches(companyId: String, currentUser: User) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            runCatching {
                branchRepository.getBranches(companyId)
                    .filter { it.active }
                    .filter { currentUser.canAccessBranch(it.id) }
                    .filter { BranchCapability.CAN_SELL in it.capabilities }
                    .sortedBy { it.name }
            }.onSuccess { branches ->
                val selected = _uiState.value.selectedBranchId.takeIf { id -> branches.any { it.id == id } }
                    ?: branches.firstOrNull()?.id.orEmpty()
                _uiState.update { it.copy(isLoading = false, branches = branches, selectedBranchId = selected) }
                if (selected.isNotEmpty()) loadMonth(companyId, selected, _uiState.value.yearMonth)
            }.onFailure { err ->
                _uiState.update { it.copy(isLoading = false, error = err.message) }
            }
        }
    }

    fun selectBranch(companyId: String, branchId: String) {
        if (branchId == _uiState.value.selectedBranchId) return
        _uiState.update { it.copy(selectedBranchId = branchId) }
        loadMonth(companyId, branchId, _uiState.value.yearMonth)
    }

    fun setYearMonth(companyId: String, ym: String) {
        _uiState.update { it.copy(yearMonth = ym) }
        val branchId = _uiState.value.selectedBranchId
        if (branchId.isNotEmpty()) loadMonth(companyId, branchId, ym)
    }

    private fun loadMonth(companyId: String, branchId: String, ym: String) {
        viewModelScope.launch {
            runCatching { repo.getCountsForMonth(companyId, branchId, ym) }
                .onSuccess { list -> _uiState.update { it.copy(monthlyCounts = list) } }
                .onFailure { err -> _uiState.update { it.copy(error = err.message) } }
        }
    }

    /** Abre o retoma el conteo del día actual de la sucursal seleccionada. */
    fun openOrResumeToday(companyId: String, branch: Branch, currentUser: User) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, createdOrResumedId = null) }
            val tz = TimeZone.currentSystemDefault()
            val date = Clock.System.now().toLocalDateTime(tz).date
            val key = "${date.year.toString().padStart(4, '0')}-" +
                "${date.monthNumber.toString().padStart(2, '0')}-" +
                "${date.dayOfMonth.toString().padStart(2, '0')}"
            runCatching {
                repo.openOrResume(
                    companyId = companyId,
                    branchId = branch.id,
                    branchName = branch.name,
                    countDate = key,
                    countedByUserId = currentUser.id,
                    countedByUserName = currentUser.displayName
                )
            }.onSuccess { header ->
                _uiState.update { it.copy(isLoading = false, createdOrResumedId = header.id) }
            }.onFailure { err ->
                _uiState.update { it.copy(isLoading = false, error = err.message) }
            }
        }
    }

    fun observeCount(companyId: String, countId: String) {
        headerJob?.cancel()
        linesJob?.cancel()
        _uiState.update { it.copy(groupWindow = null) }
        refreshGroupSales(companyId, countId)
        if (_uiState.value.productImages.isEmpty()) loadProductImages(companyId)
        headerJob = viewModelScope.launch {
            repo.observeCount(companyId, countId)
                .catch { e -> _uiState.update { it.copy(error = e.message) } }
                .collect { c -> _uiState.update { it.copy(currentCount = c) } }
        }
        linesJob = viewModelScope.launch {
            repo.observeLines(companyId, countId)
                .catch { e -> _uiState.update { it.copy(error = e.message) } }
                .collect { lines -> _uiState.update { it.copy(currentLines = lines) } }
        }
    }

    /**
     * Relee las ventas de grupo. Se ofrece a mano porque mientras se cuenta la caja sigue
     * vendiendo; el cierre las vuelve a leer de todas formas, así que esto es solo la vista.
     */
    fun refreshGroupSales(companyId: String, countId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isGroupWindowLoading = true) }
            runCatching { repo.groupSalesWindow(companyId, countId) }
                .onSuccess { w -> _uiState.update { it.copy(groupWindow = w, isGroupWindowLoading = false) } }
                .onFailure { err -> _uiState.update { it.copy(isGroupWindowLoading = false, error = err.message) } }
        }
    }

    // Sin fotos el conteo igual funciona: un error aquí no se le muestra a quien cuenta.
    private fun loadProductImages(companyId: String) {
        viewModelScope.launch {
            runCatching { productRepository.getProducts(companyId) }.onSuccess { products ->
                val images = products.mapNotNull { p -> p.imageUrl?.takeIf { it.isNotBlank() }?.let { p.id to it } }
                    .toMap()
                // Nombre actual del catálogo: la línea guarda el del stock de la tienda, que no se
                // entera cuando se renombra el producto.
                val names = products.filter { it.name.isNotBlank() }.associate { it.id to it.name }
                val packs = products.filter { it.active && it.isPresentation }
                    .groupBy { it.stockFromProductId }
                    .mapValues { (_, ps) ->
                        ps.sortedBy { it.stockUnitsPerSale }
                            .map { p -> presentationShortName(p) to p.stockUnitsPerSale }
                            .distinctBy { it.second }
                    }
                _uiState.update { it.copy(productImages = images, productNames = names, packSizes = packs) }
            }
        }
    }

    fun updateLine(companyId: String, countId: String, line: BreadCountLine) {
        viewModelScope.launch {
            runCatching { repo.updateLine(companyId, countId, line) }
                .onFailure { err -> _uiState.update { it.copy(error = err.message) } }
        }
    }

    /** "Terminé de contar": bloquea los números; el encabezado llega por el listener. */
    fun lockCounts(companyId: String, countId: String) {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            runCatching { repo.lockCounts(companyId, countId) }
                .onSuccess { _uiState.update { it.copy(isLoading = false) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, error = err.message) } }
        }
    }

    fun closeCount(companyId: String, countId: String, notes: String?, currentUser: User) {
        // Doble toque: el segundo cierre corría a la vez que el primero (Bombero, 29 oct).
        // El repositorio ya no duplica, pero tampoco hay por qué hacer el trabajo dos veces.
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null, isClosed = false) }
        viewModelScope.launch {
            runCatching {
                repo.closeCount(companyId, countId, notes, currentUser.id, currentUser.displayName)
            }.onSuccess { closed ->
                _uiState.update { it.copy(isLoading = false, currentCount = closed, isClosed = true) }
                // El aviso no frena el cierre: si falla, el faltante igual sale en el reporte.
                if (closed.totalShortageValue > COUNT_SHORTAGE_ALERT_THRESHOLD) {
                    viewModelScope.launch { runCatching { notifyShortage(companyId, closed, currentUser) } }
                }
                if (closed.negativesFromTransfers.isNotEmpty()) {
                    viewModelScope.launch { runCatching { notifyTransferNegatives(companyId, closed, currentUser) } }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isLoading = false, error = err.message) }
            }
        }
    }

    /** Más de Q50 de faltante en una noche: al dueño, con lo que más pesó. */
    private suspend fun notifyShortage(companyId: String, count: BreadCount, user: User) {
        val top = repo.getLines(companyId, count.id)
            .filter { it.effectiveWaste > 0.0 }
            .sortedByDescending { it.effectiveWaste * it.unitCostSnapshot }
        val detail = top.take(3).joinToString(" · ") { l ->
            "${l.effectiveWaste.fmt(0)} ${l.productName} (${BreadCountReason.label(l.reason.ifBlank { BreadCountReason.DESCONOCIDO })}" +
                (if (l.reasonNote.isNotBlank()) ": ${l.reasonNote}" else "") + ")"
        } + if (top.size > 3) " · y ${top.size - 3} más" else ""
        notificationRepository.push(companyId, AppNotification(
            type = NotificationType.COUNT_SHORTAGE,
            title = "Faltante de Q ${count.totalShortageValue.fmtMoney(2)} en ${count.branchName}",
            body = "Contó ${user.displayName} · $detail",
            targetBranchIds = listOf(count.branchId),
            requiredPermission = Permission.VIEW_COUNT_SHORTAGES.name,
            targetScreen = NotificationTarget.BREAD_COUNT,
            targetId = count.id,
            createdByUserId = user.id,
            createdByUserName = user.displayName
        ))
    }

    /**
     * El conteo subió un negativo que venía de un traslado enviado sin existencia: algo no se
     * registró antes de mandarlo (salió del horno, se transformó). Al dueño, para revisar.
     */
    private suspend fun notifyTransferNegatives(companyId: String, count: BreadCount, user: User) {
        notificationRepository.push(companyId, AppNotification(
            type = NotificationType.COUNT_SHORTAGE,
            title = "Revisar: se envió sin existencia en ${count.branchName}",
            body = count.negativesFromTransfers.joinToString(" · ") +
                ". El conteo lo dejó en lo contado; revisa qué no se registró antes de enviarlo.",
            targetBranchIds = listOf(count.branchId),
            requiredPermission = Permission.VIEW_COUNT_SHORTAGES.name,
            targetScreen = NotificationTarget.BREAD_COUNT,
            targetId = count.id,
            createdByUserId = user.id,
            createdByUserName = user.displayName
        ))
    }

    fun clearCreatedId() { _uiState.update { it.copy(createdOrResumedId = null) } }
    fun clearClosed() { _uiState.update { it.copy(isClosed = false) } }
    fun clearError() { _uiState.update { it.copy(error = null) } }
}
