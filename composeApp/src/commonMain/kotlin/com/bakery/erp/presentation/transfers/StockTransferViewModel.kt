package com.bakery.erp.presentation.transfers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.FinishedStockRepository
import com.bakery.erp.domain.IngredientRepository
import com.bakery.erp.domain.NotificationRepository
import com.bakery.erp.domain.ProductRepository
import com.bakery.erp.domain.StockTransferRepository
import com.bakery.erp.model.AppNotification
import com.bakery.erp.model.Branch
import com.bakery.erp.model.FinishedProductStock
import com.bakery.erp.model.Ingredient
import com.bakery.erp.model.NotificationTarget
import com.bakery.erp.model.NotificationType
import com.bakery.erp.model.Permission
import com.bakery.erp.model.Product
import com.bakery.erp.model.StockTransfer
import com.bakery.erp.model.User
import com.bakery.erp.model.canAccessBranch
import com.bakery.erp.model.isTransferable
import com.bakery.erp.model.hasOwnFinishedStock
import com.bakery.erp.model.quantityLabel
import com.bakery.erp.model.requestedLabel
import com.bakery.erp.model.stockTransferSendError
import com.bakery.erp.model.stockTransferRequestError
import com.bakery.erp.model.sendingRequest
import com.bakery.erp.model.shortOfRequest
import com.bakery.erp.model.linesSummary
import com.bakery.erp.model.tripTitle
import com.bakery.erp.util.fmtTrim
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class StockTransferUiState(
    /** Sucursales activas: cualquiera puede ser destino. */
    val branches: List<Branch> = emptyList(),
    /** Productos activos (pan, pasteles, porciones, reventa). */
    val products: List<Product> = emptyList(),
    /** Insumos que llevan existencias ([isTransferable]). */
    val ingredients: List<Ingredient> = emptyList(),
    /** Stock del origen elegido, para mostrar cuánto hay y avisar si se manda de más. */
    val originProductStock: Map<String, FinishedProductStock> = emptyMap(),
    val originIngredientStock: Map<String, Double> = emptyMap(),
    val isFormLoading: Boolean = false,
    val isBusy: Boolean = false,
    val list: List<StockTransfer> = emptyList(),
    val isListLoading: Boolean = false,
    val selected: StockTransfer? = null,
    val isDetailLoading: Boolean = false,
    /** Id del traslado recién enviado: el formulario navega a su detalle. */
    val sentId: String? = null,
    val error: String? = null,
    val notice: String? = null,
    /** "Te queda poco" del pedido de pan: sucursal para la que se calculó y lo que tiene bajo. */
    val restockBranchId: String = "",
    val restockReminders: List<com.bakery.erp.model.RestockReminder> = emptyList(),
    val isRestockLoading: Boolean = false,
    /** "Te lo están pidiendo" del pedido de la planta: planta para la que se calculó. */
    val plantDemandBranchId: String = "",
    val plantDemand: List<com.bakery.erp.model.PlantDemand> = emptyList(),
    /**
     * Pan base → sus bolsas / cajitas (`model/PackCount.kt`). [products] no trae las
     * presentaciones (no tienen inventario propio), así que se arman aparte del catálogo completo.
     */
    val packOptions: Map<String, List<com.bakery.erp.model.PackOption>> = emptyMap()
)

/** Traslados de inventario entre sucursales. Ver `model/StockTransfer.kt`. */
class StockTransferViewModel(
    private val repository: StockTransferRepository,
    private val branchRepository: BranchRepository,
    private val productRepository: ProductRepository,
    private val ingredientRepository: IngredientRepository,
    private val finishedStockRepository: FinishedStockRepository,
    private val notificationRepository: NotificationRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(StockTransferUiState())
    val uiState: StateFlow<StockTransferUiState> = _uiState.asStateFlow()

    fun loadBranches(companyId: String) {
        if (_uiState.value.branches.isNotEmpty()) return
        viewModelScope.launch {
            runCatching { branchRepository.getBranches(companyId) }
                .onSuccess { all -> _uiState.update { it.copy(branches = all.filter { b -> b.active }.sortedBy { b -> b.name }) } }
                .onFailure { e -> _uiState.update { it.copy(error = e.message) } }
        }
    }

    /** Sucursales desde las que [user] puede enviar. */
    fun originsFor(user: User): List<Branch> =
        _uiState.value.branches.filter { user.canAccessBranch(it.id) }

    /** Catálogo (una vez) y stock del origen (cada vez que cambia). */
    fun prepareForm(companyId: String, originBranchId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isFormLoading = true, error = null) }
            runCatching {
                if (_uiState.value.branches.isEmpty()) {
                    val all = branchRepository.getBranches(companyId).filter { it.active }.sortedBy { it.name }
                    _uiState.update { it.copy(branches = all) }
                }
                // Al abrir el form (todavía sin origen) se relee el catálogo: el VM vive toda la
                // sesión y un producto recién marcado "para existencia" no salía en el pedido.
                if (originBranchId.isEmpty() || _uiState.value.products.isEmpty() || _uiState.value.ingredients.isEmpty()) {
                    // El huevo vende del insumo y la bolsa x5 del pan base: trasladarlos como
                    // producto movía un saldo de terminado que la venta no toca (9 nov, cartones
                    // Democracia → Calvario). El huevo se traslada como el insumo Huevos.
                    val catalog = productRepository.getProducts(companyId)
                    val products = catalog
                        .filter { it.active && it.hasOwnFinishedStock }.sortedBy { it.name.lowercase() }
                    val ingredients = ingredientRepository.getIngredients(companyId).filter { it.isTransferable() }
                        .sortedBy { it.name.lowercase() }
                    _uiState.update {
                        it.copy(products = products, ingredients = ingredients,
                            packOptions = com.bakery.erp.model.packOptionsByBase(catalog))
                    }
                }
                if (originBranchId.isEmpty()) emptyMap<String, FinishedProductStock>() to emptyMap()
                else finishedStockRepository.getStocksForBranch(companyId, originBranchId).associateBy { it.productId } to
                    ingredientRepository.getBranchStocksForBranch(companyId, originBranchId)
            }.onSuccess { (products, ingredients) ->
                _uiState.update {
                    it.copy(isFormLoading = false, originProductStock = products, originIngredientStock = ingredients)
                }
            }.onFailure { e -> _uiState.update { it.copy(isFormLoading = false, error = e.message) } }
        }
    }

    fun send(companyId: String, draft: StockTransfer, user: User) {
        if (_uiState.value.isBusy) return
        stockTransferSendError(draft)?.let { msg -> _uiState.update { it.copy(error = msg) }; return }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching {
                val saved = repository.send(companyId, draft.copy(
                    sentByUserId = user.id,
                    sentByName = user.displayName,
                    sentByEmployeeId = user.operatorEmployeeId
                ))
                notify(companyId, user, saved,
                    title = "Traslado en camino de ${saved.originBranchName}",
                    body = summary(saved) + saved.note.takeIf { it.isNotBlank() }?.let { ". $it" }.orEmpty(),
                    branchId = saved.destinationBranchId,
                    permission = Permission.RECEIVE_DISPATCH)
                saved
            }.onSuccess { saved ->
                _uiState.update {
                    it.copy(
                        isBusy = false, sentId = saved.id, selected = saved,
                        list = listOf(saved) + it.list.filter { t -> t.id != saved.id },
                        notice = "Traslado ${saved.folio} enviado a ${saved.destinationBranchName}"
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isBusy = false, error = e.message ?: "No se pudo enviar") } }
        }
    }

    /**
     * La sucursal pide (pan molde, rosca, pan tostado) para un día y un viaje. No mueve stock:
     * se avisa a quien lo tiene para que lo prepare antes de que pase el camión.
     */
    /**
     * Las bolsas / cajitas del catálogo para quien RECIBE (no pasa por [prepareForm]): para
     * contar lo que llegó en la misma presentación en que lo mandaron. Una vez por sesión.
     */
    fun ensurePackOptions(companyId: String) {
        if (companyId.isEmpty() || _uiState.value.packOptions.isNotEmpty()) return
        viewModelScope.launch {
            runCatching { productRepository.getProducts(companyId) }.onSuccess { catalog ->
                _uiState.update { it.copy(packOptions = com.bakery.erp.model.packOptionsByBase(catalog)) }
            }
        }
    }

    fun request(companyId: String, draft: StockTransfer, user: User) {
        if (_uiState.value.isBusy) return
        stockTransferRequestError(draft)?.let { msg -> _uiState.update { it.copy(error = msg) }; return }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching {
                val saved = repository.request(companyId, draft.copy(
                    requestedByUserId = user.id,
                    requestedByName = user.displayName
                ))
                notify(companyId, user, saved,
                    title = "${saved.destinationBranchName} pide ${tripLabel(saved)}",
                    body = saved.linesSummary() + saved.note.takeIf { it.isNotBlank() }?.let { ". $it" }.orEmpty(),
                    branchId = saved.originBranchId,
                    permission = Permission.SEND_STOCK_TRANSFER)
                saved
            }.onSuccess { saved ->
                _uiState.update {
                    it.copy(
                        isBusy = false, sentId = saved.id, selected = saved,
                        list = listOf(saved) + it.list.filter { t -> t.id != saved.id },
                        notice = "Pedido ${saved.folio} enviado a ${saved.originBranchName}"
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isBusy = false, error = e.message ?: "No se pudo pedir") } }
        }
    }

    /**
     * Quien tiene el pan manda el pedido con [sent] (lo que de verdad va, por línea). Desde ahí
     * es un traslado en camino como cualquiera: sale del stock del origen y el destino lo cuenta.
     */
    fun sendRequest(
        companyId: String, request: StockTransfer, sent: List<Double>, user: User,
        sentPacks: List<List<com.bakery.erp.model.PackCount>> = emptyList()
    ) {
        if (_uiState.value.isBusy) return
        val draft = request.sendingRequest(sent, sentPacks)
        stockTransferSendError(draft)?.let { msg -> _uiState.update { it.copy(error = msg) }; return }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching {
                val saved = repository.send(companyId, draft.copy(
                    sentByUserId = user.id,
                    sentByName = user.displayName,
                    sentByEmployeeId = user.operatorEmployeeId
                ))
                val short = saved.shortOfRequest
                notify(companyId, user, saved,
                    title = "Tu pedido ${saved.folio} ya salió de ${saved.originBranchName}",
                    body = summary(saved) + if (short.isEmpty()) "" else
                        ". Va menos de lo pedido: " + short.joinToString { "${it.itemName} ${it.quantityLabel()} de ${it.requestedLabel()}" },
                    branchId = saved.destinationBranchId,
                    permission = Permission.RECEIVE_DISPATCH)
                saved
            }.onSuccess { saved -> replace(saved, "Pedido ${saved.folio} enviado a ${saved.destinationBranchName}") }
                .onFailure { e -> _uiState.update { it.copy(isBusy = false, error = e.message ?: "No se pudo enviar") } }
        }
    }

    private fun tripLabel(t: StockTransfer): String = "para ${forDateLabel(t.forDate)} en el ${tripTitle(t.trip)}"

    private var listJob: Job? = null

    /**
     * Escucha la lista mientras la pantalla está abierta: la sucursal que recibe ve aparecer
     * el envío, y el origen ve cuándo lo recibieron, sin salir y volver a entrar. Cambiar de
     * sucursal o de período reemplaza la escucha anterior; [stopObservingList] la suelta.
     */
    fun loadList(companyId: String, user: User, branchId: String, fromMillis: Long) {
        listJob?.cancel()
        val ids = if (branchId.isNotEmpty()) listOf(branchId)
                  else if (user.branchIds.isEmpty()) emptyList()
                  else user.branchIds
        _uiState.update { it.copy(isListLoading = true, error = null) }
        listJob = viewModelScope.launch {
            repository.observeForBranches(companyId, ids, fromMillis)
                .catch { e -> _uiState.update { it.copy(isListLoading = false, error = e.message) } }
                .collect { all ->
                    val list = all.filter {
                        user.canAccessBranch(it.originBranchId) || user.canAccessBranch(it.destinationBranchId)
                    }
                    _uiState.update { it.copy(isListLoading = false, list = list) }
                }
        }
    }

    fun stopObservingList() {
        listJob?.cancel()
        listJob = null
    }

    fun loadDetail(companyId: String, transferId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isDetailLoading = it.selected?.id != transferId, error = null) }
            runCatching { repository.get(companyId, transferId) }
                .onSuccess { t ->
                    _uiState.update {
                        it.copy(isDetailLoading = false, selected = t, error = if (t == null) "No se encontró el traslado" else null)
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(isDetailLoading = false, error = e.message) } }
        }
    }

    fun receive(companyId: String, transfer: StockTransfer, received: List<Double>, note: String, user: User) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching {
                val updated = repository.receive(
                    companyId, transfer.id, received, user.id, user.displayName, user.operatorEmployeeId, note
                )
                // Al origen (y al dueño) solo si faltó algo: si llegó completo no hay nada que decidir.
                if (updated.shortages.isNotEmpty()) {
                    notify(companyId, user, updated,
                        title = "Traslado ${updated.folio} llegó incompleto",
                        body = "${updated.destinationBranchName} recibió menos: " +
                            updated.shortages.joinToString { "faltó ${it.shortage.fmtTrim()} ${it.unit} de ${it.itemName}" } +
                            updated.receiveNote.takeIf { it.isNotBlank() }?.let { ". $it" }.orEmpty(),
                        branchId = updated.originBranchId,
                        permission = Permission.SEND_STOCK_TRANSFER)
                }
                updated
            }.onSuccess { updated -> replace(updated, "Traslado ${updated.folio} recibido") }
                .onFailure { e -> _uiState.update { it.copy(isBusy = false, error = e.message ?: "No se pudo recibir") } }
        }
    }

    fun cancel(companyId: String, transfer: StockTransfer, reason: String, user: User) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching {
                val wasRequest = transfer.isRequested
                val updated = repository.cancel(companyId, transfer.id, user.id, user.displayName, reason)
                val why = reason.trim().takeIf { it.isNotEmpty() }?.let { ". $it" }.orEmpty()
                // A la otra punta, para que nadie se quede esperando ni preparando algo que no va.
                val byRequester = wasRequest && user.canAccessBranch(updated.destinationBranchId) &&
                    !user.canAccessBranch(updated.originBranchId)
                when {
                    byRequester -> notify(companyId, user, updated,
                        title = "${updated.destinationBranchName} canceló su pedido ${updated.folio}",
                        body = updated.linesSummary() + why,
                        branchId = updated.originBranchId,
                        permission = Permission.SEND_STOCK_TRANSFER)
                    wasRequest -> notify(companyId, user, updated,
                        title = "${updated.originBranchName} no puede mandar tu pedido ${updated.folio}",
                        body = updated.linesSummary() + why,
                        branchId = updated.destinationBranchId,
                        permission = Permission.RECEIVE_DISPATCH)
                    else -> notify(companyId, user, updated,
                        title = "Traslado ${updated.folio} cancelado",
                        body = "${updated.originBranchName} canceló el envío: " + summary(updated) + why,
                        branchId = updated.destinationBranchId,
                        permission = Permission.RECEIVE_DISPATCH)
                }
                wasRequest to updated
            }.onSuccess { (wasRequest, updated) ->
                replace(updated,
                    if (wasRequest) "Pedido ${updated.folio} cancelado"
                    else "Traslado ${updated.folio} cancelado: el inventario volvió a ${updated.originBranchName}")
            }
                .onFailure { e -> _uiState.update { it.copy(isBusy = false, error = e.message ?: "No se pudo cancelar") } }
        }
    }

    private fun replace(updated: StockTransfer, notice: String) {
        _uiState.update {
            it.copy(
                isBusy = false, selected = updated, notice = notice,
                list = it.list.map { t -> if (t.id == updated.id) updated else t }
            )
        }
    }

    /**
     * "Te queda poco" para el pedido de pan de [branchId] (ver `model/RestockReminder.kt`): su
     * saldo de lo que se hace para existencia contra el mínimo de cada producto, y las
     * solicitudes que ya tiene sin enviar. Se relee cada vez que se abre el pedido.
     */
    fun loadRestockReminders(companyId: String, branchId: String) {
        if (companyId.isEmpty() || branchId.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRestockLoading = true, restockBranchId = branchId, restockReminders = emptyList()) }
            runCatching {
                val branches = branchRepository.getBranches(companyId).filter { it.active }
                val branch = branches.firstOrNull { it.id == branchId } ?: return@runCatching emptyList()
                val products = productRepository.getProducts(companyId)
                val stock = finishedStockRepository.getStocksForBranch(companyId, branchId)
                    .associate { it.productId to it.currentStock }
                // Los pedidos abiertos vienen siempre, sin importar el rango.
                val open = repository.getForBranches(companyId, listOf(branchId), 0L, 0L)
                com.bakery.erp.model.restockRemindersFor(branch, products, branches, { stock[it] }, open)
            }.onSuccess { list ->
                _uiState.update {
                    if (it.restockBranchId != branchId) it
                    else it.copy(isRestockLoading = false, restockReminders = list)
                }
            }.onFailure { _uiState.update { it.copy(isRestockLoading = false) } }
        }
    }

    /**
     * "Te lo están pidiendo" para el pedido de [plantId] (ver `PlantDemand`): las solicitudes sin
     * enviar que le hicieron las sucursales de [products] (lo de existencia de su pedido) y lo que
     * la planta tiene de cada uno. Se relee cada vez que se abre el pedido.
     */
    fun loadPlantDemand(companyId: String, plantId: String, products: List<Product>) {
        if (companyId.isEmpty() || plantId.isEmpty()) return
        val stockProducts = products.filter { it.isMadeForStock }
        if (stockProducts.isEmpty()) {
            _uiState.update { it.copy(plantDemandBranchId = plantId, plantDemand = emptyList()) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(plantDemandBranchId = plantId, plantDemand = emptyList()) }
            runCatching {
                // Los pedidos abiertos vienen siempre, sin importar el rango.
                val open = repository.getForBranches(companyId, listOf(plantId), 0L, 0L)
                val stock = finishedStockRepository.getStocksForBranch(companyId, plantId)
                    .associate { it.productId to it.currentStock }
                com.bakery.erp.model.plantDemandFor(plantId, stockProducts, open) { stock[it] }
            }.onSuccess { list ->
                _uiState.update { if (it.plantDemandBranchId != plantId) it else it.copy(plantDemand = list) }
            }
        }
    }

    /**
     * Lo elegido en "Te queda poco" se vuelve una solicitud por planta, para el día del pedido
     * de pan y el viaje que eligió la encargada. Queda PEDIDA hasta que la planta la envíe y la
     * sucursal la reciba: nada se acepta solo. Mismo aviso a la planta que una solicitud a mano.
     */
    fun requestRestock(
        companyId: String,
        user: User,
        destinationBranchId: String,
        forDate: Long,
        trip: Int,
        picks: Map<String, Double?>,
        packs: Map<String, List<com.bakery.erp.model.PackCount>> = emptyMap()
    ) {
        val st = _uiState.value
        if (picks.isEmpty() || st.restockBranchId != destinationBranchId) return
        viewModelScope.launch {
            runCatching {
                val destination = branchRepository.getBranches(companyId).firstOrNull { it.id == destinationBranchId }
                    ?: error("No se encontró la sucursal")
                val drafts = com.bakery.erp.model.restockRequestsFor(destination, st.restockReminders, picks, forDate, trip, packs)
                drafts.map { draft ->
                    val saved = repository.request(companyId, draft.copy(
                        requestedByUserId = user.id,
                        requestedByName = user.displayName
                    ))
                    notify(companyId, user, saved,
                        title = "${saved.destinationBranchName} pide ${tripLabel(saved)}",
                        body = saved.linesSummary() + ". Lo pidió junto con el pan.",
                        branchId = saved.originBranchId,
                        permission = Permission.SEND_STOCK_TRANSFER)
                    saved
                }
            }.onSuccess { saved ->
                if (saved.isNotEmpty()) _uiState.update {
                    it.copy(
                        list = saved + it.list.filter { t -> saved.none { s -> s.id == t.id } },
                        notice = "Solicitud enviada a " + saved.joinToString { s -> s.originBranchName }
                    )
                }
                loadRestockReminders(companyId, destinationBranchId)
            }.onFailure { e ->
                _uiState.update { it.copy(error = "El pan se pidió, pero la solicitud de existencia no: ${e.message}") }
            }
        }
    }

    private fun summary(t: StockTransfer): String =
        t.lines.take(4).joinToString { "${it.quantityLabel()} ${it.itemName}" } +
            if (t.lines.size > 4) " y ${t.lines.size - 4} más" else ""

    private suspend fun notify(
        companyId: String, by: User, t: StockTransfer,
        title: String, body: String, branchId: String, permission: Permission
    ) {
        runCatching {
            notificationRepository.push(companyId, AppNotification(
                type = NotificationType.STOCK_TRANSFER,
                title = title,
                body = body,
                targetBranchIds = listOf(branchId),
                requiredPermission = permission.name,
                targetScreen = NotificationTarget.STOCK_TRANSFER_DETAIL,
                targetId = t.id,
                createdByUserId = by.id,
                createdByUserName = by.displayName
            ))
        }
    }

    fun consumeSentId() { _uiState.update { it.copy(sentId = null) } }
    fun clearNotice() { _uiState.update { it.copy(notice = null) } }
    fun clearError() { _uiState.update { it.copy(error = null) } }
}
