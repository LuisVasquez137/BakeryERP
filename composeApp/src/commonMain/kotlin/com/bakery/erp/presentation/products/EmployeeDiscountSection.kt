package com.bakery.erp.presentation.products

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.employeeDiscountPercentFor
import com.bakery.erp.model.employeeDiscountPreview
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtTrim

/**
 * Descuento a colaboradores con la cuenta a la vista: costo, lo que deja a precio normal, lo que
 * paga el colaborador y lo que queda después del descuento. Se puede teclear el % o el precio en
 * quetzales; el otro se calcula. Lo que se guarda es el % ([percentText]).
 *
 * @param unitCost costo por unidad de venta, o null si no se conoce.
 * @param costSource de dónde salió el costo ("presentación de compra", "costo estándar nov 2026").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmployeeDiscountSection(
    salePrice: Double,
    unitCost: Double?,
    costSource: String,
    isInHouseProduced: Boolean,
    percentText: String,
    onPercentChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val percent = percentText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val preview = employeeDiscountPreview(salePrice, unitCost, percent)

    // El precio se recalcula del % salvo mientras lo están tecleando.
    var priceText by remember { mutableStateOf("") }
    var editingPrice by remember { mutableStateOf(false) }
    LaunchedEffect(percentText, salePrice) {
        if (!editingPrice) {
            priceText = if (percent > 0.0 && preview != null) preview.employeePrice.fmt(2) else ""
        }
    }

    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(containerColor = BrandColors.Sand)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Descuento a colaboradores", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Solo cuando un colaborador con derecho paga en efectivo en ese momento. Fiado, tarjeta o transferencia van a precio normal.",
                style = MaterialTheme.typography.bodySmall
            )

            // ── Costo y ganancia a precio normal ─────────────────────────────
            if (salePrice <= 0.0) {
                Text("Pon primero el precio de venta (pestaña General).", style = MaterialTheme.typography.bodyMedium)
            } else if (unitCost == null || unitCost <= 0.0) {
                Text(
                    if (isInHouseProduced)
                        "Sin costo: este producto todavía no tiene costo estándar congelado (Reportes → Costo estándar). Puedes poner el descuento, pero no se puede saber si pierdes."
                    else
                        "Sin costo: agrega una presentación de compra con precio (pestaña General). Puedes poner el descuento, pero no se puede saber si pierdes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandColors.AccentDeep
                )
            } else {
                val normalProfit = salePrice - unitCost
                Text(
                    "Costo Q ${unitCost.fmt(2)} ($costSource)",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "A precio normal (Q ${salePrice.fmt(2)}) ganas Q ${normalProfit.fmt(2)} (${(normalProfit / salePrice * 100).fmt(1)}%)",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            // ── % o precio ───────────────────────────────────────────────────
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = percentText,
                    onValueChange = { v ->
                        editingPrice = false
                        onPercentChange(v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(7))
                    },
                    label = { Text("Descuento") },
                    suffix = { Text("%") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { v ->
                        val clean = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(9)
                        editingPrice = true
                        priceText = clean
                        val typed = clean.replace(',', '.').toDoubleOrNull()
                        when {
                            clean.isEmpty() -> onPercentChange("")
                            typed != null -> employeeDiscountPercentFor(salePrice, typed)
                                ?.let { onPercentChange(if (it <= 0.0) "" else it.fmtTrim(4)) }
                        }
                    },
                    label = { Text("Paga el colaborador") },
                    prefix = { Text("Q ") },
                    singleLine = true,
                    enabled = salePrice > 0.0,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = priceText.replace(',', '.').toDoubleOrNull()?.let { it > salePrice } == true,
                    modifier = Modifier.weight(1f)
                )
            }

            // ── Resultado ────────────────────────────────────────────────────
            if (preview != null && percent > 0.0 && preview.profit != null) {
                if (preview.belowCost) {
                    Text(
                        "Pierdes Q ${(-preview.profit).fmt(2)} por unidad: el colaborador paga menos de lo que cuesta.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(
                        "Con el descuento ganas Q ${preview.profit.fmt(2)} por unidad (${(preview.marginPercent ?: 0.0).fmt(1)}%).",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (preview?.maxDiscountPercent != null && unitCost != null) {
                Text(
                    "Lo más que puedes descontar sin perder: ${preview.maxDiscountPercent.fmtTrim(1)}% (paga Q ${unitCost.fmt(2)}).",
                    style = MaterialTheme.typography.bodySmall
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        editingPrice = false
                        onPercentChange(employeeDiscountPercentFor(salePrice, unitCost)?.takeIf { it > 0.0 }?.fmtTrim(4) ?: "")
                    }) { Text("A costo") }
                    OutlinedButton(onClick = { editingPrice = false; onPercentChange("") }) { Text("Sin descuento") }
                }
            }
        }
    }
}
