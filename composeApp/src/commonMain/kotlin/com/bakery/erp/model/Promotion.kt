package com.bakery.erp.model

import kotlin.math.round

/**
 * Oferta de un producto en UNA sucursal (nov 2026): porciones de pastel por vencer, pan de
 * muerto que hay que mover, "los martes la concha a Q1.50". Ver `arquitectura/pos-ventas.md`,
 * "Ofertas por producto".
 *
 * - La caja la aplica SOLA: la cajera no decide si hay oferta (si pudiera, cobraría completo,
 *   registraría la oferta y se quedaría la diferencia).
 * - [quantityLimit]: "solo 10 panes". [soldUnits] lo suma el cobro en el servidor dentro del
 *   mismo paquete de la venta (funciona sin internet; dos cajas sin conexión pueden pasarse por
 *   una o dos unidades, se acepta).
 * - Tope: quien no es dueño no puede bajar más de [MAX_DISCOUNT_FRACTION] (también lo valida la
 *   regla de Firestore).
 */
data class Promotion(
    val id: String = "",
    val branchId: String = "",
    val branchName: String = "",
    val productId: String = "",
    val productName: String = "",
    /** [PromotionKind]. */
    val kind: String = PromotionKind.PRICE,
    /** Precio de oferta (PRICE). En PERCENT se guarda el calculado al crearla, de referencia. */
    val promoPrice: Double = 0.0,
    /** 0.30 = 30% menos (PERCENT). */
    val percentOff: Double = 0.0,
    /** Precio normal al crearla: el tope y "lo que se dejó de ganar" se miden contra éste. */
    val regularPrice: Double = 0.0,
    /** null = sin límite de unidades. */
    val quantityLimit: Double? = null,
    val soldUnits: Double = 0.0,
    /** yyyy-MM-dd, ambos incluidos. */
    val startDate: String = "",
    val endDate: String = "",
    /** 1 = lunes … 7 = domingo. Vacío = todos los días. */
    val weekdays: List<Int> = emptyList(),
    /** "HH:mm". Vacíos = todo el día. Ej. "18:00" a "" = desde las 6 PM. */
    val fromTime: String = "",
    val untilTime: String = "",
    /** "Vence hoy", "Temporada"… para el aviso y la lista. */
    val note: String = "",
    /** false = terminada antes de tiempo con "Terminar oferta". */
    val active: Boolean = true,
    val createdByUserId: String = "",
    val createdByUserName: String = "",
    val createdAt: Long = 0L,
    val endedByUserName: String = "",
    val endedAt: Long? = null
) {
    companion object {
        const val MAX_DISCOUNT_FRACTION = 0.5
    }
}

object PromotionKind {
    const val PRICE = "PRICE"
    const val PERCENT = "PERCENT"
}

/** Unidades que todavía se pueden vender en oferta. null = sin límite. */
val Promotion.remainingUnits: Double?
    get() = quantityLimit?.let { (it - soldUnits).coerceAtLeast(0.0) }

/** Precio de oferta para el precio normal de hoy. */
fun Promotion.priceFor(regular: Double): Double = when (kind) {
    PromotionKind.PERCENT -> roundPromo(regular * (1 - percentOff))
    else -> promoPrice
}

/** Lo que se dejó de cobrar con lo vendido hasta ahora. */
val Promotion.discountGiven: Double
    get() = soldUnits * (regularPrice - priceFor(regularPrice)).coerceAtLeast(0.0)

/**
 * ¿Aplica ahora? [date] yyyy-MM-dd, [isoWeekday] 1..7, [minuteOfDay] 0..1439, todo en hora
 * local de la sucursal. Una ventana de horas que cruza la medianoche ("20:00"–"02:00") vale.
 */
fun Promotion.appliesAt(date: String, isoWeekday: Int, minuteOfDay: Int): Boolean {
    if (!active) return false
    if (startDate.isNotEmpty() && date < startDate) return false
    if (endDate.isNotEmpty() && date > endDate) return false
    if (weekdays.isNotEmpty() && isoWeekday !in weekdays) return false
    if (remainingUnits == 0.0) return false
    val from = parseScheduleMinutes(fromTime)
    val until = parseScheduleMinutes(untilTime)
    return when {
        from == null && until == null -> true
        from != null && until == null -> minuteOfDay >= from
        from == null && until != null -> minuteOfDay < until!!
        from!! <= until!! -> minuteOfDay in from until until
        else -> minuteOfDay >= from || minuteOfDay < until
    }
}

/** Estado para la lista de ofertas. */
fun Promotion.statusAt(date: String, isoWeekday: Int, minuteOfDay: Int): String = when {
    !active -> PromotionStatus.ENDED
    endDate.isNotEmpty() && date > endDate -> PromotionStatus.ENDED
    remainingUnits == 0.0 -> PromotionStatus.SOLD_OUT
    startDate.isNotEmpty() && date < startDate -> PromotionStatus.SCHEDULED
    appliesAt(date, isoWeekday, minuteOfDay) -> PromotionStatus.ACTIVE
    else -> PromotionStatus.SCHEDULED // hoy no le toca el día o la hora
}

object PromotionStatus {
    const val ACTIVE = "ACTIVE"
    const val SCHEDULED = "SCHEDULED"
    const val SOLD_OUT = "SOLD_OUT"
    const val ENDED = "ENDED"

    fun label(status: String) = when (status) {
        ACTIVE -> "Activa"
        SCHEDULED -> "Programada"
        SOLD_OUT -> "Agotada"
        else -> "Terminada"
    }
}

/**
 * La que aplica a [productId] ahora; si hay varias, la de precio más bajo (al cliente le
 * conviene, y así nadie arma dos para escoger cuál cobrar).
 */
fun bestPromotion(
    promotions: List<Promotion>, productId: String, regular: Double,
    date: String, isoWeekday: Int, minuteOfDay: Int
): Promotion? = promotions
    .filter { it.productId == productId && it.appliesAt(date, isoWeekday, minuteOfDay) }
    .filter { it.priceFor(regular) in 0.0..(regular - 0.001) }
    .minByOrNull { it.priceFor(regular) }

/**
 * Reparte [totalQty] unidades del carrito: cuántas van con oferta y cuántas a precio normal.
 * [remaining] null = sin límite.
 */
fun splitPromotionUnits(totalQty: Double, remaining: Double?): Pair<Double, Double> {
    val promo = if (remaining == null) totalQty else minOf(totalQty, remaining)
    return promo to (totalQty - promo)
}

/**
 * Problema del formulario, o null si se puede guardar. [canExceedCap] = dueño: puede bajar más
 * del 50% (lo que se vence hoy a veces vale más regalado que tirado).
 */
fun promotionProblem(
    regular: Double, kind: String, promoPrice: Double, percentOff: Double,
    quantityLimit: Double?, startDate: String, endDate: String, canExceedCap: Boolean
): String? {
    if (regular <= 0.0) return "El producto no tiene precio de venta."
    val price = if (kind == PromotionKind.PERCENT) roundPromo(regular * (1 - percentOff)) else promoPrice
    if (kind == PromotionKind.PERCENT && (percentOff <= 0.0 || percentOff >= 1.0)) return "Escribe un porcentaje entre 1 y 99."
    if (price <= 0.0) return "El precio de oferta tiene que ser mayor a Q0."
    if (price >= regular) return "El precio de oferta tiene que ser menor al normal (Q${regular.money()})."
    if (!canExceedCap && price < regular * (1 - Promotion.MAX_DISCOUNT_FRACTION) - 0.001) {
        return "No se puede bajar más del 50%: lo mínimo es Q${(regular * (1 - Promotion.MAX_DISCOUNT_FRACTION)).money()}."
    }
    if (quantityLimit != null && quantityLimit <= 0.0) return "La cantidad tiene que ser mayor a 0."
    if (startDate.isEmpty() || endDate.isEmpty()) return "Elige desde y hasta qué día."
    if (endDate < startDate) return "La fecha final es antes de la inicial."
    return null
}

/** A centavos. */
fun roundPromo(v: Double): Double = round(v * 100) / 100.0

private fun Double.money(): String = roundPromo(this).let {
    val cents = round(it * 100).toLong()
    "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
}
