package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * El pan que se queda en la planta (ver `PlantCounterPull.kt`). El caso sale del Francés de
 * Bombero del 28 oct: el panadero contó 735 y Bombero había pedido 720.
 */
class PlantCounterPullTest {

    private val plant = "bombero"

    private fun note(dest: String, packed: Double, pulled: Double = 0.0, status: String = DispatchStatus.DRAFT) =
        DispatchNote(
            id = "n_$dest",
            originBranchId = plant,
            destinationBranchId = dest,
            status = status,
            lines = listOf(
                DispatchNoteLine(
                    id = "l_$dest", productId = "frances", productName = "Francés",
                    packedQuantity = packed, counterPulledQuantity = pulled
                )
            )
        )

    private fun lot(planned: Double, produced: Double, extra: Double = 0.0) =
        ProductionLotLine(productId = "frances", plannedQuantity = planned, producedQuantity = produced, extraQuantity = extra)

    @Test
    fun cuadraConElPanadero() {
        val notes = listOf(note("democracia", 300.0), note("calvario", 300.0), note(plant, 0.0, pulled = 80.0))
        val r = plantRemainderFor("frances", plant, notes, listOf(lot(planned = 720.0, produced = 720.0, extra = 15.0)))
        assertEquals(735.0, r.bakerCount)
        assertEquals(600.0, r.sentToBranches)
        assertEquals(80.0, r.pulledToCounter)
        assertEquals(55.0, r.expectedOnRack)
        assertEquals(0.0, r.differenceFor(55.0))
        assertEquals(-5.0, r.differenceFor(50.0))
        assertEquals("Faltan 5 contra el conteo del horno", plantRemainderReason(r.differenceFor(50.0)))
        assertEquals("Sobran 3 contra el conteo del horno", plantRemainderReason(r.differenceFor(58.0)))
        assertNull(plantRemainderReason(r.differenceFor(55.0)))
    }

    @Test
    fun sinConteoDelPanadero_noHayContraQueComparar() {
        val r = plantRemainderFor("frances", plant, listOf(note(plant, 0.0)), listOf(lot(planned = 720.0, produced = 0.0)))
        assertNull(r.bakerCount)
        assertNull(r.expectedOnRack)
        assertNull(r.differenceFor(50.0))
    }

    @Test
    fun dosLotes_seSumanYSiUnoNoSeContoNoSeCompara() {
        val notes = listOf(note(plant, 0.0))
        val both = plantRemainderFor("frances", plant, notes, listOf(lot(100.0, 100.0), lot(50.0, 52.0)))
        assertEquals(152.0, both.bakerCount)
        val half = plantRemainderFor("frances", plant, notes, listOf(lot(100.0, 100.0), lot(50.0, 0.0)))
        assertNull(half.bakerCount)
    }

    @Test
    fun lasCanceladasNoCuentan() {
        val notes = listOf(note("democracia", 300.0, status = DispatchStatus.CANCELLED), note(plant, 0.0))
        val r = plantRemainderFor("frances", plant, notes, listOf(lot(300.0, 300.0)))
        assertEquals(0.0, r.sentToBranches)
    }

    @Test
    fun alCerrar_soloEntraLoQueNoSeSacoATienda() {
        val line = DispatchNoteLine(packedQuantity = 135.0, counterPulledQuantity = 80.0)
        assertEquals(55.0, line.stockStillToEnter())
        assertEquals(0.0, line.copy(packedQuantity = 70.0).stockStillToEnter())
    }

    @Test
    fun corregirLoSacado_noBajaDeCero() {
        val line = DispatchNoteLine(productName = "Francés", counterPulledQuantity = 40.0)
        assertNull(line.counterPullError(-40.0))
        assertNotNull(line.counterPullError(-41.0))
        assertNotNull(line.counterPullError(0.0))
        assertNull(line.counterPullError(20.0))
    }

    @Test
    fun laNotaDeLaPlanta() {
        assertEquals(true, note(plant, 0.0).isSelfDispatch)
        assertEquals(false, note("calvario", 0.0).isSelfDispatch)
        assertEquals(false, DispatchNote().isSelfDispatch)
    }
}
