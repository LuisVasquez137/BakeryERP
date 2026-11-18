package com.bakery.erp.model

import com.bakery.erp.domain.monthlyCost
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VacationTest {
    private val tz = TimeZone.of("America/Guatemala")
    private fun emp(hire: LocalDate?, salary: Double = 4500.0, type: String = "Quincenal", igss: Boolean = false) = Employee(
        id = "e1", name = "Wendy Martinez", baseSalary = salary, paymentType = type, igssAffiliated = igss,
        hireDate = hire?.let { hireDateMillis(it) } ?: 0L
    )

    @Test fun fechaDeLaFichaNoSeCorreUnDia() {
        // Wendy en la ficha: 1 oct 2023 guardado por el DatePicker como medianoche UTC.
        val e = emp(null).copy(hireDate = 1696118400000L)
        assertEquals(LocalDate(2023, 10, 1), e.hireLocalDate(tz))
    }

    @Test fun sinFechaOMenosDeUnAnoNoTocan() {
        val today = LocalDate(2026, 11, 14)
        assertNull(emp(null).lastCompletedVacationYear(today, tz))
        assertNull(emp(LocalDate(2026, 1, 10)).lastCompletedVacationYear(today, tz))
        assertEquals(LocalDate(2027, 1, 10), emp(LocalDate(2026, 1, 10)).nextVacationDue(today, tz))
    }

    @Test fun ultimoAnoCumplido() {
        val y = emp(LocalDate(2023, 11, 14)).lastCompletedVacationYear(LocalDate(2026, 11, 14), tz)!!
        assertEquals(3, y.number)
        assertEquals(LocalDate(2025, 11, 14), y.start)
        assertEquals(LocalDate(2026, 11, 14), y.dueFrom)
        assertEquals("vacaciones_3", vacationRecordId(y))
        // Un día antes del aniversario todavía es el año 2.
        assertEquals(2, emp(LocalDate(2023, 11, 14)).lastCompletedVacationYear(LocalDate(2026, 11, 13), tz)!!.number)
    }

    @Test fun pagadasConIgssYCuenta() {
        val e = emp(LocalDate(2024, 5, 1), igss = true)
        val y = e.lastCompletedVacationYear(LocalDate(2026, 11, 14), tz)!!
        val r = vacationRecord(e, y, 15.0, 1700.0, 1L, TREASURY_CASH_GENERAL, false, tz)
        assertEquals(1700.0, r.vacationPay)
        assertEquals(82.11, r.igssEmployee)
        assertEquals(1617.89, r.totalNet)
        assertEquals(TREASURY_CASH_GENERAL, r.paidFromAccountId)
        assertEquals(PayrollStatus.PAID, r.status)
    }

    @Test fun gozadasNoMuevenDinero() {
        val e = emp(LocalDate(2024, 5, 1))
        val y = e.lastCompletedVacationYear(LocalDate(2026, 11, 14), tz)!!
        val r = vacationRecord(e, y, 15.0, 0.0, 1L, TREASURY_CASH_GENERAL, false, tz)
        assertEquals(0.0, r.totalNet)
        assertEquals("", r.paidFromAccountId)
    }

    @Test fun yaPagadasAntesNoSacanDineroOtraVez() {
        val e = emp(LocalDate(2024, 5, 1))
        val y = e.lastCompletedVacationYear(LocalDate(2026, 11, 14), tz)!!
        val june = LocalDate(2026, 6, 15).atStartOfDayIn(tz).toEpochMilliseconds()
        val r = vacationRecord(e, y, 15.0, 2250.0, june, "", false, tz, alreadyPaid = true)
        assertEquals(2250.0, r.vacationPay)
        assertEquals("", r.paidFromAccountId)
        assertEquals(june, r.paymentDate)
        assertEquals("vacaciones_2", r.id)
    }

    @Test fun vacacionesSeSumanEncimaDelSalarioAMedioMes() {
        val e = emp(LocalDate(2024, 5, 1))
        val q1 = PayrollRecord(id = "planilla_2026-11-Q1_e1", baseSalary = 2250.0, totalGross = 2250.0, status = PayrollStatus.PAID)
        val vac = PayrollRecord(id = "vacaciones_2", vacationPay = 1700.0, totalGross = 1700.0, status = PayrollStatus.PAID)
        // Antes: max(3950, 4500) = 4500 y las vacaciones no se veían.
        assertEquals(6200.0, e.monthlyCost(listOf(q1, vac)))
        val q2 = q1.copy(id = "planilla_2026-11-Q2_e1")
        assertEquals(6200.0, e.monthlyCost(listOf(q1, q2, vac)))
    }
}
