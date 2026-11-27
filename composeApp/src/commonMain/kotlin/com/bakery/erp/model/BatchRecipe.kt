package com.bakery.erp.model

import com.bakery.erp.util.fmtTrim
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Receta por tanda: la torta de leche. No es masa de pan — no lleva harina base ni % del
 * panadero — sino una bandeja que se hace siempre entera: "6 panes molde, 4 oz de aceite,
 * 1 L de leche… salen 35 pedazos". Puede llevar productos del inventario (el pan molde), que al
 * completar el lote salen del terminado de la planta. Tests en `BatchRecipeTest`.
 *
 * Las sucursales piden los pedazos que quieren; al armar el lote lo pedido se completa a
 * bandejas enteras y la encargada reparte lo de más (mismo flujo que el mínimo de amasada,
 * `RecipeBatchMinimum.kt`).
 */

const val RECIPE_MODE_BATCH = "BATCH"

val Recipe.isBatch: Boolean get() = inputMode == RECIPE_MODE_BATCH

/** Lo que define una tanda; null si la receta no es por tanda o no dice cuánto rinde. */
val Recipe.batchSpec: BatchSpec?
    get() = if (isBatch && batchYield > 0.0) BatchSpec(batchYield, batchUnitName, batchProportional) else null

/**
 * Cuántos de [productId] salen de una receta: lo propio del producto si la receta es proporcional
 * y lo trae ([RecipeYield.unitsPerBatch]: 60 espinazos), si no lo de la receta (100). 0 si la
 * receta no es por tanda.
 */
fun Recipe.recipeUnitsFor(productId: String): Double {
    val spec = batchSpec ?: return 0.0
    // Lo propio de cada tamaño también vale cuando se pide por tanda entera: de la masa de
    // rosca de panela salen 300 grandes o 600 pequeñas.
    if (!spec.proportional && !orderByBatch) return spec.fullYield
    val own = yields.firstOrNull { it.productId == productId }?.unitsPerBatch ?: 0.0
    return if (own > 0.0) own else spec.fullYield
}

/**
 * [quantity] de [productId] llevado a piezas "de la receta": 30 espinazos de una masa que da 100
 * normales o 60 espinazos = 50 normales. Así todo lo que escala por piezas
 * ([BatchSpec.factorFor]) sirve igual cuando de la misma masa salen paches de otro tamaño.
 */
fun Recipe.recipePiecesFor(productId: String, quantity: Double): Double {
    val spec = batchSpec ?: return quantity
    val own = recipeUnitsFor(productId)
    return if (own <= 0.0 || own == spec.fullYield) quantity else quantity * spec.fullYield / own
}

/**
 * Cómo se pide [productId] cuando su receta se pide por tanda entera ([Recipe.orderByBatch]):
 * nombre de la tanda y piezas que salen de una. null = se pide por pieza, como todo.
 */
fun Recipe.orderBatchFor(productId: String): OrderBatch? {
    val spec = batchSpec ?: return null
    if (!orderByBatch || spec.proportional) return null
    val units = recipeUnitsFor(productId)
    // Una masa con varios tamaños se reparte en medias recetas (½ grande + ½ pequeña); una de un
    // solo producto (pan molde) va de tanda en tanda.
    val step = if (yields.size > 1) 0.5 else 1.0
    return if (units > 0.0) OrderBatch(spec, units, step) else null
}

/**
 * Tanda en que se pide un producto: "quintal" de 146 moldes. [step] = de cuánto en cuánto se pide
 * (1 tanda, o ½ en una masa con varios tamaños). Las cantidades en tandas son `Double` por eso.
 */
data class OrderBatch(val spec: BatchSpec, val unitsPerBatch: Double, val step: Double = 1.0) {
    /** Tandas (en pasos de [step]) a las que corresponden [quantity] piezas ya pedidas. */
    fun batchesIn(quantity: Double): Double {
        if (quantity <= 0.0 || unitsPerBatch <= 0.0) return 0.0
        val steps = kotlin.math.round(quantity / unitsPerBatch / step)
        return (steps * step).coerceAtLeast(step)
    }
    /** Piezas de [batches] tandas: ½ de 301 = 151 (se redondea a pieza entera). */
    fun unitsFor(batches: Double): Double =
        kotlin.math.round(batches.coerceAtLeast(0.0) * unitsPerBatch)
    /** "2 quintales", "½ receta", "1½ recetas". */
    fun label(batches: Double): String = batchCountLabel(batches, spec)
    /** "quintal", "receta": cómo se llama una tanda. */
    val unitName: String get() = spec.unitName.trim().ifEmpty { "tanda" }
}

/** "½ receta", "1 receta", "1½ recetas", "2 quintales". */
fun batchCountLabel(batches: Double, spec: BatchSpec): String {
    val whole = kotlin.math.floor(batches + 1e-9).toInt()
    val half = batches - whole > 0.25
    if (!half) return spec.label(whole)
    val number = if (whole == 0) "½" else "$whole½"
    val plural = spec.label(2).substringAfter(' ')
    val singular = spec.label(1).substringAfter(' ')
    return "$number ${if (whole == 0) singular else plural}"
}

/**
 * Recetas que suma una masa pedida por tanda: Σ piezas / lo que sale de cada tamaño. La masa va
 * siempre en recetas enteras, así que lo que no cierre ([missingToWhole]) bloquea el pedido.
 */
fun batchTotalOf(quantityByProduct: Map<String, Double>, batchByProduct: Map<String, OrderBatch>): Double =
    quantityByProduct.entries.sumOf { (pid, q) ->
        val ob = batchByProduct[pid] ?: return@sumOf 0.0
        if (q <= 0.0) 0.0 else q / ob.unitsPerBatch
    }

/** Lo que le falta a [total] para llegar a la siguiente receta entera (0 si ya es entera). */
fun missingToWhole(total: Double): Double {
    val frac = total - kotlin.math.floor(total + 1e-6)
    return if (frac < 1e-6) 0.0 else 1.0 - frac
}

/** Componente que es un producto del inventario (pan molde), no un insumo. */
val RecipeComponent.isProduct: Boolean get() = productId.isNotEmpty()

data class BatchSpec(
    /** Piezas de una tanda (35 pedazos). */
    val fullYield: Double,
    /** "bandeja". Vacío = "tanda". */
    val unitName: String = "",
    /**
     * Se escala a lo pedido (paches: 160 de una receta de 100 = 1.6 veces) en vez de hacerse
     * siempre entera. Nunca hay sobrante que repartir.
     */
    val proportional: Boolean = false
) {
    private val unit: String get() = unitName.trim().ifEmpty { "tanda" }

    fun piecesFor(batches: Int): Double = batches.coerceAtLeast(0) * fullYield
    fun piecesFor(factor: Double): Double = factor.coerceAtLeast(0.0) * fullYield

    /**
     * Veces la receta que corresponden a [quantity] piezas: exacto si es proporcional, si no la
     * tanda entera más cercana ([batchesFor]). Es el único número que escala la receta y
     * descuenta insumos, así el panel y el descuento nunca dicen distinto.
     */
    fun factorFor(quantity: Double): Double =
        if (!proportional) batchesFor(quantity).toDouble()
        else if (quantity <= 0.0 || fullYield <= 0.0) 0.0
        else quantity / fullYield

    /**
     * Tandas que corresponden a [quantity] piezas: la más cercana (empate hacia arriba), y al
     * menos una si se pidió algo. Sirve igual para lo planeado (ya completado a tandas) que para
     * lo contado: si de una bandeja salieron 34 o 36, sigue siendo una bandeja.
     */
    fun batchesFor(quantity: Double): Int {
        if (quantity <= 0.0 || fullYield <= 0.0) return 0
        val exact = quantity / fullYield
        val lower = floor(exact + 1e-9).toInt()
        val nearest = if (exact - lower >= 0.5 - 1e-9) lower + 1 else lower
        return nearest.coerceAtLeast(1)
    }

    /** Piezas de las tandas enteras que hacen falta para cubrir [quantity] (50 → 70). */
    fun roundUp(quantity: Double): Double =
        if (quantity <= 0.0 || fullYield <= 0.0) 0.0
        else if (proportional) quantity
        else ceil(quantity / fullYield - 1e-9) * fullYield

    /** "1 bandeja", "2 bandejas". */
    fun label(batches: Int): String = "$batches ${if (batches == 1) unit else plural(unit)}"

    /** "1.6 recetas", "2 bandejas": [factor] de [factorFor]. */
    fun label(factor: Double): String {
        val whole = kotlin.math.abs(factor - kotlin.math.round(factor)) < 1e-9
        return if (whole) label(kotlin.math.round(factor).toInt())
        else "${factor.fmtTrim(2)} ${plural(unit)}"
    }

    private fun plural(word: String): String =
        if (word.last().lowercaseChar() in "aeiou") "${word}s" else "${word}es"
}

/** Lo que gasta una cantidad de tandas: insumos en gramos y productos en unidades. */
data class BatchUsage(
    val ingredientGrams: Map<String, Double>,
    /** productId → unidades (pan molde). */
    val productUnits: Map<String, Double>,
    /** Insumos que no se pudieron pasar a gramos (contados sin peso unitario). */
    val unconvertible: List<String>
) {
    /**
     * Lo que queda por sacar del inventario cuando la masa lleva esponja: la harina, el agua y
     * la levadura que ya trae ([Preparation.contributionGrams]) se descontaron al hacer la
     * esponja, así que no se vuelven a restar. Si trae más de lo que pide la receta, queda en 0.
     */
    fun minusSponge(spongeGramsById: Map<String, Double>): BatchUsage =
        if (spongeGramsById.isEmpty()) this
        else copy(ingredientGrams = ingredientGrams.mapValues { (id, g) ->
            (g - (spongeGramsById[id] ?: 0.0)).coerceAtLeast(0.0)
        })
}

/**
 * Consumo de [batches] tandas: cada componente × tandas. [unitWeightById] es el peso de una
 * unidad de cada insumo (el huevo).
 */
fun Recipe.batchUsage(batches: Double, unitWeightById: Map<String, Double>): BatchUsage {
    val grams = HashMap<String, Double>()
    val units = HashMap<String, Double>()
    val unconvertible = mutableListOf<String>()
    if (batches <= 0.0) return BatchUsage(grams, units, unconvertible)
    for (c in allComponents) {
        val qty = c.inputQuantity * batches
        if (qty <= 0.0) continue
        if (c.isProduct) {
            if (c.deductsFromStock) units[c.productId] = (units[c.productId] ?: 0.0) + qty
            continue
        }
        if (c.ingredientId.isEmpty()) continue
        // Yema o clara: "10 yemas" pesan 10 yemas, pero el inventario baja 10 huevos (EggPart).
        val g = toGramsOrNull(qty, c.ingredientUnit, c.pieceWeightGrams(unitWeightById[c.ingredientId] ?: 0.0))
        if (g == null) { unconvertible += c.ingredientName; continue }
        grams[c.ingredientId] = (grams[c.ingredientId] ?: 0.0) + g * c.stockGramsFactor
    }
    return BatchUsage(grams, units, unconvertible.distinct())
}

/** "12 unidad", "2 lt" — la cantidad escalada de un componente, en la unidad en que se escribió. */
fun RecipeComponent.scaledBatchText(batches: Double): String =
    "${batchQuantityText(inputQuantity * batches)} ${ingredientUnit.ifEmpty { "u." }}"

/**
 * Lo que se cuenta (chile guaque, francés, huevo) se lee en fracciones de cocina: "½", "1 ¾".
 * Lo que se pesa o mide (lb, lt) sigue en decimales.
 */
fun RecipeComponent.batchQuantityText(quantity: Double): String =
    if (isProduct || countUnitsPer(ingredientUnit) != null || ingredientUnit.isEmpty())
        kitchenFraction(quantity) else quantity.fmtTrim(2)

private val KITCHEN_FRACTIONS = listOf(
    0.0 to "", 0.25 to "¼", 1.0 / 3 to "⅓", 0.5 to "½", 2.0 / 3 to "⅔", 0.75 to "¾", 1.0 to ""
)

/**
 * 0.5 → "½", 0.75 → "¾", 1.25 → "1 ¼", 0.8 → "¾" (la fracción de cocina más cercana: cuartos y
 * tercios). Menos de ⅛ no se redondea a nada: se deja el decimal para no esconder que lleva algo.
 */
fun kitchenFraction(quantity: Double): String {
    if (quantity <= 0.0) return "0"
    if (quantity < 0.125) return quantity.fmtTrim(2)
    var whole = floor(quantity).toLong()
    val (value, symbol) = KITCHEN_FRACTIONS.minBy { kotlin.math.abs(quantity - whole - it.first) }
    if (value >= 1.0) whole += 1
    return when {
        symbol.isEmpty() -> whole.toString()
        whole == 0L -> symbol
        else -> "$whole $symbol"
    }
}
