package com.bakery.erp.presentation.purchases

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.BarcodeHit
import com.bakery.erp.model.BarcodeSupplierOption
import com.bakery.erp.model.PurchaseFormat
import com.bakery.erp.model.PurchaseLine
import com.bakery.erp.model.itemName
import com.bakery.erp.model.lineTotal
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtMoney

/**
 * Escanear una factura en vez de recorrer el catálogo del proveedor.
 *
 * Es un MODO del formulario de factura de siempre, no una pantalla aparte: la factura escaneada
 * tiene proveedor, IVA, crédito, vencimientos y caja igual que la tecleada, y una segunda
 * pantalla para lo mismo se queda atrás en cuanto ésta cambie. Lo que el modo cambia es cómo
 * se llenan las líneas: código → cantidad → siguiente.
 *
 * Solo cámara a propósito (decisión de nov 2026): un lector físico teclea el código donde
 * esté el foco y en caja se confundiría con lo que se está cobrando.
 */
internal sealed interface ScanStep {
    /** Primer código de una factura sin proveedor, que varios proveedores venden. */
    data class PickSupplier(val code: String, val options: List<BarcodeSupplierOption>) : ScanStep

    /** Se sabe qué es y en qué presentación: solo la cantidad. [replace] = corregir la línea. */
    data class Quantity(
        val code: String,
        val hit: BarcodeHit,
        val format: PurchaseFormat?,
        val replace: Boolean = false
    ) : ScanStep

    /** Ítem conocido, pero este proveedor no tiene esa presentación (o no tiene ninguna). */
    data class NewPresentation(val code: String, val hit: BarcodeHit, val template: PurchaseFormat?) : ScanStep

    /** Nadie tiene el código: ¿es un insumo o un producto de reventa? */
    data class Unknown(val code: String) : ScanStep

    /** Ya se eligió el tipo: el diálogo de catálogo (elegir existente o crear) con el código. */
    data class LinkIngredient(val code: String) : ScanStep
    data class LinkProduct(val code: String) : ScanStep
}

// ── Panel del modo escaneo ──────────────────────────────────────────────────

@Composable
internal fun InvoiceScanPanel(
    hasSupplier: Boolean,
    canScan: Boolean,
    lines: List<PurchaseLine>,
    onScan: () -> Unit,
    onEditLine: (PurchaseLine) -> Unit,
    onRemoveLine: (PurchaseLine) -> Unit,
    onExitScan: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = BrandColors.PrimaryContainer
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                if (hasSupplier) "Escanea cada producto de la factura"
                else "Escanea el primer producto: la factura toma su proveedor",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = BrandColors.Primary
            )
            if (!canScan) {
                Text(
                    "Este equipo no tiene cámara para escanear. Usa el catálogo del proveedor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Button(
                    onClick = onScan,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary, contentColor = Color.White)
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(if (lines.isEmpty()) "Escanear producto" else "Escanear otro", style = MaterialTheme.typography.titleMedium)
                }
            }
            if (lines.isNotEmpty()) {
                Text(
                    "En la factura (${lines.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = BrandColors.Primary
                )
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface) {
                    Column {
                        lines.forEachIndexed { i, line ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            ScannedLineRow(line, onClick = { onEditLine(line) }, onRemove = { onRemoveLine(line) })
                        }
                    }
                }
                Text(
                    "Toca una línea para corregir la cantidad o el precio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (hasSupplier) {
                TextButton(onClick = onExitScan) { Text("Ver el catálogo del proveedor") }
            }
        }
    }
}

@Composable
private fun ScannedLineRow(line: PurchaseLine, onClick: () -> Unit, onRemove: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                line.itemName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val packages = line.packagesReceived.takeIf { it > 0.0 } ?: line.quantityReceived
            Text(
                "${formatPurchaseQty(packages)} × ${line.packageDescription.ifBlank { line.ingredientUnit }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            "Q ${line.lineTotal.fmtMoney()}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = BrandColors.Primary
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Default.Delete, contentDescription = "Quitar", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
        }
    }
}

// ── ¿De qué proveedor es la factura? ────────────────────────────────────────

@Composable
internal fun ScanSupplierPickerDialog(
    itemName: String,
    options: List<BarcodeSupplierOption>,
    onPick: (BarcodeSupplierOption) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("¿De qué proveedor es la factura?") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "$itemName lo venden varios proveedores. Se pregunta una sola vez: los demás " +
                        "productos se cargan a la misma factura.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                options.forEach { opt ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onPick(opt) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(opt.supplierName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            Text(
                                opt.format?.label ?: "Por unidad",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (opt.price > 0.0) {
                            Text("Q ${opt.price.fmt(2)}", style = MaterialTheme.typography.titleSmall, color = BrandColors.Primary)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

// ── Cantidad ────────────────────────────────────────────────────────────────

/**
 * Lo único que se pregunta por cada código. Abre con "1" seleccionado y el teclado numérico
 * arriba: escanear tres cajas iguales es escanear, Enter, escanear… o escanear una vez y
 * teclear 3. El precio viene de la última compra a este proveedor y se puede corregir.
 */
@Composable
internal fun ScanQuantityDialog(
    itemName: String,
    presentation: String,
    /** "= 24 unidad" cuando la presentación trae varias. */
    unitsNote: String?,
    /** Ya está en la factura con OTRA presentación: se avisa que se reemplaza. */
    conflictNote: String?,
    /** Ya está con ESTA presentación: lo que se sume va encima. */
    alreadyNote: String?,
    initialQty: Double,
    initialPrice: Double,
    replace: Boolean,
    onConfirm: (qty: Double, price: Double, scanAnother: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val qtyInit = if (initialQty > 0) formatPurchaseQty(initialQty) else "1"
    var qty by remember { mutableStateOf(TextFieldValue(qtyInit, TextRange(0, qtyInit.length))) }
    var price by remember { mutableStateOf(if (initialPrice > 0) initialPrice.fmt(2) else "") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val q = qty.text.replace(",", ".").toDoubleOrNull() ?: 0.0
    val p = price.replace(",", ".").toDoubleOrNull() ?: 0.0
    val ok = q > 0.0 && p > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(itemName, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    presentation + (unitsNote?.let { " ($it)" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandColors.Primary,
                    fontWeight = FontWeight.SemiBold
                )
                alreadyNote?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                conflictNote?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = BrandColors.AccentDeep)
                }
                OutlinedTextField(
                    value = qty,
                    onValueChange = { qty = it },
                    label = { Text(if (replace) "Cantidad" else "¿Cuántos vinieron?") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (ok) onConfirm(q, p, !replace) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it },
                    label = { Text("Precio por ${presentation.lowercase()} (Q)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = { if (ok) Text("Total de la línea: Q ${(q * p).fmtMoney()}") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            if (replace) {
                Button(onClick = { onConfirm(q, p, false) }, enabled = ok) { Text("Guardar") }
            } else {
                Button(onClick = { onConfirm(q, p, true) }, enabled = ok) { Text("Agregar y escanear otro") }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                if (!replace) TextButton(onClick = { onConfirm(q, p, false) }, enabled = ok) { Text("Agregar") }
            }
        }
    )
}

// ── Presentación nueva de este proveedor ────────────────────────────────────

/**
 * El producto existe pero este proveedor no lo tenía (o no en este empaque). Se copia lo que
 * se sabe de otra presentación —"Caja 24"— y solo se completa el precio de ESTE proveedor.
 * La presentación queda guardada con el código: la próxima factura ya no pregunta.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScanNewPresentationDialog(
    itemName: String,
    supplierName: String,
    isProduct: Boolean,
    /** Unidad en que se vende el producto, o las unidades permitidas del insumo. */
    units: List<String>,
    template: PurchaseFormat?,
    isSaving: Boolean,
    onConfirm: (description: String, unit: String, unitsPerPackage: Double, price: Double, qty: Double) -> Unit,
    onDismiss: () -> Unit
) {
    var description by remember { mutableStateOf(template?.description ?: "Unidad") }
    var unit by remember { mutableStateOf(template?.unit?.takeIf { it in units } ?: units.firstOrNull().orEmpty()) }
    var perPackage by remember { mutableStateOf(template?.unitsPerPackage?.let { formatPurchaseQty(it) } ?: "1") }
    var price by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }
    val upp = perPackage.replace(",", ".").toDoubleOrNull() ?: 0.0
    val p = price.replace(",", ".").toDoubleOrNull() ?: 0.0
    val q = qty.replace(",", ".").toDoubleOrNull() ?: 0.0
    val ok = description.isNotBlank() && upp > 0 && p > 0 && q > 0 && unit.isNotBlank() && !isSaving

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$itemName en $supplierName") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Este proveedor todavía no tenía esta presentación. Se guarda con el código para " +
                        "la próxima factura.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = description, onValueChange = { description = it },
                    label = { Text("Presentación") }, placeholder = { Text("Ej: Caja 24, Saco 50 lb") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                if (!isProduct && units.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        units.forEach { u ->
                            FilterChip(selected = u == unit, onClick = { unit = u }, label = { Text(u) })
                        }
                    }
                }
                OutlinedTextField(
                    value = perPackage, onValueChange = { perPackage = it },
                    label = { Text("¿Cuántos ${unit.ifBlank { "unidad" }} trae?") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = price, onValueChange = { price = it },
                    label = { Text("Precio de la presentación (Q)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = qty, onValueChange = { qty = it },
                    label = { Text("¿Cuántos vinieron?") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(description.trim(), unit, upp, p, q) }, enabled = ok) { Text("Guardar y agregar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

// ── Código que nadie tiene ──────────────────────────────────────────────────

@Composable
internal fun ScanUnknownCodeDialog(
    code: String,
    usesResale: Boolean,
    onIngredient: () -> Unit,
    onProduct: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Código nuevo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Ningún producto tiene el código $code. Elígelo del catálogo si ya existe, o " +
                        "créalo aquí mismo: queda guardado con este código.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = onIngredient, modifier = Modifier.fillMaxWidth()) {
                    Text("Insumo o suministro")
                }
                if (usesResale) {
                    OutlinedButton(onClick = onProduct, modifier = Modifier.fillMaxWidth()) {
                        Text("Producto de reventa")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
