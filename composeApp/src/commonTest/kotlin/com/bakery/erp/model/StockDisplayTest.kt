package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals

class StockDisplayTest {
    private val saco = PurchaseFormat(id = "s", description = "Saco 100 lb", unit = "lb", unitsPerPackage = 100.0, isDefault = true)
    private val harina = Ingredient(allowedUnits = listOf("lb", "oz"), purchaseFormats = listOf(saco))

    @Test fun wholePackagesOnly() =
        assertEquals("5 × Saco 100 lb", formatStockDisplay(500.0, harina))

    @Test fun packagesPlusLoosePoundsAndOunces() =
        // 6.405 sacos = 6 sacos + 40.5 lb
        assertEquals("6 × Saco 100 lb + 40 lb 8 oz", formatStockDisplay(640.5, harina))

    @Test fun lessThanOnePackageShowsPoundsAndOunces() =
        assertEquals("10 lb 3 oz", formatStockDisplay(10.0 + 3.0 / 16.0, harina))

    @Test fun lessThanOnePoundShowsOunces() =
        assertEquals("8 oz", formatStockDisplay(0.5, harina))

    @Test fun tinyAmountKeepsADecimal() =
        assertEquals("0.5 oz", formatStockDisplay(0.5 / 16.0, harina))

    @Test fun ouncesNeverReach16() =
        // 9.999 lb redondea a 10 lb exactas, no "9 lb 16 oz"
        assertEquals("10 lb", formatStockDisplay(9.999, harina))

    @Test fun almostAPackageRoundsUpToThePackage() =
        assertEquals("2 × Saco 100 lb", formatStockDisplay(199.999, harina))

    @Test fun bagOfUnits() {
        val bolsa = PurchaseFormat(id = "b", description = "Bolsa 50", unit = "unidad", unitsPerPackage = 50.0, isDefault = true)
        val bolsas = Ingredient(allowedUnits = listOf("unidad"), purchaseFormats = listOf(bolsa))
        assertEquals("25 × Bolsa 50 + 35 unidades", formatStockDisplay(1285.0, bolsas))
    }

    @Test fun countUnitsGoFromDozenToUnits() {
        val huevo = Ingredient(allowedUnits = listOf("unidad", "docena"))
        assertEquals("2 docenas", formatStockDisplay(24.0, huevo))
        assertEquals("1 docena 1 unidad", formatStockDisplay(13.0, huevo))
        assertEquals("6 unidades", formatStockDisplay(6.0, huevo))
    }

    @Test fun metricOnlyUsesKgAndGrams() {
        val levadura = Ingredient(allowedUnits = listOf("gr", "kg"))
        assertEquals("1 kg 250 gr", formatStockDisplay(1250.0, levadura))
    }

    @Test fun zeroShowsLargestUnit() =
        assertEquals("0 lb", formatStockDisplay(0.0, harina))

    @Test fun negativeSingleKeepsSign() =
        assertEquals("-8 oz", formatStockDisplay(-0.5, harina))

    @Test fun negativeCompoundGoesInParentheses() =
        assertEquals("-(1 lb 4 oz)", formatStockDisplay(-1.25, harina))
}
