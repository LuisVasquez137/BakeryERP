package com.bakery.erp.presentation.pos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.Product
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtTrim

/**
 * "Embolsar pan tostado" (24 nov 2026): el panadero tuesta los moldes y servicio al cliente los
 * embolsa (`Product.bagsAtCounter`). Aquí se anotan los moldes que se usaron y las bolsas que se
 * llenaron: salen los moldes del inventario de la tienda y entran las bolsas a su costo. Las
 * rodajas que sobran se guardan para la próxima tanda y no se anotan.
 */
@Composable
fun BagTransformedDialog(
    products: List<Product>,
    sourceStockOf: (productId: String) -> Double,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (product: Product, sourceUnits: Double, bags: Double) -> Unit
) {
    var selected by remember { mutableStateOf(products.firstOrNull()) }
    var sourceText by remember { mutableStateOf("") }
    var bagsText by remember { mutableStateOf("") }
    val source = sourceText.toIntOrNull()?.toDouble() ?: 0.0
    val bags = bagsText.toIntOrNull()?.toDouble() ?: 0.0
    val p = selected
    val available = p?.let { sourceStockOf(it.transformFromProductId) } ?: 0.0
    val sourceName = p?.transformFromProductName.orEmpty()
    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text(if (p != null) "Embolsar ${p.name.lowercase()}" else "Embolsar") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (products.size > 1) products.forEach { o ->
                    FilterChip(selected = p?.id == o.id, onClick = { selected = o }, label = { Text(o.name) })
                }
                OutlinedTextField(
                    value = sourceText,
                    onValueChange = { sourceText = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("¿Cuántos $sourceName se tostaron?") },
                    supportingText = { Text("Hay ${available.fmtTrim()} en esta tienda") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bagsText,
                    onValueChange = { bagsText = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("¿Cuántas ${p?.unit?.lowercase()?.ifBlank { "bolsas" } ?: "bolsas"} llenaste?") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (source > available + 1e-6) Text(
                    "Solo hay ${available.fmtTrim()} $sourceName en el inventario. Revisa el número o que la tienda los haya recibido.",
                    style = MaterialTheme.typography.labelSmall,
                    color = BrandColors.AccentDeep
                )
                Text(
                    "Salen los $sourceName del inventario y entran las bolsas. Las rodajas que sobran se guardan para la próxima vez y no se anotan.",
                    style = MaterialTheme.typography.labelSmall,
                    color = BrandColors.MutedSlate
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { p?.let { onConfirm(it, source, bags) } },
                enabled = !isBusy && p != null && source > 0.0 && bags > 0.0,
                colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
            ) { Text(if (isBusy) "Guardando…" else "Guardar", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !isBusy) { Text("Cancelar") } }
    )
}
