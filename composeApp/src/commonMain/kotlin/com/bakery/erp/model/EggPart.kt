package com.bakery.erp.model

/**
 * Parte del huevo que lleva una línea de receta (20 nov 2026). El insumo sigue siendo uno solo
 * (Huevos): la compra, la existencia y el Kardex no saben de yemas ni de claras.
 *
 * - El **% del panadero** usa el peso de la parte: 10 yemas son ~170 g, no 500 g de huevo.
 * - El **inventario y el costo** cuentan un huevo ENTERO por cada yema o clara: lo que sobra
 *   (las yemas de un merengue van al betún) se registra aparte, en material de planta. Por eso
 *   los gramos de la parte se agrandan con [stockGramsFactor] antes de pasar a stock o a costo.
 *
 * Vacío = huevo entero (y cualquier otro insumo).
 */
object EggPart {
    const val YOLK = "YOLK"
    const val WHITE = "WHITE"

    /** Parte del peso del huevo sin cáscara: la yema es ~1/3, la clara ~2/3. */
    fun fractionOf(part: String): Double = when (part) {
        YOLK -> 1.0 / 3.0
        WHITE -> 2.0 / 3.0
        else -> 1.0
    }

    /** "yemas" / "claras" (lo que el panadero cuenta), o vacío para el huevo entero. */
    fun pluralLabel(part: String): String = when (part) {
        YOLK -> "yemas"
        WHITE -> "claras"
        else -> ""
    }
}

/**
 * Si al escribir este insumo en una receta tiene sentido elegir solo yema o solo clara. Hace
 * falta poder pasarlo de unidades a peso: sin el peso de un huevo no hay peso de la yema.
 */
val Ingredient.separatesIntoYolkAndWhite: Boolean
    get() = usesCountUnits && unitWeightGrams > 0.0 && "huevo" in name.lowercase()

/** Fracción del peso de una unidad que lleva esta línea (1 = entero). */
val RecipeComponent.eggPartFraction: Double get() = EggPart.fractionOf(eggPart)

/**
 * Gramos de inventario por cada gramo de la receta: 3 para la yema (una yema de 17 g se lleva
 * un huevo de 50 g), 1.5 para la clara, 1 para todo lo demás.
 */
val RecipeComponent.stockGramsFactor: Double get() = 1.0 / eggPartFraction

/** Peso de UNA pieza de esta línea: el huevo entero, o solo su yema o su clara. */
fun RecipeComponent.pieceWeightGrams(wholeUnitWeightGrams: Double): Double =
    wholeUnitWeightGrams * eggPartFraction

/** "Huevos (solo yemas)": lo que lee el panadero, para que no eche el huevo entero. */
val RecipeComponent.displayName: String
    get() = EggPart.pluralLabel(eggPart).takeIf { it.isNotEmpty() }
        ?.let { "$ingredientName (solo $it)" }
        ?: ingredientName
