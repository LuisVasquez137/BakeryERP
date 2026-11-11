package com.bakery.erp.presentation.treasury

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SouthWest
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.unit.Dp
import com.bakery.erp.domain.StatementMonth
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.bakery.erp.domain.splitWhere
import com.bakery.erp.domain.TreasuryDaySummary
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.ui.theme.ChipEmphasis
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

internal fun StatementEntry.title(): String = when {
    isGroup -> "Ventas con tarjeta"
    // A quién se pagó, no solo "Pago a proveedor": así se reconoce sin abrirlo.
    main.type == TreasuryMovementType.PURCHASE_PAYMENT && main.sourceLabel.isNotBlank() -> "Pago a ${main.sourceLabel}"
    else -> TreasuryMovementType.label(main.type)
}

/** Sucursal que se resalta en el renglón (retiros recibidos), o null. */
internal fun StatementEntry.branchBadge(): String? =
    if (main.type == TreasuryMovementType.DRAWER_PICKUP) splitWhere(main.sourceLabel).first.takeIf { it.isNotBlank() } else null

/** Dónde pasó y de qué: la sucursal y caja, el proveedor, la nota. */
internal fun StatementEntry.detail(): String {
    val m = main
    val source = when (m.type) {
        TreasuryMovementType.PURCHASE_PAYMENT -> ""                       // ya va en el título
        TreasuryMovementType.DRAWER_PICKUP -> splitWhere(m.sourceLabel).second  // la sucursal va resaltada
        else -> m.sourceLabel
    }
    val base = listOf(source, m.description).filter { it.isNotBlank() }.joinToString(" · ")
    if (!isGroup) return base
    val bank = gross - amount
    return listOf(base, "vendido Q${gross.fmtMoney()} − banco Q${bank.fmtMoney()}").filter { it.isNotBlank() }.joinToString(" · ")
}

private fun signed(amount: Double) = "${if (amount >= 0) "+" else "−"}Q${abs(amount).fmtMoney()}"

private fun amountColor(amount: Double) = if (amount >= 0) BrandColors.Success else BrandColors.Danger

// ── Búsqueda ────────────────────────────────────────────────────────────────

/** Minúsculas y sin tildes: "deposito" encuentra "Depósito". */
private fun String.searchable(): String = lowercase().map {
    when (it) { 'á' -> 'a'; 'é' -> 'e'; 'í' -> 'i'; 'ó' -> 'o'; 'ú', 'ü' -> 'u'; else -> it }
}.joinToString("")

/**
 * El renglón contiene todas las palabras de [query] en su título, detalle, cuenta o monto
 * ("pacaja 350" encuentra el retiro de Pacajá de Q350.00).
 */
internal fun StatementEntry.matches(query: String, accountName: String): Boolean {
    val words = query.searchable().split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return true
    val amounts = listOf(abs(amount), gross).filter { it != 0.0 }
        .flatMap { listOf(it.fmtMoney(), it.fmtMoney().replace(",", "")) }
    val haystack = (listOf(title(), detail(), accountName, main.description, main.sourceLabel) + amounts)
        .joinToString(" ").searchable()
    return words.all { it in haystack }
}

/** Filtra los días del estado de cuenta; el "Quedó" de cada renglón no cambia. */
internal fun TreasuryStatement.filtered(query: String, accountName: (String) -> String): TreasuryStatement {
    if (query.isBlank()) return this
    val kept = days.mapNotNull { d ->
        val entries = d.entries.filter { it.matches(query, accountName(it.accountId)) }
        if (entries.isEmpty()) null else StatementDay(d.date, entries.sumOf { it.amount }, entries)
    }
    return TreasuryStatement(kept, truncated)
}

private val MONTHS_LONG = listOf("Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio", "Julio", "Agosto",
    "Septiembre", "Octubre", "Noviembre", "Diciembre")

internal fun StatementMonth.label(): String = "${MONTHS_LONG[month - 1]} $year"

/**
 * Lo que queda clavado arriba al bajar por los movimientos: el mes (de uno en uno), la búsqueda
 * y el filtro de cuenta, con lo que entró y salió en lo que se está viendo.
 */
@Composable
internal fun StatementToolbar(
    month: StatementMonth,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onMonth: (StatementMonth) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    accounts: List<AccountWithBalance>,
    selectedAccount: String?,
    onAccount: (String?) -> Unit,
    shown: TreasuryStatement
) {
    Column(
        Modifier.fillMaxWidth().background(BrandColors.Ivory).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onMonth(month.previous()) }, enabled = canGoBack) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mes anterior")
            }
            Text(month.label(), Modifier.weight(1f), textAlign = TextAlign.Center,
                fontWeight = FontWeight.SemiBold, color = BrandColors.Primary, style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { onMonth(month.next()) }, enabled = canGoForward) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mes siguiente")
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Buscar sucursal, proveedor o monto", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Close, "Borrar búsqueda") }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                focusedBorderColor = BrandColors.Primary
            )
        )
        if (accounts.size > 1) AccountFilterRow(accounts, selectedAccount, onAccount)
        val entries = shown.days.flatMap { it.entries }
        val cameIn = entries.filter { it.amount > 0 }.sumOf { it.amount }
        val wentOut = entries.filter { it.amount < 0 }.sumOf { -it.amount }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Entró Q${cameIn.fmtMoney()}", color = BrandColors.Success, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelLarge)
            Text("Salió Q${wentOut.fmtMoney()}", color = BrandColors.Danger, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Ícono del renglón: flecha hacia arriba si entró (verde), hacia abajo si salió (rojo), en círculo pálido. */
@Composable
private fun DirectionIcon(amount: Double, size: Dp = 32.dp) {
    val income = amount >= 0
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (income) BrandColors.SuccessSoft else BrandColors.DangerSoft),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (income) Icons.Default.NorthEast else Icons.Default.SouthWest,
            contentDescription = if (income) "Entró" else "Salió",
            tint = if (income) BrandColors.Success else BrandColors.Danger,
            modifier = Modifier.size(size * 0.55f)
        )
    }
}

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

/** Una sola fila que se desliza de lado: con varias cuentas no se come el espacio de la lista. */
@Composable
internal fun AccountFilterRow(accounts: List<AccountWithBalance>, selected: String?, onSelect: (String?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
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
    onOpen: (StatementEntry) -> Unit,
    onDaySummary: (StatementDay) -> Unit
) {
    if (isWide) item(key = "st_header") { TableHeader(showAccount) }
    statement.days.forEach { day ->
        item(key = "day_${day.date}") { DayHeader(day, onSummary = { onDaySummary(day) }) }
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
private fun DayHeader(day: StatementDay, onSummary: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(dayLabel(day.date), fontWeight = FontWeight.SemiBold, color = BrandColors.Primary,
                style = MaterialTheme.typography.labelLarge)
            Text("Neto del día ${signed(day.net)}", color = amountColor(day.net), style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold)
        }
        TextButton(onClick = onSummary) { Text("Resumen del día") }
    }
}

/** Título del renglón; en un retiro recibido la sucursal va en un chip para que salte a la vista. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryTitle(e: StatementEntry) {
    val branch = e.branchBadge()
    if (branch == null) {
        Text(e.title(), fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Retiro de caja", fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate,
            modifier = Modifier.align(Alignment.CenterVertically))
        BrandChip(branch, ChipTone.INFO, ChipEmphasis.SOLID)
    }
}

@Composable
private fun ListRow(e: StatementEntry, showAccount: Boolean, account: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White)
            .clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DirectionIcon(e.amount)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            EntryTitle(e)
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
        HeaderCell("Hora", Modifier.width(TimeCol + 32.dp), TextAlign.Start)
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
            DirectionIcon(e.amount, 24.dp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EntryTitle(e)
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
            MoneyCell(if (e.amount < 0) "Q${abs(e.amount).fmtMoney()}" else "", BrandColors.Danger, FontWeight.SemiBold)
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

// ── Resumen del día ─────────────────────────────────────────────────────────

/**
 * El consolidado del día: el total de retiros recibidos (para comprobar que llegó cabal a la caja
 * general) y lo cobrado con tarjeta por terminal (para cotejar con el cierre de lote de cada POS).
 */
@Composable
internal fun DaySummaryDialog(summary: TreasuryDaySummary, accountName: (String) -> String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Resumen · ${dayLabel(summary.date)}") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (summary.isEmpty) {
                    Text("Este día no hubo retiros, tarjeta ni pagos a proveedor.", color = BrandColors.MutedSlate)
                }

                if (summary.pickups.isNotEmpty()) {
                    SummaryHeader("Retiros de caja recibidos", summary.pickupsReceived)
                    summary.pickups.groupBy { it.branch }.forEach { (branch, list) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                BrandChip(branch, ChipTone.INFO, ChipEmphasis.SOLID)
                                list.forEach { p ->
                                    Text(
                                        listOf(p.register, timeLabel(p.date), "Q${p.received.fmtMoney()}")
                                            .filter { it.isNotBlank() }.joinToString(" · "),
                                        color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                                    )
                                    if (abs(p.difference) >= 0.01) Text(
                                        "La caja dijo Q${p.expected.fmtMoney()} " +
                                            if (p.difference < 0) "(faltaron Q${(-p.difference).fmtMoney()})"
                                            else "(sobraron Q${p.difference.fmtMoney()})",
                                        color = BrandColors.Danger, style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            Text("Q${list.sumOf { it.received }.fmtMoney()}", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    val diff = summary.pickupsReceived - summary.pickupsExpected
                    Text(
                        if (abs(diff) < 0.01) "Llegó cabal: Q${summary.pickupsReceived.fmtMoney()} de ${summary.pickups.size} retiro(s)."
                        else "Las cajas dijeron Q${summary.pickupsExpected.fmtMoney()}; llegaron Q${summary.pickupsReceived.fmtMoney()}.",
                        color = if (abs(diff) < 0.01) BrandColors.Success else BrandColors.Danger,
                        style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold
                    )
                    HorizontalDivider(color = BrandColors.ChartTrack)
                }

                if (summary.cards.isNotEmpty()) {
                    SummaryHeader("Tarjeta por terminal POS", summary.cardGross)
                    summary.cards.forEach { c ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                Text(c.terminal, fontWeight = FontWeight.Medium, color = BrandColors.TextSlate)
                                Text(
                                    listOf(accountName(c.accountId), c.where.joinToString(", ")).filter { it.isNotBlank() }.joinToString(" · "),
                                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    "Comisión e IVA Q${c.fees.fmtMoney()} · retención Q${c.retention.fmtMoney()} · " +
                                        "te queda Q${c.net.fmtMoney()}",
                                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text("Q${c.gross.fmtMoney()}", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(
                        "El monto de cada terminal es el que debe dar su cierre de lote. Cuenta los turnos " +
                            "cerrados ese día (y los abiertos, si es hoy).",
                        color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                    )
                    HorizontalDivider(color = BrandColors.ChartTrack)
                }

                if (summary.transferSales >= 0.01) SummaryLine("Transferencias de clientes", summary.transferSales)
                if (summary.bankDeposits >= 0.01) SummaryLine("Depósitos de caja al banco", summary.bankDeposits)

                if (summary.purchasePayments.isNotEmpty()) {
                    SummaryHeader("Pagos a proveedores", summary.purchasePaymentsTotal)
                    summary.purchasePayments.forEach { p ->
                        Row(Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text(p.payee, color = BrandColors.TextSlate)
                                if (p.detail.isNotBlank()) Text(p.detail, color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                            }
                            Text("Q${p.amount.fmtMoney()}")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } }
    )
}

@Composable
private fun SummaryHeader(text: String, total: Double) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(text, Modifier.weight(1f), fontWeight = FontWeight.Bold, color = BrandColors.Primary)
        Text("Q${total.fmtMoney()}", fontWeight = FontWeight.Bold, color = BrandColors.Primary)
    }
}

@Composable
private fun SummaryLine(text: String, total: Double) {
    Row(Modifier.fillMaxWidth()) {
        Text(text, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
        Text("Q${total.fmtMoney()}", fontWeight = FontWeight.SemiBold)
    }
}
