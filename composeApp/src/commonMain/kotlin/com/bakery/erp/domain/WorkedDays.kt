package com.bakery.erp.domain

import com.bakery.erp.model.AttendanceRecord
import com.bakery.erp.model.AttendanceType
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Días trabajados según las marcas: un día con marca de presente cuenta 1, medio día 0.5. Dos
 * marcas el mismo día (turno mixto) siguen siendo un día. Ausencias, vacaciones y demás, 0.
 */
fun workedDaysOf(records: List<AttendanceRecord>, tz: TimeZone): Double =
    records.groupBy { Instant.fromEpochMilliseconds(it.date).toLocalDateTime(tz).date }
        .values.sumOf { day ->
            day.maxOf {
                when (it.type) {
                    AttendanceType.PRESENT -> 1.0
                    AttendanceType.HALF_DAY -> 0.5
                    else -> 0.0
                }
            }
        }
