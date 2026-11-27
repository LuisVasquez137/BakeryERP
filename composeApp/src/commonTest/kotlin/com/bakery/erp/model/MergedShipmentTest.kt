package com.bakery.erp.model

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MergedShipmentTest {

    private val tz = TimeZone.UTC
    private val day = 1_764_115_200_000L // un día cualquiera a las 00:00 UTC

    private fun note(
        id: String,
        dest: String = "pacaja",
        status: String = DispatchStatus.DRAFT,
        shift: String = "Día",
        origin: String = "bombero",
        createdAt: Long = 0L,
        date: Long = day,
        lines: List<DispatchNoteLine> = listOf(DispatchNoteLine(id = "$id-l1", productId = "p-$id", packedQuantity = 10.0))
    ) = DispatchNote(
        id = id, originBranchId = origin, destinationBranchId = dest, destinationBranchName = dest,
        status = status, shiftId = shift.lowercase(), shiftName = shift, createdAt = createdAt,
        productionDate = date, lines = lines, lineCount = lines.size,
        plannedUnits = lines.sumOf { it.packedQuantity }, packedUnits = lines.sumOf { it.packedQuantity }
    )

    private val onlySecondForPacaja: (String) -> Int = { if (it == "pacaja") DISPATCH_TRIP_SECOND else DISPATCH_TRIP_BOTH }

    @Test
    fun pacajaRecibeNocheYDiaEnUnSoloEnvio() {
        val night = note("noche", shift = "Noche", status = DispatchStatus.READY, createdAt = 1)
        val dayNote = note("dia", shift = "Día", status = DispatchStatus.DRAFT, createdAt = 2)
        val other = note("democracia-dia", dest = "democracia")
        val shipments = groupShipments(listOf(night, other, dayNote), onlySecondForPacaja, tz)
        assertEquals(2, shipments.size)
        val pacaja = shipments.first()
        assertTrue(pacaja.isMerged)
        assertEquals(listOf("noche", "dia"), pacaja.memberIds)
        // Manda la más atrasada: el envío sigue en empaque y la tarjeta lleva a ese turno.
        assertEquals("dia", pacaja.display.id)
        assertEquals(DispatchStatus.DRAFT, pacaja.display.status)
        assertEquals("Noche + Día", pacaja.display.shiftName)
        assertEquals(2, pacaja.display.lines.size)
        assertEquals(20.0, pacaja.display.packedUnits)
        assertFalse(shipments[1].isMerged)
    }

    @Test
    fun sucursalDeDosViajesNoSeJunta() {
        val a = note("a", dest = "democracia", shift = "Noche")
        val b = note("b", dest = "democracia", shift = "Día")
        assertEquals(2, groupShipments(listOf(a, b), onlySecondForPacaja, tz).size)
    }

    @Test
    fun noSeJuntanOtraPlantaOtroDiaCanceladasNiPaches() {
        val base = note("base")
        val calvario = note("calvario", origin = "calvario")
        val tomorrow = note("manana", date = day + 86_400_000L)
        val cancelled = note("cancelada", status = DispatchStatus.CANCELLED)
        val paches = note("paches").copy(shiftId = PACHERIA_SHIFT_ID)
        val shipments = groupShipments(listOf(base, calvario, tomorrow, cancelled, paches), onlySecondForPacaja, tz)
        assertEquals(5, shipments.size)
        assertTrue(shipments.none { it.isMerged })
    }

    @Test
    fun todasRecibidasConDiferenciaSeVeConDiferencia() {
        val a = note("a", status = DispatchStatus.DELIVERED).copy(receivedAt = 5)
        val b = note("b", status = DispatchStatus.DELIVERED_WITH_DISCREPANCY).copy(receivedAt = 9, hasDiscrepancy = true)
        val s = combineShipment(listOf(a, b))
        assertEquals(DispatchStatus.DELIVERED_WITH_DISCREPANCY, s.display.status)
        assertEquals(9L, s.display.receivedAt)
        assertTrue(s.display.hasDiscrepancy)
    }

    @Test
    fun unaYaLlegoYOtraEnCaminoSigueEnCamino() {
        val a = note("a", status = DispatchStatus.ARRIVED)
        val b = note("b", status = DispatchStatus.IN_TRANSIT)
        val s = combineShipment(listOf(a, b))
        assertEquals("b", s.display.id)
        assertEquals(DispatchStatus.IN_TRANSIT, s.display.status)
        assertNull(s.display.receivedAt)
    }

    @Test
    fun canastasQueLleganSeRepartenYElFaltanteCaeAlFinal() {
        assertEquals(listOf(2, 4), splitBasketsArrived(listOf(2, 4), 6))
        assertEquals(listOf(2, 3), splitBasketsArrived(listOf(2, 4), 5))
        assertEquals(listOf(1, 0), splitBasketsArrived(listOf(2, 4), 1))
        assertEquals(listOf(2, 5), splitBasketsArrived(listOf(2, 4), 7))
        assertEquals(listOf(0, 3), splitBasketsArrived(listOf(0, 3), 3))
    }
}
