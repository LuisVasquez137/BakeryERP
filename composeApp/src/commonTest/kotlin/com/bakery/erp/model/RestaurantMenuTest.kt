package com.bakery.erp.model

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestaurantMenuTest {

    private val pollo = RestaurantMenuDish(
        id = "pollo", name = "Pollo frito", price = 35.0, priceByBranch = mapOf("CY_BOMB" to 38.0),
        categoryId = "almuerzos",
        options = listOf(RestaurantMenuOption("Crema ", 3.0), RestaurantMenuOption("Picante", 0.0, available = false))
    )
    private val licuado = RestaurantMenuDish(
        id = "licuado", name = "Licuado", price = 0.0,
        options = listOf(RestaurantMenuOption("Grande", 15.0))
    )

    @Test
    fun precioDeLaSucursalOElGeneral() {
        assertEquals(38.0, pollo.priceFor("CY_BOMB"))
        assertEquals(35.0, pollo.priceFor("CY_DEMO"))
        assertEquals(0.0, licuado.priceFor("CY_BOMB"))
        assertTrue(licuado.needsOption)
    }

    @Test
    fun leeElJsonQueEscribeElServidor() {
        val json = """[{"id":"pollo","name":"Pollo frito","price":35,"priceByBranch":{"CY_BOMB":38},
            "imageUrl":"","categoryId":"c1","available":true,
            "options":[{"name":"Crema ","additionalPrice":3,"available":true}],"station":"KITCHEN","extra":1}]"""
        val dishes = RestaurantMenu.parseDishes(json)
        assertEquals(1, dishes.size)
        assertEquals(38.0, dishes[0].priceFor("CY_BOMB"))
        assertEquals(3.0, dishes[0].options[0].additionalPrice)
        assertEquals(emptyList(), RestaurantMenu.parseDishes("{roto"))
        assertEquals(emptyList(), RestaurantMenu.parseCategories(""))
    }

    @Test
    fun soloSucursalesConRestauranteYConMenu() {
        val menu = RestaurantMenu(dishes = listOf(pollo), branchMap = mapOf("bk_bomb" to "CY_BOMB"))
        assertTrue(menu.canTakeOrders("bk_bomb"))
        assertFalse(menu.canTakeOrders("bk_pacaja"))
        assertFalse(menu.copy(takeOrdersEnabled = false).canTakeOrders("bk_bomb"))
        assertFalse(menu.copy(dishes = emptyList()).canTakeOrders("bk_bomb"))
    }

    @Test
    fun categoriasSoloConPlatillosDisponibles() {
        val menu = RestaurantMenu(
            dishes = listOf(pollo, pollo.copy(id = "x", categoryId = "bebidas", available = false)),
            categories = listOf(
                RestaurantMenuCategory("bebidas", "Bebidas"),
                RestaurantMenuCategory("almuerzos", "Almuerzos"),
                RestaurantMenuCategory("viejos", "Viejos", active = false)
            )
        )
        assertEquals(listOf("almuerzos"), menu.visibleCategories().map { it.id })
    }

    @Test
    fun mismoPlatilloConLasMismasOpcionesSeJunta() {
        val crema = listOf(pollo.options[0])
        var lines = emptyList<RestaurantOrderLine>()
            .plusLine(pollo, 1, crema, "")
            .plusLine(pollo, 2, crema, " ")
            .plusLine(pollo, 1, emptyList(), "")
            .plusLine(pollo, 1, crema, "sin cebolla")
        assertEquals(3, lines.size)
        assertEquals(3, lines.first().quantity)
        assertEquals(41.0 * 3, lines.first().total("CY_BOMB"))
        lines = lines.plusLine(pollo, 100, crema, "")
        assertEquals(MAX_RESTAURANT_QTY, lines.first().quantity)
        assertEquals(lines, lines.plusLine(pollo, 0, crema, ""))
    }

    @Test
    fun problemasAntesDeEnviar() {
        val ok = emptyList<RestaurantOrderLine>().plusLine(pollo, 1, emptyList(), "")
        assertNull(restaurantOrderProblem(ok, "CY_BOMB"))
        assertNotNull(restaurantOrderProblem(ok, null))
        assertNotNull(restaurantOrderProblem(emptyList(), "CY_BOMB"))
        val sinOpcion = emptyList<RestaurantOrderLine>().plusLine(licuado, 1, emptyList(), "")
        assertTrue(restaurantOrderProblem(sinOpcion, "CY_BOMB")!!.contains("opción"))
        val conOpcion = emptyList<RestaurantOrderLine>().plusLine(licuado, 1, licuado.options, "")
        assertNull(restaurantOrderProblem(conOpcion, "CY_BOMB"))
        val agotado = emptyList<RestaurantOrderLine>().plusLine(pollo.copy(available = false), 1, emptyList(), "")
        assertTrue(restaurantOrderProblem(agotado, "CY_BOMB")!!.contains("disponible"))
    }

    @Test
    fun idDeOrdenComoElDeFirestore() {
        val id = newRestaurantOrderId(Random(7))
        assertEquals(20, id.length)
        assertTrue(id.all { it.isLetterOrDigit() })
        assertTrue(newRestaurantOrderId() != newRestaurantOrderId())
    }

    @Test
    fun soloLaQueTomoUnaCajaSeCancelaDesdeAca() {
        assertTrue(Sale(externalOrigin = RESTAURANT_ORIGIN_BAKEOS).isRestaurantOrderFromPos)
        assertFalse(Sale().isRestaurantOrderFromPos)
    }
}
