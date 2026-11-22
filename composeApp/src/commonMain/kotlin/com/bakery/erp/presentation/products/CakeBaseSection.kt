package com.bakery.erp.presentation.products

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.CakeIssue
import com.bakery.erp.model.Preparation
import com.bakery.erp.model.ProductDecoration
import com.bakery.erp.model.convertUnits
import com.bakery.erp.model.portionsPerBase
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtTrim

/**
 * "¿Va sobre bizcocho?" en la pestaña General del producto. Antes el bizcocho se ponía como un
 * adorno más y nadie lo encontraba: el pastel salía suelto en producción. Se guarda igual que
 * siempre (un [ProductDecoration] con `unitsPerProduct`), solo cambia dónde se pide.
 * Ver "Bizcochos" en `arquitectura/catalogo.md`.
 */
@Composable
internal fun CakeBaseSection(
    /** Los bizcochos que ya lleva (normalmente uno). */
    cakeBases: List<ProductDecoration>,
    /** Prendido sin bizcocho elegido todavía. */
    wantsBase: Boolean,
    onWantsBaseChange: (Boolean) -> Unit,
    onCakeBasesChange: (List<ProductDecoration>) -> Unit,
    /** Bizcochos (preparaciones tipo Bizcocho) activos. */
    availableBases: List<Preparation>,
    issues: Set<CakeIssue>,
    recipeNames: List<String>,
    isPastry: Boolean
) {
    val on = wantsBase || cakeBases.isNotEmpty()
    var pickingFor by remember { mutableStateOf<Int?>(null) }
    val basesById = availableBases.associateBy { it.id }

    pickingFor?.let { idx ->
        BasePickerDialog(
            bases = availableBases.filter { b -> cakeBases.withIndex().none { (i, d) -> i != idx && d.preparationId == b.id } },
            onPick = { b ->
                val picked = ProductDecoration(
                    preparationId = b.id,
                    preparationName = b.name,
                    unitsPerProduct = cakeBases.getOrNull(idx)?.unitsPerProduct?.takeIf { it > 0.0 } ?: 1.0
                )
                onCakeBasesChange(
                    if (idx < cakeBases.size) cakeBases.mapIndexed { i, d -> if (i == idx) picked else d }
                    else cakeBases + picked
                )
                pickingFor = null
            },
            onDismiss = { pickingFor = null }
        )
    }

    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "¿Va sobre bizcocho?",
                color = BrandColors.Primary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                "Pasteles y porciones de plancha. El repostero hornea el bizcocho antes y lo tiene " +
                    "frío; al decorar, este producto lo toma.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = on,
            onCheckedChange = { checked ->
                onWantsBaseChange(checked)
                if (!checked) onCakeBasesChange(emptyList())
                else if (cakeBases.isEmpty() && availableBases.isNotEmpty()) pickingFor = 0
            }
        )
    }

    if (on) {
        if (availableBases.isEmpty()) {
            Notice(
                "Todavía no hay bizcochos. Créalos en Preparaciones: primero la masa (tipo \"Masa de " +
                    "bizcocho\") y después el bizcocho o molde (tipo \"Bizcocho\"), con la masa y las onzas que lleva."
            )
        }
        if (cakeBases.isEmpty() && availableBases.isNotEmpty()) {
            OutlinedButton(onClick = { pickingFor = 0 }, modifier = Modifier.fillMaxWidth()) {
                Text("Elegir el bizcocho", fontWeight = FontWeight.SemiBold)
            }
        }
        cakeBases.forEachIndexed { idx, deco ->
            val base = basesById[deco.preparationId]
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = BrandColors.PrimaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { pickingFor = idx }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    base?.name ?: deco.preparationName.ifEmpty { "Bizcocho" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = BrandColors.Primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = "Cambiar bizcocho", tint = BrandColors.Primary)
                            }
                            Text(
                                base?.let { baseSubtitle(it) } ?: "Ya no está en Preparaciones: elige otro",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (base == null) BrandColors.AccentDeep else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (cakeBases.size > 1) {
                            IconButton(onClick = { onCakeBasesChange(cakeBases.filterIndexed { i, _ -> i != idx }) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Quitar", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = deco.portionsPerBase().takeIf { it > 0 }?.toString().orEmpty(),
                            onValueChange = { t ->
                                val n = t.filter { it.isDigit() }.take(3).toIntOrNull()?.takeIf { it > 0 }
                                onCakeBasesChange(cakeBases.mapIndexed { i, d ->
                                    if (i == idx) d.copy(unitsPerProduct = n?.let { 1.0 / it } ?: 0.0) else d
                                })
                            },
                            label = { Text("Salen de 1 bizcocho") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(150.dp)
                        )
                        Text(
                            when (val n = deco.portionsPerBase()) {
                                0 -> "Pon 1 si el pastel lleva el bizcocho entero, o cuántas porciones cortas de uno."
                                1 -> "Lleva un bizcocho entero."
                                else -> "De un bizcocho cortas $n."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (deco.portionsPerBase() == 0) BrandColors.AccentDeep else BrandColors.TextSlate,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        if (cakeBases.isNotEmpty() && availableBases.size > cakeBases.size) {
            TextButton(onClick = { pickingFor = cakeBases.size }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Lleva otro bizcocho más")
            }
        }
        if (cakeBases.isNotEmpty()) {
            Text(
                "La masa la pone el bizcocho: este producto no necesita receta ni peso en crudo. En el " +
                    "lote sale junto con los otros pasteles de la misma masa.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (CakeIssue.BASE_AND_RECIPE in issues) {
        Notice(
            "También está en \"Productos que genera\" de ${recipeNames.joinToString(", ")}. Quítalo de esa " +
                "receta (Recetas → editar → Productos que genera): si no, la masa se descuenta dos veces y " +
                "en el lote sale con el pan de esa receta, no con su bizcocho."
        )
    }
    if (CakeIssue.BASE_UNCONFIGURED in issues) {
        Notice(
            "A ese bizcocho le falta la masa o las onzas por molde (Preparaciones → el bizcocho). Hasta " +
                "entonces el repostero no puede hornearlo desde el lote."
        )
    }
    if (!on && isPastry && CakeIssue.NO_BASE_NO_RECIPE in issues) {
        Notice(
            "Sin bizcocho ni receta: en el lote sale suelto y no descuenta nada. Si va sobre bizcocho, " +
                "prende el interruptor de arriba."
        )
    }
}

/** "Premezcla vainilla · 22 oz de masa · tener 4 fríos". */
internal fun baseSubtitle(base: Preparation): String = buildList {
    add(base.batterPreparationName.ifEmpty { "Sin masa asignada" })
    if (base.batterGramsPerUnit > 0.0) add("${convertUnits(base.batterGramsPerUnit, "gr", "oz").fmtTrim(1)} oz de masa")
    if (base.stockMinimumUnits > 0.0) add("tener ${base.stockMinimumUnits.fmtTrim(1)} fríos")
}.joinToString(" · ")

@Composable
private fun Notice(text: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = BrandColors.AccentDeep.copy(alpha = 0.08f),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = BrandColors.AccentDeep,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Composable
private fun BasePickerDialog(
    bases: List<Preparation>,
    onPick: (Preparation) -> Unit,
    onDismiss: () -> Unit
) {
    // Agrupados por masa: así se ve que frutas y tres leches salen de la misma vainilla.
    val byBatter = bases.groupBy { it.batterPreparationName.ifEmpty { "Sin masa asignada" } }
        .entries.sortedBy { it.key.lowercase() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("¿Sobre qué bizcocho va?", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (bases.isEmpty()) {
                    Text("No hay más bizcochos.", style = MaterialTheme.typography.bodySmall)
                }
                byBatter.forEach { (batter, list) ->
                    Text(
                        batter,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = BrandColors.Primary,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                    )
                    list.sortedBy { it.name.lowercase() }.forEach { b ->
                        Column(
                            Modifier.fillMaxWidth().clickable { onPick(b) }.padding(vertical = 10.dp, horizontal = 4.dp)
                        ) {
                            Text(b.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            Text(baseSubtitle(b), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } }
    )
}
