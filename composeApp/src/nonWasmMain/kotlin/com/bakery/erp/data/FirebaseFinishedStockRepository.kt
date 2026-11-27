package com.bakery.erp.data

import com.bakery.erp.domain.FinishedStockRepository
import com.bakery.erp.domain.report.MermaReasonStat
import com.bakery.erp.domain.report.ProductMovementStat
import com.bakery.erp.domain.report.StockMovementSummary
import com.bakery.erp.model.FinishedMovementReference
import com.bakery.erp.model.FinishedMovementType
import com.bakery.erp.model.FinishedProductStock
import com.bakery.erp.model.FinishedStockMovement
import com.bakery.erp.model.PortioningRequest
import com.bakery.erp.model.TransformationRequest
import com.bakery.erp.model.transformationError
import com.bakery.erp.model.transformationMovements
import com.bakery.erp.model.finishedStockDocId
import com.bakery.erp.model.portioningError
import com.bakery.erp.model.portioningMovements
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.toMilliseconds
import dev.gitlive.firebase.firestore.where
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class FirebaseFinishedStockRepository(
    private val firestore: FirebaseFirestore
) : FinishedStockRepository {

    private fun stocksCol(companyId: String) =
        firestore.collection("companies/$companyId/finishedStocks")

    private fun movementsCol(companyId: String) =
        firestore.collection("companies/$companyId/finishedMovements")

    override suspend fun getStock(
        companyId: String, branchId: String, productId: String
    ): FinishedProductStock? {
        val doc = stocksCol(companyId).document(finishedStockDocId(branchId, productId)).get()
        return if (doc.exists) doc.toStock() else null
    }

    override suspend fun getStocksForBranch(
        companyId: String, branchId: String
    ): List<FinishedProductStock> =
        stocksCol(companyId).where { "branchId" equalTo branchId }.get().documents
            .map { it.toStock() }

    override fun observeStocksForBranch(
        companyId: String, branchId: String
    ): Flow<List<FinishedProductStock>> =
        // Solo la sucursal, filtrada en el servidor. Escuchar la colección entera (todas las
        // sucursales) hacía que CADA venta de cualquier caja de la empresa re-leyera cientos de
        // existencias en todas las tablets: la caja se trababa 1-2 s varias veces por minuto.
        stocksCol(companyId).where { "branchId" equalTo branchId }.snapshots.map { snapshot ->
            snapshot.documents.map { it.toStock() }.filter { it.branchId == branchId }
        }

    override suspend fun getMovementsForProduct(
        companyId: String, branchId: String, productId: String,
        fromMillis: Long?, untilMillis: Long?
    ): List<FinishedStockMovement> {
        // Dos igualdades: Firestore las resuelve con los índices de un campo, sin índice
        // compuesto. Antes se leía el Kardex de TODA la empresa para mostrar un producto.
        val all = movementsCol(companyId)
            .where { "branchId" equalTo branchId }
            .where { "productId" equalTo productId }
            .get().documents
            .map { it.toMovement() }
        return all
            .filter { fromMillis == null || it.createdAt >= fromMillis }
            .filter { untilMillis == null || it.createdAt <= untilMillis }
            .sortedByDescending { it.createdAt }
    }

    /**
     * Leer, calcular y escribir van en UNA transacción: dos cajas de la misma sucursal que
     * venden el mismo pan a la vez (o una venta mientras se recibe el despacho) leían el
     * mismo saldo y la segunda escritura pisaba a la primera — un descuento perdido y el
     * stock inflado hasta el siguiente conteo. Firestore reintenta la función si el
     * documento cambió entre la lectura y la escritura, por eso aquí no hay efectos fuera
     * de la transacción. El movimiento del Kardex va adentro: o quedan los dos o ninguno.
     */
    override suspend fun applyMovement(companyId: String, movement: FinishedStockMovement) {
        val docId = finishedStockDocId(movement.branchId, movement.productId)
        val stockRef = stocksCol(companyId).document(docId)
        // El id del movimiento se fija afuera: un reintento reescribe el MISMO documento.
        val moveRef = movementsCol(companyId).document
        firestore.runTransaction {
            val snap = get(stockRef)
            val current = if (snap.exists) snap.toStock() else null
            val now = Clock.System.now().toEpochMilliseconds()
            val stock = nextStock(docId, current, movement, now)
            set(stockRef, stock.toMap())
            val finalMove = movement.copy(
                id = moveRef.id,
                createdAt = if (movement.createdAt == 0L) now else movement.createdAt
            )
            set(moveRef, finalMove.toMap())
        }
    }

    override suspend fun applyMovementOnce(
        companyId: String,
        movementId: String,
        movement: FinishedStockMovement
    ): Boolean {
        val docId = finishedStockDocId(movement.branchId, movement.productId)
        val stockRef = stocksCol(companyId).document(docId)
        val moveRef = movementsCol(companyId).document(movementId)
        return firestore.runTransaction {
            // Las lecturas antes que las escrituras (regla de las transacciones).
            val already = get(moveRef).exists
            if (already) return@runTransaction false
            val snap = get(stockRef)
            val current = if (snap.exists) snap.toStock() else null
            val now = Clock.System.now().toEpochMilliseconds()
            set(stockRef, nextStock(docId, current, movement, now).toMap())
            set(moveRef, movement.copy(
                id = movementId,
                createdAt = if (movement.createdAt == 0L) now else movement.createdAt
            ).toMap())
            true
        }
    }

    private fun nextStock(
        docId: String,
        current: FinishedProductStock?,
        movement: FinishedStockMovement,
        now: Long
    ): FinishedProductStock {
        val newQty: Double
        val newAvgCost: Double
        if (movement.quantity > 0) {
            // Ingreso: recalcular costo promedio ponderado.
            val totalValueBefore = (current?.currentStock ?: 0.0) * (current?.avgUnitCost ?: 0.0)
            val totalValueIncoming = movement.quantity * movement.unitPriceAtMovement
            newQty = (current?.currentStock ?: 0.0) + movement.quantity
            newAvgCost = if (newQty > 0) (totalValueBefore + totalValueIncoming) / newQty
                         else movement.unitPriceAtMovement
        } else {
            // Salida: stock baja, costo promedio se mantiene.
            newQty = (current?.currentStock ?: 0.0) + movement.quantity
            newAvgCost = current?.avgUnitCost ?: 0.0
        }

        return FinishedProductStock(
            id = docId,
            branchId = movement.branchId,
            branchName = movement.branchName,
            productId = movement.productId,
            productName = movement.productName,
            currentStock = newQty,
            avgUnitCost = newAvgCost,
            updatedAt = now
        )
    }

    override suspend fun applyPortioning(companyId: String, request: PortioningRequest): Int {
        val wholeStock = getStock(companyId, request.branchId, request.portion.portionOfProductId)
        portioningError(request, wholeStock)?.let { throw IllegalStateException(it) }
        // El id de un documento nuevo solo como llave común de las dos puntas del corte.
        val referenceId = movementsCol(companyId).document.id
        // En serie: applyMovement lee-modifica-escribe, y el orden importa (ver portioningMovements).
        portioningMovements(request, wholeStock!!, referenceId).forEach { applyMovement(companyId, it) }
        return request.totalPortions
    }

    override suspend fun applyTransformation(
        companyId: String,
        request: TransformationRequest,
        extrasCost: Double
    ): String {
        val sourceStock = getStock(companyId, request.branchId, request.product.transformFromProductId)
        transformationError(request, sourceStock)?.let { throw IllegalStateException(it) }
        val referenceId = movementsCol(companyId).document.id
        // En serie, primero sale el original (ver transformationMovements).
        transformationMovements(request, sourceStock!!, extrasCost, referenceId).forEach { applyMovement(companyId, it) }
        return referenceId
    }

    override suspend fun restaurantConsumptionCostInRange(
        companyId: String, fromMillis: Long, untilMillis: Long
    ): Map<String, Double> =
        // Un solo filtro de igualdad (sin índice compuesto); las fechas en memoria (CLAUDE.md).
        movementsCol(companyId).where { "type" equalTo FinishedMovementType.CONSUMO_RESTAURANTE }.get().documents
            .map { it.toMovement() }
            .filter { it.createdAt in fromMillis until untilMillis && it.branchId.isNotEmpty() }
            .groupBy { it.branchId }
            .mapValues { (_, l) -> l.sumOf { -it.quantity * it.unitPriceAtMovement } }

    override suspend fun aggregateMovementsInRange(
        companyId: String,
        branchId: String,
        fromMillis: Long,
        untilMillis: Long
    ): StockMovementSummary {
        // Rango en el servidor: el Kardex de terminado tiene 40,000+ movimientos y el reporte
        // financiero los leía TODOS cada vez que se abría (19 nov 2026). `createdAt` es número
        // en todos (revisado ese día); el filtro en memoria se queda como red.
        val moves = movementsCol(companyId).where {
            ("createdAt" greaterThanOrEqualTo fromMillis.toDouble()) and
                ("createdAt" lessThan untilMillis.toDouble())
        }.get().documents
            .map { it.toMovement() }
            .filter {
                it.createdAt in fromMillis until untilMillis &&
                    (branchId.isEmpty() || it.branchId == branchId)
            }
        if (moves.isEmpty()) return StockMovementSummary()

        val received = moves.filter { it.type == FinishedMovementType.RECEPCION }
        val sold = moves.filter { it.type == FinishedMovementType.VENTA }
        val merma = moves.filter { it.type == FinishedMovementType.MERMA }
        val adjusts = moves.filter { it.type == FinishedMovementType.AJUSTE }

        val receivedUnits = received.sumOf { it.quantity }
        val soldUnits = sold.sumOf { -it.quantity }  // quantity es negativo
        val mermaUnits = merma.sumOf { -it.quantity }
        val mermaValue = merma.sumOf { -it.quantity * it.unitPriceAtMovement }
        val adjustmentUnits = adjusts.sumOf { it.quantity } // signed

        val productAccum = HashMap<String, Triple<String, Triple<Double, Double, Double>, Unit>>()
        moves.forEach { m ->
            if (m.productId.isEmpty()) return@forEach
            val (name, t, _) = productAccum[m.productId]
                ?: Triple(m.productName, Triple(0.0, 0.0, 0.0), Unit)
            val (r, s, mm) = t
            productAccum[m.productId] = Triple(
                name,
                Triple(
                    r + if (m.type == FinishedMovementType.RECEPCION) m.quantity else 0.0,
                    s + if (m.type == FinishedMovementType.VENTA) -m.quantity else 0.0,
                    mm + if (m.type == FinishedMovementType.MERMA) -m.quantity else 0.0
                ),
                Unit
            )
        }
        val byProduct = productAccum.entries
            .map { (pid, v) ->
                ProductMovementStat(pid, v.first, v.second.first, v.second.second, v.second.third)
            }
            .sortedByDescending { it.soldUnits + it.mermaUnits }
            .take(50)

        val byReason = merma.groupBy { it.reason ?: "Sin razón" }
            .mapValues { (_, list) ->
                MermaReasonStat(
                    units = list.sumOf { -it.quantity },
                    valueImpact = list.sumOf { -it.quantity * it.unitPriceAtMovement }
                )
            }

        return StockMovementSummary(
            receivedUnits = receivedUnits,
            soldUnits = soldUnits,
            soldRevenueAtCost = sold.sumOf { -it.quantity * it.unitPriceAtMovement },
            mermaUnits = mermaUnits,
            mermaValue = mermaValue,
            adjustmentUnits = adjustmentUnits,
            counterDamagedValue = merma
                .filter { it.referenceType == FinishedMovementReference.COUNTER_REMOVAL }
                .sumOf { -it.quantity * it.unitPriceAtMovement },
            courtesyValue = moves.filter { it.type == FinishedMovementType.CORTESIA }
                .sumOf { -it.quantity * it.unitPriceAtMovement },
            staffBreadValue = moves.filter { it.type == FinishedMovementType.PAN_COLABORADOR }
                .sumOf { -it.quantity * it.unitPriceAtMovement },
            tastingValue = moves.filter { it.type == FinishedMovementType.DEGUSTACION }
                .sumOf { -it.quantity * it.unitPriceAtMovement },
            byProduct = byProduct,
            byMermaReason = byReason
        )
    }

    // ── Serialización ─────────────────────────────────────────────────────────

    private fun FinishedProductStock.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "branchId" to branchId,
        "branchName" to branchName,
        "productId" to productId,
        "productName" to productName,
        "currentStock" to currentStock,
        "avgUnitCost" to avgUnitCost,
        "updatedAt" to Clock.System.now().toEpochMilliseconds()
    )

    private fun DocumentSnapshot.toStock() = FinishedProductStock(
        id = id,
        branchId = get<String?>("branchId") ?: "",
        branchName = get<String?>("branchName") ?: "",
        productId = get<String?>("productId") ?: "",
        productName = get<String?>("productName") ?: "",
        currentStock = get<Double?>("currentStock") ?: 0.0,
        avgUnitCost = get<Double?>("avgUnitCost") ?: 0.0,
        updatedAt = readMillis("updatedAt")
    )

    private fun DocumentSnapshot.toMovement() = FinishedStockMovement(
        id = id,
        productId = get<String?>("productId") ?: "",
        productName = get<String?>("productName") ?: "",
        branchId = get<String?>("branchId") ?: "",
        branchName = get<String?>("branchName") ?: "",
        type = get<String?>("type") ?: FinishedMovementType.AJUSTE,
        quantity = get<Double?>("quantity") ?: 0.0,
        unitPriceAtMovement = get<Double?>("unitPriceAtMovement") ?: 0.0,
        referenceType = get<String?>("referenceType") ?: "",
        referenceId = get<String?>("referenceId") ?: "",
        reason = get<String?>("reason"),
        createdByUserId = get<String?>("createdByUserId") ?: "",
        createdByUserName = get<String?>("createdByUserName") ?: "",
        createdAt = readMillis("createdAt")
    )

    private fun DocumentSnapshot.readMillis(field: String): Long =
        runCatching { get<Timestamp?>(field)?.toMilliseconds()?.toLong() }.getOrNull()
            ?: runCatching { get<Long?>(field) }.getOrNull()
            ?: 0L
}

// Fuera de la clase: el cobro (FirebaseSaleRepository) escribe el mismo Kardex dentro de su
// paquete único, con este mismo formato.
internal fun FinishedStockMovement.toMap(): Map<String, Any?> = firestoreSafeOf(
    "id" to id,
    "productId" to productId,
    "productName" to productName,
    "branchId" to branchId,
    "branchName" to branchName,
    "type" to type,
    "quantity" to quantity,
    "unitPriceAtMovement" to unitPriceAtMovement,
    "referenceType" to referenceType,
    "referenceId" to referenceId,
    "reason" to reason,
    "createdByUserId" to createdByUserId,
    "createdByUserName" to createdByUserName,
    "createdAt" to if (createdAt == 0L) Clock.System.now().toEpochMilliseconds() else createdAt
)
