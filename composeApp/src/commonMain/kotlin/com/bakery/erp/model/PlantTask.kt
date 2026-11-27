package com.bakery.erp.model

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Trabajos que la encargada de la planta le encarga al panadero en su propio pedido y que no
 * se hornean de una masa (nov 2026). Tests en `PlantTaskTest`.
 *
 * - [TRANSFORM]: se hace de otro producto que ya está en la tienda (pirujo con mantequilla →
 *   pirujo con ajo). Se pide en piezas del ORIGINAL, de [transformSourcePerOutput] en
 *   [transformSourcePerOutput] (3 pirujos por bolsa): el panadero no embolsa ni sabe cuántos
 *   van por bolsa. Al contar el lote se hace la transformación en la tienda de la planta.
 * - [FROM_WASTE]: la miga. Sin cantidad: la encargada escribe "Sacar miga" y el panadero tuesta
 *   y muele todo el pan desabrido. No mueve inventario en el lote; entra cuando servicio al
 *   cliente la embolsa (`FinishedStockViewModel.bagFromWaste`).
 *
 * Ninguno de los dos viaja en nota de despacho: se queda en la planta y de ahí sale por
 * traslado. Por eso la línea del pedido guarda [ProductionOrderLine.plantTask].
 */
object PlantTask {
    const val NONE = ""
    const val TRANSFORM = "TRANSFORM"
    const val FROM_WASTE = "FROM_WASTE"

    /** La línea de "Sacar miga" lleva 1: solo dice que hay que hacerla. */
    const val FROM_WASTE_ORDER_QUANTITY = 1.0
}

/** Qué trabajo de planta es este producto, o [PlantTask.NONE] si se hornea normal. */
val Product.plantTask: String
    get() = when {
        madeFromWaste -> PlantTask.FROM_WASTE
        isTransformed && isMadeForStock -> PlantTask.TRANSFORM
        else -> PlantTask.NONE
    }

/**
 * Piezas del original por cada una que sale, si es un número entero: 3 pirujos por bolsa
 * (rendimiento 0.33), 1 molde integral por tostado integral (rendimiento 1). `null` si sale más
 * de una por original (1.5 empaques de tostado por molde): ahí no hay múltiplo que pedir.
 *
 * El 1 a 1 cuenta (27 nov 2026): antes caía en [bagsAtCounter] y el lote no movía inventario,
 * pero no hay bolsas que contar en caja; nadie hizo "Embolsar" y 4 moldes integrales tostados
 * nunca bajaron en Bombero.
 */
val Product.transformSourcePerOutput: Int?
    get() {
        if (!isTransformed || transformYield <= 0.0 || transformYield > 1.0 + 1e-6) return null
        val ratio = 1.0 / transformYield
        val n = ratio.roundToInt()
        return if (n >= 1 && abs(ratio - n) < 0.05) n else null
    }

/**
 * Lo embolsa servicio al cliente, no el panadero (24 nov 2026): pan tostado. Se le pide al
 * panadero en moldes enteros ("tuesta 5 moldes") y él cuenta los moldes que tostó; no sabe
 * cuántas bolsas salen porque no empaca. Un molde trae 22 rodajas y la bolsa 14: de cada molde no
 * salen ni 2 y las rodajas de más se guardan para el siguiente. Por eso cerrar el lote NO mueve
 * inventario: la transformación (−moldes, +bolsas) la anota servicio al cliente en la caja,
 * "Embolsar pan tostado" (`POSViewModel.bagTransformed`), con los moldes y las bolsas reales.
 * Es el caso de rendimiento > 1; el pirujo (3 por bolsa) y el tostado integral (1 molde = 1)
 * se transforman al cerrar el lote.
 */
val Product.bagsAtCounter: Boolean
    get() = plantTask == PlantTask.TRANSFORM && transformSourcePerOutput == null

/** Por qué no se puede pedir [sourceUnits] de este transformado, o null si está bien. */
fun Product.transformOrderError(sourceUnits: Double): String? {
    val per = transformSourcePerOutput ?: return null
    if (sourceUnits <= 0.0) return null
    val units = sourceUnits.roundToInt()
    if (abs(sourceUnits - units) > 1e-6 || units % per != 0) {
        return "$name va de $per en $per (son $per por $unit): pide ${floor(sourceUnits / per).toInt() * per} o ${(floor(sourceUnits / per).toInt() + 1) * per}"
    }
    return null
}

/**
 * Lo que entra al inventario al transformar [sourceUnits] piezas: bolsas enteras si va de N en N
 * (30 pirujos → 10 bolsas), si no lo normal según el rendimiento. Las piezas que no completan
 * bolsa NO se transforman: siguen siendo del original en el inventario.
 */
data class PlantTransformPlan(val sourceUnits: Double, val producedUnits: Double, val leftover: Double)

fun Product.plantTransformPlan(sourceUnits: Double): PlantTransformPlan {
    val per = transformSourcePerOutput
    if (per == null) return PlantTransformPlan(sourceUnits, suggestedTransformOutput(sourceUnits), 0.0)
    val bags = floor(sourceUnits / per + 1e-9)
    val used = bags * per
    return PlantTransformPlan(used, bags, sourceUnits - used)
}
