package com.bakery.erp.presentation.transfers

import com.bakery.erp.model.StockTransfer
import com.bakery.erp.model.tripTitle
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** Inicio del día de hoy + [plusDays], en millis (zona del equipo). */
internal fun startOfDayMillis(plusDays: Int = 0): Long {
    val tz = TimeZone.currentSystemDefault()
    val day = Clock.System.now().toLocalDateTime(tz).date.plus(plusDays, DateTimeUnit.DAY)
    return LocalDateTime(day, LocalTime(0, 0, 0)).toInstant(tz).toEpochMilliseconds()
}

private val SHORT_WEEKDAYS = listOf("lun", "mar", "mié", "jue", "vie", "sáb", "dom")

/** Cuántos días se puede pedir por adelantado: hoy y los 6 siguientes (toda la semana). */
internal const val REQUEST_DAYS_AHEAD = 7

/** "Hoy", "Mañana" o "Sáb 22": la pastilla del día en el form de solicitud. */
internal fun requestDayChipLabel(plusDays: Int): String = when (plusDays) {
    0 -> "Hoy"
    1 -> "Mañana"
    else -> {
        val tz = TimeZone.currentSystemDefault()
        val day = Clock.System.now().toLocalDateTime(tz).date.plus(plusDays, DateTimeUnit.DAY)
        SHORT_WEEKDAYS[day.dayOfWeek.ordinal].replaceFirstChar { it.uppercase() } + " " + day.dayOfMonth
    }
}

/** "hoy", "mañana", "ayer" o "sáb 22/11". */
internal fun forDateLabel(millis: Long): String {
    val tz = TimeZone.currentSystemDefault()
    val today = Clock.System.now().toLocalDateTime(tz).date
    val day = Instant.fromEpochMilliseconds(millis).toLocalDateTime(tz).date
    return when (day) {
        today -> "hoy"
        today.plus(1, DateTimeUnit.DAY) -> "mañana"
        today.plus(-1, DateTimeUnit.DAY) -> "ayer"
        else -> "${SHORT_WEEKDAYS[day.dayOfWeek.ordinal]} ${day.dayOfMonth.toString().padStart(2, '0')}/${day.monthNumber.toString().padStart(2, '0')}"
    }
}

/** "Para mañana · 1er viaje". Vacío si el traslado no va en el reparto. */
internal fun StockTransfer.deliveryLabel(): String =
    if (!ridesDelivery) "" else "Para ${forDateLabel(forDate)} · ${tripTitle(trip)}"
