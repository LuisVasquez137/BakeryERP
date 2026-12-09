package com.bakery.erp.data

import com.bakery.erp.domain.RestaurantOrderRepository
import com.bakery.erp.model.RestaurantMenu
import com.bakery.erp.model.RestaurantOrderLine
import com.bakery.erp.model.RestaurantOrderSent
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.functions.functions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlin.time.Clock

class FirebaseRestaurantOrderRepository(
    private val firestore: FirebaseFirestore
) : RestaurantOrderRepository {

    // Misma región que functions/restaurantOrders.js.
    private val functions by lazy { Firebase.functions("us-central1") }

    override fun observeMenu(companyId: String): Flow<RestaurantMenu?> =
        // Un solo documento: una lectura al abrir y una por cada cambio del menú en ComandaYa.
        firestore.document("companies/$companyId/restaurantMenu/current").snapshots.map { d ->
            if (!d.exists) return@map null
            fun str(f: String) = runCatching { d.get<String?>(f) }.getOrNull().orEmpty()
            RestaurantMenu(
                dishes = RestaurantMenu.parseDishes(str("dishesJson")),
                categories = RestaurantMenu.parseCategories(str("categoriesJson")),
                branchMap = runCatching { d.get<Map<String, String>?>("bakeosBranchMap") }.getOrNull().orEmpty(),
                takeOrdersEnabled = runCatching { d.get<Boolean?>("takeOrdersEnabled") }.getOrNull() ?: true,
                // El servidor escribe enteros; en JS llegan como Double.
                version = runCatching { d.get<Long?>("version") }.getOrNull()
                    ?: runCatching { d.get<Double?>("version")?.toLong() }.getOrNull() ?: 0L
            )
        }

    override suspend fun sendOrder(
        companyId: String,
        branchId: String,
        orderId: String,
        customerName: String,
        cashierName: String,
        lines: List<RestaurantOrderLine>
    ): RestaurantOrderSent {
        val r = functions.httpsCallable("enviarOrdenRestaurante").invoke(
            SendRequest(
                companyId = companyId,
                branchId = branchId,
                orderId = orderId,
                customerName = customerName.trim(),
                cashierName = cashierName.trim(),
                // Sin precio: lo pone ComandaYa.
                lines = lines.map { l ->
                    LinePayload(l.dish.id, l.quantity, l.options.map { it.name }, l.note)
                }
            )
        ).data<SendResponse>()
        return RestaurantOrderSent(
            orderId = r.orderId,
            saleId = r.saleId,
            orderNumber = r.orderNumber,
            total = r.total,
            sentAt = Clock.System.now().toEpochMilliseconds()
        )
    }

    override suspend fun cancelOrder(companyId: String, orderId: String, reason: String, cashierName: String) {
        functions.httpsCallable("cancelarOrdenRestaurante")
            .invoke(CancelRequest(companyId, orderId, reason.trim(), cashierName.trim()))
    }

    @Serializable
    private data class LinePayload(val dishId: String, val qty: Int, val options: List<String>, val note: String)

    @Serializable
    private data class SendRequest(
        val companyId: String,
        val branchId: String,
        val orderId: String,
        val customerName: String,
        val cashierName: String,
        val lines: List<LinePayload>
    )

    @Serializable
    private data class SendResponse(
        val orderId: String = "",
        val saleId: String = "",
        val orderNumber: String = "",
        val total: Double = 0.0,
        val alreadyExisted: Boolean = false
    )

    @Serializable
    private data class CancelRequest(
        val companyId: String,
        val orderId: String,
        val reason: String,
        val cashierName: String
    )
}
