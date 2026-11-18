package com.bakery.erp.presentation.reports.productcost

import com.bakery.erp.domain.AttendanceRepository
import com.bakery.erp.domain.workedDaysOf
import com.bakery.erp.model.Employee
import com.bakery.erp.model.PayFrequency
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.TimeZone

/**
 * Llena [Employee.workedDays] de quienes cobran por día con lo que marcaron en el kiosko en
 * [period] ("YYYY-MM"). Los demás pasan igual. Si no se puede leer la asistencia (sin permiso o
 * sin red), quedan en 0 días y el reporte avisa que su sueldo no entró.
 */
suspend fun List<Employee>.withWorkedDays(
    attendance: AttendanceRepository,
    companyId: String,
    period: String
): List<Employee> = coroutineScope {
    val year = period.substring(0, 4).toInt()
    val month = period.substring(5, 7).toInt()
    val tz = TimeZone.currentSystemDefault()
    map { e ->
        async {
            if (PayFrequency.of(e.paymentType) != PayFrequency.DAILY) e
            else {
                val records = runCatching { attendance.getAttendance(companyId, e.id, month, year) }.getOrElse { emptyList() }
                e.copy(workedDays = workedDaysOf(records, tz))
            }
        }
    }.awaitAll()
}
