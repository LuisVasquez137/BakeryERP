package com.bakery.erp.presentation.purchases

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.PriceHistoryRow
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipEmphasis
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmt
import kotlin.math.abs

/**
 * Chip de cambio de precio: subió en naranja lleno (es lo que hay que revisar antes de pagar),
 * bajó en azul suave. Mismo chip en la factura, la lista y el historial.
 */
@Composable
internal fun PriceChangeChip(change: Double) {
    if (change > 0) BrandChip("Subió Q${change.fmt(2)}", ChipTone.ATTENTION, ChipEmphasis.SOLID)
    else BrandChip("Bajó Q${abs(change).fmt(2)}", ChipTone.INFO)
}

/**
 * Historial de precios de un ítem: cada compra con proveedor, sucursal, presentación y precio,
 * y cuánto cambió contra la compra anterior de esa misma presentación. Pensado para el día que
 * viene el proveedor a cobrar: "¿a cuánto me lo dejó la vez pasada?".
 */
@Composable
internal fun PriceHistoryDialog(state: PriceHistoryUi, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Historial de precios", style = MaterialTheme.typography.titleMedium)
                Text(
                    state.itemName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandColors.MutedSlate
                )
            }
        },
        text = {
            when {
                state.isLoading -> Box(
                    Modifier.fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
                state.error != null -> Text(state.error, color = MaterialTheme.colorScheme.error)
                state.rows.isEmpty() -> Text(
                    "Todavía no hay facturas con este ítem.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandColors.MutedSlate
                )
                else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    state.rows.forEachIndexed { i, row ->
                        PriceHistoryRowItem(row)
                        if (i < state.rows.lastIndex) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Cada precio se compara con la compra anterior de la misma presentación.",
                        style = MaterialTheme.typography.labelSmall,
                        color = BrandColors.MutedSlate
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } }
    )
}

@Composable
private fun PriceHistoryRowItem(row: PriceHistoryRow) {
    val e = row.entry
    val line = e.line
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                formatPurchaseDate(e.date),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = BrandColors.TextSlate
            )
            Text(
                listOf(e.supplierName, e.branchName).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = BrandColors.MutedSlate
            )
            val presentation = listOf(line.brand, line.packageDescription).filter { it.isNotBlank() }.joinToString(" · ")
            if (presentation.isNotBlank()) {
                Text(presentation, style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                if (line.packageCost > 0) "Q ${line.packageCost.fmt(2)}" else "—",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = BrandColors.Primary
            )
            row.change?.let { PriceChangeChip(it) }
        }
    }
}
