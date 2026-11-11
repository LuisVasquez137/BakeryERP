package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals

class StockDisplayTest {
    private val saco = PurchaseFormat(id = "s", description = "Saco 100 lb", unit = "lb", unitsPerPackage = 100.0, isDefault = true)
    private val harina = Ingredient(allowedUnits = listOf("lb", "oz"), purchaseFormats = listOf(saco))

    @Test fun moreThanOnePackageShowsPackages() =
        assertEquals("5 × Saco 100 lb", formatStockDisplay(500.0, harina))

    @Test fun lessThanOnePackageShowsPounds() =
        assertEquals("10.0 lb", formatStockDisplay(10.0, harina))

    @Test fun lessThanOnePoundShowsOunces() =
        assertEquals("8.0 oz", formatStockDisplay(0.5, harina))

    @Test fun onlyConfiguredUnitsAreUsed() =
        assertEquals("0.5 lb", formatStockDisplay(0.5, harina.copy(allowedUnits = listOf("lb"))))

    @Test fun countUnitsGoFromDozenToUnits() {
        val huevo = Ingredient(allowedUnits = listOf("unidad", "docena"))
        assertEquals("2.0 docena", formatStockDisplay(24.0, huevo))
        assertEquals("6.0 unidad", formatStockDisplay(6.0, huevo))
    }

    @Test fun zeroShowsLargestUnit() =
        assertEquals("0.0 lb", formatStockDisplay(0.0, harina))

    @Test fun negativeFractionKeepsSign() =
        assertEquals("-0.5 oz", formatStockDisplay(-0.5 / 16.0, harina))

    @Test fun negativeUsesMagnitude() =
        assertEquals("-8.0 oz", formatStockDisplay(-0.5, harina))
}
