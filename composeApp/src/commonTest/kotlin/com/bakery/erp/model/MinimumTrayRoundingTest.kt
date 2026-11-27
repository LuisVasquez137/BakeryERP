package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** "Hornear el mínimo" sube cada pan a bandejas completas (nov 2026). */
class MinimumTrayRoundingTest {

    private fun line(id: String, qty: Double, special: Boolean = false) = ProductionLotLine(
        productId = id, productName = id, plannedQuantity = qty, producedQuantity = qty,
        recipeId = "r", isSpecial = special
    )

    private val check = RecipeBatchCheck(
        recipeId = "r", recipeName = "Francés",
        minFlourGrams = 1030.0, currentFlourGrams = 1000.0, // factor 1.03
        lines = listOf(line("frances", 240.0), line("pirujo", 30.0), line("especial", 10.0, special = true))
    )

    @Test
    fun `sin bandejas escala y redondea a la unidad`() {
        val m = check.minimumQuantitiesByProduct()
        assertEquals(248.0, m["frances"]) // ceil(247.2)
        assertEquals(31.0, m["pirujo"])
    }

    @Test
    fun `con bandejas sube a la bandeja completa siguiente`() {
        val trays = mapOf("frances" to 60, "pirujo" to 40, "especial" to 60)
        val m = check.minimumQuantitiesByProduct(trays)
        assertEquals(300.0, m["frances"])
        assertEquals(40.0, m["pirujo"])
        // Los especiales no tienen bandeja propia.
        assertEquals(11.0, m["especial"])
        assertEquals(60.0, check.extraUnitsByProduct(trays)["frances"])
    }

    @Test
    fun `ya en bandeja completa tras escalar no sube mas`() {
        val c = check.copy(minFlourGrams = 1250.0) // 240 × 1.25 = 300
        assertEquals(300.0, c.minimumQuantitiesByProduct(mapOf("frances" to 60))["frances"])
    }
}
