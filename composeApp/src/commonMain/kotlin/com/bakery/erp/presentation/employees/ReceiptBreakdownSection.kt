package com.bakery.erp.presentation.employees

import com.bakery.erp.util.toDecimalOrNull
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.PayrollSettings
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtMoney

/**
 * Ficha → Financiero: cómo va el salario en el recibo y sus prestaciones. Muestra lo que esta
 * persona toma de los datos de la empresa ("de la empresa") y lo que tiene propio ("propio").
 * Los campos para escribir solo salen al pedir "montos distintos": casi nadie los necesita, y
 * verlos siempre hacía creer que había que llenarlos en cada ficha.
 *
 * Vacío = lo de la empresa (así un cambio en la empresa alcanza a todos los que no son excepción).
 */
@Composable
internal fun ReceiptBreakdownSection(
    totalSalary: Double,
    isDaily: Boolean,
    settings: PayrollSettings?,
    receiptSalary: String, onReceiptSalary: (String) -> Unit,
    incentiveBonus: String, onIncentiveBonus: (String) -> Unit,
    receivesBenefits: Boolean, onReceivesBenefits: (Boolean) -> Unit,
    aguinaldo: String, onAguinaldo: (String) -> Unit,
    bono14: String, onBono14: (String) -> Unit
) {
    val hasOwn = listOf(receiptSalary, incentiveBonus, aguinaldo, bono14).any { (it.toDecimalOrNull() ?: 0.0) > 0.0 }
    var editing by rememberSaveable { mutableStateOf(false) }
    val open = editing || hasOwn

    val minWage = settings?.minimumWage ?: 0.0
    val salary = receiptSalary.toDecimalOrNull()?.takeIf { it > 0 }
        ?: if (minWage > 0) minOf(minWage, totalSalary) else 0.0
    val bonus = incentiveBonus.toDecimalOrNull()?.takeIf { it > 0 } ?: settings?.incentiveBonus ?: 0.0
    val overtime = (totalSalary - salary - bonus).coerceAtLeast(0.0)
    // Lo legal (sin acuerdo) es un salario del recibo.
    fun benefit(own: String, company: Double): Pair<Double, String> = when {
        (own.toDecimalOrNull() ?: 0.0) > 0 -> (own.toDecimalOrNull() ?: 0.0) to "propio"
        company > 0 -> company to "de la empresa"
        else -> salary to "ley: un salario"
    }

    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("En el recibo", style = MaterialTheme.typography.titleSmall, color = BrandColors.Primary, fontWeight = FontWeight.SemiBold)
            if (settings == null || (minWage <= 0.0 && !hasOwn)) {
                Text(
                    "La empresa todavía no tiene salario mínimo: ponlo en Planilla → Aguinaldo → Datos de planilla de la empresa.",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.AccentDeep
                )
            }
            if (!isDaily) {
                SourceRow("Salario", salary, if ((receiptSalary.toDecimalOrNull() ?: 0.0) > 0) "propio" else "de la empresa")
                SourceRow("Bonificación", bonus, if ((incentiveBonus.toDecimalOrNull() ?: 0.0) > 0) "propio" else "de la empresa")
                SourceRow("Horas extra", overtime, "el resto")
            }
            if (receivesBenefits) {
                benefit(aguinaldo, settings?.aguinaldoAgreed ?: 0.0).let { (v, s) -> SourceRow("Aguinaldo", v, s) }
                benefit(bono14, settings?.bono14Agreed ?: 0.0).let { (v, s) -> SourceRow("Bono 14", v, s) }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Recibe aguinaldo, Bono 14 y vacaciones", style = MaterialTheme.typography.bodyMedium)
                    Text("Apágalo para quien no los recibe.", style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
                }
                Switch(checked = receivesBenefits, onCheckedChange = onReceivesBenefits)
            }

            if (!open) {
                TextButton(onClick = { editing = true }) { Text("Esta persona tiene montos distintos") }
            } else {
                Text("Montos propios de esta persona (vacío = el de la empresa)",
                    style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                if (!isDaily) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MoneyInput("Salario", receiptSalary, onReceiptSalary, Modifier.weight(1f))
                    MoneyInput("Bonificación", incentiveBonus, onIncentiveBonus, Modifier.weight(1f))
                }
                if (receivesBenefits) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MoneyInput("Aguinaldo", aguinaldo, onAguinaldo, Modifier.weight(1f))
                    MoneyInput("Bono 14", bono14, onBono14, Modifier.weight(1f))
                }
                TextButton(onClick = {
                    onReceiptSalary(""); onIncentiveBonus(""); onAguinaldo(""); onBono14(""); editing = false
                }) { Text("Usar todo lo de la empresa") }
            }
        }
    }
}

@Composable
private fun SourceRow(label: String, value: Double, source: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = BrandColors.TextSlate, modifier = Modifier.weight(1f))
        Text("Q${value.fmtMoney()}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
        Text(
            "  · $source",
            style = MaterialTheme.typography.bodySmall,
            color = if (source == "propio") BrandColors.AccentDeep else BrandColors.MutedSlate,
            fontWeight = if (source == "propio") FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun MoneyInput(label: String, value: String, onValue: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value, onValueChange = { onValue(it.filter { c -> c.isDigit() || c == '.' }) },
        label = { Text(label) }, prefix = { Text("Q") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )
}
