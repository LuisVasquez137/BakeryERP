package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** En la caja de una sucursal solo salen sus colaboradores, y lo que debe cada uno es suyo. */
class CreditBranchVisibilityTest {
    private val ana = CreditAccount(id = "emp_ana", type = CreditAccountType.EMPLOYEE, name = "Ana", employeeId = "ana")
    private val beto = CreditAccount(id = "emp_beto", type = CreditAccountType.EMPLOYEE, name = "Beto", employeeId = "beto")
    private val sinFicha = CreditAccount(id = "emp_x", type = CreditAccountType.EMPLOYEE, name = "X", employeeId = "x")
    private val colegio = CreditAccount(id = "c1", type = CreditAccountType.ORGANIZATION, name = "Colegio")
    private val all = listOf(ana, beto, sinFicha, colegio)
    private val branches = mapOf("emp_ana" to "calvario", "emp_beto" to "bombero")

    @Test
    fun laCajaDeCalvarioSoloVeASusColaboradores() {
        assertEquals(listOf("emp_ana", "c1"), creditAccountsForBranch(all, branches, "calvario", seesAll = false).map { it.id })
    }

    @Test
    fun elDuenoVeATodos() {
        assertEquals(all, creditAccountsForBranch(all, branches, "calvario", seesAll = true))
    }

    @Test
    fun loQueDebeUnColaboradorSoloLoVeElOQuienAdministra() {
        assertTrue(showsCreditBalance(ana, selfEmployeeId = "ana", seesBalances = false))
        assertFalse(showsCreditBalance(beto, selfEmployeeId = "ana", seesBalances = false))
        assertFalse(showsCreditBalance(beto, selfEmployeeId = "", seesBalances = false))
        assertTrue(showsCreditBalance(beto, selfEmployeeId = "ana", seesBalances = true))
        assertTrue(showsCreditBalance(colegio, selfEmployeeId = "", seesBalances = false))
    }
}
