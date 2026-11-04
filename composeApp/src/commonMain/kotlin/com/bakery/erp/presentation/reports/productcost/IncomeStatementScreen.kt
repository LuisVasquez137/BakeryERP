package com.bakery.erp.presentation.reports.productcost

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.domain.BreakEvenPace
import com.bakery.erp.domain.IncomeStatement
import com.bakery.erp.model.Permission
import com.bakery.erp.model.User
import com.bakery.erp.model.formatPeriodLabel
import com.bakery.erp.model.hasPermission
import com.bakery.erp.presentation.reports.shared.ReportSurface
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmtMoney

/**
 * Estado de resultados de la empresa y punto de equilibrio. Usa el mismo cálculo que "Por
 * sucursal" ([BranchResultViewModel]), así la ganancia de aquí y el total de allá son el mismo
 * número.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncomeStatementScreen(
    user: User?,
    onNavigateBack: () -> Unit,
    onOpenBranches: () -> Unit,
    viewModel: BranchResultViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val companyId = user?.orgId.orEmpty()
    val canSeePay = user?.hasPermission(Permission.VIEW_EMPLOYEE_SALARY) == true
    viewModel.includePay = canSeePay
    LaunchedEffect(companyId, canSeePay) { if (companyId.isNotEmpty()) viewModel.load(companyId) }

    Scaffold(
        containerColor = ReportSurface,
        topBar = {
            BrandTopAppBar(
                title = { Text("Estado de resultados") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
                },
                actions = {
                    IconButton(onClick = { if (companyId.isNotEmpty()) viewModel.load(companyId) }) {
                        Icon(Icons.Default.Refresh, "Actualizar")
                    }
                }
            )
        }
    ) { padding ->
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!canSeePay) item { NoSalaryNotice() }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(viewModel.periodOptions) { p ->
                            FilterChip(p == state.period, { viewModel.load(companyId, p) }, label = { Text(formatPeriodLabel(p)) })
                        }
                    }
                }
                val st = state.statement
                when {
                    state.isLoading -> item {
                        Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() }
                    }
                    state.error != null -> item { Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error) }
                    st != null -> {
                        item { ProfitCard(st) }
                        state.pace?.let { p -> item { PaceCard(p) } }
                        item { BreakEvenCard(st) }
                        item { StatementCard(st) }
                        item {
                            Text(
                                "La materia prima y la reventa se cuentan en el mes en que se compraron: un mes en " +
                                    "que se llenó la bodega se ve peor y el siguiente mejor.",
                                style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                            )
                        }
                        item { TextButton(onClick = onOpenBranches) { Text("Ver lo que gana cada sucursal") } }
                    }
                }
            }
        }
    }
}

@Composable
private fun WhiteCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = Modifier.fillMaxWidth()
    ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() } }
}

@Composable
private fun ProfitCard(st: IncomeStatement) = WhiteCard {
    Text("Ganancia del mes", style = MaterialTheme.typography.labelLarge, color = BrandColors.MutedSlate)
    Text(
        "Q ${st.profit.fmtMoney(2)}",
        style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold,
        color = if (st.profit < 0) BrandColors.Danger else BrandColors.Primary
    )
    Text(
        "${st.profitPct.fmtMoney(1)} % de lo vendido · ventas Q ${st.sales.fmtMoney(2)}",
        style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate
    )
}

@Composable
private fun PaceCard(p: BreakEvenPace) = WhiteCard {
    Text("¿Cómo voy este mes?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = BrandColors.Primary)
    val progress = if (p.breakEven > 0) (p.sales / p.breakEven).toFloat().coerceIn(0f, 1f) else 0f
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp))
    Text(
        "Llevas Q ${p.sales.fmtMoney(2)} de Q ${p.breakEven.fmtMoney(2)} (día ${p.daysElapsed} de ${p.daysInMonth}).",
        style = MaterialTheme.typography.bodyMedium, color = BrandColors.TextSlate
    )
    BrandChip(
        if (p.ahead >= 0) "Vas Q ${p.ahead.fmtMoney(2)} arriba de lo necesario a hoy"
        else "Vas Q ${(-p.ahead).fmtMoney(2)} abajo de lo necesario a hoy",
        if (p.ahead >= 0) ChipTone.SUCCESS else ChipTone.DANGER
    )
    p.neededPerRemainingDay?.let {
        Text(
            if (it <= 0.0) "Ya cubriste los costos del mes: lo que vendas de aquí en adelante deja ganancia."
            else "Para llegar necesitas vender Q ${it.fmtMoney(2)} al día el resto del mes.",
            style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
        )
    }
}

@Composable
private fun BreakEvenCard(st: IncomeStatement) = WhiteCard {
    Text("Punto de equilibrio", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = BrandColors.Primary)
    val be = st.breakEven
    if (be == null) {
        Text(
            if (st.sales <= 0) "Todavía no hay ventas en el mes para calcularlo."
            else "Lo variable (materia prima, reventa, comisiones) se come toda la venta: no hay venta que alcance.",
            style = MaterialTheme.typography.bodyMedium, color = BrandColors.TextSlate
        )
    } else {
        Text("Q ${be.fmtMoney(2)} al mes para no ganar ni perder", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = BrandColors.TextSlate)
        Row2("Costos fijos del mes", st.fixedCosts)
        Row2("De cada Q 1 vendido quedan para los fijos", (st.contributionRatio ?: 0.0), prefix = "Q ")
    }
    if (st.fixedNotYetPosted > 0.009) {
        Text(
            "Incluye Q ${st.fixedNotYetPosted.fmtMoney(2)} de costos fijos que todavía no están anotados o pagados " +
                "este mes (Costos fijos y sueldo del dueño): no restan a la ganancia hasta que pasen.",
            style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
        )
    }
}

@Composable
private fun StatementCard(st: IncomeStatement) = WhiteCard {
    Text("Detalle", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = BrandColors.Primary)
    Row2("Ventas", st.sales, bold = true)
    Row2("Materia prima comprada", -st.rawMaterial)
    if (st.resale != 0.0) Row2("Productos de reventa", -st.resale)
    HorizontalDivider()
    Row2("Utilidad bruta (${st.grossMarginPct.fmtMoney(1)} %)", st.grossProfit, bold = true)
    val fixed = st.expenses.filter { it.fixed }
    val variable = st.expenses.filter { !it.fixed }
    if (fixed.isNotEmpty()) {
        Text("Fijos", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
        fixed.forEach { Row2(it.label, -it.amount) }
    }
    if (variable.isNotEmpty()) {
        Text("Variables", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
        variable.forEach { Row2(it.label, -it.amount) }
    }
    HorizontalDivider()
    Row2("Ganancia", st.profit, bold = true)
}

@Composable
private fun Row2(label: String, amount: Double, bold: Boolean = false, prefix: String? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, color = BrandColors.TextSlate)
        Text(
            if (prefix != null) "$prefix${amount.fmtMoney(2)}"
            else (if (amount < 0) "−Q ${(-amount).fmtMoney(2)}" else "Q ${amount.fmtMoney(2)}"),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            // Rojo solo para un total en pérdida: un gasto no está "roto".
            color = if (bold && amount < 0) BrandColors.Danger else BrandColors.TextSlate
        )
    }
}
