package com.bakery.erp.presentation.reports.branchsupply

import com.bakery.erp.domain.DispatchRepository
import com.bakery.erp.domain.ProductionRepository
import com.bakery.erp.model.BranchSupplyReport
import com.bakery.erp.model.DispatchNote
import com.bakery.erp.model.ProductionOrder
import com.bakery.erp.model.ProductionOrderStatus
import com.bakery.erp.model.buildBranchSupplyReport
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Lo que una planta le mandó a la sucursal. Se separa por planta porque cada una tiene
 * sus turnos y sus viajes: mezclarlas en una tabla juntaba columnas de turnos que no
 * tienen nada que ver entre sí y hacía la lista interminable.
 */
data class PlantSupply(
    val plantId: String,
    val plantName: String,
    val report: BranchSupplyReport,
    /** Pedidos del período a esta planta (no cancelados). */
    val orderCount: Int,
    /** Los pedidos de esta planta: con ellos se separan sus notas (auditoría del pan). */
    val orderIds: Set<String> = emptySet()
)

/** Lo que el reporte necesita de un conjunto de pedidos, ya leído de Firestore. */
internal data class BranchSupplyData(
    val plants: List<PlantSupply>,
    /** Las notas leídas, con sus líneas: la auditoría del pan las reusa sin volver a leerlas. */
    val notes: List<DispatchNote> = emptyList()
)

/**
 * Lee pedidos, notas y turnos de las plantas y arma el reporte. Lo usan la Auditoría
 * del pan y la sección "Seguimiento" del detalle de un pedido: la misma lectura,
 * para que las dos pantallas no puedan decir cosas distintas del mismo pedido.
 */
internal suspend fun loadBranchSupplyData(
    companyId: String,
    orders: List<ProductionOrder>,
    productionRepository: ProductionRepository,
    dispatchRepository: DispatchRepository,
    soldByProduct: Map<String, Double>?
): BranchSupplyData = coroutineScope {
    val live = orders.filter { it.status != ProductionOrderStatus.CANCELLED }
    if (live.isEmpty()) return@coroutineScope BranchSupplyData(emptyList())

    val linesDeferred = live.map { o -> async { o.id to productionRepository.getOrderLines(companyId, o.id) } }
    // Una consulta por pedido (por `sourceOrderId`, con índice de igualdad) en vez de
    // traer la colección entera de notas: un día son 1–2 pedidos, un mes ~30.
    val notesDeferred = live.map { o ->
        async {
            dispatchRepository.getNotesForOrder(companyId, o.id).map { header ->
                async { dispatchRepository.getNote(companyId, header.id) ?: header }
            }.awaitAll()
        }
    }
    val plantIds = live.map { it.producingBranchId }.distinct()
    val shiftsDeferred = plantIds.map { id ->
        async { id to runCatching { productionRepository.getShiftsForBranch(companyId, id) }.getOrDefault(emptyList()) }
    }

    val orderLines = linesDeferred.awaitAll().toMap()
    val notes: List<DispatchNote> = notesDeferred.awaitAll().flatten()
    val shiftsByPlant = shiftsDeferred.awaitAll().toMap()

    val activeShiftCount = shiftsByPlant.mapValues { (_, shifts) -> shifts.count { it.active } }
    val shiftOrder = shiftsByPlant.values.flatten().associate { it.id to it.dispatchOrder }
    val ordersById = live.associateBy { it.id }

    val plants = live.groupBy { it.producingBranchId }.map { (plantId, plantOrders) ->
        val ids = plantOrders.map { it.id }.toSet()
        PlantSupply(
            plantId = plantId,
            plantName = plantOrders.first().producingBranchName.ifBlank { "Planta" },
            report = buildBranchSupplyReport(
                // Solo los pedidos de esta planta; las notas se filtran solas por `sourceOrderId`.
                orderLines = orderLines.filterKeys { it in ids },
                notes = notes,
                soldByProduct = soldByProduct,
                shiftOrder = shiftOrder,
                expectedShiftsForOrder = { orderId ->
                    val order = ordersById[orderId]
                    // Pedido sin turno a una planta de dos turnos = se reparte en dos notas.
                    if (order != null && order.shiftId.isEmpty() && (activeShiftCount[order.producingBranchId] ?: 0) == 2) 2 else 1
                }
            ),
            orderCount = plantOrders.size,
            orderIds = ids
        )
    }.sortedBy { it.plantName }
    BranchSupplyData(plants, notes)
}
