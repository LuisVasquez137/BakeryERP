package com.bakery.erp.presentation.pacheria

import com.bakery.erp.util.toDecimalOrNull
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.ProductRepository
import com.bakery.erp.domain.ProductionRepository
import com.bakery.erp.model.Branch
import com.bakery.erp.model.ExternalCustomer
import com.bakery.erp.model.BranchCapability
import com.bakery.erp.model.PacheriaDayAccess
import com.bakery.erp.model.PacheriaSchedule
import com.bakery.erp.model.Permission
import com.bakery.erp.model.Product
import com.bakery.erp.model.ProductionArea
import com.bakery.erp.model.ProductionLot
import com.bakery.erp.model.ProductionLotStatus
import com.bakery.erp.model.ProductionOrder
import com.bakery.erp.model.ProductionOrderLine
import com.bakery.erp.model.ProductionOrderStatus
import com.bakery.erp.model.User
import com.bakery.erp.model.area
import com.bakery.erp.model.canAccessBranch
import com.bakery.erp.model.hasPermission
import com.bakery.erp.model.pacheriaDayAccess
import com.bakery.erp.model.pacheriaLotId
import com.bakery.erp.model.pacheriaOrderId
import com.bakery.erp.model.pacheriaPlantOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/** Un día de la hoja semanal de una sucursal: lo que hay guardado y si se puede cambiar. */
data class PacheriaOrderDay(
    val date: LocalDate,
    val access: PacheriaDayAccess,
    val existing: ProductionOrder? = null,
    val existingLines: List<ProductionOrderLine> = emptyList()
)

/** Lo pedido por todas las sucursales para un día, para la pantalla de las pacheras. */
data class PacheriaProductionDay(
    val date: LocalDate,
    /** Cuándo empiezan (la víspera a la hora del día). */
    val startMillis: Long?,
    /** productId → total pedido (pedidos pendientes o ya en el lote). */
    val totals: Map<String, Double>,
    /** Nombre de sucursal → piezas pedidas. */
    val byBranch: List<Pair<String, Double>>,
    val lot: ProductionLot?
) {
    val totalPieces: Double get() = totals.values.sum()
}

data class PacheriaUiState(
    val isLoading: Boolean = true,
    val plant: Branch? = null,
    /** Paches activos, por nombre ("Pache papa pollo" junta los de papa). */
    val products: List<Product> = emptyList(),
    val sellingBranches: List<Branch> = emptyList(),
    val selectedBranchId: String? = null,
    /** Clientes que no son sucursal y piden paches (Jardines): los ve quien tiene la planta. */
    val customers: List<ExternalCustomer> = emptyList(),
    /** Si está elegido un cliente, la hoja es la suya (y [selectedBranchId] queda vacío). */
    val selectedCustomerId: String? = null,
    val schedule: PacheriaSchedule = PacheriaSchedule(),
    val weekMonday: LocalDate? = null,
    val days: List<PacheriaOrderDay> = emptyList(),
    /** Lo que se está escribiendo: fecha → producto → texto del campo. */
    val drafts: Map<LocalDate, Map<String, String>> = emptyMap(),
    val isSaving: Boolean = false,
    val production: List<PacheriaProductionDay> = emptyList(),
    val isProductionLoading: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    /**
     * Puede armar el lote: tiene acceso a la planta de la pachería. Sin esto el botón no sale
     * (una sucursal que solo pide no arma el lote de Bombero).
     */
    val canBuildLots: Boolean = false
) {
    val selectedBranch: Branch? get() = sellingBranches.firstOrNull { it.id == selectedBranchId }
    val selectedCustomer: ExternalCustomer? get() = customers.firstOrNull { it.id == selectedCustomerId }
    /** Hay a quién hacerle la hoja: una sucursal o un cliente. */
    val hasTarget: Boolean get() = selectedBranch != null || selectedCustomer != null
    val hasChanges: Boolean
        get() = days.any { day ->
            day.access == PacheriaDayAccess.EDITABLE && drafts[day.date].orEmpty().let { d ->
                products.any { p -> (d[p.id]?.toQty() ?: 0.0) != (day.existingQty(p.id)) }
            }
        }
}

internal fun String.toQty(): Double? = trim().takeIf { it.isNotEmpty() }?.toDecimalOrNull()

/** Lo guardado de un producto ese día (0 si no se pidió o el pedido está cancelado). */
fun PacheriaOrderDay.existingQty(productId: String): Double =
    if (existing == null || existing.status == ProductionOrderStatus.CANCELLED) 0.0
    else existingLines.filter { it.productId == productId }.sumOf { it.requestedQuantity }

/**
 * Pachería: la hoja semanal de cada sucursal (jueves y sábado de una vez) y lo que ven las
 * pacheras. Los pedidos son [ProductionOrder] de área PACHERIA con id fijo por sucursal y día
 * ([pacheriaOrderId]); el lote lo arma `ProductionViewModel.createAreaLot` y de ahí en adelante
 * es el mismo lote del pan (receta, conteo, terminar, despacho).
 */
class PacheriaViewModel(
    private val productionRepository: ProductionRepository,
    private val productRepository: ProductRepository,
    private val branchRepository: BranchRepository,
    private val externalCustomerRepository: com.bakery.erp.domain.ExternalCustomerRepository? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(PacheriaUiState())
    val uiState: StateFlow<PacheriaUiState> = _uiState.asStateFlow()

    private var companyId = ""
    private var user: User? = null
    private val tz: TimeZone get() = TimeZone.currentSystemDefault()
    private fun today(): LocalDate = Clock.System.now().toLocalDateTime(tz).date

    /** La encargada de la planta: puede cambiar después del cierre de la sucursal. */
    private fun isPlantUser(plant: Branch?): Boolean {
        val u = user ?: return false
        return plant != null && u.canAccessBranch(plant.id) && u.hasPermission(Permission.MANAGE_PRODUCTION_LOTS)
    }

    /** Ya es la hora en que entran las pacheras para ese día (o el día mismo, si no hay hora). */
    private fun productionStarted(schedule: PacheriaSchedule, delivery: LocalDate): Boolean {
        val start = schedule.startMillis(delivery, tz) ?: return today() >= delivery
        return Clock.System.now().toEpochMilliseconds() >= start
    }

    fun start(companyId: String, user: User) {
        this.companyId = companyId
        this.user = user
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            runCatching {
                coroutineScope {
                    val p = async { productRepository.getProducts(companyId) }
                    val b = async { branchRepository.getBranches(companyId) }
                    val c = async {
                        runCatching { externalCustomerRepository?.getCustomers(companyId) }.getOrNull().orEmpty()
                            .filter { it.active && it.ordersPaches }
                    }
                    Triple(p.await(), b.await(), c.await())
                }
            }.onSuccess { (allProducts, branches, payingCustomers) ->
                val products = allProducts
                    .filter { it.active && it.area == ProductionArea.PACHERIA }
                    .sortedBy { it.name.lowercase() }
                val plant = pacheriaPlantOf(allProducts, branches)
                val selling = branches.filter {
                    it.active && user.canAccessBranch(it.id) && BranchCapability.CAN_SELL in it.capabilities
                }.sortedBy { it.name.lowercase() }
                val keep = _uiState.value.selectedBranchId?.takeIf { id -> selling.any { it.id == id } }
                // Los clientes los pide la planta, que es la que les vende.
                val customers = if (plant != null && user.canAccessBranch(plant.id))
                    payingCustomers.sortedBy { it.name.lowercase() } else emptyList()
                val keepCustomer = _uiState.value.selectedCustomerId?.takeIf { id -> customers.any { it.id == id } }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        plant = plant,
                        canBuildLots = plant != null && user.canAccessBranch(plant.id) &&
                            user.hasPermission(Permission.MAKE_PACHES),
                        products = products,
                        sellingBranches = selling,
                        customers = customers,
                        selectedCustomerId = keepCustomer,
                        selectedBranchId = if (keepCustomer != null) null
                            else keep ?: selling.singleOrNull()?.takeIf { customers.isEmpty() }?.id,
                        weekMonday = it.weekMonday ?: it.schedule.defaultWeekMonday(today())
                    )
                }
                loadWeek()
            }.onFailure { e ->
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "No se pudo cargar la pachería") }
            }
        }
    }

    // Al cambiar de sucursal/cliente se vacía la hoja antes de leer: si la lectura tarda o falla
    // (sin internet), no deben quedar a la vista los números del anterior (20 nov 2026: se veían
    // los de Jardines con La Esperanza elegida).
    fun selectBranch(branchId: String) {
        _uiState.update { it.copy(selectedBranchId = branchId, selectedCustomerId = null, days = emptyList(), drafts = emptyMap()) }
        loadWeek()
    }

    fun selectCustomer(customerId: String) {
        _uiState.update { it.copy(selectedCustomerId = customerId, selectedBranchId = null, days = emptyList(), drafts = emptyMap()) }
        loadWeek()
    }

    /** La lectura en curso: una nueva la cancela, para que no gane la de otra hoja. */
    private var loadJob: kotlinx.coroutines.Job? = null

    /** El pedido del día para lo elegido: el de la sucursal o el del cliente. */
    private fun orderIdFor(st: PacheriaUiState, date: LocalDate): String? =
        st.selectedCustomer?.let { com.bakery.erp.model.pacheriaCustomerOrderId(it.id, date) }
            ?: st.selectedBranch?.let { pacheriaOrderId(it.id, date) }

    fun moveWeek(weeks: Int) {
        val monday = _uiState.value.weekMonday ?: return
        _uiState.update { it.copy(weekMonday = monday.plus(DatePeriod(days = 7 * weeks))) }
        loadWeek()
    }

    fun setQuantity(date: LocalDate, productId: String, text: String) {
        val clean = text.filter { it.isDigit() }.take(4)
        _uiState.update { st ->
            st.copy(drafts = st.drafts + (date to (st.drafts[date].orEmpty() + (productId to clean))))
        }
    }

    /** Lee los dos pedidos de la semana de la sucursal elegida (y si su día ya tiene lote). */
    fun loadWeek() {
        val st = _uiState.value
        val plant = st.plant ?: return
        if (!st.hasTarget) { _uiState.update { it.copy(days = emptyList(), drafts = emptyMap()) }; return }
        val monday = st.weekMonday ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                coroutineScope {
                    st.schedule.deliveryDatesOfWeek(monday).map { date ->
                        async {
                            val order = productionRepository.getOrder(companyId, orderIdFor(st, date)!!)
                            val lines = if (order != null) productionRepository.getOrderLines(companyId, order.id) else emptyList()
                            val lot = productionRepository.getLot(companyId, pacheriaLotId(plant.id, date))
                                ?.takeIf { it.status != ProductionLotStatus.CANCELLED }
                            val access = pacheriaDayAccess(st.schedule, today(), date, isPlantUser(plant), lot != null, productionStarted(st.schedule, date))
                            PacheriaOrderDay(date, access, order, lines)
                        }
                    }.awaitAll()
                }
            }.onSuccess { days ->
                val drafts = days.associate { day ->
                    day.date to st.products.associate { p ->
                        p.id to day.existingQty(p.id).takeIf { it > 0.0 }?.let { q -> q.toLong().toString() }.orEmpty()
                    }
                }
                _uiState.update { it.copy(isLoading = false, days = days, drafts = drafts) }
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                _uiState.update {
                    it.copy(isLoading = false, error = "No se pudo leer el pedido. Revisa el internet e intenta de nuevo.")
                }
            }
        }
    }

    /**
     * Guarda los días que se pueden cambiar. Cada día es su propio pedido con id fijo: lo vacío
     * cancela el que había (si había), lo demás lo crea o reemplaza sus líneas.
     *
     * Antes de escribir se vuelve a mirar si ya hay lote ese día: la pachera pudo armarlo
     * mientras la hoja estaba abierta, y un pedido cambiado después no entraría al lote.
     */
    fun save() {
        val st = _uiState.value
        val u = user ?: return
        val plant = st.plant ?: return
        val customer = st.selectedCustomer
        // Un cliente se lo vende la planta.
        val branch = if (customer != null) plant else st.selectedBranch ?: return
        if (st.isSaving) return
        _uiState.update { it.copy(isSaving = true, error = null, message = null) }
        viewModelScope.launch {
            val uploads = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()
            runCatching {
                var saved = 0
                for (day in st.days) {
                    if (day.access != PacheriaDayAccess.EDITABLE) continue
                    val draft = st.drafts[day.date].orEmpty()
                    val unchanged = st.products.all { p -> (draft[p.id]?.toQty() ?: 0.0) == day.existingQty(p.id) }
                    if (unchanged) continue
                    // Se revalida con datos frescos: hora (cierre) y lote.
                    val lot = productionRepository.getLot(companyId, pacheriaLotId(plant.id, day.date))
                        ?.takeIf { it.status != ProductionLotStatus.CANCELLED }
                    val access = pacheriaDayAccess(st.schedule, today(), day.date, isPlantUser(plant), lot != null, productionStarted(st.schedule, day.date))
                    if (access != PacheriaDayAccess.EDITABLE) {
                        error("El pedido del ${dayName(day.date)} ya no se puede cambiar" +
                            if (lot != null) ": la pachería ya armó el lote." else ".")
                    }
                    val lines = st.products.mapNotNull { p ->
                        val q = draft[p.id]?.toQty() ?: 0.0
                        if (q <= 0.0) null else ProductionOrderLine(
                            id = p.id,
                            productId = p.id,
                            productName = p.name,
                            requestedQuantity = q,
                            productUnit = p.unit
                        )
                    }
                    val id = orderIdFor(st, day.date) ?: continue
                    // Sin internet getOrder da null: entonces vale lo que se leyó al abrir la hoja.
                    val current = productionRepository.getOrder(companyId, id) ?: day.existing
                    val knownLineIds = day.existingLines.map { it.id }.toSet()
                    if (lines.isEmpty()) {
                        if (current != null && current.status == ProductionOrderStatus.PENDING) {
                            uploads += productionRepository.queuePacheriaOrder(
                                companyId, current.copy(status = ProductionOrderStatus.CANCELLED), emptyList(), knownLineIds
                            )
                            saved++
                        }
                        continue
                    }
                    val order = ProductionOrder(
                        id = id,
                        sellingBranchId = branch.id,
                        sellingBranchName = branch.name,
                        producingBranchId = plant.id,
                        producingBranchName = plant.name,
                        requestedDate = day.date.atStartOfDayIn(tz).toEpochMilliseconds(),
                        productionArea = ProductionArea.PACHERIA,
                        status = ProductionOrderStatus.PENDING,
                        createdByUserId = current?.createdByUserId?.ifEmpty { null } ?: u.id,
                        createdByUserName = current?.createdByUserName?.ifEmpty { null } ?: u.displayName.ifEmpty { u.email },
                        createdAt = current?.createdAt ?: 0L,
                        customerId = customer?.id.orEmpty(),
                        customerName = customer?.name.orEmpty()
                    )
                    uploads += productionRepository.queuePacheriaOrder(companyId, order, lines, knownLineIds)
                    saved++
                }
                saved
            }.onSuccess { n ->
                if (n == 0) {
                    _uiState.update { it.copy(isSaving = false, message = "No había cambios") }
                    return@onSuccess
                }
                // El pedido ya quedó en el teléfono. Se espera un momento al servidor; sin señal
                // no se deja la hoja bloqueada: Firestore lo sube solo cuando vuelva.
                val confirmed = withTimeoutOrNull(SERVER_WAIT_MS) { runCatching { uploads.awaitAll() } }
                when {
                    confirmed == null -> {
                        _uiState.update {
                            it.copy(isSaving = false, message = "Sin internet: el pedido quedó en este teléfono y se sube solo cuando vuelva la señal")
                        }
                        viewModelScope.launch {
                            val error = runCatching { uploads.awaitAll() }.exceptionOrNull()
                            _uiState.update {
                                if (error != null) it.copy(error = "No se pudo subir el pedido de paches: ${error.message}")
                                else it.copy(message = "Pedido de paches subido")
                            }
                        }
                    }
                    confirmed.isFailure -> _uiState.update {
                        it.copy(isSaving = false, error = confirmed.exceptionOrNull()?.message ?: "No se pudo guardar")
                    }
                    else -> _uiState.update { it.copy(isSaving = false, message = "Pedido de paches guardado") }
                }
                loadWeek()
            }.onFailure { e ->
                _uiState.update { it.copy(isSaving = false, error = e.message ?: "No se pudo guardar") }
                loadWeek()
            }
        }
    }

    /**
     * Lo de las pacheras: los próximos días de reparto (desde hoy, dos semanas) con lo que
     * pidieron todas las sucursales, por producto y por sucursal, y el lote si ya se armó.
     */
    fun loadProduction() {
        val st = _uiState.value
        val plant = st.plant ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isProductionLoading = true) }
            runCatching {
                val today = today()
                val monday = st.schedule.mondayOf(today)
                val dates = (st.schedule.deliveryDatesOfWeek(monday) +
                    st.schedule.deliveryDatesOfWeek(monday.plus(DatePeriod(days = 7))))
                    .filter { it >= today }
                // Una sola lectura de pedidos de la planta; lo de cada día se filtra aquí.
                val all = productionRepository.getOrdersForProducingBranchInRange(
                    companyId, plant.id,
                    dates.minOf { it }.atStartOfDayIn(tz).toEpochMilliseconds(),
                    dates.maxOf { it }.plus(DatePeriod(days = 1)).atStartOfDayIn(tz).toEpochMilliseconds()
                ).filter {
                    it.productionArea == ProductionArea.PACHERIA && it.status != ProductionOrderStatus.CANCELLED
                }
                coroutineScope {
                    dates.map { date ->
                        async {
                            val orders = all.filter {
                                kotlin.time.Instant.fromEpochMilliseconds(it.requestedDate).toLocalDateTime(tz).date == date
                            }
                            val linesByOrder = orders.map { o -> async { o to productionRepository.getOrderLines(companyId, o.id) } }.awaitAll()
                            val totals = HashMap<String, Double>()
                            linesByOrder.forEach { (_, lines) ->
                                lines.forEach { l -> totals[l.productId] = (totals[l.productId] ?: 0.0) + l.requestedQuantity }
                            }
                            val byBranch = linesByOrder
                                .map { (o, lines) ->
                                    // Pedido de cliente sin nombre guardado: el de su ficha.
                                    val label = if (o.isForCustomer && o.customerName.isEmpty())
                                        st.customers.firstOrNull { it.id == o.customerId }?.name ?: o.destinationLabel
                                    else o.destinationLabel
                                    label to lines.sumOf { it.requestedQuantity }
                                }
                                .filter { it.second > 0.0 }
                                .sortedBy { it.first.lowercase() }
                            val lot = productionRepository.getLot(companyId, pacheriaLotId(plant.id, date))
                                ?.takeIf { it.status != ProductionLotStatus.CANCELLED }
                            PacheriaProductionDay(date, st.schedule.startMillis(date, tz), totals, byBranch, lot)
                        }
                    }.awaitAll()
                }
            }.onSuccess { all ->
                // Solo los días con pedidos o lote; el próximo día de reparto siempre, aunque
                // esté vacío, para que las pacheras sepan que nadie ha pedido todavía.
                val days = all.filterIndexed { i, d -> i == 0 || d.totals.isNotEmpty() || d.lot != null }
                _uiState.update { it.copy(isProductionLoading = false, production = days) }
            }.onFailure { e ->
                _uiState.update { it.copy(isProductionLoading = false, error = e.message ?: "No se pudo cargar") }
            }
        }
    }

    fun clearMessages() = _uiState.update { it.copy(message = null, error = null) }
}

/** Cuánto se espera al servidor al guardar antes de soltar la hoja (sin señal, sigue en cola). */
private const val SERVER_WAIT_MS = 6_000L

private val DAY_NAMES =listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
private val MONTHS = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

internal fun dayName(date: LocalDate): String = DAY_NAMES[date.dayOfWeek.ordinal]
internal fun dayLabel(date: LocalDate): String = "${dayName(date)} ${date.dayOfMonth} ${MONTHS[date.monthNumber - 1]}"
