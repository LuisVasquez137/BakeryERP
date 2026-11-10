package com.bakery.erp.presentation.reports.shortages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.domain.report.CountShortageNight
import com.bakery.erp.domain.report.CountShortageTotals
import com.bakery.erp.domain.report.isUnexplainedReason
import com.bakery.erp.model.BreadCountReason
import com.bakery.erp.presentation.reports.shared.BranchFilterRow
import com.bakery.erp.presentation.reports.shared.KpiTile
import com.bakery.erp.presentation.reports.shared.PeriodNavigator
import com.bakery.erp.presentation.reports.shared.ReportSection
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtMoney

private val MONTHS = listOf(
    "Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio",
    "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre"
)

/**
 * Faltantes del conteo de pan: cada noche con lo que faltó, su razón, la nota y quién contó.
 * Lo que la encargada sabe que se revisa (aviso en el conteo); acá es donde se revisa.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CountShortageReportScreen(
    companyId: String,
    onNavigateBack: () -> Unit,
    onOpenCount: (countId: String) -> Unit,
    viewModel: CountShortageViewModel
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(companyId) { if (companyId.isNotEmpty()) viewModel.load(companyId) }
    val report = state.report

    Scaffold(
        containerColor = BrandColors.Ivory,
        topBar = {
            BrandTopAppBar(
                title = { Text("Faltantes del conteo", color = Color.White, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandColors.Primary)
            )
        }
    ) { padding ->
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "period") {
                    PeriodNavigator(
                        label = "${MONTHS.getOrElse(state.month - 1) { "" }} ${state.year}",
                        onPrev = { viewModel.shiftMonth(-1) },
                        onNext = { viewModel.shiftMonth(1) }
                    )
                    BranchFilterRow(
                        branches = state.branches,
                        selectedBranchId = state.branchId,
                        onSelect = { viewModel.selectBranch(it) }
                    )
                }
                state.error?.let { err ->
                    item(key = "error") { Text(err, color = BrandColors.Danger, style = MaterialTheme.typography.bodySmall) }
                }
                if (state.isLoading) {
                    item(key = "loading") {
                        Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    return@LazyColumn
                }
                item(key = "kpis") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiTile("Faltó (a costo)", "Q ${report.totalValue.fmtMoney(2)}", Icons.Default.Payments,
                            color = BrandColors.Danger, modifier = Modifier.weight(1f))
                        KpiTile("Unidades", report.totalUnits.fmt(0), Icons.Default.Inventory2,
                            modifier = Modifier.weight(1f))
                        KpiTile("Noches con faltante", "${report.nights.size} de ${report.countedNights}",
                            Icons.Default.NightsStay, modifier = Modifier.weight(1f))
                    }
                }
                if (report.uncostedProducts.isNotEmpty()) item(key = "uncosted") {
                    ReportSection(
                        "Faltaron sin costo cargado",
                        "No suman al total ni al aviso de Q50. Cargue su costo en el producto."
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            report.uncostedProducts.forEach { (name, units) ->
                                Row(Modifier.fillMaxWidth()) {
                                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    Text("${units.fmt(0)} u.", style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold, color = BrandColors.AccentDeep)
                                }
                            }
                        }
                    }
                }
                if (report.signals.isNotEmpty()) item(key = "signals") {
                    ReportSection("Para revisar", "Patrones del mes que conviene preguntar") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            report.signals.forEach { s ->
                                Column {
                                    Text(s.title, fontWeight = FontWeight.SemiBold, color = BrandColors.AccentDeep,
                                        style = MaterialTheme.typography.bodyMedium)
                                    Text(s.detail, style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
                                }
                            }
                        }
                    }
                }
                if (report.byPerson.isNotEmpty()) item(key = "byPerson") {
                    ReportSection("Por quien contó", "Sin explicar = «Desconocido» u «Otro»") {
                        TotalsTable(report.byPerson)
                    }
                }
                if (state.branchId == null && report.byBranch.size > 1) item(key = "byBranch") {
                    ReportSection("Por sucursal") { TotalsTable(report.byBranch) }
                }
                if (report.nights.isEmpty() && report.countedNights > 0) item(key = "clean") {
                    Text("Ningún conteo del mes tuvo faltante.", color = BrandColors.Success,
                        fontWeight = FontWeight.SemiBold)
                }
                if (report.countedNights == 0) item(key = "empty") {
                    Text("No hay conteos cerrados en este mes.", color = BrandColors.TextSlate)
                }
                if (report.nights.isNotEmpty()) item(key = "detailHdr") {
                    Text("Cada noche", fontWeight = FontWeight.Bold, color = BrandColors.TextSlate,
                        style = MaterialTheme.typography.titleSmall)
                }
                items(report.nights, key = { it.countId }) { night ->
                    NightCard(night, onClick = { onOpenCount(night.countId) })
                }
            }
        }
    }
}

@Composable
private fun TotalsTable(rows: List<CountShortageTotals>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text("", Modifier.weight(1.6f))
            Header("Noches", Modifier.weight(0.9f))
            Header("Faltó", Modifier.weight(1f))
            Header("Sin explicar", Modifier.weight(1.1f))
        }
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(r.name, Modifier.weight(1.6f), style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 2)
                Text("${r.nightsWithShortage}/${r.nights}", Modifier.weight(0.9f),
                    style = MaterialTheme.typography.bodySmall)
                Text("Q ${r.totalValue.fmtMoney(2)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text(
                    if (r.totalValue > 0) "${(r.unexplainedShare * 100).fmt(0)}%" else "—",
                    Modifier.weight(1.1f),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (r.unexplainedShare >= 0.4) FontWeight.Bold else FontWeight.Normal,
                    color = if (r.unexplainedShare >= 0.4) BrandColors.AccentDeep else BrandColors.TextSlate
                )
            }
        }
    }
}

@Composable
private fun Header(text: String, modifier: Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
}

@Composable
private fun NightCard(night: CountShortageNight, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${dayLabel(night.countDate)} · ${night.branchName}", fontWeight = FontWeight.SemiBold,
                        color = BrandColors.TextSlate)
                    Text("Contó ${night.countedByUserName}", style = MaterialTheme.typography.labelSmall,
                        color = BrandColors.MutedSlate)
                }
                Text("Q ${night.totalValue.fmtMoney(2)}", fontWeight = FontWeight.Bold,
                    color = if (night.totalValue > 50.0) BrandColors.Danger else BrandColors.TextSlate)
            }
            HorizontalDivider(color = BrandColors.Primary.copy(alpha = 0.08f))
            night.lines.forEach { l ->
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${l.units.fmt(0)} × ${l.productName}", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall)
                        BrandChip(BreadCountReason.label(l.reason),
                            if (isUnexplainedReason(l.reason)) ChipTone.ATTENTION else ChipTone.NEUTRAL)
                        Text(if (l.hasCost) "Q ${l.value.fmtMoney(2)}" else "sin costo",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (l.hasCost) BrandColors.TextSlate else BrandColors.AccentDeep)
                    }
                    if (l.note.isNotBlank()) Text("“${l.note}”", style = MaterialTheme.typography.labelSmall,
                        color = BrandColors.TextSlate)
                }
            }
        }
    }
}

/** yyyy-MM-dd → dd/MM. */
private fun dayLabel(date: String): String =
    if (date.length >= 10) "${date.substring(8, 10)}/${date.substring(5, 7)}" else date
