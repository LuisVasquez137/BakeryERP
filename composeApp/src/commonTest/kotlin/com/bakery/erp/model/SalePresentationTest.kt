package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SalePresentationTest {

    private val base = Product(id = "hamb", name = "Pan de hamburguesa grande", salePrice = 2.25)
    private val bag = Product(
        id = "hamb5", name = "Pan de hamburguesa grande (bolsa x5)", salePrice = 11.0,
        stockFromProductId = "hamb", stockFromProductName = "Pan de hamburguesa grande", stockUnitsPerSale = 5.0
    )

    @Test
    fun laBolsaNoSePideNiTieneInventarioPropio() {
        assertTrue(bag.isPresentation)
        assertFalse(bag.hasOwnFinishedStock)
        assertFalse(bag.isOrderedFromPlant)
        assertFalse(bag.isOrderableIn("b1", "b1"))
        assertTrue(base.isOrderedFromPlant)
    }

    @Test
    fun laLineaDeBolsaBajaUnidadesDelBase() {
        val line = SaleLine(productId = "hamb5", quantity = 2.0,
            stockProductId = "hamb", stockUnitsPerSale = 5.0)
        assertEquals("hamb", line.stockProductKey)
        assertEquals(10.0, line.stockUnitsConsumed)
        val loose = SaleLine(productId = "hamb", quantity = 3.0)
        assertEquals("hamb", loose.stockProductKey)
        assertEquals(3.0, loose.stockUnitsConsumed)
    }

    @Test
    fun inventarioEscondeRenglonesEnCeroDeBorradosYDeBolsas() {
        val stocks = listOf(
            FinishedProductStock(productId = "hamb", productName = "Hamburguesa", currentStock = 12.0),
            FinishedProductStock(productId = "hamb5", productName = "Bolsa", currentStock = 0.0),
            FinishedProductStock(productId = "borrado", productName = "Francés", currentStock = 0.0),
            FinishedProductStock(productId = "borrado2", productName = "Pirujo", currentStock = 4.0)
        )
        val rows = buildStoreInventoryRows(stocks, listOf(base, bag), emptyMap())
        assertEquals(setOf("hamb", "borrado2"), rows.map { it.productId }.toSet())
        // Sin catálogo no se esconde nada.
        assertEquals(4, buildStoreInventoryRows(stocks, emptyList(), emptyMap()).size)
    }
}
