package com.bakery.erp.presentation.pos

import com.bakery.erp.util.toDecimalOrNull
import com.bakery.erp.ui.LocalPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.AuthRepository
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.CashSessionRepository
import com.bakery.erp.domain.ConnectionStatus
import com.bakery.erp.domain.FinishedStockRepository
import com.bakery.erp.domain.IngredientRepository
import com.bakery.erp.domain.POSCategoryRepository
import com.bakery.erp.domain.PackagingItemRepository
import com.bakery.erp.domain.PriceListRepository
import com.bakery.erp.domain.ProductRepository
import com.bakery.erp.domain.ReceiptPrinter
import com.bakery.erp.domain.SaleRepository
import com.bakery.erp.model.Branch
import com.bakery.erp.model.ingredientUnitsFor
import com.bakery.erp.model.CashSession
import com.bakery.erp.model.isOperatedBy
import com.bakery.erp.model.expectedCashNow
import com.bakery.erp.model.CheckoutPayment
import com.bakery.erp.model.CheckoutRecord
import com.bakery.erp.model.checkoutsFromSales
import com.bakery.erp.model.FinishedProductStock
import com.bakery.erp.model.isIngredientBacked
import com.bakery.erp.model.isPresentation
import com.bakery.erp.model.POSCategory
import com.bakery.erp.model.PackagingItem
import com.bakery.erp.model.itemsSummary
import com.bakery.erp.model.total
import com.bakery.erp.model.groupDisplayName
import com.bakery.erp.model.PriceList
import com.bakery.erp.model.PriceListType
import com.bakery.erp.model.Product
import com.bakery.erp.model.shouldOfferPortioning
import com.bakery.erp.model.ReceiptData
import com.bakery.erp.model.ReceiptLine
import com.bakery.erp.model.Sale
import com.bakery.erp.model.effectivePaymentBreakdown
import com.bakery.erp.model.SaleLine
import com.bakery.erp.model.SaleLinePriceSource
import com.bakery.erp.model.deliverableItems
import com.bakery.erp.model.SalePaymentMethod
import com.bakery.erp.model.minimumProblem
import com.bakery.erp.model.surchargeFor
import com.bakery.erp.model.surchargeDescription
import com.bakery.erp.model.User
import com.bakery.erp.util.fmtMoney
import com.bakery.erp.util.fmtTrim
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.bakery.erp.util.offMain
import kotlinx.coroutines.withTimeoutOrNull
import com.bakery.erp.model.FelCertifyResult
import com.bakery.erp.model.ExternalCustomer
import com.bakery.erp.model.ExternalCustomerType
import com.bakery.erp.model.ResellerRegistrationStatus
import com.bakery.erp.domain.ExternalCustomerRepository
import com.bakery.erp.domain.PriceSource
import com.bakery.erp.domain.ResolvedPrice
import com.bakery.erp.domain.groupListPrice
import com.bakery.erp.domain.resolveListPrices
import com.bakery.erp.model.FelInvoiceRequest
import com.bakery.erp.model.FelInvoiceStatus
import com.bakery.erp.model.felReceptorProblem
import com.bakery.erp.model.acceptsDeposit

/**
 * Línea del carrito antes de confirmar la venta. Vive solo en memoria del ViewModel.
 * Cuando se confirma se convierte en [SaleLine]. Vende un producto concreto ([productId]) o
 * un grupo de precio ([quickGroupId], "Pan Q0.50"): en ése [productId] va vacío y el
 * inventario lo reparte el conteo de cierre.
 */
data class CartLine(
    val key: String,                    // único en el carrito
    val productId: String,
    val productName: String,
    val quantity: Double = 0.0,
    val unitPrice: Double = 0.0,
    val priceListId: String = "",
    val priceSource: String = SaleLinePriceSource.PRODUCT_SALE_PRICE,
    val quickGroupId: String = "",
    /**
     * Cuenta del restaurante (ComandaYa) que el cliente paga junto con su pan. No es una
     * línea de venta nueva: al cobrar, esa venta ya existente se da por recibida en esta caja.
     */
    val pendingSaleId: String = "",
    /** Empaque cobrado (la bolsa): sin producto ni inventario. Ver [PackagingItem]. */
    val packagingItemId: String = "",
    /** Recargo por tarjeta. Nunca está en el carrito visible: se agrega al cobrar. */
    val cardSurcharge: Boolean = false,
    /** Oferta aplicada por la caja ([priceCartWithPromotions]); [listUnitPrice] = el normal. */
    val promotionId: String = "",
    val listUnitPrice: Double = 0.0,
    /** Combo en el que entró esta línea ([applyCombosToCart]). Vacío = no va en combo. */
    val comboName: String = ""
) {
    val subtotal: Double get() = quantity * unitPrice
    val isGroup: Boolean get() = quickGroupId.isNotEmpty()
    val isRestaurant: Boolean get() = pendingSaleId.isNotEmpty()
    val isPackaging: Boolean get() = packagingItemId.isNotEmpty()
    /** Tiene un producto con existencia contra la cual avisar sobreventa. */
    val hasProductStock: Boolean get() = !isGroup && !isRestaurant && !isPackaging
    /** Descuenta o mueve algo del mostrador (no es una cuenta del restaurante). */
    val isBakery: Boolean get() = !isRestaurant
}

data class POSUiState(
    val branch: Branch? = null,
    val session: CashSession? = null,
    val products: List<Product> = emptyList(),
    val productsById: Map<String, Product> = emptyMap(),
    val stocksByProductId: Map<String, FinishedProductStock> = emptyMap(),
    /**
     * Existencias de insumos de la sucursal, para los productos respaldados por uno.
     * Se carga una vez al abrir la caja —una sola consulta por sucursal— en vez de
     * observarse: el aviso de sobreventa es orientativo y no justifica un listener más.
     */
    val ingredientStockByIngredientId: Map<String, Double> = emptyMap(),
    /** Costo por unidad del insumo (Q por huevo), de su presentación predeterminada. */
    val ingredientUnitCostById: Map<String, Double> = emptyMap(),
    val posCategories: List<POSCategory> = emptyList(),
    /** Ofertas de la sucursal, en vivo (todas; cuál aplica lo decide [priceCartWithPromotions]). */
    val promotions: List<com.bakery.erp.model.Promotion> = emptyList(),
    /** Combos activos, en vivo. Los aplica la caja sola ([applyCombosToCart]). */
    val combos: List<com.bakery.erp.model.SaleCombo> = emptyList(),
    /**
     * Empaques que se cobran (bolsa, caja), activos. Vacío en la panadería que no cobra la
     * bolsa: entonces el POS no muestra los botones.
     */
    val packagingItems: List<PackagingItem> = emptyList(),
    /** Reglas de tarjeta de la empresa (mínimo y recargo). Por defecto: ninguna. */
    val cardRules: com.bakery.erp.model.CardPaymentRules = com.bakery.erp.model.CardPaymentRules(),
    /** Cuentas en espera de ESTE turno, la más vieja primero. Ver [com.bakery.erp.model.HeldCart]. */
    val heldCarts: List<com.bakery.erp.model.HeldCart> = emptyList(),
    /** Guardando, retomando o descartando una cuenta en espera. */
    val isHoldBusy: Boolean = false,
    /** Cortando un pastel en porciones ("Porcionar pastel"). */
    val isPortioning: Boolean = false,
    /** Guardando "Embolsar miga". */
    val isBagging: Boolean = false,
    /**
     * Porción recién metida al carrito sin existencias suficientes pero con enteros en la
     * tienda: el POS pregunta si se corta uno. Ver `shouldOfferPortioning`.
     */
    val portionPrompt: Product? = null,
    /** Total de categorías que existen en la empresa (sin filtrar por sucursal) — para diagnóstico. */
    val totalCategoriesCount: Int = 0,
    val cart: List<CartLine> = emptyList(),
    /**
     * Unidades vendidas en la sucursal los últimos [POPULARITY_DAYS] días, por productId y por
     * `groupSaleKey` del grupo de precio. Ordena "Todos": lo que más se pide va primero, que es
     * lo que la cajera busca con la fila esperando.
     */
    val popularityByKey: Map<String, Double> = emptyMap(),
    val isLoading: Boolean = false,
    /**
     * Solo durante el COBRO, no durante la carga de la pantalla.
     *
     * `isLoading` sube también en `load()`, que corre cada vez que se vuelve al POS —por
     * ejemplo al terminar de anotar un gasto—, y el diálogo colgado de él anunciaba
     * "Procesando venta… descontando inventario" cuando no se estaba vendiendo nada.
     */
    val isCheckingOut: Boolean = false,
    val isPrinting: Boolean = false,
    val error: String? = null,
    val lastSaleSummary: LastSaleSummary? = null,
    /** Datos del ticket de la venta recién confirmada — para el diálogo de éxito + impresión. */
    val lastReceiptData: ReceiptData? = null,
    val isPrintingAvailable: Boolean = false,
    /**
     * Cuentas del restaurante ya cobradas al cliente cuyo efectivo todavía no entró a
     * ninguna gaveta. Todas las cajas de la sucursal ven la misma lista.
     */
    val pendingCollections: List<Sale> = emptyList(),
    val isCollecting: Boolean = false,
    /**
     * Últimos cobros de esta caja, el más reciente primero. Para "Último cobro": cuánto se
     * cobró, con qué billetes pagaron y cuánto vuelto se dio.
     */
    val recentCheckouts: List<CheckoutRecord> = emptyList(),
    val isLoadingCheckouts: Boolean = false,
    /** Aviso de algo que salió bien (abono cobrado, adelanto entregado) para el snackbar. */
    val notice: String? = null,
    val isCreditBusy: Boolean = false,
    /** Cuenta recién recibida — para el acuse; se limpia al cerrarlo. */
    val justCollected: Sale? = null,
    /** Factura de la venta recién cobrada, para el diálogo de éxito. Null = no se facturó. */
    val invoiceProgress: InvoiceProgress? = null,
    /** Anticipos de clientes con saldo, de todas las sucursales (se cargan al abrir el cobro). */
    val openDeposits: List<com.bakery.erp.model.CustomerDeposit> = emptyList(),
    val isDepositBusy: Boolean = false,
    /** Comprobante por imprimir (recién recibido o reimpresión). La pantalla lo manda y lo limpia. */
    val depositToPrint: com.bakery.erp.model.CustomerDeposit? = null,
    /** Pedidos de clientes con saldo, para ligarles el anticipo al recibirlo. */
    val depositOrders: List<com.bakery.erp.model.CustomerOrder> = emptyList(),
    /** Cambia cada vez que se guarda un anticipo: la pantalla cierra el diálogo al verlo. */
    val depositSavedAt: Long = 0L,
    /** Cambia cada vez que se corrige un anticipo: la pantalla cierra el diálogo de editar. */
    val depositEditedAt: Long = 0L,
    /** Sucursales que venden: dónde puede recoger el cliente su encargo. */
    val pickupBranches: List<Branch> = emptyList(),
    /**
     * Anticipo que se está entregando ("Entregar"): el carrito trae su encargo y el cobro abre
     * con este anticipo ya aplicado. Se suelta al cobrar o al vaciar el carrito.
     */
    val deliveringDeposit: com.bakery.erp.model.CustomerDeposit? = null,
    /**
     * El encargo ya está en el carrito y falta que la cajera diga si el cliente se lleva solo eso
     * (se entrega o se cobra el saldo) o algo más (lo pagado queda como anticipo de la cuenta).
     */
    val askDeliveryScope: Boolean = false,
    /** Cuándo terminó de imprimirse el último ticket: el acuse muestra "Ticket impreso". */
    val printedAt: Long = 0L,
    /**
     * Venta a revendedor en curso: el carrito se cobra con SU lista de precios en vez del
     * precio público. Null = venta de mostrador. Ver [ResellerSale].
     */
    val resellerSale: ResellerSale? = null,
    /** Revendedores activos, para elegir a quién se le vende. Se cargan al abrir el selector. */
    val resellers: List<ExternalCustomer> = emptyList(),
    val isLoadingResellers: Boolean = false,
    /**
     * Sube cada vez que esta caja mueve una cuenta de crédito (venta fiada, abono, adelanto).
     * La pantalla recarga las cuentas solo entonces: antes las recargaba con CADA venta —tres
     * veces por cobro, contando el acuse y la factura—, leyendo todos los colaboradores justo
     * cuando la cajera empezaba la venta siguiente.
     */
    val creditVersion: Int = 0,
    /** Cuándo se leyeron los anticipos abiertos: el cobro no los vuelve a pedir si son recientes. */
    val openDepositsLoadedAt: Long = 0L
)

/**
 * El revendedor al que se le está vendiendo y sus precios ya resueltos para todo el catálogo.
 *
 * Se resuelven al elegirlo —una lectura de la lista y sus precios fijos— y no producto por
 * producto al tocar cada ficha: la cajera tiene la fila esperando, y así cada ficha puede
 * mostrar el precio de revendedor antes de tocarla.
 */
data class ResellerSale(
    val customer: ExternalCustomer,
    val priceListId: String,
    val priceListName: String,
    /** La lista elegida: el grupo de precio sin panes resuelve su precio con su regla. */
    val list: PriceList,
    val prices: Map<String, ResolvedPrice>
)

/**
 * Cómo va la factura de la venta recién cobrada. [saleId] ata el resultado a SU venta: si la
 * cajera ya cobró la siguiente cuando Digifact contesta, la respuesta vieja no puede aparecer
 * en el acuse de la nueva.
 */
data class InvoiceProgress(
    val saleId: String,
    val status: String,
    val message: String = "",
    val result: FelCertifyResult? = null
)

/** A qué cuenta se carga una venta a crédito y quién se lleva la mercadería. */
data class CreditCharge(
    val account: com.bakery.erp.model.CreditAccount,
    val personId: String = "",
    val personName: String = ""
)

data class LastSaleSummary(
    val total: Double,
    val change: Double,
    val method: String
)

class POSViewModel(
    private val saleRepository: SaleRepository,
    private val posCategoryRepository: POSCategoryRepository,
    private val cashSessionRepository: CashSessionRepository,
    private val productRepository: ProductRepository,
    private val finishedStockRepository: FinishedStockRepository,
    // Para los productos que venden del inventario de insumos (el huevo por docena).
    private val ingredientRepository: IngredientRepository,
    private val priceListRepository: PriceListRepository,
    private val branchRepository: BranchRepository,
    private val receiptPrinter: ReceiptPrinter,
    private val authRepository: AuthRepository,
    /** Ventas a crédito, abonos cobrados en caja y adelantos a colaboradores. */
    private val creditRepository: com.bakery.erp.domain.CreditRepository,
    /** Facturación electrónica: certificar al cobrar y consultar NIT. */
    private val felRepository: com.bakery.erp.domain.FelRepository,
    /** Anticipos de clientes: recibir, aplicar al cobrar y devolver. */
    private val depositRepository: com.bakery.erp.domain.CustomerDepositRepository,
    /** Pedidos de clientes (pasteles): el anticipo ligado se registra como pago del pedido. */
    private val customerOrderRepository: com.bakery.erp.domain.CustomerOrderRepository,
    /** Revendedores: a quién se le vende con su lista de precios. */
    private val externalCustomerRepository: ExternalCustomerRepository,
    /** Empaques que se cobran en caja (la bolsa). */
    private val packagingItemRepository: PackagingItemRepository,
    /** Mínimo y recargo del pago con tarjeta. */
    private val paymentRulesRepository: com.bakery.erp.domain.PaymentRulesRepository,
    /** Cuentas en espera del turno. */
    private val heldCartRepository: com.bakery.erp.domain.HeldCartRepository,
    /** Bitácora de cajas: descartar una cuenta en espera queda registrado. */
    private val cashAuditRepository: com.bakery.erp.domain.CashAuditRepository,
    /** Ofertas por producto de la sucursal. */
    private val promotionRepository: com.bakery.erp.domain.PromotionRepository
) : ViewModel() {

    private var organizationName: String = ""

    private val _uiState = MutableStateFlow(POSUiState(isPrintingAvailable = receiptPrinter.isAvailable))
    val uiState: StateFlow<POSUiState> = _uiState.asStateFlow()

    private var stockObserveJob: Job? = null
    private var categoriesObserveJob: Job? = null
    private var promotionsObserveJob: Job? = null
    private var combosObserveJob: Job? = null
    private var sessionObserveJob: Job? = null
    private var pendingObserveJob: Job? = null
    private var packagingObserveJob: Job? = null
    private var cardRulesObserveJob: Job? = null
    private var heldObserveJob: Job? = null
    private var retailPriceListId: String = ""
    private var retailPriceFactor: Double? = null

    /** Punto de entrada: carga branch, productos, listas y arranca observers de la sesión. */
    fun load(companyId: String, sessionId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            runCatching {
                val session = cashSessionRepository.getSession(companyId, sessionId)
                    ?: throw IllegalStateException("Sesión no encontrada: $sessionId")
                val branch = branchRepository.getBranch(companyId, session.branchId)
                    ?: throw IllegalStateException("Sucursal no encontrada: ${session.branchId}")
                val products = productRepository.getProducts(companyId)
                    .filter { it.active }
                    .sortedBy { it.name }

                // Lista de precios efectiva para esta sucursal (RETAIL).
                val branchListId = branch.defaultPriceListId
                val list = (branchListId.takeIf { it.isNotEmpty() }
                    ?.let { priceListRepository.getList(companyId, it) }
                    ?.takeIf { it.active }
                    ) ?: priceListRepository.getDefaultList(companyId, PriceListType.RETAIL)
                retailPriceListId = list?.id.orEmpty()
                retailPriceFactor = list?.priceFactor

                // Total de categorías existentes — para empty state diagnóstico.
                val totalCategoriesCount = posCategoryRepository.getCategories(companyId).size

                // Nombre comercial — usado como cabecera del ticket impreso.
                organizationName = authRepository.getOrganization(companyId)
                    .map { it.name }
                    .getOrDefault("")

                LoadResult(session, branch, products, totalCategoriesCount)
            }.onSuccess { result ->
                // El orden de "Todos" ANTES que los productos: si llegaban primero, la caja se
                // dibujaba alfabética y se reacomodaba sola un rato después.
                loadPopularity(companyId, result.session.branchId)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        session = result.session,
                        branch = result.branch,
                        products = result.products,
                        productsById = result.products.associateBy { p -> p.id },
                        totalCategoriesCount = result.totalCategoriesCount
                    )
                }
                observeStocks(companyId, result.session.branchId)
                loadIngredientStock(companyId, result.session.branchId, result.products)
                observePOSCategories(companyId, result.session.branchId)
                observePromotions(companyId, result.session.branchId)
                observeCombos(companyId)
                observePackagingItems(companyId)
                observeCardRules(companyId)
                observeHeldCarts(companyId, result.session.id)
                observeSession(companyId, result.session.id)
                observePendingCollections(companyId, result.session.branchId)
            }.onFailure { err ->
                _uiState.update { it.copy(isLoading = false, error = err.message) }
            }
        }
    }

    /**
     * Sale de los resúmenes diarios (~30 documentos), no de las ventas. Si falla, "Todos"
     * queda alfabético: el orden es una comodidad y no puede impedir cobrar.
     */
    private fun loadPopularity(companyId: String, branchId: String) {
        // Una lectura por sucursal por día: `load()` corre cada vez que se vuelve al POS (al
        // terminar de anotar un gasto, por ejemplo) y el orden de ayer sirve igual para hoy.
        val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.toString()
        val cacheKey = "$companyId|$branchId|$today"
        popularityCache[cacheKey]?.let { cached ->
            _uiState.update { it.copy(popularityByKey = cached) }
            return
        }
        // Guardado en el equipo: sobrevive a que Android cierre la app. Se aplica al instante
        // (aunque sea de ayer) y la lectura fresca queda para la próxima vez que se entre, así
        // las fichas no se mueven mientras la cajera las está tocando.
        val prefKey = "pos_popularity|$companyId|$branchId"
        val stored = decodePopularity(LocalPreferences.getString(prefKey, ""))
        if (stored != null) {
            _uiState.update { it.copy(popularityByKey = stored.second) }
            if (stored.first == today) { popularityCache[cacheKey] = stored.second; return }
        }
        viewModelScope.launch {
            val now = Clock.System.now().toEpochMilliseconds()
            val from = now - POPULARITY_DAYS * 24L * 60 * 60 * 1000
            runCatching {
                saleRepository.aggregateSalesInRange(companyId, listOf(branchId), from, now)
                    .unitsByProduct
            }.onSuccess { units ->
                popularityCache[cacheKey] = units
                LocalPreferences.putString(prefKey, encodePopularity(today, units))
                // Sin orden guardado (primera vez en este equipo) sí se aplica ya.
                if (stored == null) _uiState.update { it.copy(popularityByKey = units) }
            }
        }
    }

    /** "fecha|id=unidades;id=unidades". Los ids de Firestore y `grp_<id>` no llevan = ni ;. */
    private fun encodePopularity(date: String, units: Map<String, Double>): String =
        date + "|" + units.entries.joinToString(";") { "${it.key}=${it.value}" }

    private fun decodePopularity(raw: String): Pair<String, Map<String, Double>>? {
        if (raw.isBlank()) return null
        val date = raw.substringBefore('|')
        val map = raw.substringAfter('|', "").split(';').mapNotNull { e ->
            val k = e.substringBefore('=', "")
            val v = e.substringAfter('=', "").toDecimalOrNull()
            if (k.isEmpty() || v == null) null else k to v
        }.toMap()
        return if (map.isEmpty()) null else date to map
    }

    /** Porciones a las que la cajera ya contestó "ahora no" en la cuenta actual. */
    private val declinedPortionPrompts = mutableSetOf<String>()

    /** Orden de "Todos" ya leído hoy, por empresa|sucursal|fecha. */
    private val popularityCache = mutableMapOf<String, Map<String, Double>>()

    private data class LoadResult(
        val session: CashSession,
        val branch: Branch,
        val products: List<Product>,
        val totalCategoriesCount: Int
    )

    private fun observeStocks(companyId: String, branchId: String) {
        stockObserveJob?.cancel()
        stockObserveJob = viewModelScope.launch {
            finishedStockRepository.observeStocksForBranch(companyId, branchId)
                .map { list -> list.associateBy { s -> s.productId } }
                // Cada venta propia ya cambia el saldo localmente: si el mapa sale igual (p. ej.
                // otro campo del documento), no se publica y la cuadrícula no se redibuja.
                .distinctUntilChanged()
                .offMain()
                .catch { e -> _uiState.update { it.copy(error = e.message) } }
                .collect { byId -> _uiState.update { it.copy(stocksByProductId = byId) } }
        }
    }

    /**
     * Existencias de insumos de la sucursal, solo si algún producto vendible se respalda en
     * uno. Sin productos así no se gasta la consulta — que es el caso de casi toda panadería.
     */
    private fun loadIngredientStock(companyId: String, branchId: String, products: List<Product>) {
        if (products.none { it.isIngredientBacked }) return
        viewModelScope.launch {
            // Una sola consulta por sucursal devuelve todo el mapa insumo → existencia.
            runCatching { ingredientRepository.getBranchStocksForBranch(companyId, branchId) }
                .onSuccess { stocks ->
                    _uiState.update { it.copy(ingredientStockByIngredientId = stocks) }
                }
        }
        // Costo del huevo: del insumo, no del producto. Así la unidad y el medio cartón (sin
        // costo propio) no se venden a costo Q0, y el cartón sigue al precio de la factura.
        viewModelScope.launch {
            val costs = products.filter { it.isIngredientBacked }.map { it.linkedIngredientId }.distinct()
                .mapNotNull { id ->
                    runCatching { ingredientRepository.getUnitCost(companyId, id) }.getOrNull()
                        ?.takeIf { it > 0.0 }?.let { id to it }
                }.toMap()
            _uiState.update { it.copy(ingredientUnitCostById = costs) }
        }
    }

    /**
     * Costo de UNA pieza vendible de un producto respaldado por insumo: costo del insumo ×
     * unidades por venta. Sin precio del insumo (sin conexión al abrir la caja), cae al costo de
     * compra del producto o de otro producto del mismo insumo.
     */
    fun ingredientBackedCost(product: Product): Double {
        val perUnit = _uiState.value.ingredientUnitCostById[product.linkedIngredientId]
        if (perUnit != null && perUnit > 0.0) return perUnit * product.ingredientUnitsFor(1.0)
        return com.bakery.erp.model.ingredientBackedUnitCost(product, _uiState.value.products)
    }

    /**
     * En vivo: si otra caja vende las últimas unidades de la oferta o la encargada la termina,
     * el carrito abierto se vuelve a calcular. Si no se pueden leer, se cobra a precio normal:
     * una oferta nunca puede impedir una venta.
     */
    private fun observePromotions(companyId: String, branchId: String) {
        promotionsObserveJob?.cancel()
        promotionsObserveJob = viewModelScope.launch {
            promotionRepository.observeForBranch(companyId, branchId).offMain()
                .catch { emit(emptyList()) }
                .collect { list ->
                    _uiState.update { it.copy(promotions = list) }
                    if (!_uiState.value.isCheckingOut) {
                        _uiState.update { it.copy(cart = withPromotions(it.cart)) }
                    }
                }
        }
    }

    /** Igual que las ofertas: si no se pueden leer, se cobra a precio normal. */
    private fun observeCombos(companyId: String) {
        combosObserveJob?.cancel()
        combosObserveJob = viewModelScope.launch {
            promotionRepository.observeCombos(companyId).offMain()
                .catch { emit(emptyList()) }
                .collect { list ->
                    _uiState.update { it.copy(combos = list) }
                    if (!_uiState.value.isCheckingOut) {
                        _uiState.update { it.copy(cart = withPromotions(it.cart)) }
                    }
                }
        }
    }

    /** Hora local del aparato: las cajas están en la sucursal. */
    private fun promotionClock(): PromotionClock {
        // Se pide una vez por ficha en cada redibujo: se calcula una vez por minuto.
        val nowMs = Clock.System.now().toEpochMilliseconds()
        val minute = nowMs / 60_000
        promotionClockCache?.takeIf { it.first == minute }?.let { return it.second }
        val now = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(TimeZone.currentSystemDefault())
        return PromotionClock(
            date = now.date.toString(),
            isoWeekday = now.dayOfWeek.ordinal + 1,
            minuteOfDay = now.hour * 60 + now.minute
        ).also { promotionClockCache = minute to it }
    }
    private var promotionClockCache: Pair<Long, PromotionClock>? = null

    /** El carrito con las ofertas y los combos vigentes aplicados. A revendedor no se le aplican. */
    private fun withPromotions(
        cart: List<CartLine>,
        enabled: Boolean = _uiState.value.resellerSale == null
    ): List<CartLine> {
        val s = _uiState.value
        val clock = promotionClock()
        val priced = priceCartWithPromotions(cart, s.productsById, s.promotions, clock, enabled)
        return if (enabled) applyCombosToCart(priced, s.combos, clock.date) else priced
    }

    /** La oferta que aplica ahora a [product] (para la ficha del POS), o null. */
    fun activePromotionFor(product: Product): com.bakery.erp.model.Promotion? {
        val s = _uiState.value
        if (s.resellerSale != null) return null
        val c = promotionClock()
        return com.bakery.erp.model.bestPromotion(s.promotions, product.id, product.salePrice, c.date, c.isoWeekday, c.minuteOfDay)
    }

    private fun observePOSCategories(companyId: String, branchId: String) {
        categoriesObserveJob?.cancel()
        categoriesObserveJob = viewModelScope.launch {
            posCategoryRepository.observeActiveForBranch(companyId, branchId).offMain()
                .catch { e -> _uiState.update { it.copy(error = e.message) } }
                .collect { categories -> _uiState.update { it.copy(posCategories = categories) } }
        }
    }

    /**
     * En vivo: si el dueño cambia el precio de la bolsa, las cajas abiertas cobran el nuevo sin
     * recargar. Lo que ya está en un carrito conserva el precio con que entró. Si falla, no hay
     * botones de empaque y se sigue cobrando: nunca puede impedir una venta.
     */
    private fun observePackagingItems(companyId: String) {
        packagingObserveJob?.cancel()
        packagingObserveJob = viewModelScope.launch {
            packagingItemRepository.observeActive(companyId).offMain()
                .catch { emit(emptyList()) }
                .collect { items -> _uiState.update { it.copy(packagingItems = items) } }
        }
    }

    /**
     * En vivo, como los empaques. Si no se puede leer, la caja cobra sin mínimo ni recargo:
     * una regla de negocio opcional no puede impedir cobrar.
     */
    private fun observeCardRules(companyId: String) {
        cardRulesObserveJob?.cancel()
        cardRulesObserveJob = viewModelScope.launch {
            paymentRulesRepository.observeCardRules(companyId).offMain()
                .catch { emit(com.bakery.erp.model.CardPaymentRules()) }
                .collect { rules -> _uiState.update { it.copy(cardRules = rules) } }
        }
    }

    private fun observeHeldCarts(companyId: String, sessionId: String) {
        heldObserveJob?.cancel()
        heldObserveJob = viewModelScope.launch {
            heldCartRepository.observeForSession(companyId, sessionId).offMain()
                .catch { e -> _uiState.update { it.copy(error = e.message) } }
                .collect { list -> _uiState.update { it.copy(heldCarts = list) } }
        }
    }

    // ── Cuentas en espera ─────────────────────────────────────────────────

    private fun heldCartFrom(
        cart: List<CartLine>, label: String, session: com.bakery.erp.model.CashSession,
        resale: ResellerSale?, user: User
    ) = com.bakery.erp.model.HeldCart(
        branchId = session.branchId,
        registerId = session.registerId,
        sessionId = session.id,
        label = label,
        lines = cart.map { l ->
            com.bakery.erp.model.HeldCartLine(
                key = l.key, productId = l.productId, productName = l.productName,
                quantity = l.quantity, unitPrice = l.unitPrice, priceListId = l.priceListId,
                priceSource = l.priceSource, quickGroupId = l.quickGroupId,
                pendingSaleId = l.pendingSaleId, packagingItemId = l.packagingItemId
            )
        },
        resellerId = resale?.customer?.id.orEmpty(),
        resellerName = resale?.customer?.name.orEmpty(),
        createdByName = user.displayName
    )

    /**
     * Guarda el carrito como cuenta en espera y deja la caja libre para el siguiente cliente.
     * [label] vacío = "Cuenta N". La venta a revendedor también se suelta: el siguiente de la fila
     * es de mostrador.
     */
    fun holdCart(companyId: String, label: String, currentUser: User) {
        if (!requireOnline("poner cuentas en espera")) return
        val st = _uiState.value
        val session = st.session ?: return
        if (st.cart.isEmpty() || st.isHoldBusy) return
        if (st.heldCarts.size >= com.bakery.erp.model.MAX_HELD_CARTS) {
            _uiState.update {
                it.copy(error = "Ya hay ${com.bakery.erp.model.MAX_HELD_CARTS} cuentas en espera. Cobrá o descartá alguna primero.")
            }
            return
        }
        val name = label.trim().ifEmpty { com.bakery.erp.model.nextHeldCartLabel(st.heldCarts) }
        val held = heldCartFrom(st.cart, name, session, st.resellerSale, currentUser)
        viewModelScope.launch {
            _uiState.update { it.copy(isHoldBusy = true) }
            runCatching { heldCartRepository.save(companyId, held) }
                .onSuccess {
                    _uiState.update {
                        it.copy(isHoldBusy = false, cart = emptyList(), resellerSale = null,
                            notice = "«$name» quedó en espera")
                    }
                }
                .onFailure { e ->
                    // El carrito sigue en pantalla: no se pierde nada si no se pudo guardar.
                    _uiState.update { it.copy(isHoldBusy = false, error = "No se pudo poner en espera: ${e.message}") }
                }
        }
    }

    /**
     * Retoma una cuenta en espera. Si hay otro carrito a medias, ése pasa a espera en su lugar
     * (intercambio): nunca se borra nada por tocar una ficha.
     */
    fun resumeHeldCart(companyId: String, held: com.bakery.erp.model.HeldCart, currentUser: User) {
        if (!requireOnline("retomar cuentas en espera")) return
        val st = _uiState.value
        val session = st.session ?: return
        if (st.isHoldBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isHoldBusy = true) }
            runCatching {
                // Primero se guarda el carrito actual: si eso falla, nada cambió.
                val current = _uiState.value
                if (current.cart.isNotEmpty()) {
                    val others = current.heldCarts.filter { it.id != held.id }
                    heldCartRepository.save(companyId, heldCartFrom(current.cart,
                        com.bakery.erp.model.nextHeldCartLabel(others + held), session, current.resellerSale, currentUser))
                }
                // Después se quita de espera la que se retoma, ANTES de ponerla en el carrito: si
                // quedara en las dos partes, se podría cobrar dos veces.
                heldCartRepository.delete(companyId, held.id)
            }.onSuccess {
                // Las cuentas del restaurante que otra caja recibió mientras tanto ya no se cobran acá.
                val pending = _uiState.value.pendingCollections.map { it.id }.toSet()
                val lines = held.lines.map { l ->
                    CartLine(
                        key = l.key, productId = l.productId, productName = l.productName,
                        quantity = l.quantity, unitPrice = l.unitPrice, priceListId = l.priceListId,
                        priceSource = l.priceSource.ifEmpty { SaleLinePriceSource.PRODUCT_SALE_PRICE },
                        quickGroupId = l.quickGroupId, pendingSaleId = l.pendingSaleId,
                        packagingItemId = l.packagingItemId
                    )
                }
                val gone = lines.filter { it.isRestaurant && it.pendingSaleId !in pending }
                _uiState.update {
                    it.copy(
                        isHoldBusy = false,
                        cart = withPromotions(lines - gone.toSet(), enabled = true),
                        resellerSale = null,
                        error = if (gone.isNotEmpty())
                            "Otra caja ya recibió ${gone.joinToString { g -> g.productName }}; se quitó de la cuenta."
                        else it.error
                    )
                }
                // Era venta a revendedor: se vuelve a ese modo, que además re-precia el carrito.
                if (held.resellerId.isNotBlank()) {
                    runCatching { externalCustomerRepository.getCustomers(companyId) }.getOrNull()
                        ?.firstOrNull { c -> c.id == held.resellerId }
                        ?.let { c -> startResellerSale(companyId, c) }
                }
            }.onFailure { e ->
                _uiState.update { it.copy(isHoldBusy = false, error = "No se pudo retomar la cuenta: ${e.message}") }
            }
        }
    }

    /**
     * Descarta una cuenta en espera (el cliente se fue). Primero queda en la bitácora —quién,
     * cuándo, qué llevaba y por cuánto— y después se borra: el registro de control va antes.
     */
    fun discardHeldCart(companyId: String, held: com.bakery.erp.model.HeldCart, currentUser: User) {
        if (!requireOnline("descartar cuentas en espera")) return
        val st = _uiState.value
        val session = st.session ?: return
        if (st.isHoldBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isHoldBusy = true) }
            runCatching {
                cashAuditRepository.log(companyId, com.bakery.erp.model.CashAuditEvent(
                    type = com.bakery.erp.model.CashAuditEventType.HELD_CART_DISCARDED,
                    branchId = session.branchId,
                    branchName = session.branchName,
                    registerId = session.registerId,
                    registerName = session.registerName,
                    sessionId = session.id,
                    userId = currentUser.id,
                    userName = currentUser.displayName,
                    employeeName = session.openedByEmployeeName,
                    expectedCash = money(held.total),
                    notes = "${held.label}: ${held.itemsSummary()}".take(500)
                ))
                heldCartRepository.delete(companyId, held.id)
            }.onSuccess {
                _uiState.update { it.copy(isHoldBusy = false, notice = "Se descartó «${held.label}»") }
            }.onFailure { e ->
                _uiState.update { it.copy(isHoldBusy = false, error = "No se pudo descartar: ${e.message}") }
            }
        }
    }

    private fun observeSession(companyId: String, sessionId: String) {
        sessionObserveJob?.cancel()
        sessionObserveJob = viewModelScope.launch {
            cashSessionRepository.observeSession(companyId, sessionId).offMain()
                .catch { e -> _uiState.update { it.copy(error = e.message) } }
                .collect { session -> _uiState.update { it.copy(session = session) } }
        }
    }

    /**
     * Cuentas del restaurante pendientes de entregar a caja, en vivo. En una sucursal sin
     * restaurante la lista simplemente nunca trae nada y no se muestra el botón.
     */
    private fun observePendingCollections(companyId: String, branchId: String) {
        pendingObserveJob?.cancel()
        // Solo las de HOY. Una cuenta que nadie entregó ayer no puede seguir apareciendo:
        // el día siguiente arranca de cero. El rango se fija al abrir la caja — una sesión
        // que cruce la medianoche seguirá mostrando el día en que se abrió, que es lo que
        // espera quien la está atendiendo.
        val tz = TimeZone.currentSystemDefault()
        val today = Clock.System.now().toLocalDateTime(tz).date
        val from = today.atStartOfDayIn(tz).toEpochMilliseconds()
        val until = today.plus(DatePeriod(days = 1)).atStartOfDayIn(tz).toEpochMilliseconds()
        pendingObserveJob = viewModelScope.launch {
            saleRepository.observePendingCollections(companyId, branchId, from, until).offMain()
                .catch { e -> _uiState.update { it.copy(error = e.message) } }
                .collect { list ->
                    val stillPending = list.map { it.id }.toSet()
                    _uiState.update { st ->
                        // Si otra caja recibió una cuenta que estaba en este carrito, se saca:
                        // cobrarla acá la metería en dos gavetas.
                        val gone = st.cart.filter { it.isRestaurant && it.pendingSaleId !in stillPending }
                        st.copy(
                            pendingCollections = list,
                            cart = st.cart - gone.toSet(),
                            error = if (gone.isNotEmpty())
                                "${gone.joinToString { it.productName }} ya no está por cobrar (la recibió otra caja o se canceló); se quitó del carrito."
                            else st.error
                        )
                    }
                }
        }
    }

    /**
     * El mesero entrega el efectivo y esta caja lo recibe.
     *
     * No es un segundo cobro: el cliente ya pagó en ComandaYa. Lo que se registra acá es que
     * el dinero cambió de manos y ya está en ESTA gaveta — el único dato que ningún
     * algoritmo puede deducir cuando la sucursal tiene dos cajas y cualquiera puede recibir.
     */
    fun collectPendingSale(companyId: String, sale: Sale, currentUser: User) {
        if (!requireOnline("recibir cuentas del restaurante")) return
        val session = _uiState.value.session ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isCollecting = true, error = null) }
            runCatching {
                saleRepository.collectPendingSale(
                    companyId = companyId,
                    saleId = sale.id,
                    sessionId = session.id,
                    registerId = session.registerId,
                    registerName = session.registerName,
                    cashierId = currentUser.id,
                    cashierName = currentUser.displayName,
                    cashierEmployeeId = currentUser.operatorEmployeeId
                )
            }.onSuccess { collected ->
                // La fila desaparece sola: el listener ya no la trae porque dejó de estar
                // pendiente. No hace falta quitarla a mano.
                _uiState.update { it.copy(isCollecting = false, justCollected = collected) }
            }.onFailure { e ->
                _uiState.update { it.copy(isCollecting = false, error = e.message) }
            }
        }
    }

    fun clearJustCollected() { _uiState.update { it.copy(justCollected = null) } }

    /**
     * Pone la cuenta del restaurante en el carrito para cobrarla junto con lo que el cliente
     * lleve de panadería: un solo pago, un solo vuelto. Se cobra con el resto al confirmar.
     */
    fun addPendingToCart(sale: Sale) {
        if (_uiState.value.cart.any { it.pendingSaleId == sale.id }) return
        val line = CartLine(
            key = "rest_${sale.id}",
            productId = "",
            productName = restaurantLineName(sale),
            quantity = 1.0,
            unitPrice = sale.total,
            pendingSaleId = sale.id
        )
        _uiState.update { it.copy(cart = it.cart + line) }
    }

    /**
     * "Cobrar ahora" de una cuenta del restaurante en efectivo: entra al carrito sola para que el
     * cobro pase por el diálogo de pago como cualquier venta (método, vuelto, factura). Antes se
     * recibía directo con el efectivo que ComandaYa pone por omisión, aunque el cliente pagara
     * con tarjeta en el mostrador. Con otra venta en el carrito no se mezcla: devuelve false.
     */
    fun chargePendingNow(sale: Sale): Boolean {
        if (_uiState.value.cart.any { it.pendingSaleId != sale.id }) {
            _uiState.update {
                it.copy(error = "Hay otra venta en el carrito: cóbrala o ponla en espera primero. " +
                    "Si es del mismo cliente, usa \"Agregar al carrito\".")
            }
            return false
        }
        addPendingToCart(sale)
        return true
    }

    private fun restaurantLineName(sale: Sale): String =
        listOfNotNull(
            "Restaurante",
            sale.externalOrderNumber.takeIf { it.isNotEmpty() }?.let { "#$it" },
            sale.externalTableLabel.ifEmpty { null }
        ).joinToString(" · ")

    // ── Carrito ───────────────────────────────────────────────────────────

    fun addProductToCart(product: Product, quantity: Double) {
        val resale = _uiState.value.resellerSale
        // Bolsa del mayorista: por código de barras también llega aquí sin pasar por los botones.
        if (resale == null && product.resellerOnly) {
            _uiState.update {
                it.copy(error = "${product.name} es solo para revendedores. Pasá a venta a revendedor para cobrarlo.")
            }
            return
        }
        // A un revendedor no se le cobra un pan que no tiene precio en su lista: caer al precio
        // público le cobraría de más, y adivinar uno le cobraría lo que nadie decidió.
        if (resale != null && resellerPriceFor(product) == null) {
            _uiState.update {
                it.copy(error = "${product.name} no tiene precio en la lista «${resale.priceListName}». " +
                    "Agregáselo en Listas de precios.")
            }
            return
        }
        val unitPrice = resolveProductPrice(product)
        // Carrito nuevo = cliente nuevo: lo que se contestó "ahora no" se vuelve a preguntar.
        if (_uiState.value.cart.isEmpty()) declinedPortionPrompts.clear()
        val existing = _uiState.value.cart.find { it.productId == product.id }
        val newCart = if (existing != null) {
            _uiState.value.cart.map {
                if (it.key == existing.key) it.copy(quantity = it.quantity + quantity) else it
            }
        } else {
            _uiState.value.cart + CartLine(
                key = "prod_${product.id}_${Clock.System.now().toEpochMilliseconds()}",
                productId = product.id,
                productName = product.name,
                quantity = quantity,
                unitPrice = unitPrice.first,
                priceListId = resale?.priceListId ?: retailPriceListId,
                priceSource = unitPrice.second
            )
        }
        val inCart = newCart.filter { it.productId == product.id }.sumOf { it.quantity }
        val offer = product.id !in declinedPortionPrompts && shouldOfferPortioning(
            product, inCart, stockOf(product.id), stockOf(product.portionOfProductId)
        )
        _uiState.update { it.copy(cart = withPromotions(newCart), portionPrompt = if (offer) product else it.portionPrompt) }
    }

    /** "Ahora no": la venta sigue (queda el aviso de sobreventa) y no se insiste en esta cuenta. */
    fun dismissPortionPrompt() {
        _uiState.value.portionPrompt?.let { declinedPortionPrompts += it.id }
        _uiState.update { it.copy(portionPrompt = null) }
    }

    /**
     * Agrega N panes de un grupo de precio ("Pan Q0.50"). La cajera no elige el tipo: con cola
     * en el mostrador eso es lento y además da un dato malo. Acumula sobre la misma línea.
     */
    fun addGroupToCart(category: POSCategory, quantity: Double) {
        if (!category.sellAsGroup || quantity <= 0.0) return
        val resale = _uiState.value.resellerSale
        val unitPrice = groupPriceFor(category) ?: run {
            _uiState.update {
                it.copy(error = "Los panes de ${category.groupDisplayName} no tienen todos el mismo precio " +
                    "en la lista «${resale?.priceListName.orEmpty()}». Cobralos uno por uno con la lupa.")
            }
            return
        }
        val key = "grp_${category.id}"
        val cart = _uiState.value.cart
        val newCart = if (cart.any { it.key == key }) {
            cart.map { if (it.key == key) it.copy(quantity = it.quantity + quantity) else it }
        } else {
            cart + CartLine(
                key = key,
                productId = "",
                productName = category.groupDisplayName,
                quantity = quantity,
                unitPrice = unitPrice,
                priceListId = resale?.priceListId ?: retailPriceListId,
                priceSource = SaleLinePriceSource.QUICK_GROUP,
                quickGroupId = category.id
            )
        }
        _uiState.update { it.copy(cart = newCart) }
    }

    /**
     * Suma un empaque (la bolsa) al carrito: cada toque, uno más sobre la misma línea. Mismo
     * precio para todos — al revendedor también: la bolsa no está en su lista de precios.
     */
    fun addPackagingToCart(item: PackagingItem) {
        if (item.salePrice <= 0.0) return
        val key = "pkg_${item.id}"
        val cart = _uiState.value.cart
        val newCart = if (cart.any { it.key == key }) {
            cart.map { if (it.key == key) it.copy(quantity = it.quantity + 1) else it }
        } else {
            cart + CartLine(
                key = key,
                productId = "",
                productName = item.name,
                quantity = 1.0,
                unitPrice = item.salePrice,
                priceSource = SaleLinePriceSource.PACKAGING,
                packagingItemId = item.id
            )
        }
        _uiState.update { it.copy(cart = newCart) }
    }

    fun updateLineQuantity(key: String, newQuantity: Double) {
        if (newQuantity <= 0) {
            removeLine(key); return
        }
        val newCart = _uiState.value.cart.map {
            if (it.key == key) it.copy(quantity = newQuantity) else it
        }
        _uiState.update { it.copy(cart = withPromotions(newCart)) }
    }

    fun removeLine(key: String) {
        _uiState.update { s ->
            val cart = s.cart.filter { l -> l.key != key }
            // El encargo que se entrega sigue elegido aunque se vacíe el carrito (un encargo en
            // texto empieza vacío): la franja de arriba lo muestra y lo quita.
            // Quitar el pan de molde deshace el combo: los tamales vuelven a su precio.
            s.copy(cart = withPromotions(cart))
        }
    }

    fun clearCart() { _uiState.update { it.copy(cart = emptyList(), deliveringDeposit = null, askDeliveryScope = false) } }

    /** "Quitar" en la franja del encargo: deja de entregarlo; el carrito queda como está. */
    fun stopDeliveringDeposit() { _uiState.update { it.copy(deliveringDeposit = null, askDeliveryScope = false) } }

    /**
     * Respuesta a "¿se lleva solo esto?". [onlyThis] = false: el cliente agrega más, lo pagado
     * del encargo se descuenta al cobrar como anticipo y se cobra la diferencia.
     */
    fun answerDeliveryScope(onlyThis: Boolean) {
        _uiState.update { s ->
            val d = s.deliveringDeposit
            s.copy(
                askDeliveryScope = false,
                notice = if (onlyThis || d == null) s.notice
                else "Agrega lo demás al carrito. Los Q ${d.remaining.fmtMoney(2)} de ${d.folio} se descuentan al cobrar."
            )
        }
    }

    /** Subtotal y total — sin descuento ni impuestos en MVP. */
    fun cartTotal(): Double = money(_uiState.value.cart.sumOf { it.subtotal })

    // ── Confirmar venta ───────────────────────────────────────────────────

    /**
     * Cobra el carrito. [bills] son los billetes que la cajera fue tocando (valor → cantidad);
     * vacío si tecleó el monto. Se guardan para "Último cobro".
     *
     * Si el carrito trae cuentas del restaurante, primero se reciben ésas —si otra caja ya
     * recibió alguna, el cobro se corta antes de escribir nada del mostrador— y después se
     * registra la venta de panadería. Todas quedan con el mismo `checkoutId` y los mismos
     * datos del pago.
     */
    fun confirmSale(
        companyId: String,
        currentUser: User,
        paymentMethod: String,
        tenderedAmount: Double,
        bills: Map<Int, Int> = emptyMap(),
        credit: CreditCharge? = null,
        /** Colaborador que compra pagando en efectivo y tiene descuento configurado. */
        discountAccount: com.bakery.erp.model.CreditAccount? = null,
        /** A quién facturar, o null si el cliente no pidió factura. */
        invoice: FelInvoiceRequest? = null,
        /** Anticipo del cliente que paga parte (o todo) de este cobro. */
        deposit: com.bakery.erp.model.CustomerDeposit? = null,
        /**
         * Pago dividido: los pagos en orden (dos tarjetas, dos en efectivo, transferencia y
         * tarjeta…). El último es lo que falta y se recalcula acá. [tenderedAmount] es lo que
         * dieron en TODOS los pagos en efectivo. Vacío = un solo método.
         */
        split: List<com.bakery.erp.model.PaymentPart> = emptyList(),
        /** Cuenta de banco que recibió la transferencia (si el cobro lleva). Vacío = no se eligió. */
        transferAccountId: String = "",
        /**
         * Lo que sobra del anticipo después de este cobro se devuelve en efectivo ahora (true) o
         * queda a favor del cliente (false). Lo decide la cajera en el cobro.
         */
        refundDepositLeftover: Boolean = false
    ) {
        val state = _uiState.value
        // Doble toque: el segundo llega antes de que el diálogo se cierre y, con el carrito
        // todavía lleno, registraba la misma venta dos veces (visto en Bombero, Almolonga y
        // Democracia: dos ventas iguales a 2 ms). Mientras un cobro está en curso no entra otro.
        if (state.isCheckingOut) return
        val session = state.session ?: run {
            _uiState.update { it.copy(error = "Sesión inválida") }; return
        }
        val branch = state.branch ?: run {
            _uiState.update { it.copy(error = "Sucursal inválida") }; return
        }
        if (state.cart.isEmpty()) {
            _uiState.update { it.copy(error = "El carrito está vacío") }; return
        }
        // Sin internet se cobra lo de mostrador (ver createSale). Lo que tiene una guarda contra
        // otra caja o un tercero de por medio se corta acá, antes de mover nada: el saldo de un
        // anticipo o de un crédito se gastaría dos veces, una cuenta del restaurante la podría
        // recibir otra caja. La factura sí pasa: la venta sube SOLICITADA y se emite al volver
        // (ver flushOfflineInvoices).
        if (!ConnectionStatus.isOnline.value) {
            val blocked = when {
                !ConnectionStatus.offlineSalesSupported -> "cobrar en la versión web"
                paymentMethod == SalePaymentMethod.CREDIT -> "cargar a crédito"
                deposit != null -> "aplicar anticipos"
                state.cart.any { it.isRestaurant } -> "cobrar cuentas del restaurante"
                else -> null
            }
            if (blocked != null) {
                _uiState.update { it.copy(error = offlineMessage(blocked)) }; return
            }
        }
        val isCredit = paymentMethod == SalePaymentMethod.CREDIT
        // Sin fiado combinado: el cargo a la cuenta y la venta tendrían que partirse.
        val splitInput = if (isCredit) emptyList() else split
        val resale = state.resellerSale
        // Al revendedor se le vende de contado (decisión del dueño: fiarle es raro y no se
        // ofrece). Su precio ya es el rebajado: no se le suma el descuento de colaborador.
        if (resale != null && isCredit) {
            _uiState.update { it.copy(error = "La venta a revendedor es de contado.") }; return
        }
        // El descuento se recalcula acá desde la cuenta, no se confía en lo que mostró el
        // diálogo, y solo con efectivo: premia el pago al contado, no el fiado ni la tarjeta.
        // Un pago dividido no lo lleva: premia pagar TODO de contado.
        val discountAmount = if (resale == null && paymentMethod == SalePaymentMethod.CASH && splitInput.isEmpty() &&
            discountAccount?.isEmployee == true && discountAccount.cashDiscountEligible
        ) employeeDiscountAmount() else 0.0
        val total = cartTotal() - discountAmount
        if (isCredit) {
            if (credit == null) {
                _uiState.update { it.copy(error = "Elegí a qué cuenta se carga") }; return
            }
            if (credit.account.requiresPerson && credit.personName.isBlank()) {
                _uiState.update { it.copy(error = "Elegí quién se lleva la mercadería") }; return
            }
            // Las cuentas del restaurante también se fían (nov 2026): pasan por el cobro de esta
            // caja como el pan, así que se reciben con método CREDIT y cada una lleva su cargo.
        }
        // El anticipo paga primero; hoy solo se cobra el saldo. No se combina con fiado.
        val depositToApply = deposit?.takeIf { !isCredit && it.isOpen }
        val depositApplied = depositToApply?.let { money(minOf(it.remaining, total)) } ?: 0.0
        val due = money(total - depositApplied)
        val coveredByDeposit = depositApplied > 0.004 && due <= 0.004
        // Pago dividido: se revalida contra el total recién calculado, no contra lo que vio el
        // diálogo (el último pago vuelve a ser lo que falta). Si todos los pagos son del mismo
        // método (dos tarjetas, dos en efectivo), la venta es un cobro normal de ese método.
        val splitLines: List<com.bakery.erp.model.PaymentPart> = if (splitInput.size >= 2 && !coveredByDeposit) {
            val lines = com.bakery.erp.model.resolveSplitParts(due, splitInput.dropLast(1), splitInput.last().method)
            com.bakery.erp.model.splitPartsProblem(due, lines)?.let { problem ->
                _uiState.update { it.copy(error = problem) }; return
            }
            lines
        } else emptyList()
        val splitParts = com.bakery.erp.model.splitPartsByMethod(splitLines)
        val isMixed = splitParts.size > 1
        val chargeMethod = when {
            isMixed -> SalePaymentMethod.MIXED
            splitParts.size == 1 -> splitParts.keys.first()
            else -> paymentMethod
        }
        // Lo que pasa por la terminal decide el mínimo y el recargo; en un dividido, cada tarjeta
        // por su lado (un voucher cada una). Se recalcula acá con la regla vigente; no se confía
        // en lo que mostró el diálogo.
        val cardBase = when {
            coveredByDeposit -> 0.0
            chargeMethod == SalePaymentMethod.CARD -> due
            else -> 0.0
        }
        val cardProblem = if (splitLines.isNotEmpty()) com.bakery.erp.model.splitCardMinimumProblem(state.cardRules, splitLines)
                          else state.cardRules.minimumProblem(cardBase)
        cardProblem?.let { problem ->
            _uiState.update { it.copy(error = problem) }; return
        }
        val surcharge = if (splitLines.isNotEmpty()) com.bakery.erp.model.splitCardSurcharge(state.cardRules, splitLines)
                        else state.cardRules.surchargeFor(cardBase)
        // Lo que de verdad se cobra: la tarjeta lleva encima su recargo.
        val chargedTotal = money(total + surcharge)
        val chargedParts = if (surcharge > 0.004 && isMixed)
            splitParts + (SalePaymentMethod.CARD to money((splitParts[SalePaymentMethod.CARD] ?: 0.0) + surcharge))
        else splitParts
        // Todo pagado con anticipo: la venta no tiene otro método que mostrar.
        val saleMethod = if (coveredByDeposit) SalePaymentMethod.CUSTOMER_DEPOSIT else chargeMethod
        // Lo que se paga en billetes: todo si es efectivo, el resto si es dividido.
        val cashDue = when {
            coveredByDeposit -> 0.0
            isMixed -> splitParts[SalePaymentMethod.CASH] ?: 0.0
            chargeMethod == SalePaymentMethod.CASH -> due
            else -> 0.0
        }
        val takesCash = cashDue > 0.004
        // En un pago dividido, "le dieron" y el vuelto son de la parte en efectivo.
        val effectiveTendered = if (takesCash) tenderedAmount else if (isMixed) 0.0 else money(due + surcharge)
        if (takesCash && tenderedAmount < cashDue - 0.004) {
            val msg = if (isMixed) "El efectivo recibido no alcanza para Q ${cashDue.fmtMoney(2)}"
                      else "Monto recibido menor al total"
            _uiState.update { it.copy(error = msg) }; return
        }
        val change = if (takesCash) (tenderedAmount - cashDue).coerceAtLeast(0.0) else 0.0
        val cashBills = if (takesCash) bills.filterValues { it > 0 } else emptyMap()

        // El recargo va como renglón de la venta de pan: en el ticket se ve; en la factura el
        // servidor lo reparte entre los productos. Si el cobro es solo de cuentas del
        // restaurante, la venta de pan nace con este único renglón.
        val snapshotCart = state.cart + listOfNotNull(if (surcharge > 0.004) CartLine(
            key = "srg_card",
            productId = "",
            productName = com.bakery.erp.model.CARD_SURCHARGE_LINE_NAME,
            quantity = 1.0,
            unitPrice = surcharge,
            priceSource = SaleLinePriceSource.CARD_SURCHARGE,
            cardSurcharge = true
        ) else null)
        val bakeryCart = snapshotCart.filter { it.isBakery }
        val restaurantCart = snapshotCart.filter { it.isRestaurant }
        val bakeryTotal = money(bakeryCart.sumOf { it.subtotal })
        // La factura cubre el pan y las cuentas del restaurante que ComandaYa no facturó. Las
        // que sí facturó (en la mesa) quedan fuera: se verían dos veces ante la SAT.
        val invoiceableRestaurant = invoiceableRestaurantIds(restaurantCart)
        val invoiceRequest = invoice?.takeIf {
            canInvoice() && (bakeryCart.isNotEmpty() || invoiceableRestaurant.isNotEmpty())
        }
        if (invoiceRequest != null) {
            val invoicedTotal = (if (bakeryCart.isNotEmpty()) bakeryTotal - discountAmount else 0.0) +
                restaurantCart.filter { it.pendingSaleId in invoiceableRestaurant }.sumOf { it.subtotal }
            felReceptorProblem(invoiceRequest, invoicedTotal)?.let { problem ->
                _uiState.update { it.copy(error = problem) }; return
            }
        }
        // Cuánto del anticipo va a cada venta: primero las cuentas del restaurante, después el pan.
        val depositPlan = com.bakery.erp.model.planDepositApplication(
            depositApplied,
            restaurantCart.map { it.pendingSaleId to it.subtotal } +
                listOfNotNull(if (bakeryCart.isNotEmpty()) BAKERY_SALE_KEY to money(bakeryTotal - discountAmount) else null)
        )
        // Pago dividido: la parte de cada venta por método. Primero las cuentas del restaurante
        // (en el mismo orden que el anticipo), después el pan; cada una por lo que cobra hoy.
        val partsPlan: Map<String, Map<String, Double>> = if (isMixed) com.bakery.erp.model.allocatePaymentParts(
            chargedParts,
            restaurantCart.map { it.pendingSaleId to money(it.subtotal - (depositPlan[it.pendingSaleId] ?: 0.0)) } +
                listOfNotNull(if (bakeryCart.isNotEmpty())
                    BAKERY_SALE_KEY to money(bakeryTotal - discountAmount - (depositPlan[BAKERY_SALE_KEY] ?: 0.0)) else null)
        ) else emptyMap()
        val payment = CheckoutPayment(
            checkoutId = newCheckoutId(),
            method = saleMethod,
            checkoutTotal = chargedTotal,
            tenderedAmount = effectiveTendered,
            changeAmount = change,
            billValues = cashBills.keys.map { it.toDouble() },
            billCounts = cashBills.values.map { it.toDouble() },
            transferAccountId = transferAccountId,
            creditAccountId = credit?.account?.id.orEmpty().takeIf { isCredit }.orEmpty(),
            creditAccountName = credit?.account?.name.orEmpty().takeIf { isCredit }.orEmpty(),
            creditPersonName = credit?.personName.orEmpty().takeIf { isCredit }.orEmpty()
        )
        // El cargo va DESPUÉS de cada venta: sin venta no hay nada que deber. Si fallara, la
        // venta queda y el error lo dice, para cargarlo a mano.
        suspend fun chargeCredit(saleId: String, amount: Double, description: String) {
            if (!isCredit || credit == null || amount <= 0.004) return
            runCatching {
                creditRepository.addMovement(companyId, com.bakery.erp.model.CreditMovement(
                    accountId = credit.account.id,
                    accountName = credit.account.name,
                    type = com.bakery.erp.model.CreditMovementType.SALE,
                    amount = amount,
                    description = description.take(300),
                    personId = credit.personId,
                    personName = credit.personName.ifBlank { credit.account.name },
                    saleId = saleId,
                    sessionId = session.id,
                    registerName = session.registerName,
                    branchId = branch.id,
                    branchName = branch.name,
                    createdByUserId = currentUser.id,
                    createdByUserName = currentUser.displayName,
                    createdByEmployeeId = currentUser.operatorEmployeeId
                ))
            }.onFailure { e ->
                throw IllegalStateException(
                    "La venta se registró pero no se pudo cargar a ${credit.account.name}: ${e.message}. " +
                        "Cargala desde Créditos → Ajuste."
                )
            }
        }
        // Se marca ANTES de lanzar la corrutina: el segundo toque corre en el mismo hilo
        // justo después, y dentro del launch todavía no lo vería.
        _uiState.update { it.copy(isLoading = true, isCheckingOut = true, error = null) }
        viewModelScope.launch {
            // Lo del anticipo que ya quedó escrito en alguna venta. Si el cobro se corta a medias,
            // se libera solo el resto: lo que pagó una cuenta ya recibida es real.
            var depositUsed = 0.0
            var depositReserved = false
            runCatching {
                // Revalidar la sesión contra Firestore antes de escribir: debe seguir OPEN y ser
                // del cajero actual. Evita registrar ventas contra una sesión ya cerrada por un
                // cuadre / cierre concurrente o abierta por otro cajero.
                // Sin internet, contra lo último que trajo el listener de la sesión: es lo más
                // fresco que hay, y esperar al servidor dejaría el cobro colgado.
                // Con o sin internet vale la del listener, que escucha esa misma sesión en vivo
                // (un cierre desde otro equipo llega por ahí). La lectura al servidor era una
                // vuelta de red entera antes del vuelto en CADA cobro (10 nov 2026: "se congela
                // un par de segundos") y solo achicaba la ventana de carrera de "cerrada hace un
                // instante desde otro equipo" de ~1 s a unos ms; el listener la cubre igual.
                val freshSession = _uiState.value.session
                    ?: throw IllegalStateException("La sesión de caja ya no existe.")
                if (freshSession.status != com.bakery.erp.model.CashSessionStatus.OPEN) {
                    throw IllegalStateException("La caja fue cerrada. No se puede registrar la venta.")
                }
                if (!freshSession.isOperatedBy(currentUser)) {
                    throw IllegalStateException("Esta sesión de caja pertenece a ${freshSession.cashierName}.")
                }

                // El anticipo se reserva ANTES de escribir ventas: si otra caja lo aplicó primero,
                // el cobro se corta acá sin haber movido nada.
                if (depositToApply != null && depositApplied > 0.004) {
                    depositRepository.apply(companyId, depositToApply.id, depositApplied, branch.name)
                    depositReserved = true
                }

                // Primero lo del restaurante: su guarda de "ya la recibió otra caja" es la que
                // puede fallar, y tiene que hacerlo antes de mover inventario del mostrador.
                val collected = restaurantCart.map { line ->
                    val invoiceThis = invoiceRequest != null && line.pendingSaleId in invoiceableRestaurant
                    val depositHere = depositPlan[line.pendingSaleId] ?: 0.0
                    saleRepository.collectPendingSale(
                        companyId = companyId,
                        saleId = line.pendingSaleId,
                        sessionId = session.id,
                        registerId = session.registerId,
                        registerName = session.registerName,
                        cashierId = currentUser.id,
                        cashierName = currentUser.displayName,
                        cashierEmployeeId = currentUser.operatorEmployeeId,
                        checkout = (if (!invoiceThis) payment else payment.copy(
                            invoiceReceptorId = invoiceRequest!!.receptorId,
                            invoiceReceptorName = invoiceRequest.receptorName,
                            invoiceWithoutDetail = invoiceRequest.withoutDetail
                        )).copy(
                            depositId = depositToApply?.id.orEmpty(),
                            depositFolio = depositToApply?.folio.orEmpty(),
                            depositAmount = depositHere
                        ).let { p ->
                            val mine = partsPlan[line.pendingSaleId].orEmpty()
                            if (!isMixed) p
                            else p.copy(method = com.bakery.erp.model.headerMethodFor(mine, saleMethod), parts = mine)
                        }
                    ).also { depositUsed += depositHere }
                }
                // Fiada: un cargo por cuenta, ligado a su venta (el estado de cuenta dice qué
                // mesa/orden fue). Se escribe ya, antes del pan, porque un cobro de solo
                // restaurante sale de acá sin crear venta de pan.
                collected.forEach { s ->
                    val label = restaurantCart.firstOrNull { it.pendingSaleId == s.id }?.productName
                    chargeCredit(s.id, s.total, label ?: restaurantLineName(s))
                }
                // Las ventas que van en la factura de este cobro: las que quedaron SOLICITADA.
                val collectedToInvoice = collected
                    .filter { it.invoiceStatus == FelInvoiceStatus.SOLICITADA }.map { it.id }

                if (bakeryCart.isEmpty()) return@runCatching collected.first() to collectedToInvoice

                val bakeryDeposit = depositPlan[BAKERY_SALE_KEY] ?: 0.0
                val bakeryParts = partsPlan[BAKERY_SALE_KEY].orEmpty()
                val bakeryMethod = if (isMixed) com.bakery.erp.model.headerMethodFor(bakeryParts, saleMethod) else saleMethod
                val sale = Sale(
                    branchId = branch.id,
                    branchName = branch.name,
                    registerId = session.registerId,
                    registerName = session.registerName,
                    sessionId = session.id,
                    cashierId = currentUser.id,
                    cashierName = currentUser.displayName,
                    cashierEmployeeId = currentUser.operatorEmployeeId,
                    subtotal = bakeryTotal,
                    discount = discountAmount,
                    total = bakeryTotal - discountAmount,
                    discountAccountId = if (discountAmount > 0) discountAccount?.id.orEmpty() else "",
                    discountLabel = if (discountAmount > 0) "Descuento colaborador: ${discountAccount?.name.orEmpty()}" else "",
                    paymentMethod = bakeryMethod,
                    tenderedAmount = effectiveTendered,
                    changeAmount = change,
                    // Unidades por grupo en el encabezado: el conteo de cierre las reparte
                    // leyendo solo encabezados, sin abrir las líneas de cada ticket.
                    groupIds = bakeryCart.filter { it.isGroup }.map { it.quickGroupId },
                    groupUnits = bakeryCart.filter { it.isGroup }.map { it.quantity },
                    packagingUnits = bakeryCart.filter { it.isPackaging }.sumOf { it.quantity },
                    packagingAmount = money(bakeryCart.filter { it.isPackaging }.sumOf { it.subtotal }),
                    checkoutId = payment.checkoutId,
                    checkoutTotal = chargedTotal,
                    cardSurcharge = surcharge,
                    cardSurchargeRule = if (surcharge > 0.004) state.cardRules.surchargeDescription() else "",
                    billValues = payment.billValues,
                    billCounts = payment.billCounts,
                    creditAccountId = credit?.account?.id.orEmpty(),
                    creditAccountName = credit?.account?.name.orEmpty(),
                    creditPersonName = credit?.personName.orEmpty(),
                    resellerId = resale?.customer?.id.orEmpty(),
                    resellerName = resale?.customer?.name.orEmpty(),
                    resellerPriceListName = resale?.priceListName.orEmpty(),
                    // SOLICITADA en la misma escritura que crea la venta: si la llamada que
                    // sigue se pierde, el reintento del servidor la encuentra igual.
                    invoiceStatus = if (invoiceRequest != null) FelInvoiceStatus.SOLICITADA else "",
                    invoiceReceptorId = invoiceRequest?.receptorId.orEmpty(),
                    invoiceReceptorName = invoiceRequest?.receptorName.orEmpty(),
                    invoiceWithoutDetail = invoiceRequest?.withoutDetail == true,
                    depositId = if (bakeryDeposit > 0.004) depositToApply?.id.orEmpty() else "",
                    depositFolio = if (bakeryDeposit > 0.004) depositToApply?.folio.orEmpty() else "",
                    depositAmount = bakeryDeposit,
                    linkedCustomerOrderId = depositToApply?.customerOrderId?.takeIf { bakeryDeposit > 0.004 }.orEmpty(),
                    // Con anticipo, la caja solo suma el saldo (ver createSale).
                    paymentBreakdown = if (isMixed) buildMap {
                        if (bakeryDeposit > 0.004) put(SalePaymentMethod.CUSTOMER_DEPOSIT, bakeryDeposit)
                        putAll(bakeryParts)
                    } else com.bakery.erp.model.paymentBreakdownWithDeposit(
                        money(bakeryTotal - discountAmount), bakeryDeposit, saleMethod
                    )
                ).let { s ->
                    s.copy(transferAccountId = transferAccountId.takeIf {
                        (s.effectivePaymentBreakdown[SalePaymentMethod.TRANSFER] ?: 0.0) > 0.004
                    }.orEmpty())
                }
                val lines = bakeryCart.map { line ->
                    if (line.cardSurcharge) {
                        return@map SaleLine(
                            productId = null,
                            productName = line.productName,
                            quantity = 1.0,
                            unitPrice = line.unitPrice,
                            subtotal = line.subtotal,
                            priceSource = line.priceSource,
                            stockDeducted = false,
                            cardSurcharge = true
                        )
                    }
                    if (line.isPackaging) {
                        return@map SaleLine(
                            productId = null,
                            productName = line.productName,
                            quantity = line.quantity,
                            unitPrice = line.unitPrice,
                            subtotal = line.subtotal,
                            priceSource = line.priceSource,
                            stockDeducted = false,
                            packagingItemId = line.packagingItemId
                        )
                    }
                    if (line.isGroup) {
                        return@map SaleLine(
                            productId = null,
                            productName = line.productName,
                            quickGroupId = line.quickGroupId,
                            quickGroupName = line.productName,
                            quantity = line.quantity,
                            unitPrice = line.unitPrice,
                            subtotal = line.subtotal,
                            priceListId = line.priceListId,
                            priceSource = line.priceSource,
                            stockDeducted = false
                        )
                    }
                    // El vínculo con el insumo se snapshotea acá, donde el catálogo está a
                    // mano: así el repositorio de ventas decide a qué inventario pegarle sin
                    // conocer productos, y la venta sigue diciendo de dónde salió aunque
                    // mañana se desvincule el producto.
                    val product = _uiState.value.productsById[line.productId]
                    SaleLine(
                        productId = line.productId,
                        productName = line.productName,
                        quantity = line.quantity,
                        unitPrice = line.unitPrice,
                        subtotal = line.subtotal,
                        priceListId = line.priceListId,
                        priceSource = line.priceSource,
                        // stockDeducted lo decide el repo al persistir
                        stockDeducted = false,
                        promotionId = line.promotionId,
                        listUnitPrice = line.listUnitPrice,
                        comboName = line.comboName,
                        linkedIngredientId = product?.linkedIngredientId.orEmpty(),
                        linkedIngredientName = product?.linkedIngredientName.orEmpty(),
                        ingredientUnitsPerSale = product?.ingredientUnitsPerSale ?: 0.0,
                        // Presentación (bolsa x5): baja unidades del pan base.
                        stockProductId = product?.takeIf { it.isPresentation }?.stockFromProductId.orEmpty(),
                        stockProductName = product?.takeIf { it.isPresentation }?.stockFromProductName.orEmpty(),
                        stockUnitsPerSale = product?.takeIf { it.isPresentation }?.stockUnitsPerSale ?: 0.0,
                        // El respaldado por insumo no tiene `avgUnitCost` que consultar: su
                        // costo de referencia es el de compra del producto.
                        costAtSale = if (product?.isIngredientBacked == true) {
                            ingredientBackedCost(product)
                        } else 0.0
                    )
                }
                val created = saleRepository.createSale(companyId, sale, lines)
                depositUsed += bakeryDeposit
                chargeCredit(created.id, created.total,
                    bakeryCart.joinToString { l -> "${l.quantity.fmtMoney(0)} ${l.productName}" })
                created to (listOfNotNull(created.id.takeIf { invoiceRequest != null }) + collectedToInvoice)
            }.onSuccess { (sale, invoiceSaleIds) ->
                if (depositToApply != null && depositApplied > 0.004 && depositToApply.customerOrderId.isNotBlank()) {
                    completeOrderOnDelivery(companyId, currentUser, depositToApply, due, saleMethod, sale.id)
                }
                if (depositToApply != null && depositApplied > 0.004) {
                    // Constancia de qué ventas pagó. No crítico: cada venta ya lleva el folio.
                    viewModelScope.launch {
                        runCatching { depositRepository.linkSales(companyId, depositToApply.id, listOf(sale.id) + invoiceSaleIds) }
                    }
                }
                // Sobró del anticipo y la cajera eligió devolverlo: sale ya de esta gaveta, por el
                // mismo camino que "Devolver" (revalida el saldo y el efectivo).
                if (refundDepositLeftover && depositToApply != null && depositApplied > 0.004 &&
                    depositToApply.remaining - depositApplied > 0.004
                ) {
                    refundDeposit(companyId, currentUser, depositToApply, "Sobrante al entregar el encargo")
                }
                // El ticket y el acuse muestran el COBRO completo, no solo la venta de pan.
                val checkoutSale = sale.copy(subtotal = chargedTotal + discountAmount, discount = discountAmount,
                    total = chargedTotal, tenderedAmount = effectiveTendered, changeAmount = change,
                    paymentMethod = saleMethod,
                    // El ticket dice cómo se pagó TODO el cobro, no solo la parte del pan.
                    paymentBreakdown = if (isMixed) chargedParts else sale.paymentBreakdown,
                    depositFolio = depositToApply?.folio.orEmpty().takeIf { depositApplied > 0.004 }.orEmpty(),
                    depositAmount = depositApplied)
                val invoiced = invoiceRequest != null && invoiceSaleIds.isNotEmpty()
                val invoiceLater = invoiced && !ConnectionStatus.isOnline.value
                val receipt = buildReceiptData(checkoutSale, snapshotCart, branch, invoiced = invoiceRequest != null)
                    .let { r -> if (invoiceLater) r.copy(footerMessage = OFFLINE_INVOICE_FOOTER) else r }
                val record = CheckoutRecord(
                    checkoutId = payment.checkoutId,
                    at = Clock.System.now().toEpochMilliseconds(),
                    method = chargeMethod,
                    total = chargedTotal,
                    tendered = effectiveTendered,
                    change = change,
                    parts = if (isMixed) chargedParts else emptyMap(),
                    bills = cashBills.entries.sortedByDescending { it.key }
                        .map { it.key.toDouble() to it.value },
                    items = snapshotCart.map { l ->
                        if (l.isRestaurant) l.productName
                        else "${l.quantity.fmtMoney(0)} × ${l.productName}"
                    } + listOfNotNull(
                        if (discountAmount > 0) "Descuento ${discountAccount?.name.orEmpty()}: −Q ${discountAmount.fmtMoney(2)}" else null,
                        if (depositApplied > 0.004) "Anticipo ${depositToApply?.folio.orEmpty()}: −Q ${depositApplied.fmtMoney(2)}" else null
                    ),
                    cashierName = currentUser.displayName
                )
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isCheckingOut = false,
                        creditVersion = if (isCredit) it.creditVersion + 1 else it.creditVersion,
                        // Se usó un anticipo: el próximo cobro vuelve a leer los saldos.
                        openDepositsLoadedAt = if (depositToApply != null) 0L else it.openDepositsLoadedAt,
                        cart = emptyList(),
                        deliveringDeposit = null,
                        // La siguiente venta es de mostrador: quedarse en modo revendedor le
                        // cobraría barato al cliente que sigue en la fila.
                        resellerSale = null,
                        lastSaleSummary = LastSaleSummary(chargedTotal, change, chargeMethod),
                        lastReceiptData = receipt,
                        recentCheckouts = (listOf(record) + it.recentCheckouts).take(MAX_RECENT_CHECKOUTS),
                        invoiceProgress = when {
                            invoiceLater -> InvoiceProgress(invoiceSaleIds.first(), FelInvoiceStatus.PENDIENTE,
                                "Sin internet: la factura se emite sola al volver la conexión y queda en el historial de ventas.")
                            invoiced -> InvoiceProgress(invoiceSaleIds.first(), FelInvoiceStatus.SOLICITADA)
                            else -> null
                        }
                    )
                }
                if (invoiceLater && invoiceRequest != null) {
                    queueOfflineInvoice(companyId, invoiceSaleIds, invoiceRequest, chargedTotal)
                } else if (invoiced && invoiceRequest != null) {
                    certifyInvoice(companyId, invoiceSaleIds, invoiceRequest)
                }
            }.onFailure { err ->
                // Lo reservado del anticipo que no llegó a ninguna venta vuelve a estar disponible.
                val unused = money(depositApplied - depositUsed)
                if (depositReserved && depositToApply != null && unused > 0.004) {
                    runCatching { depositRepository.release(companyId, depositToApply.id, unused) }
                }
                _uiState.update { it.copy(isLoading = false, isCheckingOut = false, error = err.message) }
            }
        }
    }

    // ── Anticipos de clientes ─────────────────────────────────────────────────

    /**
     * "Entregar" un anticipo: el carrito se llena con lo que encargó, al precio que se le dijo, y
     * el cobro abre con el anticipo ya aplicado. La cajera ajusta si se lleva más o menos, cobra
     * el saldo (si queda) y el pan sale del inventario. Antes había que volver a marcarlo a mano
     * y, "como ya está pagado", se entregaba sin pasar por la caja: no bajaba el inventario y el
     * anticipo quedaba abierto. También evita aplicar el anticipo a la compra de otro cliente.
     *
     * Se lee el anticipo de nuevo: si otra caja ya lo entregó, se dice en vez de cobrarlo dos veces.
     */
    fun deliverDeposit(companyId: String, depositId: String) {
        val start = _uiState.value
        val problem = when {
            !ConnectionStatus.isOnline.value -> offlineMessage("entregar anticipos")
            start.resellerSale != null -> "Termina la venta al revendedor antes de entregar un encargo."
            start.cart.isNotEmpty() -> "Hay otra cuenta en el carrito. Cóbrala o ponla en espera antes de entregar el encargo."
            else -> null
        }
        if (problem != null) { _uiState.update { it.copy(error = problem) }; return }
        viewModelScope.launch {
            _uiState.update { it.copy(isDepositBusy = true, error = null) }
            val open = runCatching { depositRepository.getOpen(companyId) }.getOrElse { e ->
                _uiState.update { it.copy(isDepositBusy = false, error = "No se pudo leer el anticipo: ${e.message}") }
                return@launch
            }
            val deposit = open.firstOrNull { it.id == depositId && it.isOpen }
            val s = _uiState.value
            val error = when {
                deposit == null -> "Ese anticipo ya se entregó o se devolvió."
                s.cart.isNotEmpty() -> "Hay otra cuenta en el carrito. Cóbrala o ponla en espera antes de entregar el encargo."
                else -> null
            }
            if (error != null || deposit == null) {
                _uiState.update { it.copy(isDepositBusy = false, openDeposits = open, error = error) }
                return@launch
            }
            // Encargo en texto (no se anotó del catálogo, o es del restaurante): la caja no sabe
            // qué es. Queda elegido con el carrito vacío; la cajera marca lo que se lleva y el
            // cobro abre con el anticipo ya aplicado. Antes había que acordarse de buscar el folio.
            if (deposit.deliverableItems().isEmpty()) {
                declinedPortionPrompts.clear()
                _uiState.update {
                    it.copy(
                        isDepositBusy = false, openDeposits = open, deliveringDeposit = deposit,
                        notice = "Marca lo que se lleva ${deposit.customerName} (${deposit.description}). " +
                            "Los Q ${deposit.remaining.fmtMoney(2)} de ${deposit.folio} se aplican al cobrar."
                    )
                }
                return@launch
            }
            val missing = mutableListOf<String>()
            val now = Clock.System.now().toEpochMilliseconds()
            val lines = deposit.deliverableItems().mapIndexedNotNull { index, item ->
                val product = s.productsById[item.productId] ?: run { missing += item.productName; return@mapIndexedNotNull null }
                val agreed = item.unitPrice.takeIf { it > 0.004 }
                val current = if (agreed == null) resolveProductPrice(product) else null
                CartLine(
                    // El mismo producto puede venir dos veces: en combo y suelto.
                    key = "prod_${product.id}_${now}_$index",
                    productId = product.id,
                    productName = product.name,
                    quantity = item.quantity,
                    unitPrice = agreed ?: current!!.first,
                    priceListId = retailPriceListId,
                    priceSource = if (agreed != null) SaleLinePriceSource.DEPOSIT_AGREED else current!!.second
                )
            }
            if (lines.isEmpty()) {
                _uiState.update {
                    it.copy(isDepositBusy = false, openDeposits = open,
                        error = "Los productos de ${deposit.folio} ya no están en el catálogo de la caja: márcalos a mano.")
                }
                return@launch
            }
            declinedPortionPrompts.clear()
            _uiState.update {
                it.copy(
                    isDepositBusy = false,
                    openDeposits = open,
                    cart = lines,
                    deliveringDeposit = deposit,
                    askDeliveryScope = true,
                    notice = if (missing.isEmpty()) null
                        else "Ya no están en el catálogo de la caja, márcalos a mano: ${missing.joinToString()}."
                )
            }
        }
    }

    /**
     * Anticipos con saldo de todas las sucursales: el cliente recoge donde quiera.
     *
     * [maxAgeMs] > 0: si la lista se leyó hace menos de eso, no se vuelve a pedir. El cobro lo
     * usa así: abrir "Cobrar" consultaba todos los anticipos de la empresa en CADA venta, y el
     * diálogo se redibujaba al llegar la respuesta. Una lista de hace un minuto no es riesgo:
     * aplicar un anticipo lo revalida en una transacción (si otra caja ya lo usó, el cobro se
     * corta sin mover nada).
     */
    fun loadOpenDeposits(companyId: String, maxAgeMs: Long = 0L) {
        val now = Clock.System.now().toEpochMilliseconds()
        val loadedAt = _uiState.value.openDepositsLoadedAt
        if (maxAgeMs > 0 && loadedAt > 0 && now - loadedAt < maxAgeMs) return
        viewModelScope.launch {
            runCatching { depositRepository.getOpen(companyId) }
                .onSuccess { list ->
                    _uiState.update {
                        it.copy(openDeposits = list, openDepositsLoadedAt = Clock.System.now().toEpochMilliseconds())
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(error = "No se pudieron cargar los anticipos: ${e.message}") } }
        }
    }

    /** Sucursales que venden (activas): el cliente puede recoger en cualquiera. */
    fun loadPickupBranches(companyId: String) {
        viewModelScope.launch {
            runCatching { branchRepository.getBranches(companyId) }
                .onSuccess { list ->
                    _uiState.update { s ->
                        s.copy(pickupBranches = list
                            .filter { it.active && com.bakery.erp.model.BranchCapability.CAN_SELL in it.capabilities }
                            .sortedBy { it.name.lowercase() })
                    }
                }
        }
    }

    /** Pedidos de clientes que todavía aceptan anticipo (con saldo, no entregados ni cancelados). */
    fun loadDepositOrders(companyId: String) {
        viewModelScope.launch {
            val now = Clock.System.now().toEpochMilliseconds()
            val day = 24L * 3600 * 1000
            runCatching { customerOrderRepository.getOrdersInRange(companyId, now - 30 * day, now + 365 * day) }
                .onSuccess { list ->
                    _uiState.update { s ->
                        s.copy(depositOrders = list.filter { it.acceptsDeposit() }.sortedBy { it.deliveryDate })
                    }
                }
        }
    }

    /**
     * Entregado con su anticipo aplicado: el pedido registra lo que se pagó hoy (el saldo) y,
     * si ya no debe nada, queda entregado. No crítico para el cobro, que ya está escrito: si
     * falla, se avisa para marcarlo a mano desde el pedido.
     */
    private fun completeOrderOnDelivery(
        companyId: String,
        currentUser: User,
        deposit: com.bakery.erp.model.CustomerDeposit,
        paidToday: Double,
        method: String,
        saleId: String
    ) {
        val session = _uiState.value.session
        val branch = _uiState.value.branch
        viewModelScope.launch {
            runCatching {
                val orderId = deposit.customerOrderId
                if (paidToday > 0.004) {
                    customerOrderRepository.recordPayment(companyId, orderId, com.bakery.erp.model.CustomerOrderPayment(
                        type = com.bakery.erp.model.CustomerOrderPaymentType.BALANCE,
                        amount = paidToday,
                        method = method,
                        saleId = saleId,
                        cashSessionId = session?.id.orEmpty(),
                        branchId = branch?.id.orEmpty(),
                        receivedByUserId = currentUser.id,
                        receivedByUserName = currentUser.displayName,
                        notes = "Saldo al entregar · anticipo ${deposit.folio}",
                        depositId = deposit.id,
                        depositFolio = deposit.folio
                    ))
                }
                val order = customerOrderRepository.getOrder(companyId, orderId)
                if (order != null && order.balanceAmount <= 0.004 &&
                    order.status != com.bakery.erp.model.CustomerOrderStatus.DELIVERED &&
                    order.status != com.bakery.erp.model.CustomerOrderStatus.CANCELLED
                ) {
                    customerOrderRepository.updateOrderStatus(companyId, orderId, com.bakery.erp.model.CustomerOrderStatus.DELIVERED)
                }
            }.onFailure { e ->
                _uiState.update { it.copy(error = "La venta quedó, pero no se pudo cerrar el pedido: ${e.message}") }
            }
        }
    }

    /**
     * Recibe un anticipo en la caja abierta. El efectivo entra a la gaveta como movimiento (el
     * cuadre de ESTA caja lo explica) y NO como venta: la venta ocurre al entregar el encargo.
     * Si es de un pedido, queda registrado como pago del pedido.
     */
    fun receiveDeposit(companyId: String, currentUser: User, input: DepositInput, print: Boolean = true) {
        if (!requireOnline("recibir anticipos")) return
        val session = _uiState.value.session ?: return
        val branch = _uiState.value.branch ?: return
        if (_uiState.value.isDepositBusy || input.amount <= 0.0) return
        // Otra vez acá y no solo en el diálogo: pudo quedar abierto mientras la hora pasaba.
        com.bakery.erp.model.depositDeliveryProblem(input.deliveryAt, Clock.System.now().toEpochMilliseconds())?.let { problem ->
            _uiState.update { it.copy(error = problem) }; return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isDepositBusy = true, error = null) }
            runCatching {
                val saved = depositRepository.create(companyId, com.bakery.erp.model.CustomerDeposit(
                    customerName = input.customerName,
                    customerPhone = input.customerPhone,
                    description = input.description,
                    deliveryLabel = input.deliveryLabel,
                    deliveryAt = input.deliveryAt,
                    items = input.items,
                    isRestaurant = input.isRestaurant,
                    pickupBranchId = input.pickupBranchId.ifBlank { branch.id },
                    pickupBranchName = input.pickupBranchName.ifBlank { branch.name },
                    amount = money(input.amount),
                    method = input.method,
                    branchId = branch.id,
                    branchName = branch.name,
                    sessionId = session.id,
                    registerName = session.registerName,
                    receivedByUserId = currentUser.id,
                    receivedByUserName = currentUser.displayName,
                    customerOrderId = input.orderId,
                    customerOrderLabel = input.orderLabel,
                    paidInFull = input.paidInFull
                ))
                // Tarjeta o transferencia no son efectivo, pero el voucher queda en ESTA gaveta y
                // el dinero llega hoy al banco: suman al cuadre de vouchers de este turno (no a
                // ventas). Antes no sumaban a nada y el voucher del anticipo salía como sobrante.
                com.bakery.erp.model.nonSaleReceiptField(input.method)?.let { field ->
                    cashSessionRepository.applyTotalsDeltas(companyId, session.id, mapOf(field to saved.amount))
                }
                if (input.method == SalePaymentMethod.CASH) {
                    cashSessionRepository.addMovement(companyId, com.bakery.erp.model.CashMovement(
                        sessionId = session.id,
                        type = com.bakery.erp.model.CashMovementType.DEPOSIT,
                        amount = saved.amount,
                        reason = "Anticipo ${saved.folio} · ${saved.customerName}",
                        createdByUserId = currentUser.id,
                        createdByUserName = currentUser.displayName,
                        createdByEmployeeId = currentUser.operatorEmployeeId,
                        sourceDepositId = saved.id
                    ))
                }
                if (saved.customerOrderId.isNotBlank()) {
                    // El pedido ve el anticipo como pago suyo (abonado y saldo se recalculan). Si
                    // esto falla, el dinero ya está bien registrado: se avisa y el anticipo sigue.
                    runCatching {
                        customerOrderRepository.recordPayment(companyId, saved.customerOrderId, com.bakery.erp.model.CustomerOrderPayment(
                            type = com.bakery.erp.model.CustomerOrderPaymentType.ADVANCE,
                            amount = saved.amount,
                            method = saved.method,
                            cashSessionId = session.id,
                            branchId = branch.id,
                            receivedByUserId = currentUser.id,
                            receivedByUserName = currentUser.displayName,
                            notes = "Anticipo ${saved.folio}",
                            depositId = saved.id,
                            depositFolio = saved.folio
                        ))
                    }.onFailure { e ->
                        _uiState.update { it.copy(error = "Anticipo ${saved.folio} recibido, pero no se registró en el pedido: ${e.message}") }
                    }
                }
                saved
            }.onSuccess { saved ->
                _uiState.update {
                    it.copy(
                        isDepositBusy = false,
                        // "Solo guardar" (sin impresora, o el cliente no lo quiere): se reimprime
                        // después desde "Anticipos pendientes".
                        depositToPrint = if (print) saved else null,
                        depositSavedAt = Clock.System.now().toEpochMilliseconds(),
                        openDeposits = listOf(saved) + it.openDeposits,
                        notice = (if (saved.paidInFull) "Encargo ${saved.folio} pagado" else "Anticipo ${saved.folio} recibido") +
                            ": Q ${saved.amount.fmtMoney(2)}" + pacheOrderReminder(saved)
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isDepositBusy = false, error = e.message) } }
        }
    }

    /**
     * Corrige el encargo de un anticipo (productos, descripción, entrega). El dinero no se toca:
     * ya está en el cuadre de la caja que lo recibió; si el encargo ahora vale más o menos, la
     * diferencia se arregla al entregarlo, como siempre.
     */
    fun editDeposit(
        companyId: String,
        currentUser: User,
        deposit: com.bakery.erp.model.CustomerDeposit,
        input: DepositInput,
        print: Boolean
    ) {
        if (!requireOnline("editar anticipos")) return
        val s = _uiState.value
        if (s.isDepositBusy) return
        if (s.deliveringDeposit?.id == deposit.id) {
            _uiState.update { it.copy(error = "Ese encargo se está entregando. Termina o quítalo del carrito antes de editarlo.") }
            return
        }
        // Un encargo atrasado sí se corrige sin mover su fecha; moverlo al pasado, no.
        if (input.deliveryAt != deposit.deliveryAt) {
            com.bakery.erp.model.depositDeliveryProblem(input.deliveryAt, Clock.System.now().toEpochMilliseconds())?.let { problem ->
                _uiState.update { it.copy(error = problem) }; return
            }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isDepositBusy = true, error = null) }
            runCatching {
                depositRepository.edit(
                    companyId, deposit.id,
                    com.bakery.erp.model.CustomerDepositEdit(
                        customerName = input.customerName,
                        customerPhone = input.customerPhone,
                        description = input.description,
                        deliveryAt = input.deliveryAt,
                        deliveryLabel = input.deliveryLabel,
                        items = input.items,
                        isRestaurant = input.isRestaurant,
                        pickupBranchId = input.pickupBranchId,
                        pickupBranchName = input.pickupBranchName
                    ),
                    currentUser.displayName
                )
            }.onSuccess { saved ->
                _uiState.update {
                    it.copy(
                        isDepositBusy = false,
                        depositToPrint = if (print) saved else null,
                        depositEditedAt = Clock.System.now().toEpochMilliseconds(),
                        openDeposits = it.openDeposits.map { d -> if (d.id == saved.id) saved else d },
                        notice = "${saved.folio} corregido" + pacheOrderReminder(saved)
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isDepositBusy = false, error = e.message) } }
        }
    }

    /** Si el encargo lleva paches, recordar que falta guardarlo en el pedido de paches. */
    private fun pacheOrderReminder(deposit: com.bakery.erp.model.CustomerDeposit): String {
        val products = _uiState.value.productsById
        val hasPaches = deposit.deliverableItems().any {
            products[it.productId]?.productionArea == com.bakery.erp.model.ProductionArea.PACHERIA
        }
        return if (hasPaches) ". Lleva paches: abre el pedido de paches de ${deposit.effectivePickupBranchName} y guárdalo" else ""
    }

    /**
     * Devuelve lo que queda de un anticipo, en efectivo de ESTA gaveta. Se valida contra el
     * efectivo de la sesión recién leída: no se entrega dinero que no está.
     */
    fun refundDeposit(companyId: String, currentUser: User, deposit: com.bakery.erp.model.CustomerDeposit, reason: String) {
        if (!requireOnline("devolver anticipos")) return
        val session = _uiState.value.session ?: return
        if (_uiState.value.isDepositBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isDepositBusy = true, error = null) }
            runCatching {
                val fresh = cashSessionRepository.getSession(companyId, session.id)
                    ?: throw IllegalStateException("La sesión de caja ya no existe.")
                // El saldo recién leído: si se acaba de aplicar una parte, lo que se devuelve es el resto.
                val toRefund = depositRepository.get(companyId, deposit.id)?.remaining ?: deposit.remaining
                if (fresh.expectedCashNow + 0.004 < toRefund) {
                    throw IllegalStateException(
                        "En esta caja hay Q ${fresh.expectedCashNow.fmtMoney(2)}: no alcanza para devolver Q ${toRefund.fmtMoney(2)} " +
                            "de ${deposit.folio}. Queda a favor del cliente."
                    )
                }
                val amount = depositRepository.refund(companyId, deposit.id, currentUser.displayName, reason)
                cashSessionRepository.addMovement(companyId, com.bakery.erp.model.CashMovement(
                    sessionId = session.id,
                    type = com.bakery.erp.model.CashMovementType.WITHDRAWAL,
                    amount = amount,
                    reason = "Devolución anticipo ${deposit.folio} · ${deposit.customerName}",
                    createdByUserId = currentUser.id,
                    createdByUserName = currentUser.displayName,
                    createdByEmployeeId = currentUser.operatorEmployeeId,
                    sourceDepositId = deposit.id
                ))
                if (deposit.customerOrderId.isNotBlank()) {
                    // Pago negativo: el pedido vuelve a deber lo devuelto.
                    runCatching {
                        customerOrderRepository.recordPayment(companyId, deposit.customerOrderId, com.bakery.erp.model.CustomerOrderPayment(
                            type = com.bakery.erp.model.CustomerOrderPaymentType.ADVANCE,
                            amount = -amount,
                            method = com.bakery.erp.model.CustomerOrderPaymentMethod.CASH,
                            cashSessionId = session.id,
                            receivedByUserId = currentUser.id,
                            receivedByUserName = currentUser.displayName,
                            notes = "Devolución anticipo ${deposit.folio}: $reason",
                            depositId = deposit.id,
                            depositFolio = deposit.folio
                        ))
                    }
                }
                amount
            }.onSuccess { amount ->
                _uiState.update {
                    it.copy(
                        isDepositBusy = false,
                        openDeposits = it.openDeposits.filterNot { d -> d.id == deposit.id },
                        notice = "Anticipo ${deposit.folio} devuelto: Q ${amount.fmtMoney(2)}"
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isDepositBusy = false, error = e.message) } }
        }
    }

    fun reprintDeposit(deposit: com.bakery.erp.model.CustomerDeposit) = _uiState.update { it.copy(depositToPrint = deposit) }
    fun consumeDepositToPrint() = _uiState.update { it.copy(depositToPrint = null) }

    /** Nombre comercial para el encabezado de los comprobantes, igual que el ticket. */
    fun receiptCompanyName(): String = organizationName.ifEmpty { _uiState.value.branch?.name ?: "" }

    /**
     * Carga los cobros de la sesión para "Último cobro". Los de este aparato ya están en
     * memoria con su detalle; esto cubre el caso de que la app se haya reiniciado a media
     * jornada, leyendo las ventas de la sesión (sin sus líneas).
     */
    fun loadRecentCheckouts(companyId: String) {
        val session = _uiState.value.session ?: return
        if (_uiState.value.recentCheckouts.isNotEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingCheckouts = true) }
            runCatching { saleRepository.getSalesForSession(companyId, session.id) }
                .onSuccess { sales ->
                    _uiState.update {
                        it.copy(
                            isLoadingCheckouts = false,
                            recentCheckouts = checkoutsFromSales(sales).take(MAX_RECENT_CHECKOUTS)
                        )
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(isLoadingCheckouts = false, error = e.message) } }
        }
    }

    /**
     * Cobra en ESTA caja un abono a una cuenta de crédito. El efectivo entra a la gaveta como
     * ingreso (cuenta para el cuadre); tarjeta y transferencia suman al cuadre de vouchers del
     * turno ([com.bakery.erp.model.CashSession.totalCardReceipts]), no a ventas.
     *
     * El abono se escribe antes que el movimiento de caja: si la caja fallara, la deuda ya
     * bajó y el error lo dice — al revés, la gaveta tendría dinero que no le baja a nadie.
     */
    fun collectCreditPayment(
        companyId: String,
        currentUser: User,
        account: com.bakery.erp.model.CreditAccount,
        amount: Double,
        method: String,
        tendered: Double,
        bills: Map<Int, Int>
    ) {
        if (!requireOnline("cobrar abonos de crédito")) return
        val session = _uiState.value.session ?: return
        val branch = _uiState.value.branch ?: return
        if (amount <= 0.0) return
        val isCash = method == SalePaymentMethod.CASH
        val effectiveTendered = if (isCash) tendered.coerceAtLeast(amount) else amount
        val change = if (isCash) effectiveTendered - amount else 0.0
        viewModelScope.launch {
            _uiState.update { it.copy(isCreditBusy = true, error = null) }
            runCatching {
                val movement = creditRepository.addMovement(companyId, com.bakery.erp.model.CreditMovement(
                    accountId = account.id,
                    accountName = account.name,
                    type = com.bakery.erp.model.CreditMovementType.PAYMENT,
                    amount = -amount,
                    method = method,
                    description = "Pago en caja",
                    sessionId = session.id,
                    registerName = session.registerName,
                    branchId = branch.id,
                    branchName = branch.name,
                    createdByUserId = currentUser.id,
                    createdByUserName = currentUser.displayName,
                    createdByEmployeeId = currentUser.operatorEmployeeId
                ))
                // Como el anticipo: el voucher del abono queda en esta gaveta y va al banco hoy.
                com.bakery.erp.model.nonSaleReceiptField(method)?.let { field ->
                    cashSessionRepository.applyTotalsDeltas(companyId, session.id, mapOf(field to amount))
                }
                if (isCash) {
                    cashSessionRepository.addMovement(companyId, com.bakery.erp.model.CashMovement(
                        sessionId = session.id,
                        type = com.bakery.erp.model.CashMovementType.DEPOSIT,
                        amount = amount,
                        reason = "Abono a crédito: ${account.name}",
                        createdByUserId = currentUser.id,
                        createdByUserName = currentUser.displayName,
                        createdByEmployeeId = currentUser.operatorEmployeeId,
                        sourceCreditMovementId = movement.id
                    ))
                }
            }.onSuccess {
                val record = CheckoutRecord(
                    checkoutId = newCheckoutId(),
                    at = Clock.System.now().toEpochMilliseconds(),
                    method = method,
                    total = amount,
                    tendered = effectiveTendered,
                    change = change,
                    bills = bills.filterValues { it > 0 }.entries.sortedByDescending { it.key }
                        .map { it.key.toDouble() to it.value },
                    items = listOf("Abono a crédito · ${account.name}"),
                    cashierName = currentUser.displayName
                )
                _uiState.update {
                    it.copy(
                        isCreditBusy = false,
                        creditVersion = it.creditVersion + 1,
                        notice = "Abono de Q ${amount.fmtMoney(2)} a ${account.name}" +
                            if (change > 0.004) " · Vuelto Q ${change.fmtMoney(2)}" else "",
                        recentCheckouts = (listOf(record) + it.recentCheckouts).take(MAX_RECENT_CHECKOUTS)
                    )
                }
            }.onFailure { e -> _uiState.update { it.copy(isCreditBusy = false, error = e.message) } }
        }
    }

    /**
     * Adelanto de salario que sale de ESTA gaveta y se carga a la cuenta del colaborador.
     * Se valida contra el efectivo de la sesión recién leída: no se entrega dinero que no está.
     */
    fun giveEmployeeAdvance(
        companyId: String,
        currentUser: User,
        account: com.bakery.erp.model.CreditAccount,
        amount: Double,
        note: String
    ) {
        if (!requireOnline("dar adelantos")) return
        val session = _uiState.value.session ?: return
        val branch = _uiState.value.branch ?: return
        if (amount <= 0.0 || !account.isEmployee) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCreditBusy = true, error = null) }
            runCatching {
                val fresh = cashSessionRepository.getSession(companyId, session.id)
                    ?: throw IllegalStateException("La sesión de caja ya no existe.")
                if (fresh.status != com.bakery.erp.model.CashSessionStatus.OPEN) {
                    throw IllegalStateException("La caja fue cerrada.")
                }
                if (amount > fresh.expectedCashNow + 0.004) {
                    throw IllegalStateException(
                        "En la caja hay Q ${fresh.expectedCashNow.fmtMoney(2)}: no alcanza para un adelanto de Q ${amount.fmtMoney(2)}."
                    )
                }
                val movement = creditRepository.addMovement(companyId, com.bakery.erp.model.CreditMovement(
                    accountId = account.id,
                    accountName = account.name,
                    type = com.bakery.erp.model.CreditMovementType.ADVANCE,
                    amount = amount,
                    description = note.ifBlank { "Adelanto de caja" },
                    personName = account.name,
                    sessionId = session.id,
                    registerName = session.registerName,
                    branchId = branch.id,
                    branchName = branch.name,
                    method = SalePaymentMethod.CASH,
                    createdByUserId = currentUser.id,
                    createdByUserName = currentUser.displayName,
                    createdByEmployeeId = currentUser.operatorEmployeeId
                ))
                cashSessionRepository.addMovement(companyId, com.bakery.erp.model.CashMovement(
                    sessionId = session.id,
                    type = com.bakery.erp.model.CashMovementType.WITHDRAWAL,
                    amount = amount,
                    reason = "Adelanto: ${account.name}" + if (note.isNotBlank()) " · $note" else "",
                    createdByUserId = currentUser.id,
                    createdByUserName = currentUser.displayName,
                    createdByEmployeeId = currentUser.operatorEmployeeId,
                    sourceCreditMovementId = movement.id
                ))
            }.onSuccess {
                _uiState.update {
                    it.copy(isCreditBusy = false,
                        creditVersion = it.creditVersion + 1,
                        notice = "Adelanto de Q ${amount.fmtMoney(2)} a ${account.name}. Se descuenta en su planilla.")
                }
            }.onFailure { e -> _uiState.update { it.copy(isCreditBusy = false, error = e.message) } }
        }
    }

    /**
     * La cajera corta enteros en porciones sin salir de la venta. El stock llega solo por el
     * listener de `observeStocks`; acá solo se avisa. Ver `FinishedStockRepository.applyPortioning`.
     */
    fun cutIntoPortions(companyId: String, portion: Product, wholes: Int, portionsPerWhole: Int, currentUser: User) {
        if (!requireOnline("porcionar")) return
        val st = _uiState.value
        val branch = st.branch ?: return
        if (st.isPortioning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isPortioning = true) }
            runCatching {
                finishedStockRepository.applyPortioning(
                    companyId,
                    com.bakery.erp.model.PortioningRequest(
                        branchId = branch.id,
                        branchName = branch.name,
                        portion = portion,
                        wholes = wholes,
                        portionsPerWhole = portionsPerWhole,
                        userId = currentUser.id,
                        userName = currentUser.displayName
                    )
                )
            }.onSuccess { n ->
                _uiState.update {
                    it.copy(isPortioning = false, portionPrompt = null, notice = "$n × ${portion.name} al inventario")
                }
            }.onFailure { e ->
                _uiState.update { it.copy(isPortioning = false, error = e.message ?: "No se pudo porcionar") }
            }
        }
    }

    /**
     * "Embolsar miga" (nov 2026): servicio al cliente anota cuántas bolsas llenó con la miga que
     * sacó la planta (`model/PlantTask.kt`). Es el único momento en que la miga entra al
     * inventario: el panadero la tuesta y la muele pero no la embolsa. A costo 0 porque el pan
     * desabrido ya se perdió como merma; cargarle costo lo contaría dos veces. TRANSFORMACION
     * porque eso es: merma convertida en producto.
     */
    fun bagFromWaste(companyId: String, product: Product, bags: Double, currentUser: User) {
        if (!requireOnline("embolsar miga")) return
        val st = _uiState.value
        val branch = st.branch ?: return
        if (st.isBagging || bags <= 0.0) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBagging = true) }
            runCatching {
                finishedStockRepository.applyMovement(
                    companyId,
                    com.bakery.erp.model.FinishedStockMovement(
                        productId = product.id,
                        productName = product.name,
                        branchId = branch.id,
                        branchName = branch.name,
                        type = com.bakery.erp.model.FinishedMovementType.TRANSFORMACION,
                        quantity = bags,
                        referenceType = com.bakery.erp.model.FinishedMovementReference.TRANSFORMATION,
                        reason = "Miga embolsada (de la merma)",
                        unitPriceAtMovement = 0.0,
                        createdByUserId = currentUser.id,
                        createdByUserName = currentUser.displayName.ifBlank { currentUser.email },
                        createdAt = kotlin.time.Clock.System.now().toEpochMilliseconds()
                    )
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(isBagging = false, notice = "${bags.toInt()} × ${product.name} al inventario")
                }
            }.onFailure { e ->
                _uiState.update { it.copy(isBagging = false, error = e.message ?: "No se pudo guardar la miga") }
            }
        }
    }

    /**
     * "Embolsar pan tostado" (24 nov 2026): servicio al cliente anota cuántos moldes tostó la
     * planta y cuántas bolsas llenó. Es el momento en que se transforma (−moldes al costo, +bolsas):
     * el panadero tuesta pero no empaca (`Product.bagsAtCounter`). Mismo camino que el diálogo
     * Transformar del inventario; no deja usar más moldes de los que hay.
     */
    fun bagTransformed(companyId: String, product: Product, sourceUnits: Double, bags: Double, currentUser: User) {
        if (!requireOnline("embolsar")) return
        val st = _uiState.value
        val branch = st.branch ?: return
        if (st.isBagging || sourceUnits <= 0.0 || bags <= 0.0) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBagging = true) }
            runCatching {
                com.bakery.erp.domain.runTransformation(
                    finishedStockRepository, ingredientRepository, companyId, product,
                    branch.id, branch.name, sourceUnits, bags, "Embolsado en caja", currentUser
                )
            }.onSuccess { warnings ->
                _uiState.update {
                    it.copy(
                        isBagging = false,
                        notice = "${bags.toInt()} × ${product.name} al inventario (${sourceUnits.toInt()} ${product.transformFromProductName} usados)" +
                            if (warnings.isEmpty()) "" else ". " + warnings.joinToString(" ")
                    )
                }
            }.onFailure { e ->
                _uiState.update { it.copy(isBagging = false, error = e.message ?: "No se pudo embolsar") }
            }
        }
    }

    /**
     * Lo del POS que necesita internet (ver confirmSale). Sin conexión avisa y devuelve false;
     * así no se queda girando esperando una respuesta que no va a llegar.
     */
    private fun requireOnline(action: String): Boolean {
        if (ConnectionStatus.isOnline.value) return true
        _uiState.update { it.copy(error = offlineMessage(action)) }
        return false
    }

    private fun offlineMessage(action: String) =
        "Sin internet no se puede $action. Esperá a que vuelva la conexión."

    fun clearNotice() { _uiState.update { it.copy(notice = null) } }

    /**
     * Cuánto se le descontaría al carrito si lo compra un colaborador con derecho y paga en
     * efectivo: el % de CADA producto sobre su línea. El pan de grupo y las cuentas del
     * restaurante no tienen producto, así que no descuentan.
     */
    fun employeeDiscountAmount(): Double {
        val st = _uiState.value
        val lines = st.cart.filter { it.isBakery && !it.isGroup && it.productId.isNotEmpty() && it.comboName.isEmpty() }
            .map { it.productId to it.subtotal }
        val percents = st.productsById.mapValues { it.value.employeeDiscountPercent }
        return com.bakery.erp.model.employeeCashDiscount(lines, percents)
    }

    private fun newCheckoutId(): String =
        "co_" + Clock.System.now().toEpochMilliseconds().toString(36) +
            kotlin.random.Random.nextInt(0, 36 * 36 * 36).toString(36)

    /** Dispara la impresión del último ticket. Reporta errores vía `error` en el state. */
    fun printLastReceipt() {
        val data = _uiState.value.lastReceiptData ?: return
        if (_uiState.value.isPrinting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isPrinting = true) }
            val started = Clock.System.now().toEpochMilliseconds()
            val result = receiptPrinter.print(data)
            // El aviso de "Imprimiendo" dura al menos un momento: la térmica responde en medio
            // segundo y un parpadeo no se alcanza a leer — parecía que el botón no hacía nada.
            val elapsed = Clock.System.now().toEpochMilliseconds() - started
            if (elapsed < MIN_PRINTING_FEEDBACK_MS) kotlinx.coroutines.delay(MIN_PRINTING_FEEDBACK_MS - elapsed)
            result
                .onFailure { e ->
                    _uiState.update { it.copy(isPrinting = false, error = e.message ?: "Error al imprimir") }
                }
                .onSuccess {
                    _uiState.update { it.copy(isPrinting = false, printedAt = Clock.System.now().toEpochMilliseconds()) }
                }
        }
    }

    /** Cierra el diálogo de éxito y descarta el último ticket. */
    fun dismissLastSale() {
        _uiState.update { it.copy(lastReceiptData = null, lastSaleSummary = null, invoiceProgress = null) }
    }

    /** La sucursal abierta tiene un NIT asignado. Que el NIT esté activo lo decide el servidor. */
    fun canInvoice(): Boolean = _uiState.value.branch?.felProfileId?.isNotBlank() == true

    /**
     * Cuentas del restaurante del carrito que se pueden facturar acá: las que ComandaYa no
     * facturó. Se mira la lista viva de pendientes y no el carrito, porque el mesero puede
     * facturarla en ComandaYa mientras la cuenta ya está en el carrito de la caja.
     */
    fun invoiceableRestaurantIds(restaurantCart: List<CartLine> = _uiState.value.cart.filter { it.isRestaurant }): Set<String> {
        val pending = _uiState.value.pendingCollections.associateBy { it.id }
        return restaurantCart.map { it.pendingSaleId }
            .filter { id -> pending[id]?.invoiceStatus.isNullOrBlank() }
            .toSet()
    }

    /** El cobro sale con "Facturar" marcado en esta sucursal. */
    fun invoiceByDefault(): Boolean = canInvoice() && _uiState.value.branch?.invoiceByDefault == true

    /** Nombre del NIT en la SAT, para que la cajera confirme a quién le factura. */
    suspend fun lookupNit(companyId: String, nit: String): Result<String?> {
        val branchId = _uiState.value.branch?.id ?: return Result.success(null)
        // Sin internet la llamada se quedaría esperando: el nombre se escribe a mano.
        if (!ConnectionStatus.isOnline.value) return Result.failure(IllegalStateException("Sin conexión"))
        return runCatching { felRepository.lookupNit(companyId, branchId, nit) }
    }

    /**
     * Pide la certificación y espera hasta [INVOICE_WAIT_MS]. Digifact tarda de 2 a 45 s; esperar
     * siempre lo peor trabaría la fila en sus días malos. Si no contesta a tiempo, la venta ya
     * está guardada con su factura pedida y el servidor la termina solo — el acuse lo dice y la
     * factura aparece después en el historial.
     */
    private fun certifyInvoice(companyId: String, saleIds: List<String>, request: FelInvoiceRequest) {
        // El progreso se ata a la primera venta del cobro: es la que el acuse conoce.
        val saleId = saleIds.first()
        viewModelScope.launch {
            val progress = runCatching {
                withTimeoutOrNull(INVOICE_WAIT_MS) {
                    // La venta de pan sube en segundo plano (el cobro no espera al servidor). Si
                    // se pide la factura antes de que llegue, el servidor no la encuentra y la
                    // llamada falla: el barrido terminaba facturando solo la cuenta del
                    // restaurante (26 nov 2026). Se espera a que no quede ninguna por subir.
                    ConnectionStatus.pendingSales.first { it == 0 }
                    felRepository.certifySales(companyId, saleIds, request)
                }
            }.fold(
                onSuccess = { r ->
                    if (r == null) InvoiceProgress(saleId, FelInvoiceStatus.PENDIENTE,
                        "Digifact está tardando. La factura se completa sola y queda en el historial de ventas.")
                    else InvoiceProgress(saleId, r.status, r.message, r)
                },
                onFailure = { e ->
                    val msg = e.message.orEmpty()
                    // Configuración (sucursal sin NIT, NIT desactivado): el servidor ya la marcó
                    // RECHAZADA y reintentar no la arregla.
                    if (msg.contains("failed", ignoreCase = true) && msg.contains("precondition", ignoreCase = true))
                        InvoiceProgress(saleId, FelInvoiceStatus.RECHAZADO, msg.replaceFirst(Regex("^[A-Z_]+:\\s*"), ""))
                    else InvoiceProgress(saleId, FelInvoiceStatus.PENDIENTE,
                        "No se pudo pedir la factura ahora. La venta quedó guardada y la factura se reintenta sola.")
                }
            )
            _uiState.update { s ->
                if (s.invoiceProgress?.saleId != saleId) return@update s
                // Certificada: el ticket del cobro pasa a llevar la factura y el QR, así el
                // "Imprimir ticket" del acuse ya imprime la representación gráfica.
                val certified = progress.result?.takeIf { progress.status == FelInvoiceStatus.CERTIFICADO }
                s.copy(
                    invoiceProgress = progress,
                    lastReceiptData = if (certified != null) s.lastReceiptData?.copy(
                        invoice = com.bakery.erp.model.receiptInvoiceFrom(certified, formatReceiptTimestamp(certified.certifiedAt))
                    ) else s.lastReceiptData
                )
            }
        }
    }

    /** Facturas cobradas sin internet que esta caja pide apenas suben sus ventas. */
    private data class OfflineInvoice(
        val companyId: String,
        val saleIds: List<String>,
        val request: FelInvoiceRequest,
        val total: Double
    )

    private val offlineInvoices = mutableListOf<OfflineInvoice>()
    private var offlineInvoiceJob: Job? = null

    /**
     * La venta ya va SOLICITADA y con el receptor adentro: el barrido del servidor
     * (`felReintentarPendientes`, cada 5 min) la factura aunque esta caja no vuelva a abrirse.
     * Esto solo la adelanta: apenas hay internet y no queda ninguna venta por subir, se pide
     * como cualquier otra. Si chocan las dos, el candado del DTE deja pasar una.
     */
    private fun queueOfflineInvoice(companyId: String, saleIds: List<String>, request: FelInvoiceRequest, total: Double) {
        offlineInvoices += OfflineInvoice(companyId, saleIds, request, total)
        if (offlineInvoiceJob?.isActive == true) return
        offlineInvoiceJob = viewModelScope.launch {
            combine(ConnectionStatus.isOnline, ConnectionStatus.pendingSales) { online, pending -> online && pending == 0 }
                .first { it }
            flushOfflineInvoices()
        }
    }

    private suspend fun flushOfflineInvoices() {
        val queued = offlineInvoices.toList()
        offlineInvoices.clear()
        queued.forEach { inv ->
            val result = runCatching { felRepository.certifySales(inv.companyId, inv.saleIds, inv.request) }.getOrNull()
                ?: return@forEach  // Lo termina el barrido.
            // La cajera ya está en otra venta: un rechazo (NIT inexistente, que sin internet no
            // se pudo consultar) se avisa, porque nadie más lo va a ver hasta revisar el historial.
            if (result.status == FelInvoiceStatus.RECHAZADO) {
                _uiState.update {
                    it.copy(error = "La factura de Q ${inv.total.fmtMoney(2)} cobrada sin internet no se emitió: " +
                        "${result.message}. Corregila desde el historial de ventas.")
                }
            }
            _uiState.update { s ->
                if (s.invoiceProgress?.saleId != inv.saleIds.first()) return@update s
                val certified = result.takeIf { result.status == FelInvoiceStatus.CERTIFICADO }
                s.copy(
                    invoiceProgress = InvoiceProgress(inv.saleIds.first(), result.status, result.message, result),
                    lastReceiptData = if (certified != null) s.lastReceiptData?.copy(
                        footerMessage = ReceiptData.DEFAULT_FOOTER,
                        invoice = com.bakery.erp.model.receiptInvoiceFrom(certified, formatReceiptTimestamp(certified.certifiedAt))
                    ) else s.lastReceiptData
                )
            }
        }
    }

    fun clearLastSaleSummary() { _uiState.update { it.copy(lastSaleSummary = null) } }
    fun clearError() { _uiState.update { it.copy(error = null) } }

    private fun buildReceiptData(sale: Sale, lines: List<CartLine>, branch: Branch, invoiced: Boolean = false): ReceiptData =
        saleReceiptData(
            sale = sale,
            lines = receiptLinesWithSurcharge(
                lines.filterNot { it.cardSurcharge }.map { l -> ReceiptLine(l.productName, l.quantity, l.unitPrice, l.subtotal) },
                restaurant = lines.filterNot { it.cardSurcharge }.map { it.isRestaurant },
                surcharge = lines.filter { it.cardSurcharge }.sumOf { it.subtotal },
                invoiced = invoiced
            ),
            branchName = branch.name,
            branchLocation = branch.location,
            organizationName = organizationName
        )


    // ── Helpers ───────────────────────────────────────────────────────────

    /** Devuelve (precio, source). `salePrice` es la fuente de verdad para retail. */
    private fun resolveProductPrice(product: Product): Pair<Double, String> {
        resellerPriceFor(product)?.let { r ->
            val source = if (r.source == PriceSource.PRODUCT_OVERRIDE) SaleLinePriceSource.PRODUCT_OVERRIDE
                         else SaleLinePriceSource.LIST_FACTOR
            return r.unitPrice to source
        }
        return product.salePrice to SaleLinePriceSource.PRODUCT_SALE_PRICE
    }

    // ── Venta a revendedor ─────────────────────────────────────────────────

    /** Precio del revendedor en curso, o null si no hay venta a revendedor o no tiene precio. */
    private fun resellerPriceFor(product: Product): ResolvedPrice? =
        _uiState.value.resellerSale?.prices?.get(product.id)?.takeIf { it.found && it.unitPrice > 0 }

    /** Lo que la ficha muestra y lo que se cobra. Null = sin precio para este revendedor. */
    fun unitPriceFor(product: Product): Double? =
        if (_uiState.value.resellerSale == null) product.salePrice else resellerPriceFor(product)?.unitPrice

    /** Precio por pan del grupo. Null = el revendedor no tiene un precio único para el grupo. */
    fun groupPriceFor(category: POSCategory): Double? {
        val resale = _uiState.value.resellerSale ?: return category.groupUnitPrice
        return groupListPrice(category, _uiState.value.productsById, resale.prices, resale.list)
    }

    fun loadResellers(companyId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingResellers = true) }
            val list = runCatching { externalCustomerRepository.getCustomers(companyId) }
                .getOrElse { emptyList() }
                .filter {
                    it.type == ExternalCustomerType.RESELLER && it.active &&
                        it.registrationStatus == ResellerRegistrationStatus.ACTIVE
                }
                .sortedBy { it.name.lowercase() }
            _uiState.update { it.copy(resellers = list, isLoadingResellers = false) }
        }
    }

    /**
     * Pasa la caja a venta a revendedor. Lo que ya estaba en el carrito se vuelve a cobrar con
     * la lista del revendedor: la cajera muchas veces empieza a marcar y después se entera de
     * que es revendedor, y obligarla a vaciar el carrito sería volver a marcar todo.
     */
    fun startResellerSale(companyId: String, customer: ExternalCustomer) {
        if (customer.priceListId.isBlank()) {
            _uiState.update {
                it.copy(error = "${customer.name} no tiene lista de precios. Asignale una en Clientes → Revendedores.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val list = priceListRepository.getList(companyId, customer.priceListId)
                    ?.takeIf { it.active }
                    ?: throw IllegalStateException(
                        "La lista de precios de ${customer.name} no existe o está desactivada."
                    )
                val overrides = priceListRepository.getPricesForList(companyId, list.id)
                ResellerSale(
                    customer = customer,
                    priceListId = list.id,
                    priceListName = list.name,
                    list = list,
                    prices = resolveListPrices(list, overrides, _uiState.value.products)
                )
            }.onSuccess { resale ->
                _uiState.update { it.copy(isLoading = false, resellerSale = resale) }
                repriceCart()
            }.onFailure { e ->
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    /** Vuelve a venta de mostrador; lo del carrito regresa al precio público. */
    fun endResellerSale() {
        if (_uiState.value.resellerSale == null) return
        _uiState.update { it.copy(resellerSale = null) }
        repriceCart()
    }

    /**
     * Recalcula el precio de cada renglón del carrito con el modo actual. Lo que no tiene precio
     * para el revendedor se saca y se avisa: dejarlo al precio público le cobraría de más sin
     * que la cajera lo note.
     */
    private fun repriceCart() {
        val state = _uiState.value
        val resale = state.resellerSale
        val categoriesById = state.posCategories.associateBy { it.id }
        val dropped = mutableListOf<String>()
        // Primero las ofertas: a revendedor no se le aplican (vuelven a una línea normal) y al
        // volver a mostrador se aplican otra vez.
        val withOffers = priceCartWithPromotions(state.cart, state.productsById, state.promotions,
            promotionClock(), enabled = resale == null)
        val repriced = withOffers.mapNotNull { line ->
            when {
                // La bolsa vale lo mismo para todos: no está en ninguna lista de precios.
                line.isRestaurant || line.isPackaging -> line
                // Ya tiene el precio de oferta: repreciarla la devolvería al normal.
                line.priceSource == SaleLinePriceSource.PROMOTION -> line
                line.isGroup -> {
                    val price = categoriesById[line.quickGroupId]?.let { groupPriceFor(it) }
                    if (price == null) { dropped += line.productName; null }
                    else line.copy(unitPrice = price, priceListId = resale?.priceListId ?: retailPriceListId)
                }
                else -> {
                    val product = state.productsById[line.productId]
                    if (product == null || unitPriceFor(product) == null) { dropped += line.productName; null }
                    else {
                        val (price, source) = resolveProductPrice(product)
                        line.copy(unitPrice = price, priceSource = source,
                            priceListId = resale?.priceListId ?: retailPriceListId)
                    }
                }
            }
        }
        _uiState.update {
            it.copy(
                cart = if (resale == null) applyCombosToCart(repriced, state.combos, promotionClock().date) else repriced,
                error = if (dropped.isEmpty()) it.error
                        else "Se sacaron del carrito por no tener precio de revendedor: ${dropped.joinToString()}"
            )
        }
    }

    /**
     * Stock disponible para un producto en la sucursal actual. 0 si no hay registro.
     *
     * Un producto respaldado por un insumo (el huevo) no tiene inventario de terminado: su
     * existencia es la del insumo, convertida a piezas vendibles. Sin esta rama el aviso de
     * sobreventa marcaría en rojo TODA venta de huevo, y un aviso que siempre suena deja
     * de avisar.
     */
    fun stockOf(productId: String): Double {
        val product = _uiState.value.productsById[productId]
        if (product != null && product.isIngredientBacked) {
            val available = _uiState.value.ingredientStockByIngredientId[product.linkedIngredientId] ?: 0.0
            val perSale = product.ingredientUnitsPerSale.takeIf { it > 0.0 } ?: 1.0
            return available / perSale
        }
        // La presentación no tiene inventario propio: cuántas bolsas salen del pan base.
        if (product != null && product.isPresentation) {
            val available = _uiState.value.stocksByProductId[product.stockFromProductId]?.currentStock ?: 0.0
            return kotlin.math.floor(available / product.stockUnitsPerSale)
        }
        return _uiState.value.stocksByProductId[productId]?.currentStock ?: 0.0
    }

    /**
     * Líneas del carrito cuya cantidad supera el stock disponible en la sucursal.
     * Se usa para advertir (no bloquea la venta): en panadería el conteo físico puede
     * diferir del sistema, así que se permite vender aunque el stock quede negativo.
     */
    fun oversoldLines(): List<CartLine> =
        // El grupo de precio no tiene un producto contra el cual comparar: su inventario lo
        // reparte el conteo de cierre.
        _uiState.value.cart.filter { it.hasProductStock && it.quantity > stockOf(it.productId) }
}

/** Ventana de ventas que ordena la pestaña "Todos" del POS. */
private const val POPULARITY_DAYS = 30

/** Cuántos cobros guarda "Último cobro" para ir hacia atrás. */
private const val MAX_RECENT_CHECKOUTS = 10

/** Cuánto se muestra, como mínimo, el aviso de "Imprimiendo ticket". */
private const val MIN_PRINTING_FEEDBACK_MS = 1_600L

/** Clave de la venta de pan en el reparto del anticipo (las del restaurante van por su id). */
private const val BAKERY_SALE_KEY = "__bakery__"

private fun money(v: Double): Double = kotlin.math.round(v * 100) / 100

/** Cuánto espera el acuse a que Digifact certifique antes de decir "se completa sola". */
private const val INVOICE_WAIT_MS = 15_000L

/** Pie del ticket de una venta facturada sin internet: la factura todavía no existe. */
private const val OFFLINE_INVOICE_FOOTER =
    "Factura electrónica en trámite: se emite al volver la conexión. ¡Gracias por su compra!"
