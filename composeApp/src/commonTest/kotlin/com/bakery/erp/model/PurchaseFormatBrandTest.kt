package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals

class PurchaseFormatBrandTest {

    private val levadura = Ingredient(
        id = "lev",
        name = "Levadura",
        purchaseFormats = listOf(
            PurchaseFormat(id = "a", supplierId = "dist", description = "Paquete 1 lb", brand = "Saf"),
            PurchaseFormat(id = "b", supplierId = "dist", description = "Paquete 1 lb", brand = "Fleischmann", isDefault = true),
            PurchaseFormat(id = "c", supplierId = "otro", description = "Caja 20 lb", brand = "saf")
        )
    )

    @Test
    fun labelJoinsBrandAndPackage() {
        assertEquals("Saf · Paquete 1 lb", levadura.purchaseFormats[0].label)
        assertEquals("Caja", PurchaseFormat(description = "Caja").label)
        assertEquals("Sin descripción", PurchaseFormat().label)
    }

    @Test
    fun supplierFormatsPutDefaultFirst() {
        assertEquals(listOf("b", "a"), levadura.formatsForSupplier("dist").map { it.id })
        assertEquals(listOf("c"), levadura.formatsForSupplier("otro").map { it.id })
    }

    @Test
    fun supplierWithoutFormatsFallsBackToAll() {
        assertEquals(3, levadura.formatsForSupplier("nuevo").size)
    }

    @Test
    fun knownBrandsIgnoreCaseAndBlanks() {
        val formats = levadura.purchaseFormats + PurchaseFormat(id = "d", brand = "  ")
        assertEquals(listOf("Saf", "Fleischmann"), formats.knownBrands())
    }
}
