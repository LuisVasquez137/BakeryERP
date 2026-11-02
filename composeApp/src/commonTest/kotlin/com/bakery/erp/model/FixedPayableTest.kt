package com.bakery.erp.model

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FixedPayableTest {

    private val rent = FixedBudgetItem(id = "renta", name = "Renta Pacajá", amount = 3_000.0, dueDay = 5)
    private val power = FixedBudgetItem(id = "luz", name = "Luz", amount = 800.0, dueDay = 31)
    private val accountant = FixedBudgetItem(id = "contador", name = "Contador", amount = 500.0)
    private val old = FixedBudgetItem(id = "viejo", name = "Ya no se usa", amount = 100.0, active = false)

    @Test
    fun currentMonthListsPostedUnpaidAndNotPostedItems() {
        val expenses = listOf(
            rent.toMonthlyExpense("2026-11", 1L),
            // La luz ya se pagó desde la tesorería.
            power.toMonthlyExpense("2026-11", 1L).copy(paidFrom = ExpensePaidFrom.GENERAL, paidFromAccountId = "caja", paidAt = 2L)
        )
        val payables = fixedPayables(listOf(rent, power, accountant, old), expenses, listOf("2026-11"), "2026-11")
        assertEquals(listOf("Renta Pacajá", "Contador"), payables.map { it.name })
        assertTrue(payables.first().expense != null)
        assertTrue(payables.last().expense == null)
        assertEquals("fijo_contador_2026-11", payables.last().expenseId)
    }

    @Test
    fun pastMonthsOnlyShowWhatWasPostedAndNotPaid() {
        val expenses = listOf(rent.toMonthlyExpense("2026-11", 1L))
        val payables = fixedPayables(listOf(rent, accountant), expenses, listOf("2026-11", "2026-12"), "2026-12")
        // Renta de noviembre sin pagar + los dos de diciembre (sin anotar).
        assertEquals(listOf("2026-11" to "Renta Pacajá", "2026-12" to "Renta Pacajá", "2026-12" to "Contador"),
            payables.map { it.period to it.name })
    }

    @Test
    fun dueDateClampsToTheLastDayAndMarksOverdue() {
        val payables = fixedPayables(listOf(power), emptyList(), listOf("2026-11"), "2026-11")
        val p = payables.single()
        assertEquals(LocalDate(2026, 11, 30), p.dueDate)
        assertFalse(p.isOverdue(LocalDate(2026, 11, 30)))
        assertTrue(p.isOverdue(LocalDate(2026, 12, 1)))
    }

    @Test
    fun drawerPaidFixedExpenseCountsAsPaid() {
        val e = rent.toMonthlyExpense("2026-11", 1L).copy(paidFrom = ExpensePaidFrom.CASH_DRAWER, cashSessionId = "s")
        assertTrue(e.isPaidFixedExpense)
        assertEquals("renta", fixedItemIdOf(e))
    }
}
