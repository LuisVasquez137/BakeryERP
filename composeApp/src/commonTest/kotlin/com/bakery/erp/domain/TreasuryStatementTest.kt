package com.bakery.erp.domain

import com.bakery.erp.model.MoneyAccount
import com.bakery.erp.model.MoneyAccountKind
import com.bakery.erp.model.TreasuryMovement
import com.bakery.erp.model.TreasuryMovementType
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TreasuryStatementTest {

    private val day = 86_400_000L
    private val cash = MoneyAccount(id = "caja", kind = MoneyAccountKind.CASH, openingBalance = 1_000.0, openingDate = 10 * day)
    private val bank = MoneyAccount(id = "bac", kind = MoneyAccountKind.BANK, openingBalance = 5_000.0, openingDate = 10 * day)

    private fun m(id: String, account: String, amount: Double, date: Long, type: String = TreasuryMovementType.OTHER_OUT, session: String = "") =
        TreasuryMovement(id = id, accountId = account, amount = amount, date = date, type = type, sourceSessionId = session)

    private val card = listOf(
        m("auto_tarjeta_s1", "bac", 100.0, 12 * day, TreasuryMovementType.CARD_SALES, "s1"),
        m("auto_comision_s1", "bac", -3.5, 12 * day, TreasuryMovementType.POS_COMMISSION, "s1"),
        m("auto_comision_iva_s1", "bac", -0.42, 12 * day, TreasuryMovementType.POS_COMMISSION_VAT, "s1"),
        m("auto_retencion_s1", "bac", -1.0, 12 * day, TreasuryMovementType.POS_TAX_RETENTION, "s1")
    )

    private fun entries(s: TreasuryStatement) = s.days.flatMap { it.entries }

    @Test
    fun cardChargeIsOneRowWithNetAndGross() {
        val s = treasuryStatement(listOf(bank), card, "bac", TimeZone.UTC)
        val e = entries(s).single()
        assertTrue(e.isGroup)
        assertEquals(TreasuryMovementType.CARD_SALES, e.type)
        assertEquals(95.08, e.amount, 0.001)
        assertEquals(100.0, e.gross, 0.001)
        assertEquals(TreasuryMovementType.CARD_SALES, e.main.type)
    }

    @Test
    fun twoShiftsSameDayAreTwoRows() {
        val other = card.map { it.copy(id = it.id.replace("s1", "s2"), sourceSessionId = "s2") }
        val s = treasuryStatement(listOf(bank), card + other, "bac", TimeZone.UTC)
        assertEquals(2, entries(s).size)
    }

    @Test
    fun runningBalanceEndsAtCurrentBalance() {
        val moves = listOf(
            m("a", "caja", -200.0, 11 * day),
            m("b", "caja", 50.0, 13 * day)
        )
        val s = treasuryStatement(listOf(cash), moves, "caja", TimeZone.UTC)
        val rows = entries(s)
        // Más nuevo primero: después de +50 queda el saldo de hoy (1000 − 200 + 50).
        assertEquals(850.0, rows[0].balanceAfter, 0.001)
        assertEquals(800.0, rows[1].balanceAfter, 0.001)
    }

    @Test
    fun allAccountsBalanceIsTheBusinessTotal() {
        val moves = listOf(m("a", "caja", -200.0, 11 * day)) + card
        val s = treasuryStatement(listOf(cash, bank), moves, null, TimeZone.UTC)
        assertEquals(1_000.0 + 5_000.0 - 200.0 + 95.08, entries(s).first().balanceAfter, 0.001)
    }

    @Test
    fun beforeOpeningAndOtherAccountsAreLeftOut() {
        val moves = listOf(
            m("viejo", "caja", -999.0, 5 * day),
            m("banco", "bac", -10.0, 11 * day),
            m("ok", "caja", -1.0, 11 * day)
        )
        val s = treasuryStatement(listOf(cash, bank), moves, "caja", TimeZone.UTC)
        assertEquals(listOf("m_ok"), entries(s).map { it.key })
        assertEquals(999.0, entries(s).single().balanceAfter, 0.001)
    }

    @Test
    fun groupedByDayWithNet() {
        val moves = listOf(
            m("a", "caja", -200.0, 11 * day),
            m("b", "caja", 50.0, 11 * day + 3_600_000),
            m("c", "caja", 10.0, 12 * day)
        )
        val s = treasuryStatement(listOf(cash), moves, "caja", TimeZone.UTC)
        assertEquals(2, s.days.size)
        assertEquals(10.0, s.days[0].net, 0.001)
        assertEquals(-150.0, s.days[1].net, 0.001)
    }

    @Test
    fun limitKeepsTheNewestAndSaysSo() {
        val moves = (1..5).map { m("x$it", "caja", -1.0, 10 * day + it) }
        val s = treasuryStatement(listOf(cash), moves, "caja", TimeZone.UTC, limit = 3)
        assertTrue(s.truncated)
        assertEquals(listOf("m_x5", "m_x4", "m_x3"), entries(s).map { it.key })
    }

    @Test
    fun monthShowsOnlyItsRowsButBalanceCountsEverything() {
        // Día 20 = 21 ene 1970; día 40 = 10 feb 1970 (UTC).
        val moves = listOf(m("ene", "caja", -200.0, 20 * day), m("feb", "caja", 50.0, 40 * day))
        val feb = treasuryStatement(listOf(cash), moves, "caja", TimeZone.UTC, month = StatementMonth(1970, 2))
        val row = entries(feb).single()
        assertEquals("m_feb", row.key)
        assertEquals(850.0, row.balanceAfter, 0.001)
        val jan = treasuryStatement(listOf(cash), moves, "caja", TimeZone.UTC, month = StatementMonth(1970, 1))
        assertEquals(800.0, entries(jan).single().balanceAfter, 0.001)
        assertTrue(!feb.truncated)
    }

    @Test
    fun monthStepsAcrossYears() {
        assertEquals(StatementMonth(2025, 12), StatementMonth(2026, 1).previous())
        assertEquals(StatementMonth(2027, 1), StatementMonth(2026, 12).next())
        assertTrue(StatementMonth(2026, 10) < StatementMonth(2026, 11))
    }
}
