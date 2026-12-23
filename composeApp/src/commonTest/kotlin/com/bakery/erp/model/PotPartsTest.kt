package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PotPartsTest {
    private fun sizes(total: Double, size: Double) =
        splitIntoPots(total, size).map { kotlin.math.round(it.size * 100) / 100 }

    @Test fun sinDividirEsUnaOllaConTodo() {
        assertEquals(listOf(46.0), sizes(46.0, 0.0))
        assertEquals(0.0, potSizeFor(46.0, 1))
        assertTrue(splitIntoPots(0.0, 8.0).isEmpty())
    }

    @Test fun recetasCerradasYSobranteAlFinal() {
        assertEquals(8.0, potSizeFor(46.0, 6))
        assertEquals(listOf(8.0, 8.0, 8.0, 8.0, 8.0, 6.0), sizes(46.0, 8.0))
    }

    @Test fun siempreDaLasOllasPedidasYSumanElTotal() {
        for (total in listOf(0.4, 1.0, 3.1, 18.46, 28.45, 45.98, 92.9)) for (count in 1..MAX_POTS) {
            val pots = splitIntoPots(total, potSizeFor(total, count))
            assertEquals(count, pots.size, "$total en $count")
            assertEquals(total, pots.sumOf { it.size }, 1e-6)
            assertEquals(1.0, pots.sumOf { it.share }, 1e-6)
            assertTrue(pots.all { it.size > 0.0 }, "$total en $count")
        }
    }

    @Test fun encargoTardeNoCambiaLasOllasHechas() {
        assertEquals(listOf(8.0, 8.0, 8.0, 8.0, 8.0, 7.5), sizes(47.5, 8.0))
        assertEquals(listOf(8.0, 8.0, 8.0, 8.0, 8.0, 8.0, 2.0), sizes(50.0, 8.0))
    }

    @Test fun sobranteMinimoVaEnLaUltima() = assertEquals(listOf(8.0, 8.1), sizes(16.1, 8.0))

    @Test fun soloMasaYRecadoVanEnOlla() {
        assertTrue(isPotSection("Masa"))
        assertTrue(isPotSection("Recado"))
        assertFalse(isPotSection("Para envolver"))
        assertFalse(isPotSection(""))
    }

    @Test fun lineaAgregadaTardeUsaLoElegidoEnLasDemas() {
        val plan = PotPlan("Masa", 8.0, setOf(0, 1))
        val lines = listOf(ProductionLotLine(id = "nueva"), ProductionLotLine(id = "a", potPlans = listOf(plan)))
        assertEquals(plan, lines.potPlanFor("Masa"))
        assertEquals(PotPlan("Recado"), lines.potPlanFor("Recado"))
    }
}
