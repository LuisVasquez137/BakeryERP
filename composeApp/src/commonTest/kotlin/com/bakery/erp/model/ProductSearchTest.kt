package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProductSearchTest {
    private val names = listOf("Concha de chocolate", "Cuernito", "Pan francés", "Champurrada", "Pastel tres leches", "Pan de manteca")

    private fun search(q: String) = searchProductsFuzzy(names, q) { it }

    @Test fun exactIgnoresAccentsAndCase() {
        val r = search("FRANCES")
        assertEquals(listOf("Pan francés"), r.exact)
        assertTrue(r.similar.isEmpty())
    }

    @Test fun emptyQueryReturnsAll() {
        assertEquals(names, search("  ").exact)
    }

    @Test fun oneWrongLetter() {
        assertEquals(listOf("Cuernito"), search("cuermito").similar)
        assertEquals(listOf("Concha de chocolate"), search("comcha").similar)
    }

    @Test fun swappedLetters() {
        assertEquals(listOf("Champurrada"), search("chapmurrada").similar)
    }

    @Test fun partialWordWithTypo() {
        // Escribiendo "champu" con error, todavía sin terminar la palabra.
        assertEquals(listOf("Champurrada"), search("chanpu").similar)
    }

    @Test fun severalWordsEachMustMatch() {
        assertEquals(listOf("Pastel tres leches"), search("pastel lechez").similar)
        assertTrue(search("pastel zzzz").let { it.exact.isEmpty() && it.similar.isEmpty() })
    }

    @Test fun shortWordsOnlyExact() {
        val r = search("pz")
        assertTrue(r.exact.isEmpty() && r.similar.isEmpty())
    }

    @Test fun tooManyErrorsDoesNotMatch() {
        val r = search("qwerto")
        assertTrue(r.exact.isEmpty() && r.similar.isEmpty())
    }

    @Test fun closerTypoFirst() {
        val r = searchProductsFuzzy(listOf("Cochas", "Conchas"), "conchaz") { it }
        assertEquals(listOf("Conchas", "Cochas"), r.similar)
    }

    // Casos reales de la auditoría de Sabropan (11 dic 2026).
    private val catalog = listOf(
        "Salchichas Con Pavo Fud 500 Gr", "Queso americano la villita 8 rodajas", "Jamon Chimex 20 400 Gr",
        "Mantequilla sin sal", "Concha mexicana", "Coca Cola Lata", "Coca Cola botella desechable 355 ml",
        "Champurrada De Coco"
    )
    private fun lookalikes(name: String) = findSimilarNames(catalog, name) { it }

    @Test fun similarCatchesRealDuplicates() {
        assertEquals("Salchichas Con Pavo Fud 500 Gr", lookalikes("salchicha pavo CAM").first())
        assertEquals("Queso americano la villita 8 rodajas", lookalikes("impack americano").first())
        assertEquals("Jamon Chimex 20 400 Gr", lookalikes("jamón 400gr.").first())
        assertEquals("Mantequilla sin sal", lookalikes("mantequilla sin sal").first())
    }

    @Test fun similarRanksCloserNameFirst() {
        assertEquals(listOf("Coca Cola Lata", "Coca Cola botella desechable 355 ml"), lookalikes("coca cola"))
    }

    @Test fun similarIgnoresUnrelatedAndNoise() {
        assertTrue(lookalikes("Pirujo integral").isEmpty())
        // Solo números y unidades: no hay de qué agarrarse.
        assertTrue(lookalikes("355 ml").isEmpty())
        // "de" no cuenta como parecido.
        assertTrue(lookalikes("Pan de yemas").none { it == "Champurrada De Coco" })
    }

    @Test fun osaCountsTranspositionAsOne() {
        assertEquals(1, osaDistance("cnocha", "concha"))
        assertEquals(1, osaDistance("cocha", "concha"))
    }
}
