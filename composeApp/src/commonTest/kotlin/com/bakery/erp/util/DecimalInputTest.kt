package com.bakery.erp.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DecimalInputTest {

    @Test
    fun lo_que_ya_funcionaba_no_cambia() {
        for (s in listOf("0", "3", "12.5", "-4", ".5", "1250", "1250.50", "0.625", " 7 ")) {
            assertEquals(s.trim().toDouble(), s.toDecimalOrNull(), "entrada '$s'")
        }
        assertNull("".toDecimalOrNull())
        assertNull("abc".toDecimalOrNull())
    }

    @Test
    fun coma_decimal() {
        assertEquals(2.5, "2,5".toDecimalOrNull())
        assertEquals(12.75, "12,75".toDecimalOrNull())
        assertEquals(0.5, "0,500".toDecimalOrNull())
        assertEquals(1.2345, "1,2345".toDecimalOrNull())
        assertEquals(-3.5, "-3,5".toDecimalOrNull())
    }

    @Test
    fun miles_con_punto_decimal() {
        assertEquals(1250.5, "1,250.50".toDecimalOrNull())
        assertEquals(1250000.0, "1,250,000.00".toDecimalOrNull())
        assertNull("12,50.5".toDecimalOrNull())
    }

    @Test
    fun coma_de_miles_como_en_guatemala() {
        assertEquals(1500.0, "1,500".toDecimalOrNull())
        assertEquals(12500.0, "12,500".toDecimalOrNull())
        assertEquals(1250000.0, "1,250,000".toDecimalOrNull())
        assertEquals(-1500.0, "-1,500".toDecimalOrNull())
    }

    @Test
    fun lo_que_no_encaja_se_rechaza() {
        assertNull("1,2,3".toDecimalOrNull())
        assertNull("1,50,000".toDecimalOrNull())
        assertNull("2,5.5".toDecimalOrNull())
    }
}
