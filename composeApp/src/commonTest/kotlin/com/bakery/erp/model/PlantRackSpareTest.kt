package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Mandar de más a una sucursal con lo que quedó en la planta (26 nov 2026): Democracia pidió
 * 100 shecas y la planta ajustó la bandeja con 15 en el pedido de su propia tienda.
 */
class PlantRackSpareTest {
    private val plant = "bombero"

    private fun note(dest: String, requested: Double, packed: Double, pulled: Double = 0.0) = DispatchNote(
        id = "n_$dest", originBranchId = plant, destinationBranchId = dest, status = DispatchStatus.DRAFT,
        lines = listOf(DispatchNoteLine(id = "l_$dest", productId = "sheca", requestedQuantity = requested,
            packedQuantity = packed, counterPulledQuantity = pulled))
    )

    @Test
    fun sinConteoDelPanaderoSaleDelPedidoDeLaPlanta() {
        val notes = listOf(note("democracia", 100.0, 100.0), note("calvario", 50.0, 50.0), note(plant, 15.0, 0.0))
        assertEquals(15.0, plantRackSpareFor("sheca", "n_democracia", notes, bakerCount = null))
    }

    @Test
    fun loYaDadoDeMasAOtraYLoSacadoSeDescuentan() {
        val notes = listOf(note("democracia", 100.0, 100.0), note("calvario", 50.0, 56.0), note(plant, 15.0, 0.0, pulled = 4.0))
        assertEquals(5.0, plantRackSpareFor("sheca", "n_democracia", notes, bakerCount = null))
    }

    @Test
    fun conConteoDelPanaderoCuentaLoHorneadoDeMas() {
        // Horneó 170: 100 + 50 + 15 pedidos y 5 de más.
        val notes = listOf(note("democracia", 100.0, 0.0), note("calvario", 50.0, 50.0), note(plant, 15.0, 0.0))
        assertEquals(20.0, plantRackSpareFor("sheca", "n_democracia", notes, bakerCount = 170.0))
    }

    @Test
    fun estanteYaContadoNoOfreceNada() {
        val notes = listOf(note("democracia", 100.0, 100.0), note(plant, 15.0, 12.0))
        assertNull(plantRackSpareFor("sheca", "n_democracia", notes, bakerCount = null))
    }

    @Test
    fun plantaSinEsePanNoOfreceNada() {
        assertNull(plantRackSpareFor("sheca", "n_democracia", listOf(note("democracia", 100.0, 100.0)), null))
    }
}
