package com.bakery.erp.presentation.pos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.PickupReminder
import com.bakery.erp.model.PickupUrgency
import com.bakery.erp.model.StockTransfer
import com.bakery.erp.model.User
import com.bakery.erp.model.deliveryDayLabel
import com.bakery.erp.model.pickupStripSummary
import com.bakery.erp.model.pickupUrgency
import com.bakery.erp.model.quantityLabel
import com.bakery.erp.presentation.transfers.canReceive
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipEmphasis
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmtClockTime
import com.bakery.erp.util.fmtMoney
import kotlinx.datetime.TimeZone

private val tz get() = TimeZone.currentSystemDefault()

/**
 * Franja fija sobre el catálogo: traslados por recibir y encargos por entregar en esta sucursal.
 * No ocupa lugar si no hay nada. El color sube con la urgencia: rojo si hay algo atrasado,
 * naranja si hay algo para hoy o un traslado esperando, beige si solo hay de otros días.
 */
@Composable
internal fun PosRemindersStrip(
    pickups: List<PickupReminder>,
    transfers: List<StockTransfer>,
    nowMillis: Long,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (pickups.isEmpty() && transfers.isEmpty()) return
    val urgencies = pickups.map { pickupUrgency(it, nowMillis, tz) }
    val overdue = PickupUrgency.OVERDUE in urgencies
    val today = urgencies.any { it == PickupUrgency.TODAY || it == PickupUrgency.SOON }
    val (bg, ink) = when {
        overdue -> BrandColors.DangerSoft to BrandColors.Danger
        today || transfers.isNotEmpty() -> BrandColors.Accent to BrandColors.OnAccent
        else -> BrandColors.Sand to BrandColors.TextSlate
    }
    Surface(color = bg, modifier = modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (transfers.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.LocalShipping, null, tint = ink, modifier = Modifier.size(18.dp))
                    Text(
                        if (transfers.size == 1) "Traslado de ${transfers.first().originBranchName} por recibir"
                        else "${transfers.size} traslados por recibir",
                        color = ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (pickups.isNotEmpty()) {
                Row(
                    Modifier.weight(1f, fill = false),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Cake, null, tint = ink, modifier = Modifier.size(18.dp))
                    Text(
                        pickupStripSummary(pickups, nowMillis, tz),
                        color = ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text("Ver", color = ink, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** La lista completa al tocar la franja. */
@Composable
internal fun PosRemindersListDialog(
    pickups: List<PickupReminder>,
    transfers: List<StockTransfer>,
    nowMillis: Long,
    user: User?,
    onOpenTransfer: (StockTransfer) -> Unit,
    onDismiss: () -> Unit,
    /** "Entregar" un anticipo: llena el carrito con su encargo. Null = sin botón. */
    onDeliver: ((PickupReminder) -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pendientes de esta sucursal") },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (transfers.isNotEmpty()) {
                    item { SectionTitle("Traslados por recibir") }
                    items(transfers, key = { "t" + it.id }) { t -> TransferReminderCard(t, user, onOpenTransfer) }
                }
                if (pickups.isNotEmpty()) {
                    item { SectionTitle("Encargos por entregar") }
                    items(pickups, key = { it.key }) { p -> PickupReminderCard(p, nowMillis, onDeliver) }
                }
                if (pickups.isEmpty() && transfers.isEmpty()) {
                    item { Text("No hay nada pendiente.", color = BrandColors.MutedSlate) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } }
    )
}

/** El aviso que interrumpe: al abrir la caja, o después de una venta. */
@Composable
internal fun PosReminderAlert(
    dialog: PosReminderDialog,
    nowMillis: Long,
    user: User?,
    onOpenTransfer: (StockTransfer) -> Unit,
    onDismiss: () -> Unit,
    /** "Entregar" un anticipo: llena el carrito con su encargo. Null = sin botón. */
    onDeliver: ((PickupReminder) -> Unit)? = null
) {
    val (title, pickups, transfers) = when (dialog) {
        is PosReminderDialog.Opening -> Triple("Para hoy en esta sucursal", dialog.pickups, dialog.transfers)
        is PosReminderDialog.TransferNag -> Triple(
            if (dialog.transfers.size == 1) "Hay un traslado por recibir" else "Hay ${dialog.transfers.size} traslados por recibir",
            emptyList(), dialog.transfers
        )
        is PosReminderDialog.PickupSoon -> Triple("Recogen en la próxima hora", dialog.pickups, emptyList())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (dialog is PosReminderDialog.TransferNag) {
                    item {
                        Text(
                            "Mientras no se reciba, lo que llegó no está en el inventario de la tienda y la caja " +
                                "lo marca como sobreventa. Cuéntalo y dale Recibir.",
                            style = MaterialTheme.typography.bodyMedium, color = BrandColors.TextSlate
                        )
                    }
                }
                if (dialog is PosReminderDialog.Opening && transfers.isNotEmpty()) item { SectionTitle("Traslados por recibir") }
                items(transfers, key = { "t" + it.id }) { t -> TransferReminderCard(t, user, onOpenTransfer) }
                if (dialog is PosReminderDialog.Opening && pickups.isNotEmpty()) item { SectionTitle("Encargos de hoy") }
                items(pickups, key = { it.key }) { p -> PickupReminderCard(p, nowMillis, onDeliver) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(if (dialog is PosReminderDialog.TransferNag) "Más tarde" else "Entendido")
            }
        }
    )
}

/** Al cerrar caja con encargos que ya pasaron de hora: no bloquea, pero que no se olviden. */
@Composable
internal fun OverduePickupsCloseDialog(
    overdue: List<PickupReminder>,
    nowMillis: Long,
    onCloseAnyway: () -> Unit,
    onDismiss: () -> Unit,
    onDeliver: ((PickupReminder) -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Encargos sin entregar") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text(
                        "Ya pasó la hora de estos encargos y nadie los ha entregado. Si el cliente ya se los llevó, " +
                            "tócale Entregar y cóbralo para que salga del inventario, o marca el pedido como entregado.",
                        style = MaterialTheme.typography.bodyMedium, color = BrandColors.TextSlate
                    )
                }
                items(overdue, key = { it.key }) { p -> PickupReminderCard(p, nowMillis, onDeliver) }
            }
        },
        confirmButton = { Button(onClick = onCloseAnyway) { Text("Cerrar caja de todos modos") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Volver") } }
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontWeight = FontWeight.SemiBold, color = BrandColors.Primary,
        style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun TransferReminderCard(t: StockTransfer, user: User?, onOpen: (StockTransfer) -> Unit) {
    val canReceive = user?.canReceive(t) == true
    Surface(shape = RoundedCornerShape(10.dp), color = BrandColors.Sand, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("De ${t.originBranchName} · ${t.folio}", fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
            Text(
                t.lines.take(4).joinToString { "${it.quantityLabel()} ${it.itemName}" } +
                    if (t.lines.size > 4) " y ${t.lines.size - 4} más" else "",
                style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate
            )
            Text(
                listOfNotNull(
                    t.sentAt.takeIf { it > 0L }?.let { "Enviado ${it.fmtClockTime()}" },
                    t.sentByName.takeIf { it.isNotBlank() }?.let { "por $it" }
                ).joinToString(" "),
                style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
            )
            if (canReceive) {
                Button(onClick = { onOpen(t) }, modifier = Modifier.align(Alignment.End)) { Text("Recibir") }
            } else {
                Text("Avísale a la encargada para que lo reciba.", style = MaterialTheme.typography.bodySmall,
                    color = BrandColors.Primary, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PickupReminderCard(p: PickupReminder, nowMillis: Long, onDeliver: ((PickupReminder) -> Unit)?) {
    val urgency = pickupUrgency(p, nowMillis, tz)
    Surface(shape = RoundedCornerShape(10.dp), color = BrandColors.Sand, modifier = Modifier.fillMaxWidth()) {
      Column {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.customerName.ifBlank { "Cliente" }, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Text(p.what, style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
                Text(
                    listOfNotNull(
                        if (p.dueAt > 0L) {
                            val label = deliveryDayLabel(p.dueAt, nowMillis, tz)
                            if (p.hasTime) label else label.split(' ').dropLast(2).joinToString(" ") + " (sin hora)"
                        } else "Sin fecha",
                        if (p.isHomeDelivery) "A domicilio" else null,
                        p.customerPhone.takeIf { it.isNotBlank() },
                        p.leftAtBranchName.takeIf { it.isNotBlank() }?.let { "Dejó anticipo en $it" }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                )
                Text(
                    when {
                        p.depositFolio.isNotBlank() -> "Anticipo ${p.depositFolio}: Q ${p.depositRemaining.fmtMoney(2)}"
                        p.balanceDue != null -> "Sin anticipo · cobrar Q ${p.balanceDue.fmtMoney(2)}"
                        else -> "Sin anticipo"
                    },
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.Primary, fontWeight = FontWeight.SemiBold
                )
            }
            urgencyChip(urgency)?.let { (text, tone) -> BrandChip(text, tone, ChipEmphasis.SOLID) }
        }
        if (onDeliver != null && p.canDeliver) {
            Button(onClick = { onDeliver(p) }, modifier = Modifier.align(Alignment.End).padding(end = 10.dp, bottom = 10.dp)) {
                Text("Entregar")
            }
        }
      }
    }
}

private fun urgencyChip(u: PickupUrgency): Pair<String, ChipTone>? = when (u) {
    PickupUrgency.OVERDUE -> "Atrasado" to ChipTone.DANGER
    PickupUrgency.SOON -> "En menos de 1 hora" to ChipTone.ATTENTION
    PickupUrgency.TODAY -> "Hoy" to ChipTone.ATTENTION
    PickupUrgency.TOMORROW -> "Mañana" to ChipTone.INFO
    PickupUrgency.LATER, PickupUrgency.NO_DATE -> null
}
