package com.bakery.erp.presentation.pos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.NotificationRepository
import com.bakery.erp.domain.POSCategoryRepository
import com.bakery.erp.domain.ProductRepository
import com.bakery.erp.domain.PromotionRepository
import com.bakery.erp.model.AppNotification
import com.bakery.erp.model.Branch
import com.bakery.erp.model.BranchCapability
import com.bakery.erp.model.NotificationTarget
import com.bakery.erp.model.NotificationType
import com.bakery.erp.model.Permission
import com.bakery.erp.model.Product
import com.bakery.erp.model.Promotion
import com.bakery.erp.model.PromotionKind
import com.bakery.erp.model.User
import com.bakery.erp.model.canAccessBranch
import com.bakery.erp.model.UserRole
import com.bakery.erp.model.priceFor
import com.bakery.erp.model.promotionProblem
import com.bakery.erp.model.roundPromo
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtMoney
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PromotionUiState(
    val branches: List<Branch> = emptyList(),
    val promotions: List<Promotion> = emptyList(),
    /** Lo que se puede poner en oferta: activo, con precio y que no se venda por grupo. */
    val products: List<Product> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    /** true al guardar: la pantalla vuelve a la lista. */
    val saved: Boolean = false,
    val notice: String? = null,
    val error: String? = null
)

/** Lo que se teclea en el formulario de oferta. */
data class PromotionDraft(
    val product: Product,
    val kind: String,
    /** Precio (PRICE) o porcentaje 1-99 (PERCENT). */
    val value: Double,
    val quantityLimit: Double?,
    val startDate: String,
    val endDate: String,
    val weekdays: List<Int>,
    val fromTime: String,
    val untilTime: String,
    val note: String
)

class PromotionViewModel(
    private val repository: PromotionRepository,
    private val productRepository: ProductRepository,
    private val posCategoryRepository: POSCategoryRepository,
    private val branchRepository: BranchRepository,
    private val notificationRepository: NotificationRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PromotionUiState())
    val uiState: StateFlow<PromotionUiState> = _uiState.asStateFlow()
    private var observeJob: Job? = null

    fun load(companyId: String, user: User) {
        viewModelScope.launch {
            runCatching { branchRepository.getBranches(companyId) }.onSuccess { all ->
                val visible = all.filter {
                    it.active && BranchCapability.CAN_SELL in it.capabilities && user.canAccessBranch(it.id)
                }.sortedBy { it.name }
                _uiState.update { it.copy(branches = visible) }
            }
            runCatching {
                // El pan de grupo ("Pan Q0.50") no se elige en caja: una oferta nunca aplicaría.
                val groupIds = posCategoryRepository.getCategories(companyId)
                    .filter { it.sellAsGroup }.flatMap { it.productIds }.toSet()
                productRepository.getProducts(companyId)
                    .filter { it.active && it.salePrice > 0.0 && it.id !in groupIds }
                    .sortedBy { it.name.lowercase() }
            }.onSuccess { list -> _uiState.update { it.copy(products = list) } }
        }
    }

    fun observe(companyId: String, branchId: String) {
        observeJob?.cancel()
        if (branchId.isEmpty()) { _uiState.update { it.copy(promotions = emptyList()) }; return }
        _uiState.update { it.copy(isLoading = true) }
        observeJob = viewModelScope.launch {
            repository.observeForBranch(companyId, branchId)
                .catch { e -> _uiState.update { it.copy(isLoading = false, error = e.message) } }
                .collect { list -> _uiState.update { it.copy(isLoading = false, promotions = list) } }
        }
    }

    /** El dueño puede pasar del 50% (lo que se vence hoy a veces vale más regalado que tirado). */
    fun canExceedCap(user: User?) = user?.role == UserRole.OWNER

    /** Problema del borrador, o null si se puede guardar. */
    fun problemOf(draft: PromotionDraft, user: User?): String? {
        listOf(draft.fromTime, draft.untilTime).forEach { t ->
            if (t.isNotBlank() && com.bakery.erp.model.parseScheduleMinutes(t) == null) return "Hora inválida: escribe como 18:00."
        }
        return promotionProblem(
        regular = draft.product.salePrice,
        kind = draft.kind,
        promoPrice = if (draft.kind == PromotionKind.PRICE) draft.value else 0.0,
        percentOff = if (draft.kind == PromotionKind.PERCENT) draft.value / 100.0 else 0.0,
        quantityLimit = draft.quantityLimit,
        startDate = draft.startDate,
        endDate = draft.endDate,
        canExceedCap = canExceedCap(user)
    )
    }

    fun create(companyId: String, branch: Branch, draft: PromotionDraft, user: User) {
        if (_uiState.value.isSaving) return
        problemOf(draft, user)?.let { p -> _uiState.update { it.copy(error = p) }; return }
        _uiState.update { it.copy(isSaving = true, error = null) }
        val regular = draft.product.salePrice
        val promo = Promotion(
            branchId = branch.id,
            branchName = branch.name,
            productId = draft.product.id,
            productName = draft.product.name,
            kind = draft.kind,
            percentOff = if (draft.kind == PromotionKind.PERCENT) draft.value / 100.0 else 0.0,
            regularPrice = regular,
            quantityLimit = draft.quantityLimit,
            startDate = draft.startDate,
            endDate = draft.endDate,
            weekdays = draft.weekdays.sorted(),
            fromTime = draft.fromTime.trim(),
            untilTime = draft.untilTime.trim(),
            note = draft.note.trim().take(200),
            createdByUserId = user.id,
            createdByUserName = user.displayName
        ).let { p ->
            p.copy(promoPrice = if (draft.kind == PromotionKind.PRICE) roundPromo(draft.value) else p.priceFor(regular))
        }
        viewModelScope.launch {
            runCatching { repository.create(companyId, promo) }
                .onSuccess { id ->
                    runCatching { notifyOwner(companyId, promo.copy(id = id), user) }
                    _uiState.update { it.copy(isSaving = false, saved = true, notice = "Oferta guardada: ya aplica en las cajas de ${branch.name}.") }
                }
                .onFailure { e -> _uiState.update { it.copy(isSaving = false, error = e.message) } }
        }
    }

    fun end(companyId: String, promotion: Promotion, user: User) {
        viewModelScope.launch {
            runCatching { repository.end(companyId, promotion.id, user.displayName) }
                .onSuccess { _uiState.update { it.copy(notice = "Oferta terminada: ${promotion.productName} vuelve a su precio.") } }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
        }
    }

    /** Cada oferta le llega al dueño: bajar precios es dar dinero de la empresa. */
    private suspend fun notifyOwner(companyId: String, p: Promotion, user: User) {
        val price = p.priceFor(p.regularPrice)
        val pct = ((1 - price / p.regularPrice) * 100).fmt(0)
        val limit = p.quantityLimit?.let { " · solo ${it.fmt(0)}" } ?: ""
        val dates = if (p.startDate == p.endDate) p.startDate else "${p.startDate} a ${p.endDate}"
        notificationRepository.push(companyId, AppNotification(
            type = NotificationType.PROMOTION_CREATED,
            title = "Oferta: ${p.productName} a Q ${price.fmtMoney(2)}",
            body = "${p.branchName} · ${user.displayName} lo bajó de Q ${p.regularPrice.fmtMoney(2)} ($pct% menos)$limit · $dates" +
                (if (p.note.isNotEmpty()) " · ${p.note}" else ""),
            targetBranchIds = listOf(p.branchId),
            requiredPermission = Permission.VIEW_CASH_AUDIT.name,
            targetScreen = NotificationTarget.PROMOTIONS,
            targetId = p.branchId,
            createdByUserId = user.id,
            createdByUserName = user.displayName
        ))
    }

    fun clearSaved() { _uiState.update { it.copy(saved = false) } }
    fun clearNotice() { _uiState.update { it.copy(notice = null) } }
    fun clearError() { _uiState.update { it.copy(error = null) } }
}
