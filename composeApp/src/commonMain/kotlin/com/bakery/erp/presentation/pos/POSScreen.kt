package com.bakery.erp.presentation.pos

import com.bakery.erp.model.isRestaurantOrderFromPos
import com.bakery.erp.model.priceFor
import com.bakery.erp.model.bagsAtCounter
import com.bakery.erp.ui.BrandTopAppBar

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.TakeoutDining
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bakery.erp.domain.BluetoothPrinterManager
import com.bakery.erp.model.POSCategory
import androidx.compose.material.icons.filled.People
import com.bakery.erp.model.expectedCashNow
import com.bakery.erp.model.SalePaymentMethod
import com.bakery.erp.model.effectivePaymentBreakdown
import com.bakery.erp.model.hasPermission
import com.bakery.erp.model.Permission
import com.bakery.erp.model.groupDisplayName
import com.bakery.erp.model.groupSaleKey
import com.bakery.erp.model.PackagingItem
import com.bakery.erp.model.Product
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.ui.ProductImage
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtMoney
import kotlinx.coroutines.launch
import com.bakery.erp.ui.theme.BrandColors
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ShoppingBag
import com.bakery.erp.model.isPortion
import com.bakery.erp.presentation.finishedStock.PortioningDialog
import androidx.compose.material.icons.filled.DeleteSweep
import com.bakery.erp.model.isIngredientBacked
import com.bakery.erp.model.isPresentation

private const val FILTER_ALL = "__all__"

/** Naranja de aviso del sistema para sobreventa no bloqueante (ver BrandColors). */
private val POSWarningColor = BrandColors.AccentDeep

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun POSScreen(
    sessionId: String,
    onNavigateBack: () -> Unit,
    onNavigateToClose: (sessionId: String) -> Unit,
    /**
     * Anotar un gasto pagado con el efectivo de ESTA caja. Se ofrece desde acá —y no solo
     * desde el módulo de Gastos— porque es donde está quien tiene la gaveta abierta, y así
     * la caja no hay que elegirla: sale de la que se está operando.
     */
    onNavigateToCashExpense: (sessionId: String) -> Unit,
    /**
     * Movimientos de la caja abierta. Es donde la cajera ve lo que se pagó de su gaveta y
     * puede ir a corregirlo: hasta que existió, anotaba un gasto y no tenía forma de revisarlo
     * ni de deshacerlo sin cerrar la caja.
     */
    onNavigateToSessionDetail: (sessionId: String) -> Unit = {},
    /**
     * "Ventas de esta caja": encontrar el cobro que el cliente vuelve a reclamar (casi siempre
     * para facturarlo) sin buscarlo entre las ventas de toda la sucursal.
     */
    onNavigateToRegisterSales: (branchId: String, registerId: String) -> Unit = { _, _ -> },
    authViewModel: AuthViewModel,
    viewModel: POSViewModel,
    cashSessionViewModel: CashSessionViewModel,
    bluetoothPrinterManager: BluetoothPrinterManager,
    /** Cuentas de crédito: vender fiado, cobrar abonos y dar adelantos desde la caja. */
    creditViewModel: com.bakery.erp.presentation.credit.CreditViewModel? = null,
    /** Comprobantes que no son ticket de venta (anticipos de clientes). */
    documentPrinter: com.bakery.erp.domain.DocumentPrinter? = null,
    /** "Sacar de estantería": merma, accidente o regalo con la caja abierta. */
    counterRemovalViewModel: CounterRemovalViewModel? = null,
    /** Recordatorios: encargos por entregar y traslados por recibir en esta sucursal. */
    remindersViewModel: PosRemindersViewModel? = null,
    /** "Retiro de administración": a quién se le entrega el efectivo y su código. */
    cashPickupViewModel: CashPickupViewModel? = null,
    /** Órdenes del restaurante para llevar (solo empresas conectadas a ComandaYa). */
    restaurantOrderViewModel: RestaurantOrderViewModel? = null,
    /** Abre el traslado para recibirlo. */
    onOpenTransfer: (transferId: String) -> Unit = {},
    /**
     * La caja se cerró desde OTRO equipo (el dueño cuadró desde su celular): este punto de
     * venta ya no puede cobrar en ella y vuelve a la lista de cajas, donde el turno entregado
     * aparece con "Continuar".
     */
    onSessionClosedElsewhere: () -> Unit = onNavigateBack
) {
    val state by viewModel.uiState.collectAsState()
    val creditState = creditViewModel?.uiState?.collectAsState()?.value
    val authState by authViewModel.uiState.collectAsState()
    val companyId = authState.user?.orgId.orEmpty()
    val user = authState.user
    // Fiar, adelanto, descuento y cobro: de colaboradores solo los de esta sucursal (el dueño y
    // quien ve todas las sucursales, a todos). Lo que debe cada colaborador lo ve él y quien
    // administra créditos.
    // Se recuerda: la pantalla se redibuja con cada venta de la sucursal (existencias, sesión) y
    // filtrar todas las cuentas en cada redibujo era trabajo tirado.
    val seesAllCredit = user?.role == com.bakery.erp.model.UserRole.OWNER ||
        user?.hasPermission(com.bakery.erp.model.Permission.VIEW_ALL_BRANCHES) == true
    val creditBranchId = state.session?.branchId.orEmpty()
    val branchCreditAccounts = remember(creditState?.accounts, creditState?.employeeBranchByAccountId, creditBranchId, seesAllCredit) {
        com.bakery.erp.model.creditAccountsForBranch(
            creditState?.accounts.orEmpty(),
            creditState?.employeeBranchByAccountId.orEmpty(),
            creditBranchId,
            seesAll = seesAllCredit
        )
    }
    val showCreditBalance: (com.bakery.erp.model.CreditAccount) -> Boolean = { acc ->
        com.bakery.erp.model.showsCreditBalance(
            acc, user?.operatorEmployeeId.orEmpty(),
            seesBalances = com.bakery.erp.model.seesEmployeeBalances(user)
        )
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(companyId, sessionId) {
        if (companyId.isNotEmpty()) viewModel.load(companyId, sessionId)
    }
    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(it); viewModel.clearError() }
    }
    // Se escucha la caja en vivo: si la cerraron desde otro equipo, aquí ya no se cobra en ella.
    // (El cierre hecho en ESTE equipo sale por su propia pantalla y quita el POS de la pila.)
    val closedSession = state.session?.takeIf {
        it.id == sessionId && it.status == com.bakery.erp.model.CashSessionStatus.CLOSED
    }
    LaunchedEffect(closedSession?.id) {
        val s = closedSession ?: return@LaunchedEffect
        val who = s.closedByUserName.ifBlank { "Alguien" }
        cashSessionViewModel.showMessage(
            if (s.receivedByEmployeeName.isNotBlank())
                "$who cuadró la caja y se la entregó a ${s.receivedByEmployeeName}. Toca «Continuar» para seguir cobrando."
            else "$who cerró la caja. Para seguir cobrando hay que abrir caja."
        )
        onSessionClosedElsewhere()
    }
    val canSellOnCredit = user?.hasPermission(Permission.SELL_ON_CREDIT) == true
    val canCollectCredit = user?.hasPermission(Permission.COLLECT_CREDIT_PAYMENT) == true
    val canGiveAdvance = user?.hasPermission(Permission.GIVE_EMPLOYEE_ADVANCE) == true
    val usesCredit = creditViewModel != null && (canSellOnCredit || canCollectCredit || canGiveAdvance)
    // Las cuentas se recargan tras cada abono o venta fiada: el saldo que muestra el buscador
    // es lo que la cajera le dice al cliente.
    // Se cargan aunque la cajera no maneje créditos: el descuento de colaborador por pagar en
    // efectivo sale de esas mismas cuentas.
    // Solo al entrar y cuando ESTA caja movió una cuenta (venta fiada, abono, adelanto): antes se
    // recargaban con cada venta y cada aviso, leyendo todos los colaboradores de la empresa justo
    // cuando la cajera empezaba a marcar la venta siguiente.
    LaunchedEffect(companyId, state.creditVersion) {
        if (creditViewModel != null && companyId.isNotEmpty()) creditViewModel.load(companyId)
    }
    var paymentDiscountAccount by remember { mutableStateOf<com.bakery.erp.model.CreditAccount?>(null) }
    LaunchedEffect(state.notice) {
        state.notice?.let { snackbar.showSnackbar(it); viewModel.clearNotice() }
    }
    var creditCollectOpen by remember { mutableStateOf(false) }
    var advanceOpen by remember { mutableStateOf(false) }
    var portioningOpen by remember { mutableStateOf(false) }
    var baggingOpen by remember { mutableStateOf(false) }
    var transformBaggingOpen by remember { mutableStateOf(false) }
    var removalOpen by remember { mutableStateOf(false) }
    val removalState = counterRemovalViewModel?.uiState?.collectAsState()?.value
    LaunchedEffect(removalState?.notice) {
        removalState?.notice?.let {
            removalOpen = false
            counterRemovalViewModel?.clearNotice()
            snackbar.showSnackbar(it)
        }
    }
    LaunchedEffect(state.notice, state.isCreditBusy, state.isPortioning, state.isBagging) {
        // Cerrar el diálogo cuando terminó bien (hay aviso) — si falló, queda abierto con el error.
        if (!state.isCreditBusy && state.notice != null) { creditCollectOpen = false; advanceOpen = false }
        if (!state.isPortioning && state.notice != null) portioningOpen = false
        if (!state.isBagging && state.notice != null) baggingOpen = false
    }
    LaunchedEffect(state.justCollected) {
        state.justCollected?.let { collected ->
            snackbar.showSnackbar(
                "Recibido: ${collected.externalTableLabel.ifEmpty { "cuenta" }} · Q ${collected.total.fmt(2)}"
            )
            viewModel.clearJustCollected()
        }
    }
    // El snackbar se elimina — ahora la confirmación de venta se muestra en SaleSuccessDialog
    // (ver más abajo). Mantenemos clearLastSaleSummary para no dejar el flag colgado.

    var selectedFilter by rememberSaveable { mutableStateOf(FILTER_ALL) }
    var quantityFor by remember { mutableStateOf<Product?>(null) }
    var groupQuantityFor by remember { mutableStateOf<POSCategory?>(null) }
    var pickerSearchOpen by remember { mutableStateOf(false) }
    var paymentOpen by remember { mutableStateOf(false) }
    // Anticipos de clientes: recibir, ver los pendientes y el elegido en el cobro.
    var depositReceiveOpen by remember { mutableStateOf(false) }
    var depositsListOpen by remember { mutableStateOf(false) }
    var editingDeposit by remember { mutableStateOf<com.bakery.erp.model.CustomerDeposit?>(null) }
    LaunchedEffect(editingDeposit?.id) { if (editingDeposit != null) viewModel.loadPickupBranches(companyId) }
    LaunchedEffect(state.depositEditedAt) { editingDeposit = null }
    var paymentDeposit by remember { mutableStateOf<com.bakery.erp.model.CustomerDeposit?>(null) }
    var paymentTransferAccountId by remember { mutableStateOf("") }
    var paymentRefundLeftover by remember { mutableStateOf(false) }
    // Al abrir el cobro o la lista se traen los anticipos al día: otra caja pudo aplicar uno.
    // La lista de anticipos sí se pide fresca (ahí se devuelven); el cobro reusa la de hace
    // menos de 2 minutos y la lee en segundo plano apenas abre la caja, así "Cobrar" abre sin
    // esperar ninguna consulta.
    LaunchedEffect(depositsListOpen) {
        if (depositsListOpen) viewModel.loadOpenDeposits(companyId)
    }
    LaunchedEffect(paymentOpen, companyId, state.session?.id) {
        if (companyId.isNotEmpty() && state.session != null) {
            viewModel.loadOpenDeposits(companyId, maxAgeMs = if (paymentOpen) 2 * 60_000L else 10 * 60_000L)
        }
    }
    // "Entregar": el cobro abre con el anticipo del encargo ya aplicado (el diálogo lo marca igual).
    LaunchedEffect(paymentOpen) {
        if (paymentOpen) paymentDeposit = state.deliveringDeposit
    }
    // Pedidos con saldo, para ligarles el anticipo (pasteles, encargos especiales).
    LaunchedEffect(depositReceiveOpen) {
        if (depositReceiveOpen) {
            viewModel.loadDepositOrders(companyId)
            viewModel.loadPickupBranches(companyId)
        }
    }
    // Anticipo guardado (con o sin impresión): se cierra el diálogo y se recarga la caja, porque
    // el efectivo esperado cambió.
    LaunchedEffect(state.depositSavedAt) {
        if (state.depositSavedAt > 0L && depositReceiveOpen) {
            depositReceiveOpen = false
            viewModel.load(companyId, sessionId)
        }
    }
    // Comprobante por imprimir: recién recibido con "Guardar e imprimir", o una reimpresión.
    LaunchedEffect(state.depositToPrint) {
        val d = state.depositToPrint ?: return@LaunchedEffect
        documentPrinter?.takeIf { it.isAvailable }?.print(
            com.bakery.erp.util.buildCustomerDepositDocument(d, viewModel.receiptCompanyName(), formatReceiptTimestamp(d.receivedAt))
        )?.onFailure { e -> snackbar.showSnackbar("No se pudo imprimir el comprobante: ${e.message}") }
        viewModel.consumeDepositToPrint()
    }
    var cartSheetOpen by remember { mutableStateOf(false) }
    var btPickerOpen by remember { mutableStateOf(false) }
    var showTransfer by remember { mutableStateOf(false) }
    var showIncome by remember { mutableStateOf(false) }
    var showPickup by remember { mutableStateOf(false) }
    var pendingSheetOpen by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var lastCheckoutOpen by remember { mutableStateOf(false) }
    var resellerPickerOpen by remember { mutableStateOf(false) }
    // Cuentas en espera: diálogo para nombrarla, cuál se va a descartar, y el aviso del cierre.
    var holdDialogOpen by remember { mutableStateOf(false) }
    var discardTarget by remember { mutableStateOf<com.bakery.erp.model.HeldCart?>(null) }
    var closeBlockedOpen by remember { mutableStateOf(false) }
    // Depósitos al banco: sacar el dinero, y los que están sin boleta (bloquean el cierre).
    val cashState by cashSessionViewModel.uiState.collectAsState()
    val canBankDeposit = user?.hasPermission(Permission.BANK_DEPOSIT) == true
    var bankDepositOpen by remember { mutableStateOf(false) }
    var pendingDepositsOpen by remember { mutableStateOf(false) }
    var pendingBlocksClose by remember { mutableStateOf(false) }
    val slipActions = remember { BankSlipActions() }
    val registerIdForDeposits = state.session?.registerId.orEmpty()
    LaunchedEffect(companyId, registerIdForDeposits) {
        cashSessionViewModel.loadPendingBankDeposits(companyId, registerIdForDeposits)
    }
    // Para el cobro: a qué cuenta llegó una transferencia (con dos o más se elige).
    LaunchedEffect(companyId) { if (companyId.isNotEmpty()) cashSessionViewModel.loadBankAccounts(companyId) }
    LaunchedEffect(bankDepositOpen, state.session?.branchId) {
        val b = state.session?.branchId
        if (bankDepositOpen && b != null) cashSessionViewModel.loadEmployees(companyId, b)
    }
    val pendingDeposits = cashState.pendingBankDeposits.filter { it.registerId == registerIdForDeposits }
    LaunchedEffect(cashState.bankDepositNotice) {
        cashState.bankDepositNotice?.let { msg ->
            bankDepositOpen = false
            if (pendingDeposits.isEmpty()) pendingDepositsOpen = false
            // El esperado de la gaveta cambió: de eso cuelga el tope de lo que se paga de la caja.
            viewModel.load(companyId, sessionId)
            snackbar.showSnackbar(msg)
            cashSessionViewModel.clearBankDepositNotice()
        }
    }
    LaunchedEffect(cashState.error) {
        cashState.error?.let { snackbar.showSnackbar(it); cashSessionViewModel.clearError() }
    }
    // Recordatorios de la sucursal: se escuchan mientras la caja está abierta en pantalla.
    val reminders = remindersViewModel?.uiState?.collectAsState()?.value
    var remindersListOpen by remember { mutableStateOf(false) }
    var overdueOnClose by remember { mutableStateOf<List<com.bakery.erp.model.PickupReminder>>(emptyList()) }
    val reminderBranchId = state.session?.branchId.orEmpty()
    LaunchedEffect(companyId, reminderBranchId, sessionId) {
        if (reminderBranchId.isNotEmpty()) remindersViewModel?.start(companyId, reminderBranchId, sessionId)
    }
    // Fuera de la caja no se escucha (cuándo se avisó se conserva: volver no repite el aviso).
    DisposableEffect(remindersViewModel) { onDispose { remindersViewModel?.stop() } }

    // ── Restaurante para llevar (ComandaYa) ──────────────────────────────────
    // El menú se escucha en el ViewModel compartido (un documento, una lectura al abrir).
    // Lo enviado a cocina regresa por el puente como cuenta del restaurante y entra solo al
    // carrito: se cobra con el cobro de siempre, junto con el pan si el cliente lleva.
    val restaurantOrder = restaurantOrderViewModel?.uiState?.collectAsState()?.value
    var restaurantOrderOpen by remember { mutableStateOf(false) }
    val posBranchId = state.session?.branchId.orEmpty()
    LaunchedEffect(companyId, posBranchId) {
        if (posBranchId.isNotEmpty()) restaurantOrderViewModel?.start(companyId, posBranchId)
    }
    // Errores de cancelar (el de enviar se muestra dentro de su diálogo).
    LaunchedEffect(restaurantOrder?.error, restaurantOrderOpen) {
        val e = restaurantOrder?.error
        if (e != null && !restaurantOrderOpen) {
            restaurantOrderViewModel?.dismissError()
            snackbar.showSnackbar(e)
        }
    }
    val awaitingRestaurant = restaurantOrder?.awaiting.orEmpty()
    LaunchedEffect(state.pendingCollections, awaitingRestaurant.keys) {
        awaitingRestaurant.values.forEach { sent ->
            val sale = state.pendingCollections.firstOrNull { it.id == sent.saleId } ?: return@forEach
            viewModel.addPendingToCart(sale)
            restaurantOrderViewModel?.markArrived(sent.saleId)
            snackbar.showSnackbar("La cuenta de la orden #${sent.orderNumber} ya está en el carrito.")
        }
    }
    // Normalmente llega en segundos. Si tarda, se avisa una vez y se sigue esperando: entra sola
    // al carrito cuando llegue, o se toma de "Cuentas del restaurante".
    LaunchedEffect(awaitingRestaurant.keys) {
        if (awaitingRestaurant.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(90_000)
        val late = restaurantOrderViewModel?.uiState?.value?.awaiting?.values.orEmpty()
        if (late.isNotEmpty()) {
            snackbar.showSnackbar(
                "La cuenta de la orden #${late.joinToString { it.orderNumber }} todavía no llega. " +
                    "Cuando llegue entra al carrito sola; también aparece en Cuentas del restaurante."
            )
        }
    }
    // No se cierra el turno con cuentas en espera ni con depósitos sin boleta (decisión del dueño).
    // Los encargos atrasados solo se avisan: puede que el cliente venga mañana.
    fun goToClose(sessionId: String, overdueChecked: Boolean = false) {
        val overdue = if (overdueChecked) emptyList() else remindersViewModel?.overduePickups().orEmpty()
        when {
            state.heldCarts.isNotEmpty() -> closeBlockedOpen = true
            pendingDeposits.isNotEmpty() -> { pendingBlocksClose = true; pendingDepositsOpen = true }
            overdue.isNotEmpty() -> overdueOnClose = overdue
            else -> onNavigateToClose(sessionId)
        }
    }
    LaunchedEffect(resellerPickerOpen) {
        if (resellerPickerOpen) viewModel.loadResellers(companyId)
    }
    val resale = state.resellerSale
    /** Un toque: entra a venta a revendedor, o vuelve a mostrador si ya está en una. */
    fun toggleResellerSale() {
        if (resale != null) viewModel.endResellerSale() else resellerPickerOpen = true
    }

    fun handlePrintRequest() {
        if (bluetoothPrinterManager.isPlatformSupported &&
            bluetoothPrinterManager.getSavedConfig() == null) {
            // Primera vez — mostrar picker. Tras configurar, dispara la impresión.
            btPickerOpen = true
        } else {
            viewModel.printLastReceipt()
        }
    }

    // Mapa productId -> CartLine (para tile selected state y tap-to-deselect)
    val cartByProductId = remember(state.cart) {
        // Con oferta un producto puede ir en dos renglones (oferta + precio normal): la ficha
        // muestra el total de los dos.
        state.cart.filter { it.hasProductStock }.groupBy { it.productId }
            .mapValues { (_, lines) -> lines.first().copy(quantity = lines.sumOf { it.quantity }) }
    }
    val cartItemCount = remember(state.cart) { state.cart.sumOf { it.quantity }.toInt() }
    // El total se pedía al ViewModel en cada redibujo (barra, panel, botón y cobro): una vez por carrito.
    val cartTotal = remember(state.cart) { kotlin.math.round(state.cart.sumOf { it.subtotal } * 100) / 100 }

    // Animación de "pulso" en el ícono del carrito cuando aumenta el contador
    val cartIconScale = remember { Animatable(1f) }
    val cartFlight = remember { CartFlightState() }
    // El ícono late cuando LLEGA el vuelo, no cuando se toca: así el ojo sigue a la miniatura
    // y el latido le confirma que entró.
    LaunchedEffect(cartFlight.arrivals) {
        if (cartFlight.arrivals > 0) {
            cartIconScale.snapTo(1.3f)
            cartIconScale.animateTo(1f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
        }
    }
    val highlightItem = cartFlight.lastArrivedItem
    val highlightAt = cartFlight.lastArrivedAt
    // Las fotos del catálogo quedan decodificadas a tamaño de ficha antes de dibujarse.
    val productImageUrls = remember(state.products) {
        state.products.mapNotNull { it.imageUrl?.takeIf { u -> u.isNotBlank() } }
    }
    com.bakery.erp.ui.PrefetchImages(productImageUrls)

    val selectedGroup = state.posCategories.firstOrNull { it.id == selectedFilter && it.sellAsGroup }

    // Productos filtrados por categoría seleccionada
    // El orden de ventas es clave: sin él, si llegaba después de los productos la lista se
    // quedaba alfabética hasta que otra cosa la obligara a recalcular.
    // Lo "solo para revendedores" (bolsa x16 del mayorista) no sale en venta de mostrador.
    val forReseller = state.resellerSale != null
    val counterProducts = remember(state.products, forReseller) {
        if (forReseller) state.products else state.products.filterNot { it.resellerOnly }
    }
    val productsToShow = remember(counterProducts, state.posCategories, selectedFilter, state.popularityByKey) {
        if (selectedFilter == FILTER_ALL) {
            // Los panes de un grupo de precio no salen sueltos en "Todos": se cobran por su
            // botón de grupo. Vendidos uno por uno funcionarían, pero invitan a la cajera a
            // buscar el tipo de pan, que es justo lo que el grupo viene a evitar.
            val grouped = state.posCategories.filter { it.sellAsGroup }
                .flatMap { it.productIds }.toSet()
            // El pan que solo se vende en bolsa/cajita no tiene botón suelto.
            counterProducts.filterNot { it.id in grouped || it.soldOnlyInPacks }
                .sortedWith(
                    compareByDescending<Product> { state.popularityByKey[it.id] ?: 0.0 }
                        .thenBy { it.name }
                )
        } else {
            val cat = state.posCategories.find { it.id == selectedFilter }
            if (cat == null) counterProducts
            else counterProducts.filter { it.id in cat.productIds && !it.soldOnlyInPacks }
        }
    }

    // En "Todos" cada grupo de precio es una ficha más, ordenada junto a los productos por lo
    // que más se pide. Tocarla pregunta cuántos panes.
    // Recordados: con una lista nueva en cada redibujo, la cuadrícula rearmaba sus fichas cada
    // vez que llegaba una venta de otra caja (existencias) o un tic de los recordatorios.
    val groupTilesInAll = remember(state.posCategories, selectedFilter) {
        if (selectedFilter == FILTER_ALL) state.posCategories.filter { it.sellAsGroup } else emptyList()
    }
    val groupQtyInCart = remember(state.cart) {
        state.cart.filter { it.isGroup }.associate { it.quickGroupId to it.quantity }
    }

    // Lee el carrito del momento sin ser una función nueva en cada redibujo: con `::fun` local
    // la cuadrícula recibía un callback distinto cada vez y rearmaba TODAS las fichas (con sus
    // fotos) en cada toque, en vez de solo la que cambió.
    val latestCartByProductId by rememberUpdatedState(cartByProductId)
    val handleProductTap: (Product) -> Unit = remember(viewModel) {
        { product ->
            val existing = latestCartByProductId[product.id]
            if (existing != null) {
                // Ya está en el carrito → quitar (sin importar la cantidad)
                viewModel.removeLine(existing.key)
            } else if (quantityFor == null) {
                // No está → abrir diálogo de cantidad. Un segundo toque mientras se abre no
                // abre otro encima.
                quantityFor = product
            }
        }
    }
    val onGroupTap: (POSCategory) -> Unit = remember { { g -> if (groupQuantityFor == null) groupQuantityFor = g } }

    CompositionLocalProvider(LocalCartFlight provides cartFlight) {
    BoxWithConstraints {
        // Tablet horizontal = carrito fijo a la derecha. Con 1000dp de umbral una tablet de 11"
        // (≈900–1000dp en horizontal, más si tiene la letra grande) caía al diseño de teléfono y
        // el carrito desaparecía. 840dp es el "expandido" de Material; en vertical sigue igual.
        val wide = maxWidth >= 840.dp && maxWidth > maxHeight
        // Ancho propio para el carrito: con reparto por peso quedaba en ~200dp a 840dp. A 330dp
        // en la tablet de 11" se veía muy ancho y al catálogo le cabían solo 4 fichas.
        val cartWidth = (maxWidth * 0.28f).coerceIn(280.dp, 340.dp)
        // Teléfono (sobre todo en vertical): no caben cinco acciones en la barra. Las dos que
        // no son de uso continuo se van a un menú.
        val compact = maxWidth < 700.dp

        Scaffold(
            topBar = {
                BrandTopAppBar(
                    title = {
                        // `maxLines = 1` no es cosmético: el TopAppBar le cede el ancho a las
                        // acciones, y en teléfono vertical el título quedaba con espacio para
                        // una letra — el nombre de la sucursal se dibujaba en vertical, una
                        // letra por renglón. Con una sola línea se recorta con puntos suspensivos.
                        Column {
                            Text(
                                state.branch?.name ?: "Punto de Venta",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                // Solo cuántas ventas, nunca el monto: la caja la ve cualquiera que pase
                                // por el mostrador, y cuánto se lleva vendido se ve al cierre. En vez del
                                // usuario (la tablet tiene uno solo), el colaborador que abrió la caja.
                                if (compact)
                                    "${state.session?.saleCount ?: 0} ventas"
                                else
                                    listOf(
                                        state.session?.registerName.orEmpty(),
                                        state.session?.openedByEmployeeName.orEmpty().ifBlank { state.session?.cashierName.orEmpty() },
                                        "${state.session?.saleCount ?: 0} ventas"
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver")
                        }
                    },
                    actions = {
                        // Cuentas del restaurante pendientes de entregar a caja. El botón
                        // solo existe cuando hay algo: en una sucursal sin restaurante nunca
                        // aparece, sin necesidad de configurar nada.
                        if (state.pendingCollections.isNotEmpty()) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        containerColor = BrandColors.Accent,
                                        contentColor = BrandColors.OnAccent
                                    ) { Text("${state.pendingCollections.size}") }
                                },
                                modifier = Modifier.padding(end = 4.dp)
                            ) {
                                IconButton(onClick = { pendingSheetOpen = true }) {
                                    Icon(Icons.Default.Restaurant, "Cuentas del restaurante")
                                }
                            }
                        }
                        // Depósito al banco sin boleta: a la vista mientras falte, porque bloquea el cierre.
                        if (pendingDeposits.isNotEmpty()) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        containerColor = BrandColors.Accent,
                                        contentColor = BrandColors.OnAccent
                                    ) { Text("${pendingDeposits.size}") }
                                },
                                modifier = Modifier.padding(end = 4.dp)
                            ) {
                                IconButton(onClick = { pendingBlocksClose = false; pendingDepositsOpen = true }) {
                                    Icon(Icons.Default.AccountBalance, "Depósitos sin boleta")
                                }
                            }
                        }
                        IconButton(onClick = { pickerSearchOpen = true }) {
                            Icon(Icons.Default.Search, "Buscar producto")
                        }
                        // Carrito en TopAppBar — solo en modo angosto (en wide el panel siempre se ve)
                        if (!wide) {
                            BadgedBox(
                                badge = {
                                    if (cartItemCount > 0) {
                                        Badge(
                                            containerColor = MaterialTheme.colorScheme.error,
                                            contentColor = Color.White
                                        ) { Text("$cartItemCount") }
                                    }
                                },
                                modifier = Modifier.padding(end = 4.dp).cartFlightTarget()
                            ) {
                                IconButton(
                                    onClick = { cartSheetOpen = true },
                                    modifier = Modifier.scale(cartIconScale.value)
                                ) {
                                    Icon(Icons.Default.ShoppingCart, "Ver carrito")
                                }
                            }
                        }
                        // A la vista solo lo de cada rato (lupa, último cobro, gasto); el resto en
                        // el menú, igual en teléfono y en tablet para encontrarlo siempre en el
                        // mismo lugar. Revendedor no se pierde: su franja sale sobre el catálogo.
                        state.session?.let { sess ->
                            if (!compact && restaurantOrder?.canTakeOrders == true) {
                                IconButton(onClick = { restaurantOrderOpen = true }) {
                                    Icon(Icons.Default.TakeoutDining, "Restaurante para llevar")
                                }
                            }
                            IconButton(onClick = {
                                viewModel.loadRecentCheckouts(companyId)
                                lastCheckoutOpen = true
                            }) {
                                Icon(Icons.Default.History, "Último cobro")
                            }
                            IconButton(onClick = { onNavigateToCashExpense(sess.id) }) {
                                Icon(Icons.Default.Receipt, "Anotar un gasto de esta caja")
                            }
                            Box {
                                IconButton(onClick = { overflowOpen = true }) {
                                    Icon(Icons.Default.MoreVert, "Más opciones")
                                }
                                DropdownMenu(
                                    expanded = overflowOpen,
                                    onDismissRequest = { overflowOpen = false }
                                ) {
                                    if (compact && restaurantOrder?.canTakeOrders == true) {
                                        DropdownMenuItem(
                                            text = { Text("Restaurante para llevar") },
                                            onClick = { overflowOpen = false; restaurantOrderOpen = true },
                                            leadingIcon = { Icon(Icons.Default.TakeoutDining, null) }
                                        )
                                        HorizontalDivider()
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Ventas de esta caja") },
                                        onClick = { overflowOpen = false; onNavigateToRegisterSales(sess.branchId, sess.registerId) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ReceiptLong, null) }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text(if (resale != null) "Volver a mostrador" else "Venta a revendedor") },
                                        onClick = { overflowOpen = false; toggleResellerSale() },
                                        leadingIcon = { Icon(Icons.Default.Storefront, null) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Anotar ingreso") },
                                        onClick = { overflowOpen = false; showIncome = true },
                                        leadingIcon = { Icon(Icons.Default.Receipt, null) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(CASH_PICKUP_LABEL) },
                                        onClick = { overflowOpen = false; showPickup = true },
                                        leadingIcon = { Icon(Icons.Default.Payments, null) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Recibir anticipo") },
                                        onClick = { overflowOpen = false; depositReceiveOpen = true },
                                        leadingIcon = { Icon(Icons.Default.People, null) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Anticipos pendientes") },
                                        onClick = { overflowOpen = false; depositsListOpen = true },
                                        leadingIcon = { Icon(Icons.Default.People, null) }
                                    )
                                    if (usesCredit && canCollectCredit) DropdownMenuItem(
                                        text = { Text("Cobrar crédito") },
                                        onClick = { overflowOpen = false; creditCollectOpen = true },
                                        leadingIcon = { Icon(Icons.Default.People, null) }
                                    )
                                    if (usesCredit && canGiveAdvance) DropdownMenuItem(
                                        text = { Text("Adelanto a colaborador") },
                                        onClick = { overflowOpen = false; advanceOpen = true },
                                        leadingIcon = { Icon(Icons.Default.People, null) }
                                    )
                                    if (counterRemovalViewModel != null) DropdownMenuItem(
                                        text = { Text("Sacar de estantería") },
                                        onClick = {
                                            overflowOpen = false
                                            counterRemovalViewModel.clearError()
                                            counterRemovalViewModel.prepare(companyId, sess.branchId)
                                            removalOpen = true
                                        },
                                        leadingIcon = { Icon(Icons.Default.DeleteSweep, null) }
                                    )
                                    if (state.products.any { it.madeFromWaste }) DropdownMenuItem(
                                        text = { Text("Embolsar miga") },
                                        onClick = { overflowOpen = false; baggingOpen = true },
                                        leadingIcon = { Icon(Icons.Default.ShoppingBag, null) }
                                    )
                                    // Pan tostado: solo en la tienda que lo guarda (la planta que lo tiene asignado).
                                    val toBag = state.products.filter {
                                        it.bagsAtCounter && state.branch?.assignedProductIds?.contains(it.id) == true
                                    }
                                    if (toBag.isNotEmpty()) DropdownMenuItem(
                                        text = { Text(if (toBag.size == 1) "Embolsar ${toBag.first().name.lowercase()}" else "Embolsar tostado") },
                                        onClick = { overflowOpen = false; transformBaggingOpen = true },
                                        leadingIcon = { Icon(Icons.Default.ShoppingBag, null) }
                                    )
                                    if (state.products.any { it.isPortion }) DropdownMenuItem(
                                        text = { Text("Porcionar pastel") },
                                        onClick = { overflowOpen = false; portioningOpen = true },
                                        leadingIcon = { Icon(Icons.Default.ContentCut, null) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Movimientos de la caja") },
                                        onClick = { overflowOpen = false; onNavigateToSessionDetail(sess.id) },
                                        leadingIcon = { Icon(Icons.Default.Receipt, null) }
                                    )
                                    if (canBankDeposit) DropdownMenuItem(
                                        text = { Text("Depositar al banco") },
                                        onClick = { overflowOpen = false; bankDepositOpen = true },
                                        leadingIcon = { Icon(Icons.Default.AccountBalance, null) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Transferir efectivo") },
                                        onClick = { overflowOpen = false; showTransfer = true },
                                        leadingIcon = { Icon(Icons.Default.SwapHoriz, null) }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Cerrar caja") },
                                        onClick = { overflowOpen = false; goToClose(sess.id) },
                                        leadingIcon = { Icon(Icons.Default.Lock, null) }
                                    )
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        titleContentColor = MaterialTheme.colorScheme.onPrimary,
                        navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
                        actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
            },
            snackbarHost = { SnackbarHost(snackbar) }
        ) { padding ->
            if (state.isLoading && state.session == null) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                return@Scaffold
            }

            if (wide) {
                Row(Modifier.fillMaxSize().padding(padding)) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        reminders?.let { r ->
                            PosRemindersStrip(r.pickups, r.incomingTransfers, r.nowMillis, onOpen = { remindersListOpen = true })
                        }
                        resale?.let { ResellerSaleBanner(it, onEnd = { viewModel.endResellerSale() }) }
                        state.deliveringDeposit?.let { DeliveringDepositBanner(it, onStop = { viewModel.stopDeliveringDeposit() }) }
                        HeldCartsBar(
                            held = state.heldCarts,
                            busy = state.isHoldBusy,
                            onResume = { h -> user?.let { viewModel.resumeHeldCart(companyId, h, it) } },
                            onDiscard = { discardTarget = it }
                        )
                        CategoryFilterChips(
                            categories = state.posCategories,
                            selectedFilter = selectedFilter,
                            onSelect = { selectedFilter = it }
                        )
                        if (selectedGroup != null) {
                            GroupSellPanel(
                                group = selectedGroup,
                                unitPrice = viewModel.groupPriceFor(selectedGroup),
                                inCart = state.cart.firstOrNull { it.quickGroupId == selectedGroup.id }?.quantity ?: 0.0,
                                onAdd = { qty ->
                                viewModel.addGroupToCart(selectedGroup, qty)
                                cartFlight.launch("grpq_${qty.toInt()}", "grp_${selectedGroup.id}", null, "+${qty.toInt()}")
                            },
                                onOtherQuantity = { groupQuantityFor = selectedGroup },
                                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        } else {
                            ProductGrid(
                                products = productsToShow,
                                cartByProductId = cartByProductId,
                                categoriesEmpty = state.posCategories.isEmpty(),
                                totalCategoriesCount = state.totalCategoriesCount,
                                branchName = state.branch?.name.orEmpty(),
                                onProductClick = handleProductTap,
                                groups = groupTilesInAll,
                                groupQtyInCart = groupQtyInCart,
                                popularity = state.popularityByKey,
                                onGroupClick = onGroupTap,
                                priceOf = { viewModel.unitPriceFor(it) },
                                promoOf = { viewModel.activePromotionFor(it) },
                                groupPriceOf = { viewModel.groupPriceFor(it) },
                                // Junto al carrito: fichas más chicas para que quepan 6 por fila.
                                minTileWidth = 96.dp,
                                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.fillMaxHeight().width(1.dp))
                    CartPanel(
                        cart = state.cart,
                        total = cartTotal,
                        stockOf = { viewModel.stockOf(it) },
                        onIncrement = { line -> viewModel.updateLineQuantity(line.key, line.quantity + 1) },
                        onDecrement = { line -> viewModel.updateLineQuantity(line.key, line.quantity - 1) },
                        onRemoveLine = { key -> viewModel.removeLine(key) },
                        packagingItems = state.packagingItems,
                        onAddPackaging = { viewModel.addPackagingToCart(it) },
                        onHold = { holdDialogOpen = true },
                        onCheckout = { paymentOpen = true },
                        highlightItem = highlightItem,
                        highlightAt = highlightAt,
                        // Sin `cartFlightTarget`: en horizontal el carrito ya está a la vista y
                        // el vuelo cruzando la pantalla distrae. Basta con que el renglón aparezca.
                        modifier = Modifier.width(cartWidth).fillMaxHeight().padding(10.dp)
                    )
                }
            } else {
                Column(Modifier.fillMaxSize().padding(padding)) {
                    reminders?.let { r ->
                        PosRemindersStrip(r.pickups, r.incomingTransfers, r.nowMillis, onOpen = { remindersListOpen = true })
                    }
                    resale?.let { ResellerSaleBanner(it, onEnd = { viewModel.endResellerSale() }) }
                        state.deliveringDeposit?.let { DeliveringDepositBanner(it, onStop = { viewModel.stopDeliveringDeposit() }) }
                    HeldCartsBar(
                        held = state.heldCarts,
                        busy = state.isHoldBusy,
                        onResume = { h -> user?.let { viewModel.resumeHeldCart(companyId, h, it) } },
                        onDiscard = { discardTarget = it }
                    )
                    CategoryFilterChips(
                        categories = state.posCategories,
                        selectedFilter = selectedFilter,
                        onSelect = { selectedFilter = it }
                    )
                    if (selectedGroup != null) {
                        GroupSellPanel(
                            group = selectedGroup,
                            unitPrice = viewModel.groupPriceFor(selectedGroup),
                            inCart = state.cart.firstOrNull { it.quickGroupId == selectedGroup.id }?.quantity ?: 0.0,
                            onAdd = { qty ->
                                viewModel.addGroupToCart(selectedGroup, qty)
                                cartFlight.launch("grpq_${qty.toInt()}", "grp_${selectedGroup.id}", null, "+${qty.toInt()}")
                            },
                            onOtherQuantity = { groupQuantityFor = selectedGroup },
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp)
                        )
                    } else {
                        ProductGrid(
                            products = productsToShow,
                            cartByProductId = cartByProductId,
                            categoriesEmpty = state.posCategories.isEmpty(),
                            totalCategoriesCount = state.totalCategoriesCount,
                            branchName = state.branch?.name.orEmpty(),
                            onProductClick = handleProductTap,
                            groups = groupTilesInAll,
                            groupQtyInCart = groupQtyInCart,
                            popularity = state.popularityByKey,
                            onGroupClick = onGroupTap,
                            priceOf = { viewModel.unitPriceFor(it) },
                            promoOf = { viewModel.activePromotionFor(it) },
                            groupPriceOf = { viewModel.groupPriceFor(it) },
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp)
                        )
                    }
                    if (state.cart.isNotEmpty() && state.packagingItems.isNotEmpty()) {
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                            PackagingQuickBar(
                                items = state.packagingItems,
                                inCart = state.cart.packagingCounts(),
                                onAdd = { viewModel.addPackagingToCart(it) },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                    if (state.cart.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shadowElevation = 8.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp)
                                    .clickable { cartSheetOpen = true },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.ShoppingCart, null, tint = Color.White)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "$cartItemCount artículo${if (cartItemCount == 1) "" else "s"}",
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Text(
                                        "Q ${cartTotal.fmtMoney(2)}",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                }
                                IconButton(onClick = { holdDialogOpen = true }) {
                                    Icon(Icons.Default.PauseCircle, "Poner en espera", tint = Color.White)
                                }
                                Button(
                                    onClick = { paymentOpen = true },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White,
                                        contentColor = MaterialTheme.colorScheme.primary
                                    )
                                ) {
                                    Text("Cobrar", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
        CartFlightOverlay(cartFlight)
    }
    }

    // ── Dialogs ────────────────────────────────────────────────────

    if (holdDialogOpen) {
        HoldCartDialog(
            suggested = com.bakery.erp.model.nextHeldCartLabel(state.heldCarts),
            count = state.heldCarts.size,
            onDismiss = { holdDialogOpen = false },
            onConfirm = { name ->
                holdDialogOpen = false
                user?.let { viewModel.holdCart(companyId, name, it) }
            }
        )
    }
    discardTarget?.let { h ->
        DiscardHeldCartDialog(
            held = h,
            onDismiss = { discardTarget = null },
            onConfirm = {
                discardTarget = null
                user?.let { viewModel.discardHeldCart(companyId, h, it) }
            }
        )
    }
    if (closeBlockedOpen) {
        CloseBlockedByHeldDialog(held = state.heldCarts, onDismiss = { closeBlockedOpen = false })
    }
    if (transformBaggingOpen && user != null) {
        BagTransformedDialog(
            products = state.products.filter {
                it.bagsAtCounter && state.branch?.assignedProductIds?.contains(it.id) == true
            },
            sourceStockOf = { id -> state.stocksByProductId[id]?.currentStock ?: 0.0 },
            isBusy = state.isBagging,
            onDismiss = { transformBaggingOpen = false },
            onConfirm = { product, source, bags ->
                transformBaggingOpen = false
                viewModel.bagTransformed(companyId, product, source, bags, user)
            }
        )
    }
    if (baggingOpen && user != null) {
        BagFromWasteDialog(
            products = state.products.filter { it.madeFromWaste },
            isBusy = state.isBagging,
            onDismiss = { baggingOpen = false },
            onConfirm = { product, bags -> viewModel.bagFromWaste(companyId, product, bags, user) }
        )
    }
    // Porción cobrada sin existencias pero con enteros: se ofrece cortar ahí mismo.
    state.portionPrompt?.let { portion ->
        if (user != null && !portioningOpen) {
            PortioningDialog(
                products = state.products,
                stockOf = viewModel::stockOf,
                isBusy = state.isPortioning,
                initialPortionId = portion.id,
                message = "Según el inventario no alcanzan las porciones de ${portion.portionOfProductName} " +
                    "ya cortadas. Si estás cortando uno, regístralo aquí.",
                dismissLabel = "Ahora no",
                onDismiss = viewModel::dismissPortionPrompt,
                onConfirm = { p, wholes, perWhole ->
                    viewModel.cutIntoPortions(companyId, p, wholes, perWhole, user)
                }
            )
        }
    }

    if (removalOpen && user != null && counterRemovalViewModel != null && removalState != null) {
        state.session?.let { sess ->
            CounterRemovalDialog(
                // Todo lo vendible, también el huevo: su salida baja el insumo de la sucursal. La
                // presentación (bolsa x5) no: se saca el pan base, en unidades.
                products = state.products.filter { !it.isPresentation },
                groups = state.posCategories.filter { it.sellAsGroup },
                stockOf = viewModel::stockOf,
                unitCostOf = { id ->
                    val p = state.productsById[id]
                    if (p != null && p.isIngredientBacked) viewModel.ingredientBackedCost(p)
                    else state.stocksByProductId[id]?.avgUnitCost?.takeIf { it > 0.0 } ?: p?.purchaseCost ?: 0.0
                },
                state = removalState,
                selfEmployeeId = counterRemovalViewModel.selfEmployeeId(user),
                canGiveTasting = user.hasPermission(Permission.GIVE_TASTING_SAMPLES),
                onDismiss = { removalOpen = false },
                onConfirm = { draft, photo, pin ->
                    counterRemovalViewModel.register(companyId, sess, draft, photo, pin, user)
                }
            )
        }
    }

    if (portioningOpen && user != null) {
        PortioningDialog(
            products = state.products,
            stockOf = viewModel::stockOf,
            isBusy = state.isPortioning,
            onDismiss = { portioningOpen = false },
            onConfirm = { portion, wholes, perWhole ->
                viewModel.cutIntoPortions(companyId, portion, wholes, perWhole, user)
            }
        )
    }

    if (bankDepositOpen) {
        state.session?.let { sess ->
            BankDepositDialog(
                cashInDrawer = sess.expectedCashNow,
                employees = cashState.employees,
                accounts = cashState.depositAccounts,
                isBusy = cashState.isBankDepositBusy,
                onDismiss = { bankDepositOpen = false; cashSessionViewModel.clearBankDepositError() },
                onConfirm = { amount, draft ->
                    user?.let { cashSessionViewModel.createBankDeposit(companyId, sess.id, amount, draft, it) }
                },
                pinRequired = user?.let { carrierMustConfirm(it) } == true,
                error = cashState.bankDepositError
            )
        }
    }
    if (pendingDepositsOpen) {
        PendingBankDepositsDialog(
            pending = pendingDeposits,
            blockingClose = pendingBlocksClose,
            canAct = canBankDeposit,
            onAttach = { slipActions.attachFor = it },
            onNoSlip = { slipActions.noSlipFor = it },
            onDismiss = { pendingDepositsOpen = false }
        )
    }
    BankSlipActionDialogs(
        actions = slipActions,
        companyId = companyId,
        user = user,
        viewModel = cashSessionViewModel,
        isBusy = cashState.isBankDepositBusy,
        notice = cashState.bankDepositNotice,
        viewingSessionId = state.session?.id
    )

    if (pickerSearchOpen) {
        ProductPickerDialog(
            title = "Buscar producto",
            products = counterProducts,
            stockOf = { viewModel.stockOf(it) },
            showSearch = true,
            onDismiss = { pickerSearchOpen = false },
            onSelect = { p ->
                pickerSearchOpen = false
                handleProductTap(p)
            }
        )
    }

    quantityFor?.let { product ->
        QuantityDialog(
            title = product.name,
            subtitle = viewModel.unitPriceFor(product)?.let { "Q ${it.fmtMoney(2)} c/u" } ?: "Sin precio para este revendedor",
            onDismiss = { quantityFor = null },
            onConfirm = { qty ->
                viewModel.addProductToCart(product, qty)
                quantityFor = null
                cartFlight.launch(product.id, product.id, product.imageUrl, "+${qty.fmtMoney(0)}")
            }
        )
    }

    groupQuantityFor?.let { group ->
        QuantityDialog(
            title = group.groupDisplayName,
            subtitle = viewModel.groupPriceFor(group)?.let { "Q ${it.fmtMoney(2)} c/u" } ?: "Sin precio único para este revendedor",
            onDismiss = { groupQuantityFor = null },
            onConfirm = { qty ->
                viewModel.addGroupToCart(group, qty)
                groupQuantityFor = null
                // Desde la ficha del grupo en "Todos" o desde "Otra cantidad" del panel.
                val src = if (cartFlight.sources.containsKey("grp_${group.id}")) "grp_${group.id}" else "grpq_other"
                cartFlight.launch(src, "grp_${group.id}", null, "+${qty.fmtMoney(0)}")
            }
        )
    }

    if (resellerPickerOpen) {
        ResellerPickerDialog(
            resellers = state.resellers,
            isLoading = state.isLoadingResellers,
            onDismiss = { resellerPickerOpen = false },
            onSelect = { r ->
                resellerPickerOpen = false
                viewModel.startResellerSale(companyId, r)
            }
        )
    }

    if (paymentOpen) {
        // Todo lo que el cobro recibe se arma una vez por carrito: armado en línea, cada venta de
        // otra caja (existencias, sesión) entregaba objetos nuevos y el diálogo entero se redibujaba
        // mientras la cajera contaba billetes.
        val invoiceOptions = remember(state.cart, state.pendingCollections, state.branch) {
            if (viewModel.canInvoice()) {
                val billable = viewModel.invoiceableRestaurantIds()
                val restaurant = state.cart.filter { l -> l.isRestaurant }
                InvoiceOptions(
                    defaultOn = viewModel.invoiceByDefault(),
                    invoiceableTotal = state.cart.filter { l -> l.isBakery }.sumOf { l -> l.subtotal } +
                        restaurant.filter { l -> l.pendingSaleId in billable }.sumOf { l -> l.subtotal },
                    excludesBilledRestaurant = restaurant.any { l -> l.pendingSaleId !in billable },
                    lookupNit = { nit -> viewModel.lookupNit(companyId, nit) }
                )
            } else null
        }
        val paymentDiscountAccounts = remember(branchCreditAccounts, resale) {
            // Al revendedor: su precio ya es el rebajado y se le vende de contado.
            if (resale != null) emptyList()
            else branchCreditAccounts.filter { it.isEmployee && it.active && it.cashDiscountEligible }
        }
        val employeeDiscount = remember(state.cart, state.productsById) { viewModel.employeeDiscountAmount() }
        val initialPaymentMethod = remember(state.cart, state.pendingCollections) {
            // Solo cuentas del restaurante en el carrito: abre con el método que marcó ComandaYa
            // (si es uno solo y todas coinciden) y la cajera confirma o corrige. Con pan, efectivo.
            state.cart.takeIf { c -> c.all { it.isRestaurant } }.orEmpty()
                .mapNotNull { line -> state.pendingCollections.firstOrNull { it.id == line.pendingSaleId } }
                .map { s -> s.effectivePaymentBreakdown.keys.singleOrNull() }
                .distinct().singleOrNull()
                ?.takeIf { it in com.bakery.erp.model.SalePaymentMethod.checkout }
                ?: com.bakery.erp.model.SalePaymentMethod.CASH
        }
        PaymentDialog(
            onDismiss = { paymentOpen = false; paymentDiscountAccount = null },
            total = cartTotal,
            initialMethod = initialPaymentMethod,
            onConfirm = { method, tendered, bills, invoice, split ->
                paymentOpen = false
                cartSheetOpen = false
                val discount = paymentDiscountAccount
                paymentDiscountAccount = null
                val deposit = paymentDeposit
                paymentDeposit = null
                user?.let {
                    viewModel.confirmSale(
                        companyId, it, method, tendered, bills,
                        discountAccount = discount, invoice = invoice, deposit = deposit, split = split,
                        transferAccountId = paymentTransferAccountId,
                        refundDepositLeftover = paymentRefundLeftover
                    )
                }
            },
            transferAccounts = cashState.transferAccounts,
            onTransferAccountChange = { paymentTransferAccountId = it },
            onDepositLeftoverChange = { paymentRefundLeftover = it },
            deposits = state.openDeposits,
            depositBranchId = state.session?.branchId.orEmpty(),
            onDepositChange = { paymentDeposit = it },
            initialDeposit = state.deliveringDeposit,
            cardRules = state.cardRules,
            invoiceOptions = invoiceOptions,
            discountAccounts = paymentDiscountAccounts,
            showCreditBalance = showCreditBalance,
            employeeDiscount = employeeDiscount,
            onDiscountChange = { paymentDiscountAccount = it },
            // Las cuentas del restaurante también se fían: pasan por este cobro como el pan.
            creditAccounts = branchCreditAccounts.takeIf { creditState != null }
                ?.takeIf { canSellOnCredit && resale == null },
            onConfirmCredit = { charge, invoice ->
                paymentDiscountAccount = null
                paymentOpen = false
                cartSheetOpen = false
                user?.let {
                    viewModel.confirmSale(companyId, it, SalePaymentMethod.CREDIT, 0.0, emptyMap(), charge, invoice = invoice)
                }
            }
        )
    }

    // Diálogo de éxito tras venta cobrada — muestra resumen, vuelto e impresión de ticket.
    state.lastReceiptData?.let { receipt ->
        SaleSuccessDialog(
            total = receipt.total,
            change = receipt.changeAmount,
            paymentLabel = receipt.paymentMethodLabel,
            isPrinting = state.isPrinting,
            isPrintingAvailable = state.isPrintingAvailable,
            savedPrinterName = bluetoothPrinterManager.getSavedConfig()?.deviceName,
            onPrint = { handlePrintRequest() },
            onChangePrinter = {
                bluetoothPrinterManager.clearConfig()
                btPickerOpen = true
            },
            invoice = state.invoiceProgress,
            printedAt = state.printedAt,
            onDismiss = {
                viewModel.dismissLastSale()
                // Después de cobrar es cuando se puede interrumpir: el cliente ya se fue.
                remindersViewModel?.onSaleFinished()
            }
        )
    }

    reminders?.let { r ->
        if (remindersListOpen) {
            PosRemindersListDialog(
                pickups = r.pickups, transfers = r.incomingTransfers, nowMillis = r.nowMillis, user = user,
                onOpenTransfer = { t -> remindersListOpen = false; onOpenTransfer(t.id) },
                onDismiss = { remindersListOpen = false },
                onDeliver = { p -> remindersListOpen = false; viewModel.deliverDeposit(companyId, p.depositId) }
            )
        }
        // No encima del cobro ni de la venta exitosa: espera a que la pantalla quede libre.
        val dialog = r.dialog
        if (dialog != null && !paymentOpen && state.lastReceiptData == null && !state.isCheckingOut) {
            PosReminderAlert(
                dialog = dialog, nowMillis = r.nowMillis, user = user,
                onOpenTransfer = { t -> remindersViewModel?.dismissDialog(); onOpenTransfer(t.id) },
                onDismiss = { remindersViewModel?.dismissDialog() },
                onDeliver = { p -> remindersViewModel?.dismissDialog(); viewModel.deliverDeposit(companyId, p.depositId) }
            )
        }
        if (overdueOnClose.isNotEmpty()) {
            OverduePickupsCloseDialog(
                overdue = overdueOnClose, nowMillis = r.nowMillis,
                onCloseAnyway = { overdueOnClose = emptyList(); goToClose(sessionId, overdueChecked = true) },
                onDismiss = { overdueOnClose = emptyList() },
                onDeliver = { p -> overdueOnClose = emptyList(); viewModel.deliverDeposit(companyId, p.depositId) }
            )
        }
    }

    if (btPickerOpen) {
        BluetoothPrinterPickerDialog(
            manager = bluetoothPrinterManager,
            onConfigured = {
                btPickerOpen = false
                viewModel.printLastReceipt()
            },
            onDismiss = { btPickerOpen = false }
        )
    }

    // Solo durante el cobro. `isLoading` sube también al recargar la pantalla —al volver de
    // anotar un gasto, por ejemplo— y entonces este diálogo mentía diciendo que se estaba
    // procesando una venta.
    if (state.isCheckingOut) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            )
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
            ) {
                Column(
                    modifier = Modifier.padding(28.dp).widthIn(min = 220.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(56.dp))
                    Text(
                        "Procesando venta…",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Descontando inventario y registrando la venta.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    if (cartSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { cartSheetOpen = false },
            sheetState = sheetState
        ) {
            CartPanel(
                cart = state.cart,
                total = cartTotal,
                stockOf = { viewModel.stockOf(it) },
                onIncrement = { line -> viewModel.updateLineQuantity(line.key, line.quantity + 1) },
                onDecrement = { line -> viewModel.updateLineQuantity(line.key, line.quantity - 1) },
                onRemoveLine = { key -> viewModel.removeLine(key) },
                packagingItems = state.packagingItems,
                onAddPackaging = { viewModel.addPackagingToCart(it) },
                onHold = { cartSheetOpen = false; holdDialogOpen = true },
                onCheckout = {
                    cartSheetOpen = false
                    paymentOpen = true
                },
                highlightItem = highlightItem,
                highlightAt = highlightAt,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .heightIn(min = 240.dp)
            )
        }
    }

    if (restaurantOrderOpen && restaurantOrderViewModel != null && restaurantOrder != null) {
        RestaurantOrderDialog(
            state = restaurantOrder,
            onAddDish = restaurantOrderViewModel::addDish,
            onChangeQuantity = restaurantOrderViewModel::changeQuantity,
            onRemoveLine = restaurantOrderViewModel::removeLine,
            onCustomerName = restaurantOrderViewModel::setCustomerName,
            onSend = {
                restaurantOrderViewModel.send(companyId, user?.displayName.orEmpty()) { sent ->
                    restaurantOrderOpen = false
                    scope.launch {
                        snackbar.showSnackbar(
                            "Orden #${sent.orderNumber} en cocina. La cuenta entra al carrito en unos segundos."
                        )
                    }
                }
            },
            onClearDraft = restaurantOrderViewModel::clearDraft,
            onDismissError = restaurantOrderViewModel::dismissError,
            onDismiss = { restaurantOrderOpen = false }
        )
    }

    if (pendingSheetOpen) {
        PendingCollectionsSheet(
            pending = state.pendingCollections,
            isCollecting = state.isCollecting,
            onCollect = { sale ->
                user?.let { viewModel.collectPendingSale(companyId, sale, it) }
            },
            onDismiss = { pendingSheetOpen = false },
            inCartIds = state.cart.filter { it.isRestaurant }.map { it.pendingSaleId }.toSet(),
            onAddToCart = { sale ->
                viewModel.addPendingToCart(sale)
                pendingSheetOpen = false
            },
            onChargeNow = { sale ->
                pendingSheetOpen = false
                if (viewModel.chargePendingNow(sale)) paymentOpen = true
            },
            // Solo las que tomó una caja (no las de un mesero) y mientras no se cobran.
            canCancel = { sale -> restaurantOrderViewModel != null && sale.isRestaurantOrderFromPos },
            isCancelling = restaurantOrder?.isCancelling == true,
            onCancelOrder = { sale, reason ->
                val orderId = sale.id.removePrefix("comandaya_")
                // Fuera del carrito ANTES: al cancelarse deja de estar pendiente y el listener la
                // sacaría avisando que "otra caja la recibió", que no es lo que pasó.
                viewModel.removeLine("rest_${sale.id}")
                restaurantOrderViewModel?.cancel(companyId, orderId, reason, user?.displayName.orEmpty()) {
                    scope.launch { snackbar.showSnackbar("Orden #${sale.externalOrderNumber} cancelada. Cocina ya lo ve.") }
                }
            }
        )
    }

    if (creditCollectOpen && creditViewModel != null && creditState != null) {
        CreditCollectDialog(
            accounts = branchCreditAccounts,
            movementsFor = { acc ->
                creditState.movements.takeIf { creditState.selected?.id == acc.id && !creditState.isDetailLoading }
            },
            onSelectAccount = { acc -> creditViewModel.loadAccount(companyId, acc.id) },
            showBalance = showCreditBalance,
            isBusy = state.isCreditBusy,
            onDismiss = { creditCollectOpen = false },
            onConfirm = { acc, amount, method, tendered, bills ->
                user?.let { viewModel.collectCreditPayment(companyId, it, acc, amount, method, tendered, bills) }
            }
        )
    }
    if (advanceOpen && creditState != null) {
        EmployeeAdvanceDialog(
            accounts = branchCreditAccounts,
            showBalance = showCreditBalance,
            cashAvailable = state.session?.expectedCashNow ?: 0.0,
            isBusy = state.isCreditBusy,
            onDismiss = { advanceOpen = false },
            onConfirm = { acc, amount, note ->
                user?.let { viewModel.giveEmployeeAdvance(companyId, it, acc, amount, note) }
            }
        )
    }

    if (lastCheckoutOpen) {
        LastCheckoutDialog(
            checkouts = state.recentCheckouts,
            isLoading = state.isLoadingCheckouts,
            onDismiss = { lastCheckoutOpen = false }
        )
    }

    if (depositReceiveOpen) {
        ReceiveDepositDialog(
            isSaving = state.isDepositBusy,
            onDismiss = { depositReceiveOpen = false },
            onConfirm = { input, print -> user?.let { viewModel.receiveDeposit(companyId, it, input, print) } },
            orders = state.depositOrders,
            products = state.products,
            combos = state.combos,
            branches = state.pickupBranches,
            currentBranchId = state.branch?.id.orEmpty()
        )
    }

    // "Entregar": antes de cobrar, la cajera confirma si el cliente se lleva solo el encargo.
    val delivering = state.deliveringDeposit
    if (state.askDeliveryScope && delivering != null) {
        DeliveryScopeDialog(
            deposit = delivering,
            cartTotal = cartTotal,
            onOnlyThis = { viewModel.answerDeliveryScope(onlyThis = true); paymentOpen = true },
            onAddMore = { viewModel.answerDeliveryScope(onlyThis = false) },
            onCancel = { viewModel.clearCart() }
        )
    }

    if (depositsListOpen) {
        DepositsListDialog(
            deposits = state.openDeposits,
            isBusy = state.isDepositBusy,
            onDismiss = { depositsListOpen = false },
            onReprint = { viewModel.reprintDeposit(it) },
            onRefund = { d, reason -> user?.let { viewModel.refundDeposit(companyId, it, d, reason) } },
            branchId = state.session?.branchId.orEmpty(),
            onDeliver = { d -> depositsListOpen = false; viewModel.deliverDeposit(companyId, d.id) },
            onEdit = { d -> editingDeposit = d }
        )
    }
    // Encima de la lista, que sigue abierta: suele haber varios que corregir uno tras otro.
    editingDeposit?.let { d ->
        androidx.compose.runtime.key(d.id) {
            ReceiveDepositDialog(
                isSaving = state.isDepositBusy,
                onDismiss = { editingDeposit = null },
                onConfirm = { input, print -> user?.let { viewModel.editDeposit(companyId, it, d, input, print) } },
                products = state.products,
                combos = state.combos,
                branches = state.pickupBranches,
                currentBranchId = state.branch?.id.orEmpty(),
                editing = d,
                error = state.error
            )
        }
    }

    if (showIncome) {
        state.session?.let { sess ->
            user?.let { u ->
                CashIncomeDialog(
                    companyId = companyId,
                    session = sess,
                    currentUser = u,
                    onDismiss = { showIncome = false },
                    onSaved = {
                        showIncome = false
                        // Se recarga el POS porque el efectivo esperado de la sesión cambió,
                        // y de ese número cuelga el tope de lo que se puede pagar de la caja.
                        viewModel.load(companyId, sessionId)
                    },
                    viewModel = cashSessionViewModel
                )
            }
        }
    }

    if (showPickup && cashPickupViewModel != null) {
        state.session?.let { sess ->
            user?.let { u ->
                CashPickupDialog(
                    companyId = companyId,
                    session = sess,
                    currentUser = u,
                    onDismiss = { showPickup = false },
                    onSaved = {
                        showPickup = false
                        // El efectivo esperado bajó: igual que al anotar un ingreso.
                        viewModel.load(companyId, sessionId)
                    },
                    viewModel = cashSessionViewModel,
                    pickupViewModel = cashPickupViewModel
                )
            }
        }
    }

    if (showTransfer && user != null) {
        val sess = state.session
        if (sess != null) {
            CashTransferDialog(
                companyId = companyId,
                currentSession = sess,
                currentUser = user,
                onDismiss = { showTransfer = false },
                onTransferred = {
                    showTransfer = false
                    viewModel.load(companyId, sessionId)
                },
                viewModel = cashSessionViewModel
            )
        }
    }
}

@Composable
private fun CategoryFilterChips(
    categories: List<POSCategory>,
    selectedFilter: String,
    onSelect: (String) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = FILTER_ALL) {
            FilterChipColored(
                selected = selectedFilter == FILTER_ALL,
                label = "Todos",
                color = MaterialTheme.colorScheme.primary,
                onClick = { onSelect(FILTER_ALL) }
            )
        }
        items(categories, key = { it.id }) { cat ->
            val color = runCatching { Color(("FF" + cat.color.removePrefix("#")).toLong(16)) }
                .getOrDefault(MaterialTheme.colorScheme.primary)
            FilterChipColored(
                selected = selectedFilter == cat.id,
                label = cat.name,
                color = color,
                onClick = { onSelect(cat.id) }
            )
        }
    }
}

@Composable
private fun FilterChipColored(
    selected: Boolean,
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    val container = if (selected) color else MaterialTheme.colorScheme.surfaceVariant
    val content = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = container,
        contentColor = content,
        tonalElevation = if (selected) 4.dp else 0.dp,
        modifier = Modifier.height(36.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Cantidades de un toque para el grupo de precio: lo que más se pide en el mostrador. */
private val GROUP_QUICK_QUANTITIES = listOf(1, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 25)

/**
 * Cobro de un grupo de precio ("Pan Q0.50"): la cajera toca cuántos panes y no cuáles. Cada
 * toque SUMA a la línea del carrito, así "10 + 5" se arma con dos toques; el ajuste fino va
 * con los botones +/- del carrito.
 */
@Composable
private fun GroupSellPanel(
    group: POSCategory,
    /** Precio por pan: el público, o el del revendedor. Null = el revendedor no tiene uno. */
    unitPrice: Double?,
    inCart: Double,
    onAdd: (Double) -> Unit,
    onOtherQuantity: () -> Unit,
    modifier: Modifier = Modifier
) {
    val color = runCatching { Color(("FF" + group.color.removePrefix("#")).toLong(16)) }
        .getOrDefault(MaterialTheme.colorScheme.primary)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = color),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(group.groupDisplayName, color = Color.White, fontWeight = FontWeight.ExtraBold,
                         style = MaterialTheme.typography.titleLarge)
                    Text((unitPrice?.let { "Q ${it.fmtMoney(2)} c/u" } ?: "Sin precio para este revendedor") +
                            " · ${group.productIds.size} tipos de pan",
                         color = Color.White, style = MaterialTheme.typography.bodySmall)
                }
                if (inCart > 0) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text("En el carrito", color = Color.White,
                             style = MaterialTheme.typography.labelSmall)
                        Text("${inCart.fmtMoney(0)} · Q ${(inCart * (unitPrice ?: 0.0)).fmtMoney(2)}",
                             color = Color.White, fontWeight = FontWeight.Bold,
                             style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Text("¿Cuántos panes?", style = MaterialTheme.typography.titleSmall,
             fontWeight = FontWeight.SemiBold)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 96.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(GROUP_QUICK_QUANTITIES, key = { it }) { qty ->
                Surface(
                    onClick = { onAdd(qty.toDouble()) },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = androidx.compose.foundation.BorderStroke(2.dp, color),
                    tonalElevation = 2.dp,
                    modifier = Modifier.height(84.dp).cartFlightSource("grpq_$qty")
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("$qty", fontWeight = FontWeight.ExtraBold,
                             style = MaterialTheme.typography.headlineMedium, color = color)
                        Text(unitPrice?.let { "Q ${(qty * it).fmtMoney(2)}" } ?: "—",
                             style = MaterialTheme.typography.labelMedium,
                             color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item(key = "other") {
                Surface(
                    onClick = onOtherQuantity,
                    shape = RoundedCornerShape(12.dp),
                    color = color,
                    modifier = Modifier.height(84.dp).cartFlightSource("grpq_other")
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Otra cantidad", color = Color.White, fontWeight = FontWeight.Bold,
                             textAlign = TextAlign.Center, modifier = Modifier.padding(6.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductGrid(
    products: List<Product>,
    cartByProductId: Map<String, CartLine>,
    categoriesEmpty: Boolean,
    totalCategoriesCount: Int,
    branchName: String,
    onProductClick: (Product) -> Unit,
    groups: List<POSCategory> = emptyList(),
    groupQtyInCart: Map<String, Double> = emptyMap(),
    popularity: Map<String, Double> = emptyMap(),
    onGroupClick: (POSCategory) -> Unit = {},
    /** Precio que muestra cada ficha: el público o el del revendedor. Null = sin precio. */
    priceOf: (Product) -> Double? = { it.salePrice },
    /** Oferta que aplica ahora a la ficha, si hay. */
    promoOf: (Product) -> com.bakery.erp.model.Promotion? = { null },
    groupPriceOf: (POSCategory) -> Double? = { it.groupUnitPrice },
    /** Ancho mínimo de cada ficha; define cuántas caben por fila. */
    minTileWidth: Dp = 118.dp,
    modifier: Modifier = Modifier
) {
    if (products.isEmpty() && groups.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    if (categoriesEmpty && totalCategoriesCount > 0) Icons.Default.Info
                    else Icons.Default.ShoppingCart,
                    null, tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(Modifier.height(8.dp))
                when {
                    categoriesEmpty && totalCategoriesCount > 0 -> {
                        Text(
                            "$totalCategoriesCount categoría(s) creada(s), pero ninguna aplica a esta sucursal (${branchName.ifEmpty { "—" }})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Revisa Admin > Categorías POS y verifica las sucursales asignadas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            textAlign = TextAlign.Center
                        )
                    }
                    categoriesEmpty -> {
                        Text(
                            "Sin productos",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Crea categorías POS o usa la lupa para buscar productos por nombre.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            textAlign = TextAlign.Center
                        )
                    }
                    else -> {
                        Text(
                            "Sin productos en esta categoría",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        return
    }
    // Cada grupo entra en el orden por lo que se vende: su ficha va delante del primer
    // producto que vende menos que él. `products` ya viene ordenado. Se arma una vez por
    // cambio de catálogo, no en cada toque (cada pan agregado redibuja la cuadrícula).
    val tiles = remember(products, groups, popularity) {
        val sortedGroups = groups.sortedByDescending { popularity[groupSaleKey(it.id)] ?: 0.0 }
        buildList<Any> {
            var gi = 0
            products.forEach { p ->
                val pRank = popularity[p.id] ?: 0.0
                while (gi < sortedGroups.size &&
                    (popularity[groupSaleKey(sortedGroups[gi].id)] ?: 0.0) >= pRank) {
                    add(sortedGroups[gi++])
                }
                add(p)
            }
            while (gi < sortedGroups.size) add(sortedGroups[gi++])
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = minTileWidth),
        modifier = modifier,
        contentPadding = PaddingValues(4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(tiles, key = { t -> if (t is Product) t.id else "grp_" + (t as POSCategory).id }) { t ->
            if (t is POSCategory) {
                GroupTile(
                    group = t,
                    unitPrice = groupPriceOf(t),
                    quantityInCart = groupQtyInCart[t.id] ?: 0.0,
                    onClick = { onGroupClick(t) }
                )
            } else {
                val p = t as Product
                val line = cartByProductId[p.id]
                val promo = promoOf(p)
                ProductTile(
                    product = p,
                    unitPrice = promo?.priceFor(p.salePrice) ?: priceOf(p),
                    regularPrice = if (promo != null) p.salePrice else null,
                    quantityInCart = line?.quantity ?: 0.0,
                    onClick = { onProductClick(p) }
                )
            }
        }
    }
}

/** Ficha de un grupo de precio en "Todos": mismo tamaño que un producto, en su color. */
@Composable
private fun GroupTile(
    group: POSCategory,
    unitPrice: Double?,
    quantityInCart: Double,
    onClick: () -> Unit
) {
    val color = runCatching { Color(("FF" + group.color.removePrefix("#")).toLong(16)) }
        .getOrDefault(MaterialTheme.colorScheme.primary)
    val selected = quantityInCart > 0
    Card(
        modifier = Modifier
            .cartFlightSource("grp_${group.id}")
            .fillMaxWidth()
            .height(148.dp)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = color),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 6.dp else 2.dp)
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    unitPrice?.let { "Q ${it.fmtMoney(2)}" } ?: "Sin precio",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    group.groupDisplayName,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (selected) {
                Surface(
                    color = Color.White,
                    shape = CircleShape,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            quantityInCart.fmtMoney(0),
                            color = color,
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductTile(
    product: Product,
    unitPrice: Double?,
    quantityInCart: Double,
    onClick: () -> Unit,
    /** Con oferta: el precio normal, que se muestra tachado. */
    regularPrice: Double? = null
) {
    val selected = quantityInCart > 0
    val primary = MaterialTheme.colorScheme.primary
    val container = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surface

    Card(
        modifier = Modifier
            .cartFlightSource(product.id)
            .fillMaxWidth()
            .height(148.dp)
            .then(if (selected) Modifier.border(3.dp, primary, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = container),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 6.dp else 2.dp)
    ) {
        Box {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                ) {
                    ProductImage(
                        imageUrl = product.imageUrl,
                        contentDescription = product.name,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    Text(
                        product.name,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            unitPrice?.let { "Q ${it.fmtMoney(2)}" } ?: "Sin precio",
                            color = if (unitPrice != null) primary else MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (regularPrice != null) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "Q ${regularPrice.fmtMoney(2)}",
                                color = BrandColors.MutedSlate,
                                style = MaterialTheme.typography.labelSmall,
                                textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            if (regularPrice != null) {
                Surface(
                    color = BrandColors.Accent,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                ) {
                    Text("OFERTA", color = BrandColors.OnAccent, fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            if (selected) {
                Surface(
                    color = primary,
                    shape = CircleShape,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            quantityInCart.fmtMoney(0),
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CartPanel(
    cart: List<CartLine>,
    total: Double,
    stockOf: (productId: String) -> Double,
    onIncrement: (CartLine) -> Unit,
    onDecrement: (CartLine) -> Unit,
    onRemoveLine: (key: String) -> Unit,
    onCheckout: () -> Unit,
    /** Empaques que se cobran (la bolsa); vacío = la empresa no cobra empaque. */
    packagingItems: List<PackagingItem> = emptyList(),
    onAddPackaging: (PackagingItem) -> Unit = {},
    /** Guarda el carrito como cuenta en espera para atender al siguiente cliente. */
    onHold: () -> Unit = {},
    /** Renglón al que acaba de llegar el vuelo ("productId" o "grp_<id>") y cuándo. */
    highlightItem: String? = null,
    highlightAt: Long = 0L,
    modifier: Modifier = Modifier
) {
    // El grupo de precio no tiene producto contra el cual comparar stock.
    val oversoldCount = cart.count { it.hasProductStock && it.quantity > stockOf(it.productId) }
    Column(modifier) {
        Text("Carrito", fontWeight = FontWeight.SemiBold,
             style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        if (cart.isEmpty()) {
            Box(Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(min = 120.dp),
                contentAlignment = Alignment.Center) {
                Text("Toca un producto para agregar al carrito",
                     style = MaterialTheme.typography.bodySmall,
                     color = MaterialTheme.colorScheme.outline,
                     textAlign = TextAlign.Center)
            }
        } else {
            val listState = rememberLazyListState()
            // Siempre a la vista lo último que se pidió: el renglón que se acaba de agregar o
            // de sumar, y si no se sabe cuál, el final de la lista.
            LaunchedEffect(highlightAt, cart.size) {
                val target = cart.indexOfFirst {
                    highlightItem != null && (it.productId == highlightItem || "grp_${it.quickGroupId}" == highlightItem)
                }.takeIf { it >= 0 && kotlin.time.Clock.System.now().toEpochMilliseconds() - highlightAt < 1500 }
                    ?: cart.lastIndex
                if (target >= 0) listState.animateScrollToItem(target)
            }
            LazyColumn(state = listState,
                       modifier = Modifier.weight(1f, fill = false).heightIn(max = 480.dp),
                       verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(cart, key = { it.key }) { line ->
                    CartLineRow(
                        modifier = Modifier.animateItem(),
                        line = line,
                        highlightAt = if (highlightItem != null &&
                            (line.productId == highlightItem || "grp_${line.quickGroupId}" == highlightItem)) highlightAt else 0L,
                        available = if (!line.hasProductStock) Double.MAX_VALUE else stockOf(line.productId),
                        onIncrement = { onIncrement(line) },
                        onDecrement = { onDecrement(line) },
                        onRemove = { onRemoveLine(line.key) }
                    )
                }
            }
        }
        if (oversoldCount > 0) {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth()
                    .background(POSWarningColor.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Info, null, tint = POSWarningColor, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "$oversoldCount producto(s) sin stock suficiente. Puedes cobrar, pero el inventario quedará en negativo.",
                    style = MaterialTheme.typography.labelSmall,
                    color = POSWarningColor
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        if (packagingItems.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            PackagingQuickBar(
                items = packagingItems,
                inCart = cart.packagingCounts(),
                onAdd = onAddPackaging,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
        }
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Total", style = MaterialTheme.typography.titleMedium)
            Text("Q ${total.fmtMoney(2)}",
                 style = MaterialTheme.typography.headlineSmall,
                 fontWeight = FontWeight.ExtraBold,
                 color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // El cliente fue por más pan: se guarda la cuenta y se atiende al siguiente.
        OutlinedButton(
            onClick = onHold,
            enabled = cart.isNotEmpty(),
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier.height(56.dp)
        ) {
            Icon(Icons.Default.PauseCircle, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("En espera")
        }
        Button(
            onClick = onCheckout,
            enabled = cart.isNotEmpty() && total > 0,
            modifier = Modifier.weight(1f).height(56.dp)
        ) {
            Text("Cobrar Q ${total.fmtMoney(2)}",
                 style = MaterialTheme.typography.titleMedium,
                 fontWeight = FontWeight.Bold)
        }
        }
    }
}


/** Cómo va la factura en el acuse del cobro. La venta ya está guardada pase lo que pase. */
@Composable
internal fun InvoiceStatusBanner(invoice: InvoiceProgress) {
    val status = invoice.status
    val (bg, ink) = com.bakery.erp.ui.theme.chipColors(
        when (status) {
            com.bakery.erp.model.FelInvoiceStatus.CERTIFICADO -> com.bakery.erp.ui.theme.ChipTone.SUCCESS
            com.bakery.erp.model.FelInvoiceStatus.RECHAZADO -> com.bakery.erp.ui.theme.ChipTone.DANGER
            com.bakery.erp.model.FelInvoiceStatus.PENDIENTE -> com.bakery.erp.ui.theme.ChipTone.ATTENTION
            else -> com.bakery.erp.ui.theme.ChipTone.INFO
        },
        com.bakery.erp.ui.theme.ChipEmphasis.SOFT
    )
    Surface(color = bg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (com.bakery.erp.model.FelInvoiceStatus.isInFlight(status) && status != com.bakery.erp.model.FelInvoiceStatus.PENDIENTE) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = ink)
                Spacer(Modifier.width(10.dp))
            }
            Column {
                val r = invoice.result
                Text(
                    when (status) {
                        com.bakery.erp.model.FelInvoiceStatus.CERTIFICADO ->
                            "Factura ${r?.docType.orEmpty()} serie ${r?.serie.orEmpty()} · núm. ${r?.numero.orEmpty()}"
                        com.bakery.erp.model.FelInvoiceStatus.PENDIENTE -> "Factura pendiente"
                        com.bakery.erp.model.FelInvoiceStatus.RECHAZADO -> "La factura no se emitió"
                        else -> "Certificando factura…"
                    },
                    color = ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium
                )
                val detail = when (status) {
                    com.bakery.erp.model.FelInvoiceStatus.CERTIFICADO -> r?.receptorName?.let { "A nombre de $it" }
                    else -> invoice.message.takeIf { it.isNotBlank() }
                }
                detail?.let { Text(it, color = ink, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun CartLineRow(
    line: CartLine,
    available: Double,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
    onRemove: () -> Unit,
    highlightAt: Long = 0L,
    modifier: Modifier = Modifier
) {
    val oversold = line.quantity > available
    // Solo cuenta si llegó recién: abrir el carrito más tarde no debe iluminar nada.
    val recent = highlightAt > 0 && kotlin.time.Clock.System.now().toEpochMilliseconds() - highlightAt < 1500

    // Entrada: un renglón NUEVO entra deslizándose desde la derecha y creciendo. Se decide en
    // la primera composición — si el renglón ya existía, esto no corre y solo late.
    val enter = remember { Animatable(if (recent) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (enter.value < 1f) {
            enter.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
        }
    }
    // Latido: si el producto ya estaba y se le sumó cantidad, el renglón crece un instante.
    val pulse = remember { Animatable(1f) }
    // Destello naranja, marcado y con una pausa antes de apagarse, para que se note.
    val flash = remember { Animatable(0f) }
    LaunchedEffect(highlightAt) {
        if (!recent) return@LaunchedEffect
        flash.snapTo(1f)
        if (enter.value >= 1f) {
            pulse.snapTo(1.05f)
            pulse.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
        }
        kotlinx.coroutines.delay(350)
        flash.animateTo(0f, tween(durationMillis = 1100))
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val slide = with(density) { 48.dp.toPx() }
    val base = MaterialTheme.colorScheme.surfaceVariant
    Card(
        modifier = modifier.graphicsLayer {
            val e = enter.value
            alpha = e.coerceIn(0f, 1f)
            translationX = (1f - e) * slide
            val sc = (0.9f + 0.1f * e) * pulse.value
            scaleX = sc; scaleY = sc
        },
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = androidx.compose.ui.graphics.lerp(base, CartFlashColor, flash.value)
        ),
        border = if (flash.value > 0.01f)
            androidx.compose.foundation.BorderStroke(2.dp, BrandColors.Accent.copy(alpha = flash.value)) else null
    ) {
        Column(Modifier.padding(10.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        line.productName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (line.comboName.isNotEmpty()) {
                        Text(
                            "${line.comboName}: Q ${line.unitPrice.fmtMoney(2)} c/u (normal Q ${line.listUnitPrice.fmtMoney(2)})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = BrandColors.AccentDeep
                        )
                    } else if (line.promotionId.isNotEmpty()) {
                        Text(
                            "Oferta: Q ${line.unitPrice.fmtMoney(2)} c/u (normal Q ${line.listUnitPrice.fmtMoney(2)})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = BrandColors.AccentDeep
                        )
                    } else Text(
                        "Q ${line.unitPrice.fmtMoney(2)} c/u",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (oversold) {
                        Text(
                            "Stock disponible: ${available.fmtMoney(0)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = POSWarningColor
                        )
                    }
                }
                Text(
                    "Q ${line.subtotal.fmtMoney(2)}",
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Close, "Quitar", tint = MaterialTheme.colorScheme.error)
                }
            }
            // Una cuenta del restaurante se cobra entera: no tiene cantidad que subir o bajar.
            if (!line.isRestaurant) Spacer(Modifier.height(4.dp))
            if (!line.isRestaurant) Row(verticalAlignment = Alignment.CenterVertically) {
                FilledIconButton(
                    onClick = onDecrement,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Default.Remove, "Restar 1")
                }
                Text(
                    line.quantity.fmtMoney(0),
                    modifier = Modifier.padding(horizontal = 16.dp),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
                FilledIconButton(
                    onClick = onIncrement,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Default.Add, "Sumar 1")
                }
            }
        }
    }
}

/** Cuántos de cada empaque van en el carrito, por id: el botón muestra "×2". */
private fun List<CartLine>.packagingCounts(): Map<String, Double> =
    filter { it.isPackaging }.associate { it.packagingItemId to it.quantity }

/** Naranja pálido del destello: más marcado que `AccentSoft` para que el renglón nuevo se note. */
private val CartFlashColor = BrandColors.AccentSoftStrong
