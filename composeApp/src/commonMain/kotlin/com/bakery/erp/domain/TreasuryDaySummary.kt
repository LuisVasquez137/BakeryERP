package com.bakery.erp.domain

import com.bakery.erp.model.TreasuryMovement
import com.bakery.erp.model.TreasuryMovementType
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Un retiro de caja que llegó a la caja general ese día. [expected] es lo que la caja dijo que
 * salió; en los que entran solos (los cerró el dueño) es igual a [received].
 */
data class DayPickup(
    val branch: String,
    val register: String,
    val received: Double,
    val expected: Double,
    val date: Long,
    val note: String
) {
    val difference: Double get() = received - expected
}

/** Lo cobrado con tarjeta en una terminal ese día: es el número contra el cierre de lote del POS. */
data class DayTerminalCard(
    val terminal: String,
    val accountId: String,
    /** Sucursales y cajas que cobraron con esta terminal. */
    val where: List<String>,
    val gross: Double,
    /** Comisión + su IVA. */
    val fees: Double,
    val retention: Double,
    val turns: Int
) {
    val net: Double get() = gross - fees - retention
}

data class DayPayment(val payee: String, val detail: String, val amount: Double)

/**
 * El consolidado de un día de la tesorería: lo que antes había que sumar renglón por renglón.
 * Sirve para dos cuadres: que el efectivo que el dueño llevó a la caja general cuadre con los
 * retiros, y que lo cobrado con tarjeta cuadre con el cierre de cada terminal POS.
 */
data class TreasuryDaySummary(
    val date: LocalDate,
    val pickups: List<DayPickup>,
    val cards: List<DayTerminalCard>,
    val transferSales: Double,
    val bankDeposits: Double,
    val purchasePayments: List<DayPayment>
) {
    val pickupsReceived: Double get() = pickups.sumOf { it.received }
    val pickupsExpected: Double get() = pickups.sumOf { it.expected }
    val cardGross: Double get() = cards.sumOf { it.gross }
    val cardNet: Double get() = cards.sumOf { it.net }
    val purchasePaymentsTotal: Double get() = purchasePayments.sumOf { it.amount }
    val isEmpty: Boolean get() = pickups.isEmpty() && cards.isEmpty() && transferSales < 0.01 &&
        bankDeposits < 0.01 && purchasePayments.isEmpty()
}

/** "Democracia · Caja 1" → sucursal y caja. Así se guarda el origen de los movimientos de caja. */
internal fun splitWhere(label: String): Pair<String, String> {
    val parts = label.split(" · ", limit = 2)
    return parts[0] to parts.getOrElse(1) { "" }
}

fun treasuryDaySummary(movements: List<TreasuryMovement>, date: LocalDate, timeZone: TimeZone): TreasuryDaySummary {
    val day = movements.filter { Instant.fromEpochMilliseconds(it.date).toLocalDateTime(timeZone).date == date }

    val pickups = day.filter { it.type == TreasuryMovementType.DRAWER_PICKUP }.map { m ->
        val (branch, register) = splitWhere(m.sourceLabel)
        DayPickup(
            branch = branch.ifBlank { "Sin sucursal" },
            register = register,
            received = m.amount,
            // Los automáticos (cierre del dueño) no guardan lo esperado: llegó lo que salió.
            expected = if (m.isAutomatic || m.expectedAmount <= 0.0) m.amount else m.expectedAmount,
            date = m.date,
            note = m.description
        )
    }.sortedWith(compareBy<DayPickup> { it.branch }.thenBy { it.date })

    // Cada turno con tarjeta deja sus cuatro renglones con el mismo turno; la terminal es la
    // descripción del cobro (ver treasuryLedger).
    val cardFamily = day.filter {
        it.sourceSessionId.isNotEmpty() && it.type in setOf(
            TreasuryMovementType.CARD_SALES, TreasuryMovementType.POS_COMMISSION,
            TreasuryMovementType.POS_COMMISSION_VAT, TreasuryMovementType.POS_TAX_RETENTION
        )
    }
    val terminalOfSession = cardFamily.filter { it.type == TreasuryMovementType.CARD_SALES }
        .associate { it.sourceSessionId to it.description.ifBlank { "Terminal" } }
    val cards = cardFamily.groupBy { (terminalOfSession[it.sourceSessionId] ?: "Terminal") to it.accountId }
        .map { (k, list) ->
            DayTerminalCard(
                terminal = k.first,
                accountId = k.second,
                where = list.filter { it.type == TreasuryMovementType.CARD_SALES }.map { it.sourceLabel }
                    .filter { it.isNotBlank() }.distinct().sorted(),
                gross = list.filter { it.type == TreasuryMovementType.CARD_SALES }.sumOf { it.amount },
                fees = -list.filter {
                    it.type == TreasuryMovementType.POS_COMMISSION || it.type == TreasuryMovementType.POS_COMMISSION_VAT
                }.sumOf { it.amount },
                retention = -list.filter { it.type == TreasuryMovementType.POS_TAX_RETENTION }.sumOf { it.amount },
                turns = list.map { it.sourceSessionId }.distinct().size
            )
        }.sortedBy { it.terminal }

    val payments = day.filter { it.type == TreasuryMovementType.PURCHASE_PAYMENT }
        .map { DayPayment(it.sourceLabel.ifBlank { "Compra" }, it.description, -it.amount) }
        .sortedByDescending { it.amount }

    return TreasuryDaySummary(
        date = date,
        pickups = pickups,
        cards = cards,
        transferSales = day.filter { it.type == TreasuryMovementType.TRANSFER_SALES }.sumOf { it.amount },
        bankDeposits = day.filter { it.type == TreasuryMovementType.BANK_DEPOSIT }.sumOf { it.amount },
        purchasePayments = payments
    )
}
