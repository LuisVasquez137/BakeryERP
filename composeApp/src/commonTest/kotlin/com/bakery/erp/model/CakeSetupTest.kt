package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Masa → bizcocho → pastel: avisos del form, el lote al día y el mapa de pastelería. */
class CakeSetupTest {

    private val vainilla = Preparation(id = "vai", name = "Premezcla vainilla", usage = PreparationUsage.BATTER)
    private val redondo = Preparation(
        id = "red", name = "Bizcocho redondo", usage = PreparationUsage.BASE,
        batterPreparationId = "vai", batterPreparationName = "Premezcla vainilla", batterGramsPerUnit = 623.7
    )
    private val plancha = Preparation(
        id = "pla", name = "Plancha", usage = PreparationUsage.BASE,
        batterPreparationId = "vai", batterGramsPerUnit = 2693.0
    )
    private val sinMasa = Preparation(id = "sm", name = "Molde sin masa", usage = PreparationUsage.BASE)
    private val concha = Preparation(id = "con", name = "Concha", usage = PreparationUsage.DECORATION)
    private val bases = listOf(redondo, plancha, sinMasa).associateBy { it.id }

    private fun cake(id: String, vararg decos: ProductDecoration) =
        Product(id = id, name = id, category = "Pastelería", decorations = decos.toList())

    private val frutas = cake("frutas", ProductDecoration(preparationId = "red", unitsPerProduct = 1.0))
    private val porcion = cake("porcion", ProductDecoration(preparationId = "pla", unitsPerProduct = 1.0 / 30))
    private val coco = cake("coco")

    @Test
    fun bizcochoEnEdicionSigueSiendoBizcocho() {
        // Al borrar el "1" para escribir 24, unitsPerProduct queda en 0: sigue siendo el bizcocho.
        val typing = ProductDecoration(preparationId = "pla", unitsPerProduct = 0.0)
        assertTrue(typing.isCakeBase(bases))
        assertTrue(!ProductDecoration(preparationId = "con", gramsPerUnit = 20.0).isCakeBase(bases))
        assertEquals(30, porcion.decorations.first().portionsPerBase())
    }

    @Test
    fun avisos() {
        assertEquals(setOf(CakeIssue.NO_BASE_NO_RECIPE), cakeIssues(coco, bases, emptyList()))
        assertEquals(emptySet(), cakeIssues(frutas, bases, emptyList()))
        assertEquals(setOf(CakeIssue.BASE_AND_RECIPE), cakeIssues(frutas, bases, listOf("Vainilla")))
        val malo = cake("malo", ProductDecoration(preparationId = "sm", unitsPerProduct = 1.0))
        assertEquals(setOf(CakeIssue.BASE_UNCONFIGURED), cakeIssues(malo, bases, emptyList()))
        // La porción que se corta en tienda no necesita bizcocho.
        assertEquals(emptySet(), cakeIssues(coco.copy(portionOfProductId = "x"), bases, emptyList()))
    }

    @Test
    fun loteTomaElBizcochoDeHoy() {
        val gramos = ProductionLotDecoration(preparationId = "con", gramsPerUnit = 20.0, batchId = "b1")
        // El lote se creó cuando el coco no tenía bizcocho.
        val line = ProductionLotLine(productId = "coco", decorationsSnapshot = listOf(gramos))
        val liveCoco = coco.copy(decorations = listOf(ProductDecoration(preparationId = "red", unitsPerProduct = 1.0)))
        val fresh = line.withLiveCakeBases(liveCoco, bases)
        assertEquals(listOf("con", "red"), fresh.decorationsSnapshot.map { it.preparationId })
        assertEquals("b1", fresh.decorationsSnapshot.first().batchId)
        // Sin cambios, la misma línea (no dispara recomposición ni guardado).
        assertSame(fresh, fresh.withLiveCakeBases(liveCoco, bases))
        // Pedido especial: no se toca.
        val special = line.copy(isSpecial = true)
        assertSame(special, special.withLiveCakeBases(liveCoco, bases))
    }

    @Test
    fun mapaDePasteleria() {
        val map = cakeMap(
            preparations = listOf(vainilla, redondo, plancha, sinMasa, concha),
            products = listOf(frutas, porcion, coco, cake("cheese")),
            recipeNamesByProduct = mapOf("cheese" to listOf("Cheese cake"))
        )
        assertEquals(1, map.batters.size)
        assertEquals("Premezcla vainilla", map.batters[0].batterName)
        assertEquals(listOf("Bizcocho redondo", "Plancha"), map.batters[0].bases.map { it.base.name })
        assertEquals(listOf("frutas"), map.batters[0].bases[0].cakes.map { it.first.id })
        assertEquals(listOf("Molde sin masa"), map.basesWithoutBatter.map { it.base.name })
        // El cheese cake tiene receta propia: no está suelto.
        assertEquals(listOf("coco"), map.looseCakes.map { it.id })
        assertTrue(map.inRecipeToo.isEmpty())
    }
}
