package com.bakery.erp.model

import com.bakery.erp.domain.monthlyCost
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class BenefitsTest {
    private val tz = TimeZone.of("America/Guatemala")
    private val settings = PayrollSettings(minimumWage = 3816.90, incentiveBonus = 250.0, aguinaldoAgreed = 1800.0, bono14Agreed = 1800.0)

    // Oscar: Q4,800 = salario 3,816.90 + bonificación 250 + horas extra 733.10 (recibos de oct 2026).
    private fun oscar(hire: LocalDate? = LocalDate(2020, 3, 1)) = Employee(
        id = "o", name = "Oscar", baseSalary = 4800.0, paymentType = "Quincenal",
        hireDate = hire?.let { hireDateMillis(it) } ?: 0L, payrollSettings = settings
    )

    @Test fun periodos() {
        val a = benefitPeriod(BenefitKind.AGUINALDO, LocalDate(2026, 11, 16))
        assertEquals(LocalDate(2025, 12, 1), a.start); assertEquals(LocalDate(2026, 11, 30), a.end)
        assertEquals("aguinaldo_2026", a.recordId)
        // En diciembre todavía es el de este año (se está pagando).
        assertEquals(2026, benefitPeriod(BenefitKind.AGUINALDO, LocalDate(2026, 12, 20)).year)
        // Bono 14: hasta julio el que se paga este año; desde agosto, el del año siguiente.
        assertEquals(2026, benefitPeriod(BenefitKind.BONO14, LocalDate(2026, 7, 10)).year)
        val b = benefitPeriod(BenefitKind.BONO14, LocalDate(2026, 11, 16))
        assertEquals(LocalDate(2026, 7, 1), b.start); assertEquals(LocalDate(2027, 6, 30), b.end)
    }

    @Test fun desgloseDelRecibo() {
        val o = oscar()
        assertEquals(3816.90, o.ordinarySalary(settings))
        assertEquals(733.10, o.receiptOvertime(settings))
        // La ficha manda sobre la empresa.
        val own = o.copy(receiptSalary = 4000.0, incentiveBonus = 250.0)
        assertEquals(4000.0, own.ordinarySalary(settings))
        assertEquals(550.0, own.receiptOvertime(settings))
    }

    @Test fun acordadoContraLey() {
        val period = benefitPeriod(BenefitKind.AGUINALDO, LocalDate(2026, 11, 16))
        val line = benefitLines(BenefitKind.AGUINALDO, period, listOf(oscar()), settings, tz).single()
        assertEquals(1800.0, line.amount)
        assertEquals(3816.90, line.legal)
        assertEquals(2016.90, line.gap)
        // Acuerdo propio de una persona.
        val special = oscar().copy(aguinaldoAgreed = 2500.0)
        assertEquals(2500.0, benefitLines(BenefitKind.AGUINALDO, period, listOf(special), settings, tz).single().amount)
    }

    @Test fun proporcionalYPacheras() {
        val period = benefitPeriod(BenefitKind.AGUINALDO, LocalDate(2026, 11, 16))
        // Entró el 1 jun 2026: 183 de 365 días.
        val l = benefitLines(BenefitKind.AGUINALDO, period, listOf(oscar(LocalDate(2026, 6, 1))), settings, tz).single()
        assertEquals(902.47, l.amount)
        val pachera = oscar().copy(id = "p", receivesBenefits = false)
        assertEquals(0, benefitLines(BenefitKind.AGUINALDO, period, listOf(pachera), settings, tz).size)
    }

    @Test fun costoDelMesApartaYElPagoNoSumaOtraVez() {
        val o = oscar()
        val q = PayrollRecord(id = "planilla_2026-12-Q1_o", totalGross = 2400.0, status = PayrollStatus.PAID)
        // 4,800 + (1,800 + 1,800) / 12 = 5,100
        assertEquals(5100.0, o.monthlyCost(listOf(q, q.copy(id = "planilla_2026-12-Q2_o"))))
        val agu = PayrollRecord(id = "aguinaldo_2026", bonuses = 1800.0, totalGross = 1800.0, status = PayrollStatus.PAID)
        assertEquals(5100.0, o.monthlyCost(listOf(q, q.copy(id = "planilla_2026-12-Q2_o"), agu)))
        assertEquals(4800.0, o.copy(receivesBenefits = false).monthlyCost(listOf(q, q.copy(id = "x"))))
    }
}
