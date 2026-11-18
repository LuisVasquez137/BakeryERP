package com.bakery.erp.model

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/**
 * Pachería de Bombero: los paches no salen en el pedido diario. Cada sucursal hace UNA hoja por
 * semana (el sábado anterior) con lo que quiere el jueves y el sábado; por dentro son dos
 * pedidos de área `PACHERIA`, uno por día, que la planta junta en el lote de ese día.
 *
 * Lógica pura (sin Firestore) para que el calendario y el cierre se prueben solos
 * (`PacheriaTest`). Ver `arquitectura/produccion.md`, "Pachería".
 */
data class PacheriaSchedule(
    /** Días que se reparten paches (lunes = 1 … domingo = 7). */
    val deliveryWeekdays: List<Int> = listOf(4, 6),
    /**
     * Hasta cuántos días antes la sucursal puede cambiar su pedido, ese día incluido: con 2, el
     * del jueves se cambia hasta el martes y el del sábado hasta el jueves. Después solo la planta.
     */
    val branchCutoffDays: Int = 2,
    /**
     * A qué hora empiezan la víspera, por día de entrega (minutos desde medianoche): el del jueves
     * entra el miércoles 5:00 p. m. y el del sábado el viernes 4:00 p. m.
     */
    val startMinutesByWeekday: Map<Int, Int> = mapOf(4 to 17 * 60, 6 to 16 * 60)
) {
    val sortedWeekdays: List<Int> get() = deliveryWeekdays.distinct().filter { it in 1..7 }.sorted()

    /** El lunes de la semana de [date]. */
    fun mondayOf(date: LocalDate): LocalDate = date.minus(DatePeriod(days = date.dayOfWeek.isoNumber() - 1))

    /** Los días de reparto de la semana que empieza en [monday]. */
    fun deliveryDatesOfWeek(monday: LocalDate): List<LocalDate> =
        sortedWeekdays.map { monday.plus(DatePeriod(days = it - 1)) }

    /**
     * La semana que se pide por defecto: la del próximo día de reparto DESPUÉS de hoy. El sábado
     * (día en que piden) cae en la semana siguiente, que es justo la que se está pidiendo.
     */
    fun defaultWeekMonday(today: LocalDate): LocalDate {
        if (sortedWeekdays.isEmpty()) return mondayOf(today)
        var d = today.plus(DatePeriod(days = 1))
        while (d.dayOfWeek.isoNumber() !in sortedWeekdays) d = d.plus(DatePeriod(days = 1))
        return mondayOf(d)
    }

    /** Último día en que la sucursal puede cambiar el pedido de [delivery] (incluido). */
    fun branchLastDay(delivery: LocalDate): LocalDate = delivery.minus(DatePeriod(days = branchCutoffDays.coerceAtLeast(0)))

    fun branchCanEdit(today: LocalDate, delivery: LocalDate): Boolean = today <= branchLastDay(delivery)

    /** Cuándo empiezan a hacerlo: la víspera a la hora del día. Null si no hay hora puesta. */
    fun startMillis(delivery: LocalDate, timeZone: TimeZone): Long? {
        val minutes = startMinutesByWeekday[delivery.dayOfWeek.isoNumber()] ?: return null
        val eve = delivery.minus(DatePeriod(days = 1)).atStartOfDayIn(timeZone).toEpochMilliseconds()
        return eve + minutes * 60_000L
    }
}

/**
 * El "turno" de los lotes de paches. No es un turno configurado de la planta (los paches no tienen
 * turnos): es una etiqueta fija para que Despacho, que empaca turno por turno, tenga dónde
 * mostrarlos aparte del pan. Sus notas de despacho la heredan del lote.
 */
const val PACHERIA_SHIFT_ID = "pacheria"
const val PACHERIA_SHIFT_NAME = "Pachería"

/** Nota de despacho de paches (sale de un lote de la pachería). */
val DispatchNote.isPacheria: Boolean get() = shiftId == PACHERIA_SHIFT_ID

/** 1 = lunes … 7 = domingo, sin depender de `isoDayNumber` (cambia de lugar entre versiones). */
fun DayOfWeek.isoNumber(): Int = ordinal + 1

/** "2026-11-12": la parte del id que dice el día. */
private fun LocalDate.idPart(): String =
    "$year-${monthNumber.toString().padStart(2, '0')}-${dayOfMonth.toString().padStart(2, '0')}"

/**
 * Un pedido de paches por sucursal y día, con id fijo: guardar dos veces (doble toque, dos
 * teléfonos) escribe el mismo documento en vez de duplicar el pedido.
 */
fun pacheriaOrderId(sellingBranchId: String, delivery: LocalDate): String = "pache_${sellingBranchId}_${delivery.idPart()}"

/**
 * Pedido de paches de un cliente que no es sucursal (Jardines, La Esperanza): id fijo por cliente
 * y día. Lo vende la planta; la nota de despacho va al cliente, no a una tienda.
 */
fun pacheriaCustomerOrderId(customerId: String, delivery: LocalDate): String = "pache_c_${customerId}_${delivery.idPart()}"

/**
 * El cliente de un pedido de paches sacado de su id ([pacheriaCustomerOrderId]); null si el id no
 * es de cliente. Respaldo para pedidos cuyo documento perdió `customerId` (17 nov 2026: Jardines y
 * La Esperanza se guardaron/reescribieron con una versión vieja de la app y su nota salió como
 * Bombero, con el diálogo de "cuánto queda en planta" de la planta).
 */
fun customerIdFromPacheriaOrderId(orderId: String): String? {
    if (!orderId.startsWith("pache_c_")) return null
    val rest = orderId.removePrefix("pache_c_")
    val cut = rest.lastIndexOf('_')
    return if (cut <= 0) null else rest.substring(0, cut)
}

/** Un lote de paches por planta y día, con id fijo por la misma razón. */
fun pacheriaLotId(plantId: String, delivery: LocalDate): String = "pache_${plantId}_${delivery.idPart()}"

/** Qué puede hacer quien abre la hoja con un día: escribir, solo ver, o nada que ver. */
enum class PacheriaDayAccess { EDITABLE, LOCKED_BY_CUTOFF, LOCKED_IN_PRODUCTION }

/**
 * Desde el 13 nov 2026 (decisión del dueño) cualquiera cambia el pedido hasta que las pacheras
 * arman el lote: el cierre de la sucursal y la hora de inicio ya no bloquean. Con el lote armado
 * nadie lo cambia desde la hoja: la planta usa el lote, como con el pan. Un día ya pasado tampoco.
 * [isPlant], el cierre y [productionStarted] se dejan en la firma por si vuelve el cierre.
 */
fun pacheriaDayAccess(
    schedule: PacheriaSchedule,
    today: LocalDate,
    delivery: LocalDate,
    isPlant: Boolean,
    lotExists: Boolean,
    /**
     * Ya pasó la hora en que empiezan (la víspera, [PacheriaSchedule.startMillis]). Desde ahí ni la
     * planta cambia la hoja: lo que falte o sobre se corrige en el lote.
     */
    productionStarted: Boolean = false
): PacheriaDayAccess = when {
    lotExists -> PacheriaDayAccess.LOCKED_IN_PRODUCTION
    today > delivery -> PacheriaDayAccess.LOCKED_BY_CUTOFF
    else -> PacheriaDayAccess.EDITABLE
}

/**
 * La planta de la pachería: la que produce y tiene asignados los paches. Null si ninguna (falta
 * asignarlos en Sucursales) o si son varias (no se adivina).
 */
fun pacheriaPlantOf(products: List<Product>, branches: List<Branch>): Branch? {
    val ids = products.filter { it.active && it.area == ProductionArea.PACHERIA }.map { it.id }.toSet()
    if (ids.isEmpty()) return null
    return branches.filter {
        it.active && BranchCapability.CAN_PRODUCE in it.capabilities && it.assignedProductIds.any { id -> id in ids }
    }.singleOrNull()
}
