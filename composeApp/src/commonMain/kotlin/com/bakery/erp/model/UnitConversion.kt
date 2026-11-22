package com.bakery.erp.model

import kotlin.math.roundToLong

enum class UnitFamily { WEIGHT, VOLUME, COUNT }

fun unitFamily(unit: String): UnitFamily? = when (unit) {
    "gr", "oz", "lb", "kg"        -> UnitFamily.WEIGHT
    "ml", "lt"                     -> UnitFamily.VOLUME
    "unidad", "docena", "saco"     -> UnitFamily.COUNT
    else                           -> null
}

/** Unidades compatibles para conversión (misma familia). COUNT devuelve lista de 1 ítem. */
fun compatibleUnits(unit: String): List<String> = when (unitFamily(unit)) {
    UnitFamily.WEIGHT -> listOf("gr", "oz", "lb", "kg")
    UnitFamily.VOLUME -> listOf("ml", "lt")
    UnitFamily.COUNT  -> listOf(unit)
    null              -> listOf(unit)
}

/** Convierte a gramos (peso) o mililitros (volumen). COUNT/desconocido: pasa sin cambio. */
fun toBaseUnit(value: Double, fromUnit: String): Double = when (fromUnit) {
    "gr"  -> value
    "oz"  -> value * 28.3495
    "lb"  -> value * 453.592
    "kg"  -> value * 1000.0
    "ml"  -> value
    "lt"  -> value * 1000.0
    else  -> value
}

// ── Conteo ↔ peso ────────────────────────────────────────────────────────────
//
// El huevo se compra y se cuenta por unidad, pero la receta lo necesita en peso:
// el % del panadero es una razón entre pesos, y "6" no es un peso. El puente es
// `Ingredient.unitWeightGrams` (cuánto pesa UNA unidad). Sin ese dato la
// conversión no existe y estas funciones devuelven null en vez de inventar un
// número — antes `toBaseUnit` devolvía el valor tal cual y 6 huevos entraban a
// la receta como 6 gramos.

/** Cuántas unidades sueltas trae una unidad de conteo. null = sin equivalencia fija. */
fun countUnitsPer(unit: String): Double? = when (unit) {
    "unidad" -> 1.0
    "docena" -> 12.0
    // "saco" depende del insumo (saco de harina ≠ saco de azúcar): lo resuelve
    // el formato de compra, no una constante.
    else     -> null
}

/**
 * Convierte [value] [fromUnit] a gramos, incluyendo unidades de conteo vía
 * [unitWeightGrams] (peso de UNA unidad del insumo).
 *
 * Devuelve null cuando no hay conversión posible: unidad de conteo sin peso
 * unitario configurado, "saco", o unidad desconocida. El volumen se aproxima
 * 1 ml ≈ 1 g, como siempre lo ha hecho el resto del sistema.
 */
fun toGramsOrNull(value: Double, fromUnit: String, unitWeightGrams: Double): Double? =
    when (unitFamily(fromUnit)) {
        UnitFamily.WEIGHT, UnitFamily.VOLUME -> toBaseUnit(value, fromUnit)
        UnitFamily.COUNT -> {
            val perUnit = countUnitsPer(fromUnit)
            if (perUnit == null || unitWeightGrams <= 0.0) null
            else value * perUnit * unitWeightGrams
        }
        null -> null
    }

/**
 * Inverso de [toGramsOrNull]: pasa [grams] a [toUnit] para poder descontar del
 * stock en la unidad en que realmente se guarda el insumo (el huevo se descuenta
 * en unidades, no en gramos). Devuelve null si la conversión no es posible.
 */
fun gramsToUnitOrNull(grams: Double, toUnit: String, unitWeightGrams: Double): Double? =
    when (unitFamily(toUnit)) {
        UnitFamily.WEIGHT -> convertUnits(grams, "gr", toUnit)
        UnitFamily.VOLUME -> convertUnits(grams, "ml", toUnit)
        UnitFamily.COUNT -> {
            val perUnit = countUnitsPer(toUnit)
            val gramsPer = if (perUnit == null) 0.0 else perUnit * unitWeightGrams
            if (gramsPer <= 0.0) null else grams / gramsPer
        }
        null -> null
    }

/** Devuelve la unidad "mayor" de la lista para uso como fallback sin formato de compra. */
fun largestUnit(units: List<String>): String {
    val weightOrder = listOf("kg", "lb", "oz", "gr")
    val volumeOrder = listOf("lt", "ml")
    val countOrder  = listOf("saco", "docena", "unidad")
    return weightOrder.firstOrNull { it in units }
        ?: volumeOrder.firstOrNull { it in units }
        ?: countOrder.firstOrNull { it in units }
        ?: units.firstOrNull() ?: ""
}

/**
 * Convierte [value] de [fromUnit] a [toUnit].
 * Si son de familias distintas (ej: lb → unidad), devuelve el valor sin cambios.
 */
fun convertUnits(value: Double, fromUnit: String, toUnit: String): Double {
    if (fromUnit == toUnit) return value
    if (unitFamily(fromUnit) != unitFamily(toUnit)) return value
    val fromBase = toBaseUnit(value, fromUnit)
    val toBase   = toBaseUnit(1.0, toUnit)
    return if (toBase > 0) fromBase / toBase else value
}

private fun formatOneDecimal(value: Double): String {
    val r = (value * 10).roundToLong()
    val a = kotlin.math.abs(r)
    // Con el signo aparte: -0.5 salía "0.-5" porque r % 10 conserva el signo.
    return "${if (r < 0) "-" else ""}${a / 10}.${a % 10}"
}

/** Cuánto vale UNA [unit] en la unidad de referencia de su familia (gr, ml o unidad suelta). */
private fun unitSizeOrNull(unit: String): Double? = when (unitFamily(unit)) {
    UnitFamily.WEIGHT, UnitFamily.VOLUME -> toBaseUnit(1.0, unit)
    UnitFamily.COUNT -> countUnitsPer(unit)
    null -> null
}

private fun formatQuantity(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else formatOneDecimal(value)

/**
 * Muestra el stock como se cuenta en la bodega: paquetes enteros y lo suelto aparte.
 *
 * "25.7 × Bolsa" no sirve para inventariar: se cuentan 25 bolsas, pero la bolsa 26 abierta
 * no se sabe si es ese 0.7 (19 nov 2026). Ahora sale "25 × Bolsa + 35 lb 4 oz": los paquetes
 * de la presentación predeterminada enteros, y el resto en la unidad grande y la chica de
 * su familia (lb y oz; kg y gr si el insumo solo usa métricas; lt y ml; docenas y unidades).
 * Si no llega ni a un paquete, solo lo suelto ("10 lb 3 oz", "6 oz"). Lo muy poco va con un
 * decimal ("0.5 oz") para no mostrar "0 oz" cuando sí hay algo.
 */
fun formatStockDisplay(currentStock: Double, ingredient: Ingredient): String {
    val baseUnit = ingredient.effectiveBaseUnit
    val baseSize = unitSizeOrNull(baseUnit)
    val negative = currentStock < 0
    val magnitude = kotlin.math.abs(currentStock)

    // Sin conversión conocida: se muestra tal cual se guarda.
    if (baseSize == null) return "${formatOneDecimal(currentStock)} $baseUnit"

    val (big, small) = looseUnits(baseUnit, ingredient)
    val smallSize = unitSizeOrNull(small)!!
    // Todo en la unidad chica, ya redondeado: así el redondeo nunca deja "16 oz" ni "0.99 sacos".
    var smallTotal = roundSmall(magnitude * baseSize / smallSize)

    var packages = 0L
    var packageName = ""
    val defaultFormat = ingredient.purchaseFormats.firstOrNull { it.isDefault }
        ?: ingredient.purchaseFormats.firstOrNull()
    if (defaultFormat != null && defaultFormat.unitsPerPackage > 0) {
        val factor = convertUnits(defaultFormat.unitsPerPackage, defaultFormat.unit, baseUnit)
        val packageSmall = factor * baseSize / smallSize
        if (packageSmall > 0) {
            packages = kotlin.math.floor(smallTotal / packageSmall + 1e-9).toLong()
            smallTotal = roundSmall(smallTotal - packages * packageSmall).coerceAtLeast(0.0)
            if (smallTotal >= packageSmall - 1e-9) { packages += 1; smallTotal = 0.0 }
            packageName = defaultFormat.description
        }
    }

    val parts = mutableListOf<String>()
    if (packages > 0) parts += "$packages × $packageName"
    val loose = formatLoose(smallTotal, big, small)
    if (loose != null) parts += loose
    if (parts.isEmpty()) return "0 ${big ?: small}"

    val text = parts.joinToString(" + ")
    // Un solo número ("-6 oz", "-2 × Saco") lleva el signo pegado; varios, entre paréntesis
    // para que se lea que el menos es de todo ("-(1 lb 4 oz)").
    val single = parts.size == 1 && (packages > 0 || loose!!.count { it == ' ' } == 1)
    return when {
        !negative -> text
        single -> "-$text"
        else -> "-($text)"
    }
}

/** Unidad grande (puede no haber) y chica en que se dice lo suelto, según la familia del stock. */
private fun looseUnits(baseUnit: String, ingredient: Ingredient): Pair<String?, String> =
    when (unitFamily(baseUnit)) {
        UnitFamily.WEIGHT -> {
            val units = ingredient.allowedUnits
            val metricOnly = units.none { it == "lb" || it == "oz" } && units.any { it == "kg" || it == "gr" }
            if (metricOnly) "kg" to "gr" else "lb" to "oz"
        }
        UnitFamily.VOLUME -> "lt" to "ml"
        UnitFamily.COUNT -> {
            val dozens = "docena" in ingredient.allowedUnits && ingredient.purchaseFormats.isEmpty()
            if (baseUnit == "saco") null to "saco"
            else if (dozens) "docena" to "unidad" else null to "unidad"
        }
        null -> null to baseUnit
    }

/** Enteros si es 10 o más de la unidad chica; con un decimal si es menos ("0.5 oz", "3.5 oz"). */
private fun roundSmall(value: Double): Double =
    if (value >= 10.0 - 1e-9) kotlin.math.round(value)
    else kotlin.math.round(value * 10) / 10.0

/** "9 lb 10 oz", "6 oz", "2 docenas 3 unidades"; null si no queda nada. */
private fun formatLoose(smallTotal: Double, big: String?, small: String): String? {
    if (smallTotal <= 1e-9) return null
    if (big == null) return "${formatQuantity(smallTotal)} ${unitLabel(small, smallTotal)}"
    val ratio = kotlin.math.round(unitSizeOrNull(big)!! / unitSizeOrNull(small)!!)
    val bigCount = kotlin.math.floor(smallTotal / ratio + 1e-9).toLong()
    val rest = roundSmall(smallTotal - bigCount * ratio).coerceAtLeast(0.0)
    val parts = mutableListOf<String>()
    if (bigCount > 0) parts += "$bigCount ${unitLabel(big, bigCount.toDouble())}"
    if (rest > 1e-9) parts += "${formatQuantity(rest)} ${unitLabel(small, rest)}"
    return parts.joinToString(" ")
}

/** Las de conteo en plural ("3 unidades"); las abreviaturas se quedan igual ("3 lb"). */
private fun unitLabel(unit: String, amount: Double): String {
    val plural = amount != 1.0
    return when (unit) {
        "unidad" -> if (plural) "unidades" else "unidad"
        "docena" -> if (plural) "docenas" else "docena"
        "saco" -> if (plural) "sacos" else "saco"
        else -> unit
    }
}
