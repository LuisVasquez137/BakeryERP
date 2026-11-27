package com.bakery.erp.presentation.dispatch

import com.bakery.erp.util.toDecimalOrNull
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import com.bakery.erp.model.PackingReason
import com.bakery.erp.model.isCompleteReason

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.DispatchNote
import com.bakery.erp.model.DispatchNoteLine
import com.bakery.erp.model.PlantRemainder
import com.bakery.erp.model.plantRackSpareFor
import com.bakery.erp.model.PriceSourceTag
import com.bakery.erp.model.isSelfDispatch
import com.bakery.erp.model.User
import com.bakery.erp.presentation.production.ProductionViewModel
import com.bakery.erp.presentation.production.RecipeRef
import com.bakery.erp.presentation.production.groupByMasa
import com.bakery.erp.ui.SortableItem
import com.bakery.erp.ui.SortableItemsDialog
import com.bakery.erp.util.fmt
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import com.bakery.erp.ui.theme.BrandColors.Primary as DeepSeaBlue
import com.bakery.erp.ui.theme.BrandColors.Ivory as WarmIvory
import com.bakery.erp.ui.theme.BrandColors.Accent as BurntOrange
import com.bakery.erp.ui.theme.BrandColors

private val AltRowBg    = Color(0xFFF7F5EF)
private val HeaderBg    = Color(0xFFEEF2F7)

/**
 * Estilo unificado para chips de filtro (turno, planta) que cuando se seleccionan
 * cambian a fondo Deep Sea Blue con texto blanco — mucho más visible que el default
 * gris claro de Material3.
 */
@Composable
internal fun strongFilterChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = DeepSeaBlue,
    selectedLabelColor = Color.White
)

@Composable
internal fun strongFilterChipBorder(selected: Boolean) =
    FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = selected,
        selectedBorderColor = DeepSeaBlue,
        borderColor = Color(0xFFCED4DA),
        selectedBorderWidth = 1.5.dp
    )

/**
 * Pestaña "Por empacar" rediseñada como matriz por turno + planta + día.
 * En tablet (≥720dp) muestra una tabla productos × sucursales destino.
 * En móvil, tabs por sucursal destino con lista vertical de productos.
 */
@Composable
fun PackingMatrixContent(
    companyId: String,
    user: User,
    viewModel: DispatchViewModel,
    productionViewModel: ProductionViewModel
) {
    val state by viewModel.packingState.collectAsState()
    val recipeRefByProductId = productionViewModel.uiState.collectAsState().value.groupRefs
    var showBranchOrderDialog by rememberSaveable { mutableStateOf(false) }
    var showPullDialog by rememberSaveable { mutableStateOf(false) }
    val selfNote = state.notes.firstOrNull { it.isSelfDispatch }

    LaunchedEffect(companyId, user.id) {
        if (companyId.isNotEmpty()) viewModel.setupPackingFor(companyId, user)
    }
    // Mapa producto → masa, para agrupar igual que la hoja de trabajo del panadero.
    LaunchedEffect(companyId) {
        if (companyId.isNotEmpty()) productionViewModel.loadRecipeRefByProductIdIfNeeded(companyId)
    }
    LaunchedEffect(state.lastCloseResult) {
        // No hace nada por sí solo — el banner ya se muestra y se cierra cuando el usuario
        // confirma; aquí sería el lugar de un snackbar si se quiere en el futuro.
    }

    // En teléfono el encabezado (planta + turno + día) se comía cerca de un tercio
    // de la pantalla, y lo que se vino a hacer acá es contar pan. Los selectores se
    // tocan una vez al entrar y no se vuelven a mirar, así que se pliegan a una
    // línea de resumen en cuanto ya hay planta y turno elegidos. Si falta elegir
    // algo, se muestran igual — plegar lo que todavía hay que tocar sería esconder
    // el trabajo pendiente.
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val isPhone = with(density) { windowInfo.containerSize.width.toDp() < 720.dp }
    var headerExpanded by rememberSaveable { mutableStateOf(false) }
    val mustExpand = state.producingBranchId.isEmpty() || state.shiftId.isEmpty()
    val showSelectors = !isPhone || headerExpanded || mustExpand

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        if (isPhone && !mustExpand) {
            CompactHeaderSummary(
                plantName = state.producingBranches.find { it.id == state.producingBranchId }?.name.orEmpty(),
                shiftName = state.shifts.find { it.id == state.shiftId }?.name.orEmpty(),
                dayMillis = state.dayMillis,
                expanded = headerExpanded,
                showSortButton = state.notes.size > 1,
                onToggle = { headerExpanded = !headerExpanded },
                onSort = { showBranchOrderDialog = true }
            )
        }

        // Selector de planta — solo si hay más de una.
        if (showSelectors && state.producingBranches.size > 1) {
            Text(
                "Planta productora",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = DeepSeaBlue,
                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                state.producingBranches.forEach { b ->
                    val selected = b.id == state.producingBranchId
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.selectPackingBranch(companyId, b.id) },
                        label = {
                            Text(b.name, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        },
                        colors = strongFilterChipColors(),
                        border = strongFilterChipBorder(selected)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        // Selector de turno
        if (showSelectors && state.shifts.isNotEmpty()) {
            // El botón de ordenar va en la misma fila que el rótulo "Turno", que
            // tenía toda la derecha vacía. En su propia fila costaba ~48dp, y en
            // teléfono el encabezado (planta + turno + día) ya deja poca lista
            // visible: cada fila que se agrega se la quita al conteo, que es a lo
            // que se vino la pantalla.
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Turno",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = DeepSeaBlue,
                    modifier = Modifier.weight(1f)
                )
                if (state.notes.size > 1) {
                    TextButton(
                        onClick = { showBranchOrderDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Icon(
                            Icons.Default.SwapVert,
                            contentDescription = null,
                            tint = BrandColors.Primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Ordenar sucursales",
                            style = MaterialTheme.typography.labelSmall,
                            color = BrandColors.Primary
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                state.shifts.forEach { s ->
                    val selected = s.id == state.shiftId
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.selectPackingShift(companyId, s.id) },
                        label = {
                            Text(s.name, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        },
                        colors = strongFilterChipColors(),
                        border = strongFilterChipBorder(selected)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        } else if (showSelectors && state.producingBranchId.isNotEmpty() && !state.isLoading) {
            Text(
                "La planta no tiene turnos activos configurados.",
                style = MaterialTheme.typography.bodySmall,
                color = BrandColors.AccentDeep,
                modifier = Modifier.padding(vertical = 6.dp)
            )
        }

        // Navegador de día. En teléfono va compacto (una línea en vez de tres) y solo
        // cuando el encabezado está desplegado: plegado, la fecha ya la dice el resumen.
        if (showSelectors) {
            DayNavigator(
                dayMillis = state.dayMillis,
                onPrev = { viewModel.shiftPackingDay(companyId, -1) },
                onNext = { viewModel.shiftPackingDay(companyId, +1) },
                onToday = { viewModel.goToTodayPacking(companyId) },
                onPickDay = { viewModel.goToPackingDay(companyId, it) },
                compact = isPhone
            )
        }

        if (showBranchOrderDialog) {
            SortableItemsDialog(
                title = "Orden de las sucursales",
                description = "El orden en que aparecen al empacar. Se guarda para " +
                    "esta planta, así que lo ve quien cuente el pan en cualquier " +
                    "dispositivo. Las sucursales nuevas se agregan al final.",
                items = state.notes.map {
                    SortableItem(it.destinationBranchId, it.destinationBranchName)
                },
                onDismiss = { showBranchOrderDialog = false },
                onSave = { ordered ->
                    viewModel.saveDispatchBranchOrder(companyId, ordered)
                    showBranchOrderDialog = false
                }
            )
        }

        // Sucursales que reciben todo en un despacho: lo que otro turno ya empacó para
        // ellas sale en el mismo camión que esto (model/MergedShipment.kt).
        val destinationsNow = state.notes.map { it.destinationBranchId }.toSet()
        val earlierParts = state.earlierShipmentParts.filter { it.destinationBranchId in destinationsNow }
        if (earlierParts.isNotEmpty()) {
            EarlierShipmentPartsCard(earlierParts)
        }

        // Contenido principal
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.isLoading && state.notes.isEmpty() ->
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                state.producingBranchId.isEmpty() ->
                    EmptyHint("No tienes plantas productoras accesibles.")
                state.shiftId.isEmpty() ->
                    EmptyHint("Selecciona un turno para ver el empaque.")
                state.notes.isEmpty() ->
                    EmptyHint(
                        "No hay nada por empacar en este turno.\n" +
                            "Aparecerá automáticamente en cuanto los panaderos inicien producción."
                    )
                else -> MatrixOrTabs(
                    notes = state.notes,
                    recipeRefByProductId = recipeRefByProductId,
                    onToggleCheck = { noteId, lineId, currentlyChecked ->
                        viewModel.toggleLineChecked(companyId, noteId, lineId, currentlyChecked)
                    },
                    onEditQty = { noteId, lineId, qty, reason, donorNoteId, donorLineId ->
                        viewModel.updateLinePackedQuantity(
                            companyId, noteId, lineId, qty, reason, donorNoteId, donorLineId
                        )
                    },
                    shortfallByBranchProduct = state.shortfallFromEarlierShifts,
                    focusDestinationBranchId = state.focusDestinationBranchId,
                    plantRemainders = state.plantRemainders,
                    onOpenPlantCount = { viewModel.refreshPlantCountSources(companyId) },
                    onSavePlantCount = { noteId, lineId, counted ->
                        viewModel.savePlantRemainderCount(companyId, user, noteId, lineId, counted)
                    }
                )
            }
        }

        // Banner de resultado de cierre
        state.lastCloseResult?.let { res ->
            CloseResultBanner(res, onDismiss = { viewModel.clearPackingCloseResult() })
        }
        // Banner de error
        state.error?.let { err ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                colors = CardDefaults.cardColors(containerColor = BrandColors.ErrorSoft)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.WarningAmber, null, tint = BrandColors.ErrorText)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        err,
                        style = MaterialTheme.typography.bodySmall,
                        color = BrandColors.ErrorText,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.clearPackingError() }) { Text("OK") }
                }
            }
        }

        state.lastPullSummary?.let { PullSummaryBanner(it, onDismiss = { viewModel.clearPullSummary() }) }
        if (showPullDialog && selfNote != null) {
            PullToCounterDialog(
                note = selfNote,
                remainders = state.plantRemainders,
                isPulling = state.isPulling,
                onDismiss = { showPullDialog = false },
                onConfirm = { units ->
                    viewModel.pullToPlantCounter(companyId, user, units)
                    showPullDialog = false
                }
            )
        }

        // Footer: botón global cerrar empaque
        if (state.notes.isNotEmpty()) {
            CloseTurnFooter(
                notes = state.notes,
                isClosing = state.isClosing,
                // Sacar a tienda va en la misma barra: solo si la planta tiene su propio listado.
                onPullToCounter = if (selfNote != null) ({
                    viewModel.refreshPlantCountSources(companyId)
                    showPullDialog = true
                }) else null,
                pullEnabled = !state.isPulling,
                onClose = { baskets -> viewModel.closePackingTurn(companyId, user, baskets) }
            )
        }
    }
}

// ── Encabezado plegado (teléfono) ────────────────────────────────────────────

/**
 * Resumen de una línea de lo que está seleccionado, para recuperar en teléfono el
 * espacio que se llevaban los tres selectores.
 *
 * Toda la fila abre y cierra, y lleva chevron: un resumen que no se ve tocable
 * dejaría a la encargada sin forma evidente de cambiar de turno. El botón de
 * ordenar viaja acá también — si viviera solo en la fila desplegada, plegar el
 * encabezado lo escondería justo mientras se cuenta, que es cuando se usa.
 */
@Composable
private fun CompactHeaderSummary(
    plantName: String,
    shiftName: String,
    dayMillis: Long,
    expanded: Boolean,
    showSortButton: Boolean,
    onToggle: () -> Unit,
    onSort: () -> Unit
) {
    val dayLabel = remember(dayMillis) { formatDayLabel(dayMillis) }
    val summary = listOf(plantName, shiftName, dayLabel).filter { it.isNotBlank() }.joinToString(" · ")
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { onToggle() }
                .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = DeepSeaBlue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (showSortButton) {
                IconButton(onClick = onSort, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Default.SwapVert,
                        "Ordenar sucursales",
                        tint = BrandColors.Primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                if (expanded) "Ocultar selectores" else "Cambiar planta, turno o día",
                tint = BrandColors.AccentDeep,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

// ── Navegador de día ─────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayNavigator(
    dayMillis: Long,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onPickDay: (Long) -> Unit = {},
    /**
     * Una sola línea en vez de tres. En teléfono los rótulos "Para entregar el" y
     * "Tocá para elegir fecha" cuestan ~30dp de lista y solo se leen la primera vez:
     * el gesto de tocar la fecha sigue abriendo el calendario igual.
     */
    compact: Boolean = false
) {
    val label = remember(dayMillis) { formatDayLabel(dayMillis) }
    var showDatePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        val dpState = rememberDatePickerState(initialSelectedDateMillis = dayMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dpState.selectedDateMillis?.let(onPickDay)
                    showDatePicker = false
                }) { Text("Aceptar") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancelar") }
            }
        ) {
            DatePicker(state = dpState)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onPrev) {
                Icon(Icons.Default.ChevronLeft, "Día anterior", tint = DeepSeaBlue)
            }
            // Tocar la fecha abre el calendario; "ir a hoy" tiene su propio botón al
            // lado, así que no se pierde nada.
            Column(
                modifier = Modifier.weight(1f).clickable { showDatePicker = true },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!compact) {
                    Text(
                        "Para entregar el",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    label,
                    style = if (compact) MaterialTheme.typography.bodyMedium
                            else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = DeepSeaBlue
                )
                if (!compact) {
                    Text(
                        "Tocá para elegir fecha",
                        style = MaterialTheme.typography.labelSmall,
                        color = BrandColors.AccentDeep
                    )
                }
            }
            IconButton(onClick = onToday) {
                Icon(Icons.Default.Today, "Hoy", tint = BrandColors.AccentDeep, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Default.ChevronRight, "Día siguiente", tint = DeepSeaBlue)
            }
        }
    }
}

// ── Layout responsive: matriz vs tabs ────────────────────────────────────────

@Composable
private fun MatrixOrTabs(
    notes: List<DispatchNote>,
    recipeRefByProductId: Map<String, RecipeRef>,
    onToggleCheck: (noteId: String, lineId: String, currentlyChecked: Boolean) -> Unit,
    onEditQty: (noteId: String, lineId: String, qty: Double, reason: String?, donorNoteId: String?, donorLineId: String?) -> Unit,
    shortfallByBranchProduct: Map<String, ShiftShortfall> = emptyMap(),
    focusDestinationBranchId: String = "",
    plantRemainders: Map<String, PlantRemainder> = emptyMap(),
    onOpenPlantCount: () -> Unit = {},
    onSavePlantCount: (noteId: String, lineId: String, countedOnRack: Double) -> Unit = { _, _, _ -> }
) {
    // El pan de la planta no se marca de un toque: se cuenta lo que quedó (ver
    // `PlantRemainderCountDialog`). Un solo diálogo para la tabla y las pestañas.
    var plantCount by remember { mutableStateOf<Pair<String, String>?>(null) }
    val openPlantCount: (String, String) -> Unit = { noteId, lineId ->
        onOpenPlantCount()
        plantCount = noteId to lineId
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (maxWidth >= 720.dp) {
            PackingMatrixTable(notes, recipeRefByProductId, onToggleCheck, onEditQty, shortfallByBranchProduct, openPlantCount, plantRemainders)
        } else {
            PackingBranchTabs(
                notes, recipeRefByProductId, onToggleCheck, onEditQty, shortfallByBranchProduct,
                focusDestinationBranchId, plantRemainders, openPlantCount
            )
        }
    }
    plantCount?.let { (noteId, lineId) ->
        val line = notes.find { it.id == noteId }?.lines?.find { it.id == lineId }
        if (line == null) {
            plantCount = null
        } else {
            PlantRemainderCountDialog(
                line = line,
                remainder = plantRemainders[line.productId],
                onCancel = { plantCount = null },
                onSave = { counted ->
                    onSavePlantCount(noteId, lineId, counted)
                    plantCount = null
                }
            )
        }
    }
}

// ── Matriz (tablet/desktop) ──────────────────────────────────────────────────

private data class MatrixRow(
    val productId: String,
    val productName: String,
    val productUnit: String,
    /** Pedido especial: pan de encargo, fuera de catálogo. Se marca con ★ para
     *  que quien empaca no lo confunda con el pan de todos los días. */
    val isSpecial: Boolean = false,
    /** Peso en crudo de una pieza del especial, en gramos. Se muestra en onzas. */
    val specialRawWeightGrams: Double = 0.0,
    /** Masa del especial: su productId sintético no está en el catálogo, así que
     *  sin esto la fila caería en "Otros productos" en vez de con su masa. */
    val specialRecipeId: String = "",
    val specialRecipeName: String = "",
    /** noteId -> (lineId, requested, packed, checked, priceMissing) */
    val cellsByNote: Map<String, Cell>
) {
    data class Cell(
        val lineId: String,
        val requested: Double,
        val packed: Double,
        val checked: Boolean,
        val noPrice: Boolean
    )
}

@Composable
private fun PackingMatrixTable(
    notes: List<DispatchNote>,
    recipeRefByProductId: Map<String, RecipeRef>,
    onToggleCheck: (noteId: String, lineId: String, currentlyChecked: Boolean) -> Unit,
    onEditQty: (noteId: String, lineId: String, qty: Double, reason: String?, donorNoteId: String?, donorLineId: String?) -> Unit,
    shortfallByBranchProduct: Map<String, ShiftShortfall> = emptyMap(),
    onPlantCount: (noteId: String, lineId: String) -> Unit = { _, _ -> },
    plantRemainders: Map<String, PlantRemainder> = emptyMap()
) {
    // Build rows: union de productos. Cada nota = una columna sucursal destino.
    val rows = remember(notes) { buildMatrixRows(notes) }
    // Agrupado por masa igual que la hoja de trabajo del panadero — los mismos
    // panes de la misma receta juntos, sin importar a cuántas sucursales van.
    val groupedRows = remember(rows, recipeRefByProductId) {
        groupByMasa(
            items = rows,
            recipeIdOf = { it.specialRecipeId.ifEmpty { recipeRefByProductId[it.productId]?.id.orEmpty() }.takeIf(String::isNotEmpty) },
            recipeNameOf = { it.specialRecipeName.ifEmpty { recipeRefByProductId[it.productId]?.name.orEmpty() }.takeIf(String::isNotEmpty) },
            nameOf = { it.productName }
        )
    }
    val productColWidth = 220.dp
    val cellWidth = 120.dp

    var editTarget by remember { mutableStateOf<EditTarget?>(null) }
    var unmarkTarget by remember { mutableStateOf<UnmarkTarget?>(null) }

    Card(
        modifier = Modifier.fillMaxSize().padding(vertical = 6.dp),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            Row(modifier = Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    // Header
                    Row(
                        modifier = Modifier.background(HeaderBg).padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HeaderCell("Producto", productColWidth, alignStart = true)
                        notes.forEach { n ->
                            HeaderCell(
                                text = n.destinationBranchName.ifEmpty { "(sin nombre)" },
                                width = cellWidth
                            )
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = Color(0xFFCED4DA))

                    var rowIndex = 0
                    groupedRows.forEach { group ->
                        Text(
                            group.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = DeepSeaBlue,
                            modifier = Modifier
                                .width(productColWidth + cellWidth * notes.size)
                                .background(HeaderBg)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                        group.items.forEach { row ->
                        val i = rowIndex++
                        Row(
                            modifier = Modifier
                                .background(if (i % 2 == 1) AltRowBg else Color.Transparent)
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Producto
                            Column(modifier = Modifier.width(productColWidth).padding(horizontal = 8.dp)) {
                                com.bakery.erp.ui.theme.LocalPitaColors.current[row.productId]?.let { pita ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        com.bakery.erp.ui.theme.PitaDot(pita, size = 12.dp)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Pita ${com.bakery.erp.model.PitaColor.label(pita).lowercase()}",
                                            style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                    }
                                }
                                Text(
                                    dispatchLineLabel(row.productName, row.isSpecial, row.specialRawWeightGrams),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = DeepSeaBlue
                                )
                                if (row.productUnit.isNotEmpty()) {
                                    Text(
                                        row.productUnit,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            // Celdas por sucursal
                            notes.forEach { note ->
                                val cell = row.cellsByNote[note.id]
                                MatrixCell(
                                    cell = cell,
                                    width = cellWidth,
                                    onToggle = {
                                        if (cell != null) {
                                            if (cell.checked) {
                                                unmarkTarget = UnmarkTarget(
                                                    noteId = note.id,
                                                    lineId = cell.lineId,
                                                    productName = row.productName,
                                                    branchName = note.destinationBranchName
                                                )
                                            } else if (note.isSelfDispatch) {
                                                onPlantCount(note.id, cell.lineId)
                                            } else {
                                                onToggleCheck(note.id, cell.lineId, false)
                                            }
                                        }
                                    },
                                    onEdit = {
                                        if (cell != null && note.isSelfDispatch) {
                                            onPlantCount(note.id, cell.lineId)
                                        } else if (cell != null) {
                                            editTarget = EditTarget(
                                                noteId = note.id,
                                                lineId = cell.lineId,
                                                productId = row.productId,
                                                productName = row.productName,
                                                branchName = note.destinationBranchName,
                                                requested = cell.requested,
                                                packed = cell.packed,
                                                existingReason = ""
                                            )
                                        }
                                    }
                                )
                            }
                        }
                        HorizontalDivider(thickness = 0.6.dp, color = Color(0xFFE9ECEF))
                        }
                    }
                }
            }
        }
    }

    editTarget?.let { target ->
        EditPackedQuantityDialog(
            target = target,
            donors = donorsFor(notes, target.productId, target.noteId, plantRemainders),
            shortfall = shortfallByBranchProduct[
                "${notes.find { it.id == target.noteId }?.destinationBranchId}|${target.productId}"
            ],
            onCancel = { editTarget = null },
            onSave = { newQty, reason, donor ->
                // Lo que sale del estante de la planta no se le resta a ninguna nota.
                val from = donor?.takeUnless { it.fromPlantRack }
                onEditQty(target.noteId, target.lineId, newQty, reason, from?.noteId, from?.lineId)
                editTarget = null
            }
        )
    }
    unmarkTarget?.let { target ->
        UnmarkConfirmDialog(
            target = target,
            onCancel = { unmarkTarget = null },
            onConfirm = {
                onToggleCheck(target.noteId, target.lineId, true)
                unmarkTarget = null
            }
        )
    }
}

@Composable
private fun HeaderCell(text: String, width: androidx.compose.ui.unit.Dp, alignStart: Boolean = false) {
    Text(
        text,
        modifier = Modifier.width(width).padding(horizontal = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = DeepSeaBlue,
        textAlign = if (alignStart) TextAlign.Start else TextAlign.Center
    )
}

@Composable
private fun MatrixCell(
    cell: MatrixRow.Cell?,
    width: androidx.compose.ui.unit.Dp,
    onToggle: () -> Unit,
    onEdit: () -> Unit
) {
    Box(
        modifier = Modifier.width(width).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        if (cell == null) {
            Text("—", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onToggle, modifier = Modifier.size(34.dp)) {
                    if (cell.checked) {
                        Icon(
                            Icons.Default.CheckCircle,
                            "Contado",
                            tint = BrandColors.Success,
                            modifier = Modifier.size(26.dp)
                        )
                    } else {
                        Icon(
                            Icons.Default.RadioButtonUnchecked,
                            "Marcar como contado",
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                QuantityChip(
                    qty = cell.packed,
                    isAdjusted = cell.packed != cell.requested,
                    noPrice = cell.noPrice,
                    onClick = onEdit
                )
            }
        }
    }
}

@Composable
private fun QuantityChip(
    qty: Double,
    isAdjusted: Boolean,
    noPrice: Boolean,
    onClick: () -> Unit
) {
    val (bg, fg, border) = when {
        noPrice -> Triple(BrandColors.ErrorSoft, BrandColors.ErrorText, BrandColors.ErrorText)
        isAdjusted -> Triple(Color(0xFFFFF7E6), BrandColors.AccentDeep, BrandColors.AccentDeep)
        else -> Triple(Color(0xFFEEF2F7), DeepSeaBlue, Color(0xFFCED4DA))
    }
    Box(
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(bg, shape = RoundedCornerShape(6.dp))
            .border(BorderStroke(1.dp, border), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            qty.fmt(0),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg
        )
    }
}

// ── Tabs por sucursal (móvil) ────────────────────────────────────────────────

@Composable
private fun PackingBranchTabs(
    notes: List<DispatchNote>,
    recipeRefByProductId: Map<String, RecipeRef>,
    onToggleCheck: (noteId: String, lineId: String, currentlyChecked: Boolean) -> Unit,
    onEditQty: (noteId: String, lineId: String, qty: Double, reason: String?, donorNoteId: String?, donorLineId: String?) -> Unit,
    shortfallByBranchProduct: Map<String, ShiftShortfall> = emptyMap(),
    focusDestinationBranchId: String = "",
    plantRemainders: Map<String, PlantRemainder> = emptyMap(),
    onPlantCount: (noteId: String, lineId: String) -> Unit = { _, _ -> }
) {
    // Desde el tablero de Reparto se llega con una sucursal elegida: abrir en su pestaña.
    var selectedIdx by remember(notes.map { it.id }.joinToString()) {
        mutableIntStateOf(notes.indexOfFirst { it.destinationBranchId == focusDestinationBranchId }.coerceAtLeast(0))
    }
    val safeIdx = selectedIdx.coerceIn(0, (notes.size - 1).coerceAtLeast(0))

    var editTarget by remember { mutableStateOf<EditTarget?>(null) }
    var unmarkTarget by remember { mutableStateOf<UnmarkTarget?>(null) }

    // Agrupado por masa de TODAS las notas, una sola vez por cambio de datos: cambiar de
    // pestaña es solo cambiar el índice, sin recalcular nada.
    val groupedByNote = remember(notes, recipeRefByProductId) {
        notes.associate { note ->
            note.id to groupByMasa(
                items = note.lines,
                recipeIdOf = { dispatchLineRecipeId(it, recipeRefByProductId) },
                recipeNameOf = { dispatchLineRecipeName(it, recipeRefByProductId) },
                nameOf = { it.productName }
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BranchPillRow(notes = notes, selectedIdx = safeIdx, onSelect = { selectedIdx = it })
        val selectedNote = notes.getOrNull(safeIdx)
        if (selectedNote != null) {
            val groupedLines = groupedByNote[selectedNote.id].orEmpty()
            // Lista propia por sucursal: al cambiar de pestaña arranca arriba, no a media lista.
            key(selectedNote.id) {
            LazyColumn(
                state = rememberLazyListState(),
                modifier = Modifier.fillMaxSize().padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                groupedLines.forEach { group ->
                    item(key = "header_${group.key}") {
                        Text(
                            group.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = DeepSeaBlue,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                        )
                    }
                    items(group.items, key = { it.id }) { line ->
                    val isPlant = selectedNote.isSelfDispatch
                    MobileLineRow(
                        line = line,
                        info = if (isPlant) plantLineInfo(line, plantRemainders[line.productId]) else null,
                        onToggle = {
                            if (line.lineCheckedAt != null) {
                                unmarkTarget = UnmarkTarget(
                                    noteId = selectedNote.id,
                                    lineId = line.id,
                                    productName = line.productName,
                                    branchName = selectedNote.destinationBranchName
                                )
                            } else if (isPlant) {
                                onPlantCount(selectedNote.id, line.id)
                            } else {
                                onToggleCheck(selectedNote.id, line.id, false)
                            }
                        },
                        onEdit = {
                            if (isPlant) {
                                onPlantCount(selectedNote.id, line.id)
                                return@MobileLineRow
                            }
                            editTarget = EditTarget(
                                noteId = selectedNote.id,
                                lineId = line.id,
                                productId = line.productId,
                                productName = line.productName,
                                branchName = selectedNote.destinationBranchName,
                                requested = line.requestedQuantity,
                                packed = line.packedQuantity,
                                existingReason = line.packedReason ?: ""
                            )
                        }
                    )
                    }
                }
            }
            }
        }
    }

    editTarget?.let { target ->
        EditPackedQuantityDialog(
            target = target,
            donors = donorsFor(notes, target.productId, target.noteId, plantRemainders),
            shortfall = shortfallByBranchProduct[
                "${notes.find { it.id == target.noteId }?.destinationBranchId}|${target.productId}"
            ],
            onCancel = { editTarget = null },
            onSave = { newQty, reason, donor ->
                // Lo que sale del estante de la planta no se le resta a ninguna nota.
                val from = donor?.takeUnless { it.fromPlantRack }
                onEditQty(target.noteId, target.lineId, newQty, reason, from?.noteId, from?.lineId)
                editTarget = null
            }
        )
    }
    unmarkTarget?.let { target ->
        UnmarkConfirmDialog(
            target = target,
            onCancel = { unmarkTarget = null },
            onConfirm = {
                onToggleCheck(target.noteId, target.lineId, true)
                unmarkTarget = null
            }
        )
    }
}

/**
 * Sucursales como pastillas: la elegida en azul con letra blanca, las demás con borde
 * azul. Con las pestañas de texto plano el nombre se perdía entre el resto de la
 * pantalla. Se desliza sola para que la elegida quede a la vista.
 */
@Composable
private fun BranchPillRow(
    notes: List<DispatchNote>,
    selectedIdx: Int,
    onSelect: (Int) -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(selectedIdx) {
        if (selectedIdx in notes.indices) listState.animateScrollToItem((selectedIdx - 1).coerceAtLeast(0))
    }
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(notes, key = { _, n -> n.id }) { i, note ->
            val selected = i == selectedIdx
            val pending = note.lines.count { it.lineCheckedAt == null }
            val total = note.lines.size
            val done = pending == 0 && total > 0
            Surface(
                onClick = { onSelect(i) },
                shape = RoundedCornerShape(50),
                color = if (selected) DeepSeaBlue else Color.White,
                border = BorderStroke(1.5.dp, if (done && !selected) BrandColors.Success else DeepSeaBlue),
                shadowElevation = if (selected) 3.dp else 0.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (done) {
                        Icon(
                            Icons.Default.CheckCircle, null,
                            tint = if (selected) Color.White else BrandColors.Success,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        note.destinationBranchName.ifEmpty { "(sin nombre)" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) Color.White else DeepSeaBlue,
                        maxLines = 1
                    )
                    if (!done) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "$pending/$total",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) Color.White else BrandColors.MutedSlate
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileLineRow(
    line: DispatchNoteLine,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    /** Solo en la nota de la planta: lo que ya está en tienda y lo que debería quedar. */
    info: String? = null
) {
    val checked = line.lineCheckedAt != null
    val adjusted = line.packedQuantity != line.requestedQuantity
    val noPrice = line.priceSource == PriceSourceTag.NONE && line.packedQuantity > 0
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                noPrice -> BrandColors.ErrorSoft
                checked -> Color(0xFFEAF7EC)
                else -> Color.White
            }
        ),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onToggle, modifier = Modifier.size(40.dp)) {
                if (checked) Icon(Icons.Default.CheckCircle, "Contado",
                    tint = BrandColors.Success, modifier = Modifier.size(28.dp))
                else Icon(Icons.Default.RadioButtonUnchecked, "Marcar",
                    tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(8.dp))
            com.bakery.erp.ui.theme.LocalPitaColors.current[line.productId]?.let { pita ->
                com.bakery.erp.ui.theme.PitaDot(pita, size = 16.dp, modifier = Modifier.padding(end = 8.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    dispatchLineLabel(line.productName, line.isSpecial, line.specialRawWeightGrams),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (line.isSpecial) BrandColors.AccentDeep else DeepSeaBlue
                )
                Text(
                    "Pedido: ${line.requestedQuantity.fmt(0)} ${line.productUnit}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                info?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = DeepSeaBlue
                    )
                }
                if (adjusted && !line.packedReason.isNullOrBlank()) {
                    Text(
                        "Razón: ${line.packedReason}",
                        style = MaterialTheme.typography.labelSmall,
                        color = BrandColors.AccentDeep
                    )
                }
                if (noPrice) {
                    Text(
                        "Sin precio definido — bloquea el cierre.",
                        style = MaterialTheme.typography.labelSmall,
                        color = BrandColors.ErrorText
                    )
                }
            }
            QuantityChip(
                qty = line.packedQuantity,
                isAdjusted = adjusted,
                noPrice = noPrice,
                onClick = onEdit
            )
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.Edit, null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(16.dp))
        }
    }
}

// ── Dialogs ──────────────────────────────────────────────────────────────────

private data class EditTarget(
    val noteId: String,
    val lineId: String,
    val productId: String,
    val productName: String,
    val branchName: String,
    val requested: Double,
    val packed: Double,
    val existingReason: String
)

/**
 * Sucursal a la que se le puede restar pan para dárselo a otra.
 *
 * En empaque el pan ya salió del horno: la cantidad total es fija, así que
 * mandarle de más a una sucursal solo puede salir del canasto de otra. Este es
 * el conjunto de canastos de los que se puede sacar.
 */
private data class DonorOption(
    val noteId: String,
    val lineId: String,
    val branchName: String,
    val available: Double,
    /**
     * Sale de lo que quedó en la planta (estante sin contar): no se le escribe nada a la nota de
     * la planta, su cuadre ya lo resta al contar. Ver `plantRackSpareFor`.
     */
    val fromPlantRack: Boolean = false
)

/**
 * De dónde puede salir lo de más: primero lo que quedó en la planta (lo normal: el redondeo a
 * bandejas cae en el pedido de la tienda de la planta), después las demás sucursales del turno
 * que llevan [productId], con lo que tienen empacado.
 */
private fun donorsFor(
    notes: List<DispatchNote>,
    productId: String,
    excludeNoteId: String,
    plantRemainders: Map<String, PlantRemainder>
): List<DonorOption> {
    val plantNote = notes.firstOrNull { it.isSelfDispatch }
    val rack = plantNote?.let { pn ->
        val spare = plantRackSpareFor(productId, excludeNoteId, notes, plantRemainders[productId]?.bakerCount)
        val line = pn.lines.find { it.productId == productId }
        if (spare == null || line == null) null
        else DonorOption(pn.id, line.id, "Lo que quedó en la planta", spare, fromPlantRack = true)
    }
    val branches = notes.mapNotNull { note ->
        if (note.id == excludeNoteId) return@mapNotNull null
        val line = note.lines.find { it.productId == productId } ?: return@mapNotNull null
        if (line.packedQuantity <= 0.0) null
        else DonorOption(note.id, line.id, note.destinationBranchName, line.packedQuantity)
    }
    return listOfNotNull(rack) + branches
}

private data class UnmarkTarget(
    val noteId: String,
    val lineId: String,
    val productName: String,
    val branchName: String
)

@Composable
private fun EditPackedQuantityDialog(
    target: EditTarget,
    donors: List<DonorOption>,
    shortfall: ShiftShortfall?,
    onCancel: () -> Unit,
    onSave: (qty: Double, reason: String?, donor: DonorOption?) -> Unit
) {
    var qtyInput by remember(target.lineId) { mutableStateOf(target.packed.fmt(0)) }
    var reason by remember(target.lineId) { mutableStateOf(target.existingReason) }
    // Lo de más sale por defecto de lo que quedó en la planta: es lo que la encargada quiere
    // casi siempre (repartir el redondeo a bandejas) y así basta con teclear el número.
    var donor by remember(target.lineId) { mutableStateOf(donors.firstOrNull { it.fromPlantRack }) }

    val parsed = qtyInput.toDecimalOrNull() ?: -1.0
    val isValid = parsed >= 0.0
    val differs = parsed != target.requested
    // Mandar MENOS pide un motivo de la lista; mandar MÁS sale siempre de otra sucursal,
    // y el motivo lo escribe el traspaso solo ("Se tomó de Calvario").
    val reasonRequired = differs && parsed < target.requested
    // Solo hace falta donante para lo que pase de lo que a esta sucursal le TOCABA.
    // Volver a subir después de haber bajado no le quita nada a nadie: ese pan es
    // suyo y sigue reservado mientras el empaque del turno esté abierto — pedir
    // donante ahí obligaba a robarle a otra sucursal para corregir un tecleo.
    val extra = (parsed - target.requested).coerceAtLeast(0.0)
    val needsDonor = extra > 0.0
    val donorFits = donor != null && donor!!.available >= extra
    val canSave = isValid &&
        (!reasonRequired || isCompleteReason(reason, PackingReason.WHEN_LESS)) &&
        (!needsDonor || donorFits)

    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Column {
                Text("Ajustar cantidad", fontWeight = FontWeight.SemiBold, color = DeepSeaBlue)
                Text(
                    "${target.productName} → ${target.branchName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Pedido original: ${target.requested.fmt(0)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // Deuda de un viaje anterior del mismo día: el segundo camión todavía
                // está a tiempo de reponerla.
                if (shortfall != null && shortfall.units > 0.0) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFFBF1DC), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            "Le faltaron ${shortfall.units.fmt(0)} en ${shortfall.shiftName}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = BrandColors.AccentDeep
                        )
                        if (shortfall.reason.isNotBlank()) {
                            Text(
                                shortfall.reason,
                                style = MaterialTheme.typography.labelSmall,
                                color = BrandColors.AccentDeep
                            )
                        }
                        TextButton(
                            onClick = {
                                qtyInput = (target.requested + shortfall.units).fmt(0)
                                reason = "${PackingReason.REPLENISH}: ${shortfall.shiftName}"
                            },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                        ) {
                            Text(
                                "Reponerlas ahora (+${shortfall.units.fmt(0)})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = DeepSeaBlue
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = qtyInput,
                    onValueChange = { qtyInput = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Cantidad a enviar") },
                    singleLine = true,
                    isError = !isValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (needsDonor) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Estás mandando ${extra.fmt(0)} de más",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = BrandColors.AccentDeep
                    )
                    Text(
                        "Ese pan ya salió del horno: sale de lo que quedó en la planta o del " +
                            "envío de otra sucursal. ¿De dónde?",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    if (donors.isEmpty()) {
                        Text(
                            "No quedó de este pan en la planta y ninguna otra sucursal lo lleva en " +
                                "este turno, así que no hay de dónde sacarlo. Baja la cantidad.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    donors.forEach { option ->
                        val fits = option.available >= extra
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = fits) { donor = option }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = donor?.noteId == option.noteId,
                                onClick = { donor = option },
                                enabled = fits
                            )
                            Spacer(Modifier.width(4.dp))
                            Column {
                                Text(
                                    option.branchName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (fits) DeepSeaBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    when {
                                        option.fromPlantRack && fits ->
                                            "quedan ${option.available.fmt(0)} → quedarían ${(option.available - extra).fmt(0)} para la tienda de la planta"
                                        option.fromPlantRack -> "solo quedan ${option.available.fmt(0)}, no alcanza"
                                        fits -> "lleva ${option.available.fmt(0)} → quedaría con ${(option.available - extra).fmt(0)}"
                                        else -> "solo lleva ${option.available.fmt(0)}, no alcanza"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (fits) MaterialTheme.colorScheme.onSurfaceVariant
                                            else MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                if (reasonRequired) {
                    Spacer(Modifier.height(10.dp))
                    ReasonPicker(
                        title = "¿Por qué va menos? *",
                        options = PackingReason.WHEN_LESS,
                        value = reason,
                        onValueChange = { reason = it }
                    )
                    Text(
                        "Lo verá la encargada que recibe y el dueño en el reparto.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                if (parsed in 0.0..<target.packed) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Las ${(target.packed - parsed).fmt(0)} que no se envían quedan en el " +
                            "stock de la planta.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalReason = when {
                        reasonRequired -> reason.trim()
                        // Lo de más sale de otra sucursal: queda dicho de cuál, y si era una
                        // reposición de un viaje anterior, también.
                        needsDonor -> listOfNotNull(
                            reason.takeIf { it.startsWith(PackingReason.REPLENISH) },
                            donor?.let { PackingReason.takenFrom(if (it.fromPlantRack) "la planta" else it.branchName) }
                        ).joinToString(" · ").ifBlank { null }
                        else -> null
                    }
                    onSave(parsed, finalReason, donor)
                },
                enabled = canSave
            ) { Text("Guardar") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancelar") }
        }
    )
}

@Composable
private fun UnmarkConfirmDialog(
    target: UnmarkTarget,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text("¿Desmarcar?", fontWeight = FontWeight.SemiBold, color = BrandColors.AccentDeep)
        },
        text = {
            Text(
                "¿Estás seguro/a que deseas desmarcar que ya contaste " +
                    "“${target.productName}” para ${target.branchName}?"
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = BrandColors.AccentDeep
                )
            ) { Text("Sí, desmarcar") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancelar") }
        }
    )
}

// ── Footer: cierre de turno ──────────────────────────────────────────────────

@Composable
private fun CloseTurnFooter(
    notes: List<DispatchNote>,
    isClosing: Boolean,
    onPullToCounter: (() -> Unit)? = null,
    pullEnabled: Boolean = true,
    onClose: (baskets: Map<String, Int>) -> Unit
) {
    val readyNotes = notes.filter { n ->
        n.lines.isNotEmpty() &&
            n.lines.all { it.lineCheckedAt != null } &&
            n.lines.none { it.priceSource == PriceSourceTag.NONE && it.packedQuantity > 0 }
    }
    val ready = readyNotes.size
    val total = notes.size
    var showConfirm by remember { mutableStateOf(false) }
    // Canastas por sucursal que sale. La nota de la propia planta no viaja: no se pregunta.
    val travelling = readyNotes.filter { it.originBranchId != it.destinationBranchId }
    var basketInputs by remember(showConfirm) {
        mutableStateOf(travelling.associate { it.id to (it.basketsSent.takeIf { b -> b > 0 }?.toString().orEmpty()) })
    }
    val basketsOk = travelling.all { (basketInputs[it.id]?.toIntOrNull() ?: 0) > 0 }

    // Barra compacta: en teléfono una línea de estado y los dos botones lado a lado; en tablet
    // todo en una fila. Antes el botón largo se partía en dos líneas y la tarjeta, junto con el
    // botón de sacar a tienda aparte, se comía casi un cuarto de la pantalla.
    val status = "$ready / $total sucursales listas"
    val pullButton: @Composable (Modifier) -> Unit = { m ->
        Button(
            onClick = { onPullToCounter?.invoke() },
            enabled = pullEnabled,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Accent, contentColor = BrandColors.OnAccent),
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = m.height(44.dp)
        ) {
            Icon(Icons.Default.Storefront, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sacar a tienda", fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
    val closeButton: @Composable (Modifier) -> Unit = { m ->
        Button(
            onClick = { showConfirm = true },
            enabled = ready > 0 && !isClosing,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = m.height(44.dp)
        ) {
            if (isClosing) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
                Icon(Icons.Default.LocalShipping, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Cerrar turno", fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        shadowElevation = 2.dp
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (maxWidth >= 600.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(status, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, color = DeepSeaBlue)
                    if (onPullToCounter != null) pullButton(Modifier)
                    closeButton(Modifier)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(status, style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold, color = DeepSeaBlue)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onPullToCounter != null) pullButton(Modifier.weight(1f))
                        closeButton(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Cerrar empaque del turno") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "$ready sucursal(es) pasan a Reparto como listas para salir. " +
                            if (ready < total) "Las que tienen cantidades pendientes siguen aquí." else ""
                    )
                    if (travelling.isNotEmpty()) {
                        Text(
                            "¿Cuántas canastas van para cada una? La sucursal las cuenta al firmar la llegada: " +
                                "así se sabe si algo se perdió en el camión o dentro de la canasta.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        travelling.forEach { n ->
                            val value = basketInputs[n.id].orEmpty()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(n.destinationBranchName, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                                OutlinedTextField(
                                    value = value,
                                    onValueChange = { v -> basketInputs = basketInputs + (n.id to v.filter { it.isDigit() }.take(3)) },
                                    placeholder = { Text("0") },
                                    suffix = { Text("canastas") },
                                    isError = (value.toIntOrNull() ?: 0) <= 0,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.width(150.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirm = false
                        onClose(basketInputs.mapValues { it.value.toIntOrNull() ?: 0 })
                    },
                    enabled = basketsOk
                ) {
                    Text("Cerrar empaque")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun CloseResultBanner(
    res: com.bakery.erp.domain.PackingCloseResult,
    onDismiss: () -> Unit
) {
    val anyPending = res.pendingChecks + res.pendingPrices > 0
    val bg = if (anyPending) Color(0xFFFFF7E6) else Color(0xFFEAF7EC)
    val fg = if (anyPending) BrandColors.AccentDeep else BrandColors.Success
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        colors = CardDefaults.cardColors(containerColor = bg)
    ) {
        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (anyPending) Icons.Default.WarningAmber else Icons.Default.CheckCircle,
                null, tint = fg
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                // Las de la propia planta no pasan por "Listas": van directo al
                // inventario de su tienda, así que decirlas juntas confundiría a
                // quien después las busque en esa pestaña.
                val toReady = (res.promoted - res.deliveredLocally).coerceAtLeast(0)
                Text(
                    listOfNotNull(
                        "$toReady nota(s) pasaron a Listas".takeIf { toReady > 0 || res.deliveredLocally == 0 },
                        "${res.deliveredLocally} quedó(aron) en la tienda de la planta"
                            .takeIf { res.deliveredLocally > 0 }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = fg
                )
                if (anyPending) {
                    val parts = buildList {
                        if (res.pendingChecks > 0) add("${res.pendingChecks} con conteo pendiente")
                        if (res.pendingPrices > 0) add("${res.pendingPrices} con precio faltante")
                    }
                    Text(
                        parts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = fg
                    )
                }
            }
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    }
}

@Composable
private fun EmptyHint(message: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Default.LocalShipping, null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(48.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ── Helpers ──────────────────────────────────────────────────────────────────

private fun buildMatrixRows(notes: List<DispatchNote>): List<MatrixRow> {
    val productOrder = linkedMapOf<String, Pair<String, String>>() // productId -> (name, unit)
    val isSpecialByProduct = mutableMapOf<String, Boolean>()
    val specialWeightByProduct = mutableMapOf<String, Double>()
    val specialRecipeByProduct = mutableMapOf<String, Pair<String, String>>()
    notes.forEach { n ->
        n.lines.forEach { l ->
            productOrder.getOrPut(l.productId) { l.productName to l.productUnit }
            if (l.isSpecial) {
                isSpecialByProduct[l.productId] = true
                // El productId de un especial es sintético y único por encargo, así que
                // todas las notas que lo traigan comparten el mismo peso.
                if (l.specialRawWeightGrams > 0.0) {
                    specialWeightByProduct[l.productId] = l.specialRawWeightGrams
                }
                if (l.specialRecipeId.isNotEmpty()) {
                    specialRecipeByProduct[l.productId] = l.specialRecipeId to l.specialRecipeName
                }
            }
        }
    }
    return productOrder.entries
        .map { (pid, nameUnit) ->
            val (name, unit) = nameUnit
            val cells = mutableMapOf<String, MatrixRow.Cell>()
            notes.forEach { note ->
                val match = note.lines.firstOrNull { it.productId == pid }
                if (match != null) {
                    cells[note.id] = MatrixRow.Cell(
                        lineId = match.id,
                        requested = match.requestedQuantity,
                        packed = match.packedQuantity,
                        checked = match.lineCheckedAt != null,
                        noPrice = match.priceSource == PriceSourceTag.NONE && match.packedQuantity > 0
                    )
                }
            }
            MatrixRow(
                productId = pid,
                productName = name,
                productUnit = unit,
                isSpecial = isSpecialByProduct[pid] == true,
                specialRawWeightGrams = specialWeightByProduct[pid] ?: 0.0,
                specialRecipeId = specialRecipeByProduct[pid]?.first.orEmpty(),
                specialRecipeName = specialRecipeByProduct[pid]?.second.orEmpty(),
                cellsByNote = cells
            )
        }
        .sortedBy { it.productName.lowercase() }
}

internal fun formatDayLabel(millis: Long): String {
    if (millis == 0L) return "—"
    val tz = TimeZone.currentSystemDefault()
    val ld: LocalDateTime = Instant.fromEpochMilliseconds(millis).toLocalDateTime(tz)
    val wd = when (ld.date.dayOfWeek) {
        kotlinx.datetime.DayOfWeek.MONDAY    -> "lunes"
        kotlinx.datetime.DayOfWeek.TUESDAY   -> "martes"
        kotlinx.datetime.DayOfWeek.WEDNESDAY -> "miércoles"
        kotlinx.datetime.DayOfWeek.THURSDAY  -> "jueves"
        kotlinx.datetime.DayOfWeek.FRIDAY    -> "viernes"
        kotlinx.datetime.DayOfWeek.SATURDAY  -> "sábado"
        kotlinx.datetime.DayOfWeek.SUNDAY    -> "domingo"
        else -> ""
    }
    val monthNames = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio",
        "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
    val mn = monthNames[(ld.monthNumber - 1).coerceIn(0, 11)]
    return "$wd ${ld.dayOfMonth} de $mn"
}

/**
 * "Va junto con lo de noche": lo que un turno anterior ya empacó para una sucursal que recibe
 * todo en un solo despacho. Sin esto, quien arma las canastas de día no tenía cómo saber que
 * en la planta esperaban otras canastas para la misma tienda.
 */
@Composable
private fun EarlierShipmentPartsCard(parts: List<EarlierShipmentPart>) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).clickable { expanded = !expanded },
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = BrandColors.PrimarySoft)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            parts.forEach { p ->
                val units = p.lines.sumOf { it.second }
                Text(
                    "${p.destinationBranchName}: va en un solo despacho con lo de ${p.shiftName.lowercase()} " +
                        "(${p.lines.size} producto(s), ${units.fmt(0)} u" +
                        (if (p.basketsSent > 0) ", ${p.basketsSent} canasta${if (p.basketsSent == 1) "" else "s"}" else "") +
                        ") · " + com.bakery.erp.model.DispatchStatus.label(p.status).lowercase(),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = BrandColors.Primary
                )
                if (expanded) {
                    p.lines.forEach { (name, qty) ->
                        Text(
                            "· $name: ${qty.fmt(0)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = BrandColors.TextSlate,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }
            if (!expanded) {
                Text("Toca para ver qué lleva", style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
            }
        }
    }
}
