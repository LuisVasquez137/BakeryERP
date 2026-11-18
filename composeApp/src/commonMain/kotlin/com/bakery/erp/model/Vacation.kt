package com.bakery.erp.model

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.round
import kotlin.time.Instant

/**
 * Vacaciones (Guatemala, Código de Trabajo art. 130): 15 días hábiles por cada año cumplido.
 * Se cuentan por **año de servicio** desde la fecha de ingreso, no por año calendario.
 *
 * Cada año se cierra con UNA planilla de id fijo [vacationRecordId] en la nómina del colaborador:
 * pagada (dinero, sale de una cuenta) o gozada (descansó; su salario siguió en la planilla
 * normal, el registro solo marca el año como resuelto). Id fijo = un doble toque reescribe el
 * mismo documento, y el año pendiente se sabe leyendo un solo doc.
 */
const val VACATION_DAYS_PER_YEAR = 15.0

/** [number] = 1 para el primer año. Le tocan desde [dueFrom] (el aniversario). */
data class VacationYear(val number: Int, val start: LocalDate, val dueFrom: LocalDate)

fun vacationRecordId(year: VacationYear): String = "vacaciones_${year.number}"

fun isVacationRecord(r: PayrollRecord): Boolean = r.id.startsWith("vacaciones_")

/**
 * La ficha guarda las fechas como medianoche **UTC** (DatePicker de Material y
 * `formatEmployeeDate`). Leerla en hora de Guatemala la corría un día atrás. [tz] no se usa a
 * propósito; se deja para que los llamadores no cambien.
 */
@Suppress("UNUSED_PARAMETER")
fun Employee.hireLocalDate(tz: TimeZone): LocalDate? =
    hireDate.takeIf { it > 0L }?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date }

/** Mismo formato que la ficha: medianoche UTC. */
fun hireDateMillis(date: LocalDate): Long = date.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()

/** El último año de servicio ya cumplido (el que hay que resolver); null si no lleva un año. */
fun Employee.lastCompletedVacationYear(today: LocalDate, tz: TimeZone): VacationYear? {
    val hire = hireLocalDate(tz) ?: return null
    var n = 0
    while (hire.plus(DatePeriod(years = n + 1)) <= today) n++
    if (n == 0) return null
    return VacationYear(n, hire.plus(DatePeriod(years = n - 1)), hire.plus(DatePeriod(years = n)))
}

/** Cuándo cumple el próximo año (le tocan las siguientes vacaciones). */
fun Employee.nextVacationDue(today: LocalDate, tz: TimeZone): LocalDate? {
    val hire = hireLocalDate(tz) ?: return null
    var d = hire.plus(DatePeriod(years = 1))
    while (d <= today) d = d.plus(DatePeriod(years = 1))
    return d
}

/** Salario de un día: mensual ÷ 30; el jornal ya es lo de un día. */
fun Employee.dailySalary(): Double =
    if (PayFrequency.of(paymentType) == PayFrequency.DAILY) baseSalary else baseSalary / 30.0

private fun money(v: Double) = round(v * 100) / 100

/**
 * La planilla que cierra [year]. [amount] > 0 = se le pagan (no descansa); 0 = las gozó.
 * Lleva IGSS si está afiliado: las vacaciones son salario.
 * [alreadyPaid] = se pagaron antes de anotarlas (p. ej. en junio, fuera del sistema): queda el
 * monto y la fecha [paidAt] para el costo de ese mes, pero sin cuenta, así la tesorería no saca
 * el dinero otra vez.
 */
fun vacationRecord(
    employee: Employee, year: VacationYear, days: Double, amount: Double,
    paidAt: Long, accountId: String, byTransfer: Boolean, tz: TimeZone,
    alreadyPaid: Boolean = false
): PayrollRecord {
    val gross = money(amount.coerceAtLeast(0.0))
    val igss = if (employee.igssAffiliated) money(gross * IGSS_EMPLOYEE_RATE) else 0.0
    val employer = if (employee.igssAffiliated) money(gross * IGSS_EMPLOYER_RATE) else 0.0
    val paid = gross > 0.0
    return PayrollRecord(
        id = vacationRecordId(year),
        employeeId = employee.id,
        employeeName = employee.name,
        periodStart = year.start.atStartOfDayIn(tz).toEpochMilliseconds(),
        periodEnd = year.dueFrom.minus(DatePeriod(days = 1)).atStartOfDayIn(tz).toEpochMilliseconds(),
        vacationDays = days,
        vacationPay = gross,
        igssEmployee = igss,
        igssEmployer = employer,
        totalGross = gross,
        totalNet = money(gross - igss),
        paymentDate = paidAt,
        paymentMethod = if (!paid) "" else if (byTransfer) "Transferencia" else "Efectivo",
        status = PayrollStatus.PAID,
        notes = (if (paid) "Vacaciones pagadas sin descansar" else "Vacaciones gozadas") +
            " · año ${year.number} (${days.fmtDays()} días)" +
            (if (paid && alreadyPaid) " · ya pagadas antes, anotadas después" else ""),
        paidFromAccountId = if (paid && !alreadyPaid) accountId else ""
    )
}

private fun Double.fmtDays(): String = if (this % 1.0 == 0.0) toLong().toString() else toString()
