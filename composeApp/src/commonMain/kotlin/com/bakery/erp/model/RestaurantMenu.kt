package com.bakery.erp.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Menú del restaurante, espejo de ComandaYa (`companies/{c}/restaurantMenu/current`).
 *
 * Lo escribe solo el servidor (`functions/restaurantOrders.js`) cada vez que en ComandaYa
 * cambia un platillo. Vive en UN documento con los platillos como texto JSON: abrir la caja
 * cuesta una lectura y no una por platillo, y GitLive no lee listas de objetos.
 *
 * Los precios de acá son **para mostrar**. Al enviar la orden, ComandaYa vuelve a poner el
 * precio con sus propios platillos; la cuenta que se cobra es la que regresa por el puente.
 */
@Serializable
data class RestaurantMenuOption(
    val name: String = "",
    val additionalPrice: Double = 0.0,
    val available: Boolean = true
)

@Serializable
data class RestaurantMenuDish(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val price: Double = 0.0,
    val priceByBranch: Map<String, Double> = emptyMap(),
    val imageUrl: String = "",
    val categoryId: String = "",
    val available: Boolean = true,
    val options: List<RestaurantMenuOption> = emptyList(),
    val station: String = ""
) {
    /** Espejo de `branchPriceOf` (ComandaYa): precio de la sucursal o el general; 0 = lo define la opción. */
    fun priceFor(externalBranchId: String): Double {
        if (price == 0.0) return 0.0
        return priceByBranch[externalBranchId]?.takeIf { it >= 0.0 } ?: price
    }

    /** Categoría de precio: el platillo vale 0 y el precio lo pone la opción que se elija. */
    val needsOption: Boolean get() = price == 0.0
}

@Serializable
data class RestaurantMenuCategory(
    val id: String = "",
    val name: String = "",
    val active: Boolean = true
)

data class RestaurantMenu(
    val dishes: List<RestaurantMenuDish> = emptyList(),
    val categories: List<RestaurantMenuCategory> = emptyList(),
    /** Sucursal de Migando → sucursal de ComandaYa. Solo las que tienen restaurante. */
    val branchMap: Map<String, String> = emptyMap(),
    val takeOrdersEnabled: Boolean = true,
    val version: Long = 0
) {
    fun externalBranchFor(branchId: String): String? = branchMap[branchId]

    fun canTakeOrders(branchId: String): Boolean =
        takeOrdersEnabled && externalBranchFor(branchId) != null && dishes.isNotEmpty()

    /** Categorías con al menos un platillo disponible, en el orden del menú. */
    fun visibleCategories(): List<RestaurantMenuCategory> {
        val used = dishes.filter { it.available }.map { it.categoryId }.toSet()
        return categories.filter { it.active && it.id in used }.sortedBy { it.name.lowercase() }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        /** JSON dañado = menú vacío: la caja simplemente no ofrece el botón, no se cae. */
        fun parseDishes(text: String): List<RestaurantMenuDish> =
            runCatching { json.decodeFromString<List<RestaurantMenuDish>>(text) }.getOrDefault(emptyList())

        fun parseCategories(text: String): List<RestaurantMenuCategory> =
            runCatching { json.decodeFromString<List<RestaurantMenuCategory>>(text) }.getOrDefault(emptyList())
    }
}

/** Un renglón de la orden que se está armando en la caja. */
data class RestaurantOrderLine(
    val key: String,
    val dish: RestaurantMenuDish,
    val quantity: Int,
    val options: List<RestaurantMenuOption> = emptyList(),
    val note: String = ""
) {
    fun unitPrice(externalBranchId: String): Double =
        dish.priceFor(externalBranchId) + options.sumOf { it.additionalPrice }

    fun total(externalBranchId: String): Double = unitPrice(externalBranchId) * quantity
}

/** Clave para juntar el mismo platillo con las mismas opciones y nota en un solo renglón. */
fun restaurantLineKey(dishId: String, options: List<RestaurantMenuOption>, note: String): String =
    listOf(dishId, options.map { it.name.trim() }.sorted().joinToString("+"), note.trim().lowercase())
        .joinToString("|")

/** Agrega al borrador: si ya hay un renglón igual, suma la cantidad (tope 50, el de ComandaYa). */
fun List<RestaurantOrderLine>.plusLine(
    dish: RestaurantMenuDish,
    quantity: Int,
    options: List<RestaurantMenuOption>,
    note: String
): List<RestaurantOrderLine> {
    if (quantity <= 0) return this
    val key = restaurantLineKey(dish.id, options, note)
    val existing = firstOrNull { it.key == key }
    return if (existing != null) {
        map { if (it.key == key) it.copy(quantity = (it.quantity + quantity).coerceAtMost(MAX_RESTAURANT_QTY)) else it }
    } else {
        this + RestaurantOrderLine(key, dish, quantity.coerceAtMost(MAX_RESTAURANT_QTY), options, note.trim())
    }
}

const val MAX_RESTAURANT_QTY = 50
const val MAX_RESTAURANT_LINES = 40

/**
 * ¿Se puede enviar el borrador? null = sí; si no, el motivo para mostrar.
 * Repite lo que valida ComandaYa para no hacer un viaje que va a rebotar.
 */
fun restaurantOrderProblem(lines: List<RestaurantOrderLine>, externalBranchId: String?): String? = when {
    externalBranchId == null -> "Esta sucursal no tiene restaurante en ComandaYa."
    lines.isEmpty() -> "Agregá al menos un platillo."
    lines.size > MAX_RESTAURANT_LINES -> "Máximo $MAX_RESTAURANT_LINES renglones por orden."
    lines.any { !it.dish.available } -> "${lines.first { !it.dish.available }.dish.name} ya no está disponible."
    lines.any { it.unitPrice(externalBranchId) <= 0.0 } ->
        "${lines.first { it.unitPrice(externalBranchId) <= 0.0 }.dish.name}: elegí una opción con precio."
    else -> null
}

/** Lo que ve la cajera después de enviar: el número que le dio cocina. */
data class RestaurantOrderSent(
    val orderId: String,
    val saleId: String,
    val orderNumber: String,
    val total: Double,
    val sentAt: Long
)

/** Los ids de ComandaYa son de Firestore: 20 alfanuméricos. Se genera en el teléfono para que reintentar no duplique. */
fun newRestaurantOrderId(random: kotlin.random.Random = kotlin.random.Random.Default): String {
    val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    return (1..20).map { chars[random.nextInt(chars.length)] }.joinToString("")
}

/** La venta del restaurante tomada en esta caja (y no por un mesero): se puede cancelar desde acá. */
val Sale.isRestaurantOrderFromPos: Boolean get() = externalOrigin == RESTAURANT_ORIGIN_BAKEOS

/** Valor guardado en Firestore y leído por functions: se queda "BAKEOS" aunque la app ahora sea Migando. */
const val RESTAURANT_ORIGIN_BAKEOS = "BAKEOS"
