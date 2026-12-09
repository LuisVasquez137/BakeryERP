package com.bakery.erp.model

import com.bakery.erp.util.fmtTrim

/**
 * Un platillo del restaurante (ComandaYa) y el pan del mostrador que lleva (oct 2026).
 *
 * La cocina toma el pirujo del chicken sandwich del mostrador; sin esto el conteo de cierre lo
 * ve como faltante. Al llegar la cuenta, el servidor (`functions/externalSales.js` +
 * `restaurantBread.js`) descuenta [breads] × cantidad del inventario de tienda de la sucursal
 * como [FinishedMovementType.CONSUMO_RESTAURANTE].
 *
 * Firestore `companies/{c}/restaurantDishes/{externalItemId}`. El id es el del platillo en
 * ComandaYa, no el nombre: renombrarlo allá no rompe el vínculo. El servidor crea el documento
 * la primera vez que llega el platillo ([dishName], [lastSeenAt]) y Migando solo escribe el pan,
 * en arreglos paralelos (GitLive no guarda listas de objetos).
 */
data class RestaurantDish(
    val externalItemId: String = "",
    val dishName: String = "",
    val breads: List<RestaurantDishBread> = emptyList(),
    /** Última vez que llegó en una cuenta: los que ya no se venden se van al fondo. */
    val lastSeenAt: Long = 0L,
    /**
     * Cuándo alguien lo revisó en "Pan en platillos" (le puso pan o dijo "No lleva pan"). 0 = no
     * lo ha visto nadie. Sin esto "sin pan" mezclaba el caldo (no lleva) con el platillo nuevo
     * que nadie ha revisado, y los nuevos se escapaban (nov 2026: 12 cuentas sin descontar).
     */
    val reviewedAt: Long = 0L
) {
    val hasBread: Boolean get() = breads.any { it.quantity > 0.0 }
    /** Llegó y nadie ha dicho todavía si lleva pan. */
    val needsReview: Boolean get() = !hasBread && reviewedAt <= 0L
}

/**
 * Un pan del platillo: un producto exacto ([productId]) o, si [groupId] no está vacío, un grupo de
 * precio ("Pan pequeño" → 1 de Pan Q0.50, cualquiera). El de grupo no descuenta ningún pan al
 * llegar la cuenta: el servidor lo anota en la cuenta y lo reparte el conteo de cierre, como la
 * venta por grupo (nov 2026). En grupo, [productName] es el nombre del grupo.
 */
data class RestaurantDishBread(
    val productId: String = "",
    val productName: String = "",
    /** Panes por platillo. */
    val quantity: Double = 0.0,
    val groupId: String = ""
) {
    val isGroup: Boolean get() = groupId.isNotEmpty()
    /** Clave única dentro del platillo (un producto y un grupo nunca chocan). */
    val key: String get() = if (isGroup) "grp_$groupId" else productId
}

/** "1 Pirujo con punta · 2 Pan molde". */
fun RestaurantDish.breadSummary(): String =
    breads.filter { it.quantity > 0.0 }.joinToString(" · ") {
        "${it.quantity.fmtTrim()} ${it.productName}" + if (it.isGroup) " (cualquiera)" else ""
    }
