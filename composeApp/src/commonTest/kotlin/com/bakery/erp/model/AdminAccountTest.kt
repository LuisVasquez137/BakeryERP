package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * "A cuenta del administrador": sale a costo, sin foto ni nota, y el saldo = cargos − lo
 * descontado en sueldos. Lo que no cabe en un sueldo queda para el siguiente.
 */
class AdminAccountTest {

    private val pastel = CounterRemovalLine("p2", "Selva negra", 1.0, unitCost = 60.0, unitPrice = 125.0)
    private fun charge(amount: Double, at: Long = 1L) = CounterRemoval(
        kind = CounterRemovalKind.ADMIN_ACCOUNT, lines = listOf(pastel), chargeAmount = amount, createdAt = at
    )
    private fun salary(deducted: Double) = TreasuryMovement(
        type = TreasuryMovementType.OWNER_SALARY, amount = -(5000.0 - deducted), adminAccountDeducted = deducted
    )

    @Test
    fun seRegistraSinFotoNiNota() {
        val r = CounterRemoval(kind = CounterRemovalKind.ADMIN_ACCOUNT, lines = listOf(pastel))
        assertNull(counterRemovalError(r, hasPhoto = false, 0.0, 0.0))
    }

    @Test
    fun sinCostoNoSeRegistra() {
        val r = CounterRemoval(kind = CounterRemovalKind.ADMIN_ACCOUNT, lines = listOf(pastel.copy(unitCost = 0.0)))
        assertNotNull(counterRemovalError(r, hasPhoto = false, 0.0, 0.0))
    }

    @Test
    fun saldoEsCargosMenosDescontado() {
        val s = adminAccountStatus(
            listOf(charge(60.0), charge(15.5), CounterRemoval(kind = CounterRemovalKind.ACCIDENT, chargeAmount = 9.0)),
            listOf(salary(60.0), TreasuryMovement(type = TreasuryMovementType.OWNER_DRAW, adminAccountDeducted = 99.0))
        )
        assertEquals(75.5, s.charged)
        assertEquals(60.0, s.deducted)
        assertEquals(15.5, s.balance)
        assertEquals(2, s.charges.size)
    }

    @Test
    fun loQueSeSacaDespuesDePagarQuedaParaElSiguienteSueldo() {
        // Se pagó el sueldo descontando 60; después se sacaron 20 más.
        val s = adminAccountStatus(listOf(charge(60.0), charge(20.0)), listOf(salary(60.0)))
        assertEquals(20.0, s.balance)
        assertEquals(20.0, adminDeductionFor(5000.0, s.balance))
    }

    @Test
    fun elDescuentoNoPasaDelSueldo() {
        assertEquals(5000.0, adminDeductionFor(5000.0, 6200.0))
        assertEquals(0.0, adminDeductionFor(5000.0, 0.0))
    }

    @Test
    fun cuentaParaElDuenoNoParaLaCajeraNiComoMerma() {
        val r = charge(60.0).copy(createdByUserId = "c1", createdByUserName = "Vilma")
        val stat = counterRemovalByPerson(listOf(r)).single()
        assertEquals("Administrador", stat.name)
        assertEquals(60.0, stat.adminAccountCost)
        assertEquals(0.0, stat.damagedCost)
    }
}
