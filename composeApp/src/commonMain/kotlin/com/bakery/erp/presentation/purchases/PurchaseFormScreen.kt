package com.bakery.erp.presentation.purchases

import com.bakery.erp.util.toDecimalOrNull
import com.bakery.erp.model.BarcodeHit
import com.bakery.erp.model.BarcodeResolution
import com.bakery.erp.model.resolveBarcodeForSupplier
import com.bakery.erp.model.scannedPackagesAfter
import com.bakery.erp.model.supplierOptions
import com.bakery.erp.ui.BrandTopAppBar

import com.bakery.erp.model.splitsStore
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtMoney
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bakery.erp.ui.isBarcodeScanSupported
import com.bakery.erp.ui.rememberBarcodeScanner
import com.bakery.erp.model.Branch
import com.bakery.erp.model.DEFAULT_TAX_RATE_PERCENT
import com.bakery.erp.model.TaxBreakdown
import com.bakery.erp.model.Ingredient
import com.bakery.erp.model.Product
import com.bakery.erp.model.itemName
import com.bakery.erp.model.PurchaseFormat
import com.bakery.erp.model.formatsForSupplier
import com.bakery.erp.model.ingredientPurchaseLineKind
import com.bakery.erp.model.isRedirectedToIngredient
import com.bakery.erp.model.resalePurchaseLine
import com.bakery.erp.model.matchesPurchaseSearch
import com.bakery.erp.model.supplierItemNamesFor
import androidx.compose.ui.text.font.FontStyle
import com.bakery.erp.model.lineTotal
import com.bakery.erp.model.PurchaseLine
import com.bakery.erp.model.PurchaseLineKind
import com.bakery.erp.model.CostCenter
import com.bakery.erp.model.ExpensePaidFrom
import androidx.compose.material3.Switch
import com.bakery.erp.model.draftKey
import com.bakery.erp.model.hasRestaurant
import com.bakery.erp.model.BranchCapability
import com.bakery.erp.model.purchaseLineIsExpense
import com.bakery.erp.model.PurchaseStatus
import com.bakery.erp.model.expectedCashNow
import com.bakery.erp.model.Supplier
import com.bakery.erp.model.convertUnits
import com.bakery.erp.model.largestUnit
import com.bakery.erp.model.purchaseTotal
import com.bakery.erp.model.taxBreakdownFromGross
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.presentation.expenses.CostCenterPicker
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.ImagePickerButton
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.model.PRICE_CHANGE_EPSILON
import kotlin.time.Clock
import com.bakery.erp.ui.ProductImage
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import com.bakery.erp.ui.ZoomableImageDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PurchaseFormScreen(
    onNavigateBack: () -> Unit,
    onNavigateToSuppliers: () -> Unit,
    authViewModel: AuthViewModel,
    viewModel: PurchaseViewModel,
    /** null = alta. Con id, la pantalla edita esa compra. */
    purchaseId: String? = null,
    /**
     * Caja de la que sale el efectivo, cuando la compra se paga en el momento desde una
     * gaveta abierta — el proveedor de gaseosas que llega a la puerta.
     *
     * Es el MISMO formulario y no una copia liviana a propósito: la factura que trae el
     * repartidor tiene proveedor, catálogo, presentaciones e IVA igual que cualquier otra, y
     * una segunda pantalla para lo mismo se queda atrás en cuanto ésta cambie. Lo único
     * distinto es de qué bolsa salió el dinero, y eso es este parámetro: con caja, la compra
     * nace saldada, no ofrece crédito, y su efectivo se descuenta al cuadrar.
     */
    sessionId: String? = null,
    /**
     * Abrir directo en modo escaneo (acceso rápido de Compras y de la caja): sin elegir
     * proveedor primero, el primer código lo deduce. Ver `PurchaseBarcodeScan.kt`.
     */
    startScanning: Boolean = false
) {
    val state by viewModel.uiState.collectAsState()
    val authState by authViewModel.uiState.collectAsState()
    val companyId = authState.user?.orgId ?: ""
    val currentUser = authState.user
    val snackbarHostState = remember { SnackbarHostState() }
    var invoiceNumber by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var purchaseStatus by rememberSaveable { mutableStateOf(PurchaseStatus.RECEIVED_PENDING_PAYMENT) }
    // Registrada pagada y no desde una gaveta: de qué cuenta salió (caja general o banco).
    var paidFromAccountId by rememberSaveable { mutableStateOf("") }
    var paidFromMissing by remember { mutableStateOf(false) }
    var ingredientSearch by rememberSaveable { mutableStateOf("") }
    // Borrador del proveedor ocasional. Vive local hasta que se confirma con "Usar": si
    // fuera al ViewModel en cada tecla, cada letra reiniciaría el catálogo del formulario.
    var occasionalDraft by rememberSaveable { mutableStateOf("") }
    var showReview by rememberSaveable { mutableStateOf(false) }
    // La fecha ya no es `now` fijo: las facturas se capturan en tandas, y con la fecha de hoy
    // el vencimiento de una factura de la semana pasada nacía corrido.
    var purchaseDate by rememberSaveable { mutableStateOf(Clock.System.now().toEpochMilliseconds()) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var creditDaysStr by rememberSaveable { mutableStateOf("") }
    var creditTouched by rememberSaveable { mutableStateOf(false) }
    var applyTax by rememberSaveable { mutableStateOf(true) }
    var declaredTotalStr by rememberSaveable { mutableStateOf("") }
    var showOnlySelected by rememberSaveable { mutableStateOf(false) }
    var showAddIngredient by rememberSaveable { mutableStateOf(false) }
    var showAddResale by rememberSaveable { mutableStateOf(false) }
    var showAddLooseResale by rememberSaveable { mutableStateOf(false) }
    // Producto al que se le define la presentación desde su fila; vacío = elegir del catálogo.
    var addResaleFor by rememberSaveable { mutableStateOf("") }
    // ByteArray no es Parcelable: `remember`, no `rememberSaveable` (regla del proyecto).
    var invoicePhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
    // A quién le corresponde lo que esta factura gasta (servicios y suministros). Se elige una
    // vez para todo el papel: la factura de la luz es toda de una sucursal, la del contador es
    // toda de Generales. `null` = no se eligió todavía. Ver `CostCenter`.
    var expenseCostCenter by rememberSaveable { mutableStateOf<String?>(null) }
    // Las líneas que van a otro lado que el resto (nov 2026): el cloro de la planta y los vasos
    // del restaurante en la misma factura. Clave = `draftKey()` de la línea. Mapa: `remember`.
    var lineCostCenters by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showPerLine by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(companyId, sessionId) { viewModel.loadPinnedSession(companyId, sessionId) }
    val cashSession = state.pinnedSession?.takeIf { it.id == sessionId }
    // Pagada de la gaveta: el dinero ya salió. No hay estado que elegir ni crédito que
    // calcular, y ofrecerlos sería ofrecer dejar a deber algo que se acaba de pagar.
    LaunchedEffect(cashSession?.id) {
        if (cashSession != null) { purchaseStatus = PurchaseStatus.PAID; creditDaysStr = "0"; creditTouched = true }
    }
    // La sucursal es la de la caja, no se elige. Si se pudiera cambiar, el efectivo saldría de
    // una gaveta y la mercadería entraría al inventario de otra sucursal — y las dos quedarían
    // mal sin que nada lo señale.
    LaunchedEffect(cashSession?.id, state.accessibleBranches) {
        val s = cashSession ?: return@LaunchedEffect
        state.accessibleBranches.firstOrNull { it.id == s.branchId }?.let { viewModel.selectBranch(it) }
    }

    // Los días de crédito los propone el proveedor y el usuario puede pisarlos para esta
    // factura; `creditTouched` evita que cambiar de proveedor borre lo que ya escribió.
    LaunchedEffect(state.selectedSupplier?.id) {
        if (!creditTouched) creditDaysStr = (state.selectedSupplier?.paymentTermsDays ?: 0).toString()
    }
    val creditDays = creditDaysStr.toIntOrNull()?.coerceIn(0, 365) ?: 0
    val dueDate = if (creditDays > 0) purchaseDate + creditDays * 86_400_000L else 0L

    val grandTotal = state.draftLines.purchaseTotal()
    val taxRate = if (applyTax) DEFAULT_TAX_RATE_PERCENT else 0.0
    val breakdown = taxBreakdownFromGross(grandTotal, taxRate)
    val declaredTotal = declaredTotalStr.toDecimalOrNull() ?: 0.0

    // Lo perecedero ya capturado —insumos Y productos de reventa marcados "Caduca"—: son los
    // únicos a los que se les pide lote y vencimiento. Se miran también los catálogos completos:
    // la línea suelta del proveedor ocasional no está en el catálogo del proveedor.
    val perishableLines = remember(
        state.draftLines, state.supplierIngredients, state.supplierSupplies, state.allIngredients,
        state.supplierResaleProducts, state.allResaleProducts
    ) {
        val ingredientIds = (state.supplierIngredients + state.supplierSupplies + state.allIngredients)
            .filter { it.isPerishable }.mapTo(HashSet()) { it.id }
        val productIds = (state.supplierResaleProducts + state.allResaleProducts)
            .filter { it.isPerishable }.mapTo(HashSet()) { it.id }
        state.draftLines
            .filter { it.quantityReceived > 0 }
            .filter {
                if (it.lineKind == PurchaseLineKind.RESALE_PRODUCT) it.productId in productIds
                else it.ingredientId in ingredientIds
            }
            .sortedBy { it.itemName.lowercase() }
    }

    val isEditing = purchaseId != null
    val hasExpenseLines = state.draftLines.any { purchaseLineIsExpense(it.lineKind) }
    // Los servicios son los que no se sabe de quién son (la luz, el contador, la gasolina del
    // camión): ahí se pregunta siempre que se paga de la caja general. Un suministro (cloro,
    // bolsas) es casi siempre de la sucursal que lo recibe y no se obliga.
    // En una planta con tienda o con restaurante el suministro tampoco se sabe solo: las bolsas
    // pueden ser de la tienda y los vasos del restaurante, y si nadie elige caían a la planta y
    // encarecían el pan (nov 2026).
    val branchHasParts = state.selectedBranch?.let { it.splitsStore || it.hasRestaurant } == true
    val requireCostCenter = (cashSession == null &&
        state.draftLines.any { it.lineKind == PurchaseLineKind.SERVICE }) ||
        (hasExpenseLines && branchHasParts)
    val missingCostCenter = requireCostCenter && expenseCostCenter == null
    // Pagada y no de una gaveta: SIEMPRE se dice de dónde salió (nov 2026). Antes el selector solo
    // aparecía si ya habían cargado las cuentas de banco y nunca al editar, y las compras quedaban
    // pagadas sin descontar de la caja general ni del banco.
    val editingPurchase = state.editingPurchase
    val paidFromDrawer = editingPurchase?.paidFrom == ExpensePaidFrom.CASH_DRAWER
    // Lo que ya cubren los abonos no sale de la cuenta que se elija aquí.
    val coveredByPayments = editingPurchase?.takeIf {
        it.paidFromAccountId.isEmpty() && (it.status != PurchaseStatus.PAID || it.lastPaymentAt > 0L)
    }?.paidAmount ?: 0.0
    val asksPaidFrom = cashSession == null && !paidFromDrawer && purchaseStatus == PurchaseStatus.PAID &&
        grandTotal - coveredByPayments > 0.01
    val missingPaidFrom = asksPaidFrom && paidFromAccountId.isEmpty()
    val hasSupplier = state.selectedSupplier != null || state.occasionalSupplierName.isNotBlank()
    // Vacío en alta (estable), y pasa a ser el id de la compra en cuanto la edición termina
    // de cargar — ese cambio es el que hace que las filas se re-inicialicen con sus valores.
    val formKey = state.editingPurchase?.id.orEmpty()

    // Catálogos en vivo mientras el formulario está abierto: lo dado de alta en otro aparato
    // aparece sin reabrir.
    DisposableEffect(companyId) {
        if (companyId.isNotEmpty()) viewModel.observeCatalogs(companyId)
        onDispose { viewModel.stopObservingCatalogs() }
    }
    LaunchedEffect(companyId, currentUser, purchaseId) {
        if (companyId.isEmpty() || currentUser == null) return@LaunchedEffect
        // En edición NO se llama loadFormData: pisaría la sucursal y el proveedor de la
        // compra con los valores por defecto del alta.
        if (purchaseId == null) viewModel.loadFormData(companyId, currentUser)
        else viewModel.loadPurchaseForEdit(companyId, purchaseId, currentUser)
    }

    // Siembra los campos del encabezado una sola vez, cuando la compra termina de cargar.
    LaunchedEffect(state.editingPurchase?.id) {
        val editing = state.editingPurchase ?: return@LaunchedEffect
        invoiceNumber = editing.invoiceNumber.orEmpty()
        notes = editing.notes.orEmpty()
        purchaseStatus = editing.status
        paidFromAccountId = editing.paidFromAccountId
        purchaseDate = editing.date
        creditDaysStr = editing.paymentTermsDays.toString()
        creditTouched = true
        applyTax = editing.taxRatePercent > 0.0
        declaredTotalStr = if (editing.declaredTotal > 0.0) editing.declaredTotal.fmt(2) else ""
        // Una factura vieja sin el campo era de su sucursal: eso ya es una elección.
        val expenseLines = state.draftLines.filter { purchaseLineIsExpense(it.lineKind) }
        expenseCostCenter = expenseLines.firstOrNull()?.costCenter
        // Las que no coinciden con la primera se eligieron línea por línea.
        lineCostCenters = expenseLines.filter { it.costCenter != expenseCostCenter }
            .associate { it.draftKey() to it.costCenter }
        showPerLine = lineCostCenters.isNotEmpty()
    }
    // La factura ya está guardada, pero si subió algún costo hay una decisión de precio que
    // tomar y esta pantalla es la que la tiene enfrente. Se espera a resolverla antes de
    // volver: navegar primero destruiría el diálogo con la sugerencia adentro.
    LaunchedEffect(state.isSaved, state.repriceSuggestions.isEmpty()) {
        if (state.isSaved && state.repriceSuggestions.isEmpty()) {
            viewModel.cancelEdit(); viewModel.resetForm(); onNavigateBack()
        }
    }
    RepricingDialog(
        suggestions = state.repriceSuggestions,
        isSaving = state.isProcessing,
        onDismiss = { viewModel.dismissRepricing() },
        onApply = { viewModel.applyRepricing(companyId, it) }
    )
    LaunchedEffect(state.error) {
        state.error?.let { snackbarHostState.showSnackbar(it); viewModel.clearError() }
    }
    // En edición el proveedor viene fijado por la compra: limpiar la búsqueda al "cambiarlo"
    // no aplica, y reaccionar al objeto entero borraría el filtro en cada recomposición.
    LaunchedEffect(state.selectedSupplier?.id) { if (!isEditing) ingredientSearch = "" }

    // Escanear = buscar. El código encuentra el renglón y lo deja solo en pantalla; la
    // cantidad se sigue tecleando, porque la factura dice cuántos vinieron, no el empaque.
    var scanMessage by remember { mutableStateOf<String?>(null) }
    val scanBarcode = rememberBarcodeScanner { code ->
        when (val match = viewModel.findByBarcode(code)) {
            is BarcodeMatch.OfIngredient -> {
                ingredientSearch = match.ingredient.name
                showOnlySelected = false
            }
            is BarcodeMatch.OfProduct -> {
                // La búsqueda ya filtra también la reventa: el producto queda solo en pantalla.
                ingredientSearch = match.product.name
                showOnlySelected = false
            }
            null -> scanMessage = "Ningún insumo ni producto tiene el código $code."
        }
    }
    LaunchedEffect(scanMessage) {
        scanMessage?.let { snackbarHostState.showSnackbar(it); scanMessage = null }
    }

    // ── Modo escaneo: código → cantidad → siguiente ──────────────────────────
    // Las filas del catálogo guardan lo tecleado en su propio estado, así que en este modo se
    // esconden y la factura se ve como la lista de lo escaneado: si las dos convivieran, lo
    // que agrega el escáner no se vería en la fila ya dibujada.
    var scanMode by rememberSaveable { mutableStateOf(startScanning && purchaseId == null) }
    var scanStep by remember { mutableStateOf<ScanStep?>(null) }
    // Código leído antes de tener proveedor y que no dice de quién es: se procesa al elegirlo.
    var pendingScanCode by rememberSaveable { mutableStateOf<String?>(null) }
    val canScanCamera = isBarcodeScanSupported()

    fun resolveScan(code: String, supplierId: String) {
        val hits = viewModel.barcodeHits(code)
        scanStep = when (val r = resolveBarcodeForSupplier(hits, supplierId)) {
            is BarcodeResolution.Ready -> ScanStep.Quantity(code, r.hit, r.format)
            is BarcodeResolution.NeedsSupplierFormat -> ScanStep.NewPresentation(code, r.hit, r.template)
            BarcodeResolution.Unknown -> ScanStep.Unknown(code)
        }
    }

    fun onInvoiceCode(raw: String) {
        val code = raw.trim()
        if (code.isEmpty()) return
        val st = viewModel.uiState.value
        val supplier = st.selectedSupplier
        if (supplier != null) { resolveScan(code, supplier.id); return }
        if (st.occasionalSupplierName.isNotBlank()) {
            scanMessage = "Con un proveedor ocasional las líneas se agregan a mano."
            return
        }
        // La factura todavía no tiene proveedor: lo dice el primer código.
        val hits = viewModel.barcodeHits(code)
        val active = st.suppliers.associateBy { it.id }
        val options = hits.supplierOptions()
            .filter { it.supplierId in active }
            .map { it.copy(supplierName = it.supplierName.ifBlank { active.getValue(it.supplierId).company }) }
        when {
            options.size == 1 -> {
                viewModel.selectSupplier(companyId, active.getValue(options.single().supplierId))
                resolveScan(code, options.single().supplierId)
            }
            options.size > 1 -> scanStep = ScanStep.PickSupplier(code, options)
            else -> {
                pendingScanCode = code
                scanMessage = if (hits.isEmpty())
                    "Código nuevo. Elige el proveedor de esta factura y lo das de alta."
                else
                    "Ningún proveedor tiene registrado ${hits.first().itemName}. Elige el proveedor de esta factura."
            }
        }
    }
    val scanInvoice = rememberBarcodeScanner { onInvoiceCode(it) }
    LaunchedEffect(state.selectedSupplier?.id) {
        val code = pendingScanCode ?: return@LaunchedEffect
        val sid = state.selectedSupplier?.id ?: return@LaunchedEffect
        pendingScanCode = null
        resolveScan(code, sid)
    }

    // Una sola búsqueda para las tres secciones, por el nombre del catálogo O por cómo lo
    // escribe este proveedor en su factura (`PurchaseFormat.supplierItemName`): quien captura
    // lee el papel, y el papel dice "Azúcar blanca Don Justo cabal", no "Azúcar".
    val searchSupplierId = state.selectedSupplier?.id.orEmpty()
    val filteredIngredients = remember(
        state.supplierIngredients, ingredientSearch, showOnlySelected, state.draftLines, searchSupplierId
    ) {
        val chosen = state.draftLines.mapTo(HashSet()) { it.ingredientId }
        state.supplierIngredients
            .filter { matchesPurchaseSearch(it.name, it.purchaseFormats, searchSupplierId, ingredientSearch) }
            .filter { !showOnlySelected || it.id in chosen }
    }
    val filteredSupplies = remember(
        state.supplierSupplies, ingredientSearch, showOnlySelected, state.draftLines, searchSupplierId
    ) {
        val chosen = state.draftLines.mapTo(HashSet()) { it.ingredientId }
        state.supplierSupplies
            .filter { matchesPurchaseSearch(it.name, it.purchaseFormats, searchSupplierId, ingredientSearch) }
            .filter { !showOnlySelected || it.id in chosen }
    }
    val filteredResale = remember(
        state.supplierResaleProducts, ingredientSearch, showOnlySelected, state.draftLines, searchSupplierId
    ) {
        val chosen = state.draftLines.mapTo(HashSet()) { it.productId }
        state.supplierResaleProducts
            .filter { matchesPurchaseSearch(it.name, it.purchaseFormats, searchSupplierId, ingredientSearch) }
            .filter { !showOnlySelected || it.id in chosen }
    }
    val catalogSize = state.supplierIngredients.size + state.supplierSupplies.size + state.supplierResaleProducts.size
    val noSearchResults = ingredientSearch.isNotBlank() &&
        filteredIngredients.isEmpty() && filteredSupplies.isEmpty() && filteredResale.isEmpty()

    fun doSave() {
        if (currentUser == null) return
        if (missingPaidFrom) {
            paidFromMissing = true
            return
        }
        if (isEditing) {
            viewModel.updatePurchase(
                companyId = companyId,
                currentUser = currentUser,
                invoiceNumber = invoiceNumber.trim().ifEmpty { null },
                notes = notes.trim().ifEmpty { null },
                date = purchaseDate,
                status = purchaseStatus,
                paymentTermsDays = creditDays,
                dueDate = dueDate,
                taxRatePercent = taxRate,
                declaredTotal = declaredTotal,
                invoicePhotoBytes = invoicePhotoBytes,
                expenseCostCenter = expenseCostCenter ?: CostCenter.BRANCH,
                lineCostCenters = if (showPerLine) lineCostCenters else emptyMap(),
                paidFromAccountId = if (asksPaidFrom) paidFromAccountId else ""
            )
            return
        }
        run {
            viewModel.savePurchase(
                companyId = companyId,
                currentUser = currentUser,
                invoiceNumber = invoiceNumber.trim().ifEmpty { null },
                notes = notes.trim().ifEmpty { null },
                date = purchaseDate,
                status = purchaseStatus,
                paymentTermsDaysOverride = creditDays,
                dueDateOverride = dueDate,
                taxRatePercent = taxRate,
                declaredTotal = declaredTotal,
                invoicePhotoBytes = invoicePhotoBytes,
                session = cashSession,
                expenseCostCenter = expenseCostCenter ?: CostCenter.BRANCH,
                lineCostCenters = if (showPerLine) lineCostCenters else emptyMap(),
                paidFromAccountId = paidFromAccountId
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = {
                    Text(
                        when {
                            showReview -> "Revisar compra"
                            isEditing -> "Editar compra"
                            else -> "Nueva Compra"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { if (showReview) showReview = false else onNavigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 600.dp

                if (showReview && state.selectedBranch != null && hasSupplier) {
                    PurchaseReviewContent(
                        branch = state.selectedBranch!!,
                        supplierName = state.selectedSupplier?.company ?: state.occasionalSupplierName,
                        invoiceNumber = invoiceNumber,
                        notes = notes,
                        purchaseStatus = purchaseStatus,
                        draftLines = state.draftLines,
                        isLoading = state.isLoading,
                        onBack = { showReview = false },
                        onConfirm = ::doSave
                    )
                } else {
                  Column(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // ── PASO 1: Sucursal ──────────────────────────────────────────
                        // Con una sola sucursal accesible el ViewModel ya la eligió: mostrarla
                        // como "paso" gastaba el espacio más caro de la pantalla en algo que
                        // nadie puede cambiar.
                        val singleBranch =
                            (state.accessibleBranches.size == 1 || cashSession != null) &&
                                state.selectedBranch != null
                        if (!singleBranch) {
                            StepHeader("1. Sucursal destino")
                        }
                        when {
                            state.isLoadingBranches -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            state.accessibleBranches.isEmpty() -> InfoCard(
                                "No tenés acceso a ninguna sucursal productora o de almacén. " +
                                "Contactá al administrador para que te asigne una sucursal."
                            )
                            state.selectedBranch == null -> BranchSelector(
                                branches = state.accessibleBranches,
                                onSelect = { viewModel.selectBranch(it) }
                            )
                            singleBranch -> Text(
                                "Ingresa a ${state.selectedBranch!!.name}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            else -> SelectedItem(
                                label = state.selectedBranch!!.name,
                                onClear = { viewModel.selectBranch(null) }
                            )
                        }

                        if (isEditing) {
                            EditPurchaseNotice(
                                status = state.editingPurchase?.status ?: purchaseStatus,
                                isLoading = state.isLoadingEdit
                            )
                        }

                        // ── PASO 2: Proveedor ─────────────────────────────────────────
                        if (state.selectedBranch != null) {
                            if (!singleBranch) HorizontalDivider()
                            StepHeader(if (singleBranch) "1. Proveedor" else "2. Proveedor")
                            val occasional = state.occasionalSupplierName
                            val supplierChosen =
                                state.selectedSupplier != null || occasional.isNotBlank()
                            when {
                                !supplierChosen -> {
                                    if (scanMode && !isEditing) {
                                        InvoiceScanPanel(
                                            hasSupplier = false,
                                            canScan = canScanCamera,
                                            lines = emptyList(),
                                            onScan = scanInvoice,
                                            onEditLine = {},
                                            onRemoveLine = {},
                                            onExitScan = { scanMode = false }
                                        )
                                        Text(
                                            "O elige el proveedor:",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else if (canScanCamera && !isEditing) {
                                        OutlinedButton(
                                            onClick = { scanMode = true },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Escanear la factura en vez de elegir")
                                        }
                                    }
                                    SupplierSelector(
                                        suppliers = state.suppliers,
                                        onSelect = { viewModel.selectSupplier(companyId, it) },
                                        onNavigateToSuppliers = onNavigateToSuppliers
                                    )
                                    // Proveedor ocasional: la tienda de la esquina, el puesto
                                    // del mercado. No se da de alta como proveedor a propósito
                                    // —al que le comprás una vez no es un proveedor— y sin esta
                                    // salida había que inventar una ficha para poder capturar.
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = occasionalDraft,
                                        onValueChange = { occasionalDraft = it },
                                        label = { Text("O escribí dónde compraste") },
                                        placeholder = { Text("Ej: la tienda de la esquina") },
                                        supportingText = {
                                            Text("No se guarda como proveedor. Para una compra que no se repite.")
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        trailingIcon = if (occasionalDraft.isNotBlank()) ({
                                            TextButton(onClick = {
                                                viewModel.setOccasionalSupplier(companyId, occasionalDraft)
                                            }) { Text("Usar") }
                                        }) else null
                                    )
                                }
                                else -> {
                                    SelectedItem(
                                        label = state.selectedSupplier?.company ?: occasional,
                                        onClear = {
                                            occasionalDraft = ""
                                            viewModel.setOccasionalSupplier(companyId, "")
                                            viewModel.selectSupplier(companyId, null)
                                        }
                                    )

                                    InvoiceHeaderFields(
                                        invoiceNumber = invoiceNumber,
                                        onInvoiceNumberChange = { invoiceNumber = it },
                                        date = purchaseDate,
                                        onPickDate = { showDatePicker = true },
                                        creditDaysStr = creditDaysStr,
                                        onCreditDaysChange = { creditTouched = true; creditDaysStr = it },
                                        dueDate = dueDate,
                                        supplierDefaultDays = state.selectedSupplier?.paymentTermsDays ?: 0,
                                        showCredit = cashSession == null
                                    )

                                    // ── PASO 3: Insumos ───────────────────────────────
                                    HorizontalDivider()
                                    StepHeader(if (singleBranch) "2. Insumos recibidos" else "3. Insumos recibidos")

                                    if (currentUser != null) {
                                        Text(
                                            text = "Registrando como: ${currentUser.displayName.ifEmpty { currentUser.email }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                    }

                                    val scanActive = scanMode && state.selectedSupplier != null
                                    if (scanActive) {
                                        InvoiceScanPanel(
                                            hasSupplier = true,
                                            canScan = canScanCamera,
                                            lines = state.draftLines.filter { it.lineKind != PurchaseLineKind.SERVICE },
                                            onScan = scanInvoice,
                                            onEditLine = { line ->
                                                val product = (state.supplierResaleProducts + state.allResaleProducts)
                                                    .firstOrNull { line.productId.isNotEmpty() && it.id == line.productId }
                                                val ingredient = if (product != null) null else
                                                    (state.supplierIngredients + state.supplierSupplies + state.allIngredients)
                                                        .firstOrNull { it.id == line.ingredientId }
                                                val formats = product?.purchaseFormats ?: ingredient?.purchaseFormats.orEmpty()
                                                val fmt = formats.firstOrNull { it.id == line.formatId }
                                                if (product != null || ingredient != null) {
                                                    scanStep = ScanStep.Quantity(
                                                        "", BarcodeHit(ingredient = ingredient, product = product, format = fmt),
                                                        fmt, replace = true
                                                    )
                                                }
                                            },
                                            onRemoveLine = { viewModel.removeDraftLine(it) },
                                            onExitScan = { scanMode = false }
                                        )
                                    } else if (canScanCamera && !isEditing && state.selectedSupplier != null) {
                                        OutlinedButton(onClick = { scanMode = true }, modifier = Modifier.fillMaxWidth()) {
                                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Escanear productos")
                                        }
                                    }
                                    if (state.isLoadingIngredients && !scanActive) {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    } else if (
                                        !scanActive &&
                                        // Con servicios encendidos SIEMPRE hay algo que capturar:
                                        // una factura de mantenimiento no necesita catálogo. Sin
                                        // esta condición, el aviso de "proveedor sin insumos"
                                        // tapaba la única sección que servía para esa factura.
                                        // Un proveedor ocasional tampoco tiene catálogo, y ahí
                                        // el camino es la línea suelta, no un aviso.
                                        !state.usesServices &&
                                        // Con reventa encendida tampoco: la sección de reventa
                                        // es la que ofrece darle un producto a este proveedor.
                                        !state.usesResale &&
                                        state.selectedSupplier != null &&
                                        state.supplierIngredients.isEmpty() &&
                                        state.supplierSupplies.isEmpty() &&
                                        state.supplierResaleProducts.isEmpty()
                                    ) {
                                        InfoCard(
                                            "Este proveedor no tiene insumos ni productos de reventa asociados. " +
                                            "Agregá una presentación de compra en el detalle de un insumo, o " +
                                            "asígnale este proveedor a un producto de reventa."
                                        )
                                    } else {
                                      if (!scanActive) {
                                      if (state.selectedSupplier == null) {
                                          // Proveedor ocasional: no hay catálogo que recorrer,
                                          // se agregan líneas sueltas una por una.
                                          Text(
                                              if (state.usesResale)
                                                  "Compra sin proveedor registrado: agregá cada insumo o " +
                                                      "producto de reventa con su cantidad y lo que costó."
                                              else
                                                  "Compra sin proveedor registrado: agregá cada insumo " +
                                                      "con su cantidad y lo que costó.",
                                              style = MaterialTheme.typography.bodySmall,
                                              color = MaterialTheme.colorScheme.onSurfaceVariant
                                          )
                                          LineToolbar(
                                              lineCount = state.draftLines.size,
                                              showOnlySelected = showOnlySelected,
                                              onToggleOnlySelected = { showOnlySelected = !showOnlySelected },
                                              onAddIngredient = { showAddIngredient = true },
                                              onScanBarcode = if (isBarcodeScanSupported()) scanBarcode else null
                                          )
                                          if (state.usesResale) {
                                              OutlinedButton(
                                                  onClick = { showAddLooseResale = true },
                                                  modifier = Modifier.fillMaxWidth()
                                              ) {
                                                  Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                                  Spacer(Modifier.width(6.dp))
                                                  Text("Agregar producto de reventa")
                                              }
                                          }
                                          LooseLinesList(
                                              lines = state.draftLines.filter {
                                                  it.lineKind != PurchaseLineKind.SERVICE
                                              },
                                              onRemove = { viewModel.removeDraftLine(it) }
                                          )
                                      }

                                      // Búsqueda arriba de las tres secciones: un proveedor que
                                      // solo vende reventa también necesita buscar.
                                      if (state.selectedSupplier != null && catalogSize > 4) {
                                          OutlinedTextField(
                                              value = ingredientSearch,
                                              onValueChange = { ingredientSearch = it },
                                              label = { Text("Buscar por nombre o como dice la factura") },
                                              leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                              trailingIcon = if (ingredientSearch.isNotEmpty()) ({
                                                  IconButton(onClick = { ingredientSearch = "" }) {
                                                      Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                                  }
                                              }) else null,
                                              modifier = Modifier.fillMaxWidth(),
                                              singleLine = true
                                          )
                                          if (noSearchResults) {
                                              Text(
                                                  "Sin resultados para \"$ingredientSearch\". Si en la factura viene con otro " +
                                                      "nombre, agregáselo a su presentación para encontrarlo la próxima vez.",
                                                  style = MaterialTheme.typography.bodySmall,
                                                  color = MaterialTheme.colorScheme.outline
                                              )
                                          }
                                      }

                                      if (state.supplierIngredients.isNotEmpty()) {
                                        if (state.supplierSupplies.isNotEmpty() && state.usesSupplies) {
                                            StepHeader("Materia prima")
                                        }
                                        // La pantalla muestra el catálogo del proveedor, no la
                                        // factura: sin decirlo, no se entiende que hay que ir
                                        // tocando "Agregar" en cada renglón que sí venga.
                                        Text(
                                            "Tocá \"Agregar\" en cada producto que traiga esta " +
                                                "factura y anotá la cantidad. Solo lo que agregues " +
                                                "cuenta en el total.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        LineToolbar(
                                            lineCount = state.draftLines.size,
                                            showOnlySelected = showOnlySelected,
                                            onToggleOnlySelected = { showOnlySelected = !showOnlySelected },
                                            onAddIngredient = { showAddIngredient = true },
                                            onScanBarcode = if (isBarcodeScanSupported()) scanBarcode else null
                                        )
                                        if (filteredIngredients.isEmpty()) {
                                            // Nada que dibujar: el aviso de "sin resultados" vive
                                            // junto a la búsqueda, para las tres secciones a la vez.
                                        } else if (isWide) {
                                            IngredientTable(
                                                ingredients = filteredIngredients,
                                                supplierId = state.selectedSupplier!!.id,
                                                draftLines = state.draftLines,
                                                formKey = formKey,
                                                onLineChanged = { viewModel.updateDraftLine(it) }
                                            )
                                        } else {
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                filteredIngredients.forEach { ingredient ->
                                                    val existingLine = state.draftLines.find { it.ingredientId == ingredient.id }
                                                    IngredientPurchaseRow(
                                                        ingredient = ingredient,
                                                        supplierId = state.selectedSupplier!!.id,
                                                        existingLine = existingLine,
                                                        formKey = formKey,
                                                        onLineChanged = { viewModel.updateDraftLine(it) }
                                                    )
                                                }
                                            }
                                        }
                                      } // fin sección insumos

                                      // ── Suministros de operación ──────────
                                      // Reusan la MISMA fila que la materia prima: un
                                      // suministro se compra por presentación, se guarda en
                                      // la sucursal y lleva Kardex igual. Lo único distinto
                                      // —que además se gasta— pasa al guardar, no acá.
                                      if (state.usesSupplies && filteredSupplies.isNotEmpty()) {
                                          Spacer(Modifier.height(8.dp))
                                          StepHeader("Suministros de operación")
                                          Text(
                                              "Se registran como gasto del mes. Los que llevan " +
                                                  "conteo entran además al inventario de la sucursal.",
                                              style = MaterialTheme.typography.bodySmall,
                                              color = MaterialTheme.colorScheme.onSurfaceVariant
                                          )
                                          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                              filteredSupplies.forEach { supply ->
                                                  IngredientPurchaseRow(
                                                      ingredient = supply,
                                                      supplierId = state.selectedSupplier!!.id,
                                                      existingLine = state.draftLines.find {
                                                          it.ingredientId == supply.id
                                                      },
                                                      formKey = formKey,
                                                      onLineChanged = { viewModel.updateDraftLine(it) }
                                                  )
                                              }
                                          }
                                      }

                                      // ── Productos de reventa ──────────────
                                      // Con proveedor del catálogo siempre se dibuja, aunque no
                                      // tenga productos todavía: es donde se le agrega uno, y
                                      // esconderla dejaba al de gaseosas sin forma de capturarse.
                                      if (state.usesResale && state.selectedSupplier != null) {
                                          Spacer(Modifier.height(8.dp))
                                          Row(
                                              modifier = Modifier.fillMaxWidth(),
                                              verticalAlignment = Alignment.CenterVertically
                                          ) {
                                              Box(Modifier.weight(1f)) { StepHeader("Productos de reventa") }
                                              TextButton(onClick = { addResaleFor = ""; showAddResale = true }) {
                                                  Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                                  Spacer(Modifier.width(4.dp))
                                                  Text("Agregar producto")
                                              }
                                          }
                                          Text(
                                              if (state.supplierResaleProducts.isEmpty())
                                                  "${state.selectedSupplier!!.company} todavía no tiene productos de reventa. " +
                                                      "Tocá \"Agregar producto\" y decí en qué presentación te lo trae."
                                              else
                                                  "Anotá lo que dice la factura: si trajo 2 cajas, poné 2 — las unidades " +
                                                      "se calculan solas con la presentación.",
                                              style = MaterialTheme.typography.bodySmall,
                                              color = MaterialTheme.colorScheme.onSurfaceVariant
                                          )
                                          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                              filteredResale.forEach { product ->
                                                  // Por PRODUCTO, no por tipo de línea: la de un
                                                  // producto respaldado por insumo se guarda como
                                                  // línea de insumo y si no, la fila se vería vacía
                                                  // al reabrir la factura.
                                                  val existing = state.draftLines.find {
                                                      it.productId == product.id
                                                  }
                                                  ResaleProductRow(
                                                      product = product,
                                                      supplierId = state.selectedSupplier!!.id,
                                                      existingLine = existing,
                                                      linkedIngredient = state.allIngredients.find {
                                                          it.id == product.linkedIngredientId
                                                      },
                                                      formKey = formKey,
                                                      onLineChanged = { viewModel.updateDraftLine(it) },
                                                      onDefineFormat = { addResaleFor = product.id; showAddResale = true }
                                                  )
                                              }
                                          }
                                      }

                                      } // fin catálogo (oculto en modo escaneo)

                                        // ── Servicios y gastos ────────────
                                        // Único tipo SIN catálogo: la ferretería vende algo
                                        // distinto cada vez, así que la línea es texto libre.
                                        // Dar de alta un ítem por cada reparación llenaría el
                                        // catálogo de cosas que no se vuelven a comprar.
                                        if (state.usesServices) {
                                            ServiceLinesSection(
                                                lines = state.draftLines.filter {
                                                    it.lineKind == PurchaseLineKind.SERVICE
                                                },
                                                assets = state.assets,
                                                concepts = state.purchaseConcepts,
                                                supplierId = state.selectedSupplier?.id.orEmpty(),
                                                onUpsert = { line, concept ->
                                                    viewModel.upsertServiceLine(companyId, line, concept)
                                                },
                                                onRemove = { viewModel.removeServiceLine(it) }
                                            )
                                        }

                                        if (hasExpenseLines) {
                                            val branch = state.selectedBranch
                                            val hasPacheria = authState.usesPacheria &&
                                                branch?.capabilities?.contains(BranchCapability.CAN_PRODUCE) == true
                                            CostCenterPicker(
                                                selected = expenseCostCenter
                                                    ?: CostCenter.BRANCH.takeIf { !requireCostCenter },
                                                branchLabel = branch?.name.orEmpty(),
                                                splitsStore = branch?.splitsStore == true,
                                                hasPacheria = hasPacheria,
                                                hasRestaurant = branch?.hasRestaurant == true,
                                                onSelect = { expenseCostCenter = it },
                                                label = if (showPerLine) "¿De quién es el resto de la factura?"
                                                    else "¿De quién es el gasto de esta factura?",
                                                required = requireCostCenter
                                            )
                                            val expenseLines = state.draftLines.filter { purchaseLineIsExpense(it.lineKind) }
                                            if (expenseLines.size > 1 && (branchHasParts || hasPacheria)) {
                                                PerLineCostCenters(
                                                    lines = expenseLines,
                                                    open = showPerLine,
                                                    onToggle = { showPerLine = it },
                                                    overrides = lineCostCenters,
                                                    fallback = expenseCostCenter,
                                                    branchLabel = branch?.name.orEmpty(),
                                                    splitsStore = branch?.splitsStore == true,
                                                    hasPacheria = hasPacheria,
                                                    hasRestaurant = branch?.hasRestaurant == true,
                                                    onSelect = { key, cc ->
                                                        lineCostCenters = if (cc == expenseCostCenter) lineCostCenters - key
                                                        else lineCostCenters + (key to cc)
                                                    }
                                                )
                                            }
                                        }

                                        if (perishableLines.isNotEmpty()) {
                                            ExpirySection(
                                                lines = perishableLines,
                                                onExpiryChanged = { line, date, lot ->
                                                    viewModel.updateLineExpiry(line, date, lot)
                                                }
                                            )
                                        }

                                        Spacer(Modifier.height(4.dp))

                                        Text(
                                            text = if (cashSession != null) "Pagada de ${cashSession.registerName.ifEmpty { "la caja" }}"
                                                   else "Estado de la compra",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        // Pagada de la gaveta no admite estado: el dinero ya
                                        // salió y la mercadería ya llegó con el repartidor.
                                        // Dejar "Por recibir" ahí permitiría descontar el
                                        // efectivo de una compra que no entró al inventario.
                                        if (cashSession != null) {
                                            Text(
                                                text = "El efectivo se descuenta de esa caja al cuadrarla. " +
                                                    "Entra al stock y queda saldada, sin cuenta por pagar.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (cashSession == null) Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf(
                                                PurchaseStatus.RECEIVED_PENDING_PAYMENT to "Recibido",
                                                PurchaseStatus.PAID to "Pagado",
                                                PurchaseStatus.PENDING_RECEIPT to "Por recibir"
                                            ).forEach { (status, label) ->
                                                if (purchaseStatus == status) {
                                                    Button(
                                                        onClick = { purchaseStatus = status },
                                                        modifier = Modifier.weight(1f),
                                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                                                    ) {
                                                        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                                    }
                                                } else {
                                                    OutlinedButton(
                                                        onClick = { purchaseStatus = status },
                                                        modifier = Modifier.weight(1f),
                                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                                                    ) {
                                                        Text(label, style = MaterialTheme.typography.labelSmall)
                                                    }
                                                }
                                            }
                                        }

                                        // El estado ya NO es solo una etiqueta: "Por recibir"
                                        // deja el inventario intacto hasta que alguien confirme
                                        // la llegada desde el detalle de la compra.
                                        if (cashSession == null) Text(
                                            text = when (purchaseStatus) {
                                                PurchaseStatus.PENDING_RECEIPT ->
                                                    "El stock NO entrará todavía. Se ingresa cuando marques la compra como recibida."
                                                PurchaseStatus.PAID ->
                                                    "Entra al stock y queda saldada, sin saldo por pagar."
                                                else ->
                                                    "Entra al stock y queda pendiente de pago."
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (asksPaidFrom) {
                                            // Caja general siempre está; los bancos, si ya cargaron.
                                            PaidFromChips(state.paymentAccounts, paidFromAccountId) {
                                                paidFromAccountId = it; paidFromMissing = false
                                            }
                                            if (paidFromMissing || missingPaidFrom) Text(
                                                "Elige de dónde salió el dinero: sin esto no se descuenta de la caja general ni del banco.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }

                                        OutlinedTextField(
                                            value = notes,
                                            onValueChange = { notes = it },
                                            label = { Text("Observaciones (opcional)") },
                                            modifier = Modifier.fillMaxWidth(),
                                            minLines = 2,
                                            maxLines = 4
                                        )

                                        // El respaldo del papel: cuando el total no cuadra o
                                        // el proveedor reclama, lo que resuelve la discusión
                                        // es la factura física, no el documento de Firestore.
                                        Text(
                                            "Foto de la factura (opcional)",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        ImagePickerButton(
                                            currentImageUrl = state.editingPurchase?.invoicePhotoUrl
                                                ?.ifEmpty { null },
                                            selectedBytes = invoicePhotoBytes,
                                            onImageSelected = { invoicePhotoBytes = it },
                                            allowCamera = true
                                        )

                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(24.dp))
                    }

                    // El total va fijo abajo, no dentro del scroll: es el número que se coteja
                    // contra el papel mientras se teclea, y antes solo existía en el paso de
                    // revisión — que en tablet ni siquiera se muestra.
                    // Con proveedor ocasional también: antes solo se dibujaba con proveedor del
                    // catálogo, y como es el único botón de guardar, la compra en la tienda de
                    // la esquina se capturaba entera y no había forma de registrarla.
                    if (hasSupplier) {
                        PurchaseTotalsBar(
                            // No se puede pagar de la gaveta con dinero que no está en ella:
                            // dejarlo pasar no documenta un faltante, inventa uno, y el cierre
                            // pediría devolver efectivo que nunca entró.
                            blockingNotice = cashSession?.let { s ->
                                if (grandTotal > s.expectedCashNow + 0.01) {
                                    "En ${s.registerName.ifEmpty { "esta caja" }} hay " +
                                        "Q ${s.expectedCashNow.fmt(2)} y la factura suma " +
                                        "Q ${grandTotal.fmt(2)}. No se puede pagar de la caja " +
                                        "más de lo que hay en ella."
                                } else null
                            } ?: if (missingPaidFrom) {
                                "Falta decir de dónde salió el dinero (caja general o banco)."
                            } else if (missingCostCenter) {
                                "Falta decir de quién es el gasto de esta factura: planta, " +
                                    "tienda, restaurante, Generales o Reparto."
                            } else null,
                            lineCount = state.draftLines.size,
                            breakdown = breakdown,
                            applyTax = applyTax,
                            onToggleTax = { applyTax = it },
                            declaredTotalStr = declaredTotalStr,
                            onDeclaredTotalChange = { v ->
                                declaredTotalStr = v.filter { it.isDigit() || it == '.' || it == ',' }
                            },
                            isLoading = state.isLoading,
                            confirmLabel = when {
                                isEditing -> "Guardar cambios"
                                isWide -> "Confirmar compra"
                                else -> "Revisar"
                            },
                            onConfirm = { if (isWide || isEditing) doSave() else showReview = true }
                        )
                    }
                  }
                }
            }
        }
    }
    LoadingOverlay(visible = state.isLoading)
    }

    if (showDatePicker) {
        val dpState = rememberDatePickerState(initialSelectedDateMillis = com.bakery.erp.util.localMillisToPickerDay(purchaseDate))
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    purchaseDate = dpState.selectedDateMillis?.let { com.bakery.erp.util.pickerDayToLocalMillis(it) } ?: purchaseDate
                    showDatePicker = false
                }) { Text("Aceptar") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancelar") } }
        ) { DatePicker(state = dpState) }
    }

    // Sin proveedor del catálogo no hay presentación de compra que dar de alta: la línea se
    // captura suelta (insumo + cantidad + lo que costó) y no deja nada permanente detrás.
    // Es el mismo criterio de la línea de servicio: no ensuciar el catálogo por una compra
    // que no se repite.
    if (showAddIngredient && state.selectedSupplier == null) {
        LooseIngredientLineDialog(
            candidates = remember(state.allIngredients) {
                state.allIngredients.sortedBy { it.name.lowercase() }
            },
            onDismiss = { showAddIngredient = false },
            onConfirm = { line ->
                showAddIngredient = false
                viewModel.updateDraftLine(line)
            }
        )
    }

    // Reventa al proveedor ocasional: mismo criterio que el insumo suelto — no deja
    // presentación nueva detrás, pero sí puede usar las que el producto ya tiene (una caja de
    // 24 es una caja de 24 aunque hoy la hayan comprado en la tienda de la esquina).
    if (showAddLooseResale && state.selectedSupplier == null) {
        LooseResaleLineDialog(
            candidates = state.allResaleProducts,
            ingredients = state.allIngredients,
            onDismiss = { showAddLooseResale = false },
            onConfirm = { line ->
                showAddLooseResale = false
                viewModel.updateDraftLine(line)
            }
        )
    }

    if (showAddResale && state.selectedSupplier != null) {
        AddSupplierResaleProductDialog(
            supplierName = state.selectedSupplier!!.company,
            // Del catálogo completo salen los que este proveedor todavía no vende; desde la fila
            // de un producto ya viene elegido y solo falta decir en qué empaque llega.
            candidates = remember(state.allResaleProducts, state.supplierResaleProducts) {
                val already = state.supplierResaleProducts.mapTo(HashSet()) { it.id }
                state.allResaleProducts.filter { it.id !in already }
            },
            preselected = (state.supplierResaleProducts + state.allResaleProducts)
                .firstOrNull { addResaleFor.isNotEmpty() && it.id == addResaleFor },
            allProducts = state.supplierResaleProducts + state.allResaleProducts,
            ingredients = state.allIngredients,
            isSaving = state.isProcessing,
            onDismiss = { showAddResale = false },
            onConfirm = { product, description, unitsPerPackage, packageCost, invoiceName ->
                showAddResale = false
                viewModel.addResaleSupplierFormat(
                    companyId, product, description, unitsPerPackage, packageCost, invoiceName
                )
            },
            onCreate = { name, saleUnit, salePrice, description, perPackage, cost, invoiceName ->
                showAddResale = false
                viewModel.createSupplierResaleProduct(
                    companyId, name, saleUnit, salePrice, description, perPackage, cost, invoiceName
                )
            }
        )
    }

    // ── Diálogos del escaneo ─────────────────────────────────────────────────
    val scanSupplier = state.selectedSupplier
    when (val step = scanStep) {
        null -> Unit
        is ScanStep.PickSupplier -> ScanSupplierPickerDialog(
            itemName = step.options.first().hit.itemName,
            options = step.options,
            onPick = { opt ->
                scanStep = null
                state.suppliers.firstOrNull { it.id == opt.supplierId }?.let {
                    viewModel.selectSupplier(companyId, it)
                    resolveScan(step.code, it.id)
                }
            },
            onDismiss = { scanStep = null }
        )
        is ScanStep.Quantity -> {
            val hit = step.hit
            val existing = existingLineFor(state.draftLines, hit)
            val fmt = step.format
            val linked = hit.product?.linkedIngredientId?.takeIf { it.isNotEmpty() }
                ?.let { id -> state.allIngredients.firstOrNull { it.id == id } }
            val sameFormat = existing != null && existing.formatId == fmt?.id.orEmpty()
            val existingPackages = existing?.let { it.packagesReceived.takeIf { p -> p > 0.0 } ?: it.quantityReceived } ?: 0.0
            val presentation = fmt?.label ?: (hit.product?.unit?.ifBlank { null } ?: "Unidad").replaceFirstChar { it.uppercase() }
            val unitsNote = fmt?.takeIf { it.unitsPerPackage != 1.0 }
                ?.let { "= ${formatPurchaseQty(it.unitsPerPackage)} ${it.unit.ifBlank { hit.product?.unit ?: "" }}".trim() }
            val seedPrice = when {
                sameFormat && existing!!.packageCost > 0.0 -> existing.packageCost
                fmt != null -> fmt.packageCost
                else -> hit.product?.purchaseCost
                    ?: hit.product?.formatsForSupplier(scanSupplier?.id.orEmpty())?.firstOrNull()?.costPerUnit
                    ?: 0.0
            }
            ScanQuantityDialog(
                itemName = hit.itemName,
                presentation = presentation,
                unitsNote = unitsNote,
                conflictNote = if (existing != null && !sameFormat && !step.replace)
                    "Ya está en la factura como ${formatPurchaseQty(existingPackages)} × ${existing.packageDescription}. " +
                        "Al agregar, esa línea se reemplaza por esta presentación."
                    else null,
                alreadyNote = if (sameFormat && !step.replace)
                    "Ya llevas ${formatPurchaseQty(existingPackages)}: lo que anotes se suma."
                    else null,
                initialQty = if (step.replace) existingPackages else 1.0,
                initialPrice = seedPrice,
                replace = step.replace,
                onConfirm = { qty, price, again ->
                    val packages = if (step.replace) qty else scannedPackagesAfter(existing, fmt?.id.orEmpty(), qty)
                    scannedLine(hit, fmt, packages, price, linked)?.let { viewModel.updateDraftLine(it) }
                    scanStep = null
                    if (again && canScanCamera) scanInvoice()
                },
                onDismiss = { scanStep = null }
            )
        }
        is ScanStep.NewPresentation -> {
            val hit = step.hit
            val supplier = scanSupplier
            if (supplier == null) { scanStep = null } else ScanNewPresentationDialog(
                itemName = hit.itemName,
                supplierName = supplier.company,
                isProduct = hit.isProduct,
                units = hit.product?.let { listOf(it.unit.ifBlank { "unidad" }) }
                    ?: hit.ingredient?.allowedUnits?.ifEmpty { null }
                    ?: listOfNotNull(hit.ingredient?.effectiveBaseUnit),
                template = step.template,
                isSaving = state.isProcessing,
                onConfirm = { description, unit, unitsPerPackage, price, qty ->
                    scanStep = null
                    // El código va a la presentación nueva solo si era el código de una
                    // presentación (la caja de otro proveedor); el del ítem ya lo resuelve el ítem.
                    val formatCode = if (hit.format != null) step.code else ""
                    val ing = hit.ingredient
                    val prod = hit.product
                    if (ing != null) {
                        viewModel.addSupplierFormat(
                            companyId, ing, description, unit, unitsPerPackage, price,
                            barcode = formatCode,
                            onSaved = { upd, f -> scannedLine(BarcodeHit(ingredient = upd, format = f), f, qty, price, null)?.let { viewModel.updateDraftLine(it) } }
                        )
                    } else if (prod != null) {
                        val linked = state.allIngredients.firstOrNull { it.id == prod.linkedIngredientId }
                        viewModel.addResaleSupplierFormat(
                            companyId, prod, description, unitsPerPackage, price,
                            barcode = formatCode,
                            onSaved = { upd, f -> scannedLine(BarcodeHit(product = upd, format = f), f, qty, price, linked)?.let { viewModel.updateDraftLine(it) } }
                        )
                    }
                },
                onDismiss = { scanStep = null }
            )
        }
        is ScanStep.Unknown -> ScanUnknownCodeDialog(
            code = step.code,
            usesResale = state.usesResale,
            onIngredient = { scanStep = ScanStep.LinkIngredient(step.code) },
            onProduct = { scanStep = ScanStep.LinkProduct(step.code) },
            onDismiss = { scanStep = null }
        )
        is ScanStep.LinkIngredient -> {
            val supplier = scanSupplier
            if (supplier == null) { scanStep = null } else {
                val code = step.code
                val toQuantity: (Ingredient, PurchaseFormat) -> Unit = { i, f ->
                    scanStep = ScanStep.Quantity(code, BarcodeHit(ingredient = i, format = f), f)
                }
                AddSupplierIngredientDialog(
                    supplierName = supplier.company,
                    // Todo el catálogo: el código nuevo puede ser de un insumo que este mismo
                    // proveedor ya vende, solo que nadie le había puesto el código.
                    candidates = remember(state.allIngredients) { state.allIngredients.sortedBy { it.name.lowercase() } },
                    isSaving = state.isProcessing,
                    usesSupplies = state.usesSupplies,
                    allIngredients = state.allIngredients,
                    resaleProducts = state.allResaleProducts,
                    onDismiss = { scanStep = null },
                    onConfirm = { ingredient, description, unit, unitsPerPackage, packageCost ->
                        scanStep = null
                        // Si ya tiene esa misma presentación con este proveedor, solo se le
                        // pone el código: crear otra igual la duplicaría en el catálogo.
                        val same = ingredient.purchaseFormats.firstOrNull {
                            it.supplierId == supplier.id && it.unit == unit &&
                                kotlin.math.abs(it.unitsPerPackage - unitsPerPackage) < 0.0001
                        }
                        if (same != null) {
                            viewModel.assignBarcode(companyId, ingredient, null, same.id, code) { i, _, f ->
                                if (i != null && f != null) toQuantity(i, f)
                            }
                        } else {
                            viewModel.addSupplierFormat(
                                companyId, ingredient, description, unit, unitsPerPackage, packageCost,
                                barcode = code, onSaved = toQuantity
                            )
                        }
                    },
                    onCreate = { name, usage, baseUnit, category, tracksStock, description, perPackage, cost ->
                        scanStep = null
                        viewModel.createSupplierIngredient(
                            companyId, name, usage, baseUnit, category, tracksStock,
                            description, perPackage, cost, barcode = code, onSaved = toQuantity
                        )
                    }
                )
            }
        }
        is ScanStep.LinkProduct -> {
            val supplier = scanSupplier
            if (supplier == null) { scanStep = null } else {
                val code = step.code
                val toQuantity: (Product, PurchaseFormat?) -> Unit = { prod, f ->
                    scanStep = ScanStep.Quantity(code, BarcodeHit(product = prod, format = f), f)
                }
                AddSupplierResaleProductDialog(
                    supplierName = supplier.company,
                    candidates = state.allResaleProducts,
                    preselected = null,
                    ingredients = state.allIngredients,
                    isSaving = state.isProcessing,
                    onDismiss = { scanStep = null },
                    onConfirm = { product, description, unitsPerPackage, packageCost, invoiceName ->
                        scanStep = null
                        val same = product.purchaseFormats.firstOrNull {
                            it.supplierId == supplier.id &&
                                kotlin.math.abs(it.unitsPerPackage - unitsPerPackage) < 0.0001
                        }
                        if (same != null) {
                            viewModel.assignBarcode(companyId, null, product, same.id, code) { _, prod, f ->
                                if (prod != null) toQuantity(prod, f)
                            }
                        } else {
                            viewModel.addResaleSupplierFormat(
                                companyId, product, description, unitsPerPackage, packageCost, invoiceName,
                                barcode = code, onSaved = toQuantity
                            )
                        }
                    },
                    onCreate = { name, saleUnit, salePrice, description, perPackage, cost, invoiceName ->
                        scanStep = null
                        viewModel.createSupplierResaleProduct(
                            companyId, name, saleUnit, salePrice, description, perPackage, cost, invoiceName,
                            barcode = code, onSaved = toQuantity
                        )
                    }
                )
            }
        }
    }

    if (showAddIngredient && state.selectedSupplier != null) {
        AddSupplierIngredientDialog(
            supplierName = state.selectedSupplier!!.company,
            candidates = remember(state.allIngredients, state.supplierIngredients) {
                val already = state.supplierIngredients.mapTo(HashSet()) { it.id }
                state.allIngredients.filter { it.id !in already }.sortedBy { it.name.lowercase() }
            },
            isSaving = state.isProcessing,
            usesSupplies = state.usesSupplies,
            allIngredients = state.allIngredients,
            resaleProducts = state.allResaleProducts,
            onDismiss = { showAddIngredient = false },
            onConfirm = { ingredient, description, unit, unitsPerPackage, packageCost ->
                showAddIngredient = false
                viewModel.addSupplierFormat(
                    companyId, ingredient, description, unit, unitsPerPackage, packageCost
                )
            },
            onCreate = { name, usage, baseUnit, category, tracksStock, description, perPackage, cost ->
                showAddIngredient = false
                viewModel.createSupplierIngredient(
                    companyId, name, usage, baseUnit, category, tracksStock,
                    description, perPackage, cost
                )
            }
        )
    }
}

// ── Tabla de insumos (pantallas anchas) ──────────────────────────────────────

@Composable
private fun IngredientTable(
    ingredients: List<Ingredient>,
    supplierId: String,
    draftLines: List<PurchaseLine>,
    /**
     * Cambia cuando el formulario se rellena con una compra existente. Va en las claves de
     * `rememberSaveable` de cada fila: sin él, los campos se inicializan vacíos en la primera
     * composición y NO se vuelven a inicializar cuando las líneas terminan de cargar, así que
     * editar una compra mostraría todas las cantidades en blanco.
     */
    formKey: String,
    onLineChanged: (PurchaseLine) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Insumo",
                        modifier = Modifier.weight(2.5f),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Precio / pres.",
                        modifier = Modifier.weight(1.5f),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.End
                    )
                    Text(
                        "Cantidad",
                        modifier = Modifier.weight(1.5f),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        "Subtotal",
                        modifier = Modifier.weight(1.2f),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.End
                    )
                }
            }
            HorizontalDivider()
            ingredients.forEachIndexed { index, ingredient ->
                val existingLine = draftLines.find { it.ingredientId == ingredient.id }
                IngredientTableRow(
                    ingredient = ingredient,
                    supplierId = supplierId,
                    existingLine = existingLine,
                    formKey = formKey,
                    onLineChanged = onLineChanged
                )
                if (index < ingredients.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun IngredientTableRow(
    ingredient: Ingredient,
    supplierId: String,
    existingLine: PurchaseLine?,
    formKey: String,
    onLineChanged: (PurchaseLine) -> Unit
) {
    val formats = remember(ingredient, supplierId) { ingredient.formatsForSupplier(supplierId) }
    var formatId by rememberSaveable(ingredient.id, formKey) {
        mutableStateOf(initialFormatId(existingLine, formats))
    }
    val selectedFormat = formats.firstOrNull { it.id == formatId } ?: formats.firstOrNull()

    val toBaseUnitFactor = ingredientPackageFactor(ingredient, selectedFormat)
    val originalPackageCost = selectedFormat?.packageCost ?: 0.0
    val unitLabel = selectedFormat?.description?.split(" ")?.firstOrNull()?.lowercase()
        ?: ingredient.effectiveBaseUnit

    var editingPrice by remember(ingredient.id, formKey) { mutableStateOf(false) }
    var packageCostStr by rememberSaveable(ingredient.id, formKey) {
        mutableStateOf(seedIngredientPrice(existingLine, selectedFormat))
    }
    var showQtyDialog by remember { mutableStateOf(false) }

    val currentPackageCost = packageCostStr.toDecimalOrNull() ?: originalPackageCost
    val currentQty = existingLine?.packagesReceived?.takeIf { it > 0 }
        ?: existingLine?.let { if (toBaseUnitFactor > 0) it.quantityReceived / toBaseUnitFactor else it.quantityReceived }
        ?: 0.0
    val lineTotal = currentQty * currentPackageCost
    val isSelected = existingLine != null && currentQty > 0

    fun buildLine(
        packages: Double,
        fmt: PurchaseFormat? = selectedFormat,
        priceStr: String = packageCostStr
    ): PurchaseLine = ingredientFormatLine(
        ingredient, fmt, packages, priceStr.toDecimalOrNull() ?: fmt?.packageCost ?: 0.0
    )

    Surface(color = if (isSelected) Color(0xFFFFF3DC) else MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Insumo
            Column(modifier = Modifier.weight(2.5f)) {
                Text(ingredient.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                InvoiceNameLine(
                    ingredient.purchaseFormats.supplierItemNamesFor(supplierId),
                    ingredient.name
                )
                IngredientFormatPicker(formats, selectedFormat) { next ->
                    val nextPrice = seedIngredientPrice(existingLine, next)
                    formatId = next.id
                    packageCostStr = nextPrice
                    if (existingLine != null) onLineChanged(buildLine(currentQty, next, nextPrice))
                }
            }

            // Precio
            if (editingPrice) {
                Row(
                    modifier = Modifier.weight(1.5f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedTextField(
                        value = packageCostStr,
                        // Se manda a la línea con cada tecla, como en la fila de teléfono. Antes
                        // solo el ✓ lo mandaba: el subtotal de la fila ya mostraba el precio
                        // nuevo pero el total y lo guardado seguían con el viejo (huevos en
                        // Bombero, 2 dic 2026: 4 medias cajas a Q160 en vez de Q155).
                        onValueChange = { raw ->
                            packageCostStr = raw
                            if (existingLine != null) onLineChanged(buildLine(currentQty, priceStr = raw))
                        },
                        prefix = { Text("Q", style = MaterialTheme.typography.labelSmall) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    IconButton(
                        onClick = {
                            editingPrice = false
                            if (existingLine != null) onLineChanged(buildLine(currentQty))
                        },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = "Listo",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.weight(1.5f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    // Igual que en teléfono: el precio que no es el de la última factura se ve
                    // distinto, para que quien captura confirme que no es un error de dedo.
                    val change = (currentPackageCost - originalPackageCost)
                        .takeIf { originalPackageCost > 0 && currentPackageCost > 0 && kotlin.math.abs(it) >= PRICE_CHANGE_EPSILON }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text(
                            text = if (currentPackageCost > 0) "Q ${currentPackageCost.fmt(2)}" else "—",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (change != null) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (change != null) BrandColors.Primary else Color.Unspecified,
                            textAlign = TextAlign.End
                        )
                        if (change != null) {
                            Text(
                                "antes Q ${originalPackageCost.fmt(2)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = BrandColors.MutedSlate
                            )
                            PriceChangeChip(change)
                        }
                    }
                    IconButton(
                        onClick = { editingPrice = true },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Editar precio",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }

            // Cantidad
            Box(modifier = Modifier.weight(1.5f), contentAlignment = Alignment.Center) {
                if (isSelected) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            "${formatPurchaseQty(currentQty)} $unitLabel",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(
                            onClick = { showQtyDialog = true },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Editar cantidad",
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                } else {
                    // Lleno y en el azul de la marca: en outline se leía como un borde vacío
                    // más de la tabla y no se entendía que ahí es donde se agrega el producto.
                    Button(
                        onClick = { showQtyDialog = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BrandColors.Primary,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Agregar", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Subtotal
            Text(
                text = if (lineTotal > 0) "Q ${lineTotal.fmt(2)}" else "—",
                modifier = Modifier.weight(1.2f),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (lineTotal > 0) FontWeight.SemiBold else FontWeight.Normal,
                color = if (lineTotal > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                textAlign = TextAlign.End
            )
        }
    }

    if (showQtyDialog) {
        QuantityInputDialog(
            ingredientName = ingredient.name,
            unitLabel = unitLabel,
            initialQty = if (currentQty > 0) formatPurchaseQty(currentQty) else "",
            onDismiss = { showQtyDialog = false },
            onConfirm = { qtyStr ->
                showQtyDialog = false
                onLineChanged(buildLine(qtyStr.toDecimalOrNull() ?: 0.0))
            }
        )
    }
}

@Composable
private fun QuantityInputDialog(
    ingredientName: String,
    unitLabel: String,
    initialQty: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    // Se abre con todo seleccionado para poder teclear encima sin borrar primero.
    var qty by remember {
        mutableStateOf(
            TextFieldValue(initialQty, selection = TextRange(0, initialQty.length))
        )
    }
    val focusRequester = remember { FocusRequester() }
    // El diálogo se abre para escribir un número y nada más: pedirle al usuario un toque
    // extra sobre el campo para que aparezca el teclado es un toque por cada producto de la
    // factura. El `runCatching` cubre la carrera de pedir foco antes de que el diálogo
    // termine de componerse.
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    fun confirmIfValid() {
        if (qty.text.toDecimalOrNull()?.let { it > 0 } == true) onConfirm(qty.text)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(ingredientName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
        },
        text = {
            OutlinedTextField(
                value = qty,
                onValueChange = { qty = it },
                label = { Text("Cantidad") },
                suffix = { Text(unitLabel, style = MaterialTheme.typography.labelSmall) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { confirmIfValid() }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
            )
        },
        confirmButton = {
            Button(
                onClick = { confirmIfValid() },
                enabled = qty.text.toDecimalOrNull()?.let { it > 0 } == true
            ) { Text("Confirmar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

// ── Pantalla de revisión (móvil) ─────────────────────────────────────────────

@Composable
private fun PurchaseReviewContent(
    branch: Branch,
    supplierName: String,
    invoiceNumber: String,
    notes: String,
    purchaseStatus: String,
    draftLines: List<PurchaseLine>,
    isLoading: Boolean,
    onBack: () -> Unit,
    onConfirm: () -> Unit
) {
    // `purchaseTotal()` es la misma fórmula del encabezado y del script de backfill. La
    // versión anterior filtraba por `packageCost > 0`, así que las líneas de reventa
    // —que se costean por unidad— sumaban cero en la revisión.
    val grandTotal = draftLines.purchaseTotal()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Encabezado del pedido
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReviewDetailRow("Sucursal", branch.name)
                ReviewDetailRow("Proveedor", supplierName)
                if (invoiceNumber.isNotBlank()) ReviewDetailRow("Nº Factura", invoiceNumber)
                ReviewDetailRow("Estado", PurchaseStatus.label(purchaseStatus))
            }
        }

        // Lista de insumos
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "ÍTEMS A RECIBIR",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(
                            "${draftLines.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text("Insumo", modifier = Modifier.weight(2f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    Text("Cant.", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, textAlign = TextAlign.End)
                    Text("Total", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, textAlign = TextAlign.End)
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                draftLines.forEachIndexed { index, line ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(2f)) {
                            Text(line.ingredientName.ifEmpty { line.productName }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            if (line.packageDescription.isNotEmpty() || line.brand.isNotEmpty()) {
                                Text(listOf(line.brand, line.packageDescription).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        val qtyText = if (line.packagesReceived > 0 && line.packageDescription.isNotEmpty()) {
                            val u = line.packageDescription.split(" ").firstOrNull()?.lowercase() ?: ""
                            "${formatPurchaseQty(line.packagesReceived)} $u"
                        } else {
                            "${formatPurchaseQty(line.quantityReceived)} ${line.ingredientUnit}"
                        }
                        Text(
                            qtyText,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.End
                        )
                        val lineTotal = if (line.packageCost > 0) line.packageCost * line.packagesReceived.coerceAtLeast(1.0) else 0.0
                        Text(
                            if (lineTotal > 0) "Q ${lineTotal.fmt(2)}" else "—",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (lineTotal > 0) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (lineTotal > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            textAlign = TextAlign.End
                        )
                    }
                    if (index < draftLines.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }

        // Total
        if (grandTotal > 0) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("TOTAL", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Q ${grandTotal.fmt(2)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Observaciones
        if (notes.isNotBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("OBSERVACIONES", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(notes, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                Text("Editar")
            }
            Button(
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                enabled = !isLoading
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Guardar compra", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun ReviewDetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.width(90.dp)
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

// ── Sub-composables ───────────────────────────────────────────────────────────

/**
 * Cómo viene el renglón en la factura de este proveedor, debajo del nombre del catálogo: los
 * dos nombres a la vista, así se encuentra leyendo cualquiera de los dos. Se omite si es igual
 * al nombre del catálogo — repetirlo es ruido.
 */
@Composable
private fun InvoiceNameLine(invoiceNames: List<String>, catalogName: String) {
    val shown = invoiceNames.filterNot { it.equals(catalogName, ignoreCase = true) }
    if (shown.isEmpty()) return
    Text(
        text = shown.joinToString(" / "),
        style = MaterialTheme.typography.labelSmall,
        fontStyle = FontStyle.Italic,
        color = BrandColors.Primary,
        maxLines = 2
    )
}

@Composable
private fun StepHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun InfoCard(text: String) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(18.dp).padding(top = 1.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun SelectedItem(label: String, onClear: (() -> Unit)?) {
    FilterChip(
        selected = true,
        onClick = {},
        label = { Text(label) },
        trailingIcon = if (onClear != null) ({
            IconButton(onClick = onClear, modifier = Modifier.size(18.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Limpiar", modifier = Modifier.size(16.dp))
            }
        }) else null
    )
}

@Composable
private fun BranchSelector(branches: List<Branch>, onSelect: (Branch) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        branches.forEach { branch ->
            Card(
                onClick = { onSelect(branch) },
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                ListItem(
                    headlineContent = { Text(branch.name, fontWeight = FontWeight.Medium) },
                    supportingContent = if (branch.location.isNotEmpty()) ({ Text(branch.location) }) else null,
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface)
                )
            }
        }
    }
}

@Composable
private fun IngredientPurchaseRow(
    ingredient: Ingredient,
    supplierId: String,
    existingLine: PurchaseLine?,
    formKey: String,
    onLineChanged: (PurchaseLine) -> Unit
) {
    val formats = remember(ingredient, supplierId) { ingredient.formatsForSupplier(supplierId) }
    var formatId by rememberSaveable(ingredient.id, formKey) {
        mutableStateOf(initialFormatId(existingLine, formats))
    }
    val selectedFormat = formats.firstOrNull { it.id == formatId } ?: formats.firstOrNull()

    val toBaseUnitFactor = ingredientPackageFactor(ingredient, selectedFormat)
    val originalPackageCost = selectedFormat?.packageCost ?: 0.0

    var qty by rememberSaveable(ingredient.id, formKey) {
        mutableStateOf(
            existingLine?.let {
                val displayed = if (it.packagesReceived > 0) it.packagesReceived
                               else if (toBaseUnitFactor > 0) it.quantityReceived / toBaseUnitFactor
                               else it.quantityReceived
                if (displayed > 0) displayed.fmt(2).trimEnd('0').trimEnd('.') else ""
            } ?: ""
        )
    }

    var editingPrice by remember(ingredient.id, formKey) { mutableStateOf(false) }
    var packageCostStr by rememberSaveable(ingredient.id, formKey) {
        mutableStateOf(seedIngredientPrice(existingLine, selectedFormat))
    }

    val currentPackageCost = packageCostStr.toDecimalOrNull() ?: originalPackageCost
    val currentQty = qty.toDecimalOrNull() ?: 0.0
    val lineTotal = currentQty * currentPackageCost
    val priceChanged = currentPackageCost > 0 && currentPackageCost != originalPackageCost

    // Lee `qty`/`packageCostStr` en el momento de llamarse, no al componer: se llama desde
    // el mismo onValueChange que acaba de asignarlos.
    fun buildLine(fmt: PurchaseFormat? = selectedFormat): PurchaseLine = ingredientFormatLine(
        ingredient, fmt, qty.toDecimalOrNull() ?: 0.0,
        packageCostStr.toDecimalOrNull() ?: fmt?.packageCost ?: 0.0
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (existingLine != null) Color(0xFFFFF3DC) else MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(ingredient.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    InvoiceNameLine(
                        ingredient.purchaseFormats.supplierItemNamesFor(supplierId),
                        ingredient.name
                    )
                    IngredientFormatPicker(formats, selectedFormat) { next ->
                        formatId = next.id
                        packageCostStr = seedIngredientPrice(existingLine, next)
                        if (existingLine != null) onLineChanged(buildLine(next))
                    }
                }
                OutlinedTextField(
                    value = qty,
                    onValueChange = { raw -> qty = raw; onLineChanged(buildLine()) },
                    label = { Text("Cantidad") },
                    suffix = { Text(
                        selectedFormat?.description?.split(" ")?.firstOrNull()?.lowercase()
                            ?: ingredient.effectiveBaseUnit,
                        style = MaterialTheme.typography.labelSmall
                    ) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.width(115.dp)
                )
            }

            if (selectedFormat != null || originalPackageCost > 0 || currentQty > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (editingPrice) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = packageCostStr,
                            onValueChange = { raw -> packageCostStr = raw; onLineChanged(buildLine()) },
                            label = { Text("Precio / presentación (Q)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { editingPrice = false }) {
                            Icon(Icons.Default.Check, contentDescription = "Listo", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (currentPackageCost > 0)
                                    "Q ${currentPackageCost.fmt(2)} / ${selectedFormat?.label ?: "paquete"}"
                                else "Sin precio",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (priceChanged) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                fontWeight = if (priceChanged) FontWeight.SemiBold else FontWeight.Normal
                            )
                            if (priceChanged) {
                                Text(
                                    text = "Antes: Q ${originalPackageCost.fmt(2)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                                if (originalPackageCost > 0 &&
                                    kotlin.math.abs(currentPackageCost - originalPackageCost) >= PRICE_CHANGE_EPSILON
                                ) {
                                    PriceChangeChip(currentPackageCost - originalPackageCost)
                                }
                            }
                        }
                        if (currentQty > 0 && currentPackageCost > 0) {
                            Text(
                                text = "Q ${lineTotal.fmt(2)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        IconButton(
                            onClick = { editingPrice = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Editar precio",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── Presentación de un insumo en la factura ──────────────────────────────────

/**
 * Al reabrir una compra manda la presentación de la línea, no la predeterminada de hoy: si no,
 * corregir la factura cambiaría la marca que se compró. Un formatId que ya no existe (se borró
 * la presentación) cae a la primera, igual que antes de que hubiera selector.
 */
private fun initialFormatId(existingLine: PurchaseLine?, formats: List<PurchaseFormat>): String =
    existingLine?.formatId?.takeIf { id -> formats.any { it.id == id } }
        ?: formats.firstOrNull()?.id.orEmpty()

/**
 * Precio con que arranca la fila. El de la línea solo si es de ESTA presentación: una compra
 * vieja pudo registrarse a un precio distinto del que hoy tiene el formato, y reabrirla
 * mostrando el del catálogo se lo cambiaría en silencio al guardar — pero el precio de una
 * marca no sirve para otra.
 */
private fun seedIngredientPrice(existingLine: PurchaseLine?, fmt: PurchaseFormat?): String {
    val fromLine = existingLine?.takeIf { it.formatId == fmt?.id.orEmpty() }?.packageCost
    val seed = fromLine?.takeIf { it > 0 } ?: fmt?.packageCost ?: 0.0
    return if (seed > 0) seed.fmt(2) else ""
}

/** Cuántas unidades base trae un empaque de [fmt] (sin presentación: la unidad mayor). */
private fun ingredientPackageFactor(ingredient: Ingredient, fmt: PurchaseFormat?): Double =
    if (fmt != null) convertUnits(fmt.unitsPerPackage, fmt.unit, ingredient.effectiveBaseUnit)
    else convertUnits(1.0, largestUnit(ingredient.allowedUnits), ingredient.effectiveBaseUnit)

/** La línea que ya hay en el borrador para el ítem de [hit] (por producto o por insumo). */
private fun existingLineFor(lines: List<PurchaseLine>, hit: BarcodeHit): PurchaseLine? = when {
    hit.product != null -> lines.firstOrNull { it.productId == hit.product.id }
    hit.ingredient != null -> lines.firstOrNull { it.productId.isEmpty() && it.ingredientId == hit.ingredient.id }
    else -> null
}

/**
 * La línea de un código escaneado, con las MISMAS fórmulas que las filas del catálogo
 * ([ingredientFormatLine] y `resalePurchaseLine`): escanear y teclear tienen que dar la misma
 * factura, el mismo Kardex y el mismo precio de presentación.
 */
private fun scannedLine(
    hit: BarcodeHit,
    format: PurchaseFormat?,
    packages: Double,
    packageCost: Double,
    linkedIngredient: Ingredient?
): PurchaseLine? = when {
    hit.ingredient != null -> ingredientFormatLine(hit.ingredient, format, packages, packageCost)
    hit.product != null -> resalePurchaseLine(hit.product, format, packages, packageCost, linkedIngredient)
    else -> null
}

/** La línea de insumo para [packages] empaques de [fmt]. Única fórmula de las dos filas. */
private fun ingredientFormatLine(
    ingredient: Ingredient,
    fmt: PurchaseFormat?,
    packages: Double,
    packageCost: Double
): PurchaseLine = PurchaseLine(
    // Sin esto TODO suministro capturado desde el catálogo entraba como materia
    // prima y su gasto del mes nunca se generaba. Ver `ingredientPurchaseLineKind`.
    lineKind = ingredientPurchaseLineKind(ingredient),
    ingredientId = ingredient.id,
    ingredientName = ingredient.name,
    ingredientUnit = ingredient.effectiveBaseUnit,
    quantityReceived = packages * ingredientPackageFactor(ingredient, fmt),
    packagesReceived = if (fmt != null) packages else 0.0,
    packageDescription = fmt?.description ?: largestUnit(ingredient.allowedUnits),
    unitCost = if (fmt != null && fmt.unitsPerPackage > 0) packageCost / fmt.unitsPerPackage else 0.0,
    packageCost = packageCost,
    formatId = fmt?.id ?: "",
    brand = fmt?.brand.orEmpty()
)

/**
 * Con una sola presentación es solo un texto, como siempre. Con varias del mismo proveedor
 * (dos marcas, dos tamaños) son chips con su precio: antes la fila tomaba la predeterminada y
 * las demás no había cómo escogerlas en la factura.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IngredientFormatPicker(
    formats: List<PurchaseFormat>,
    selected: PurchaseFormat?,
    onSelect: (PurchaseFormat) -> Unit
) {
    if (formats.size <= 1) {
        if (selected != null) {
            Text(
                selected.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        formats.forEach { fmt ->
            FilterChip(
                selected = fmt.id == selected?.id,
                onClick = { if (fmt.id != selected?.id) onSelect(fmt) },
                label = {
                    Text(
                        if (fmt.packageCost > 0) "${fmt.label} · Q ${fmt.packageCost.fmt(2)}" else fmt.label,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            )
        }
    }
}

// ── Fila de producto de reventa ──────────────────────────────────────────────

/**
 * Una fila por producto del proveedor. Lo tecleado son EMPAQUES de la presentación elegida
 * —"2 cajas"— y la fila dice en cuántas unidades se convierten, porque ése es el número que
 * entra al inventario de tienda y el que alguien va a contar después en el estante.
 *
 * "Por unidad" siempre se ofrece además de las presentaciones: el repartidor a veces deja seis
 * latas sueltas, y obligar a expresarlas como "0.25 cajas" mete un redondeo en el costo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResaleProductRow(
    product: Product,
    supplierId: String,
    existingLine: PurchaseLine?,
    /**
     * Insumo del que este producto vende, si vende de uno (la leche). Con él la línea se
     * redirige a su inventario en vez de crear un stock de tienda que nadie descuenta.
     */
    linkedIngredient: Ingredient?,
    formKey: String,
    onLineChanged: (PurchaseLine) -> Unit,
    onDefineFormat: () -> Unit
) {
    val formats = remember(product, supplierId) { product.formatsForSupplier(supplierId) }
    val saleUnit = product.unit.ifBlank { "unidad" }

    // Presentación elegida. Al reabrir una compra manda la de la línea (vacía = se compró por
    // unidad), no la predeterminada de hoy: si no, corregir la factura cambiaría cajas por latas.
    var formatId by rememberSaveable(product.id, formKey) {
        mutableStateOf(existingLine?.formatId ?: formats.firstOrNull()?.id.orEmpty())
    }
    // Una presentación agregada desde el diálogo llega después de la primera composición: si
    // la fila todavía no tiene nada anotado, pasa a usarla en vez de quedarse "por unidad".
    LaunchedEffect(formats.firstOrNull()?.id) {
        if (existingLine == null && formatId.isEmpty() && formats.isNotEmpty()) {
            formatId = formats.first().id
        }
    }
    val format = formats.firstOrNull { it.id == formatId }

    fun seedPrice(fmt: PurchaseFormat?): String {
        val fromLine = existingLine?.takeIf { it.formatId == fmt?.id.orEmpty() }?.packageCost
        val seed = fromLine?.takeIf { it > 0 }
            ?: fmt?.packageCost?.takeIf { it > 0 }
            ?: if (fmt == null) product.purchaseCost ?: 0.0 else 0.0
        return if (seed > 0) seed.fmt(2) else ""
    }

    var qty by rememberSaveable(product.id, formKey) {
        mutableStateOf(
            existingLine?.let { it.packagesReceived.takeIf { p -> p > 0 } ?: it.quantityReceived }
                ?.takeIf { it > 0 }?.let { formatPurchaseQty(it) } ?: ""
        )
    }
    var priceStr by rememberSaveable(product.id, formKey, format?.id) { mutableStateOf(seedPrice(format)) }

    val currentQty = qty.toDecimalOrNull() ?: 0.0
    val currentPrice = priceStr.toDecimalOrNull() ?: 0.0
    val preview = resalePurchaseLine(product, format, currentQty, currentPrice, linkedIngredient)
    // Lo que se cuenta del otro lado: unidades de tienda, o unidades base del insumo cuando
    // la línea va redirigida ("= 24 lt al inventario de Leche").
    val stockUnit = if (preview.isRedirectedToIngredient)
        preview.ingredientUnit.ifEmpty { "unidad" } else saleUnit
    val isSelected = currentQty > 0
    val packageWord = format?.description?.split(" ")?.firstOrNull()?.lowercase() ?: saleUnit

    fun emit(fmt: PurchaseFormat? = format, price: String = priceStr) = onLineChanged(
        resalePurchaseLine(
            product, fmt,
            qty.toDecimalOrNull() ?: 0.0,
            price.toDecimalOrNull() ?: 0.0,
            linkedIngredient
        )
    )

    var zoomedImage by remember { mutableStateOf<String?>(null) }
    zoomedImage?.let { url ->
        ZoomableImageDialog(imageUrl = url, title = product.name, onDismiss = { zoomedImage = null })
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) BrandColors.AccentSoft else MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // La foto es lo que evita agarrar el renglón equivocado entre tres presentaciones
                // de la misma marca. Solo reventa: el insumo no guarda imagen.
                //
                // Se toca para verla en grande: en 48dp se distingue el color del empaque pero
                // no el sabor ni el tamaño, que es justo lo que se está tratando de confirmar.
                // Misma solución que la foto del pedido especial y la de la factura.
                product.imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    ProductImage(
                        imageUrl = url,
                        contentDescription = product.name,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { zoomedImage = url }
                    )
                }
                // El nombre se lleva TODO el ancho que deja la foto. La cantidad vivía acá con
                // 130dp fijos y en un teléfono le comía la mitad al renglón, que es justo lo
                // que hay que leer para saber si esta fila es la de la factura: el nombre del
                // catálogo, cómo lo factura el proveedor y en qué presentación viene.
                Column(modifier = Modifier.weight(1f)) {
                    Text(product.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    InvoiceNameLine(
                        product.purchaseFormats.supplierItemNamesFor(supplierId),
                        product.name
                    )
                    Text(
                        text = format?.description ?: "Por $saleUnit",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Cantidad y precio juntos: son los dos números que se copian del mismo renglón
            // del papel, y uno al lado del otro se teclean sin cambiar de zona de la pantalla.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = qty,
                    onValueChange = { raw ->
                        qty = raw.filter { it.isDigit() || it == '.' || it == ',' }
                        emit()
                    },
                    label = { Text("Cantidad") },
                    suffix = { Text(packageWord, style = MaterialTheme.typography.labelSmall) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = priceStr,
                    onValueChange = { raw ->
                        priceStr = raw.filter { it.isDigit() || it == '.' || it == ',' }
                        emit()
                    },
                    label = {
                        Text(
                            if (format != null) "Precio por $packageWord" else "Costo por $saleUnit",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    prefix = { Text("Q ") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            // Los chips y el subtotal comparten renglón: las presentaciones de un producto son
            // dos o tres y no llegan a la mitad del ancho, así que el renglón aparte que tenía
            // el total era altura regalada — y en un teléfono la altura de la tarjeta decide
            // cuántos productos se ven de un vistazo.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (formats.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            // El chip dice cuántas trae: "vasito" con 3 adentro metió 6 yogures
                            // por 2 vasitos (Dos Pinos, 1 dic 2026) y solo el nombre no lo delata.
                            (formats.map { f ->
                                f.id to if (f.unitsPerPackage != 1.0)
                                    "${f.description} ×${formatPurchaseQty(f.unitsPerPackage)}" else f.description
                            } + ("" to "Por $saleUnit")).forEach { (id, label) ->
                                FilterChip(
                                    selected = formatId == id,
                                    onClick = {
                                        if (formatId != id) {
                                            val next = formats.firstOrNull { it.id == id }
                                            // El precio es de la presentación: el de la caja no
                                            // sirve como precio de una lata.
                                            val nextPrice = seedPrice(next)
                                            formatId = id
                                            priceStr = nextPrice
                                            if (currentQty > 0) emit(next, nextPrice)
                                        }
                                    },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    } else {
                        TextButton(
                            onClick = onDefineFormat,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "¿Te lo traen en caja o fardo? Definí la presentación",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
                if (preview.lineTotal > 0) {
                    Text(
                        text = "Q ${preview.lineTotal.fmt(2)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }


            // La conversión a la vista: es lo que evita anotar 24 cajas cuando llegaron 24 latas.
            if (format != null && currentQty > 0) {
                Text(
                    text = buildString {
                        append("= ${formatPurchaseQty(preview.quantityReceived)} $stockUnit al inventario")
                        if (preview.unitCost > 0) append(" · Q ${preview.unitCost.fmt(2)} c/u")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = BrandColors.Primary
                )
            }
            // Se dice SIEMPRE, no solo al teclear: quien captura eligió este renglón creyendo
            // que surtía la tienda, y el conteo del estante no va a cuadrar con lo que
            // pasó de verdad si nadie se lo avisa acá.
            if (preview.isRedirectedToIngredient) {
                Text(
                    "Entra al inventario de ${preview.ingredientName} (insumo): este producto " +
                        "vende de ese stock, no de uno propio.",
                    style = MaterialTheme.typography.labelSmall,
                    color = BrandColors.Primary
                )
            }
            if (format != null && currentPrice > 0 && format.packageCost > 0 &&
                kotlin.math.abs(currentPrice - format.packageCost) > 0.001
            ) {
                Text(
                    "Antes: Q ${format.packageCost.fmt(2)} — se actualiza al guardar",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}


/**
 * "Repartir por línea": cada suministro o servicio de la factura con su propio dueño. Cerrado,
 * toda la factura va a lo elegido arriba; abierto, cada línea arranca con eso y se cambia sola.
 */
@Composable
private fun PerLineCostCenters(
    lines: List<PurchaseLine>,
    open: Boolean,
    onToggle: (Boolean) -> Unit,
    overrides: Map<String, String>,
    fallback: String?,
    branchLabel: String,
    splitsStore: Boolean,
    hasPacheria: Boolean,
    hasRestaurant: Boolean,
    onSelect: (key: String, costCenter: String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "¿Alguna línea es de otro lado?",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Switch(checked = open, onCheckedChange = onToggle)
        }
        if (open) {
            lines.forEach { line ->
                val key = line.draftKey()
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Column(Modifier.fillMaxWidth().padding(8.dp)) {
                        CostCenterPicker(
                            selected = overrides[key] ?: fallback,
                            branchLabel = branchLabel,
                            splitsStore = splitsStore,
                            hasPacheria = hasPacheria,
                            hasRestaurant = hasRestaurant,
                            onSelect = { onSelect(key, it) },
                            label = line.itemName.ifEmpty { "Línea" } + " · Q ${line.lineTotal.fmt(2)}"
                        )
                    }
                }
            }
        }
    }
}
