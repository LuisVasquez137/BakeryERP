package com.bakery.erp.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlin.math.round

/**
 * Datos de planilla de la EMPRESA (`companies/{c}/payrollSettings/main`). Cada panadería pone los
 * suyos: nada de esto es de una empresa en particular.
 *
 * - [minimumWage]: salario mínimo mensual SIN bonificación incentivo. Es lo que va en el recibo
 *   como "Salario" cuando la ficha no dice otra cosa, y la base de "lo que dice la ley".
 * - [incentiveBonus]: bonificación incentivo (Decreto 37-2001), Q250 al mes.
 * - [aguinaldoAgreed] / [bono14Agreed]: lo que la empresa paga por un año completo. 0 = lo de ley
 *   (un salario ordinario).
 */
data class PayrollSettings(
    val minimumWage: Double = 0.0,
    val incentiveBonus: Double = 250.0,
    val aguinaldoAgreed: Double = 0.0,
    val bono14Agreed: Double = 0.0,
    val updatedAt: Long = 0L
) {
    fun agreedFor(kind: BenefitKind): Double = when (kind) {
        BenefitKind.AGUINALDO -> aguinaldoAgreed
        BenefitKind.BONO14 -> bono14Agreed
    }
}

/**
 * Aguinaldo (Decreto 76-78): período 1 dic – 30 nov, se paga en diciembre.
 * Bono 14 (Decreto 42-92): período 1 jul – 30 jun, se paga en julio.
 * Los dos: un salario ordinario por año completo, proporcional si no lo completó, sin IGSS ni ISR.
 */
enum class BenefitKind(val label: String, val startMonth: Int, val payMonth: Int, val idPrefix: String) {
    AGUINALDO("Aguinaldo", 12, 12, "aguinaldo_"),
    BONO14("Bono 14", 7, 7, "bono14_");
}

/** [year] = el año en que se paga (aguinaldo 2026 = 1 dic 2025 – 30 nov 2026). */
data class BenefitPeriod(val kind: BenefitKind, val year: Int, val start: LocalDate, val end: LocalDate) {
    val days: Int get() = start.daysUntil(end) + 1
    val recordId: String get() = "${kind.idPrefix}$year"
}

/**
 * El período que toca: el que se paga este año si todavía no pasó su mes de pago; si ya pasó, el
 * siguiente (agosto en adelante el Bono 14 ya es el del año que viene).
 */
fun benefitPeriod(kind: BenefitKind, today: LocalDate): BenefitPeriod {
    val year = if (today.monthNumber <= kind.payMonth) today.year else today.year + 1
    return when (kind) {
        BenefitKind.AGUINALDO -> BenefitPeriod(kind, year, LocalDate(year - 1, 12, 1), LocalDate(year, 11, 30))
        BenefitKind.BONO14 -> BenefitPeriod(kind, year, LocalDate(year - 1, 7, 1), LocalDate(year, 6, 30))
    }
}

fun isBenefitRecord(r: PayrollRecord): Boolean = BenefitKind.entries.any { r.id.startsWith(it.idPrefix) }

private fun money(v: Double) = round(v * 100) / 100

/** El salario del recibo: lo de la ficha, si no el mínimo de la empresa, si no salario − bonificación. */
fun Employee.ordinarySalary(settings: PayrollSettings?): Double {
    if (receiptSalary > 0.0) return receiptSalary
    val monthly = if (PayFrequency.of(paymentType) == PayFrequency.DAILY) baseSalary * 30 else baseSalary
    val min = settings?.minimumWage ?: 0.0
    if (min > 0.0) return minOf(min, monthly)
    return (monthly - incentiveBonusOr(settings)).coerceAtLeast(0.0)
}

fun Employee.incentiveBonusOr(settings: PayrollSettings?): Double =
    if (receiptSalary > 0.0) incentiveBonus else settings?.incentiveBonus ?: 0.0

/** Lo que va como horas extra en el segundo recibo: el resto del salario de la ficha. */
fun Employee.receiptOvertime(settings: PayrollSettings?): Double {
    val monthly = if (PayFrequency.of(paymentType) == PayFrequency.DAILY) baseSalary * 30 else baseSalary
    return money((monthly - ordinarySalary(settings) - incentiveBonusOr(settings)).coerceAtLeast(0.0))
}

/** Lo acordado por un año completo: el de la persona, el de la empresa o, si no hay, la ley. */
fun Employee.agreedBenefit(kind: BenefitKind, settings: PayrollSettings?): Double {
    if (!receivesBenefits) return 0.0
    val own = when (kind) {
        BenefitKind.AGUINALDO -> aguinaldoAgreed
        BenefitKind.BONO14 -> bono14Agreed
    }
    return own.takeIf { it > 0.0 } ?: settings?.agreedFor(kind)?.takeIf { it > 0.0 } ?: ordinarySalary(settings)
}

/** Fracción del período trabajada (1.0 = completo). Sin fecha de ingreso se toma completo. */
fun Employee.benefitFraction(period: BenefitPeriod, tz: TimeZone): Double {
    val hire = hireLocalDate(tz) ?: return 1.0
    if (hire <= period.start) return 1.0
    if (hire > period.end) return 0.0
    return (hire.daysUntil(period.end) + 1).toDouble() / period.days
}

data class BenefitLine(
    val employee: Employee,
    val fraction: Double,
    /** Lo que se le paga (acordado × fracción); el dueño lo puede corregir. */
    val amount: Double,
    /** Lo que diría la ley: salario ordinario × fracción. */
    val legal: Double,
    val byTransfer: Boolean = employee.bankAccount.isNotBlank(),
    val included: Boolean = true
) {
    val gap: Double get() = money(legal - amount)
}

fun benefitLines(
    kind: BenefitKind, period: BenefitPeriod, employees: List<Employee>,
    settings: PayrollSettings?, tz: TimeZone
): List<BenefitLine> = employees
    .filter { it.active && it.status != EmployeeStatus.FIRED && it.status != EmployeeStatus.RESIGNED }
    .filter { it.receivesBenefits && it.baseSalary > 0.0 }
    .mapNotNull { e ->
        val f = e.benefitFraction(period, tz).takeIf { it > 0.0 } ?: return@mapNotNull null
        BenefitLine(
            employee = e, fraction = f,
            amount = money(e.agreedBenefit(kind, settings) * f),
            legal = money(e.ordinarySalary(settings) * f)
        )
    }
    .sortedBy { it.employee.name.lowercase() }

/** Sin IGSS ni ISR: neto = bruto. Va en `bonuses` para que la ficha lo muestre como ingreso. */
fun BenefitLine.toRecord(period: BenefitPeriod, paidAt: Long, accountId: String, tz: TimeZone): PayrollRecord =
    PayrollRecord(
        id = period.recordId,
        employeeId = employee.id,
        employeeName = employee.name,
        periodStart = period.start.atStartOfDayIn(tz).toEpochMilliseconds(),
        periodEnd = period.end.atStartOfDayIn(tz).toEpochMilliseconds(),
        bonuses = amount,
        totalGross = amount,
        totalNet = amount,
        paymentDate = paidAt,
        paymentMethod = if (byTransfer) "Transferencia" else "Efectivo",
        status = PayrollStatus.PAID,
        notes = "${period.kind.label} ${period.year}" +
            (if (fraction < 0.9999) " (proporcional ${round(fraction * 1000) / 10} %)" else ""),
        paidFromAccountId = accountId
    )
