package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransferStockCheckTest {
    private val tostado = StockTransferLine(itemId = "ti", itemName = "Pan Tostado Molde Integral", unit = "Unidad", quantity = 4.0)
    private val levadura = StockTransferLine(kind = StockTransferItemKind.INGREDIENT, itemId = "lev", itemName = "Levadura", unit = "lb", quantity = 2.0)

    @Test
    fun `lo que hay alcanza no se revisa`() {
        assertTrue(transferStockShorts(listOf(tostado, levadura), mapOf("ti" to 4.0), mapOf("lev" to 5.0)).isEmpty())
    }

    @Test
    fun `caso Bombero - en un lote abierto se retiene`() {
        val shorts = transferStockShorts(listOf(tostado), mapOf("ti" to 0.0), emptyMap(),
            listOf(OpenLotOutput("ti", 4.0, "Turno noche · 26/11")))
        assertEquals(1, shorts.size)
        assertTrue(shorts[0].isInOpenLot)
        val msg = assertNotNull(transferHoldMessage("Bombero", shorts))
        assertTrue("hay 4 en el lote (Turno noche · 26/11)" in msg)
    }

    @Test
    fun `sin lote se confirma y queda anotado lo de mas`() {
        val shorts = transferStockShorts(listOf(tostado, levadura), mapOf("ti" to 1.0), mapOf("lev" to -1.0))
        assertNull(transferHoldMessage("Bombero", shorts))
        assertEquals(listOf(3.0, 2.0), shorts.map { it.missing })
        val lines = listOf(tostado, levadura).withSentWithoutStock(shorts)
        assertEquals(listOf(3.0, 2.0), lines.map { it.sentWithoutStock })
        assertTrue("Bombero tiene 1 y se mandan 4" in transferConfirmMessage("Bombero", shorts))
    }

    @Test
    fun `el insumo no se retiene por un lote de pan`() {
        val shorts = transferStockShorts(listOf(levadura), emptyMap(), mapOf("lev" to 0.0),
            listOf(OpenLotOutput("lev", 10.0, "Turno noche")))
        assertNull(transferHoldMessage("Bombero", shorts))
    }
}
