package com.bakery.erp.presentation.dispatch

import com.bakery.erp.util.toDecimalOrNull
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bakery.erp.model.DispatchNote
import com.bakery.erp.model.DispatchNoteLine
import com.bakery.erp.model.PlantRemainder
import com.bakery.erp.model.plantRemainderReason
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmt

/*
 * El pan que se queda en la planta (oct 2026): "Sacar a tienda" mientras se empaca y el
 * conteo del resto al final. Modelo en `model/PlantCounterPull.kt`; el porqué en
 * `arquitectura/distribucion.md`.
 */

/**
 * Botón del empaque para sacar pan a la venta. Se usa con clientes esperando, así que va
 * grande, abajo (donde está el pulgar) y con el color de acción.
 */
@Composable
internal fun PullToCounterButton(enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = BrandColors.Accent,
            contentColor = BrandColors.OnAccent
        ),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp)
    ) {
        Icon(Icons.Default.Storefront, null, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text("Sacar pan a la tienda", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

/** Acuse de lo que se acaba de pasar a la tienda. */
@Composable
internal fun PullSummaryBanner(text: String, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        colors = CardDefaults.cardColors(containerColor = BrandColors.SuccessSoft)
    ) {
        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CheckCircle, null, tint = BrandColors.Success)
            Spacer(Modifier.width(8.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = BrandColors.Success,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    }
}

/** La línea de ayuda de un pan de la planta en la lista del empaque. Null si no hay nada que decir. */
internal fun plantLineInfo(line: DispatchNoteLine, remainder: PlantRemainder?): String? {
    val parts = buildList {
        if (line.counterPulledQuantity > 0.0) add("En tienda: ${line.counterPulledQuantity.fmt(0)}")
        remainder?.expectedOnRack?.let { add("deberían quedar ${it.fmt(0)}") }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/**
 * "Sacar a tienda": se teclea cuánto se saca de cada pan y entra todo de un toque. Pensado
 * para hacerse con clientes esperando: buscador arriba, un campo numérico por pan, "+10" para
 * no abrir el teclado, y el botón de pasar siempre a la vista.
 */
@Composable
internal fun PullToCounterDialog(
    note: DispatchNote,
    remainders: Map<String, PlantRemainder>,
    isPulling: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (unitsByLineId: Map<String, Double>) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var inputs by remember(note.id) { mutableStateOf(mapOf<String, String>()) }
    var correcting by remember { mutableStateOf<DispatchNoteLine?>(null) }

    val lines = remember(note.lines, query) {
        val q = query.trim().lowercase()
        note.lines
            .filter { q.isEmpty() || it.productName.lowercase().contains(q) }
            .sortedBy { it.productName.lowercase() }
    }
    val units = inputs.mapValues { it.value.toDecimalOrNull() ?: 0.0 }.filterValues { it > 0.0 }
    val total = units.values.sum()

    Dialog(
        onDismissRequest = { if (!isPulling) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.padding(12.dp).fillMaxWidth().widthIn(max = 560.dp).imePadding()
        ) {
            Column(Modifier.padding(16.dp).heightIn(max = 760.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Sacar a la tienda",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = BrandColors.Primary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, enabled = !isPulling) {
                        Icon(Icons.Default.Close, "Cerrar")
                    }
                }
                Text(
                    "Entra al punto de venta de ${note.destinationBranchName} en cuanto lo pases. " +
                        "Lo de las sucursales no se toca.",
                    style = MaterialTheme.typography.bodySmall,
                    color = BrandColors.MutedSlate
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Buscar pan") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(lines, key = { it.id }) { line ->
                        PullRow(
                            line = line,
                            remainder = remainders[line.productId],
                            value = inputs[line.id].orEmpty(),
                            onValueChange = { v -> inputs = inputs + (line.id to v.filter { it.isDigit() }.take(4)) },
                            onAddTen = {
                                val now = inputs[line.id]?.toIntOrNull() ?: 0
                                inputs = inputs + (line.id to (now + 10).toString())
                            },
                            onCorrect = { correcting = line }
                        )
                        HorizontalDivider(color = BrandColors.ChartTrack)
                    }
                    if (lines.isEmpty()) {
                        item {
                            Text(
                                "Ningún pan del listado de la planta se llama así.",
                                style = MaterialTheme.typography.bodySmall,
                                color = BrandColors.MutedSlate,
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { onConfirm(units) },
                    enabled = total > 0.0 && !isPulling,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BrandColors.Accent,
                        contentColor = BrandColors.OnAccent
                    ),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    if (isPulling) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = BrandColors.OnAccent,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            if (total > 0.0) "Pasar ${total.fmt(0)} a la tienda" else "Escribe cuántos sacas",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    correcting?.let { line ->
        CorrectPullDialog(
            line = line,
            onCancel = { correcting = null },
            onSave = { newTotal ->
                correcting = null
                onConfirm(mapOf(line.id to newTotal - line.counterPulledQuantity))
            }
        )
    }
}

@Composable
private fun PullRow(
    line: DispatchNoteLine,
    remainder: PlantRemainder?,
    value: String,
    onValueChange: (String) -> Unit,
    onAddTen: () -> Unit,
    onCorrect: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                line.productName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = BrandColors.TextSlate
            )
            plantLineInfo(line, remainder)?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
            }
            if (line.counterPulledQuantity > 0.0) {
                Text(
                    "Corregir",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = BrandColors.Primary,
                    modifier = Modifier.padding(top = 2.dp).clickable(onClick = onCorrect)
                )
            }
        }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text("0", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(84.dp)
        )
        Spacer(Modifier.width(6.dp))
        OutlinedButton(
            onClick = onAddTen,
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier.height(48.dp)
        ) { Text("+10", fontWeight = FontWeight.Bold) }
    }
}

/** Se tecleó de más al sacar: se escribe cuánto hay en realidad y se aplica la diferencia. */
@Composable
private fun CorrectPullDialog(
    line: DispatchNoteLine,
    onCancel: () -> Unit,
    onSave: (newTotal: Double) -> Unit
) {
    var input by remember(line.id) { mutableStateOf(line.counterPulledQuantity.fmt(0)) }
    val parsed = input.toDecimalOrNull()
    val canSave = parsed != null && parsed >= 0.0 && parsed != line.counterPulledQuantity
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Corregir ${line.productName}", fontWeight = FontWeight.SemiBold, color = BrandColors.Primary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Se anotaron ${line.counterPulledQuantity.fmt(0)} sacados a la tienda. " +
                        "¿Cuántos fueron en realidad?",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter { c -> c.isDigit() }.take(4) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { parsed?.let(onSave) }, enabled = canSave) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}

/**
 * El conteo del resto de un pan de la planta, cuando ya salió el piloto. Se cuenta lo que hay
 * en el estante (lo de la tienda ya está anotado) y se compara en vivo con el panadero.
 *
 * El campo arranca vacío a propósito: prellenado con "lo que debería quedar", se aceptaría
 * sin contar y el cuadre no controlaría nada.
 */
@Composable
internal fun PlantRemainderCountDialog(
    line: DispatchNoteLine,
    remainder: PlantRemainder?,
    onCancel: () -> Unit,
    onSave: (countedOnRack: Double) -> Unit
) {
    var input by remember(line.id) { mutableStateOf("") }
    val counted = input.toDecimalOrNull()
    val difference = counted?.let { remainder?.differenceFor(it) }

    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                "¿Cuánto quedó de ${line.productName}?",
                fontWeight = FontWeight.SemiBold,
                color = BrandColors.Primary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BrandColors.Sand, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val baker = remainder?.bakerCount
                    if (baker == null) {
                        Text(
                            "Este pan todavía no se ha contado en el paso anterior: no hay contra qué comparar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BrandColors.MutedSlate
                        )
                    } else {
                        CountLine("Contado en el paso anterior", baker)
                        CountLine("Se fue a las sucursales", -(remainder.sentToBranches))
                    }
                    CountLine("Ya está en la tienda", -(remainder?.pulledToCounter ?: line.counterPulledQuantity))
                    remainder?.expectedOnRack?.let {
                        HorizontalDivider(color = BrandColors.Outline, modifier = Modifier.padding(vertical = 2.dp))
                        CountLine("Deberían quedar", it, bold = true)
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("¿Cuántos quedaron? (contados ahora)") },
                    supportingText = { Text("Los que hay de verdad, sin contar lo que ya está en la tienda") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                if (counted != null) {
                    val (text, color) = when {
                        difference == null -> "Se queda en la planta: ${(counted + line.counterPulledQuantity).fmt(0)}" to BrandColors.MutedSlate
                        plantRemainderReason(difference) == null -> "✓ Cuadra con lo contado en el paso anterior" to BrandColors.Success
                        difference < 0 -> plantRemainderReason(difference)!! to BrandColors.Danger
                        else -> plantRemainderReason(difference)!! to BrandColors.AccentDeep
                    }
                    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = color)
                    if (difference != null && plantRemainderReason(difference) != null) {
                        Text(
                            "Queda anotado con tu nombre y le llega al dueño al cerrar el empaque.",
                            style = MaterialTheme.typography.labelSmall,
                            color = BrandColors.MutedSlate
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { counted?.let(onSave) }, enabled = counted != null) { Text("Guardar conteo") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}

@Composable
private fun CountLine(label: String, value: Double, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = BrandColors.TextSlate,
            modifier = Modifier.weight(1f)
        )
        Text(
            if (value < 0) "− ${(-value).fmt(0)}" else value.fmt(0),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
            color = BrandColors.TextSlate
        )
    }
}
