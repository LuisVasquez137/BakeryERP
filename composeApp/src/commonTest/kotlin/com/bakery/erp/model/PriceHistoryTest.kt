package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PriceHistoryTest {
    private fun entry(date: Long, price: Double, formatId: String = "galon", supplier: String = "Pricemart") =
        PriceHistoryEntry(
            purchaseId = "p$date", date = date, supplierName = supplier, branchName = "Bombero",
            line = PurchaseLine(packageCost = price, formatId = formatId, packageDescription = "Galon")
        )

    @Test fun changeIsAgainstPreviousOfSamePresentation() {
        // Mayonesa Galón: Q102.95 y luego Q109.95.
        val rows = listOf(entry(2, 109.95), entry(1, 102.95)).withPriceChanges()
        assertEquals(listOf(2L, 1L), rows.map { it.entry.date })
        assertEquals(7.0, rows[0].change!!, 0.001)
        assertNull(rows[1].change)
    }

    @Test fun differentPresentationsAreNotCompared() {
        val rows = listOf(entry(1, 146.5, "bolsa"), entry(2, 30.0, "libra")).withPriceChanges()
        assertNull(rows.first { it.entry.date == 2L }.change)
    }

    @Test fun samePriceIsNoChange() {
        val rows = listOf(entry(1, 159.0), entry(2, 159.0)).withPriceChanges()
        assertNull(rows[0].change)
    }

    @Test fun lineChangeUsesSnapshot() {
        assertEquals(7.0, PurchaseLine(packageCost = 109.95, previousPackageCost = 102.95).priceChange()!!, 0.001)
        assertNull(PurchaseLine(packageCost = 109.95, previousPackageCost = 0.0).priceChange())
        assertNull(PurchaseLine(packageCost = 159.0, previousPackageCost = 159.0).priceChange())
    }
}
