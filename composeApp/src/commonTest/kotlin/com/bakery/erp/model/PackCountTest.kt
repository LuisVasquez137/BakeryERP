package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PackCountTest {
    private val espumilla = Product(id = "esp", name = "Espumillas", unit = "unidad", active = true)
    private val bolsa = Product(id = "b5", name = "Espumillas (bolsa x5)", unit = "bolsa", active = true,
        stockFromProductId = "esp", stockUnitsPerSale = 5.0)
    private val cajita = Product(id = "c13", name = "Espumillas (cajita x13)", unit = "cajita", active = true,
        stockFromProductId = "esp", stockUnitsPerSale = 13.0)
    private val vieja = Product(id = "old", name = "Bolsa vieja", unit = "bolsa", active = false,
        stockFromProductId = "esp", stockUnitsPerSale = 10.0)
    private val catalog = listOf(espumilla, bolsa, cajita, vieja)

    @Test fun options_biggestFirst_onlyActive() {
        val o = packOptionsFor("esp", catalog)
        assertEquals(listOf("cajita x13", "bolsa x5"), o.map { it.label })
        assertTrue(packOptionsFor("otro", catalog).isEmpty())
        assertEquals(setOf("esp"), packOptionsByBase(catalog).keys)
    }

    @Test fun totals_and_label() {
        val packs = packCountsOf(packOptionsFor("esp", catalog), mapOf("c13" to 2, "b5" to 4))
        assertEquals(46.0, packTotalUnits(packs))
        assertEquals(49.0, packTotalUnits(packs, 3.0))
        assertEquals("2 cajita x13 + 4 bolsa x5 + 3 sueltas", packsLabel(packs, 3.0))
        assertEquals("1 suelta", packsLabel(emptyList(), 1.0))
        assertEquals("", packsLabel(emptyList()))
    }

    @Test fun zeroCounts_areDropped() {
        val packs = packCountsOf(packOptionsFor("esp", catalog), mapOf("c13" to 0, "b5" to 3))
        assertEquals(listOf("b5"), packs.map { it.productId })
    }

    @Test fun encode_decode_roundTrip() {
        val packs = listOf(PackCount("c13", "cajita x13", 13.0, 2.0), PackCount("b5", "bolsa x5", 5.0, 4.0))
        assertEquals(packs, decodePacks(encodePacks(packs)))
        assertTrue(decodePacks("").isEmpty())
        assertTrue(decodePacks("basura").isEmpty())
    }

    @Test fun storedPackNoLongerInCatalog_isStillOffered() {
        val stored = listOf(PackCount("gone", "bolsa x10", 10.0, 1.0))
        val o = packOptionsWith(packOptionsFor("esp", catalog), stored)
        assertEquals(listOf("cajita x13", "bolsa x5", "bolsa x10"), o.map { it.label })
    }
}
