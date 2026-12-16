package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PitaColorTest {
    @Test
    fun readsSimpleTwoColorAndCrossed() {
        assertEquals("Azul", PitaColor.label("AZUL"))
        assertEquals("Azul y negro", PitaColor.label("AZUL_NEGRO"))
        assertEquals("Verde cruzado", PitaColor.label("VERDE_CRUZADO"))
        assertEquals("Rojo y negro cruzado", PitaColor.label("ROJO_NEGRO_CRUZADO"))
        assertEquals(listOf("ROJO", "NEGRO"), PitaColor.colors("ROJO_NEGRO_CRUZADO"))
        assertTrue(PitaColor.isCrossed("AZUL_CRUZADO")); assertFalse(PitaColor.isCrossed("AZUL_NEGRO"))
    }

    @Test
    fun unknownIsNoPita() {
        listOf(null, "", "CRUZADO", "TURQUESA", "AZUL_TURQUESA", "AZUL_AZUL", "AZUL_ROJO_VERDE").forEach {
            assertEquals(PitaColor.NONE, PitaColor.normalize(it))
        }
    }

    @Test
    fun buildsKeys() {
        assertEquals("AZUL_NEGRO_CRUZADO", PitaColor.of("AZUL", "NEGRO", true))
        assertEquals("AZUL", PitaColor.of("AZUL", "AZUL"))
        assertEquals("", PitaColor.of("", "NEGRO", true))
    }
}
