package com.bakery.erp.presentation.treasury

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.domain.StatementDay
import com.bakery.erp.domain.StatementEntry
import com.bakery.erp.domain.TreasuryStatement
import com.bakery.erp.domain.isAutomatic
import com.bakery.erp.model.TreasuryMovementType
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtMoney
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.Instant

// ── Textos de un renglón ────────────────────────────────────────────────────

internal fun StatementEntry.title(): String =
    if (isGroup) "Ventas con tarjeta" else TreasuryMovementType.label(main.type)

/** Dónde pasó y de qué: la sucursal y caja, el proveedor, la nota. */
internal fun StatementEntry.detail(): String {
    val m = main
    val base = listOf(m.sourceLabel, m.description).filter { it.isNotBlank() }.joinToString(" · ")
    if (!isGroup) return base
    val bank = gross - amount
    return listOf(base, "vendido Q${gross.fmtMoney()} − banco Q${bank.fmtMoney()}").filter { it.isNotBlank() }.joinToString(" · ")
}

private fun signed(amount: Double) = "${if (amount >= 0) "+" else "−"}Q${abs(amount).fmtMoney()}"

private fun amountColor(amount: Double) = if (amount >= 0) BrandColors.Success else BrandColors.TextSlate

private val WEEKDAYS = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
private val MONTHS_SHORT = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

private fun dayLabel(date: LocalDate): String {
    val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    val name = "${WEEKDAYS[date.dayOfWeek.ordinal]} ${date.dayOfMonth} ${MONTHS_SHORT[date.monthNumber - 1]}"
    return when (date) {
        today -> "Hoy · $name"
        today.minus(DatePeriod(days = 1)) -> "Ayer · $name"
        else -> name.replaceFirstChar { it.uppercase() }
    }
}

private fun timeLabel(millis: Long): String {
    val d = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${d.hour}:${d.minute.toString().padStart(2, '0')}"
}

// ── Filtro por cuenta ───────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountFilterRow(accounts: List<AccountWithBalance>, selected: String?, onSelect: (String?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("Todas") })
        accounts.forEach { a ->
            FilterChip(selected = selected == a.account.id, onClick = { onSelect(a.account.id) }, label = { Text(a.name) })
        }
    }
}

// ── Lista / tabla ───────────────────────────────────────────────────────────

/**
 * Los renglones del estado de cuenta dentro de la lista de la pantalla. En pantalla ancha va en
 * tabla (Entró / Salió / Quedó, como el estado de cuenta del banco); en teléfono, una tarjeta por
 * renglón con el monto y lo que quedó a la derecha, porque cinco columnas no caben.
 */
internal fun LazyListScope.statementItems(
    statement: TreasuryStatement,
    isWide: Boolean,
    showAccount: Boolean,
    accountName: (String) -> String,
    onOpen: (StatementEntry) -> Unit
) {
    if (isWide) item(key = "st_header") { TableHeader(showAccount) }
    statement.days.forEach { day ->
        item(key = "day_${day.date}") { DayHeader(day) }
        items(day.entries, key = { "st_" + it.key }) { e ->
            if (isWide) TableRow(e, showAccount, accountName(e.accountId), onOpen = { onOpen(e) })
            else ListRow(e, showAccount, accountName(e.accountId), onOpen = { onOpen(e) })
        }
    }
    if (statement.truncated) item(key = "st_more") {
        Text(
            "Se muestran los últimos movimientos. Elige una cuenta para ver los suyos.",
            color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}

@Composable
private fun DayHeader(day: StatementDay) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(dayLabel(day.date), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = BrandColors.Primary,
            style = MaterialTheme.typography.labelLarge)
        Text("Neto del día ${signed(day.net)}", color = amountColor(day.net), style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ListRow(e: StatementEntry, showAccount: Boolean, account: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White)
            .clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(e.title(), fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
            val sub = listOfNotNull(timeLabel(e.date), account.takeIf { showAccount }, e.detail().takeIf { it.isNotBlank() })
                .joinToString(" · ")
            Text(sub, color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(signed(e.amount), fontWeight = FontWeight.Bold, color = amountColor(e.amount))
            Text("quedó Q${e.balanceAfter.fmtMoney()}", color = balanceColor(e.balanceAfter),
                style = MaterialTheme.typography.labelSmall)
        }
        if (e.isGroup) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Ver desglose",
            tint = BrandColors.MutedSlate, modifier = Modifier.size(20.dp))
    }
    Spacer(Modifier.height(6.dp))
}

private val TimeCol = 48.dp
private val AccountCol = 130.dp
private val MoneyCol = 100.dp

@Composable
private fun TableHeader(showAccount: Boolean) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
            .background(BrandColors.PrimaryContainer).padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        HeaderCell("Hora", Modifier.width(TimeCol), TextAlign.Start)
        HeaderCell("Movimiento", Modifier.weight(1f), TextAlign.Start)
        if (showAccount) HeaderCell("Cuenta", Modifier.width(AccountCol), TextAlign.Start)
        HeaderCell("Entró", Modifier.width(MoneyCol))
        HeaderCell("Salió", Modifier.width(MoneyCol))
        HeaderCell(if (showAccount) "Quedó (todas)" else "Quedó", Modifier.width(MoneyCol))
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier, align: TextAlign = TextAlign.End) {
    Text(text, modifier, textAlign = align, style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold, color = BrandColors.Primary)
}

@Composable
private fun TableRow(e: StatementEntry, showAccount: Boolean, account: String, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color.White).clickable(onClick = onOpen)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
            Text(timeLabel(e.date), Modifier.width(TimeCol), color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.title(), fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                    if (e.isGroup) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Ver desglose",
                        tint = BrandColors.MutedSlate, modifier = Modifier.size(18.dp))
                }
                val detail = e.detail()
                if (detail.isNotBlank()) Text(detail, color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (showAccount) Text(account, Modifier.width(AccountCol), color = BrandColors.TextSlate,
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            MoneyCell(if (e.amount >= 0) "Q${e.amount.fmtMoney()}" else "", BrandColors.Success, FontWeight.SemiBold)
            MoneyCell(if (e.amount < 0) "Q${abs(e.amount).fmtMoney()}" else "", BrandColors.TextSlate, FontWeight.SemiBold)
            MoneyCell("Q${e.balanceAfter.fmtMoney()}", balanceColor(e.balanceAfter), FontWeight.Bold)
        }
        HorizontalDivider(color = BrandColors.ChartTrack)
    }
}

@Composable
private fun MoneyCell(text: String, color: Color, weight: FontWeight) {
    Text(text, Modifier.width(MoneyCol), textAlign = TextAlign.End, color = color, fontWeight = weight,
        style = MaterialTheme.typography.bodyMedium)
}

private fun balanceColor(balance: Double) = if (balance < 0) BrandColors.Danger else BrandColors.MutedSlate

// ── Desglose de un cobro con tarjeta ────────────────────────────────────────

@Composable
internal fun CardChargeDialog(e: StatementEntry, accountName: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ventas con tarjeta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(listOf(e.main.sourceLabel, accountName).filter { it.isNotBlank() }.joinToString(" · "),
                    color = BrandColors.MutedSlate)
                e.parts.forEach { p ->
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(if (p.type == TreasuryMovementType.CARD_SALES) "Lo que se cobró" else TreasuryMovementType.label(p.type))
                            val note = p.description.substringAfter(" · ", "").takeIf { p.type != TreasuryMovementType.CARD_SALES }
                            if (!note.isNullOrBlank()) Text(note, color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(signed(p.amount), color = amountColor(p.amount), fontWeight = FontWeight.SemiBold)
                    }
                }
                HorizontalDivider(color = BrandColors.ChartTrack)
                Row(Modifier.fillMaxWidth()) {
                    Text("Te quedó en el banco", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Text(signed(e.amount), color = amountColor(e.amount), fontWeight = FontWeight.Bold)
                }
                Text(
                    "La comisión y su IVA son costo (salen en el estado de resultados). La retención es " +
                        "impuesto adelantado, no gasto.",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                )
                if (e.main.isAutomatic) Text(
                    "Automático: sale de las ventas del turno y de la tarifa de la terminal (Cuentas bancarias).",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } }
    )
}
