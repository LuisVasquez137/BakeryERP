package com.bakery.erp.model

import kotlin.math.roundToLong

/**
 * Pago dividido: el cobro se paga en varios pagos, cada uno con su método — dos tarjetas, dos
 * personas en efectivo, transferencia y tarjeta, etc. (nov 2026; antes solo tarjeta y
 * transferencia tecleadas y el efectivo como resto).
 *
 * La cajera teclea todos los pagos menos el último, que es lo que falta ([resolveSplitParts]):
 * nunca tiene que cuadrar sumas a mano y no puede quedar un centavo sin cubrir. El vuelto sale
 * solo de los pagos en efectivo: de una tarjeta no se da vuelto.
 *
 * Cada pago con tarjeta es un voucher aparte: el mínimo y el recargo se aplican a CADA uno
 * ([splitCardSurcharge]), como los cobra la terminal.
 *
 * En la venta los pagos se guardan sumados por método (`paymentBreakdown`): dos tarjetas son una
 * parte "Tarjeta" por la suma. Así el cuadre, los reportes y la tesorería no cambian.
 *
 * Sin fiado (el cargo a la cuenta y la venta tendrían que partirse) y sin descuento de
 * colaborador (premia el pago de contado completo). Decisiones del dueño, oct 2026.
 */

/** Los métodos de un pago dividido. */
val SPLIT_METHODS = listOf(SalePaymentMethod.CASH, SalePaymentMethod.CARD, SalePaymentMethod.TRANSFER)

/** Los que no son efectivo: orden en que se llenan las ventas y se muestran las partes. */
val SPLIT_NON_CASH_METHODS = listOf(SalePaymentMethod.CARD, SalePaymentMethod.TRANSFER)

/** Un pago de un cobro dividido. */
data class PaymentPart(val method: String, val amount: Double)

/**
 * Los pagos completos: los [typed] tal cual y, al final, uno de [lastMethod] por lo que falta
 * (puede quedar en cero o negativo si lo tecleado ya cubre o pasa del total; eso lo dice
 * [splitPartsProblem]).
 */
fun resolveSplitParts(due: Double, typed: List<PaymentPart>, lastMethod: String): List<PaymentPart> {
    val rest = cents(due) - typed.sumOf { cents(it.amount) }
    return typed.map { it.copy(amount = cents(it.amount) / 100.0) } + PaymentPart(lastMethod, rest / 100.0)
}

/** Qué impide cobrar así; null si se puede. [parts] = todos los pagos, el último incluido. */
fun splitPartsProblem(due: Double, parts: List<PaymentPart>): String? {
    val sum = parts.sumOf { cents(it.amount) }
    val typed = parts.dropLast(1)
    return when {
        parts.size < 2 -> "Un pago dividido lleva al menos dos pagos"
        parts.any { it.method !in SPLIT_METHODS } -> "Método no válido en un pago dividido"
        typed.any { cents(it.amount) < 0 } -> "Los montos no pueden ser negativos"
        typed.any { cents(it.amount) == 0L } -> "Anotá el monto de cada pago"
        sum > cents(due) || cents(parts.last().amount) < 0 ->
            "Los pagos suman más que el total (Q ${due.fmtCents()})"
        cents(parts.last().amount) == 0L -> "Lo tecleado ya cubre todo: quitá el último pago"
        sum != cents(due) -> "Los pagos no suman el total (Q ${due.fmtCents()})"
        else -> null
    }
}

/** Los pagos sumados por método (como se guardan en la venta), sin los que quedan en cero. */
fun splitPartsByMethod(parts: List<PaymentPart>): Map<String, Double> =
    parts.groupBy { it.method }
        .mapValues { (_, ps) -> ps.sumOf { cents(it.amount) } }
        .filterValues { it > 0 }
        .mapValues { it.value / 100.0 }

/** Recargo total de un pago dividido: cada tarjeta paga el suyo, como un voucher aparte. */
fun splitCardSurcharge(rules: CardPaymentRules, parts: List<PaymentPart>): Double =
    parts.filter { it.method == SalePaymentMethod.CARD && it.amount > 0.004 }
        .sumOf { cents(rules.surchargeFor(it.amount)) } / 100.0

/** El primer pago con tarjeta que no llega al mínimo; null si todos pasan. */
fun splitCardMinimumProblem(rules: CardPaymentRules, parts: List<PaymentPart>): String? =
    parts.filter { it.method == SalePaymentMethod.CARD && it.amount > 0.004 }
        .firstNotNullOfOrNull { rules.minimumProblem(it.amount) }

/**
 * Reparte las partes de un cobro entre las ventas que paga (el pan y las cuentas del
 * restaurante del carrito). [sales] = (clave, lo que esa venta cobra hoy), en el orden en que
 * se llenan. Cada venta se llena consumiendo las partes en orden — tarjeta, transferencia,
 * efectivo — así cada venta suma exacto lo suyo y el total por método es el del cobro.
 *
 * En centavos enteros: con Double, Q0.10 + Q0.20 no da Q0.30 y una venta quedaría corta.
 */
fun allocatePaymentParts(
    parts: Map<String, Double>,
    sales: List<Pair<String, Double>>
): Map<String, Map<String, Double>> {
    val order = SPLIT_NON_CASH_METHODS + SalePaymentMethod.CASH
    val remaining = order.filter { (parts[it] ?: 0.0) > 0.0 }
        .associateWith { cents(parts[it] ?: 0.0) }
        .toMutableMap()
    return sales.associate { (key, amount) ->
        var need = cents(amount)
        val mine = mutableMapOf<String, Double>()
        for (method in order) {
            if (need <= 0) break
            val left = remaining[method] ?: continue
            val take = minOf(left, need)
            if (take <= 0) continue
            mine[method] = take / 100.0
            remaining[method] = left - take
            need -= take
        }
        key to mine.toMap()
    }
}

/** El método que va en el encabezado de una venta: el único que tiene, o "Mixto". */
fun headerMethodFor(parts: Map<String, Double>, fallback: String): String =
    when (parts.size) {
        0 -> fallback
        1 -> parts.keys.first()
        else -> SalePaymentMethod.MIXED
    }

/** "Efectivo Q 30.00 · Tarjeta Q 50.00", sin el anticipo (va en su propio renglón). */
fun paymentPartsLabel(parts: Map<String, Double>): String =
    (SPLIT_NON_CASH_METHODS + SalePaymentMethod.CASH + SalePaymentMethod.CREDIT)
        .filter { (parts[it] ?: 0.0) > 0.004 }
        .joinToString(" · ") { "${SalePaymentMethod.label(it)} Q ${parts.getValue(it).fmtCents()}" }

private fun cents(v: Double): Long = (v * 100).roundToLong()

private fun Double.fmtCents(): String {
    val c = cents(this)
    val abs = kotlin.math.abs(c)
    return (if (c < 0) "-" else "") + "${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
}
