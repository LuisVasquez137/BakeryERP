package com.bakery.erp.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class PacheriaTest {

    private val s = PacheriaSchedule()
    // Noviembre 2026: lunes 9, martes 10, miércoles 11, jueves 12, viernes 13, sábado 14.
    private fun d(day: Int) = LocalDate(2026, 11, day)

    @Test
    fun semanaDeJuevesYSabado() {
        assertEquals(listOf(d(12), d(14)), s.deliveryDatesOfWeek(d(9)))
        assertEquals(d(9), s.mondayOf(d(14)))
    }

    @Test
    fun elSabadoSePideLaSemanaSiguiente() {
        // Sábado 7 (día de reparto y de pedir): la hoja abre la semana del jueves 12.
        assertEquals(d(9), s.defaultWeekMonday(LocalDate(2026, 11, 7)))
        // Miércoles 11: todavía es la semana del jueves 12 (aunque ya esté cerrado).
        assertEquals(d(9), s.defaultWeekMonday(d(11)))
        // Domingo 15: la siguiente.
        assertEquals(d(16), s.defaultWeekMonday(d(15)))
    }

    @Test
    fun cierreDeLaSucursal() {
        // Jueves 12 → hasta el martes 10; sábado 14 → hasta el jueves 12.
        assertEquals(d(10), s.branchLastDay(d(12)))
        assertTrue(s.branchCanEdit(d(10), d(12)))
        assertFalse(s.branchCanEdit(d(11), d(12)))
        assertTrue(s.branchCanEdit(d(12), d(14)))
        assertFalse(s.branchCanEdit(d(13), d(14)))
    }

    @Test
    fun accesoPorDia() {
        // Desde el 13 nov: cualquiera cambia hasta que se arma el lote, aunque pasó el cierre o la hora.
        assertEquals(PacheriaDayAccess.EDITABLE, pacheriaDayAccess(s, d(10), d(12), isPlant = false, lotExists = false))
        assertEquals(PacheriaDayAccess.EDITABLE, pacheriaDayAccess(s, d(11), d(12), isPlant = false, lotExists = false))
        assertEquals(PacheriaDayAccess.EDITABLE,
            pacheriaDayAccess(s, d(12), d(12), isPlant = false, lotExists = false, productionStarted = true))
        assertEquals(PacheriaDayAccess.LOCKED_IN_PRODUCTION, pacheriaDayAccess(s, d(11), d(12), isPlant = false, lotExists = true))
        // Un día que ya pasó no se toca.
        assertEquals(PacheriaDayAccess.LOCKED_BY_CUTOFF, pacheriaDayAccess(s, d(13), d(12), isPlant = true, lotExists = false))
        assertEquals("pache_c_jardines_2026-11-14", pacheriaCustomerOrderId("jardines", d(14)))
    }

    @Test
    fun empiezanLaVispera() {
        val tz = TimeZone.UTC
        val wed = LocalDateTime(d(11), LocalTime(17, 0)).toInstant(tz).toEpochMilliseconds()
        assertEquals(wed, s.startMillis(d(12), tz))
        val fri = LocalDateTime(d(13), LocalTime(16, 0)).toInstant(tz).toEpochMilliseconds()
        assertEquals(fri, s.startMillis(d(14), tz))
        assertNull(s.startMillis(d(9), tz))
    }

    @Test
    fun idsFijos() {
        assertEquals("pache_dem_2026-11-12", pacheriaOrderId("dem", d(12)))
        assertEquals("pache_bom_2026-11-14", pacheriaLotId("bom", d(14)))
    }

    @Test
    fun clienteSaleDelIdDelPedido() {
        val id = pacheriaCustomerOrderId("ulIVxGcza4sEpkWxNUoR", d(14))
        assertEquals("ulIVxGcza4sEpkWxNUoR", customerIdFromPacheriaOrderId(id))
        assertNull(customerIdFromPacheriaOrderId(pacheriaOrderId("bom", d(14))))
        assertNull(customerIdFromPacheriaOrderId("pache_c_"))
    }

    @Test
    fun plantaEsLaQueTieneLosPaches() {
        val pache = Product(id = "p1", name = "Pache papa pollo", active = true, productionArea = ProductionArea.PACHERIA)
        val pan = Product(id = "b1", name = "Francés", active = true)
        val bombero = Branch(id = "bom", name = "Bombero", active = true,
            capabilities = listOf(BranchCapability.CAN_PRODUCE, BranchCapability.CAN_SELL), assignedProductIds = listOf("p1", "b1"))
        val calvario = Branch(id = "cal", name = "Calvario", active = true,
            capabilities = listOf(BranchCapability.CAN_PRODUCE), assignedProductIds = listOf("b1"))
        assertEquals("bom", pacheriaPlantOf(listOf(pache, pan), listOf(bombero, calvario))?.id)
        assertNull(pacheriaPlantOf(listOf(pan), listOf(bombero, calvario)))
    }

    @Test
    fun pacheNoSaleEnElPedidoDiario() {
        val pache = Product(id = "p1", productionArea = ProductionArea.PACHERIA)
        assertFalse(pache.isOrderedFromPlant)
        assertTrue(Product(id = "b1").isOrderedFromPlant)
        assertEquals(ProductionArea.BAKERY, ProductionArea.normalize("ALGO_VIEJO"))
    }
}
