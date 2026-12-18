package com.bakery.erp.presentation.pacheria

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.ProductionArea
import com.bakery.erp.model.PitaColor
import com.bakery.erp.ui.theme.PitaDot
import com.bakery.erp.ui.theme.PitaStripe
import com.bakery.erp.ui.theme.pitaRowTint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import com.bakery.erp.model.ProductionLotStatus
import com.bakery.erp.model.User
import com.bakery.erp.model.pacheriaLotId
import com.bakery.erp.presentation.production.ProductionViewModel
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * La pantalla de las pacheras: los próximos días de reparto con lo que pidieron todas las
 * sucursales. "Armar lote" junta esos pedidos en el lote del día; desde ahí es la misma Lista
 * de Producción del pan (receta escalada, conteo, terminar y descontar), solo que de paches.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PacheriaScreen(
    user: User?,
    onNavigateBack: () -> Unit,
    onOpenLot: (lotId: String) -> Unit,
    onOpenOrderSheet: (() -> Unit)?,
    viewModel: PacheriaViewModel,
    productionViewModel: ProductionViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val prodState by productionViewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(user?.id) { user?.let { u -> u.orgId?.let { viewModel.start(it, u) } } }
    LaunchedEffect(state.plant?.id) { if (state.plant != null) viewModel.loadProduction() }
    LaunchedEffect(prodState.createdAreaLotId) {
        prodState.createdAreaLotId?.let { id ->
            productionViewModel.clearCreatedAreaLot()
            viewModel.loadProduction()
            onOpenLot(id)
        }
    }
    LaunchedEffect(state.error, prodState.error) {
        val text = state.error ?: prodState.error ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.clearMessages()
        productionViewModel.clearError()
    }

    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text("Pachería") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
                },
                actions = {
                    IconButton(onClick = viewModel::loadProduction) { Icon(Icons.Default.Refresh, "Actualizar") }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = BrandColors.Ivory
    ) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            when {
                state.isLoading && state.plant == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.plant == null -> Text(
                    "No hay planta de pachería: marca los paches como \"Pachería\" en Productos y " +
                        "asígnalos a Bombero en Sucursales.",
                    color = BrandColors.MutedSlate, modifier = Modifier.padding(24.dp)
                )
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (onOpenOrderSheet != null) item {
                        OutlinedButton(onClick = onOpenOrderSheet, modifier = Modifier.fillMaxWidth()) {
                            Text("Ver / hacer pedido de paches de una sucursal")
                        }
                    }
                    if (state.isProductionLoading && state.production.isEmpty()) item {
                        CircularProgressIndicator(Modifier.padding(24.dp))
                    }
                    if (!state.isProductionLoading && state.production.isEmpty()) item {
                        Text("No hay días de reparto próximos.", color = BrandColors.MutedSlate)
                    }
                    items(state.production, key = { it.date.toString() }) { day ->
                        ProductionDayCard(
                            day = day,
                            productName = { id -> state.products.firstOrNull { it.id == id }?.name ?: "Producto" },
                            pitaOf = { id -> state.products.firstOrNull { it.id == id }?.pitaColor.orEmpty() },
                            productOrder = state.products.map { it.id },
                            canBuild = state.canBuildLots,
                            onBuild = {
                                val plant = state.plant ?: return@ProductionDayCard
                                val u = user ?: return@ProductionDayCard
                                productionViewModel.createAreaLot(
                                    companyId = u.orgId ?: return@ProductionDayCard,
                                    currentUser = u,
                                    plant = plant,
                                    delivery = day.date.atStartOfDayIn(TimeZone.currentSystemDefault()).toEpochMilliseconds(),
                                    area = ProductionArea.PACHERIA,
                                    lotId = pacheriaLotId(plant.id, day.date),
                                    products = state.products
                                )
                            },
                            onOpen = { day.lot?.let { onOpenLot(it.id) } }
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
        LoadingOverlay(visible = prodState.isCreatingAreaLot, message = "Armando el lote…")
    }
}

@Composable
private fun ProductionDayCard(
    day: PacheriaProductionDay,
    productName: (String) -> String,
    pitaOf: (String) -> String,
    productOrder: List<String>,
    canBuild: Boolean,
    onBuild: () -> Unit,
    onOpen: () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Para el ${dayLabel(day.date)}", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = BrandColors.Primary)
                    day.startMillis?.let { Text("Empiezan ${startLabel(it)}", color = BrandColors.MutedSlate,
                        style = MaterialTheme.typography.bodySmall) }
                }
                val lot = day.lot
                when {
                    lot == null -> BrandChip("Sin armar", ChipTone.NEUTRAL)
                    lot.status == ProductionLotStatus.OPEN -> BrandChip("Lote armado", ChipTone.INFO)
                    lot.status == ProductionLotStatus.IN_PROGRESS -> BrandChip("Haciendo", ChipTone.PROGRESS)
                    lot.status == ProductionLotStatus.COMPLETED -> BrandChip("Terminado", ChipTone.SUCCESS)
                }
            }
            if (day.totals.isEmpty()) {
                Text("Ninguna sucursal ha pedido todavía.", color = BrandColors.MutedSlate)
            } else {
                val ordered = day.totals.entries.sortedBy { e -> productOrder.indexOf(e.key).let { if (it < 0) Int.MAX_VALUE else it } }
                ordered.forEach { (id, qty) ->
                    val pita = pitaOf(id)
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
                            .background(pitaRowTint(pita), RoundedCornerShape(6.dp)).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PitaStripe(pita)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(productName(id), color = BrandColors.TextSlate)
                            if (pita.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                                PitaDot(pita, size = 12.dp)
                                Spacer(Modifier.width(4.dp))
                                Text("Pita ${PitaColor.label(pita).lowercase()}",
                                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Text(qty.toLong().toString(), fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium, color = BrandColors.TextSlate)
                    }
                }
                HorizontalDivider(color = BrandColors.ChartTrack)
                Row(Modifier.fillMaxWidth()) {
                    Text("Total", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Text("${day.totalPieces.toLong()} paches", fontWeight = FontWeight.Bold)
                }
                Text(day.byBranch.joinToString(" · ") { "${it.first} ${it.second.toLong()}" },
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
            }
            // Pedirlos es de la sucursal, pero quien arma el lote tiene que saberlo antes.
            if (day.missingDeposits.isNotEmpty()) {
                Text(
                    "Encargos de clientes sin confirmar en el pedido: " +
                        day.missingDeposits.joinToString(" · ") { "${it.first} ${it.second}" } +
                        ". La sucursal debe abrir su pedido de paches y guardarlo antes de armar el lote.",
                    color = BrandColors.AccentDeep, style = MaterialTheme.typography.bodySmall
                )
            }
            when {
                day.lot != null -> Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text("Abrir lote") }
                day.totals.isNotEmpty() && canBuild -> Button(onClick = onBuild, modifier = Modifier.fillMaxWidth()) {
                    Text("Armar lote con lo pedido")
                }
            }
        }
    }
}

internal fun startLabel(millis: Long): String {
    val dt = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    val h = dt.hour % 12
    val hour = if (h == 0) 12 else h
    val ampm = if (dt.hour < 12) "a. m." else "p. m."
    return "${dayLabel(dt.date)} · $hour:${dt.minute.toString().padStart(2, '0')} $ampm"
}
