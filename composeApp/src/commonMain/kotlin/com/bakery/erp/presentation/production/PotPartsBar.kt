package com.bakery.erp.presentation.production

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.KneadPart
import com.bakery.erp.model.MAX_POTS
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtTrim
import kotlin.math.floor

/**
 * "¿En cuántas ollas?" de la masa o del recado del pache: la receta de abajo es la de UNA olla.
 * Va dentro de la tarjeta de su parte, no arriba, porque cada una se divide por su cuenta.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PotPartsBar(
    sectionName: String,
    /** Recetas de toda la masa. */
    total: Double,
    pots: List<KneadPart>,
    done: Set<Int>,
    /** null = viendo el total. */
    current: KneadPart?,
    yieldPerBatch: Double,
    /** Qué parte del recado se le echa a esta olla (papa). null = no se revuelve. */
    recadoShare: Double?,
    canEdit: Boolean,
    onCount: (Int) -> Unit,
    onSelect: (KneadPart?) -> Unit,
    onDone: (KneadPart, Boolean) -> Unit
) {
    val split = pots.size > 1
    val anyDone = pots.any { it.index in done }
    Column(
        Modifier.fillMaxWidth().background(BrandColors.Ivory).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (canEdit) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "¿En cuántas ollas?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalIconButton(
                    onClick = { onCount(pots.size - 1) },
                    enabled = split && !anyDone,
                    modifier = Modifier.size(48.dp)
                ) { Icon(Icons.Default.Remove, contentDescription = "Una olla menos") }
                Text(
                    "${pots.size}",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = BrandColors.Primary
                )
                FilledTonalIconButton(
                    onClick = { onCount(pots.size + 1) },
                    enabled = pots.size < MAX_POTS && !anyDone,
                    modifier = Modifier.size(48.dp)
                ) { Icon(Icons.Default.Add, contentDescription = "Una olla más") }
            }
            if (anyDone) {
                Text(
                    "Para cambiar el número, primero deshaz las que ya marcaste.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        if (split) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pots.forEach { p ->
                    PartChip("${p.index + 1}", current?.index == p.index, p.index in done) { onSelect(p) }
                }
                PartChip("Ver total", current == null, false) { onSelect(null) }
            }
        }
        val shown = current?.size ?: total
        Text(
            (if (!split) "Todo junto" else if (current == null) "Total de las ${pots.size} ollas"
            else "Olla ${current.index + 1} de ${pots.size}") +
                " · ${shown.fmtTrim(2)} ${if (shown == 1.0) "receta" else "recetas"}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = BrandColors.Primary
        )
        if (split && yieldPerBatch > 0.0) {
            Text(
                "Alcanza para unos ${floor(shown * yieldPerBatch + 1e-6).fmtTrim(0)} tradicionales",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (recadoShare != null) {
            Text(
                "Échale el ${(recadoShare * 100).fmtTrim(0)}% de todo el recado",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = BrandColors.AccentDeep
            )
        }
        if (current != null) {
            val label = sectionName.lowercase() + if (split) ", olla ${current.index + 1}" else ""
            if (current.index in done) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "✓ Terminado: $label",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = BrandColors.Success,
                        modifier = Modifier.weight(1f)
                    )
                    if (canEdit) TextButton(onClick = { onDone(current, false) }) { Text("Deshacer") }
                }
            } else if (canEdit) {
                Button(
                    onClick = { onDone(current, true) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Success)
                ) { Text("Ya hice: $label", fontWeight = FontWeight.Bold) }
            }
        }
    }
}
