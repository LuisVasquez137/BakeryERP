package com.bakery.erp.presentation.finishedStock

import com.bakery.erp.util.toDecimalOrNull
import androidx.compose.runtime.mutableStateListOf
import com.bakery.erp.ui.BrandTopAppBar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.BreadCountLine
import com.bakery.erp.model.Permission
import com.bakery.erp.model.hasPermission
import com.bakery.erp.model.BreadCountReason
import com.bakery.erp.domain.report.COUNT_SHORTAGE_ALERT_THRESHOLD
import com.bakery.erp.model.BreadCountStatus
import com.bakery.erp.model.isCountingStep
import com.bakery.erp.model.GroupAllocation
import com.bakery.erp.model.GroupSalesWindow
import com.bakery.erp.model.allocateGroupSales
import com.bakery.erp.model.shortage
import androidx.compose.material.icons.filled.Refresh
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.ProductImage
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtMoney
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import com.bakery.erp.ui.theme.BrandColors.Primary as DeepSeaBlue
import com.bakery.erp.ui.theme.BrandColors.Ivory as WarmIvory
import com.bakery.erp.ui.theme.BrandColors.Accent as BurntOrange
import com.bakery.erp.ui.theme.BrandColors


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BreadCountFormScreen(
    countId: String,
    onNavigateBack: () -> Unit,
    onClosed: () -> Unit,
    authViewModel: AuthViewModel,
    viewModel: BreadCountViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val authState by authViewModel.uiState.collectAsState()
    val companyId = authState.user?.orgId.orEmpty()
    val user = authState.user
    // El valor de la merma sale del costo del pan: solo quien puede ver valores de despacho.
    val canSeeValue = user?.hasPermission(Permission.VIEW_DISPATCH_VALUE) == true
    val snackbar = remember { SnackbarHostState() }
    var notes by rememberSaveable { mutableStateOf("") }
    var showConfirm by remember { mutableStateOf(false) }
    var showLockConfirm by remember { mutableStateOf(false) }
    var onlyMissing by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(companyId, countId) {
        if (companyId.isNotEmpty()) viewModel.observeCount(companyId, countId)
    }
    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(it); viewModel.clearError() }
    }
    LaunchedEffect(state.isClosed) {
        if (state.isClosed) { viewModel.clearClosed(); onClosed() }
    }

    val header = state.currentCount
    // Nombre actual del catálogo sobre el que se guardó al crear el conteo (renombres).
    val lines = remember(state.currentLines, state.productNames) {
        state.currentLines.map { l ->
            state.productNames[l.productId]?.let { l.copy(productName = it) } ?: l
        }
    }
    val isClosed = header?.status == BreadCountStatus.CLOSED
    // Conteo a ciegas: paso 1 contar (sin esperado, sin diferencias), paso 2 revisar (números
    // bloqueados, recién ahí se ve qué falta y se pone la razón).
    val blind = header?.blind == true
    val counting = header?.isCountingStep == true
    val reviewing = blind && !isClosed && !counting
    val missingCount = lines.filter { !it.counted }
    val window = state.groupWindow
    val groupOfProduct = window?.groupOfProduct.orEmpty()
    // Del faltante de un pan del grupo, lo primero que se descuenta es lo vendido como grupo;
    // solo el resto es merma. Cerrado, manda lo que quedó escrito en la línea.
    val allocation = remember(lines, window) {
        if (window == null) GroupAllocation()
        else allocateGroupSales(window.unitsByGroup, window.groupProductIds, lines, window.staffUnitsByGroup, window.restaurantUnitsByGroup)
    }
    fun soldOf(line: BreadCountLine) =
        if (isClosed) line.soldAsGroup else allocation.soldOf(line.productId)
    // Pan de colaborador anotado en caja: tampoco es merma.
    fun staffOf(line: BreadCountLine) =
        if (isClosed) line.staffBread else allocation.staffOf(line.productId)
    // Pan de grupo de los platillos del restaurante ("Pan pequeño"): tampoco es merma.
    fun restaurantOf(line: BreadCountLine) =
        if (isClosed) line.restaurantBread else allocation.restaurantOf(line.productId)
    fun wasteOf(line: BreadCountLine) =
        (line.shortage - soldOf(line) - staffOf(line) - restaurantOf(line)).coerceAtLeast(0.0)
    val totalShortage = lines.sumOf { wasteOf(it) * it.unitCostSnapshot }
    val totalSurplus = lines.filter { it.difference > 0 }
        .sumOf { it.difference * it.unitCostSnapshot }
    // La razón se pide solo sobre la merma de los productos sueltos. El pan de grupo no: la
    // encargada no sabe qué tipo se vendió, y lo que falta va en el cuadre del grupo (caja vs
    // conteo), que es lo que de verdad dice si se contó bien.
    fun isGroupLine(line: BreadCountLine) = groupOfProduct[line.productId] != null
    val missingReasons = lines.filter { !isGroupLine(it) && wasteOf(it) > 0 && it.reason.isBlank() }
    val missingNotes = lines.filter {
        !isGroupLine(it) && wasteOf(it) > 0 && BreadCountReason.needsNote(it.reason) && it.reasonNote.isBlank()
    }
    // Pan de grupo que faltó y no se cobró (en unidades): sale en el cuadre, no pide razón.
    val groupUncollected = lines.filter { isGroupLine(it) }.sumOf { wasteOf(it) }

    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text("Conteo de pan", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DeepSeaBlue,
                    titleContentColor = Color.White
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = WarmIvory
    ) { padding ->
        if (header == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            Column(modifier = Modifier.fillMaxSize().imePadding()) {
                // Lo de arriba va dentro de la lista y se va con el scroll: fijo, en celular solo
                // dejaba ver tres productos a la vez.
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item(key = "header") {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = DeepSeaBlue)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(header.branchName, fontWeight = FontWeight.SemiBold, color = Color.White)
                                Text("Fecha: ${header.countDate} · Por ${header.countedByUserName} · ${lines.size} productos",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.85f))
                            }
                        }
                    }
                    if (isClosed) item(key = "closed") {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = BrandColors.SuccessDeep.copy(alpha = 0.12f))
                        ) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("Conteo cerrado el ${formatTimestamp(header.closedAt)}",
                                    fontWeight = FontWeight.SemiBold,
                                    color = BrandColors.SuccessDeep)
                                Text("Las mermas y ajustes ya se aplicaron al stock.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (canSeeValue && !counting) item(key = "kpis") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            KpiBox(label = "Mermas (valor)",
                                value = "Q ${totalShortage.fmtMoney(2)}",
                                color = if (totalShortage > 0) BrandColors.ErrorText else MaterialTheme.colorScheme.onSurface)
                            KpiBox(label = "Sobrante (valor)",
                                value = "Q ${totalSurplus.fmtMoney(2)}",
                                color = if (totalSurplus > 0) BrandColors.SuccessDeep else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    if (!counting && window != null && window.groupProductIds.isNotEmpty()) item(key = "group") {
                        GroupSalesCard(
                            window = window,
                            allocation = allocation,
                            lines = lines,
                            isClosed = isClosed,
                            isRefreshing = state.isGroupWindowLoading,
                            onRefresh = { viewModel.refreshGroupSales(companyId, countId) }
                        )
                    }
                    if (counting) item(key = "howto") {
                        BlindCountHelp(
                            missing = missingCount.size,
                            total = lines.size,
                            onlyMissing = onlyMissing,
                            onToggleOnlyMissing = { onlyMissing = !onlyMissing }
                        )
                    }
                    // Paso 2: solo lo que no cuadró; lo demás ya está bien y no hace falta verlo.
                    val shown = when {
                        counting && onlyMissing -> lines.filter { !it.counted }
                        counting -> lines.sortedWith(compareBy({ groupOfProduct[it.productId] == null }, { it.productName }))
                        reviewing -> lines.filter { it.countedStock != it.expectedStock }
                        else -> lines
                    }
                    if (reviewing) item(key = "review") {
                        Text(
                            "Ya no se pueden cambiar los números. ${lines.size - shown.size} productos cuadraron; " +
                                "abajo los que no. El pan de grupo se cuadra arriba contra la caja; " +
                                "a los demás productos poneles la razón de lo que falta y cerrá.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BrandColors.TextSlate
                        )
                        Spacer(Modifier.height(8.dp))
                        ShortageMonitoredNotice()
                    }
                    // Conteos viejos (sin paso de revisión): el aviso va arriba de la lista.
                    if (!isClosed && !counting && !reviewing) item(key = "monitored") { ShortageMonitoredNotice() }
                    items(shown, key = { it.id }) { line ->
                        LineRow(
                            line = line,
                            imageUrl = state.productImages[line.productId],
                            packs = state.packSizes[line.productId].orEmpty(),
                            groupName = groupOfProduct[line.productId]?.let { window?.groupNames?.get(it) },
                            soldAsGroup = soldOf(line),
                            staffBread = staffOf(line),
                            restaurantBread = restaurantOf(line),
                            readOnly = isClosed,
                            blind = counting,
                            countLocked = reviewing,
                            onChange = { updated -> viewModel.updateLine(companyId, countId, updated) }
                        )
                    }
                    if (!isClosed) item(key = "notes") {
                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text("Notas (opcional)") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (counting) {
                    Column(
                        Modifier.fillMaxWidth().navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (missingCount.isEmpty()) showLockConfirm = true else onlyMissing = true
                            },
                            enabled = !state.isLoading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (missingCount.isEmpty()) "Terminé de contar"
                                else "Faltan ${missingCount.size} por contar",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else if (!isClosed) {
                    Column(
                        Modifier.fillMaxWidth().navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Button(
                            onClick = { showConfirm = true },
                            enabled = !state.isLoading && missingReasons.isEmpty() && missingNotes.isEmpty(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Save, null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (window?.hasGroupSales == true) "Cerrar conteo y repartir ventas"
                                else "Cerrar conteo y aplicar mermas",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (missingReasons.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Falta razón en ${missingReasons.size} producto(s).",
                                color = BrandColors.Danger,
                                style = MaterialTheme.typography.labelSmall)
                        }
                        if (missingNotes.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("«Desconocido» y «Otro» necesitan nota: falta en ${missingNotes.size} producto(s).",
                                color = BrandColors.Danger,
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }

    if (showLockConfirm) {
        AlertDialog(
            onDismissRequest = { showLockConfirm = false },
            title = { Text("¿Terminaste de contar?") },
            text = {
                Text("Después ya no se pueden cambiar los números. Si tenés duda de alguno, " +
                    "volvé a contarlo antes de seguir.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showLockConfirm = false
                    onlyMissing = false
                    viewModel.lockCounts(companyId, countId)
                }) { Text("Sí, terminé", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { showLockConfirm = false }) { Text("Seguir contando") } }
        )
    }

    if (showConfirm && user != null && header != null) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("¿Contaste bien todo?") },
            text = {
                val changed = lines.count { it.countedStock != it.expectedStock }
                Text(
                    "Al cerrar, el inventario de la tienda queda con estas cantidades y el conteo ya " +
                        "no se puede cambiar. Revisá que no te falte ningún producto: " +
                        "$changed de ${lines.size} tienen diferencia.\n\n" +
                    (if (allocation.totalAllocated > 0)
                        "Se registrarán como venta ${allocation.totalAllocated.fmt(0)} panes vendidos por grupo, " +
                            "repartidos según lo que falta de cada uno. " else "") +
                    (if (groupUncollected > 0)
                        "Quedan ${groupUncollected.fmt(0)} panes de grupo que faltan y no se cobraron. " else "") +
                    (if (canSeeValue) "Se aplicarán las mermas (Q ${totalShortage.fmtMoney(2)}) y " +
                        "los sobrantes (Q ${totalSurplus.fmtMoney(2)}) al stock terminado. "
                    else "Se aplicarán las mermas y los sobrantes al stock terminado. ") +
                    "Las ventas de grupo se vuelven a leer al cerrar.\n\n" +
                    (if (totalShortage > COUNT_SHORTAGE_ALERT_THRESHOLD)
                        "Este faltante pasa de Q ${COUNT_SHORTAGE_ALERT_THRESHOLD.fmt(0)}: al cerrar le llega un aviso al Supervisor " +
                            "con cada producto, su razón y quién contó."
                    else "El Supervisor revisa los faltantes de cada conteo con su razón y quién contó.")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showConfirm = false
                    viewModel.closeCount(companyId, countId, notes.trim().ifEmpty { null }, user)
                }) { Text("Sí, estoy segura", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("Revisar otra vez") } }
        )
    }
}

/** Que quien cuenta sepa que el faltante se lee: si cree que no importa, pone cualquier cosa. */
@Composable
private fun ShortageMonitoredNotice() {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = BrandColors.PrimaryContainer)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("El Supervisor revisa cada faltante", fontWeight = FontWeight.SemiBold, color = BrandColors.Primary,
                style = MaterialTheme.typography.bodyMedium)
            Text(
                "Ve qué faltó, la razón, la nota y quién contó. Si una noche falta más de " +
                    "Q ${COUNT_SHORTAGE_ALERT_THRESHOLD.fmt(0)}, le llega un aviso al teléfono. " +
                    "«Desconocido» y «Otro» necesitan nota: contá qué creés que pasó.",
                style = MaterialTheme.typography.bodySmall,
                color = BrandColors.TextSlate
            )
        }
    }
}

@Composable
private fun KpiBox(label: String, value: String, color: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline)
        Text(value, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun GroupSalesCard(
    window: GroupSalesWindow,
    allocation: GroupAllocation,
    lines: List<BreadCountLine>,
    isClosed: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = BrandColors.PrimaryContainer)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Vendido por grupo de precio", fontWeight = FontWeight.SemiBold,
                        color = BrandColors.Primary)
                    Text("Desde ${formatTimestamp(window.fromMillis)}" +
                            if (isClosed) " hasta ${formatTimestamp(window.untilMillis)}" else " hasta ahora",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!isClosed) {
                    if (isRefreshing) CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, "Actualizar ventas", tint = BrandColors.Primary)
                    }
                }
            }
            val groupOfProduct = window.groupOfProduct
            // Cuadre: lo que dice la caja (cobrado + colaboradores) contra lo que dice el conteo
            // (lo que falta del estante). Si cuadra, se contó bien; la diferencia es el dato.
            window.groupProductIds.keys.forEach { gid ->
                val sold = allocation.soldByGroup[gid] ?: window.unitsByGroup[gid] ?: 0.0
                val staff = allocation.staffByGroup[gid] ?: window.staffUnitsByGroup[gid] ?: 0.0
                val restaurant = allocation.restaurantByGroup[gid] ?: window.restaurantUnitsByGroup[gid] ?: 0.0
                val byRegister = sold + staff + restaurant
                val byCount = lines.filter { groupOfProduct[it.productId] == gid }.sumOf { it.shortage }
                val gap = byCount - byRegister
                val price = window.groupUnitPrices[gid] ?: 0.0
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(window.groupNames[gid].orEmpty(), fontWeight = FontWeight.SemiBold)
                    ReconRow("Vendido según caja", sold)
                    if (restaurant > 0) ReconRow("Platillos del restaurante", restaurant)
                    if (staff > 0) ReconRow("Pan de colaboradores", staff)
                    ReconRow("Vendido según el conteo (lo que falta)", byCount)
                    Spacer(Modifier.height(2.dp))
                    when {
                        abs(gap) < 0.5 -> Text("Cuadra: se contó todo.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold, color = BrandColors.Success)
                        gap > 0 -> Text(
                            "Faltan ${gap.fmt(0)} panes que no se cobraron" +
                                (if (price > 0) " (Q ${(gap * price).fmtMoney(2)})" else "") +
                                ". Puede ser pan mal contado, regalado o vendido sin cobrar.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold, color = BrandColors.Danger)
                        else -> Text(
                            "Se cobraron ${(-gap).fmt(0)} panes más de los que faltan. " +
                                "Revisá el conteo, o si entró pan sin registrar su recepción.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold, color = BrandColors.AccentDeep)
                    }
                }
            }
            if (!isClosed) {
                Text(
                    "Contá solo el pan que está en el estante: lo vendido se descuenta solo.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ReconRow(label: String, units: Double) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate,
            modifier = Modifier.weight(1f))
        Text(units.fmt(0), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun LineRow(
    line: BreadCountLine,
    imageUrl: String?,
    packs: List<Pair<String, Double>> = emptyList(),
    groupName: String?,
    soldAsGroup: Double,
    staffBread: Double,
    restaurantBread: Double = 0.0,
    readOnly: Boolean,
    blind: Boolean = false,
    countLocked: Boolean = false,
    onChange: (BreadCountLine) -> Unit
) {
    // Conteo nuevo (trae pickReason): vacío = sin contar y un 0 escrito se ve como 0. En los
    // viejos el 0 se mostraba vacío (venían prellenados con lo esperado).
    val isNewCount = line.pickReason.isNotEmpty()
    var countedText by rememberSaveable(line.id) {
        mutableStateOf(when {
            !line.counted -> ""
            line.countedStock == 0.0 && !isNewCount -> ""
            else -> line.countedStock.fmt(0)
        })
    }
    // La nota vive en la pantalla y se guarda medio segundo después de dejar de escribir. Antes
    // cada letra iba a Firestore y el listener devolvía versiones viejas del texto mientras se
    // seguía tecleando: se "escribían solas" letras ya borradas o repetidas.
    var noteText by rememberSaveable(line.id) { mutableStateOf(line.reasonNote) }
    val latestLine by rememberUpdatedState(line)
    val latestOnChange by rememberUpdatedState(onChange)
    LaunchedEffect(line.id, noteText) {
        if (noteText == latestLine.reasonNote) return@LaunchedEffect
        delay(500)
        latestOnChange(latestLine.copy(reasonNote = noteText))
    }
    // Si el renglón sale de la lista (scroll) antes del medio segundo, que no se pierda la nota.
    DisposableEffect(line.id) {
        onDispose {
            if (noteText != latestLine.reasonNote) latestOnChange(latestLine.copy(reasonNote = noteText))
        }
    }
    // Todo guardado del renglón lleva la nota que se ve, no la que traía el listener.
    val emit: (BreadCountLine) -> Unit = { onChange(it.copy(reasonNote = noteText)) }
    var packDialog by remember { mutableStateOf(false) }
    if (packDialog) {
        PackCountDialog(
            productName = line.productName,
            packs = packs,
            onDismiss = { packDialog = false },
            onConfirm = { total ->
                packDialog = false
                countedText = total.fmt(0)
                emit(
                    if (isNewCount) line.copy(countedStock = total, counted = true)
                    else line.copy(countedStock = total)
                )
            }
        )
    }
    val parsed = countedText.toDecimalOrNull() ?: 0.0
    val diff = parsed - line.expectedStock
    // Solo lo que no explican la venta de grupo ni el pan de colaborador es merma y pide razón.
    val sold = soldAsGroup.coerceAtMost((-diff).coerceAtLeast(0.0))
    val restaurant = restaurantBread.coerceAtMost((-diff - sold).coerceAtLeast(0.0))
    val staff = staffBread.coerceAtMost((-diff - sold - restaurant).coerceAtLeast(0.0))
    val waste = (-diff - sold - restaurant - staff).coerceAtLeast(0.0)
    val diffColor = when {
        diff < 0 -> BrandColors.ErrorText
        diff > 0 -> BrandColors.SuccessDeep
        else     -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            // Una sola fila con la foto: se reconoce el pan sin leer el nombre.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ProductImage(
                    imageUrl = imageUrl,
                    contentDescription = line.productName,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(line.productName, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    if (blind) {
                        Text(
                            if (line.counted) "Contado" else "Sin contar",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (line.counted) FontWeight.Normal else FontWeight.SemiBold,
                            color = if (line.counted) BrandColors.Success else BrandColors.AccentDeep
                        )
                    } else Text(
                        "Esperado ${line.expectedStock.fmt(0)}" +
                            if (diff != 0.0) " · Dif. ${if (diff > 0) "+" else ""}${diff.fmt(0)}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (diff != 0.0) FontWeight.SemiBold else FontWeight.Normal,
                        color = diffColor
                    )
                    if (line.expectedStock < 0) {
                        Text("Revisar: el sistema lo tiene en negativo. Se vendió o se envió en un " +
                                "traslado antes de registrar la entrada. Cuenta lo que hay; al cerrar queda " +
                                "en ese número y, si fue un traslado, le llega un aviso al dueño.",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = BrandColors.AccentDeep)
                    }
                    if (!blind && groupName != null && diff < 0) {
                        // Sin razón por pan: lo que no cubre la caja se ve en el cuadre del grupo.
                        Text("Vendido ($groupName) ${sold.fmt(0)}" +
                                (if (restaurant > 0) " · restaurante ${restaurant.fmt(0)}" else "") +
                                (if (staff > 0) " · colaboradores ${staff.fmt(0)}" else "") +
                                (if (waste > 0) " · sin cobrar ${waste.fmt(0)}" else ""),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (waste > 0) BrandColors.AccentDeep else BrandColors.Primary)
                    }
                }
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = countedText,
                    onValueChange = {
                        if (readOnly || countLocked) return@OutlinedTextField
                        countedText = it.filter { c -> c.isDigit() || c == '.' }
                        val newParsed = countedText.toDecimalOrNull()
                        emit(
                            if (isNewCount) line.copy(countedStock = newParsed ?: 0.0, counted = newParsed != null)
                            else line.copy(countedStock = newParsed ?: 0.0)
                        )
                    },
                    placeholder = { Text(if (blind) "?" else "0") },
                    singleLine = true,
                    readOnly = readOnly || countLocked,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.width(84.dp)
                )
            }
            val canPack = packs.isNotEmpty() && !readOnly && !countLocked
            if ((blind && !line.counted) || canPack) Row(verticalAlignment = Alignment.CenterVertically) {
                if (blind && !line.counted) TextButton(onClick = {
                    countedText = "0"
                    emit(line.copy(countedStock = 0.0, counted = true))
                }) { Text("No hay ninguno") }
                // Se vende en bolsa: se cuentan bolsas y sueltas y el sistema suma las unidades.
                if (canPack) TextButton(onClick = { packDialog = true }) {
                    Text("Contar en ${packs.joinToString(" / ") { it.first.substringBefore(' ').lowercase() }}")
                }
            }
            if (!blind && waste > 0 && groupName == null) {
                Spacer(Modifier.height(6.dp))
                ReasonPicker(
                    selected = line.reason,
                    onSelect = { reason -> emit(line.copy(reason = reason)) },
                    enabled = !readOnly
                )
                Spacer(Modifier.height(4.dp))
                val noteRequired = BreadCountReason.needsNote(line.reason)
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { if (!readOnly) noteText = it },
                    label = { Text(if (noteRequired) "¿Qué pasó? *" else "Nota (opcional)") },
                    isError = noteRequired && noteText.isBlank() && !readOnly,
                    singleLine = true,
                    readOnly = readOnly,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private fun formatTimestamp(millis: Long?): String {
    if (millis == null || millis == 0L) return ""
    val dt = Instant.fromEpochMilliseconds(millis)
        .toLocalDateTime(TimeZone.currentSystemDefault())
    val d  = dt.dayOfMonth.toString().padStart(2, '0')
    val m  = dt.monthNumber.toString().padStart(2, '0')
    val y  = dt.year.toString().padStart(4, '0')
    val h  = dt.hour.toString().padStart(2, '0')
    val mi = dt.minute.toString().padStart(2, '0')
    return "$d/$m/$y $h:$mi"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReasonPicker(selected: String, onSelect: (String) -> Unit, enabled: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = !expanded }
    ) {
        OutlinedTextField(
            value = if (selected.isBlank()) "" else BreadCountReason.label(selected),
            onValueChange = {},
            readOnly = true,
            label = { Text("Razón *") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            isError = selected.isBlank(),
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            BreadCountReason.SHORTAGE_REASONS.forEach { code ->
                DropdownMenuItem(
                    text = { Text(BreadCountReason.label(code)) },
                    onClick = { onSelect(code); expanded = false }
                )
            }
        }
    }
}

@Composable
private fun BlindCountHelp(missing: Int, total: Int, onlyMissing: Boolean, onToggleOnlyMissing: () -> Unit) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = BrandColors.PrimaryContainer)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Contá lo que hay en el estante", fontWeight = FontWeight.SemiBold, color = BrandColors.Primary)
            Text(
                "Hoy tocan $total productos: todo el pan de grupo, los que el sistema tiene en negativo, " +
                    "los caros y algunos al azar. Lo que no está en la lista no hace falta contarlo. " +
                    "Si no hay ninguno, tocá «No hay ninguno»: dejarlo vacío no cuenta como 0.",
                style = MaterialTheme.typography.bodySmall,
                color = BrandColors.TextSlate
            )
            if (missing > 0) TextButton(onClick = onToggleOnlyMissing) {
                Text(if (onlyMissing) "Ver todos" else "Ver solo los $missing que faltan")
            } else Text("Ya contaste todos.", style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold, color = BrandColors.Success)
        }
    }
}

/**
 * Contar un pan que está en bolsas o cajitas: cuántas de cada una y cuántas sueltas. El
 * inventario va en unidades, así que lo que se guarda es la suma (3 bolsas x5 + 2 = 17).
 */
@Composable
private fun PackCountDialog(
    productName: String,
    packs: List<Pair<String, Double>>,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    val counts = remember { mutableStateListOf(*Array(packs.size) { "" }) }
    var loose by remember { mutableStateOf("") }
    val total = packs.indices.sumOf { i -> (counts[i].toDecimalOrNull() ?: 0.0) * packs[i].second } +
        (loose.toDecimalOrNull() ?: 0.0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(productName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                packs.forEachIndexed { i, (name, _) ->
                    OutlinedTextField(
                        value = counts[i],
                        onValueChange = { v -> counts[i] = v.filter { it.isDigit() } },
                        label = { Text(name) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = loose,
                    onValueChange = { v -> loose = v.filter { it.isDigit() } },
                    label = { Text("Sueltas") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Total: ${total.fmt(0)} unidades", fontWeight = FontWeight.SemiBold,
                    color = BrandColors.Primary)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(total) }) { Text("Usar ${total.fmt(0)}") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
