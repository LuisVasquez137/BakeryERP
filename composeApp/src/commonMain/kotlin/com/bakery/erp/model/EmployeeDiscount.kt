package com.bakery.erp.model

import kotlin.math.floor

/**
 * Lo que deja un producto cuando se le vende a un colaborador con descuento, para que el dueño
 * vea en la pestaña Precios hasta dónde puede bajar sin perder (nov 2026). Sin costo conocido no
 * hay ganancia que mostrar: solo el precio al colaborador.
 */
data class EmployeeDiscountPreview(
    /** Lo que paga el colaborador, redondeado igual que en caja ([cashDiscountFor]). */
    val employeePrice: Double,
    val unitCost: Double?,
    /** Precio al colaborador − costo. Negativo = se pierde. */
    val profit: Double?,
    /** Ganancia sobre lo que paga el colaborador, en %. */
    val marginPercent: Double?,
    /** Descuento más grande que todavía no baja del costo, en % (hacia abajo, a 1 decimal). */
    val maxDiscountPercent: Double?
) {
    val belowCost: Boolean get() = (profit ?: 0.0) < -0.004
}

fun employeeDiscountPreview(salePrice: Double, unitCost: Double?, percent: Double): EmployeeDiscountPreview? {
    if (salePrice <= 0.0) return null
    val pct = percent.coerceIn(0.0, 100.0)
    val employeePrice = roundCents(salePrice - cashDiscountFor(salePrice, pct))
    val cost = unitCost?.takeIf { it > 0.0 }
    val profit = cost?.let { roundCents(employeePrice - it) }
    return EmployeeDiscountPreview(
        employeePrice = employeePrice,
        unitCost = cost,
        profit = profit,
        marginPercent = if (profit != null && employeePrice > 0.0) profit / employeePrice * 100 else null,
        maxDiscountPercent = cost?.let { maxDiscountWithoutLoss(salePrice, it) }
    )
}

/** Mayor % (a 1 decimal, hacia abajo) con el que el colaborador todavía paga al menos [unitCost]. */
fun maxDiscountWithoutLoss(salePrice: Double, unitCost: Double): Double {
    if (salePrice <= 0.0) return 0.0
    if (unitCost >= salePrice) return 0.0
    var pct = floor((1 - unitCost / salePrice) * 1000 + 1e-9) / 10.0
    // El redondeo de caja puede bajar un centavo: retrocede hasta que no pierda.
    while (pct > 0.0 && salePrice - cashDiscountFor(salePrice, pct) < unitCost - 1e-9) {
        pct = floor(pct * 10 - 1 + 1e-9) / 10.0
    }
    return pct.coerceAtLeast(0.0)
}

/**
 * % de descuento para que el colaborador pague [employeePrice]. Va con 4 decimales para que, al
 * redondear en caja, salga justo ese precio (Q1.10 de Q1.50 = 26.6667%). Null si no tiene sentido.
 */
fun employeeDiscountPercentFor(salePrice: Double, employeePrice: Double): Double? {
    if (salePrice <= 0.0 || employeePrice < 0.0 || employeePrice > salePrice) return null
    return kotlin.math.round((1 - employeePrice / salePrice) * 1_000_000) / 10_000.0
}

private fun roundCents(v: Double): Double = floor(v * 100 + 0.5 + 1e-9) / 100.0
