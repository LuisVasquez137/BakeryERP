package com.bakery.erp.model

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Recordatorios de la caja: lo que la sucursal tiene que entregar (encargos, con o sin anticipo)
 * y lo que le mandaron y todavía no recibe (traslados). Se ven en una franja fija sobre el
 * catálogo y, según la urgencia, en un aviso después de cobrar.
 *
 * Solo lo que se **recoge en esta sucursal**: la caja no tiene por qué ver a los clientes de las
 * otras (un anticipo dejado en Democracia para recoger en Bombero sale en Bombero).
 */
data class PickupReminder(
    /** "dep:{id}" u "ord:{id}": estable entre lecturas, para no repetir el aviso de la hora. */
    val key: String,
    val customerName: String,
    val customerPhone: String = "",
    /** Qué se lleva ("2 Pastel tres leches", "Pastel · 3 productos"). */
    val what: String,
    /** Cuándo se entrega (epoch millis). 0 = sin fecha (anticipos viejos). */
    val dueAt: Long,
    /** false = solo se sabe el día: no hay aviso de la hora y se atrasa hasta el día siguiente. */
    val hasTime: Boolean,
    /** Folio del anticipo; vacío = encargo sin anticipo. */
    val depositFolio: String = "",
    /** Lo que queda del anticipo por aplicar. */
    val depositRemaining: Double = 0.0,
    /** Saldo del pedido por cobrar al entregar (solo pedidos; null = no se sabe). */
    val balanceDue: Double? = null,
    val isHomeDelivery: Boolean = false,
    /** Dónde dejó el anticipo, si no es esta sucursal. */
    val leftAtBranchName: String = "",
    /** Anticipo del que sale; vacío = pedido sin anticipo. */
    val depositId: String = "",
    /** Se puede "Entregar": con productos del catálogo llena el carrito; en texto deja el anticipo elegido. */
    val canDeliver: Boolean = false
)

enum class PickupUrgency {
    /** Sin fecha: solo en la lista. */
    NO_DATE,
    LATER,
    TOMORROW,
    TODAY,
    /** Falta una hora o menos. */
    SOON,
    /** Ya pasó la hora (o el día) y no se ha entregado. */
    OVERDUE
}

/** La hora antes de la entrega a partir de la cual se avisa después de cobrar. */
const val PICKUP_SOON_WINDOW_MILLIS = 60 * 60_000L
/** Entre un aviso de traslado y el siguiente, si le dieron "Más tarde" (decisión del dueño). */
const val TRANSFER_NAG_INTERVAL_MILLIS = 30 * 60_000L
/** Un pedido sin entregar de hace más de esto ya no se recuerda: es un pedido olvidado en el sistema. */
const val PICKUP_ORDER_LOOKBACK_DAYS = 7

private val ACTIVE_ORDER_STATUSES = setOf(
    CustomerOrderStatus.PENDING, CustomerOrderStatus.PARTIALLY_CONFIRMED, CustomerOrderStatus.CONFIRMED,
    CustomerOrderStatus.IN_PRODUCTION, CustomerOrderStatus.READY
)

fun pickupUrgency(r: PickupReminder, nowMillis: Long, timeZone: TimeZone): PickupUrgency {
    if (r.dueAt <= 0L) return PickupUrgency.NO_DATE
    val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
    val day = Instant.fromEpochMilliseconds(r.dueAt).toLocalDateTime(timeZone).date
    val days = today.daysUntil(day)
    return when {
        days < 0 -> PickupUrgency.OVERDUE
        days == 0 && r.hasTime && nowMillis > r.dueAt -> PickupUrgency.OVERDUE
        days == 0 && r.hasTime && r.dueAt - nowMillis <= PICKUP_SOON_WINDOW_MILLIS -> PickupUrgency.SOON
        days == 0 -> PickupUrgency.TODAY
        days == 1 -> PickupUrgency.TOMORROW
        else -> PickupUrgency.LATER
    }
}

/** Lo que hay que tener presente hoy: atrasado, en la próxima hora o para hoy. */
val PickupUrgency.isForToday: Boolean
    get() = this == PickupUrgency.TODAY || this == PickupUrgency.SOON || this == PickupUrgency.OVERDUE

/**
 * "10:00", "14:30", "4:30 PM", "10 am", "4 p.m." → hora del día; null si no se entiende. La hora
 * del pedido es texto libre ([CustomerOrder.deliveryTime]), así que se interpreta lo que se pueda.
 */
fun parseDeliveryTime(text: String): LocalTime? {
    val m = Regex("""^\s*(\d{1,2})(?:[:.h](\d{2}))?\s*([ap])?\.?\s*(?:m\.?)?\s*$""", RegexOption.IGNORE_CASE)
        .find(text) ?: return null
    var hour = m.groupValues[1].toInt()
    val minute = m.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
    val ampm = m.groupValues[3].lowercase()
    if (minute > 59) return null
    when (ampm) {
        "a" -> { if (hour !in 1..12) return null; if (hour == 12) hour = 0 }
        "p" -> { if (hour !in 1..12) return null; if (hour != 12) hour += 12 }
        else -> if (hour > 23) return null
    }
    return LocalTime(hour, minute)
}

/**
 * Los encargos que se recogen (o salen a domicilio) desde [branchId], ordenados por entrega.
 *
 * - **Anticipos** abiertos cuya sucursal de retiro es ésta.
 * - **Pedidos** (pastel, encargo especial) activos que se entregan desde ésta y **no tienen un
 *   anticipo abierto**: el que lo tiene ya sale como anticipo (con su folio) y saldría dos veces.
 *   Los de revendedor no: ésos van en el reparto, no los recoge nadie en el mostrador. Los de hace
 *   más de [PICKUP_ORDER_LOOKBACK_DAYS] días tampoco: nadie los cerró y ya no se van a recoger.
 */
fun buildPickupReminders(
    deposits: List<CustomerDeposit>,
    orders: List<CustomerOrder>,
    branchId: String,
    nowMillis: Long,
    timeZone: TimeZone
): List<PickupReminder> {
    val open = deposits.filter { it.isOpen }
    val fromDeposits = open.filter { it.picksUpAt(branchId) }.map { d ->
        PickupReminder(
            key = "dep:${d.id}",
            customerName = d.customerName,
            customerPhone = d.customerPhone,
            what = d.description.ifBlank { depositItemsDescription(d.items) },
            dueAt = d.deliveryAt,
            hasTime = d.deliveryAt > 0L,
            depositFolio = d.folio,
            depositRemaining = d.remaining,
            leftAtBranchName = if (d.picksUpElsewhere) d.branchName else "",
            depositId = d.id,
            // También en texto: la caja lo deja elegido y la cajera marca lo que se lleva.
            canDeliver = true
        )
    }
    val withDeposit = open.map { it.customerOrderId }.filter { it.isNotBlank() }.toSet()
    val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
    val fromOrders = orders.filter {
        it.deliveryBranchId == branchId && it.type != CustomerOrderType.RESELLER &&
            it.status in ACTIVE_ORDER_STATUSES && it.id !in withDeposit && it.deliveryDate > 0L
    }.mapNotNull { o ->
        val day = Instant.fromEpochMilliseconds(o.deliveryDate).toLocalDateTime(timeZone).date
        if (day.daysUntil(today) > PICKUP_ORDER_LOOKBACK_DAYS) return@mapNotNull null
        val time = parseDeliveryTime(o.deliveryTime)
        val dueAt = LocalDateTime(day, time ?: LocalTime(0, 0)).toInstant(timeZone).toEpochMilliseconds()
        PickupReminder(
            key = "ord:${o.id}",
            customerName = o.recipientName.ifBlank { o.customerName },
            customerPhone = o.customerPhone,
            what = orderWhat(o),
            dueAt = dueAt,
            hasTime = time != null,
            balanceDue = o.balanceAmount.takeIf { o.totalAmount > 0.004 },
            isHomeDelivery = o.deliveryType == CustomerOrderDeliveryType.DELIVERY
        )
    }
    return (fromDeposits + fromOrders)
        .sortedWith(compareBy<PickupReminder> { if (it.dueAt > 0L) it.dueAt else Long.MAX_VALUE }.thenBy { it.customerName })
}

private fun orderWhat(o: CustomerOrder): String {
    val label = CustomerOrderType.label(o.type)
    val lines = o.lines.filter { it.productName.isNotBlank() }
    return when {
        lines.isNotEmpty() -> lines.take(3).joinToString(", ") { "${it.requestedQuantity.fmtQty()} ${it.productName}" } +
            if (lines.size > 3) " y ${lines.size - 3} más" else ""
        o.lineCount > 0 -> "$label · ${o.lineCount} ${if (o.lineCount == 1) "producto" else "productos"}"
        o.notes.isNotBlank() -> "$label · ${o.notes}"
        else -> label
    }
}

private fun Number.fmtQty(): String {
    val d = toDouble()
    return if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()
}

/** "Encargos: 1 atrasado · 3 hoy · 1 mañana · 2 después". */
fun pickupStripSummary(reminders: List<PickupReminder>, nowMillis: Long, timeZone: TimeZone): String {
    val by = reminders.groupingBy { pickupUrgency(it, nowMillis, timeZone) }.eachCount()
    val overdue = by[PickupUrgency.OVERDUE] ?: 0
    val today = (by[PickupUrgency.TODAY] ?: 0) + (by[PickupUrgency.SOON] ?: 0)
    val tomorrow = by[PickupUrgency.TOMORROW] ?: 0
    val later = (by[PickupUrgency.LATER] ?: 0) + (by[PickupUrgency.NO_DATE] ?: 0)
    val parts = listOfNotNull(
        overdue.takeIf { it > 0 }?.let { "$it ${if (it == 1) "atrasado" else "atrasados"}" },
        today.takeIf { it > 0 }?.let { "$it hoy" },
        tomorrow.takeIf { it > 0 }?.let { "$it mañana" },
        later.takeIf { it > 0 }?.let { "$it después" }
    )
    return "Encargos: " + parts.joinToString(" · ")
}

/**
 * ¿Toca volver a avisar del traslado después de esta venta? Sí si llegó uno del que todavía no se
 * avisó, o si desde el último aviso de alguno pasaron [TRANSFER_NAG_INTERVAL_MILLIS].
 * [lastNagAt]: traslado → cuándo se avisó por última vez en esta caja.
 */
fun transferNagDue(inTransit: List<StockTransfer>, lastNagAt: Map<String, Long>, nowMillis: Long): Boolean =
    inTransit.any { t ->
        val at = lastNagAt[t.id] ?: return@any true
        nowMillis - at >= TRANSFER_NAG_INTERVAL_MILLIS
    }
