package com.bakery.erp.presentation.production

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.GRAMS_PER_POUND
import com.bakery.erp.model.KneadPart
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtTrim

/**
 * "Quintal 2 de 3": qué amasada se está viendo y cuáles ya se hicieron. La receta de abajo
 * siempre es la de UNA; "Ver total" la muestra completa, para sacar el material de bodega.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KneadPartsBar(
    partName: String,
    parts: List<KneadPart>,
    done: Set<Int>,
    /** null = viendo el total. */
    current: KneadPart?,
    /** Receta por peso: el tamaño de la parte son libras de harina, no tandas. */
    sizeInFlour: Boolean,
    canMark: Boolean,
    onSelect: (KneadPart?) -> Unit,
    onDone: (KneadPart, Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        border = BorderStroke(1.dp, BrandColors.Primary),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                if (current == null) "Total de las ${parts.size} partes"
                else "$partName ${current.index + 1} de ${parts.size}" +
                    if (sizeInFlour) " · ${(current.size / GRAMS_PER_POUND).fmtTrim(1)} lb de harina" else "",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = BrandColors.Primary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                parts.forEach { p ->
                    PartChip("${p.index + 1}", current?.index == p.index, p.index in done) { onSelect(p) }
                }
                PartChip("Ver total", current == null, false) { onSelect(null) }
            }
            if (current != null) {
                if (current.index in done) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "✓ $partName ${current.index + 1}: terminado",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            color = BrandColors.Success,
                            modifier = Modifier.weight(1f)
                        )
                        if (canMark) TextButton(onClick = { onDone(current, false) }) { Text("Deshacer") }
                    }
                } else if (canMark) {
                    Button(
                        onClick = { onDone(current, true) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Success)
                    ) {
                        Text("Ya hice: ${partName.lowercase()} ${current.index + 1}", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PartChip(text: String, selected: Boolean, done: Boolean, onClick: () -> Unit) {
    val ink = when {
        selected -> Color.White
        done -> BrandColors.Success
        else -> BrandColors.Primary
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = when {
            selected -> BrandColors.Primary
            done -> BrandColors.SuccessSoft
            else -> BrandColors.PrimarySoft
        },
        modifier = Modifier.defaultMinSize(minWidth = 52.dp, minHeight = 48.dp)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
        ) {
            Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ink)
            if (done) Icon(Icons.Default.Check, contentDescription = "Hecho", tint = ink, modifier = Modifier.size(18.dp))
        }
    }
}
