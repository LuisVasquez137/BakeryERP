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

    @Test fun osaCountsTranspositionAsOne() {
        assertEquals(1, osaDistance("cnocha", "concha"))
        assertEquals(1, osaDistance("cocha", "concha"))
    }
}
