package com.bakery.erp.model

import com.bakery.erp.domain.IngredientGramPrice
import com.bakery.erp.domain.IngredientPriceOrigin
import com.bakery.erp.domain.doughGramCost
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EggPartTest {

    private val huevo = Ingredient(id = "huevo", name = "Huevos", allowedUnits = listOf("unidad"), unitWeightGrams = 51.0)

    private val yema = RecipeComponent(id = "y", ingredientId = "huevo", ingredientName = "Huevos",
        ingredientUnit = "unidad", eggPart = EggPart.YOLK)
    private val clara = yema.copy(id = "c", eggPart = EggPart.WHITE)

    @Test
    fun soloElHuevoSeSepara() {
        assertTrue(huevo.separatesIntoYolkAndWhite)
        assertFalse(huevo.copy(unitWeightGrams = 0.0).separatesIntoYolkAndWhite)
        assertFalse(Ingredient(id = "h", name = "Harina", allowedUnits = listOf("lb")).separatesIntoYolkAndWhite)
    }

    @Test
    fun laYemaPesaSuParteYDescuentaElHuevoEntero() {
        // 10 yemas pesan un tercio de 10 huevos…
        val grams = toGramsOrNull(10.0, "unidad", yema.pieceWeightGrams(51.0))!!
        assertEquals(170.0, grams, 1e-9)
        // …pero al inventario van 10 huevos enteros.
        assertEquals(10.0, gramsToUnitOrNull(grams * yema.stockGramsFactor, "unidad", 51.0)!!, 1e-9)
        // Las claras igual: 10 claras = 10 huevos.
        val claraGrams = toGramsOrNull(10.0, "unidad", clara.pieceWeightGrams(51.0))!!
        assertEquals(10.0, gramsToUnitOrNull(claraGrams * clara.stockGramsFactor, "unidad", 51.0)!!, 1e-9)
    }

    @Test
    fun nombreParaElPanadero() {
        assertEquals("Huevos (solo yemas)", yema.displayName)
        assertEquals("Huevos (solo claras)", clara.displayName)
        assertEquals("Huevos", yema.copy(eggPart = "").displayName)
    }

    @Test
    fun recetaPorTandaDescuentaHuevosEnteros() {
        val recipe = Recipe(id = "r", inputMode = RECIPE_MODE_BATCH, batchYield = 10.0,
            components = listOf(yema.copy(inputQuantity = 6.0), clara.copy(inputQuantity = 4.0)))
        val usage = recipe.batchUsage(1.0, mapOf("huevo" to 51.0))
        // 6 yemas + 4 claras = 10 huevos rotos.
        assertEquals(10 * 51.0, usage.ingredientGrams["huevo"]!!, 1e-9)
    }

    @Test
    fun laYemaCuestaElHuevoEntero() {
        val prices = mapOf(
            "harina" to IngredientGramPrice("harina", 0.01, IngredientPriceOrigin.FORMAT),
            "huevo" to IngredientGramPrice("huevo", 0.02, IngredientPriceOrigin.FORMAT)
        )
        val recipe = Recipe(id = "r", components = listOf(
            RecipeComponent(id = "h", ingredientId = "harina", ingredientName = "Harina", percentage = 100.0, isBase = true),
            yema.copy(percentage = 30.0)
        ))
        val cost = assertNotNull(recipe.doughGramCost(prices))
        // 30% de yema = 90% de huevo entero en costo.
        assertEquals((100 * 0.01 + 30 * 3 * 0.02) / 130.0, cost.costPerGram, 1e-12)
    }
}
