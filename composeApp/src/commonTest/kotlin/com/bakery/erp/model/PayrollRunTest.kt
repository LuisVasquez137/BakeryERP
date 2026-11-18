package com.bakery.erp.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PayrollRunTest {

    private fun emp(id: String, type: String, salary: Double, igss: Boolean = false, bankAccount: String = "") =
        Employee(id = id, name = id, paymentType = type, baseSalary = salary, igssAffiliated = igss, bankAccount = bankAccount)

    @Test
    fun novemberHasTwoFortnightsAndWeeksEndingInTheMonth() {
        val runs = payrollRunsFor(2026, 11)
        val q = runs.filter { it.key.contains("-Q") }
        assertEquals(listOf("2026-11-Q1", "2026-11-Q2"), q.map { it.key })
        assertEquals(LocalDate(2026, 11, 30), q.last().end)
        // 1 nov 2026 es domingo: semanas que terminan el 1, 8, 15, 22 y 29.
        val weeks = runs.filter { it.key.startsWith("S") }
        assertEquals(listOf(1, 8, 15, 22, 29), weeks.map { it.end.dayOfMonth })
        assertEquals(LocalDate(2026, 10, 26), weeks.first().start)
    }

    @Test
    fun whoGetsPaidInEachRunAndHowMuch() {
        val (q1, q2) = payrollRunsFor(2026, 11).filter { it.key.contains("-Q") }
        val week = payrollRunsFor(2026, 11).first { it.key.startsWith("S") }
        val people = listOf(
            emp("ana", "Quincenal", 4_000.0),
            emp("beto", "Mensual", 5_200.0),
            emp("caro", "Semanal", 3_250.0),
            // Jornal = pago por día (pacheras): no entra a las corridas, se paga por días marcados.
            emp("eli", "Jornal", 275.0),
            emp("dani", "", 3_000.0)            // sin tipo de pago: mensual
        )
        assertEquals(listOf("ana" to 2_000.0), payrollLines(q1, people, emptyMap()).map { it.employee.id to it.ordinary })
        assertEquals(setOf("ana" to 2_000.0, "beto" to 5_200.0, "dani" to 3_000.0),
            payrollLines(q2, people, emptyMap()).map { it.employee.id to it.ordinary }.toSet())
        assertEquals(listOf("caro" to 750.0), payrollLines(week, people, emptyMap()).map { it.employee.id to it.ordinary })
    }

    @Test
    fun igssAndCreditsComeOffTheNetWithoutGoingNegative() {
        val q1 = payrollRunsFor(2026, 11).first { it.key == "2026-11-Q1" }
        val lines = payrollLines(q1, listOf(
            emp("ana", "Quincenal", 4_000.0, igss = true, bankAccount = "123"),
            emp("beto", "Quincenal", 1_000.0)
        ), mapOf("ana" to 150.0, "beto" to 900.0))
        val ana = lines.first { it.employee.id == "ana" }
        assertEquals(96.6, ana.igssEmployee, 0.001)       // 4.83 % de 2 000
        assertEquals(253.4, ana.igssEmployer, 0.001)      // 12.67 %
        assertEquals(150.0, ana.credits, 0.001)
        assertEquals(2_000.0 - 96.6 - 150.0, ana.net, 0.001)
        assertTrue(ana.byTransfer)
        // Debe 900 y cobra 500: se descuenta solo hasta dejarlo en cero.
        val beto = lines.first { it.employee.id == "beto" }
        assertEquals(500.0, beto.credits, 0.001)
        assertEquals(0.0, beto.net, 0.001)
    }

    @Test
    fun recordHasFixedIdPerEmployeeAndMonthlyPeriodStartsOnTheFirst() {
        val q2 = payrollRunsFor(2026, 11).first { it.key == "2026-11-Q2" }
        val line = payrollLines(q2, listOf(emp("beto", "Mensual", 5_200.0)), emptyMap()).single()
        val r = line.toRecord(q2, TimeZone.UTC, paidAt = 9L, accountId = TREASURY_CASH_GENERAL)
        assertEquals("planilla_2026-11-Q2_beto", r.id)
        assertEquals(PayrollStatus.PAID, r.status)
        assertEquals(1_793_491_200_000L, r.periodStart)   // 1 nov 2026 UTC
        assertEquals("Efectivo", r.paymentMethod)
    }
}
