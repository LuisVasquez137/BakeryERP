package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reporte del cuadre de la planta (ver `PlantCountReport.kt`). */
class PlantCountReportTest {

    private val plant = "bombero"

    private fun line(
        product: String, packed: Double, pulled: Double = 0.0,
        baker: Double? = null, sent: Double = 0.0, by: String = "Ana"
    ) = DispatchNoteLine(
        id = "l_$product", productId = product, productName = product.replaceFirstChar { it.uppercase() },
        packedQuantity = packed, counterPulledQuantity = pulled,
        plantBakerCount = baker, plantSentToBranches = sent, plantCountedByName = by
    )

    private fun selfNote(
        id: String, lines: List<DispatchNoteLine>, status: String = DispatchStatus.DELIVERED,
        day: Long = 1L, shift: String = "Mañana", origin: String = plant
    ) = DispatchNote(
        id = id, originBranchId = origin, originBranchName = "Bombero", destinationBranchId = origin,
        productionDate = day, shiftName = shift, status = status,
        packedByUserName = "Rosa", lines = lines
    )

    @Test
    fun faltanYSobranPorPan() {
        // Francés: 735 del horno, 600 a sucursales, 80 en tienda, 50 en el estante = faltan 5.
        // Pirujo: 200 del horno, 150 + 0 + 53 = sobran 3.
        val note = selfNote("n1", listOf(
            line("frances", packed = 130.0, pulled = 80.0, baker = 735.0, sent = 600.0),
            line("pirujo", packed = 53.0, baker = 200.0, sent = 150.0, by = "Luis")
        ))
        val r = buildPlantCountReport(listOf(note))
        val shift = r.shifts.single()
        assertEquals("Rosa", shift.closedByName)
        assertEquals(listOf("Ana", "Luis"), shift.countedByNames)
        val frances = shift.rows.first { it.productId == "frances" }
        assertEquals(50.0, frances.onRack)
        assertEquals(-5.0, frances.difference)
        assertEquals(5.0, r.shortUnits)
        assertEquals(3.0, r.surplusUnits)
        assertEquals(listOf("frances", "pirujo"), r.byProduct.map { it.productId })
    }

    @Test
    fun lineasSinLaFotoDelCuadreNoEntran() {
        val old = selfNote("viejo", listOf(line("frances", packed = 100.0, by = "")))
        assertTrue(buildPlantCountReport(listOf(old)).shifts.isEmpty())
    }

    @Test
    fun sinConteoDelPanaderoNoSeCompara() {
        val note = selfNote("n1", listOf(line("frances", packed = 40.0, baker = null)))
        val r = buildPlantCountReport(listOf(note))
        assertNull(r.shifts.single().rows.single().difference)
        assertEquals(1, r.uncomparedCount)
        assertTrue(r.byProduct.isEmpty())
    }

    @Test
    fun soloNotasPropiasNoCanceladasYDeLaPlantaElegida() {
        val toBranch = selfNote("suc", listOf(line("frances", 10.0, baker = 10.0))).copy(destinationBranchId = "democracia")
        val cancelled = selfNote("can", listOf(line("frances", 10.0, baker = 10.0)), status = DispatchStatus.CANCELLED)
        val other = selfNote("cal", listOf(line("frances", 10.0, baker = 10.0)), origin = "calvario")
        assertTrue(buildPlantCountReport(listOf(toBranch, cancelled)).shifts.isEmpty())
        assertEquals(1, buildPlantCountReport(listOf(other)).shifts.size)
        assertTrue(buildPlantCountReport(listOf(other), plantIds = setOf(plant)).shifts.isEmpty())
    }

    @Test
    fun notaEnEmpaque_sinQuienCerroYConPendientes() {
        val note = selfNote(
            "n1",
            listOf(line("frances", 50.0, baker = 50.0), line("pirujo", 0.0, by = "")),
            status = DispatchStatus.DRAFT
        )
        val shift = buildPlantCountReport(listOf(note)).shifts.single()
        assertEquals("", shift.closedByName)
        assertEquals(1, shift.pendingCount)
        assertEquals(0.0, shift.rows.single().difference)
    }
}
