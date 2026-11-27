package com.bakery.erp.presentation.transfers

import com.bakery.erp.util.toDecimalOrNull
import com.bakery.erp.ui.BrandTopAppBar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.BranchCapability
import com.bakery.erp.model.DISPATCH_TRIP_FIRST
import com.bakery.erp.model.DISPATCH_TRIP_SECOND
import com.bakery.erp.model.Ingredient
import com.bakery.erp.model.Product
import com.bakery.erp.model.StockTransfer
import com.bakery.erp.model.StockTransferItemKind
import com.bakery.erp.model.StockTransferLine
import com.bakery.erp.model.canAccessBranch
import com.bakery.erp.model.costPerStockUnit
import com.bakery.erp.model.looseToBaseUnitOrNull
import com.bakery.erp.model.looseUnitOptions
import com.bakery.erp.model.packagesToBaseUnitOrNull
import com.bakery.erp.model.PackOption
import com.bakery.erp.model.packCountsOf
import com.bakery.erp.model.packTotalUnits
import com.bakery.erp.model.packsLabel
import com.bakery.erp.model.tripTitle
import com.bakery.erp.ui.PackStepperEditor
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.presentation.ingredients.IngredientPickerDialog
import com.bakery.erp.presentation.pos.ProductPickerDialog
import com.bakery.erp.ui.AdaptiveBottomBar
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtTrim

/** Insumo pedido: cantidad en una presentación ([formatId]) o suelta en [looseUnit]. */
private data class RequestedIngredient(
    val id: String,
    val text: String = "",
    val formatId: String = "",
    val looseUnit: String = ""
)

/**
 * Pedir a otra sucursal lo que se hace para existencia (pan molde, rosca, pan tostado) o un insumo
 * que se le acabó (levadura, azúcar) para un día y un viaje del camión. No mueve stock: quien lo tiene lo envía cuando lo prepara. Ver "Pedido de
 * la sucursal" en `model/StockTransfer.kt`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockTransferRequestFormScreen(
    onNavigateBack: () -> Unit,
    onSent: (transferId: String) -> Unit,
    authViewModel: AuthViewModel,
    viewModel: StockTransferViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val authState by authViewModel.uiState.collectAsState()
    val user = authState.user
    val companyId = user?.orgId.orEmpty()
    val snackbar = remember { SnackbarHostState() }

    val mine = remember(state.branches, user?.id) { state.branches.filter { user?.canAccessBranch(it.id) == true } }
    var destinationId by rememberSaveable { mutableStateOf("") }
    var originId by rememberSaveable { mutableStateOf("") }
    var dayOffset by rememberSaveable { mutableStateOf(1) }
    var trip by rememberSaveable { mutableStateOf(DISPATCH_TRIP_FIRST) }
    var note by rememberSaveable { mutableStateOf("") }
    /** productId → cantidad escrita. */
    var quantities by remember { mutableStateOf(mapOf<String, String>()) }
    /**
     * productId → bolsas / cajitas pedidas (24 nov 2026): lo que tiene presentaciones se pide
     * así, no en unidades. Se guarda la suma en unidades y la etiqueta ("2 cajita x13").
     */
    var packCounts by remember { mutableStateOf(mapOf<String, Map<String, Int>>()) }
    /** Productos agregados a mano (fuera de lo que la sucursal guarda para existencia). */
    var extraIds by remember { mutableStateOf(listOf<String>()) }
    var picking by remember { mutableStateOf(false) }
    /** Insumos pedidos (19 nov: Calvario no podía pedirle levadura a Bombero, solo productos). */
    var ingredientLines by remember { mutableStateOf(listOf<RequestedIngredient>()) }
    var pickingIngredient by remember { mutableStateOf(false) }

    LaunchedEffect(companyId) { if (companyId.isNotEmpty()) viewModel.loadBranches(companyId) }
    LaunchedEffect(mine) { if (destinationId.isEmpty() && mine.size == 1) destinationId = mine.first().id }
    LaunchedEffect(companyId, originId) { if (companyId.isNotEmpty()) viewModel.prepareForm(companyId, originId) }
    LaunchedEffect(state.sentId) { state.sentId?.let { viewModel.consumeSentId(); onSent(it) } }
    LaunchedEffect(state.error) { state.error?.let { viewModel.clearError(); snackbar.showSnackbar(it) } }

    // Las plantas primero: casi siempre se le pide a quien hornea.
    val origins = remember(state.branches, destinationId) {
        state.branches.filter { it.id != destinationId }
            .sortedWith(compareByDescending<com.bakery.erp.model.Branch> { it.capabilities.contains(BranchCapability.CAN_PRODUCE) }.thenBy { it.name })
    }
    val origin = state.branches.firstOrNull { it.id == originId }
    val destination = state.branches.firstOrNull { it.id == destinationId }
    val productsById = remember(state.products) { state.products.associateBy { it.id } }
    // Lo que ese origen guarda para existencia sale de una vez, sin buscarlo.
    val keptHere = remember(origin, state.products) {
        val assigned = origin?.assignedProductIds.orEmpty().toSet()
        state.products.filter { it.isMadeForStock && it.id in assigned }
    }
    val shown = keptHere + extraIds.mapNotNull { id -> productsById[id] }.filter { it !in keptHere }

    fun packsOf(id: String) = packCountsOf(state.packOptions[id].orEmpty(), packCounts[id].orEmpty())
    fun parsed(id: String): Double? =
        if (state.packOptions[id].orEmpty().isNotEmpty()) packTotalUnits(packsOf(id)).takeIf { it > 0.0 }
        else quantities[id]?.toDecimalOrNull()?.takeIf { it > 0.0 }
    val ingredientsById = remember(state.ingredients) { state.ingredients.associateBy { it.id } }
    /** Cantidad del insumo en la unidad de su stock; null si no se escribió o no se puede convertir. */
    fun ingredientBase(r: RequestedIngredient): Double? {
        val q = r.text.toDecimalOrNull()?.takeIf { it > 0.0 } ?: return null
        val ing = ingredientsById[r.id] ?: return null
        val fmt = ing.purchaseFormats.firstOrNull { it.id == r.formatId }
        return if (fmt != null) packagesToBaseUnitOrNull(q, fmt, ing) else looseToBaseUnitOrNull(q, r.looseUnit, ing)
    }

    fun buildDraft() = StockTransfer(
        originBranchId = originId,
        originBranchName = origin?.name.orEmpty(),
        destinationBranchId = destinationId,
        destinationBranchName = destination?.name.orEmpty(),
        note = note,
        trip = trip,
        forDate = startOfDayMillis(plusDays = dayOffset),
        lines = shown.mapNotNull { p ->
            val q = parsed(p.id) ?: return@mapNotNull null
            val packs = packsOf(p.id)
            StockTransferLine(
                kind = StockTransferItemKind.PRODUCT, itemId = p.id, itemName = p.name,
                unit = p.unit.ifBlank { "u" }, requestedQuantity = q, unitCost = p.purchaseCost ?: 0.0,
                requestedPacks = packs, displayQuantity = packsLabel(packs)
            )
        } + ingredientLines.mapNotNull { r ->
            val ing = ingredientsById[r.id] ?: return@mapNotNull null
            val q = ingredientBase(r) ?: return@mapNotNull null
            val fmt = ing.purchaseFormats.firstOrNull { it.id == r.formatId }
            StockTransferLine(
                kind = StockTransferItemKind.INGREDIENT, itemId = ing.id, itemName = ing.name,
                unit = ing.effectiveBaseUnit, requestedQuantity = q,
                // Cómo lo pidió ("2 Bolsa 1 lb"); si quien manda cambia la cantidad, se borra.
                displayQuantity = "${r.text.trim()} ${fmt?.description ?: r.looseUnit}",
                unitCost = ing.costPerStockUnit()
            )
        }
    )

    val canRequest = destinationId.isNotEmpty() && originId.isNotEmpty() &&
        (shown.any { parsed(it.id) != null } || ingredientLines.any { ingredientBase(it) != null }) &&
        // Una cantidad escrita que no se puede convertir no se manda a medias.
        ingredientLines.none { it.text.isNotBlank() && ingredientBase(it) == null } && !state.isBusy

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                BrandTopAppBar(
                    title = { Text("Nueva solicitud", fontWeight = FontWeight.SemiBold) },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = BrandColors.Primary,
                        titleContentColor = BrandColors.Ivory,
                        navigationIconContentColor = BrandColors.Ivory
                    )
                )
            },
            bottomBar = {
                Surface(color = BrandColors.Ivory, shadowElevation = 8.dp) {
                    AdaptiveBottomBar {
                        Button(
                            onClick = { user?.let { viewModel.request(companyId, buildDraft(), it) } },
                            enabled = canRequest,
                            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
                        ) {
                            Text(if (origin != null) "Pedir a ${origin.name}" else "Pedir", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = BrandColors.Ivory
        ) { padding ->
            AdaptiveContainer(modifier = Modifier.padding(padding)) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (mine.size > 1) {
                                Label("Es para")
                                ChipRow {
                                    mine.forEach { b ->
                                        BranchChip(b.name, selected = destinationId == b.id) {
                                            destinationId = b.id
                                            if (originId == b.id) originId = ""
                                        }
                                    }
                                }
                            }
                            Label("Se lo pides a")
                            ChipRow {
                                origins.forEach { b ->
                                    BranchChip(b.name, selected = originId == b.id) {
                                        if (originId != b.id) {
                                            originId = b.id; quantities = emptyMap(); packCounts = emptyMap(); extraIds = emptyList(); ingredientLines = emptyList()
                                        }
                                    }
                                }
                            }
                            Label("¿Cuándo lo necesitas?")
                            // Toda la semana: hoy y los 6 días siguientes.
                            ChipRow {
                                (0 until REQUEST_DAYS_AHEAD).forEach { d ->
                                    BranchChip(requestDayChipLabel(d), selected = dayOffset == d) { dayOffset = d }
                                }
                            }
                            ChipRow {
                                listOf(DISPATCH_TRIP_FIRST, DISPATCH_TRIP_SECOND).forEach { t ->
                                    BranchChip(tripTitle(t), selected = trip == t) { trip = t }
                                }
                            }
                        }
                    }
                    if (originId.isEmpty()) item {
                        Text("Elige a qué sucursal se lo pides.", color = BrandColors.MutedSlate, modifier = Modifier.padding(vertical = 12.dp))
                    } else {
                        if (keptHere.isEmpty() && extraIds.isEmpty() && ingredientLines.isEmpty()) item {
                            Text(
                                "${origin?.name} no tiene productos marcados \"Se hace para existencia\". " +
                                    "Puedes agregar cualquier producto o insumo con los botones de abajo.",
                                color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                            )
                        }
                        items(shown, key = { it.id }) { p ->
                            RequestLine(
                                product = p,
                                available = state.originProductStock[p.id]?.currentStock ?: 0.0,
                                originName = origin?.name.orEmpty(),
                                text = quantities[p.id].orEmpty(),
                                packOptions = state.packOptions[p.id].orEmpty(),
                                packCounts = packCounts[p.id].orEmpty(),
                                onPacks = { c -> packCounts = packCounts + (p.id to c) },
                                removable = p.id in extraIds,
                                onChange = { v -> quantities = quantities + (p.id to v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(7)) },
                                onRemove = { extraIds = extraIds - p.id; quantities = quantities - p.id; packCounts = packCounts - p.id }
                            )
                        }
                        items(ingredientLines, key = { "ing_" + it.id }) { r ->
                            val ing = ingredientsById[r.id]
                            if (ing != null) IngredientRequestLine(
                                ingredient = ing,
                                line = r,
                                available = state.originIngredientStock[r.id] ?: 0.0,
                                baseQuantity = ingredientBase(r),
                                originName = origin?.name.orEmpty(),
                                onChange = { u -> ingredientLines = ingredientLines.map { if (it.id == u.id) u else it } },
                                onRemove = { ingredientLines = ingredientLines.filter { it.id != r.id } }
                            )
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { picking = true }) {
                                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Otro producto")
                                }
                                OutlinedButton(onClick = { pickingIngredient = true }) {
                                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Insumo")
                                }
                            }
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it.take(300) },
                            label = { Text("Nota (opcional)") },
                            placeholder = { Text("Ej.: el tostado en bolsa grande") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item { Spacer(Modifier.padding(12.dp)) }
                }
            }
        }
        LoadingOverlay(visible = state.isBusy || state.isFormLoading, message = if (state.isBusy) "Enviando pedido…" else "Cargando…")
    }

    if (picking) {
        val taken = shown.map { it.id }.toSet()
        ProductPickerDialog(
            title = "¿Qué más pides?",
            products = state.products.filter { it.id !in taken }
                .sortedByDescending { (state.originProductStock[it.id]?.currentStock ?: 0.0) > 0.0 },
            stockOf = { id -> state.originProductStock[id]?.currentStock ?: 0.0 },
            showSearch = true,
            onDismiss = { picking = false },
            onSelect = { p: Product -> extraIds = extraIds + p.id; picking = false }
        )
    }
    if (pickingIngredient) {
        IngredientPickerDialog(
            ingredients = state.ingredients,
            alreadyAddedIds = ingredientLines.map { it.id }.toSet(),
            title = "¿Qué insumo pides?",
            onDismiss = { pickingIngredient = false },
            onPick = { ing: Ingredient ->
                val fmt = ing.purchaseFormats.firstOrNull { it.isDefault } ?: ing.purchaseFormats.firstOrNull()
                ingredientLines = ingredientLines + RequestedIngredient(ing.id, formatId = fmt?.id.orEmpty(), looseUnit = ing.effectiveBaseUnit)
                pickingIngredient = false
            }
        )
    }
}

@Composable
private fun IngredientRequestLine(
    ingredient: Ingredient,
    line: RequestedIngredient,
    available: Double,
    baseQuantity: Double?,
    originName: String,
    onChange: (RequestedIngredient) -> Unit,
    onRemove: () -> Unit
) {
    val stockUnit = ingredient.effectiveBaseUnit
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(ingredient.name, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                    Text(
                        "Insumo · hay ${available.fmtTrim()} $stockUnit en $originName",
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                    )
                }
                IconButton(onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "Quitar") }
            }
            ChipRow {
                ingredient.purchaseFormats.forEach { f ->
                    BranchChip(f.description, selected = line.formatId == f.id) { onChange(line.copy(formatId = f.id)) }
                }
                ingredient.looseUnitOptions().forEach { u ->
                    BranchChip(u, selected = line.formatId.isEmpty() && line.looseUnit == u) {
                        onChange(line.copy(formatId = "", looseUnit = u))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = line.text,
                    onValueChange = { v -> onChange(line.copy(text = v.filter { it.isDigit() || it == '.' || it == ',' }.take(9))) },
                    label = { Text("Pido") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.widthIn(max = 160.dp)
                )
                when {
                    baseQuantity != null && (line.formatId.isNotEmpty() || line.looseUnit != stockUnit) ->
                        Text("= ${baseQuantity.fmtTrim()} $stockUnit", style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
                    baseQuantity == null && line.text.isNotBlank() ->
                        Text("No se puede convertir a $stockUnit: elige otra presentación", style = MaterialTheme.typography.bodySmall, color = BrandColors.AccentDeep)
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = BrandColors.Primary)
}

@Composable
private fun RequestLine(
    product: Product,
    available: Double,
    originName: String,
    text: String,
    packOptions: List<PackOption>,
    packCounts: Map<String, Int>,
    onPacks: (Map<String, Int>) -> Unit,
    removable: Boolean,
    onChange: (String) -> Unit,
    onRemove: () -> Unit
) {
    if (packOptions.isNotEmpty()) {
        // Se pide en bolsas / cajitas; el inventario sigue en unidades.
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(12.dp),
            elevation = CardDefaults.cardElevation(1.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(product.name, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                        Text(
                            "Hay ${available.fmtTrim()} unidades en $originName · se pide por bolsa o cajita",
                            style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                        )
                    }
                    if (removable) IconButton(onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "Quitar") }
                }
                PackStepperEditor(
                    options = packOptions,
                    counts = packCounts,
                    loose = null,
                    onChange = { c, _ -> onPacks(c) },
                    unitsName = product.name.lowercase()
                )
            }
        }
        return
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(product.name, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Text(
                    "Hay ${available.fmtTrim()} en $originName",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = onChange,
                label = { Text("Pido") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.widthIn(max = 110.dp)
            )
            if (removable) IconButton(onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "Quitar") }
        }
    }
}
