package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrayRoundingTest {

    @Test
    fun `corregir una bandeja no deja el pan en cero ni quita mas de lo de la tienda`() {
        assertTrue(TrayAdjustment(units = 5, total = 80, unitsPerTray = 40, storeOwnUnits = 45).canRemoveTray)
        assertFalse(TrayAdjustment(units = 5, total = 40, unitsPerTray = 40, storeOwnUnits = 40).canRemoveTray)
        assertFalse(TrayAdjustment(units = 5, total = 80, unitsPerTray = 40, storeOwnUnits = 39).canRemoveTray)
        assertFalse(TrayAdjustment(units = 5, total = 80, unitsPerTray = 0, storeOwnUnits = 45).canAddTray)
    }

    @Test
    fun `28 bandejas y 5 sueltos de frances`() {
        val r = trayRoundingOf(28.0 * 60 + 5, 60)!!
        assertEquals(28, r.fullTrays)
        assertEquals(5, r.loose)
        assertEquals(5, r.toRemove)
        assertEquals(55, r.toAdd)
        assertTrue(r.removeIsCloser)
    }

    @Test
    fun `casi una bandeja mas conviene sumar`() {
        val r = trayRoundingOf(75.0, 40)!!
        assertEquals(5, r.toAdd)
        assertFalse(r.removeIsCloser)
    }

    @Test
    fun `bandejas completas no avisan`() {
        assertNull(trayRoundingOf(120.0, 60))
    }

    @Test
    fun `sin bandeja configurada no avisa`() {
        assertNull(trayRoundingOf(37.0, 0))
    }

    @Test
    fun `menos de una bandeja tambien avisa`() {
        val r = trayRoundingOf(10.0, 25)!!
        assertEquals(0, r.fullTrays)
        assertEquals(15, r.toAdd)
    }

    @Test
    fun `el aviso a la tienda lista solo lo que la planta cambio`() {
        val lines = listOf(
            ProductionOrderLine(productName = "Francés", requestedQuantity = 355.0, trayRoundingUnits = 55),
            ProductionOrderLine(productName = "Pirujo", requestedQuantity = 43.0, trayRoundingUnits = -5),
            ProductionOrderLine(productName = "Bollo", requestedQuantity = 70.0)
        )
        assertEquals("Francés +55, Pirujo −5", trayAdjustmentSummary(lines))
        assertEquals("", trayAdjustmentSummary(lines.takeLast(1)))
    }

    @Test
    fun `desglose en bandejas tiras y sueltos`() {
        // Bandeja de 60 = 10 tiras de 6.
        assertEquals("5 band. + 2 tiras + 3 sueltos", packBreakdownLabel(315, 60, 6))
        assertEquals("5 band.", packBreakdownLabel(300, 60, 6))
        assertEquals("1 tira + 1 suelto", packBreakdownLabel(7, 60, 6))
        assertEquals("5 band. + 15 sueltos", packBreakdownLabel(315, 60))
        assertEquals("3 tiras", packBreakdownLabel(18, 0, 6))
        assertNull(packBreakdownLabel(18, 0, 0))
        assertNull(packBreakdownLabel(0, 60, 6))
    }

    @Test
    fun `total en tiras`() {
        assertEquals("52 tiras + 3", stripCountLabel(315, 6))
        assertEquals("1 tira", stripCountLabel(6, 6))
        assertNull(stripCountLabel(30, 0))
    }
}
