package com.bakery.erp.presentation.pacheria

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import com.bakery.erp.model.deliverableItems
import com.bakery.erp.model.deliveryDayLabel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.PacheriaDayAccess
import com.bakery.erp.model.PitaColor
import com.bakery.erp.ui.theme.PitaDot
import com.bakery.erp.ui.theme.PitaStripe
import com.bakery.erp.ui.theme.pitaRowTint
import androidx.compose.foundation.layout.IntrinsicSize
import com.bakery.erp.model.User
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

private val QtyCol = 84.dp

/**
 * La hoja semanal de paches de una sucursal: una fila por sabor y una columna por día de reparto
 * (jueves y sábado). Se llena el sábado anterior; cada día se puede cambiar hasta su cierre.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PacheriaOrderScreen(
    user: User?,
    onNavigateBack: () -> Unit,
    viewModel: PacheriaViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(user?.id) { user?.let { u -> u.orgId?.let { viewModel.start(it, u) } } }
    LaunchedEffect(state.message, state.error) {
        val text = state.error ?: state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.clearMessages()
    }

    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text("Pedido de paches") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
                }
            )
        },
        bottomBar = {
            if (state.days.any { it.access == PacheriaDayAccess.EDITABLE }) {
                Surface(shadowElevation = 6.dp, color = Color.White) {
                    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), contentAlignment = Alignment.Center) {
                        Button(
                            onClick = viewModel::save,
                            enabled = state.hasChanges && !state.isSaving,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                        ) { Text("Guardar pedido") }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = BrandColors.Ivory
    ) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            when {
                state.isLoading && state.days.isEmpty() ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.products.isEmpty() -> EmptyNote(
                    "Todavía no hay paches en el catálogo. En Productos, marca \"Pachería\" en " +
                        "\"¿Quién lo hace?\" de cada sabor."
                )
                state.plant == null -> EmptyNote(
                    "Asigna los paches a la planta que los hace (Bombero) en Sucursales → productos " +
                        "asignados. Así el pedido sabe a dónde va."
                )
                state.sellingBranches.isEmpty() && state.customers.isEmpty() ->
                    EmptyNote("No tienes una sucursal que venda asignada.")
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (state.sellingBranches.size + state.customers.size > 1) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.sellingBranches.forEach { b ->
                                FilterChip(
                                    selected = b.id == state.selectedBranchId,
                                    onClick = { viewModel.selectBranch(b.id) },
                                    label = { Text(b.name) }
                                )
                            }
                            // Clientes que no son sucursal: su nota sale aparte en Despacho.
                            state.customers.forEach { c ->
                                FilterChip(
                                    selected = c.id == state.selectedCustomerId,
                                    onClick = { viewModel.selectCustomer(c.id) },
                                    label = { Text("${c.name} · cliente") }
                                )
                            }
                        }
                    }
                    if (!state.hasTarget) {
                        Text(if (state.customers.isEmpty()) "Elige la sucursal." else "Elige la sucursal o el cliente.",
                            color = BrandColors.MutedSlate)
                        return@Column
                    }
                    state.selectedCustomer?.let { c ->
                        Text(
                            "Pedido de ${c.name}: lo hace Bombero, se empaca aparte y al entregarlo se carga a su " +
                                "crédito${c.priceListName.ifBlank { null }?.let { " (lista $it)" }.orEmpty()}.",
                            style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                        )
                    }
                    WeekHeader(state, onMove = viewModel::moveWeek)
                    state.days.forEach { day ->
                        DayStatus(day, state)
                        DayDeposits(day, onAnswer = { included -> viewModel.answerDeposits(day.date, included) })
                    }
                    OrderSheet(state, onChange = viewModel::setQuantity)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
        LoadingOverlay(visible = state.isSaving, message = "Guardando…")
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, color = BrandColors.MutedSlate, modifier = Modifier.padding(24.dp))
}

@Composable
private fun WeekHeader(state: PacheriaUiState, onMove: (Int) -> Unit) {
    val monday = state.weekMonday ?: return
    val sunday = monday.plus(DatePeriod(days = 6))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onMove(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Semana anterior") }
        Text(
            "Semana del ${monday.dayOfMonth} al ${dayLabel(sunday).substringAfter(' ')}",
            Modifier.weight(1f), textAlign = TextAlign.Center,
            fontWeight = FontWeight.SemiBold, color = BrandColors.Primary
        )
        IconButton(onClick = { onMove(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Semana siguiente") }
    }
}

@Composable
private fun DayStatus(day: PacheriaOrderDay, state: PacheriaUiState) {
    val (text, tone) = when (day.access) {
        // Desde el 13 nov: se cambia hasta que las pacheras arman el lote.
        PacheriaDayAccess.EDITABLE -> "Se puede cambiar hasta que armen el lote" to ChipTone.SUCCESS
        PacheriaDayAccess.LOCKED_BY_CUTOFF -> "Cerrado: ya no se puede cambiar" to ChipTone.NEUTRAL
        PacheriaDayAccess.LOCKED_IN_PRODUCTION -> "En la pachería: ya armaron el lote" to ChipTone.PROGRESS
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(dayLabel(day.date).replaceFirstChar { it.uppercase() }, Modifier.weight(1f),
            fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
        BrandChip(text, tone)
    }
}

/** Los encargos con anticipo de ese día: cuántos paches suman y los que falta detallar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayDeposits(day: PacheriaOrderDay, onAnswer: (alreadyIncluded: Boolean) -> Unit) {
    val undetailed = day.undetailedDeposits
    val units = day.totalDepositUnits
    if (day.access != PacheriaDayAccess.EDITABLE || (units == 0 && undetailed.isEmpty() && !day.depositsChanged)) return
    var listOpen by remember(day.date) { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(12.dp), color = BrandColors.PrimaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Encargos de clientes: $units paches", Modifier.weight(1f),
                    fontWeight = FontWeight.SemiBold, color = BrandColors.Primary)
                if (units > 0 || undetailed.isNotEmpty()) TextButton(onClick = { listOpen = true }) { Text("Ver") }
            }
            when {
                day.needsDepositAnswer -> {
                    Text("Este pedido se guardó sin separar los encargos. ¿Ya los habían contado?",
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onAnswer(false) }) { Text("No, sumarlos") }
                        OutlinedButton(onClick = { onAnswer(true) }) { Text("Sí, ya van incluidos") }
                    }
                }
                day.depositsChanged ->
                    Text("Los encargos cambiaron y abajo ya está ajustado. Guarda el pedido para que quede.",
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.AccentDeep)
                units > 0 && !day.isActive ->
                    Text("Ya están sumados abajo. Agrega lo de la vitrina y guarda el pedido.",
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
                units > 0 ->
                    Text("Ya van incluidos en el pedido.",
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
            }
            if (undetailed.isNotEmpty()) {
                Text(
                    (if (undetailed.size == 1) "1 encargo solo tiene descripción y no se suma."
                    else "${undetailed.size} encargos solo tienen descripción y no se suman.") +
                        " En la caja, Anticipos pendientes → Editar, ponles sus productos.",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.AccentDeep
                )
            }
        }
    }
    if (listOpen) {
        val tz = kotlinx.datetime.TimeZone.currentSystemDefault()
        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        AlertDialog(
            onDismissRequest = { listOpen = false },
            title = { Text("Encargos para el ${dayLabel(day.date)}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    (undetailed + day.detailedDeposits).forEach { d ->
                        Column {
                            Text("${d.folio} · ${d.customerName}", fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                            Text(d.description, style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
                            Text("Recoge " + deliveryDayLabel(d.deliveryAt, now, tz),
                                style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
                            if (d.deliverableItems().isEmpty()) BrandChip("Falta poner productos", ChipTone.PROGRESS)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { listOpen = false }) { Text("Cerrar") } }
        )
    }
}

@Composable
private fun OrderSheet(state: PacheriaUiState, onChange: (kotlinx.datetime.LocalDate, String, String) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
        Row(
            Modifier.fillMaxWidth().background(BrandColors.PrimaryContainer).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Sabor", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = BrandColors.Primary)
            state.days.forEach { d ->
                Text(
                    "${dayName(d.date).take(3).replaceFirstChar { it.uppercase() }} ${d.date.dayOfMonth}",
                    Modifier.width(QtyCol), textAlign = TextAlign.Center,
                    fontWeight = FontWeight.SemiBold, color = BrandColors.Primary
                )
            }
        }
        state.products.forEach { p ->
            // Como la hoja de Excel de siempre: cada fila del color de su pita (franja + tinte).
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(pitaRowTint(p.pitaColor))
                    .padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PitaStripe(p.pitaColor, Modifier.padding(vertical = 2.dp))
                Spacer(Modifier.width(10.dp))
                // Sin precio: a quien pide le importa cuántos llegan, no cuánto valen.
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    Text(p.name, color = BrandColors.TextSlate)
                    if (p.pitaColor.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                        PitaDot(p.pitaColor, size = 12.dp)
                        Spacer(Modifier.width(4.dp))
                        Text("Pita ${PitaColor.label(p.pitaColor).lowercase()}",
                            color = BrandColors.MutedSlate, style = MaterialTheme.typography.labelSmall)
                    }
                }
                state.days.forEach { d ->
                    val value = state.drafts[d.date]?.get(p.id).orEmpty()
                    Column(Modifier.width(QtyCol).padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        if (d.access == PacheriaDayAccess.EDITABLE) {
                            OutlinedTextField(
                                value = value,
                                onValueChange = { onChange(d.date, p.id, it) },
                                singleLine = true,
                                placeholder = {
                                    Text("0", Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center),
                                // Fondo blanco: el número se lee igual sobre cualquier color de pita.
                                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = Color.White, unfocusedContainerColor = Color.White
                                )
                            )
                        } else {
                            Text(value.ifEmpty { "—" }, color = BrandColors.MutedSlate)
                        }
                        val ordered = d.depositUnits[p.id] ?: 0
                        if (ordered > 0) {
                            // Menos de lo encargado se puede (quizá queda en tienda), pero se nota.
                            val short = d.depositsSettled && (value.toQty() ?: 0.0) < ordered
                            Text("$ordered encargo", style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                fontWeight = if (short) FontWeight.Bold else FontWeight.Normal,
                                color = if (short) BrandColors.AccentDeep else BrandColors.MutedSlate)
                        }
                    }
                }
            }
            HorizontalDivider(color = BrandColors.ChartTrack)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Total", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = BrandColors.TextSlate)
            state.days.forEach { d ->
                val draft = state.drafts[d.date].orEmpty()
                val pieces = state.products.sumOf { draft[it.id]?.toQty() ?: 0.0 }
                Column(Modifier.width(QtyCol), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(pieces.toLong().toString(), fontWeight = FontWeight.Bold, color = BrandColors.TextSlate)
                    Text("paches", color = BrandColors.MutedSlate, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
