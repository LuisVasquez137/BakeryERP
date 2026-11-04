package com.bakery.erp.presentation.finishedStock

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.FinishedMovementType
import com.bakery.erp.model.FinishedStockMovement
import com.bakery.erp.model.KardexRow
import com.bakery.erp.model.buildKardexTable
import com.bakery.erp.model.Permission
import com.bakery.erp.model.hasPermission
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.util.fmt
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import com.bakery.erp.ui.theme.BrandColors.Primary as DeepSeaBlue
import com.bakery.erp.ui.theme.BrandColors.Ivory as WarmIvory
import com.bakery.erp.ui.theme.BrandColors


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinishedStockMovementListScreen(
    branchId: String,
    productId: String,
    onNavigateBack: () -> Unit,
    authViewModel: AuthViewModel,
    viewModel: FinishedStockViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val authState by authViewModel.uiState.collectAsState()
    val user = authState.user
    val companyId = user?.orgId ?: ""
    val canSeeValue = user?.hasPermission(Permission.VIEW_DISPATCH_VALUE) == true
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(companyId, branchId, productId) {
        if (companyId.isNotEmpty()) viewModel.loadMovements(companyId, branchId, productId)
    }
    LaunchedEffect(state.error) {
        state.error?.let { snackbarHostState.showSnackbar(it); viewModel.clearError() }
    }

    val productName = remember(state.movements, state.stocks, productId) {
        state.stocks.firstOrNull { it.productId == productId && it.branchId == branchId }?.productName
            ?: state.movements.firstOrNull { it.productId == productId }?.productName
            ?: "(Producto)"
    }
    val currentStock = remember(state.stocks, productId, branchId) {
        state.stocks.firstOrNull { it.productId == productId && it.branchId == branchId }
    }

    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text("Kardex", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DeepSeaBlue,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = WarmIvory
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            AdaptiveContainer {
                Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {

                    // Header con producto + stock actual
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = DeepSeaBlue)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(productName, style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold, color = Color.White)
                            Text(
                                "Stock actual: ${currentStock?.currentStock?.fmt(0) ?: "—"}" +
                                    if (canSeeValue && currentStock != null && currentStock.avgUnitCost > 0)
                                        " · costo Q${currentStock.avgUnitCost.fmt(2)} c/u" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    val table = remember(state.movements, currentStock) {
                        buildKardexTable(state.movements, currentStock?.currentStock)
                    }

                    when {
                        state.isMovementsLoading ->
                            CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                        state.movements.isEmpty() ->
                            EmptyKardex()
                        else -> {
                            if (table.unexplained != 0.0) {
                                Text(
                                    "Ojo: la existencia guardada no cuadra con este historial por " +
                                        "${if (table.unexplained > 0) "+" else ""}${table.unexplained.fmt(0)}. " +
                                        "El historial suma ${table.kardexBalance.fmt(0)}.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BrandColors.Danger,
                                    modifier = Modifier.fillMaxWidth()
                                        .background(BrandColors.DangerSoft, RoundedCornerShape(8.dp))
                                        .padding(10.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                            Card(
                                modifier = Modifier.fillMaxSize(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White),
                                elevation = CardDefaults.cardElevation(1.dp)
                            ) {
                                KardexHeaderRow()
                                HorizontalDivider(color = BrandColors.ChartTrack)
                                LazyColumn(modifier = Modifier.fillMaxSize()) {
                                    items(table.rows, key = { it.movement.id }) { row ->
                                        KardexTableRow(row = row, canSeeValue = canSeeValue)
                                        HorizontalDivider(color = BrandColors.ChartTrack)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val NumberColumn = 54.dp

@Composable
private fun KardexHeaderRow() {
    Row(
        modifier = Modifier.fillMaxWidth().background(BrandColors.PrimaryContainer)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeaderCell("Movimiento", Modifier.weight(1f), TextAlign.Start)
        HeaderCell("Había", Modifier.width(NumberColumn))
        HeaderCell("Cambio", Modifier.width(NumberColumn))
        HeaderCell("Quedó", Modifier.width(NumberColumn))
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier, align: TextAlign = TextAlign.End) {
    Text(text, modifier = modifier, textAlign = align, style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold, color = BrandColors.Primary)
}

@Composable
private fun KardexTableRow(row: KardexRow, canSeeValue: Boolean) {
    val m = row.movement
    val color = movementColor(m)
    val wentNegative = row.after < 0
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(if (wentNegative) BrandColors.DangerSoft else Color.White)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(Modifier.weight(1f)) {
            Text(FinishedMovementType.label(m.type), style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold, color = color)
            Text(formatDateTime(m.createdAt), style = MaterialTheme.typography.labelSmall,
                color = BrandColors.MutedSlate)
            if (m.createdByUserName.isNotEmpty()) {
                Text(m.createdByUserName, style = MaterialTheme.typography.labelSmall,
                    color = BrandColors.MutedSlate, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!m.reason.isNullOrBlank()) {
                Text(m.reason, style = MaterialTheme.typography.labelSmall, color = BrandColors.TextSlate)
            }
            if (canSeeValue && m.unitPriceAtMovement > 0) {
                Text("Q${m.unitPriceAtMovement.fmt(2)} c/u", style = MaterialTheme.typography.labelSmall,
                    color = BrandColors.MutedSlate)
            }
        }
        NumberCell(row.before.fmt(0), BrandColors.MutedSlate, FontWeight.Normal, row.before < 0)
        NumberCell("${if (m.quantity > 0) "+" else ""}${m.quantity.fmt(0)}", color, FontWeight.SemiBold, false)
        NumberCell(row.after.fmt(0), if (wentNegative) BrandColors.Danger else BrandColors.TextSlate,
            FontWeight.Bold, wentNegative)
    }
}

@Composable
private fun NumberCell(text: String, color: Color, weight: FontWeight, negative: Boolean) {
    Text(
        text,
        modifier = Modifier.width(NumberColumn),
        textAlign = TextAlign.End,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = weight,
        color = if (negative) BrandColors.Danger else color
    )
}

/** Un color por familia: entra (verde), venta (azul), pérdida (rojo), lo demás (teal). */
private fun movementColor(m: FinishedStockMovement): Color = when (m.type) {
    FinishedMovementType.RECEPCION, FinishedMovementType.DEVOLUCION -> BrandColors.Success
    FinishedMovementType.VENTA -> BrandColors.Primary
    FinishedMovementType.MERMA, FinishedMovementType.ACCIDENTE -> BrandColors.Danger
    else -> if (m.quantity > 0) BrandColors.Success else BrandColors.Teal
}

@Composable
private fun EmptyKardex() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.History, null, modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(10.dp))
        Text("Sin movimientos", style = MaterialTheme.typography.titleSmall)
        Text(
            "Aparecerán cuando se reciba un despacho o registres mermas y ajustes.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatDateTime(millis: Long): String {
    if (millis == 0L) return "—"
    val tz = TimeZone.currentSystemDefault()
    val ld: LocalDateTime = Instant.fromEpochMilliseconds(millis).toLocalDateTime(tz)
    val dd = ld.date.dayOfMonth.toString().padStart(2, '0')
    val mm = ld.date.monthNumber.toString().padStart(2, '0')
    val hh = ld.hour.toString().padStart(2, '0')
    val mi = ld.minute.toString().padStart(2, '0')
    return "$dd/$mm/${ld.date.year} $hh:$mi"
}
