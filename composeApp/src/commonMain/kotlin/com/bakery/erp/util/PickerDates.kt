package com.bakery.erp.util

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * El `DatePicker` de Material trabaja en UTC: devuelve la medianoche UTC del día tocado y espera
 * lo mismo en `initialSelectedDateMillis`. Guardarlo tal cual dejaba la compra a las 18:00 del
 * día ANTERIOR en Guatemala (UTC−6): el gas del 3 de noviembre salía el 2 en la tesorería, y una
 * factura del 1 de mes caía en el mes anterior.
 *
 * Estas dos funciones traducen entre el día del picker y un instante real del día local.
 */

/** Día tocado en el picker → ese día en la zona local: ahora si es hoy, mediodía si es otro día. */
fun pickerDayToLocalMillis(
    pickerUtcMillis: Long,
    tz: TimeZone = TimeZone.currentSystemDefault(),
    nowMillis: Long = Clock.System.now().toEpochMilliseconds()
): Long {
    val day = Instant.fromEpochMilliseconds(pickerUtcMillis).toLocalDateTime(TimeZone.UTC).date
    val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(tz).date
    if (day == today) return nowMillis
    return LocalDateTime(day, LocalTime(12, 0)).toInstant(tz).toEpochMilliseconds()
}

/** Instante guardado → lo que el picker necesita para marcar ese día local como elegido. */
fun localMillisToPickerDay(millis: Long, tz: TimeZone = TimeZone.currentSystemDefault()): Long =
    calendarDayOf(millis, tz).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()

/**
 * El día de calendario de una fecha guardada. Las de medianoche UTC exacta son días del picker
 * (vencimientos, y compras viejas anteriores a [pickerDayToLocalMillis]): su día es el UTC. Las
 * demás son instantes reales y su día es el local.
 */
fun calendarDayOf(millis: Long, tz: TimeZone = TimeZone.currentSystemDefault()): LocalDate =
    Instant.fromEpochMilliseconds(millis)
        .toLocalDateTime(if (millis % 86_400_000L == 0L) TimeZone.UTC else tz).date

/**
 * Para leer fechas viejas: una de medianoche UTC exacta (guardada desde el picker antes de
 * [pickerDayToLocalMillis]) pasa al mediodía local de ese día. Las demás quedan igual.
 */
fun pickerDayAsLocalInstant(millis: Long, tz: TimeZone = TimeZone.currentSystemDefault()): Long =
    if (millis == 0L || millis % 86_400_000L != 0L) millis
    else LocalDateTime(calendarDayOf(millis, tz), LocalTime(12, 0)).toInstant(tz).toEpochMilliseconds()
