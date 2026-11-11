package com.bakery.erp.domain

import com.bakery.erp.model.MoneyAccount
import com.bakery.erp.model.TreasuryMovement
import com.bakery.erp.model.TreasuryMovementType
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Un renglón del estado de cuenta de la tesorería. Casi siempre es un solo movimiento; un cobro
 * con tarjeta junta lo vendido con la comisión, su IVA y la retención del mismo turno, porque
 * cuatro renglones por cobro escondían lo único que importa: cuánto te quedó.
 */
data class StatementEntry(
    val key: String,
    val date: Long,
    val accountId: String,
    /** Tipo del renglón: el del movimiento, o [TreasuryMovementType.CARD_SALES] si es un cobro agrupado. */
    val type: String,
    /** Neto: lo que de verdad cambió el saldo. */
    val amount: Double,
    /** Los movimientos que lo forman, el principal primero. */
    val parts: List<TreasuryMovement>,
    /** Saldo de la cuenta (o de todas, sin filtro) justo después de este renglón. */
    val balanceAfter: Double
) {
    val isGroup: Boolean get() = parts.size > 1
    val main: TreasuryMovement get() = parts.first()
    /** En un cobro con tarjeta: lo vendido antes de lo que se queda el banco. */
    val gross: Double get() = parts.filter { it.type == TreasuryMovementType.CARD_SALES }.sumOf { it.amount }
}

data class StatementDay(val date: LocalDate, val net: Double, val entries: List<StatementEntry>)

data class TreasuryStatement(
    val days: List<StatementDay>,
    /** Hay renglones más viejos que no se muestran. */
    val truncated: Boolean
)

/** Un mes del estado de cuenta (la lista se ve de mes en mes). [month] va de 1 a 12. */
data class StatementMonth(val year: Int, val month: Int) {
    fun previous(): StatementMonth = if (month == 1) StatementMonth(year - 1, 12) else StatementMonth(year, month - 1)
    fun next(): StatementMonth = if (month == 12) StatementMonth(year + 1, 1) else StatementMonth(year, month + 1)
    operator fun compareTo(other: StatementMonth): Int = compareValuesBy(this, other, { it.year }, { it.month })
    fun contains(date: LocalDate): Boolean = date.year == year && date.monthNumber == month

    companion object {
        fun of(millis: Long, timeZone: TimeZone): StatementMonth {
            val d = Instant.fromEpochMilliseconds(millis).toLocalDateTime(timeZone).date
            return StatementMonth(d.year, d.monthNumber)
        }
    }
}

private val CARD_FAMILY = setOf(
    TreasuryMovementType.CARD_SALES,
    TreasuryMovementType.POS_COMMISSION,
    TreasuryMovementType.POS_COMMISSION_VAT,
    TreasuryMovementType.POS_TAX_RETENTION
)

/**
 * Arma el estado de cuenta: [accountId] null = todas las cuentas activas juntas (el saldo es el
 * "dinero del negocio"). Solo entra lo que cuenta para el saldo —lo anterior a la apertura de su
 * cuenta ya está dentro del saldo inicial—, así la columna "Quedó" siempre cuadra con la tarjeta
 * de la cuenta. Del más nuevo al más viejo, agrupado por día.
 */
fun treasuryStatement(
    accounts: List<MoneyAccount>,
    movements: List<TreasuryMovement>,
    accountId: String?,
    timeZone: TimeZone,
    limit: Int = 150,
    /** Solo los renglones de este mes, sin tope; el "Quedó" sigue contando todo lo anterior. */
    month: StatementMonth? = null
): TreasuryStatement {
    val scope = accounts.filter { if (accountId == null) it.active else it.id == accountId }.associateBy { it.id }
    val counted = movements.filter { m -> scope[m.accountId]?.let { m.date >= it.openingDate } == true }

    // Un cobro con tarjeta = un renglón por turno y cuenta.
    val grouped = counted.groupBy { m ->
        if (m.type in CARD_FAMILY && m.sourceSessionId.isNotEmpty()) "card_${m.sourceSessionId}_${m.accountId}" else "m_${m.id}"
    }
    val entries = grouped.map { (key, parts) ->
        val ordered = parts.sortedBy { if (it.type == TreasuryMovementType.CARD_SALES) 0 else 1 }
        val main = ordered.first()
        StatementEntry(
            key = key,
            date = parts.maxOf { it.date },
            accountId = main.accountId,
            type = if (parts.size > 1) TreasuryMovementType.CARD_SALES else main.type,
            amount = parts.sumOf { it.amount },
            parts = ordered,
            balanceAfter = 0.0
        )
    }.sortedWith(compareByDescending<StatementEntry> { it.date }.thenByDescending { it.key })

    // Del saldo de hoy hacia atrás: cada renglón deja lo que había antes del siguiente más nuevo.
    var running = scope.values.sumOf { it.openingBalance } + counted.sumOf { it.amount }
    val withBalance = entries.map { e ->
        val after = running
        running -= e.amount
        e.copy(balanceAfter = after)
    }

    val shown = if (month != null) {
        withBalance.filter { month.contains(Instant.fromEpochMilliseconds(it.date).toLocalDateTime(timeZone).date) }
    } else withBalance.take(limit)
    val days = shown
        .groupBy { Instant.fromEpochMilliseconds(it.date).toLocalDateTime(timeZone).date }
        .map { (date, list) -> StatementDay(date, list.sumOf { it.amount }, list) }
        .sortedByDescending { it.date }
    return TreasuryStatement(days, truncated = month == null && withBalance.size > limit)
}
