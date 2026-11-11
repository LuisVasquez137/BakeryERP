package com.bakery.erp.domain

import com.bakery.erp.model.TreasuryMovement
import com.bakery.erp.model.TreasuryMovementType
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TreasuryDaySummaryTest {

    private val day = 86_400_000L
    // 1970-01-13 en UTC
    private val d12 = 12 * day + 3_600_000L
    private val date = LocalDate(1970, 1, 13)

    private fun m(
        id: String, amount: Double, type: String, date: Long = d12, account: String = "caja",
        label: String = "", desc: String = "", session: String = "", expected: Double = 0.0
    ) = TreasuryMovement(
        id = id, accountId = account, amount = amount, date = date, type = type,
        sourceLabel = label, description = desc, sourceSessionId = session, expectedAmount = expected
    )

    @Test
    fun pickupsAddUpAndShowWhatWasShort() {
        val s = treasuryDaySummary(listOf(
            m("retiro_s1", 500.0, TreasuryMovementType.DRAWER_PICKUP, label = "Democracia · Caja 1", expected = 500.0),
            m("retiro_s2", 280.0, TreasuryMovementType.DRAWER_PICKUP, label = "Bombero · Caja 1", expected = 300.0),
            // Lo cerró el dueño: automático, sin esperado.
            m("auto_retiro_s3", 120.0, TreasuryMovementType.DRAWER_PICKUP, label = "Democracia · Caja 2"),
            // Otro día: no entra.
            m("retiro_s4", 999.0, TreasuryMovementType.DRAWER_PICKUP, date = d12 + day, label = "Calvario · Caja 1")
        ), date, TimeZone.UTC)
        assertEquals(3, s.pickups.size)
        assertEquals(900.0, s.pickupsReceived, 0.001)
        assertEquals(920.0, s.pickupsExpected, 0.001)
        assertEquals("Bombero", s.pickups.first().branch)
        assertEquals(-20.0, s.pickups.first().difference, 0.001)
    }

    @Test
    fun cardIsGroupedByTerminal() {
        val s = treasuryDaySummary(listOf(
            m("auto_tarjeta_s1", 100.0, TreasuryMovementType.CARD_SALES, account = "bac", label = "Democracia · Caja 1", desc = "POS Democracia", session = "s1"),
            m("auto_comision_s1", -3.5, TreasuryMovementType.POS_COMMISSION, account = "bac", desc = "POS Democracia · 3.5 %", session = "s1"),
            m("auto_comision_iva_s1", -0.42, TreasuryMovementType.POS_COMMISSION_VAT, account = "bac", session = "s1"),
            m("auto_retencion_s1", -1.0, TreasuryMovementType.POS_TAX_RETENTION, account = "bac", session = "s1"),
            m("auto_tarjeta_s2", 50.0, TreasuryMovementType.CARD_SALES, account = "bac", label = "Democracia · Caja 2", desc = "POS Democracia", session = "s2"),
            m("auto_tarjeta_s3", 70.0, TreasuryMovementType.CARD_SALES, account = "bac", label = "Bombero · Caja 1", desc = "POS Bombero", session = "s3")
        ), date, TimeZone.UTC)
        assertEquals(2, s.cards.size)
        val dem = s.cards.first { it.terminal == "POS Democracia" }
        assertEquals(150.0, dem.gross, 0.001)
        assertEquals(3.92, dem.fees, 0.001)
        assertEquals(1.0, dem.retention, 0.001)
        assertEquals(2, dem.turns)
        assertEquals(listOf("Democracia · Caja 1", "Democracia · Caja 2"), dem.where)
        assertEquals(220.0, s.cardGross, 0.001)
    }

    @Test
    fun purchasePaymentsArePositiveAndEmptyDayIsEmpty() {
        val s = treasuryDaySummary(listOf(
            m("auto_compra_p1", -350.0, TreasuryMovementType.PURCHASE_PAYMENT, label = "Harinera", desc = "Bombero · Factura 12")
        ), date, TimeZone.UTC)
        assertEquals(350.0, s.purchasePaymentsTotal, 0.001)
        assertEquals("Harinera", s.purchasePayments.single().payee)
        assertTrue(treasuryDaySummary(emptyList(), date, TimeZone.UTC).isEmpty)
    }
}
