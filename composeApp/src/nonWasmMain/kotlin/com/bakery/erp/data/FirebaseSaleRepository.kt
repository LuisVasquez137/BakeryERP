package com.bakery.erp.data

import com.bakery.erp.domain.CashSessionRepository
import com.bakery.erp.domain.ConnectionStatus
import com.bakery.erp.domain.FailedSaleUpload
import com.bakery.erp.model.finishedStockDocId
import com.bakery.erp.model.paymentChangeSessionDeltas
import com.bakery.erp.model.withPaymentMethod
import com.bakery.erp.util.fmt
import dev.gitlive.firebase.firestore.DocumentReference
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.bakery.erp.domain.FinishedStockRepository
import com.bakery.erp.domain.IngredientRepository
import com.bakery.erp.domain.SaleRepository
import com.bakery.erp.domain.report.BranchSalesStat
import com.bakery.erp.domain.report.CashierSalesStat
import com.bakery.erp.domain.report.DailySalesPoint
import com.bakery.erp.domain.report.MoneyAndCount
import com.bakery.erp.domain.report.ProductSalesStat
import com.bakery.erp.domain.report.SalesSummary
import com.bakery.erp.domain.report.salesSummaryFromDaily
import com.bakery.erp.model.FinishedMovementReference
import com.bakery.erp.model.FinishedMovementType
import com.bakery.erp.model.FinishedStockMovement
import com.bakery.erp.model.CheckoutPayment
import com.bakery.erp.model.Sale
import com.bakery.erp.model.SaleContribution
import com.bakery.erp.model.SaleLine
import com.bakery.erp.model.SaleLinePriceSource
import com.bakery.erp.model.SaleSource
import com.bakery.erp.model.SalesChannel
import com.bakery.erp.model.effectivePaymentBreakdown
import com.bakery.erp.model.SalePaymentMethod
import com.bakery.erp.model.SaleStatus
import com.bakery.erp.model.SalesDaily
import com.bakery.erp.model.plus
import com.bakery.erp.model.minus
import com.bakery.erp.model.SaleVoidRequest
import com.bakery.erp.model.voidBankAmount
import com.bakery.erp.model.salesDailyId
import com.bakery.erp.model.groupSaleKey
import com.bakery.erp.model.isPackaging
import com.bakery.erp.model.packagingSaleKey
import com.bakery.erp.model.CARD_SURCHARGE_SALE_KEY
import com.bakery.erp.model.StockMovement
import com.bakery.erp.model.ingredientUnitsConsumed
import com.bakery.erp.model.isIngredientBacked
import com.bakery.erp.model.isPresentation
import com.bakery.erp.model.stockProductKey
import com.bakery.erp.model.stockUnitsConsumed
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.toMilliseconds
import dev.gitlive.firebase.firestore.where
import kotlin.time.Clock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime

class FirebaseSaleRepository(
    private val firestore: FirebaseFirestore,
    private val finishedStockRepository: FinishedStockRepository,
    private val cashSessionRepository: CashSessionRepository,
    // Para los productos respaldados por un insumo: su venta descuenta el inventario de
    // insumos, no el de terminado.
    private val ingredientRepository: IngredientRepository
) : SaleRepository {

    private fun salesCol(companyId: String) =
        firestore.collection("companies/$companyId/sales")

    private fun linesCol(companyId: String, saleId: String) =
        firestore.collection("companies/$companyId/sales/$saleId/lines")

    private fun dailyCol(companyId: String) =
        firestore.collection("companies/$companyId/salesDaily")

    // Lo que el cobro toca además de la venta. Las rutas son las mismas de cada repositorio
    // dueño (terminado, insumos, cajas): el cobro escribe ahí dentro de su paquete único.
    private fun finishedStockRef(companyId: String, branchId: String, productId: String) =
        firestore.collection("companies/$companyId/finishedStocks").document(finishedStockDocId(branchId, productId))

    private fun finishedMovementsCol(companyId: String) =
        firestore.collection("companies/$companyId/finishedMovements")

    private fun branchStockRef(companyId: String, branchId: String, ingredientId: String) =
        firestore.collection("companies/$companyId/branchStocks").document("${branchId}_$ingredientId")

    private fun ingredientMovementsCol(companyId: String, ingredientId: String) =
        firestore.collection("companies/$companyId/ingredients/$ingredientId/movements")

    private fun sessionRef(companyId: String, sessionId: String) =
        firestore.collection("companies/$companyId/cashSessions").document(sessionId)

    /**
     * Las subidas de ventas viven más que el cobro que las lanzó (y que su ViewModel): la
     * pantalla sigue con el cliente que viene mientras el paquete espera conexión.
     */
    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Lee del servidor si contesta pronto; si no, lo que haya en el equipo. Sin internet
     * Firestore ya cae solo a la caché, pero con una señal mala (conectado y sin respuesta)
     * esperaría bastante más: esto pone el techo.
     */
    private suspend fun DocumentReference.getQuick(): DocumentSnapshot? =
        // Primero lo del equipo: la caja ya escucha en vivo las existencias de su sucursal, así
        // que el costo está al día en la caché. Ir al servidor por cada producto era una vuelta
        // de red entera en cada cobro ("está lento el sistema").
        runCatching { get(Source.CACHE) }.getOrNull()?.takeIf { it.exists }
            ?: withTimeoutOrNull(QUICK_READ_MS) { runCatching { get() }.getOrNull() }

    /**
     * El aporte de una venta al resumen del día como sumas en el servidor. Recibe el aporte
     * ya calculado por la fórmula de siempre (`SalesDaily() + contribución`), así que no hay
     * una segunda fórmula: solo se traduce cada número a "súmale esto".
     */
    private fun SalesDaily.toIncrementMap(now: Long): Map<String, Any?> {
        fun Map<String, Double>.inc() = mapValues { (_, v) -> incrementBy(v) }
        fun Map<String, Int>.incInt() = mapValues { (_, v) -> FieldValue.increment(v) }
        return firestoreSafeOf(
            "id" to id,
            "branchId" to branchId,
            "branchName" to branchName,
            "businessDate" to businessDate,
            "dateMillis" to dateMillis,
            "revenue" to incrementBy(revenue),
            "transactionCount" to FieldValue.increment(transactionCount),
            "unitsSold" to incrementBy(unitsSold),
            "paymentTotal" to paymentTotal.inc(),
            "paymentCount" to paymentCount.incInt(),
            "cashierName" to cashierName,
            "cashierTotal" to cashierTotal.inc(),
            "cashierCount" to cashierCount.incInt(),
            "hourTotal" to hourTotal.inc(),
            "productName" to productName,
            "productQty" to productQty.inc(),
            "productRevenue" to productRevenue.inc(),
            "channelRevenue" to channelRevenue.inc(),
            "channelCount" to channelCount.incInt(),
            "channelUnits" to channelUnits.inc(),
            "updatedAt" to now
        )
    }

    /**
     * Ventas de la empresa acotadas por fecha **en el servidor**. Todas las lecturas por
     * rango pasan por aquí.
     *
     * Antes cada una hacía `.get()` (o peor, `.snapshots`) sobre la colección entera y
     * filtraba la fecha en memoria: abrir el Home leía todas las ventas de la historia tres
     * veces, y el costo crecía con cada venta registrada. El rango se aplicaba igual, pero
     * después de haber pagado la lectura.
     *
     * `createdAt` se compara como `Double` a propósito: `firestoreSafeOf` convierte todo
     * `Long` a `Double` al escribir, así que el campo guardado es numérico — y un `Long` de
     * Kotlin no es un número para Firestore JS (ver `FirestoreSafe.kt`). Comparar contra un
     * `Long` dejaría la query sin devolver nada en web.
     *
     * El límite superior es **inclusivo**, igual que el `in fromMillis..untilMillis` que
     * reemplaza, para no cambiar ningún resultado en este paso.
     *
     * La sucursal se sigue filtrando en memoria: cruzarla con el rango exige un índice
     * compuesto `(branchId, createdAt)` que este proyecto no despliega hoy, y las sucursales
     * son pocas. Si el volumen lo pide, ése es el siguiente escalón.
     */
    private fun salesInRange(companyId: String, fromMillis: Long, untilMillis: Long) =
        salesCol(companyId).where {
            ("createdAt" greaterThanOrEqualTo fromMillis.toDouble()) and
                ("createdAt" lessThanOrEqualTo untilMillis.toDouble())
        }

    /**
     * El cobro va en UN paquete (`WriteBatch`) que se aplica completo o no se aplica, y que no
     * necesita leer nada del servidor. Por eso funciona sin internet: Firestore lo aplica de
     * inmediato en el equipo (el inventario del POS baja al instante), lo guarda en su cola y
     * lo sube solo al volver la conexión. Ver `arquitectura/pos-ventas.md`, "Cobro sin internet".
     *
     * El paquete lleva: la venta, sus líneas, el descuento de inventario (terminado o insumo)
     * con su Kardex, los totales de la sesión y el resumen del día. Inventario y totales son
     * SUMAS en el servidor (`incrementBy`), no saldos leídos y reescritos: dos cajas sin
     * internet que suben en cualquier orden dejan el mismo resultado.
     *
     * Lo que se resigna: el `balanceBefore/After` del Kardex de insumos sale de lo que el
     * equipo tenía a mano (caché), no de una transacción. Es una referencia; el saldo real es
     * la suma de los movimientos. El terminado no lleva saldo en su Kardex.
     *
     * Se espera la confirmación del servidor solo [CONFIRM_WAIT_MS]. Si llega y es un rechazo,
     * la venta no existe (el paquete es todo o nada) y se lanza el error. Si no llega a
     * tiempo, la venta queda "por subir" ([ConnectionStatus.pendingSales]) y el cobro sigue;
     * un rechazo posterior se avisa por [ConnectionStatus.failedSales].
     */
    override suspend fun createSale(
        companyId: String, sale: Sale, lines: List<SaleLine>
    ): Sale = coroutineScope {
        val saleRef = salesCol(companyId).document
        val now = Clock.System.now().toEpochMilliseconds()
        val saleId = saleRef.id

        // 1. Costo del terminado para `costAtSale`, y saldo del insumo para el Kardex: lo que
        //    tenga el equipo, sin esperar al servidor más de un momento. Uno por producto.
        //    Los respaldados por un insumo traen su costo en la línea (costo del insumo × unidades por venta).
        val productIdsToCost = lines
            .filterNot { it.isIngredientBacked }
            // La presentación (bolsa x5) cuesta lo que cuestan sus unidades del pan base.
            .mapNotNull { it.stockProductKey?.takeIf { id -> id.isNotEmpty() } }
            .distinct()
        val costByProductId: Map<String, Double> = productIdsToCost.map { pid ->
            async {
                val snap = finishedStockRef(companyId, sale.branchId, pid).getQuick()
                pid to (snap?.let { runCatching { it.get<Double?>("avgUnitCost") }.getOrNull() } ?: 0.0)
            }
        }.awaitAll().toMap()

        val resolvedLines = lines.map { line ->
            val pid = line.productId
            val lineId = line.id.ifEmpty { linesCol(companyId, saleId).document.id }
            if (pid != null && pid.isNotEmpty()) {
                line.copy(
                    id = lineId,
                    saleId = saleId,
                    costAtSale = when {
                        line.isIngredientBacked -> line.costAtSale
                        line.isPresentation -> (costByProductId[line.stockProductId] ?: 0.0) * line.stockUnitsPerSale
                        else -> costByProductId[pid] ?: 0.0
                    },
                    stockDeducted = true
                )
            } else {
                line.copy(id = lineId, saleId = saleId, costAtSale = 0.0, stockDeducted = false)
            }
        }
        val ingredientLines = resolvedLines.filter { it.stockDeducted && it.isIngredientBacked }
        val ingredientBalance: Map<String, Double> = ingredientLines
            .map { it.linkedIngredientId }.distinct()
            .map { ingredientId ->
                async {
                    val snap = branchStockRef(companyId, sale.branchId, ingredientId).getQuick()
                    ingredientId to (snap?.let { runCatching { it.get<Double?>("currentStock") }.getOrNull() } ?: 0.0)
                }
            }.awaitAll().toMap()

        val finalSale = sale.copy(
            id = saleId,
            createdAt = if (sale.createdAt == 0L) now else sale.createdAt,
            lineCount = resolvedLines.size,
            status = SaleStatus.COMPLETED
        )

        // 2. El paquete.
        val batch = firestore.batch()
        batch.set(saleRef, finalSale.toMap())
        resolvedLines.forEach { line ->
            batch.set(linesCol(companyId, saleId).document(line.id), line.toMap())
        }

        // Terminado.
        resolvedLines
            .filter { it.stockDeducted && it.productId != null && !it.isIngredientBacked }
            .also { stockLines ->
                // Con oferta puede haber dos líneas del mismo producto (las de oferta y las de
                // precio normal): una sola suma al saldo por producto, un movimiento por línea.
                // La presentación (bolsa x5) baja unidades del pan base: se agrupa por el base.
                stockLines.groupBy { it.stockProductKey!! }.forEach { (productId, productLines) ->
                    batch.set(
                        finishedStockRef(companyId, sale.branchId, productId),
                        firestoreSafeOf(
                            "id" to finishedStockDocId(sale.branchId, productId),
                            "branchId" to sale.branchId,
                            "branchName" to sale.branchName,
                            "productId" to productId,
                            "productName" to productLines.first().let { if (it.isPresentation) it.stockProductName else it.productName },
                            "updatedAt" to now
                        ) + ("currentStock" to incrementBy(-productLines.sumOf { it.stockUnitsConsumed })),
                        merge = true
                    )
                }
            }
            .forEach { line ->
                val productId = line.stockProductKey!!
                val moveRef = finishedMovementsCol(companyId).document
                batch.set(moveRef, FinishedStockMovement(
                    id = moveRef.id,
                    productId = productId,
                    productName = if (line.isPresentation) line.stockProductName else line.productName,
                    branchId = sale.branchId,
                    branchName = sale.branchName,
                    type = FinishedMovementType.VENTA,
                    quantity = -line.stockUnitsConsumed,
                    // Por unidad del base: 1 bolsa x5 a Q11 = 5 a Q2.20.
                    unitPriceAtMovement = if (line.isPresentation) line.unitPrice / line.stockUnitsPerSale else line.unitPrice,
                    referenceType = FinishedMovementReference.SALE,
                    referenceId = saleId,
                    // El Kardex del base dice en qué se fue: "2 Bolsa x5 hamburguesa".
                    reason = if (line.isPresentation) "${line.quantity.fmt(0)} ${line.productName}" else null,
                    createdByUserId = sale.cashierId,
                    createdByUserName = sale.cashierName,
                    createdAt = finalSale.createdAt
                ).toMap())
            }

        // Respaldado por un insumo (el huevo, que entra a las recetas y además se vende por
        // docena): baja el BranchStock del insumo, que es un solo pozo con la producción. Los
        // lotes FEFO se ajustan después de subir (ver consumeLotsForSale).
        val consumedByIngredient = mutableMapOf<String, Double>()
        ingredientLines.forEach { line ->
            val consumed = line.ingredientUnitsConsumed
            val before = (ingredientBalance[line.linkedIngredientId] ?: 0.0) -
                (consumedByIngredient[line.linkedIngredientId] ?: 0.0)
            consumedByIngredient[line.linkedIngredientId] =
                (consumedByIngredient[line.linkedIngredientId] ?: 0.0) + consumed
            batch.set(
                branchStockRef(companyId, sale.branchId, line.linkedIngredientId),
                firestoreSafeOf(
                    "id" to "${sale.branchId}_${line.linkedIngredientId}",
                    "branchId" to sale.branchId,
                    "branchName" to sale.branchName,
                    "ingredientId" to line.linkedIngredientId,
                    "ingredientName" to line.linkedIngredientName,
                    "updatedAt" to now
                ) + ("currentStock" to incrementBy(-consumed)),
                merge = true
            )
            val moveRef = ingredientMovementsCol(companyId, line.linkedIngredientId).document
            batch.set(moveRef, StockMovement(
                id = moveRef.id,
                type = "VENTA",
                quantity = -consumed,
                balanceBefore = before,
                balanceAfter = before - consumed,
                branchId = sale.branchId,
                branchName = sale.branchName,
                reference = saleId,
                date = finalSale.createdAt
            ).toMovementMap())
        }

        // Totales de la sesión. Por partes: con anticipo, solo el saldo es dinero de esta
        // gaveta. `branchId` va por si la sesión no existiera: crear el documento es mejor que
        // perder la venta entera por esa línea (la regla exige la sucursal al crear).
        if (sale.sessionId.isNotEmpty()) {
            val deltas = mutableMapOf<String, Double>()
            sale.effectivePaymentBreakdown.forEach { (method, amount) ->
                saleTotalsDeltas(method, amount).forEach { (field, v) -> deltas[field] = (deltas[field] ?: 0.0) + v }
            }
            batch.set(
                sessionRef(companyId, sale.sessionId),
                deltas.toSessionIncrements() + ("branchId" to sale.branchId),
                merge = true
            )
        }

        // Ofertas con cantidad límite: lo vendido se SUMA en el servidor, en el mismo paquete, así
        // el contador baja también sin internet y dos cajas no se pisan.
        resolvedLines.filter { it.promotionId.isNotEmpty() }
            .groupBy { it.promotionId }
            .forEach { (promotionId, promoLines) ->
                batch.set(
                    firestore.collection("companies/$companyId/promotions").document(promotionId),
                    mapOf("soldUnits" to incrementBy(promoLines.sumOf { it.quantity })),
                    merge = true
                )
            }

        // Resumen del día, con la MISMA fórmula que la reconstrucción (SalesDaily + aporte).
        val contribution = contributionOf(finalSale, resolvedLines)
        batch.set(
            dailyCol(companyId).document(salesDailyId(contribution.branchId, contribution.businessDate)),
            (SalesDaily() + contribution).toIncrementMap(now),
            merge = true
        )

        // 3. Subir. El paquete ya quedó aplicado en el equipo al llamar commit(); lo que se
        //    espera es solo el acuse del servidor, y esa espera vive fuera de este cobro.
        ConnectionStatus.salePending()
        // UNDISPATCHED: `commit()` se llama aquí mismo, antes de devolver el cobro, y deja el
        // paquete en la cola local del equipo; lo que queda en segundo plano es solo el acuse.
        // Sin esto, con CONFIRM_WAIT_MS = 0 el vuelto podía salir antes de entregar el paquete.
        val upload = uploadScope.async(start = CoroutineStart.UNDISPATCHED) {
            val error = runCatching { batch.commit() }.exceptionOrNull()
            ConnectionStatus.saleSettled()
            if (error == null) {
                consumedByIngredient.forEach { (ingredientId, qty) ->
                    ingredientRepository.consumeLotsForSale(companyId, sale.branchId, ingredientId, qty)
                }
            }
            error
        }
        withTimeoutOrNull(CONFIRM_WAIT_MS) { upload.join() }
        if (upload.isCompleted) {
            upload.await()?.let { throw IllegalStateException("No se pudo registrar la venta: ${it.message}", it) }
        } else {
            uploadScope.launch {
                upload.await()?.let { error ->
                    ConnectionStatus.saleFailed(FailedSaleUpload(
                        saleId = saleId,
                        total = finalSale.total,
                        createdAt = finalSale.createdAt,
                        summary = resolvedLines.joinToString { "${it.quantity.fmt(0)} ${it.productName}" }.take(200),
                        message = error.message ?: "Error desconocido"
                    ))
                }
            }
        }

        finalSale
    }

    override suspend fun voidSale(
        companyId: String, saleId: String, request: SaleVoidRequest
    ): Sale {
        val ref = salesCol(companyId).document(saleId)
        val now = Clock.System.now().toEpochMilliseconds()
        val voided = firestore.runTransaction {
            val snapshot = get(ref)
            if (!snapshot.exists) error("La venta ya no existe.")
            val sale = snapshot.toSale()
            if (sale.status == SaleStatus.VOIDED) error("Esta venta ya estaba anulada.")
            if (sale.status != SaleStatus.COMPLETED) error("Solo se anulan ventas completadas.")
            val updated = sale.copy(
                status = SaleStatus.VOIDED,
                voidReason = request.reason,
                voidedAt = now,
                voidedByUserId = request.userId,
                voidedByUserName = request.userName,
                voidedByEmployeeId = request.employeeId,
                bankRefundAmount = sale.voidBankAmount
            )
            update(ref, firestoreSafeOf(
                "status" to updated.status,
                "voidReason" to updated.voidReason,
                "voidedAt" to updated.voidedAt,
                "voidedByUserId" to updated.voidedByUserId,
                "voidedByUserName" to updated.voidedByUserName,
                "voidedByEmployeeId" to updated.voidedByEmployeeId,
                "bankRefundAmount" to updated.bankRefundAmount
            ))
            updated
        }

        val lines = getSaleLines(companyId, saleId)
        // Lo mismo que descontó el cobro, al revés. Cada línea es un producto distinto (el
        // carrito ya agrupa), pero se va en serie: applyMovement lee-modifica-escribe.
        lines.filter { it.stockDeducted && !it.productId.isNullOrEmpty() }.forEach { line ->
            if (line.isIngredientBacked) {
                val returned = line.ingredientUnitsConsumed
                val previous = ingredientRepository.updateBranchStock(
                    companyId, line.linkedIngredientId, line.linkedIngredientName,
                    voided.branchId, voided.branchName, returned
                )
                ingredientRepository.addStockMovement(
                    companyId, line.linkedIngredientId,
                    StockMovement(
                        type = "DEVOLUCION",
                        quantity = returned,
                        balanceBefore = previous,
                        balanceAfter = previous + returned,
                        branchId = voided.branchId,
                        branchName = voided.branchName,
                        reference = saleId,
                        date = now
                    )
                )
            } else {
                // Vuelve al costo al que salió: con el precio de venta inflaría el costo promedio.
                // La presentación devuelve sus unidades al pan base, al costo por unidad.
                val productId = line.stockProductKey!!
                val perUnit = if (line.isPresentation) line.stockUnitsPerSale else 1.0
                val cost = line.costAtSale.takeIf { it > 0.0 }?.let { it / perUnit }
                    ?: finishedStockRepository.getStock(companyId, voided.branchId, productId)?.avgUnitCost
                    ?: 0.0
                finishedStockRepository.applyMovement(
                    companyId,
                    FinishedStockMovement(
                        productId = productId,
                        productName = if (line.isPresentation) line.stockProductName else line.productName,
                        branchId = voided.branchId,
                        branchName = voided.branchName,
                        type = FinishedMovementType.DEVOLUCION,
                        quantity = line.stockUnitsConsumed,
                        unitPriceAtMovement = cost,
                        referenceType = FinishedMovementReference.SALE_VOID,
                        referenceId = saleId,
                        reason = request.reason,
                        createdByUserId = request.userId,
                        createdByUserName = request.userName,
                        createdAt = now
                    )
                )
            }
        }

        if (voided.sessionId.isNotEmpty()) {
            cashSessionRepository.applySaleVoid(companyId, voided.sessionId, voided)
        }

        // Lo de oferta vuelve al estante: vuelve también al contador de la oferta.
        lines.filter { it.promotionId.isNotEmpty() }.groupBy { it.promotionId }.forEach { (promotionId, promoLines) ->
            runCatching {
                firestore.collection("companies/$companyId/promotions").document(promotionId)
                    .update(mapOf("soldUnits" to incrementBy(-promoLines.sumOf { it.quantity })))
            }
        }

        // Igual que al cobrar: el resumen se repara con rebuildDailyRollups (que ya ignora las
        // anuladas), así que un fallo acá no deshace una anulación que ya ocurrió.
        runCatching { subtractFromDailyRollup(companyId, contributionOf(voided, lines)) }

        return voided
    }

    override suspend fun changePaymentMethod(
        companyId: String, saleId: String, method: String, userName: String
    ): Pair<Sale, Sale> {
        val ref = salesCol(companyId).document(saleId)
        val now = Clock.System.now().toEpochMilliseconds()
        // Primero la venta, con guarda: un reintento choca con "ya está en ese método" en vez
        // de mover dos veces el dinero de la caja.
        val (before, after) = firestore.runTransaction {
            val snapshot = get(ref)
            if (!snapshot.exists) error("La venta ya no existe.")
            val sale = snapshot.toSale()
            if (sale.status != SaleStatus.COMPLETED) error("Solo se corrigen ventas completadas.")
            val updated = sale.withPaymentMethod(method).copy(
                originalPaymentMethod = sale.originalPaymentMethod.ifBlank { sale.paymentMethod },
                paymentChangedAt = now,
                paymentChangedByName = userName
            )
            if (updated.effectivePaymentBreakdown == sale.effectivePaymentBreakdown)
                error("Esta venta ya está en ${SalePaymentMethod.label(method)}.")
            // Escritura parcial: el servidor de FEL guarda en la venta campos que la app no modela.
            update(ref, firestoreSafeOf(
                "paymentMethod" to updated.paymentMethod,
                "paymentBreakdown" to updated.paymentBreakdown,
                "originalPaymentMethod" to updated.originalPaymentMethod,
                "paymentChangedAt" to updated.paymentChangedAt,
                "paymentChangedByName" to updated.paymentChangedByName
            ))
            sale to updated
        }
        if (after.sessionId.isNotEmpty()) {
            cashSessionRepository.getSession(companyId, after.sessionId)?.let { session ->
                cashSessionRepository.applyTotalsDeltas(
                    companyId, session.id, paymentChangeSessionDeltas(session, before, after)
                )
            }
        }
        // El resumen del día por método: se saca lo de antes y se pone lo de ahora. Sin líneas,
        // porque los productos no cambian (las dos contribuciones se cancelan ahí). Falla
        // contenida, igual que al cobrar: rebuildDailyRollups lo repara.
        runCatching {
            val old = contributionOf(before, emptyList())
            val new = contributionOf(after, emptyList())
            val dailyRef = dailyCol(companyId).document(salesDailyId(old.branchId, old.businessDate))
            firestore.runTransaction {
                val snapshot = get(dailyRef)
                if (snapshot.exists) {
                    set(dailyRef, (snapshot.toSalesDaily() - old + new)
                        .copy(updatedAt = Clock.System.now().toEpochMilliseconds()).toMap())
                }
            }
        }
        return before to after
    }

    override suspend fun markBankRefunded(companyId: String, saleId: String, userName: String) {
        salesCol(companyId).document(saleId).update(firestoreSafeOf(
            "bankRefundDoneAt" to Clock.System.now().toEpochMilliseconds(),
            "bankRefundDoneByName" to userName
        ))
    }

    override suspend fun getSale(companyId: String, saleId: String): Sale? =
        salesCol(companyId).document(saleId).get().takeIf { it.exists }?.toSale()

    override suspend fun getSaleLines(companyId: String, saleId: String): List<SaleLine> =
        linesCol(companyId, saleId).get().documents.map { it.toLine() }

    override suspend fun getSalesForSession(companyId: String, sessionId: String): List<Sale> =
        salesCol(companyId).where { "sessionId" equalTo sessionId }.get().documents
            .map { it.toSale() }
            .sortedByDescending { it.createdAt }

    // Por método y no por fecha: la fecha puede venir como Timestamp o número (se filtra en
    // memoria) y así no hace falta un índice compuesto.
    override suspend fun getTransferSalesSince(companyId: String, sinceMillis: Long): List<Sale> =
        coroutineScope {
            listOf(SalePaymentMethod.TRANSFER, SalePaymentMethod.MIXED).map { m ->
                async { salesCol(companyId).where { "paymentMethod" equalTo m }.get().documents.map { it.toSale() } }
            }.awaitAll().flatten()
                .filter { maxOf(it.createdAt, it.collectedAt) >= sinceMillis }
                .filter { (it.effectivePaymentBreakdown[SalePaymentMethod.TRANSFER] ?: 0.0) > 0.004 }
        }

    // El listener va sobre la sesión, no sobre la colección completa: un `snapshots` sin
    // filtro descarga TODAS las ventas de la empresa al suscribirse y vuelve a cobrar por
    // cada documento que cambie, aunque sea de otro turno de hace meses.
    override fun observeSalesForSession(
        companyId: String, sessionId: String
    ): Flow<List<Sale>> =
        salesCol(companyId).where { "sessionId" equalTo sessionId }.snapshots.map { snapshot ->
            snapshot.documents
                .map { it.toSale() }
                .sortedByDescending { it.createdAt }
        }

    override suspend fun getSalesForBranchInRange(
        companyId: String, branchId: String, fromMillis: Long, untilMillis: Long
    ): List<Sale> = salesInRange(companyId, fromMillis, untilMillis).get().documents
        .map { it.toSale() }
        .filter { it.branchId == branchId }
        .sortedByDescending { it.createdAt }

    override fun observeSalesForBranchInRange(
        companyId: String, branchId: String, fromMillis: Long, untilMillis: Long
    ): Flow<List<Sale>> =
        salesInRange(companyId, fromMillis, untilMillis).snapshots.map { snapshot ->
            snapshot.documents
                .map { it.toSale() }
                .filter { it.branchId == branchId }
                .sortedByDescending { it.createdAt }
        }

    override fun observePendingCollections(
        companyId: String, branchId: String, fromMillis: Long, untilMillis: Long
    ): Flow<List<Sale>> =
        // Estado + sucursal en el servidor (dos igualdades: no piden índice compuesto) y la
        // fecha en memoria. Antes era al revés: el rango del día traía TODAS las ventas de la
        // empresa de hoy, y cada cobro de cualquier caja re-leía cientos (miles al final del
        // día) en cada tablet. Las cuentas pendientes de días viejos que nadie entregó sí
        // entran en la consulta, pero son pocas y solo de esta sucursal; el filtro las saca.
        salesCol(companyId).where {
            ("status" equalTo SaleStatus.PENDING_COLLECTION) and ("branchId" equalTo branchId)
        }.snapshots.map { snapshot ->
            snapshot.documents
                .map { it.toSale() }
                .filter { it.branchId == branchId && it.status == SaleStatus.PENDING_COLLECTION }
                .filter { it.createdAt in fromMillis..untilMillis }
                .sortedBy { it.externalOrderAt.takeIf { t -> t > 0 } ?: it.createdAt }
        }

    override suspend fun collectPendingSale(
        companyId: String,
        saleId: String,
        sessionId: String,
        registerId: String,
        registerName: String,
        cashierId: String,
        cashierName: String,
        checkout: CheckoutPayment?,
        cashierEmployeeId: String
    ): Sale {
        val ref = salesCol(companyId).document(saleId)
        val collected = firestore.runTransaction {
            val snapshot = get(ref)
            if (!snapshot.exists) error("La cuenta ya no existe.")
            val sale = snapshot.toSale()
            // La guarda que importa: N cajas ven la misma lista. Si otra ya la recibió, ésta
            // tiene que fallar — si no, el mismo dinero entraría a dos gavetas.
            if (sale.status != SaleStatus.PENDING_COLLECTION) {
                error(
                    if (sale.cashierName.isNotEmpty()) "Esta cuenta ya la recibió ${sale.cashierName}."
                    else "Esta cuenta ya fue recibida."
                )
            }
            val received = sale.copy(
                status = SaleStatus.COMPLETED,
                sessionId = sessionId,
                registerId = registerId,
                registerName = registerName,
                cashierId = cashierId,
                cashierName = cashierName,
                cashierEmployeeId = cashierEmployeeId,
                collectedAt = Clock.System.now().toEpochMilliseconds()
            )
            // Cobrada desde el carrito: el cliente pagó en ESTA caja, así que el método real
            // es el del cobro y no el que traía ComandaYa. Sin esto, una cuenta pagada con
            // tarjeta en el mostrador sumaría como efectivo y el cuadre pediría billetes que
            // no están en la gaveta.
            val updated = if (checkout == null) received else received.copy(
                paymentMethod = checkout.method,
                checkoutId = checkout.checkoutId,
                checkoutTotal = checkout.checkoutTotal,
                tenderedAmount = checkout.tenderedAmount,
                changeAmount = checkout.changeAmount,
                billValues = checkout.billValues,
                billCounts = checkout.billCounts,
                depositId = checkout.depositId.takeIf { checkout.depositAmount > 0.004 }.orEmpty(),
                depositFolio = checkout.depositFolio.takeIf { checkout.depositAmount > 0.004 }.orEmpty(),
                depositAmount = checkout.depositAmount,
                creditAccountId = checkout.creditAccountId,
                creditAccountName = checkout.creditAccountName,
                creditPersonName = checkout.creditPersonName,
                // Con anticipo, el desglose separa lo que paga el anticipo del saldo cobrado hoy.
                // En un pago dividido, la parte de esta cuenta por método (ya repartida).
                paymentBreakdown = if (checkout.parts.isNotEmpty()) buildMap {
                    if (checkout.depositAmount > 0.004)
                        put(SalePaymentMethod.CUSTOMER_DEPOSIT, checkout.depositAmount)
                    putAll(checkout.parts)
                } else com.bakery.erp.model.paymentBreakdownWithDeposit(
                    received.total, checkout.depositAmount, checkout.method
                )
            ).let { s ->
                s.copy(transferAccountId = checkout.transferAccountId.takeIf {
                    (s.effectivePaymentBreakdown[SalePaymentMethod.TRANSFER] ?: 0.0) > 0.004
                }.orEmpty())
            }.let { s ->
                // Se pidió factura del cobro y ComandaYa no la facturó (sin estado): queda
                // SOLICITADA en esta misma escritura, así el reintento del servidor la encuentra.
                if (checkout.invoiceReceptorId.isNotBlank() && s.invoiceStatus.isBlank()) s.copy(
                    invoiceStatus = com.bakery.erp.model.FelInvoiceStatus.SOLICITADA,
                    invoiceReceptorId = checkout.invoiceReceptorId,
                    invoiceReceptorName = checkout.invoiceReceptorName,
                    invoiceWithoutDetail = checkout.invoiceWithoutDetail
                ) else s
            }
            // `update` y no `set`: el servidor guarda en la cuenta campos que la app no conoce
            // (`appliedBread`, `appliedRollup`, `accountedItems`) y un `set` los borraba.
            update(ref, updated.toMap())
            updated
        }

        // Los totales de la gaveta van FUERA de la transacción, y por método: el efectivo se
        // cuadra contra el conteo físico y la tarjeta contra los vouchers guardados en esa
        // misma caja. Se hace después de fijar el estado, así un fallo acá no puede dejar la
        // cuenta reclamable dos veces.
        collected.effectivePaymentBreakdown.forEach { (method, amount) ->
            cashSessionRepository.incrementSaleTotals(companyId, sessionId, method, amount)
        }
        return collected
    }

    override suspend fun aggregateSalesInRange(
        companyId: String,
        branchIds: List<String>?,
        fromMillis: Long,
        untilMillis: Long
    ): SalesSummary {
        // El rango se compara contra el INICIO del día de cada resumen. Todos los llamadores
        // pasan `[inicio, finExclusivo)` en fronteras de día (ver `rangeFor` en los reportes),
        // así que el límite superior es estricto: con `<=`, un rango que termina en el inicio
        // de mañana se llevaría el día de mañana entero.
        val dailies = dailyCol(companyId).where {
            ("dateMillis" greaterThanOrEqualTo fromMillis.toDouble()) and
                ("dateMillis" lessThan untilMillis.toDouble())
        }.get().documents
            .map { it.toSalesDaily() }
            .filter { branchIds.isNullOrEmpty() || it.branchId in branchIds }

        return salesSummaryFromDaily(dailies)
    }

    override suspend fun rebuildDailyRollups(
        companyId: String,
        fromMillis: Long,
        untilMillis: Long
    ): Int = coroutineScope {
        val sales = salesInRange(companyId, fromMillis, untilMillis).get().documents
            .map { it.toSale() }
            // Las pendientes de entregar a caja YA son ingreso: el cliente pagó. Filtrar por
            // COMPLETED dejaría la reconstrucción por debajo del camino incremental.
            .filter { SaleStatus.countsAsRevenue(it.status) }

        if (sales.isEmpty()) return@coroutineScope 0

        // Una query de líneas por venta: el camino caro, y por eso vive solo acá. Es el
        // precio de reconstruir desde la fuente de verdad, que es justo lo que se pide.
        val contributions = sales.map { sale ->
            async { contributionOf(sale, getSaleLines(companyId, sale.id)) }
        }.awaitAll()

        val rebuilt = contributions
            .groupBy { salesDailyId(it.branchId, it.businessDate) }
            .map { (_, group) -> group.fold(SalesDaily()) { acc, c -> acc + c } }

        val now = Clock.System.now().toEpochMilliseconds()
        rebuilt.map { daily ->
            async {
                dailyCol(companyId).document(daily.id).set(daily.copy(updatedAt = now).toMap())
            }
        }.awaitAll()

        rebuilt.size
    }

    /**
     * Aporte de una venta a su resumen diario. **Único** lugar donde venta+líneas se traducen
     * a [SaleContribution], para que el aporte incremental del cobro y la reconstrucción
     * histórica no puedan calcular cosas distintas.
     */
    private fun contributionOf(sale: Sale, lines: List<SaleLine>): SaleContribution {
        val tz = TimeZone.currentSystemDefault()
        val ldt = Instant.fromEpochMilliseconds(sale.createdAt).toLocalDateTime(tz)
        // Las líneas express no tienen producto: suman a las unidades y al total, pero no
        // pueden entrar al desglose por producto. Las de grupo de precio ("Pan Q0.50") sí
        // entran, con clave `grp_<id>`: son la mayor parte del pan vendido y sin esto el
        // reporte las perdería de vista. Los empaques (la bolsa) entran con `pkg_<id>`: se ve
        // cuánto se cobró de bolsa, pero no cuentan como piezas vendidas.
        val withProduct = lines.mapNotNull { line ->
            when {
                !line.productId.isNullOrEmpty() -> line
                !line.quickGroupId.isNullOrEmpty() ->
                    line.copy(productId = groupSaleKey(line.quickGroupId))
                line.isPackaging -> line.copy(productId = packagingSaleKey(line.packagingItemId!!))
                // El recargo por tarjeta, aparte: no es pan vendido.
                line.cardSurcharge -> line.copy(productId = CARD_SURCHARGE_SALE_KEY)
                else -> null
            }
        }
        return SaleContribution(
            branchId = sale.branchId,
            branchName = sale.branchName,
            businessDate = ldt.date.toString(),
            dateMillis = ldt.date.atStartOfDayIn(tz).toEpochMilliseconds(),
            hour = ldt.hour,
            total = sale.total,
            paymentMethod = sale.paymentMethod,
            // Una venta del restaurante todavía sin recibir en caja no tiene cajero: quien
            // la atendió es el mesero. Sin este respaldo, reconstruir los resúmenes le
            // borraría la atribución que sí escribe el camino incremental.
            // En un equipo compartido la cuenta es de todas las cajeras: el resumen "por
            // cajero" se agrupa por la persona (colaborador) cuando la venta la trae.
            cashierId = sale.cashierEmployeeId.ifEmpty { sale.cashierId.ifEmpty { sale.externalUserId } },
            cashierName = sale.cashierName.ifEmpty { sale.externalUserName },
            channel = sale.salesChannel,
            units = lines.filterNot { it.isPackaging || it.cardSurcharge }.sumOf { it.quantity },
            productName = withProduct.associate { it.productId!! to it.productName },
            productQty = withProduct.groupBy { it.productId!! }
                .mapValues { (_, ls) -> ls.sumOf { it.quantity } },
            productRevenue = withProduct.groupBy { it.productId!! }
                .mapValues { (_, ls) -> ls.sumOf { it.subtotal } },
            // Solo si el desglose cuadra con el total: uno que no cuadre (dato viejo o de
            // afuera) descuadraría "por método" contra el ingreso del día.
            paymentParts = sale.paymentBreakdown.takeIf {
                it.size > 1 && kotlin.math.abs(it.values.sum() - sale.total) < 0.01
            } ?: emptyMap()
        )
    }

    /**
     * Saca una venta anulada del resumen de su día. En transacción: anular requiere conexión
     * (no se ofrece sin internet). El cobro, en cambio, suma con [toIncrementMap] dentro de
     * su paquete único.
     */
    private suspend fun subtractFromDailyRollup(companyId: String, c: SaleContribution) {
        val ref = dailyCol(companyId).document(salesDailyId(c.branchId, c.businessDate))
        firestore.runTransaction {
            val snapshot = get(ref)
            if (snapshot.exists) {
                val updated = (snapshot.toSalesDaily() - c).copy(
                    updatedAt = Clock.System.now().toEpochMilliseconds()
                )
                set(ref, updated.toMap())
            }
        }
    }

    // ── Serialización ────────────────────────────────────────────────────────

    private fun Sale.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "branchId" to branchId,
        "branchName" to branchName,
        "registerId" to registerId,
        "registerName" to registerName,
        "sessionId" to sessionId,
        "cashierId" to cashierId,
        "cashierName" to cashierName,
        "cashierEmployeeId" to cashierEmployeeId,
        "subtotal" to subtotal,
        "discount" to discount,
        "total" to total,
        "paymentMethod" to paymentMethod,
        "tenderedAmount" to tenderedAmount,
        "changeAmount" to changeAmount,
        "status" to status,
        "lineCount" to lineCount,
        "linkedCustomerOrderId" to linkedCustomerOrderId,
        "source" to source,
        "salesChannel" to salesChannel,
        "externalId" to externalId,
        "externalUserId" to externalUserId,
        "externalUserName" to externalUserName,
        "externalTableLabel" to externalTableLabel,
        "externalOrigin" to externalOrigin,
        "externalOrderNumber" to externalOrderNumber,
        "externalOrderAt" to externalOrderAt,
        "paymentBreakdown" to paymentBreakdown,
        "collectedAt" to collectedAt,
        "groupIds" to groupIds,
        "groupUnits" to groupUnits,
        "restaurantGroupIds" to restaurantGroupIds,
        "restaurantGroupUnits" to restaurantGroupUnits,
        "packagingUnits" to packagingUnits,
        "packagingAmount" to packagingAmount,
        "cardSurcharge" to cardSurcharge,
        "cardSurchargeRule" to cardSurchargeRule,
        "checkoutId" to checkoutId,
        "checkoutTotal" to checkoutTotal,
        "billValues" to billValues,
        "billCounts" to billCounts,
        "creditAccountId" to creditAccountId,
        "creditAccountName" to creditAccountName,
        "creditPersonName" to creditPersonName,
        "resellerId" to resellerId,
        "resellerName" to resellerName,
        "resellerPriceListName" to resellerPriceListName,
        "discountAccountId" to discountAccountId,
        "discountLabel" to discountLabel,
        "transferAccountId" to transferAccountId,
        // Van en el mapa completo porque collectPendingSale reescribe la venta con set():
        // sin ellos, recibir una cuenta ya facturada le borraría la factura.
        "invoiceStatus" to invoiceStatus,
        "dteId" to dteId,
        "invoiceSerie" to invoiceSerie,
        "invoiceNumero" to invoiceNumero,
        "invoiceUuid" to invoiceUuid,
        "invoiceReceptorId" to invoiceReceptorId,
        "invoiceReceptorName" to invoiceReceptorName,
        "invoiceWithoutDetail" to invoiceWithoutDetail,
        "depositId" to depositId,
        "depositFolio" to depositFolio,
        "depositAmount" to depositAmount,
        "externalDeliveryFee" to externalDeliveryFee,
        "externalDteId" to externalDteId,
        "invoiceConflict" to invoiceConflict,
        "voidReason" to voidReason,
        "voidedAt" to voidedAt,
        "voidedByUserId" to voidedByUserId,
        "voidedByUserName" to voidedByUserName,
        "voidedByEmployeeId" to voidedByEmployeeId,
        "bankRefundAmount" to bankRefundAmount,
        "bankRefundDoneAt" to bankRefundDoneAt,
        "bankRefundDoneByName" to bankRefundDoneByName,
        "originalPaymentMethod" to originalPaymentMethod,
        "paymentChangedAt" to paymentChangedAt,
        "paymentChangedByName" to paymentChangedByName,
        "createdAt" to createdAt
    )

    private fun DocumentSnapshot.toSale() = Sale(
        id = id,
        branchId = get<String?>("branchId") ?: "",
        branchName = get<String?>("branchName") ?: "",
        registerId = get<String?>("registerId") ?: "",
        registerName = get<String?>("registerName") ?: "",
        sessionId = get<String?>("sessionId") ?: "",
        cashierId = get<String?>("cashierId") ?: "",
        cashierName = get<String?>("cashierName") ?: "",
        cashierEmployeeId = runCatching { get<String?>("cashierEmployeeId") }.getOrNull() ?: "",
        subtotal = get<Double?>("subtotal") ?: 0.0,
        discount = get<Double?>("discount") ?: 0.0,
        total = get<Double?>("total") ?: 0.0,
        paymentMethod = get<String?>("paymentMethod") ?: SalePaymentMethod.CASH,
        tenderedAmount = get<Double?>("tenderedAmount") ?: 0.0,
        changeAmount = get<Double?>("changeAmount") ?: 0.0,
        status = get<String?>("status") ?: SaleStatus.COMPLETED,
        lineCount = (get<Double?>("lineCount") ?: 0.0).toInt(),
        linkedCustomerOrderId = get<String?>("linkedCustomerOrderId") ?: "",
        // Las ventas anteriores a estos campos son, por definición, pan cobrado en el POS.
        source = get<String?>("source") ?: SaleSource.POS,
        salesChannel = get<String?>("salesChannel") ?: SalesChannel.BAKERY,
        externalId = get<String?>("externalId") ?: "",
        externalUserId = get<String?>("externalUserId") ?: "",
        externalUserName = get<String?>("externalUserName") ?: "",
        externalTableLabel = get<String?>("externalTableLabel") ?: "",
        externalOrigin = runCatching { get<String?>("externalOrigin") }.getOrNull() ?: "",
        externalOrderNumber = get<String?>("externalOrderNumber") ?: "",
        externalOrderAt = readMillis("externalOrderAt"),
        paymentBreakdown = get<Map<String, Double>?>("paymentBreakdown") ?: emptyMap(),
        collectedAt = readMillis("collectedAt"),
        groupIds = runCatching { get<List<String>?>("groupIds") }.getOrNull() ?: emptyList(),
        groupUnits = runCatching { get<List<Double>?>("groupUnits") }.getOrNull() ?: emptyList(),
        // Las escribe el servidor (JS): un 1 llega como entero, no como Double.
        restaurantGroupIds = runCatching { get<List<String>?>("restaurantGroupIds") }.getOrNull() ?: emptyList(),
        restaurantGroupUnits = runCatching { get<List<Double>?>("restaurantGroupUnits") }.getOrNull()
            ?: runCatching { get<List<Long>?>("restaurantGroupUnits")?.map { it.toDouble() } }.getOrNull()
            ?: emptyList(),
        packagingUnits = runCatching { get<Double?>("packagingUnits") }.getOrNull()
            ?: runCatching { get<Long?>("packagingUnits")?.toDouble() }.getOrNull() ?: 0.0,
        packagingAmount = runCatching { get<Double?>("packagingAmount") }.getOrNull()
            ?: runCatching { get<Long?>("packagingAmount")?.toDouble() }.getOrNull() ?: 0.0,
        cardSurcharge = runCatching { get<Double?>("cardSurcharge") }.getOrNull()
            ?: runCatching { get<Long?>("cardSurcharge")?.toDouble() }.getOrNull() ?: 0.0,
        cardSurchargeRule = runCatching { get<String?>("cardSurchargeRule") }.getOrNull() ?: "",
        checkoutId = get<String?>("checkoutId") ?: "",
        checkoutTotal = get<Double?>("checkoutTotal") ?: 0.0,
        billValues = runCatching { get<List<Double>?>("billValues") }.getOrNull() ?: emptyList(),
        billCounts = runCatching { get<List<Double>?>("billCounts") }.getOrNull() ?: emptyList(),
        creditAccountId = get<String?>("creditAccountId") ?: "",
        creditAccountName = get<String?>("creditAccountName") ?: "",
        creditPersonName = get<String?>("creditPersonName") ?: "",
        resellerId = runCatching { get<String?>("resellerId") }.getOrNull() ?: "",
        resellerName = runCatching { get<String?>("resellerName") }.getOrNull() ?: "",
        resellerPriceListName = runCatching { get<String?>("resellerPriceListName") }.getOrNull() ?: "",
        discountAccountId = get<String?>("discountAccountId") ?: "",
        discountLabel = get<String?>("discountLabel") ?: "",
        transferAccountId = get<String?>("transferAccountId") ?: "",
        invoiceStatus = runCatching { get<String?>("invoiceStatus") }.getOrNull() ?: "",
        dteId = runCatching { get<String?>("dteId") }.getOrNull() ?: "",
        invoiceSerie = runCatching { get<String?>("invoiceSerie") }.getOrNull() ?: "",
        invoiceNumero = runCatching { get<String?>("invoiceNumero") }.getOrNull() ?: "",
        invoiceUuid = runCatching { get<String?>("invoiceUuid") }.getOrNull() ?: "",
        invoiceReceptorId = runCatching { get<String?>("invoiceReceptorId") }.getOrNull() ?: "",
        invoiceReceptorName = runCatching { get<String?>("invoiceReceptorName") }.getOrNull() ?: "",
        invoiceWithoutDetail = runCatching { get<Boolean?>("invoiceWithoutDetail") }.getOrNull() ?: false,
        depositId = runCatching { get<String?>("depositId") }.getOrNull() ?: "",
        depositFolio = runCatching { get<String?>("depositFolio") }.getOrNull() ?: "",
        depositAmount = runCatching { get<Double?>("depositAmount") }.getOrNull()
            ?: runCatching { get<Long?>("depositAmount")?.toDouble() }.getOrNull() ?: 0.0,
        externalDeliveryFee = runCatching { get<Double?>("externalDeliveryFee") }.getOrNull()
            ?: runCatching { get<Long?>("externalDeliveryFee")?.toDouble() }.getOrNull() ?: 0.0,
        externalDteId = runCatching { get<String?>("externalDteId") }.getOrNull() ?: "",
        invoiceConflict = runCatching { get<Boolean?>("invoiceConflict") }.getOrNull() ?: false,
        voidReason = runCatching { get<String?>("voidReason") }.getOrNull() ?: "",
        voidedAt = readMillis("voidedAt"),
        voidedByUserId = runCatching { get<String?>("voidedByUserId") }.getOrNull() ?: "",
        voidedByUserName = runCatching { get<String?>("voidedByUserName") }.getOrNull() ?: "",
        voidedByEmployeeId = runCatching { get<String?>("voidedByEmployeeId") }.getOrNull() ?: "",
        bankRefundAmount = runCatching { get<Double?>("bankRefundAmount") }.getOrNull()
            ?: runCatching { get<Long?>("bankRefundAmount")?.toDouble() }.getOrNull() ?: 0.0,
        bankRefundDoneAt = readMillis("bankRefundDoneAt"),
        bankRefundDoneByName = runCatching { get<String?>("bankRefundDoneByName") }.getOrNull() ?: "",
        originalPaymentMethod = runCatching { get<String?>("originalPaymentMethod") }.getOrNull() ?: "",
        paymentChangedAt = readMillis("paymentChangedAt"),
        paymentChangedByName = runCatching { get<String?>("paymentChangedByName") }.getOrNull() ?: "",
        createdAt = readMillis("createdAt")
    )

    private fun SaleLine.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "saleId" to saleId,
        "productId" to productId,
        "productName" to productName,
        "quickGroupId" to quickGroupId,
        "quickGroupName" to quickGroupName,
        "quantity" to quantity,
        "unitPrice" to unitPrice,
        "subtotal" to subtotal,
        "costAtSale" to costAtSale,
        "priceListId" to priceListId,
        "priceSource" to priceSource,
        "stockDeducted" to stockDeducted,
        "linkedIngredientId" to linkedIngredientId,
        "linkedIngredientName" to linkedIngredientName,
        "ingredientUnitsPerSale" to ingredientUnitsPerSale,
        "stockProductId" to stockProductId,
        "stockProductName" to stockProductName,
        "stockUnitsPerSale" to stockUnitsPerSale,
        "packagingItemId" to packagingItemId,
        "cardSurcharge" to cardSurcharge,
        "promotionId" to promotionId,
        "listUnitPrice" to listUnitPrice,
        "comboName" to comboName
    )

    private fun DocumentSnapshot.toLine() = SaleLine(
        id = id,
        saleId = get<String?>("saleId") ?: "",
        productId = get<String?>("productId"),
        productName = get<String?>("productName") ?: "",
        quickGroupId = get<String?>("quickGroupId"),
        quickGroupName = get<String?>("quickGroupName"),
        quantity = get<Double?>("quantity") ?: 0.0,
        unitPrice = get<Double?>("unitPrice") ?: 0.0,
        subtotal = get<Double?>("subtotal") ?: 0.0,
        costAtSale = get<Double?>("costAtSale") ?: 0.0,
        priceListId = get<String?>("priceListId") ?: "",
        priceSource = get<String?>("priceSource") ?: SaleLinePriceSource.PRODUCT_SALE_PRICE,
        stockDeducted = get<Boolean?>("stockDeducted") ?: false,
        linkedIngredientId = runCatching { get<String?>("linkedIngredientId") }.getOrNull() ?: "",
        linkedIngredientName = runCatching { get<String?>("linkedIngredientName") }.getOrNull() ?: "",
        ingredientUnitsPerSale = runCatching { get<Double?>("ingredientUnitsPerSale") }.getOrNull() ?: 0.0,
        stockProductId = runCatching { get<String?>("stockProductId") }.getOrNull() ?: "",
        stockProductName = runCatching { get<String?>("stockProductName") }.getOrNull() ?: "",
        stockUnitsPerSale = runCatching { get<Double?>("stockUnitsPerSale") }.getOrNull() ?: 0.0,
        packagingItemId = runCatching { get<String?>("packagingItemId") }.getOrNull(),
        cardSurcharge = runCatching { get<Boolean?>("cardSurcharge") }.getOrNull() ?: false,
        promotionId = runCatching { get<String?>("promotionId") }.getOrNull() ?: "",
        listUnitPrice = runCatching { get<Double?>("listUnitPrice") }.getOrNull() ?: 0.0,
        comboName = runCatching { get<String?>("comboName") }.getOrNull() ?: ""
    )

    private fun SalesDaily.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "branchId" to branchId,
        "branchName" to branchName,
        "businessDate" to businessDate,
        "dateMillis" to dateMillis,
        "revenue" to revenue,
        "transactionCount" to transactionCount,
        "unitsSold" to unitsSold,
        "paymentTotal" to paymentTotal,
        "paymentCount" to paymentCount,
        "cashierName" to cashierName,
        "cashierTotal" to cashierTotal,
        "cashierCount" to cashierCount,
        "hourTotal" to hourTotal,
        "productName" to productName,
        "productQty" to productQty,
        "productRevenue" to productRevenue,
        "channelRevenue" to channelRevenue,
        "channelCount" to channelCount,
        "channelUnits" to channelUnits,
        "updatedAt" to updatedAt
    )

    // Los mapas se leen con su tipo concreto y SIN runCatching: `get<Map<String, Any?>>()`
    // revienta con "Serializer for Any not found", y taparlo devolvería resúmenes en cero
    // sin que nadie se entere — que es exactamente cómo se perdieron las sugerencias de
    // pedidos en su momento. Si algo se rompe acá, tiene que romperse fuerte.
    private fun DocumentSnapshot.toSalesDaily() = SalesDaily(
        id = id,
        branchId = get<String?>("branchId") ?: "",
        branchName = get<String?>("branchName") ?: "",
        businessDate = get<String?>("businessDate") ?: "",
        dateMillis = readMillis("dateMillis"),
        revenue = get<Double?>("revenue") ?: 0.0,
        transactionCount = (get<Double?>("transactionCount") ?: 0.0).toInt(),
        unitsSold = get<Double?>("unitsSold") ?: 0.0,
        paymentTotal = get<Map<String, Double>?>("paymentTotal") ?: emptyMap(),
        paymentCount = get<Map<String, Int>?>("paymentCount") ?: emptyMap(),
        cashierName = get<Map<String, String>?>("cashierName") ?: emptyMap(),
        cashierTotal = get<Map<String, Double>?>("cashierTotal") ?: emptyMap(),
        cashierCount = get<Map<String, Int>?>("cashierCount") ?: emptyMap(),
        hourTotal = get<Map<String, Double>?>("hourTotal") ?: emptyMap(),
        productName = get<Map<String, String>?>("productName") ?: emptyMap(),
        productQty = get<Map<String, Double>?>("productQty") ?: emptyMap(),
        productRevenue = get<Map<String, Double>?>("productRevenue") ?: emptyMap(),
        channelRevenue = get<Map<String, Double>?>("channelRevenue") ?: emptyMap(),
        channelCount = get<Map<String, Int>?>("channelCount") ?: emptyMap(),
        channelUnits = get<Map<String, Double>?>("channelUnits") ?: emptyMap(),
        updatedAt = readMillis("updatedAt")
    )

    private fun DocumentSnapshot.readMillis(field: String): Long =
        runCatching { get<Timestamp?>(field)?.toMilliseconds()?.toLong() }.getOrNull()
            ?: runCatching { get<Long?>(field) }.getOrNull()
            ?: 0L

    private companion object {
        /**
         * Cuánto se espera al servidor para leer costo/saldo cuando el equipo no lo tiene. Solo
         * pasa con un producto sin existencia en la sucursal (sin documento): eran hasta 2 s
         * antes del vuelto. Con internet el servidor contesta mucho antes; sin él, costo 0.
         */
        const val QUICK_READ_MS = 600L
        /**
         * Cuánto espera el cobro el acuse del servidor antes de dejar la venta "por subir".
         * Era 4 s y con internet lento el vuelto tardaba eso en salir (10 nov 2026). La venta ya
         * quedó en el equipo al llamar commit(); un rechazo tardío lo avisa
         * [ConnectionStatus.failedSales] en cualquier pantalla.
         *
         * 19 nov 2026: 0. Los 700 ms se sentían como "se congeló antes del vuelto" en cada
         * cobro. El paquete ya está aplicado en el equipo (inventario, caja, totales) y el
         * camino sin internet ya funciona así; la espera solo adelantaba el aviso de un rechazo
         * del servidor, que es rarísimo y igual sale por `failedSales`.
         */
        const val CONFIRM_WAIT_MS = 0L
    }
}
