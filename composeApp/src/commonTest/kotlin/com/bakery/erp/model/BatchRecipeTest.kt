package com.bakery.erp.model

import com.bakery.erp.domain.IngredientGramPrice
import com.bakery.erp.domain.IngredientPriceOrigin
import com.bakery.erp.domain.productMaterialCost
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BatchRecipeTest {

    // Torta de leche: la bandeja se hace siempre entera y da 35 pedazos.
    private val bandeja = BatchSpec(fullYield = 35.0, unitName = "bandeja")

    private val torta = Recipe(
        id = "torta",
        name = "Torta de leche",
        inputMode = RECIPE_MODE_BATCH,
        batchYield = 35.0,
        batchUnitName = "bandeja",
        components = listOf(
            RecipeComponent(id = "1", productId = "molde", productName = "Pan molde",
                ingredientName = "Pan molde", ingredientUnit = "unidad", inputQuantity = 6.0),
            RecipeComponent(id = "2", ingredientId = "aceite", ingredientName = "Aceite",
                ingredientUnit = "oz", inputQuantity = 4.0),
            RecipeComponent(id = "3", ingredientId = "leche", ingredientName = "Leche",
                ingredientUnit = "lt", inputQuantity = 1.0),
            RecipeComponent(id = "4", ingredientId = "huevo", ingredientName = "Huevo",
                ingredientUnit = "unidad", inputQuantity = 4.0)
        )
    )

    private fun line(productId: String, qty: Double) = ProductionLotLine(
        id = productId, productId = productId, productName = "Torta de leche",
        recipeId = "torta", recipeName = "Torta de leche", plannedQuantity = qty
    )

    @Test
    fun loPedidoSeCompletaABandejasEnteras() {
        assertEquals(35.0, bandeja.roundUp(10.0))
        assertEquals(35.0, bandeja.roundUp(35.0))
        assertEquals(70.0, bandeja.roundUp(50.0))
        assertEquals(0.0, bandeja.roundUp(0.0))
    }

    @Test
    fun loContadoCaeEnLaBandejaMasCercana() {
        assertEquals(1, bandeja.batchesFor(34.0))
        assertEquals(1, bandeja.batchesFor(36.0))
        assertEquals(2, bandeja.batchesFor(70.0))
        assertEquals(2, bandeja.batchesFor(68.0))
        // Aunque se haya pedido poco, si se hizo algo fue al menos una bandeja.
        assertEquals(1, bandeja.batchesFor(10.0))
        assertEquals(0, bandeja.batchesFor(0.0))
    }

    @Test
    fun etiquetas() {
        assertEquals("1 bandeja", bandeja.label(1))
        assertEquals("2 bandejas", bandeja.label(2))
        assertEquals("1 tanda", BatchSpec(35.0).label(1))
    }

    @Test
    fun consumoDeDosBandejas() {
        val usage = torta.batchUsage(batches = 2.0, unitWeightById = mapOf("huevo" to 50.0))
        // 2 bandejas = 12 panes molde, que salen del terminado (no de insumos).
        assertEquals(12.0, usage.productUnits["molde"])
        assertEquals(8 * 28.3495, usage.ingredientGrams["aceite"]!!, 0.01)
        assertEquals(2000.0, usage.ingredientGrams["leche"]!!, 0.01)
        assertEquals(400.0, usage.ingredientGrams["huevo"]!!, 0.01)
        assertTrue(usage.unconvertible.isEmpty())
    }

    @Test
    fun huevoSinPesoNoSeInventa() {
        val usage = torta.batchUsage(batches = 1.0, unitWeightById = emptyMap())
        assertEquals(listOf("Huevo"), usage.unconvertible)
        assertTrue("huevo" !in usage.ingredientGrams)
    }

    @Test
    fun avisoAlArmarElLoteCuandoNoCompletaLaBandeja() {
        // Tres sucursales piden 20 + 15 + 15 = 50: 2 bandejas dan 70, sobran 20.
        val checks = checkRecipeBatchMinimums(
            lines = listOf(line("torta-p", 50.0)),
            recipesById = mapOf("torta" to torta),
            rawWeightResolver = { null }
        )
        val check = assertNotNull(checks.singleOrNull())
        assertTrue(check.isUnderMinimum)
        assertEquals(mapOf("torta-p" to 70.0), check.minimumQuantitiesByProduct())
        assertEquals(mapOf("torta-p" to 20.0), check.extraUnitsByProduct())
        assertEquals("piden 50 · 2 bandejas dan 70", check.progressText())
    }

    @Test
    fun bandejaCompletaNoAvisa() {
        val checks = checkRecipeBatchMinimums(
            lines = listOf(line("torta-p", 70.0)),
            recipesById = mapOf("torta" to torta),
            rawWeightResolver = { null }
        )
        assertTrue(checks.isEmpty())
    }

    @Test
    fun costoPorPedazoIncluyeElPanMolde() {
        val molde = Product(id = "molde", name = "Pan molde", rawWeightGrams = 500.0)
        val masaMolde = Recipe(
            id = "rm", name = "Masa molde",
            components = listOf(RecipeComponent(ingredientId = "harina", ingredientName = "Harina", percentage = 100.0, isBase = true))
        )
        val pedazo = Product(id = "torta-p", name = "Torta de leche")
        val prices = listOf("harina" to 0.01, "aceite" to 0.02, "leche" to 0.005, "huevo" to 0.03)
            .associate { (id, p) -> id to IngredientGramPrice(id, p, IngredientPriceOrigin.FORMAT) }
        val ingredientsById = mapOf("huevo" to Ingredient(id = "huevo", name = "Huevo", unitWeightGrams = 50.0))
        val cost = productMaterialCost(
            pedazo,
            recipeByProduct = mapOf("torta-p" to torta, "molde" to masaMolde),
            recipesById = mapOf("torta" to torta, "rm" to masaMolde),
            preparationsById = emptyMap(),
            ingredientsById = ingredientsById,
            prices = prices,
            productsById = mapOf("molde" to molde, "torta-p" to pedazo)
        )
        // Bandeja: 6 moldes × Q5 + aceite 4 oz + 1 L leche + 4 huevos, ÷ 35.
        val batch = 6 * 500.0 * 0.01 + 4 * 28.3495 * 0.02 + 1000.0 * 0.005 + 200.0 * 0.03
        assertEquals(batch / 35.0, cost.total!!, 0.0001)
        assertTrue(cost.problems.isEmpty())
    }

    // ── Proporcional: paches (receta para 100, se escala a lo pedido) ─────────

    private val olla = BatchSpec(fullYield = 100.0, unitName = "receta", proportional = true)

    @Test
    fun proporcionalEscalaExactoSinRedondear() {
        assertEquals(1.6, olla.factorFor(160.0), 1e-9)
        assertEquals(0.45, olla.factorFor(45.0), 1e-9)
        assertEquals(0.0, olla.factorFor(0.0), 1e-9)
        assertEquals(160.0, olla.piecesFor(1.6), 1e-9)
    }

    @Test
    fun proporcionalNoPideCompletarNiDejaSobrante() {
        assertEquals(160.0, olla.roundUp(160.0), 1e-9)
        val masa = torta.copy(id = "papa", batchYield = 100.0, batchProportional = true)
        val check = checkRecipeBatchMinimums(listOf(line("p1", 160.0).copy(recipeId = "papa")), mapOf("papa" to masa)) { null }
        assertTrue(check.isEmpty())
    }

    @Test
    fun enteraSigueRedondeando() {
        assertEquals(2.0, bandeja.factorFor(70.0), 1e-9)
        assertEquals(1.0, bandeja.factorFor(50.0), 1e-9)
        assertEquals(70.0, bandeja.roundUp(50.0), 1e-9)
    }

    @Test
    fun etiquetaConDecimales() {
        assertEquals("1.6 recetas", olla.label(1.6))
        assertEquals("2 recetas", olla.label(2.0))
        assertEquals("1 receta", olla.label(1.0))
    }

    @Test
    fun consumoProporcional() {
        val masa = torta.copy(batchYield = 100.0, batchProportional = true)
        val usage = masa.batchUsage(batches = 1.5, unitWeightById = mapOf("huevo" to 50.0))
        assertEquals(1500.0, usage.ingredientGrams["leche"]!!, 0.01)
        assertEquals(300.0, usage.ingredientGrams["huevo"]!!, 0.01)
        assertEquals(9.0, usage.productUnits["molde"]!!, 1e-9)
    }

    // ── Misma masa, otro tamaño: el espinazo rinde 60 por receta y el normal 100 ──

    private val masaPapa = torta.copy(
        id = "papa", batchYield = 100.0, batchProportional = true,
        yields = listOf(
            RecipeYield(id = "y1", productId = "pollo"),
            RecipeYield(id = "y2", productId = "espinazo", unitsPerBatch = 60.0)
        )
    )

    @Test
    fun espinazoCuentaComoPacheMasGrande() {
        assertEquals(100.0, masaPapa.recipeUnitsFor("pollo"), 1e-9)
        assertEquals(60.0, masaPapa.recipeUnitsFor("espinazo"), 1e-9)
        // 50 normales + 30 espinazos = media receta + media receta.
        val pieces = masaPapa.recipePiecesFor("pollo", 50.0) + masaPapa.recipePiecesFor("espinazo", 30.0)
        assertEquals(1.0, masaPapa.batchSpec!!.factorFor(pieces), 1e-9)
    }

    @Test
    fun rendimientoPropioSoloEnProporcional() {
        // La bandeja de torta se hace entera: un rendimiento propio no se aplica.
        val entera = masaPapa.copy(batchProportional = false)
        assertEquals(100.0, entera.recipeUnitsFor("espinazo"), 1e-9)
        assertEquals(30.0, entera.recipePiecesFor("espinazo", 30.0), 1e-9)
    }

    @Test
    fun loQueSeCuentaSaleEnFraccionesDeCocina() {
        assertEquals("½", kitchenFraction(0.5))
        assertEquals("¾", kitchenFraction(0.75))
        assertEquals("¾", kitchenFraction(0.8))
        assertEquals("⅓", kitchenFraction(0.3))
        assertEquals("1 ¼", kitchenFraction(1.25))
        assertEquals("2", kitchenFraction(1.95))
        assertEquals("3", kitchenFraction(3.0))
        assertEquals("0.1", kitchenFraction(0.1))
        val chile = RecipeComponent(ingredientId = "chile", ingredientUnit = "unidad", inputQuantity = 0.5)
        assertEquals("¾ unidad", chile.scaledBatchText(1.6))
        val agua = RecipeComponent(ingredientId = "agua", ingredientUnit = "lt", inputQuantity = 0.5)
        assertEquals("0.8 lt", agua.scaledBatchText(1.6))
    }

    @Test
    fun francesDeMermaNoSeDescuenta() {
        val masa = Recipe(
            id = "arroz", inputMode = RECIPE_MODE_BATCH, batchYield = 100.0, batchProportional = true,
            components = listOf(
                RecipeComponent(id = "f", productId = "frances", productName = "Francés",
                    ingredientUnit = "unidad", inputQuantity = 10.0, deductsFromStock = false),
                RecipeComponent(id = "m", productId = "molde", productName = "Pan molde",
                    ingredientUnit = "unidad", inputQuantity = 2.0)
            )
        )
        val usage = masa.batchUsage(1.5, emptyMap())
        assertTrue("frances" !in usage.productUnits)
        assertEquals(3.0, usage.productUnits["molde"]!!, 1e-9)
    }

    @Test
    fun manojoSinPesoSeDescuentaPorUnidad() {
        val maxan = Ingredient(id = "mx", name = "Hojas de maxan", allowedUnits = listOf("unidad"))
        assertEquals(1.0, maxan.countingWeightGrams)
        // Si también se pesa, no se inventa nada.
        assertEquals(0.0, maxan.copy(allowedUnits = listOf("unidad", "lb")).countingWeightGrams)
        val recipe = Recipe(
            id = "r", name = "Paches", inputMode = RECIPE_MODE_BATCH, batchYield = 15.0, batchProportional = true,
            components = listOf(RecipeComponent(id = "c", ingredientId = "mx", ingredientName = "Hojas de maxan",
                ingredientUnit = "unidad", inputQuantity = 2.0))
        )
        val usage = recipe.batchUsage(2.0, mapOf("mx" to maxan.countingWeightGrams))
        assertTrue(usage.unconvertible.isEmpty())
        assertEquals(4.0, gramsToUnitOrNull(usage.ingredientGrams.getValue("mx"), "unidad", maxan.countingWeightGrams))
    }

    // Pan molde por quintal: se pide en tandas y el sistema multiplica (146 por quintal).
    @Test
    fun orderBatchMultipliesWholeBatches() {
        val molde = Recipe(
            id = "molde", name = "Pan Molde", inputMode = RECIPE_MODE_BATCH,
            batchYield = 146.0, batchUnitName = "quintal", orderByBatch = true,
            yields = listOf(RecipeYield(id = "y", productId = "pm", productName = "Pan de molde"))
        )
        val ob = assertNotNull(molde.orderBatchFor("pm"))
        assertEquals(1.0, ob.step)
        assertEquals(438.0, ob.unitsFor(3.0))
        assertEquals(2.0, ob.batchesIn(292.0))
        assertEquals(0.0, ob.batchesIn(0.0))
        assertEquals("2 quintales", ob.label(2.0))
        // Sin la marca, o si se escala a lo pedido, se sigue pidiendo por pieza.
        assertEquals(null, molde.copy(orderByBatch = false).orderBatchFor("pm"))
        assertEquals(null, molde.copy(batchProportional = true).orderBatchFor("pm"))
    }

    // Rosca de panela: una masa, dos tamaños (300 grandes o 600 pequeñas), de ½ en ½ receta, y
    // la masa siempre en recetas enteras.
    @Test
    fun twoSizesOrderInHalvesAndMustCloseWhole() {
        val rosca = Recipe(
            id = "rp", name = "Rosca de panela", inputMode = RECIPE_MODE_BATCH,
            batchYield = 300.0, batchUnitName = "receta", orderByBatch = true,
            yields = listOf(
                RecipeYield(id = "g", productId = "grande", productName = "Grande", unitsPerBatch = 300.0),
                RecipeYield(id = "p", productId = "peq", productName = "Pequeña", unitsPerBatch = 600.0)
            )
        )
        val g = assertNotNull(rosca.orderBatchFor("grande"))
        val p = assertNotNull(rosca.orderBatchFor("peq"))
        assertEquals(0.5, g.step)
        assertEquals(150.0, g.unitsFor(0.5))
        assertEquals(300.0, p.unitsFor(0.5))
        assertEquals("½ receta", g.label(0.5))
        assertEquals("1½ recetas", g.label(1.5))
        val byProduct = mapOf("grande" to g, "peq" to p)
        // ½ + ½ = 1 receta: cierra.
        val one = batchTotalOf(mapOf("grande" to 150.0, "peq" to 300.0), byProduct)
        assertEquals(1.0, one, 1e-9)
        assertEquals(0.0, missingToWhole(one))
        // Solo ½ pequeña: falta ½.
        assertEquals(0.5, missingToWhole(batchTotalOf(mapOf("peq" to 300.0), byProduct)), 1e-9)
        // El lote escala la masa a 1 receta con los dos tamaños juntos.
        val pieces = rosca.recipePiecesFor("grande", 150.0) + rosca.recipePiecesFor("peq", 300.0)
        assertEquals(1.0, assertNotNull(rosca.batchSpec).factorFor(pieces))
    }

    @Test
    fun laEsponjaSeLeRestaALaTanda() {
        // Pan molde: 1 quintal = 100 lb harina + 47 lb agua. Esponja de 30 lb harina + 18 lb agua.
        val molde = Recipe(
            id = "molde", name = "Pan Molde", inputMode = RECIPE_MODE_BATCH, batchYield = 146.0,
            components = listOf(
                RecipeComponent(id = "1", ingredientId = "harina", ingredientName = "Harina",
                    ingredientUnit = "lb", inputQuantity = 100.0),
                RecipeComponent(id = "2", ingredientId = "agua", ingredientName = "Agua",
                    ingredientUnit = "lb", inputQuantity = 47.0),
                RecipeComponent(id = "3", ingredientId = "sal", ingredientName = "Sal",
                    ingredientUnit = "oz", inputQuantity = 32.0)
            )
        )
        val esponja = Preparation(
            id = "esp", name = "Esponja pan molde",
            ingredients = listOf(
                PreparationIngredient(ingredientId = "harina", quantityPerBatch = 30.0, unit = "lb"),
                PreparationIngredient(ingredientId = "agua", quantityPerBatch = 18.0, unit = "lb")
            )
        )
        val lb = assertNotNull(toGramsOrNull(1.0, "lb", 0.0))
        // Se usó la esponja entera (48 lb).
        val usage = molde.batchUsage(1.0, emptyMap()).minusSponge(esponja.contributionGrams(48.0 * lb))
        assertEquals(70.0, usage.ingredientGrams.getValue("harina") / lb, 1e-6)
        assertEquals(29.0, usage.ingredientGrams.getValue("agua") / lb, 1e-6)
        // Lo que la esponja no trae no cambia.
        assertEquals(2.0, usage.ingredientGrams.getValue("sal") / lb, 1e-6)
        // Sin esponja, igual que antes.
        assertEquals(100.0, molde.batchUsage(1.0, emptyMap()).minusSponge(emptyMap()).ingredientGrams.getValue("harina") / lb, 1e-6)
    }
}
