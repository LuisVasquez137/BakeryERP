package com.bakery.erp.model

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.round

/**
 * Cada cuánto cobra un colaborador. Sale del "Tipo de pago" de su ficha ([Employee.paymentType]),
 * que ya existía como texto: "Quincenal", "Mensual", "Semanal", "Jornal". Jornal se paga por
 * semana; vacío se toma como mensual.
 */
enum class PayFrequency(val label: String) {
    MONTHLY("Mensual"), BIWEEKLY("Quincenal"), WEEKLY("Semanal"),
    /**
     * Jornal: el salario de la ficha es lo de UN día (pachera Q275). El costo del mes es días
     * marcados en el kiosko × eso (12 nov 2026). No entra a las corridas de planilla: se le paga
     * por los días que vino.
     */
    DAILY("Por día");

    companion object {
        fun of(paymentType: String): PayFrequency = when (paymentType.trim().lowercase()) {
            "quincenal" -> BIWEEKLY
            "semanal" -> WEEKLY
            "jornal", "por día", "por dia" -> DAILY
            else -> MONTHLY
        }
    }
}

/**
 * Un pago de planilla: la 1ª quincena, la 2ª quincena con los mensuales, o una semana.
 * [key] va en el id de la planilla de cada colaborador ([payrollRunRecordId]): pagar dos veces la
 * misma quincena (doble toque, dos teléfonos) reescribe el mismo documento.
 */
data class PayrollRun(
    val key: String,
    val label: String,
    val start: LocalDate,
    /** Último día, inclusive. */
    val end: LocalDate,
    /** Quiénes cobran en este pago. */
    val frequencies: Set<PayFrequency>
)

/**
 * Lleva también al colaborador: el descuento de su crédito usa este id en `creditMovements`, que es
 * una colección de toda la empresa.
 */
fun payrollRunRecordId(run: PayrollRun, employeeId: String): String = "planilla_${run.key}_$employeeId"

private val MONTH_SHORT = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

private fun LocalDate.short() = "$dayOfMonth ${MONTH_SHORT[monthNumber - 1]}"

private fun lastDayOf(year: Int, month: Int): LocalDate =
    LocalDate(year, month, 1).plus(DatePeriod(months = 1)).minus(DatePeriod(days = 1))

/**
 * Los pagos de un mes: las dos quincenas (la segunda lleva también a los mensuales) y las semanas
 * de lunes a domingo que TERMINAN en el mes (así cada semana es de un solo mes).
 */
fun payrollRunsFor(year: Int, month: Int): List<PayrollRun> {
    val first = LocalDate(year, month, 1)
    val last = lastDayOf(year, month)
    val ym = "$year-${month.toString().padStart(2, '0')}"
    val runs = mutableListOf(
        PayrollRun("$ym-Q1", "Quincena ${first.short()} – ${LocalDate(year, month, 15).short()}",
            first, LocalDate(year, month, 15), setOf(PayFrequency.BIWEEKLY)),
        PayrollRun("$ym-Q2", "Quincena ${LocalDate(year, month, 16).short()} – ${last.short()} y mensuales",
            LocalDate(year, month, 16), last, setOf(PayFrequency.BIWEEKLY, PayFrequency.MONTHLY))
    )
    var sunday = first
    while (sunday.dayOfWeek != DayOfWeek.SUNDAY) sunday = sunday.plus(DatePeriod(days = 1))
    while (sunday <= last) {
        val monday = sunday.minus(DatePeriod(days = 6))
        runs += PayrollRun("S${sunday}", "Semana ${monday.short()} – ${sunday.short()}", monday, sunday, setOf(PayFrequency.WEEKLY))
        sunday = sunday.plus(DatePeriod(days = 7))
    }
    return runs.sortedWith(compareBy<PayrollRun> { it.end }.thenBy { it.key })
}

/** IGSS de Guatemala: lo que se le descuenta al colaborador y lo que paga el patrono. */
const val IGSS_EMPLOYEE_RATE = 0.0483
const val IGSS_EMPLOYER_RATE = 0.1267

private fun money(v: Double) = round(v * 100) / 100

/**
 * Lo que le toca a un colaborador en [run], antes de que el dueño corrija algo. El salario de la
 * ficha es mensual: la quincena es la mitad y la semana 12/52 del mes.
 */
fun ordinaryPayFor(employee: Employee, run: PayrollRun): Double {
    val f = PayFrequency.of(employee.paymentType)
    if (f !in run.frequencies) return 0.0
    // En la 2ª quincena, el mensual cobra el mes entero y el quincenal la mitad.
    return money(when (f) {
        PayFrequency.MONTHLY -> employee.baseSalary
        PayFrequency.BIWEEKLY -> employee.baseSalary / 2
        PayFrequency.WEEKLY -> employee.baseSalary * 12 / 52
        PayFrequency.DAILY -> 0.0
    })
}

/** Una fila de la planilla con lo que el dueño puede corregir. */
data class PayrollLine(
    val employee: Employee,
    val ordinary: Double,
    /** Horas extra y otros ingresos del periodo (llevan IGSS). */
    val extras: Double = 0.0,
    val igssAffiliated: Boolean = employee.igssAffiliated,
    /** Créditos y adelantos que se descuentan (baja su cuenta de crédito al pagar). */
    val credits: Double = 0.0,
    val byTransfer: Boolean = employee.bankAccount.isNotBlank(),
    val included: Boolean = true
) {
    val gross: Double get() = money(ordinary + extras)
    val igssEmployee: Double get() = if (igssAffiliated) money(gross * IGSS_EMPLOYEE_RATE) else 0.0
    val igssEmployer: Double get() = if (igssAffiliated) money(gross * IGSS_EMPLOYER_RATE) else 0.0
    val net: Double get() = money(gross - igssEmployee - credits)

    fun toRecord(run: PayrollRun, tz: TimeZone, paidAt: Long, accountId: String): PayrollRecord = PayrollRecord(
        id = payrollRunRecordId(run, employee.id),
        employeeId = employee.id,
        employeeName = employee.name,
        periodStart = (if (PayFrequency.of(employee.paymentType) == PayFrequency.MONTHLY)
            LocalDate(run.end.year, run.end.monthNumber, 1) else run.start).atStartOfDayIn(tz).toEpochMilliseconds(),
        periodEnd = run.end.atStartOfDayIn(tz).toEpochMilliseconds(),
        baseSalary = ordinary,
        overtimePay = extras,
        advances = credits,
        igssEmployee = igssEmployee,
        igssEmployer = igssEmployer,
        totalGross = gross,
        totalNet = net,
        paymentDate = paidAt,
        paymentMethod = if (byTransfer) "Transferencia" else "Efectivo",
        status = PayrollStatus.PAID,
        notes = run.label,
        paidFromAccountId = accountId
    )
}

/**
 * Las filas de [run]: quienes trabajan y cobran en ese pago. [creditBalances] es lo que debe cada
 * uno en su cuenta de crédito; se propone descontarlo entero, sin dejar el neto negativo.
 */
fun payrollLines(
    run: PayrollRun,
    employees: List<Employee>,
    creditBalances: Map<String, Double>
): List<PayrollLine> = employees
    .filter { it.active && it.status != EmployeeStatus.FIRED && it.status != EmployeeStatus.RESIGNED }
    .mapNotNull { e ->
        val ordinary = ordinaryPayFor(e, run).takeIf { it > 0.0 } ?: return@mapNotNull null
        val line = PayrollLine(e, ordinary)
        val debt = (creditBalances[e.id] ?: 0.0).coerceAtLeast(0.0)
        line.copy(credits = money(minOf(debt, (line.gross - line.igssEmployee).coerceAtLeast(0.0))))
    }
    .sortedBy { it.employee.name.lowercase() }
