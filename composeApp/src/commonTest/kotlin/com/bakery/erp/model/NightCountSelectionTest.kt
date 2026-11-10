package com.bakery.erp.model

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NightCountSelectionTest {
    private fun st(id: String, qty: Double) = FinishedProductStock(productId = id, currentStock = qty)

    private val stocks = listOf(
        st("frances", 300.0), st("pirujo", -4.0),            // grupo (uno en negativo)
        st("concha", -3.0),                                   // negativo
        st("pastel", 2.0), st("cero", 0.0),                   // caro / en cero
        st("cacho", 5.0), st("torta", 6.0),                   // descuadraron
    ) + (1..30).map { st("p$it", 4.0) }

    private fun pick(rules: NightCountRules = NightCountRules(), seed: Int = 1) = selectNightCountProducts(
        stocks,
        groupProductIds = setOf("frances", "pirujo", "cero"),
        salePriceById = mapOf("pastel" to 150.0, "concha" to 2.0),
        lastDifferenceValue = mapOf("cacho" to 8.0, "torta" to 20.0, "frances" to 50.0),
        rules = rules,
        random = Random(seed)
    )

    @Test
    fun alwaysIncludesGroupNegativesHighValueAndLastDifferences() {
        val byId = pick().associate { it.stock.productId to it.reason }
        assertEquals(CountPickReason.GROUP, byId["frances"])
        assertEquals(CountPickReason.GROUP, byId["pirujo"])
        assertEquals(CountPickReason.NEGATIVE, byId["concha"])
        assertEquals(CountPickReason.HIGH_VALUE, byId["pastel"])
        assertEquals(CountPickReason.LAST_DIFFERENCE, byId["cacho"])
        assertEquals(CountPickReason.LAST_DIFFERENCE, byId["torta"])
        assertTrue("cero" !in byId)
    }

    @Test
    fun addsExactlyRandomCountOthersWithoutRepeating() {
        val picks = pick()
        assertEquals(10, picks.count { it.reason == CountPickReason.RANDOM })
        assertEquals(picks.size, picks.map { it.stock.productId }.toSet().size)
        assertEquals(6 + 10, picks.size)
    }

    @Test
    fun lastDifferenceKeepsTheMostValuable() {
        val byId = pick(NightCountRules(lastDifferenceMax = 1)).associate { it.stock.productId to it.reason }
        assertEquals(CountPickReason.LAST_DIFFERENCE, byId["torta"])
        assertTrue(byId["cacho"] == null || byId["cacho"] == CountPickReason.RANDOM)
    }

    @Test
    fun randomChangesFromNightToNight() {
        val a = pick(seed = 1).filter { it.reason == CountPickReason.RANDOM }.map { it.stock.productId }.toSet()
        val b = pick(seed = 2).filter { it.reason == CountPickReason.RANDOM }.map { it.stock.productId }.toSet()
        assertTrue(a != b)
    }

    @Test
    fun productsWithoutOwnStockNeverEnter() {
        // El cartón de huevo vende del insumo: un saldo viejo de terminado, aunque sea caro o
        // negativo, no se cuenta (cada venta salía como merma).
        val picks = selectNightCountProducts(
            stocks + listOf(st("carton", 6.5), st("medio", -2.0)),
            groupProductIds = emptySet(),
            salePriceById = mapOf("carton" to 42.0),
            lastDifferenceValue = mapOf("carton" to 99.0),
            random = Random(1),
            excludedProductIds = setOf("carton", "medio")
        ).map { it.stock.productId }
        assertTrue("carton" !in picks && "medio" !in picks)
    }
}
