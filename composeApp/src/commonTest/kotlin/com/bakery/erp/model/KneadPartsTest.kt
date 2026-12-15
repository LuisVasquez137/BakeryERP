package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KneadPartsTest {
    private fun sizes(total: Double, max: Double, min: Double = 0.0) =
        splitIntoKneadParts(total, max, min).map { kotlin.math.round(it.size * 100) / 100 }

    @Test fun tresQuintalesSonTresDeUno() {
        assertEquals(listOf(1.0, 1.0, 1.0), sizes(3.0, 1.0))
        assertEquals(1.0, splitIntoKneadParts(3.0, 1.0).sumOf { it.share }, 1e-9)
    }

    @Test fun unoSoloNoSeParte() {
        assertTrue(splitIntoKneadParts(1.0, 1.0).isEmpty())
        assertTrue(splitIntoKneadParts(80.0, 100.0).isEmpty())
        assertTrue(splitIntoKneadParts(80.0, 0.0).isEmpty())
        assertTrue(splitIntoKneadParts(0.0, 100.0).isEmpty())
    }

    @Test fun elSobranteVaEnLaUltima() = assertEquals(listOf(100.0, 100.0, 50.0), sizes(250.0, 100.0))

    @Test fun sobranteBajoElMinimoSeReparteConLaAnterior() {
        assertEquals(listOf(100.0, 51.5, 51.5), sizes(203.0, 100.0, 5.0))
        assertEquals(listOf(51.5, 51.5), sizes(103.0, 100.0, 5.0))
    }

    @Test fun pasarsePorPoquitoNoCreaOtraAmasada() = assertEquals(listOf(100.5, 100.5), sizes(201.0, 100.0))

    @Test fun etiquetaDeHarina() = assertEquals(
        "3 amasadas: 100 + 100 + 50 lb de harina",
        flourPartsLabel(splitIntoKneadParts(250 * GRAMS_PER_POUND, 100 * GRAMS_PER_POUND))
    )

    @Test fun cadaQuintalLlevaSuEsponja() {
        val parts = splitIntoKneadParts(3.0, 1.0)
        val uses = listOf(SpongeUse(0, "a", "Esponja", 64.0), SpongeUse(1, "b", "Esponja", 60.0))
        assertEquals(listOf("a"), uses.forKneadPart(parts[0]).map { it.batchId })
        assertEquals(60.0, uses.forKneadPart(parts[1]).sumOf { it.grams })
        assertTrue(uses.forKneadPart(parts[2]).isEmpty())
        assertEquals(124.0, uses.forKneadPart(null).sumOf { it.grams })
    }

    @Test fun esponjaDeTodaLaMasaSeReparteEnLasPartes() {
        val parts = splitIntoKneadParts(3.0, 1.0)
        assertEquals(20.0, listOf(SpongeUse(grams = 60.0)).forKneadPart(parts[1]).single().grams, 1e-9)
    }

    @Test fun siBajanLosQuintalesLaEsponjaNoSePierde() {
        val parts = splitIntoKneadParts(2.0, 1.0)
        val uses = listOf(SpongeUse(2, "c", "Esponja", 64.0))
        assertTrue(uses.forKneadPart(parts[0]).isEmpty())
        assertEquals(64.0, uses.forKneadPart(parts[1]).sumOf { it.grams })
    }

    @Test fun loteViejoSeLeeComoTodaLaMasa() {
        val old = ProductionLotLine(spongeBatchId = "x", spongeBatchName = "E", spongeGramsUsed = 50.0, spongeConsumed = true)
        assertEquals(listOf(SpongeUse(SpongeUse.WHOLE_DOUGH, "x", "E", 50.0)), old.allSpongeUses)
        assertTrue(old.copy(spongeGramsUsed = 0.0).allSpongeUses.isEmpty())
    }

    @Test fun losCamposSueltosQuedanComoTotal() {
        val line = ProductionLotLine().withSpongeUses(listOf(SpongeUse(0, "a", "E", 64.0), SpongeUse(1, "b", "E", 64.0)))
        assertEquals(128.0, line.spongeGramsUsed)
        assertEquals("a", line.spongeBatchId)
        assertTrue(line.spongeConsumed)
        assertEquals(false, line.withSpongeUses(emptyList()).spongeConsumed)
    }

    @Test fun lineasDeLaMismaMasaSeSuman() {
        val a = ProductionLotLine(id = "1").withSpongeUses(listOf(SpongeUse(0, "a", "E", 40.0)))
        val b = ProductionLotLine(id = "2").withSpongeUses(listOf(SpongeUse(0, "a", "E", 24.0)))
        assertEquals(64.0, spongeUsesOf(listOf(a, b)).single().grams)
    }
}
