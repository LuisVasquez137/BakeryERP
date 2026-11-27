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
import com.bakery.erp.util.toDecimalOrNull

/**
 * "Embolsar miga" (nov 2026): servicio al cliente anota cuántas bolsas llenó con la miga que
 * sacó la planta. Es el único momento en que la miga entra al inventario (ver
 * `model/PlantTask.kt`): el panadero la tuesta y la muele pero no la embolsa.
 */
@Composable
fun BagFromWasteDialog(
    products: List<Product>,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (product: Product, bags: Double) -> Unit
) {
    var selected by remember { mutableStateOf(products.firstOrNull()) }
    var bagsText by remember { mutableStateOf("") }
    val bags = bagsText.toDecimalOrNull() ?: 0.0
    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("Embolsar miga") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (products.size > 1) {
                    products.forEach { p ->
                        FilterChip(
                            selected = selected?.id == p.id,
                            onClick = { selected = p },
                            label = { Text(p.name) }
                        )
                    }
                }
                val unit = selected?.unit?.ifBlank { "bolsas" } ?: "bolsas"
                OutlinedTextField(
                    value = bagsText,
                    onValueChange = { bagsText = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("¿Cuántas llenaste? ($unit)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Entran al inventario de esta tienda sin costo de pan: el pan desabrido ya se " +
                        "contó como merma. Desde aquí se venden o se mandan por traslado.",
                    style = MaterialTheme.typography.labelSmall,
                    color = BrandColors.MutedSlate
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { selected?.let { onConfirm(it, bags) } },
                enabled = !isBusy && bags > 0.0 && selected != null,
                colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
            ) { Text(if (isBusy) "Guardando…" else "Guardar", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) { Text("Cancelar") }
        }
    )
}
