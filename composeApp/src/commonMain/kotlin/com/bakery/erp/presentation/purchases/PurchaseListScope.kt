package com.bakery.erp.presentation.purchases

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.PurchaseDebt
import com.bakery.erp.model.PurchaseFilters
import com.bakery.erp.model.SupplierDebt
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtMoney

private val DangerText = BrandColors.ErrorStrong

// ── Sucursal y proveedor, a la vista ─────────────────────────────────────────

/**
 * Los dos filtros que más se usan, como selectores visibles debajo de la búsqueda. Antes
 * vivían en la hoja de "Filtros" (multi-selección, detrás de un ícono) y en la práctica nadie
 * los encontraba: la lista "no filtraba por sucursal". Selección única a propósito — la
 * pregunta real es "¿cuánto le debo a ESTE proveedor?" o "¿qué compró ESTA sucursal?".
 */
@Composable
internal fun PurchaseScopeSelectors(
    branches: List<Pair<String, String>>,
    suppliers: List<Pair<String, String>>,
    filters: PurchaseFilters,
    onBranchSelected: (String?) -> Unit,
    onSupplierSelected: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedBranch = filters.branchIds.firstOrNull()
    val selectedSupplier = filters.supplierIds.firstOrNull()
    val showBranch = branches.size > 1 || selectedBranch != null
    val showSupplier = suppliers.isNotEmpty() || selectedSupplier != null
    if (!showBranch && !showSupplier) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showBranch) {
            ScopeDropdown(
                label = selectedBranch
                    ?.let { id -> "Sucursal: " + (branches.find { it.first == id }?.second ?: "—") }
                    ?: "Todas las sucursales",
                active = selectedBranch != null,
                options = branches,
                selectedId = selectedBranch,
                allLabel = "Todas las sucursales",
                searchable = false,
                onSelected = onBranchSelected
            )
        }
        if (showSupplier) {
            ScopeDropdown(
                label = selectedSupplier
                    ?.let { id -> "Proveedor: " + (suppliers.find { it.first == id }?.second ?: "—") }
                    ?: "Todos los proveedores",
                active = selectedSupplier != null,
                options = suppliers,
                selectedId = selectedSupplier,
                allLabel = "Todos los proveedores",
                searchable = suppliers.size > 8,
                onSelected = onSupplierSelected
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScopeDropdown(
    label: String,
    active: Boolean,
    options: List<Pair<String, String>>,
    selectedId: String?,
    allLabel: String,
    searchable: Boolean,
    onSelected: (String?) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    Box {
        FilterChip(
            selected = active,
            onClick = { query = ""; open = true },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, contentDescription = null) },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = BrandColors.Primary,
                selectedLabelColor = Color.White,
                selectedTrailingIconColor = Color.White
            )
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.heightIn(max = 420.dp)
        ) {
            if (searchable) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Buscar…") },
                    singleLine = true,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).width(240.dp)
                )
            }
            DropdownMenuItem(
                text = { Text(allLabel, fontWeight = FontWeight.SemiBold) },
                trailingIcon = { if (selectedId == null) Icon(Icons.Default.Check, contentDescription = null) },
                onClick = { open = false; onSelected(null) }
            )
            HorizontalDivider()
            options
                .filter { query.isBlank() || it.second.contains(query.trim(), ignoreCase = true) }
                .forEach { (id, name) ->
                    DropdownMenuItem(
                        text = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingIcon = { if (id == selectedId) Icon(Icons.Default.Check, contentDescription = null) },
                        onClick = { open = false; onSelected(id) }
                    )
                }
        }
    }
}

// ── Resumen de lo filtrado ───────────────────────────────────────────────────

/**
 * La respuesta en un solo lugar cuando hay sucursal, proveedor o búsqueda puestos: lo que se
 * compró en el período y, aparte y más grande, cuánto se debe EN TOTAL. [debt] viene ya
 * calculado sin período ni estado: filtrar un proveedor en "Este mes" no puede esconder lo
 * que se le debe de octubre.
 */
@Composable
internal fun PurchaseFilterSummaryCard(
    title: String,
    periodLabel: String,
    shownCount: Int,
    shownTotal: Double,
    shownPaid: Double,
    debt: PurchaseDebt,
    showDebt: Boolean,
    onShowOutstanding: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = BrandColors.PrimaryContainer
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = BrandColors.Primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "$periodLabel: $shownCount compra${if (shownCount != 1) "s" else ""} · " +
                    "Q${shownTotal.fmtMoney()} comprado · Q${shownPaid.fmtMoney()} pagado",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (showDebt) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "SE DEBE EN TOTAL · TODAS LAS FECHAS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Q${debt.outstanding.fmtMoney()}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (debt.openCount > 0) BrandColors.AccentDeep else BrandColors.MutedSlate
                        )
                        val detail = buildString {
                            if (debt.openCount == 0) append("Nada pendiente")
                            else append("${debt.openCount} factura${if (debt.openCount != 1) "s" else ""} con saldo")
                            if (debt.overdueCount > 0) append(" · Q${debt.overdue.fmtMoney()} vencido")
                            if (debt.oldestDueDate > 0L && debt.openCount > 0) {
                                append(" · la más vieja vence ${formatPurchaseDate(debt.oldestDueDate)}")
                            }
                        }
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (debt.overdueCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (debt.overdueCount > 0) DangerText
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (debt.openCount > 0) {
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onShowOutstanding,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrandColors.Primary,
                                contentColor = Color.White
                            )
                        ) { Text("Ver saldos") }
                    }
                }
            }
        }
    }
}

// ── ¿A quién le debo? ────────────────────────────────────────────────────────

/**
 * Se abre tocando "Por pagar". Deuda total por proveedor (todas las fechas, respetando la
 * sucursal elegida), de mayor a menor; tocar uno deja la lista en sus facturas con saldo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SupplierDebtSheet(
    rows: List<SupplierDebt>,
    scopeLabel: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)
        ) {
            Text("¿A quién le debo?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "$scopeLabel · todas las fechas · Q${rows.sumOf { it.debt.outstanding }.fmtMoney()} en total",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            if (rows.isEmpty()) {
                Text(
                    "No hay saldos pendientes.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                    items(rows, key = { it.supplierKey }) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(row.supplierKey) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    row.supplierName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    buildString {
                                        append("${row.debt.openCount} factura${if (row.debt.openCount != 1) "s" else ""}")
                                        if (row.debt.overdueCount > 0) append(" · Q${row.debt.overdue.fmtMoney()} vencido")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (row.debt.overdueCount > 0) DangerText
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                "Q${row.debt.outstanding.fmtMoney()}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = BrandColors.AccentDeep
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}
