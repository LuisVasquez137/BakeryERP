package com.bakery.erp.presentation.production

import com.bakery.erp.model.Preparation
import com.bakery.erp.model.PreparationUsage
import com.bakery.erp.model.Product
import com.bakery.erp.model.ProductDecoration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Grupo en que se ve cada producto: receta → masa del bizcocho → producto base → categoría. */
class MasaGroupRefsTest {

    private val chocolate = Preparation(id = "choc", name = "Premezcla chocolate", usage = PreparationUsage.BATTER)
    private val moldeChoc = Preparation(
        id = "mchoc", name = "Bizcocho chocolate", usage = PreparationUsage.BASE,
        batterPreparationId = "choc", batterPreparationName = "viejo"
    )
    private val preps = listOf(chocolate, moldeChoc)

    private fun cake(id: String, category: String = "Pastelería", vararg decos: ProductDecoration) =
        Product(id = id, name = id, category = category, decorations = decos.toList())

    private val onChocolate = ProductDecoration(preparationId = "mchoc", preparationName = "Bizcocho chocolate", unitsPerProduct = 1.0)

    @Test
    fun recetaMandaSobreTodo() {
        val recipes = mapOf("frances" to RecipeRef("r1", "Francés"))
        val refs = buildMasaGroupRefs(recipes, listOf(Product(id = "frances", category = "Panadería")), preps)
        assertEquals("r1", refs["frances"]?.id)
    }

    @Test
    fun pastelSobreBizcochoVaConLaMasaDelBizcocho() {
        val refs = buildMasaGroupRefs(emptyMap(), listOf(cake("selva", "Pastelería", onChocolate)), preps)
        assertEquals("bake:choc", refs["selva"]?.id)
        assertEquals("Premezcla chocolate", refs["selva"]?.name)
    }

    @Test
    fun porcionToma_el_grupo_del_entero() {
        val whole = cake("tl", "Pastelería", onChocolate)
        val portion = Product(id = "tlp", name = "porción", category = "", portionOfProductId = "tl")
        val refs = buildMasaGroupRefs(emptyMap(), listOf(whole, portion), preps)
        assertEquals("bake:choc", refs["tlp"]?.id)
    }

    @Test
    fun sinRecetaNiBizcochoVaPorCategoria() {
        val refs = buildMasaGroupRefs(emptyMap(), listOf(cake("pie"), cake("pan", "Panadería")), preps)
        assertEquals("cat:Pastelería", refs["pie"]?.id)
        // Pan sin receta queda en "Otros productos": así se nota que le falta su receta.
        assertNull(refs["pan"])
    }

    @Test
    fun bizcochoSinMasaNoInventaGrupo() {
        val moldeSinMasa = Preparation(id = "sm", name = "Molde", usage = PreparationUsage.BASE)
        val deco = ProductDecoration(preparationId = "sm", unitsPerProduct = 1.0)
        val refs = buildMasaGroupRefs(emptyMap(), listOf(cake("x", "Pastelería", deco)), preps + moldeSinMasa)
        assertEquals("cat:Pastelería", refs["x"]?.id)
    }
}
