package com.bakery.erp.presentation.pos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.RestaurantOrderRepository
import com.bakery.erp.model.RestaurantMenu
import com.bakery.erp.model.RestaurantMenuDish
import com.bakery.erp.model.RestaurantMenuOption
import com.bakery.erp.model.RestaurantOrderLine
import com.bakery.erp.model.RestaurantOrderSent
import com.bakery.erp.model.MAX_RESTAURANT_QTY
import com.bakery.erp.model.newRestaurantOrderId
import com.bakery.erp.model.plusLine
import com.bakery.erp.model.restaurantOrderProblem
import com.bakery.erp.util.offMain
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RestaurantOrderUiState(
    val menu: RestaurantMenu? = null,
    val branchId: String = "",
    val lines: List<RestaurantOrderLine> = emptyList(),
    val customerName: String = "",
    /** Id de la orden en armado. Se genera una vez y se conserva en los reintentos: no duplica. */
    val draftOrderId: String = newRestaurantOrderId(),
    val isSending: Boolean = false,
    val isCancelling: Boolean = false,
    val error: String? = null,
    /** Último envío confirmado, para el aviso "Orden #N en cocina". */
    val lastSent: RestaurantOrderSent? = null,
    /** Enviadas cuya cuenta todavía no regresa por el puente (saleId → envío). */
    val awaiting: Map<String, RestaurantOrderSent> = emptyMap()
) {
    val externalBranchId: String? get() = menu?.externalBranchFor(branchId)
    val canTakeOrders: Boolean get() = menu?.canTakeOrders(branchId) == true
    val draftTotal: Double get() = externalBranchId?.let { b -> lines.sumOf { it.total(b) } } ?: 0.0
    val problem: String? get() = restaurantOrderProblem(lines, externalBranchId)
}

/**
 * Tomar órdenes del restaurante desde la caja (solo empresas conectadas a ComandaYa).
 *
 * Esto solo ARMA y ENVÍA. El cobro es el de siempre: la cuenta regresa por el puente como
 * `PENDING_COLLECTION` y la caja la mete sola al carrito (ver `awaiting` y `POSScreen`).
 * Compartido (`AppViewModels`): el menú se escucha una vez y no con cada PIN.
 */
class RestaurantOrderViewModel(
    private val repository: RestaurantOrderRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(RestaurantOrderUiState())
    val uiState: StateFlow<RestaurantOrderUiState> = _uiState.asStateFlow()

    private var menuJob: Job? = null
    private var menuCompanyId: String? = null

    /** Empieza a escuchar el menú. Idempotente: llamarlo en cada recomposición no reabre nada. */
    fun start(companyId: String, branchId: String) {
        if (companyId.isEmpty()) return
        if (_uiState.value.branchId != branchId) {
            // Otra sucursal: el borrador de la anterior no se puede mandar acá.
            _uiState.update { it.copy(branchId = branchId, lines = emptyList(), customerName = "", draftOrderId = newRestaurantOrderId()) }
        }
        if (menuCompanyId == companyId && menuJob?.isActive == true) return
        menuJob?.cancel()
        menuCompanyId = companyId
        menuJob = viewModelScope.launch {
            repository.observeMenu(companyId).offMain()
                // Sin permiso o sin red: simplemente no se ofrece el botón.
                .catch { _uiState.update { s -> s.copy(menu = null) } }
                .collect { menu -> _uiState.update { it.copy(menu = menu) } }
        }
    }

    fun addDish(dish: RestaurantMenuDish, quantity: Int, options: List<RestaurantMenuOption>, note: String) {
        _uiState.update { it.copy(lines = it.lines.plusLine(dish, quantity, options, note), error = null) }
    }

    fun changeQuantity(key: String, delta: Int) {
        _uiState.update { s ->
            s.copy(lines = s.lines.mapNotNull { l ->
                if (l.key != key) l
                else (l.quantity + delta).takeIf { it > 0 }?.let { l.copy(quantity = it.coerceAtMost(MAX_RESTAURANT_QTY)) }
            })
        }
    }

    fun removeLine(key: String) {
        _uiState.update { s -> s.copy(lines = s.lines.filterNot { it.key == key }) }
    }

    fun setCustomerName(name: String) {
        _uiState.update { it.copy(customerName = name.take(60)) }
    }

    /** Descarta el borrador. El id nuevo es para la siguiente orden. */
    fun clearDraft() {
        _uiState.update { it.copy(lines = emptyList(), customerName = "", draftOrderId = newRestaurantOrderId(), error = null) }
    }

    fun dismissError() { _uiState.update { it.copy(error = null) } }
    fun dismissLastSent() { _uiState.update { it.copy(lastSent = null) } }

    /**
     * Manda la orden a cocina. Necesita internet: si cocina no la recibe, no hay nada que
     * cobrar. Un reintento usa el mismo [RestaurantOrderUiState.draftOrderId] y ComandaYa
     * contesta la orden ya creada en vez de crear otra.
     */
    fun send(companyId: String, cashierName: String, onSent: (RestaurantOrderSent) -> Unit = {}) {
        val s = _uiState.value
        if (s.isSending) return
        s.problem?.let { p -> _uiState.update { it.copy(error = p) }; return }
        _uiState.update { it.copy(isSending = true, error = null) }
        viewModelScope.launch {
            runCatching {
                repository.sendOrder(companyId, s.branchId, s.draftOrderId, s.customerName, cashierName, s.lines)
            }.onSuccess { sent ->
                _uiState.update {
                    it.copy(
                        isSending = false,
                        lines = emptyList(),
                        customerName = "",
                        draftOrderId = newRestaurantOrderId(),
                        lastSent = sent,
                        awaiting = it.awaiting + (sent.saleId to sent)
                    )
                }
                onSent(sent)
            }.onFailure { e ->
                // El borrador y su id se quedan: "Enviar" otra vez no duplica en cocina.
                _uiState.update { it.copy(isSending = false, error = sendErrorMessage(e)) }
            }
        }
    }

    /** La cuenta ya llegó (y se metió al carrito): deja de esperarse. */
    fun markArrived(saleId: String) {
        if (saleId !in _uiState.value.awaiting) return
        _uiState.update { it.copy(awaiting = it.awaiting - saleId) }
    }

    fun cancel(companyId: String, orderId: String, reason: String, cashierName: String, onDone: () -> Unit = {}) {
        if (_uiState.value.isCancelling) return
        _uiState.update { it.copy(isCancelling = true, error = null) }
        viewModelScope.launch {
            runCatching { repository.cancelOrder(companyId, orderId, reason, cashierName) }
                .onSuccess {
                    _uiState.update { it.copy(isCancelling = false, awaiting = it.awaiting - "comandaya_$orderId") }
                    onDone()
                }
                .onFailure { e -> _uiState.update { it.copy(isCancelling = false, error = e.message ?: "No se pudo cancelar.") } }
        }
    }

    private fun sendErrorMessage(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            m.isBlank() -> "No se pudo enviar a cocina. Volvé a intentar: no se duplica."
            m.contains("network", ignoreCase = true) || m.contains("UNAVAILABLE") ->
                "Sin conexión con cocina. Volvé a intentar: no se duplica."
            else -> m
        }
    }
}
