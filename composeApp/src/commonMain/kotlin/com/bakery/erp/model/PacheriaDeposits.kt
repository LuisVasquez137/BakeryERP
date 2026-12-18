package com.bakery.erp.model

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.ceil

/*
 * Los paches que los clientes ya encargaron con anticipo, llevados solos al pedido de paches de
 * su sucursal. Lógica pura (`PacheriaDepositsTest`). Ver `arquitectura/produccion.md`, "Encargos
 * de clientes en el pedido de paches".
 */

/**
 * De qué día de reparto salen los paches que el cliente recoge el [pickup]: el último que no pase
 * de esa fecha (recoge domingo 20 → los del sábado 19). Null si no hay días configurados.
 */
fun PacheriaSchedule.deliveryDateFor(pickup: LocalDate): LocalDate? {
    if (sortedWeekdays.isEmpty()) return null
    var d = pickup
    while (d.dayOfWeek.isoNumber() !in sortedWeekdays) d = d.minus(DatePeriod(days = 1))
    return d
}

/** Encargos abiertos que se recogen en [branchId] y salen de los paches del [delivery]. */
fun depositsForPacheriaDay(
    deposits: List<CustomerDeposit>,
    branchId: String,
    delivery: LocalDate,
    schedule: PacheriaSchedule,
    timeZone: TimeZone
): List<CustomerDeposit> = deposits.filter { d ->
    d.isOpen && d.deliveryAt > 0L && d.picksUpAt(branchId) &&
        schedule.deliveryDateFor(
            kotlin.time.Instant.fromEpochMilliseconds(d.deliveryAt).toLocalDateTime(timeZone).date
        ) == delivery
}

/** Cuántos de cada pache ([productIds]) suman los encargos. */
fun depositPacheUnits(deposits: List<CustomerDeposit>, productIds: Set<String>): Map<String, Int> =
    deposits.flatMap { it.deliverableItems() }
        .filter { it.productId in productIds }
        .groupBy { it.productId }
        .mapValues { (_, same) -> ceil(same.sumOf { it.quantity } - 1e-6).toInt() }

private val PACHE_WORDS = listOf("pache", "tamal", "combo", "arroz", "dulce", "papa", "espinazo")

/**
 * Encargo en texto que parece llevar paches: mientras no se le pongan productos no puede sumarse
 * solo, y hay que avisarlo en vez de dejar que falte el día de la entrega.
 */
fun CustomerDeposit.mentionsPachesWithoutItems(): Boolean =
    deliverableItems().isEmpty() && normalizeForSearch(description).let { t -> PACHE_WORDS.any { it in t } }

/**
 * Cuánto debe traer la hoja al abrirla. [saved] es lo pedido; [savedDepositUnits] cuántos de esos
 * eran de encargos al guardar; [current] los encargos de ahora. Solo se mueve la diferencia: lo
 * que la encargada pide para la vitrina no cambia.
 */
fun pacheOrderWithDeposits(saved: Double, savedDepositUnits: Int, current: Int): Double =
    (saved + (current - savedDepositUnits)).coerceAtLeast(0.0)
