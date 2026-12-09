package com.bakery.erp.domain

import com.bakery.erp.model.RestaurantMenu
import com.bakery.erp.model.RestaurantOrderLine
import com.bakery.erp.model.RestaurantOrderSent
import kotlinx.coroutines.flow.Flow

/**
 * Órdenes del restaurante (ComandaYa) tomadas desde la caja. Ver `functions/restaurantOrders.js`.
 *
 * Solo hay dos operaciones de verdad y las dos pasan por el servidor, que tiene la clave del
 * puente: enviar a cocina y cancelar. El cobro NO está acá: la cuenta regresa por el puente
 * como cualquier cuenta del restaurante y se cobra con el cobro de siempre.
 */
interface RestaurantOrderRepository {
    /** El menú espejo (un documento). null = la empresa no está conectada a ComandaYa. */
    fun observeMenu(companyId: String): Flow<RestaurantMenu?>

    /**
     * Manda la orden a cocina. [orderId] lo genera la caja una sola vez por orden: si la
     * respuesta se pierde y se reintenta con el mismo id, ComandaYa devuelve la misma orden.
     */
    suspend fun sendOrder(
        companyId: String,
        branchId: String,
        orderId: String,
        customerName: String,
        cashierName: String,
        lines: List<RestaurantOrderLine>
    ): RestaurantOrderSent

    /** Solo mientras la cuenta no se ha cobrado. */
    suspend fun cancelOrder(companyId: String, orderId: String, reason: String, cashierName: String)
}
