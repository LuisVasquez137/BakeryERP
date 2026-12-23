package com.bakery.erp.model

import kotlin.math.ceil

/**
 * Paches por ollas: 46 recetas de arroz no caben en una olla, y el recado se hace aparte de la
 * masa. Cada parte de la receta ("Masa", "Recado") se divide por su cuenta. Igual que
 * `KneadParts.kt`, es solo cómo se LEE la receta: pedido, conteo, despacho y descuento de
 * insumos siguen sobre el total. Tests en `PotPartsTest`.
 *
 * Se guarda cuánto lleva cada olla ([size]) y no cuántas son: si entra un encargo tarde, las
 * ollas ya hechas siguen siendo las mismas y lo nuevo cae al final.
 */
data class PotPlan(
    /** Parte de la receta, como la escribieron ([RecipeComponent.section]). */
    val section: String,
    /** Recetas que lleva cada olla. 0 = todo en una sola. */
    val size: Double = 0.0,
    /** Ollas (0-based) ya hechas. Solo guía, no descuenta nada. */
    val done: Set<Int> = emptySet()
)

const val MAX_POTS = 30

/** Un sobrante menor a esto (del tamaño de la olla) se echa en la última, no abre otra. */
private const val POT_TOLERANCE = 0.02

/** Partes que se cocinan en olla. Lo de envolver y el relleno van pache por pache. */
fun isPotSection(section: String): Boolean =
    normalizeForSearch(section).let { "masa" in it || "recado" in it }

fun isRecadoSection(section: String): Boolean = "recado" in normalizeForSearch(section)

/**
 * En la papa el recado se revuelve con la masa, así que hay que repartirlo entre las ollas; en el
 * arroz va encima de cada pache. La receta no trae ese dato: se conoce por el nombre.
 */
fun Recipe.mixesRecadoIntoMasa(): Boolean = "papa" in normalizeForSearch(name)

/** Ollas para [total] recetas a [size] por olla. Siempre al menos una; el sobrante va al final. */
fun splitIntoPots(total: Double, size: Double): List<KneadPart> {
    if (total <= 0.0) return emptyList()
    val n = if (size <= 0.0) 1 else ceil(total / size - POT_TOLERANCE).toInt().coerceAtLeast(1)
    return List(n) { i ->
        val s = if (i < n - 1) size else total - (n - 1) * size
        KneadPart(i, n, s, s / total)
    }
}

/**
 * Cuánto lleva cada olla para hacer [total] en [count]: recetas enteras si se puede (46 en 6 →
 * 8), si no medias o cuartos, y si ninguna da [count] ollas, partes iguales.
 */
fun potSizeFor(total: Double, count: Int): Double {
    if (total <= 0.0 || count <= 1) return 0.0
    val even = total / count
    return listOf(1.0, 0.5, 0.25)
        .map { step -> ceil(even / step - 1e-9) * step }
        .firstOrNull { splitIntoPots(total, it).size == count } ?: even
}

/** Lo elegido para [section]. Las líneas de una masa lo comparten; una agregada tarde no lo trae. */
fun List<ProductionLotLine>.potPlanFor(section: String): PotPlan =
    firstOrNull { it.potPlans.isNotEmpty() }?.potPlans?.firstOrNull { it.section == section }
        ?: PotPlan(section)
