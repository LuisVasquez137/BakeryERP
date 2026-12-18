package com.bakery.erp.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PacheriaDepositsTest {
    private val s = PacheriaSchedule()
    private val tz = TimeZone.UTC
    private fun dic(day: Int) = LocalDate(2026, 12, day)
    private fun at(day: Int) = LocalDateTime(dic(day), LocalTime(10, 0)).toInstant(tz).toEpochMilliseconds()
    private fun dep(day: Int, vararg items: Pair<String, Double>, pickup: String = "dem", text: String = "") = CustomerDeposit(
        branchId = "bom", pickupBranchId = pickup, amount = 80.0, deliveryAt = at(day), description = text,
        items = items.map { CustomerDepositItem(it.first, it.first, it.second, 12.0) }
    )

    @Test
    fun recogeOtroDiaSaleDelUltimoReparto() {
        assertEquals(dic(17), s.deliveryDateFor(dic(17)))
        assertEquals(dic(17), s.deliveryDateFor(dic(18)))
        assertEquals(dic(19), s.deliveryDateFor(dic(20)))
        assertEquals(dic(24), s.deliveryDateFor(dic(25)))
    }

    @Test
    fun sumaSoloPachesDeEsaSucursalYDia() {
        val all = listOf(
            dep(24, "arroz" to 3.0, "molde" to 1.0), dep(25, "arroz" to 4.0, "papa" to 2.0),
            dep(24, "arroz" to 9.0, pickup = "bom"), dep(31, "arroz" to 5.0)
        )
        val day = depositsForPacheriaDay(all, "dem", dic(24), s, tz)
        assertEquals(mapOf("arroz" to 7, "papa" to 2), depositPacheUnits(day, setOf("arroz", "papa")))
    }

    @Test
    fun entregadoYaNoCuenta() {
        val applied = dep(24, "arroz" to 3.0).copy(appliedAmount = 80.0, status = CustomerDepositStatus.APPLIED)
        assertTrue(depositsForPacheriaDay(listOf(applied), "dem", dic(24), s, tz).isEmpty())
    }

    @Test
    fun elPedidoMueveSoloLaDiferencia() {
        assertEquals(12.0, pacheOrderWithDeposits(0.0, 0, 12))
        // 30 pedidos, 12 de encargo; ahora los encargos son 20: la vitrina sigue en 18.
        assertEquals(38.0, pacheOrderWithDeposits(30.0, 12, 20))
        assertEquals(18.0, pacheOrderWithDeposits(30.0, 12, 0))
        assertEquals(0.0, pacheOrderWithDeposits(5.0, 12, 0))
    }

    @Test
    fun avisaElTextoQueHablaDePaches() {
        assertTrue(dep(24, text = "Combo 2").mentionsPachesWithoutItems())
        assertTrue(dep(24, text = "12*22 dulces").mentionsPachesWithoutItems())
        assertFalse(dep(24, text = "1 pastel de 25 porciones más imagen").mentionsPachesWithoutItems())
        assertFalse(dep(24, "arroz" to 3.0, text = "3 Pache de arroz").mentionsPachesWithoutItems())
    }

    @Test
    fun editarNoTocaElDinero() {
        val d = dep(24, text = "Combo 1").copy(isRestaurant = true, paidInFull = true, method = SalePaymentMethod.CARD)
        fun edit(price: Double) = CustomerDepositEdit(
            "Ana", "", "6 arroz", at(24), "", listOf(CustomerDepositItem("arroz", "arroz", 6.0, price)), false, "dem", "Democracia"
        )
        val same = d.edited(edit(10.0), "Caja", 5L)
        assertEquals(80.0, same.remaining)
        assertEquals(SalePaymentMethod.CARD, same.method)
        assertTrue(same.paidInFull)
        assertFalse(same.isRestaurant)
        assertEquals("Combo 1", same.originalDescription)
        // Vale más de lo que dejó: ya no es "pagado". Y la primera descripción no se pierde.
        val more = same.edited(edit(20.0).copy(description = "otra"), "Caja", 6L)
        assertFalse(more.paidInFull)
        assertEquals("Combo 1", more.originalDescription)
    }

    @Test
    fun alEditarElComboVuelveAlPrecioNormal() {
        val stored = listOf(
            CustomerDepositItem("arroz", "arroz", 6.0, 11.0), CustomerDepositItem("arroz", "arroz", 2.0, 12.0),
            CustomerDepositItem("pirujo", "pirujo", 5.0, 0.5)
        )
        val r = depositItemsForEdit(stored, mapOf("arroz" to 12.0, "pirujo" to 0.75), setOf("arroz"))
        assertEquals(listOf(8.0 to 12.0, 5.0 to 0.5), r.map { it.quantity to it.unitPrice })
    }
}
