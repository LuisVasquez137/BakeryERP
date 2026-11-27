package com.bakery.erp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.PackCount
import com.bakery.erp.model.PackOption
import com.bakery.erp.model.packCountsOf
import com.bakery.erp.model.packTotalUnits
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtTrim

/**
 * Pedir / mandar por bolsa y cajita (ver `model/PackCount.kt`): una fila "− 2 +" por
 * presentación y, si [loose] no es null, una de sueltas. Debajo, el total en unidades que es lo
 * que se guarda en el inventario. [counts] = productId de la presentación → cuántas.
 */
@Composable
fun PackStepperEditor(
    options: List<PackOption>,
    counts: Map<String, Int>,
    loose: Int?,
    onChange: (counts: Map<String, Int>, loose: Int?) -> Unit,
    modifier: Modifier = Modifier,
    /** "pan" en el total: "= 31 espumillas". */
    unitsName: String = "unidades"
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { o ->
            StepperRow(o.label, counts[o.productId] ?: 0) { n -> onChange(counts + (o.productId to n), loose) }
        }
        if (loose != null) StepperRow("sueltas", loose) { n -> onChange(counts, n) }
        val total = packTotalUnits(packCountsOf(options, counts), (loose ?: 0).toDouble())
        if (total > 0.0) Text(
            "= ${total.fmtTrim()} $unitsName",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = BrandColors.Primary
        )
    }
}

@Composable
private fun StepperRow(label: String, value: Int, onValue: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = BrandColors.TextSlate, modifier = Modifier.width(96.dp))
        FilledTonalIconButton(onClick = { onValue((value - 1).coerceAtLeast(0)) }, enabled = value > 0, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.Remove, contentDescription = "Menos $label")
        }
        // Se puede teclear: 40 cajitas a toques no.
        OutlinedTextField(
            value = if (value == 0) "" else value.toString(),
            onValueChange = { t -> onValue(t.filter { it.isDigit() }.take(4).toIntOrNull() ?: 0) },
            placeholder = { Text("0", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center, fontWeight = FontWeight.Bold),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(72.dp)
        )
        FilledTonalIconButton(onClick = { onValue(value + 1) }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.Add, contentDescription = "Más $label")
        }
    }
}

/**
 * Contar en bolsas y cajitas: cuántas de cada una y cuántas sueltas. Devuelve el total en
 * unidades (lo que se guarda), lo contado por presentación y las sueltas.
 */
@Composable
fun PackCountDialog(
    title: String,
    options: List<PackOption>,
    initialCounts: Map<String, Int> = emptyMap(),
    initialLoose: Int = 0,
    confirmVerb: String = "Usar",
    onDismiss: () -> Unit,
    onConfirm: (units: Double, packs: List<PackCount>, loose: Double) -> Unit
) {
    var counts by remember { mutableStateOf(initialCounts) }
    var loose by remember { mutableStateOf(initialLoose) }
    val packs = packCountsOf(options, counts)
    val total = packTotalUnits(packs, loose.toDouble())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            PackStepperEditor(options, counts, loose, onChange = { c, l -> counts = c; loose = l ?: 0 }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(total, packs, loose.toDouble()) }) { Text("$confirmVerb ${total.fmtTrim()}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

/** productId de la presentación → cuántas, para arrancar un editor con lo que trae una línea. */
fun List<PackCount>.toCountMap(): Map<String, Int> = associate { it.productId to it.count.toInt() }
