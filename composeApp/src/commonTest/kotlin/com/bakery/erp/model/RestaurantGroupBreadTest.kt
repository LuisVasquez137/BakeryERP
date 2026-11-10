package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** Pan de grupo de los platillos del restaurante ("Pan pequeño" → 1 de Q0.50) en el conteo. */
class RestaurantGroupBreadTest {

    private fun line(pid: String, expected: Double, counted: Double) =
        BreadCountLine(id = pid, productId = pid, productName = pid,
            expectedStock = expected, countedStock = counted,
            difference = counted - expected)

    private val group = mapOf("g" to setOf("frances", "sheca"))

    @Test
    fun restauranteSeRepartePorFaltanteYNoEsMerma() {
        // Faltan 20 + 10; caja vendió 24, el restaurante se llevó 4, colaboradoras 2 → 0 de merma.
        val lines = listOf(line("frances", 100.0, 80.0), line("sheca", 50.0, 40.0))
        val a = allocateGroupSales(mapOf("g" to 24.0), group, lines, mapOf("g" to 2.0), mapOf("g" to 4.0))
        assertEquals(4.0, a.restaurantByProduct.values.sum())
        assertEquals(2.0, a.totalStaff)
        assertEquals(0.0, a.totalUnexplained)
        lines.forEach {
            val used = a.soldOf(it.productId) + a.restaurantOf(it.productId) + a.staffOf(it.productId)
            assertEquals(it.shortage, used)
        }
    }

    @Test
    fun restauranteVaAntesQueColaborador() {
        // Faltan 5: venta 2, restaurante 3, colaborador 2 → el colaborador es lo que no cabe.
        val lines = listOf(line("frances", 10.0, 5.0))
        val a = allocateGroupSales(mapOf("g" to 2.0), group, lines, mapOf("g" to 2.0), mapOf("g" to 3.0))
        assertEquals(3.0, a.restaurantOf("frances"))
        assertEquals(0.0, a.staffOf("frances"))
        assertEquals(2.0, a.totalUnexplained)
    }

    @Test
    fun soloRestaurante() {
        val lines = listOf(line("frances", 10.0, 7.0), line("sheca", 10.0, 9.0))
        val a = allocateGroupSales(emptyMap(), group, lines, restaurantUnitsByGroup = mapOf("g" to 4.0))
        assertEquals(3.0, a.restaurantOf("frances"))
        assertEquals(1.0, a.restaurantOf("sheca"))
        assertEquals(4.0, a.restaurantByGroup["g"])
    }
}
