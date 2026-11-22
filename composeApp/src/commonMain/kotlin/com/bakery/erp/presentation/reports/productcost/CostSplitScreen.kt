package com.bakery.erp.presentation.reports.productcost

import com.bakery.erp.util.toDecimalOrNull
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.Branch
import com.bakery.erp.model.BranchCapability
import com.bakery.erp.model.BranchCostSplit
import com.bakery.erp.model.Permission
import com.bakery.erp.model.User
import com.bakery.erp.model.formatPeriodLabel
import com.bakery.erp.model.hasPermission
import com.bakery.erp.presentation.reports.shared.ReportPrimary
import com.bakery.erp.presentation.reports.shared.ReportSurface
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmtMoney
import com.bakery.erp.util.fmtTrim
import kotlinx.datetime.toLocalDateTime

/**
 * "Reparto de gastos" (12 nov 2026): por sucursal, en qué partes se va el gas de su cilindro
 * (pan, pachería, restaurante, tienda) y cuánta luz al mes es de la pachería. Son estimaciones
 * del dueño y se cambian cuando quiera; el costo estándar y el resultado por sucursal las usan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CostSplitScreen(
    user: User?,
    onNavigateBack: () -> Unit,
    viewModel: StandardCostViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val companyId = user?.orgId.orEmpty()
    val snackbar = remember { SnackbarHostState() }
    val canEdit = user?.hasPermission(Permission.MANAGE_PRICE_LISTS) == true
    LaunchedEffect(companyId) { if (companyId.isNotEmpty() && state.branches.isEmpty()) viewModel.load(companyId) }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); viewModel.clearMessage() } }
    LaunchedEffect(state.error) { state.error?.let { snackbar.showSnackbar(it); viewModel.clearError() } }

    Scaffold(
        containerColor = ReportSurface,
        topBar = {
            BrandTopAppBar(
                title = { Text("Reparto de gastos", color = Color.White, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ReportPrimary)
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            val splits = state.splits.associateBy { it.branchId }
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(
                        "Si un cilindro le da gas a varias cosas, dile al sistema cómo se reparte. Es una " +
                            "estimación: cámbiala cuando quieras. Se reparte lo que se anota con nombre " +
                            "\"Gas\" (no la gasolina). Sin reparto, el gas va a donde se anotó.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(state.branches, key = { it.id }) { b ->
                    SplitCard(
                        branch = b,
                        split = splits[b.id],
                        isPacheria = b.id == state.pacheriaBranchId,
                        monthGas = state.gasByBranch[b.id] ?: 0.0,
                        monthLabel = formatPeriodLabel(state.sourcePeriod),
                        canEdit = canEdit,
                        onSave = { s -> user?.let { viewModel.saveSplit(companyId, s, it) } }
                    )
                }
            }
            LoadingOverlay(visible = state.isSavingSplit, message = "Guardando...")
        }
    }
}

@Composable
private fun SplitCard(
    branch: Branch,
    split: BranchCostSplit?,
    isPacheria: Boolean,
    monthGas: Double,
    monthLabel: String,
    canEdit: Boolean,
    onSave: (BranchCostSplit) -> Unit
) {
    val produces = BranchCapability.CAN_PRODUCE in branch.capabilities
    val sells = BranchCapability.CAN_SELL in branch.capabilities
    fun txt(v: Double?) = v?.takeIf { it > 0.0 }?.fmtTrim(1) ?: ""
    var plant by remember(split) { mutableStateOf(txt(split?.gasPlantPercent)) }
    var pacheria by remember(split) { mutableStateOf(txt(split?.gasPacheriaPercent)) }
    var restaurant by remember(split) { mutableStateOf(txt(split?.gasRestaurantPercent)) }
    var store by remember(split) { mutableStateOf(txt(split?.gasStorePercent)) }
    var power by remember(split) { mutableStateOf(txt(split?.pacheriaPowerMonthly)) }
    // Paches sin lote: siempre del mes en curso (lo que se está haciendo sin sistema).
    val thisMonth = remember { currentMonthPeriod() }
    var manual by remember(split) { mutableStateOf(txt(split?.manualPachesFor(thisMonth))) }
    fun num(s: String) = s.toDecimalOrNull()?.coerceAtLeast(0.0) ?: 0.0

    val draft = BranchCostSplit(
        branchId = branch.id,
        branchName = branch.name,
        gasPlantPercent = if (produces) num(plant) else 0.0,
        gasPacheriaPercent = if (isPacheria) num(pacheria) else 0.0,
        gasRestaurantPercent = num(restaurant),
        gasStorePercent = if (sells) num(store) else 0.0,
        pacheriaPowerMonthly = if (isPacheria) num(power) else 0.0,
        // Vacío este mes no borra lo de otro mes: en diciembre se sigue usando lo de noviembre.
        manualPaches = when {
            isPacheria && num(manual) > 0.0 -> num(manual)
            split != null && split.manualPachesPeriod != thisMonth -> split.manualPaches
            else -> 0.0
        },
        manualPachesPeriod = when {
            isPacheria && num(manual) > 0.0 -> thisMonth
            split != null && split.manualPachesPeriod != thisMonth -> split.manualPachesPeriod
            else -> ""
        }
    )
    val total = draft.gasTotalPercent
    val totalOk = total == 0.0 || kotlin.math.abs(total - 100.0) < 0.01

    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(branch.name, fontWeight = FontWeight.Bold, color = BrandColors.Primary)
            Text(
                if (monthGas > 0.0) "Gas anotado en $monthLabel: Q ${monthGas.fmtMoney(2)}"
                else "Sin gas anotado en $monthLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text("Gas del cilindro (%)", style = MaterialTheme.typography.labelMedium)
            if (produces) PercentField("Pan (horno)", plant, canEdit) { plant = it }
            if (isPacheria) PercentField("Pachería", pacheria, canEdit) { pacheria = it }
            PercentField("Restaurante (cocina)", restaurant, canEdit) { restaurant = it }
            if (sells) PercentField("Tienda", store, canEdit) { store = it }
            when {
                total == 0.0 -> BrandChip("Sin reparto: el gas va a donde se anota", ChipTone.NEUTRAL)
                !totalOk -> BrandChip("Suma ${total.fmtTrim(1)}%: tiene que dar 100%", ChipTone.DANGER)
                monthGas > 0.0 -> Text(
                    listOfNotNull(
                        "Pan" to draft.gasPlantPercent, "Pachería" to draft.gasPacheriaPercent,
                        "Restaurante" to draft.gasRestaurantPercent, "Tienda" to draft.gasStorePercent
                    ).filter { it.second > 0.0 }
                        .joinToString(" · ") { (n, p) -> "$n Q ${(monthGas * p / 100).fmtMoney(2)}" },
                    style = MaterialTheme.typography.labelSmall,
                    color = BrandColors.Primary
                )
            }
            if (isPacheria) {
                OutlinedTextField(
                    value = power,
                    onValueChange = { v -> power = v.filter { it.isDigit() || it == '.' || it == ',' }.take(8) },
                    label = { Text("Luz de la pachería al mes") },
                    prefix = { Text("Q ") },
                    enabled = canEdit,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = { Text("Se le quita a la luz de la planta y se carga a los paches.") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = manual,
                    onValueChange = { v -> manual = v.filter { it.isDigit() }.take(6) },
                    label = { Text("Paches hechos sin lote en ${formatPeriodLabel(thisMonth)}") },
                    enabled = canEdit,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = { Text("Los que salieron antes de usar el sistema. Se suman a los de los lotes solo para este mes.") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (canEdit) {
                Button(
                    onClick = { onSave(draft) },
                    enabled = totalOk,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Guardar ${branch.name}") }
            }
            split?.takeIf { it.updatedByName.isNotBlank() }?.let {
                Text("Último cambio: ${it.updatedByName}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun currentMonthPeriod(): String {
    val now = kotlin.time.Clock.System.now().toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault())
    return "${now.year}-${now.monthNumber.toString().padStart(2, '0')}"
}

@Composable
private fun PercentField(label: String, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f).padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = value,
            onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' || it == ',' }.take(5)) },
            suffix = { Text("%") },
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.width(110.dp)
        )
    }
}
