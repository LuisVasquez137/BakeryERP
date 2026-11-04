package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals

class KardexBalanceTest {
    private fun mv(id: String, t: Long, q: Double) = FinishedStockMovement(id = id, createdAt = t, quantity = q)

    @Test
    fun beforeAndAfterFollowTimeOrderAndShowNewestFirst() {
        val table = buildKardexTable(
            listOf(mv("venta", 300, -5.0), mv("recepcion", 100, 20.0), mv("merma", 200, -3.0)),
            storedStock = 12.0
        )
        assertEquals(listOf("venta", "merma", "recepcion"), table.rows.map { it.movement.id })
        assertEquals(listOf(17.0 to 12.0, 20.0 to 17.0, 0.0 to 20.0), table.rows.map { it.before to it.after })
        assertEquals(0.0, table.unexplained)
    }

    @Test
    fun goesNegativeWhenSoldBeforeReception() {
        val table = buildKardexTable(listOf(mv("a", 1, -6.0), mv("b", 2, 2.0)), storedStock = -4.0)
        assertEquals(-6.0, table.rows.last().after)
        assertEquals(-4.0, table.rows.first().after)
    }

    @Test
    fun sameTimeKeepsArrivalOrder() {
        val table = buildKardexTable(listOf(mv("venta", 5, -10.0), mv("merma", 5, -2.0)), storedStock = null)
        assertEquals(listOf("merma", "venta"), table.rows.map { it.movement.id })
        assertEquals(-10.0, table.rows[0].before)
    }

    @Test
    fun reportsGapAgainstStoredStock() {
        val table = buildKardexTable(listOf(mv("a", 1, 10.0)), storedStock = 7.0)
        assertEquals(-3.0, table.unexplained)
    }
}
