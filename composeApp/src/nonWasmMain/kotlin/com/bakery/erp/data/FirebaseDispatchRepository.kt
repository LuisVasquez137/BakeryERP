package com.bakery.erp.data

import com.bakery.erp.domain.DispatchRepository
import com.bakery.erp.domain.FinishedStockRepository
import com.bakery.erp.domain.PackingCloseResult
import com.bakery.erp.domain.PriceListRepository
import com.bakery.erp.domain.PriceSource
import com.bakery.erp.domain.ResolvedPrice
import com.bakery.erp.domain.ProductionRepository
import com.bakery.erp.domain.report.DiscrepancyStat
import com.bakery.erp.domain.report.DispatchBranchStat
import com.bakery.erp.domain.report.DispatchSummary
import com.bakery.erp.model.DiscrepancyType
import com.bakery.erp.model.DispatchNote
import com.bakery.erp.model.DispatchNoteLine
import com.bakery.erp.model.DispatchStatus
import com.bakery.erp.model.FinishedMovementReference
import com.bakery.erp.model.FinishedMovementType
import com.bakery.erp.model.FinishedStockMovement
import com.bakery.erp.model.PriceSourceTag
import com.bakery.erp.model.ProductionLotStatus
import com.bakery.erp.model.ProductionLot
import com.bakery.erp.model.ProductionLotLine
import com.bakery.erp.model.User
import com.bakery.erp.model.counterPullError
import com.bakery.erp.model.isSelfDispatch
import com.bakery.erp.model.isForCustomer
import com.bakery.erp.model.listRulePrice
import com.bakery.erp.model.stockStillToEnter
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.toMilliseconds
import dev.gitlive.firebase.firestore.where
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

class FirebaseDispatchRepository(
    private val firestore: FirebaseFirestore,
    private val productionRepository: ProductionRepository,
    private val priceListRepository: PriceListRepository,
    private val finishedStockRepository: FinishedStockRepository
) : DispatchRepository {

    private fun notesCol(companyId: String) =
        firestore.collection("companies/$companyId/dispatchNotes")

    private fun linesCol(companyId: String, noteId: String) =
        firestore.collection("companies/$companyId/dispatchNotes/$noteId/lines")

    // ── Lecturas ──────────────────────────────────────────────────────────────

    override suspend fun getNote(companyId: String, noteId: String): DispatchNote? {
        val doc = notesCol(companyId).document(noteId).get()
        if (!doc.exists) return null
        val header = doc.toNote()
        val lines = linesCol(companyId, noteId).get().documents.map { it.toLine() }
        return header.copy(lines = lines, lineCount = lines.size)
    }

    override suspend fun getNotesInRange(
        companyId: String, fromMillis: Long, untilMillis: Long
    ): List<DispatchNote> =
        notesInRange(companyId, fromMillis, untilMillis + 1)
            .sortedByDescending { it.productionDate }

    /**
     * Notas con `productionDate` en `[from, until)`, filtradas en el servidor: leer la colección
     * entera crecía cada día (en oct 2026 el reporte del mes leía las 576 notas dos veces).
     * Todas las notas guardan la fecha como número (revisado 30 oct 2026); el filtro en memoria
     * se queda por si llega alguna vieja con otro tipo.
     */
    private suspend fun notesInRange(companyId: String, fromMillis: Long, untilMillis: Long) =
        notesCol(companyId).where {
            ("productionDate" greaterThanOrEqualTo fromMillis.toDouble()) and
                ("productionDate" lessThan untilMillis.toDouble())
        }.get().documents
            .map { it.toNote() }
            .filter { it.productionDate in fromMillis until untilMillis }

    override suspend fun getNotesForDestination(
        companyId: String, destinationBranchId: String, fromMillis: Long, untilMillis: Long
    ): List<DispatchNote> = coroutineScope {
        // Por fecha en el servidor y la sucursal en memoria: por sucursal traía todas sus notas
        // de la historia (cientos, y crece cada día) para quedarse con las de uno o dos días.
        // Inicio lo llama con cada PIN (19 nov 2026).
        notesInRange(companyId, fromMillis, untilMillis)
            .filter { it.destinationBranchId == destinationBranchId }
            .filter { it.productionDate >= fromMillis && it.productionDate < untilMillis }
            .map { note ->
                async {
                    val lines = linesCol(companyId, note.id).get().documents.map { it.toLine() }
                    note.copy(lines = lines, lineCount = lines.size)
                }
            }.awaitAll()
    }

    override fun observeNotes(
        companyId: String, fromMillis: Long, untilMillis: Long
    ): Flow<List<DispatchNote>> =
        // Rango filtrado en el servidor: escuchar la colección entera bajaba y
        // deserializaba cientos de notas de otros días con cada marca de empaque.
        notesCol(companyId).where {
            ("productionDate" greaterThanOrEqualTo fromMillis.toDouble()) and
                ("productionDate" lessThanOrEqualTo untilMillis.toDouble())
        }.snapshots.map { snapshot ->
            snapshot.documents
                .map { it.toNote() }
                .filter { it.productionDate in fromMillis..untilMillis }
                .sortedByDescending { it.productionDate }
        }.flowOn(Dispatchers.Default)

    // ── Creación automática desde lote completado ─────────────────────────────

    override suspend fun createDispatchNotesForLot(
        companyId: String, lot: ProductionLot, lines: List<ProductionLotLine>, currentUser: User
    ): List<DispatchNote> {
        if (lot.sourceOrderIds.isEmpty()) return emptyList()
        // Idempotencia: no duplicar notas si ya existen para este lote.
        val existing = notesCol(companyId).where { "lotId" equalTo lot.id }.get().documents
            .map { it.toNote() }
        val existingByOrder = existing.associateBy { it.sourceOrderId }
        val lotLinesByProduct = lines.associateBy { it.productId }
        // Lote nacido de un reparto por turnos: dos lotes comparten sourceOrderIds y
        // cada uno produce solo una porción de cada pedido, así que hay que despachar
        // el desglose de la línea y no la cantidad pedida completa.
        //
        // El dato vive en el lote (`isShiftSplit`). El `any { ... }` es solo el
        // fallback para lotes repartidos ANTES de que existiera el flag: sin él
        // esos lotes caerían al camino de lote normal y cada turno despacharía el
        // pedido entero. Nunca al revés — un lote marcado como repartido cuyas
        // líneas perdieron el desglose debe despachar 0, no duplicar.
        val isSplitLot = lot.isShiftSplit || lines.any { it.sourceOrderAllocations.isNotEmpty() }

        val created = mutableListOf<DispatchNote>()
        for (orderId in lot.sourceOrderIds) {
            if (existingByOrder.containsKey(orderId)) continue
            // Pedido de cliente sin nombre guardado (versión vieja, ver
            // `customerIdFromPacheriaOrderId`): se lee de su ficha, si no la nota diría "Bombero".
            val order = productionRepository.getOrder(companyId, orderId)
                ?.let { o ->
                    if (!o.isForCustomer || o.customerName.isNotEmpty()) o
                    else o.copy(customerName = customerNameOf(companyId, o.customerId))
                } ?: continue
            // Pirujo con ajo y miga (trabajos de planta, `model/PlantTask.kt`) no viajan: se
            // quedan en la planta y entran a su inventario al transformar o al embolsar.
            val orderLines = productionRepository.getOrderLines(companyId, orderId)
                .filter { it.plantTask.isEmpty() }
            if (orderLines.isEmpty()) continue

            // Cantidad que le corresponde a ESTA orden en ESTE lote/turno:
            // - Línea con desglose (sourceOrderAllocations no vacío): usar la entrada de
            //   esta orden, o 0 si no aparece (a este turno no le tocó nada del pedido de
            //   esta sucursal para este producto — puede estar 100% en el turno hermano).
            // - Lote de reparto por turnos pero sin línea para este producto (excluido de
            //   este turno por completo, ver `ProductionShift.excludedProductIds`): 0.
            // - Lote normal (sin reparto por turnos): el pedido completo, como siempre.
            fun dispatchQuantityFor(productId: String, requestedQuantity: Double): Double {
                val allocations = lotLinesByProduct[productId]?.sourceOrderAllocations
                return when {
                    !allocations.isNullOrEmpty() -> allocations.find { it.orderId == orderId }?.quantity ?: 0.0
                    isSplitLot -> 0.0
                    else -> requestedQuantity
                }
            }
            val orderLinesForNote = orderLines.map { line ->
                line.copy(requestedQuantity = dispatchQuantityFor(line.productId, line.requestedQuantity))
            }.filter { it.requestedQuantity > 0.0 }
            if (orderLinesForNote.isEmpty()) continue

            val noteRef = notesCol(companyId).document
            val now = Clock.System.now().toEpochMilliseconds()

            // Resolver precios por producto. Todas las líneas comparten la misma lista
            // (resuelta a partir de la sucursal solicitante).
            // Los pedidos especiales no están en ninguna lista de precios (no son
            // productos de catálogo): no se les resuelve precio, llevan el que
            // declaró la encargada al pedirlos —o 0— y NO cuentan para
            // `hasPriceMissing`. Si contaran, un encargo de 5 panes dejaría toda
            // la nota atorada en DRAFT y con ella el reparto del día.
            //
            // En paralelo y no en serie: `resolveWholesalePrice` hace varias lecturas por
            // producto, y con 30 productos × 5 sucursales el recorrido secuencial tardaba
            // 1-2.5 minutos. Ese era el problema real, no la lentitud en sí: como esto
            // corre desde `startLot`, en la pantalla del panadero, cualquier corte en esa
            // ventana (tablet dormida, app cerrada, red caída) dejaba sin nota a las
            // sucursales que faltaban del arreglo. Ver `ensureNotesForStartedLots`.
            // Pedido de un cliente (Jardines): su lista, no la de la sucursal.
            val customerPrices = if (order.isForCustomer)
                customerListPrices(companyId, order.customerId, orderLinesForNote.map { it.productId })
            else null
            val resolutions: List<Pair<com.bakery.erp.model.ProductionOrderLine, ResolvedPrice?>> =
                coroutineScope {
                    orderLinesForNote.map { line ->
                        async {
                            if (line.isSpecial) line to null
                            else if (customerPrices != null) line to (customerPrices[line.productId]
                                ?: ResolvedPrice(0.0, "", "", found = false, source = PriceSource.NONE))
                            else line to priceListRepository.resolveWholesalePrice(
                                companyId, order.sellingBranchId, line.productId
                            )
                        }
                    }.awaitAll()
                }
            val firstResolved = resolutions.firstNotNullOfOrNull { it.second }
            val listId = firstResolved?.priceListId.orEmpty()
            val listName = firstResolved?.priceListName.orEmpty()
            val hasPriceMissing = resolutions.any { (_, resolved) ->
                resolved != null && !resolved.found
            }

            val note = DispatchNote(
                id = noteRef.id,
                lotId = lot.id,
                sourceOrderId = orderId,
                originBranchId = lot.producingBranchId,
                originBranchName = lot.producingBranchName,
                destinationType = if (order.isForCustomer) com.bakery.erp.model.DispatchDestinationType.CUSTOMER
                    else com.bakery.erp.model.DispatchDestinationType.BRANCH,
                destinationBranchId = if (order.isForCustomer) com.bakery.erp.model.customerDestinationId(order.customerId)
                    else order.sellingBranchId,
                destinationBranchName = order.destinationLabel,
                destinationCustomerId = order.customerId,
                destinationCustomerName = order.customerName,
                productionDate = lot.productionDate,
                shiftId = lot.shiftId,
                shiftName = lot.shiftName,
                status = DispatchStatus.DRAFT,
                priceListId = listId,
                priceListName = listName,
                hasPriceMissing = hasPriceMissing,
                lineCount = orderLinesForNote.size,
                plannedUnits = orderLinesForNote.sumOf { it.requestedQuantity },
                createdAt = now,
                updatedAt = now
            )
            noteRef.set(note.toMap())

            // Las líneas también en paralelo: son una escritura por producto y en serie
            // dominaban lo que queda del tiempo de creación de la nota.
            coroutineScope {
            resolutions.map { (line, resolved) -> async {
                val lineRef = linesCol(companyId, noteRef.id).document
                val sourceTag = when {
                    resolved == null             -> PriceSourceTag.SPECIAL_ORDER
                    resolved.source == PriceSource.PRODUCT_OVERRIDE -> PriceSourceTag.PRODUCT_OVERRIDE
                    resolved.source == PriceSource.LIST_FACTOR      -> PriceSourceTag.LIST_FACTOR
                    resolved.source == PriceSource.STANDARD_COST    -> PriceSourceTag.STANDARD_COST
                    else                         -> PriceSourceTag.NONE
                }
                val dispatchLine = DispatchNoteLine(
                    id = lineRef.id,
                    productId = line.productId,
                    productName = line.productName,
                    productUnit = line.productUnit,
                    requestedQuantity = line.requestedQuantity,
                    packedQuantity = line.requestedQuantity, // pre-llenado con lo pedido
                    unitWholesalePrice = resolved?.unitPrice ?: line.specialUnitPrice,
                    priceSource = sourceTag,
                    isSpecial = line.isSpecial,
                    specialRawWeightGrams = line.specialRawWeightGrams,
                    specialRecipeId = line.specialRecipeId,
                    specialRecipeName = line.specialRecipeName
                )
                lineRef.set(dispatchLine.toMap())
            } }.awaitAll()
            }
            created.add(
                note.copy(
                    lines = resolutions.map { (line, resolved) ->
                        line.toDispatchLine(resolved?.unitPrice ?: line.specialUnitPrice)
                    }
                )
            )
        }
        return created
    }

    /**
     * Precio de cada producto en la lista del cliente: precio fijo del producto en la lista, si
     * no la regla de la lista sobre su precio al público. Sin lista = vacío (la nota queda sin
     * precio y no se cierra hasta asignársela).
     */
    /** Nombre del cliente en su ficha; vacío si no se puede leer (la nota cae al de la planta). */
    private suspend fun customerNameOf(companyId: String, customerId: String): String = runCatching {
        firestore.document("companies/$companyId/externalCustomers/$customerId").get()
            .get<String?>("name").orEmpty()
    }.getOrDefault("")

    private suspend fun customerListPrices(
        companyId: String, customerId: String, productIds: List<String>
    ): Map<String, ResolvedPrice> = coroutineScope {
        val customer = firestore.document("companies/$companyId/externalCustomers/$customerId").get()
        val listId = runCatching { customer.get<String?>("priceListId") }.getOrNull().orEmpty()
        if (listId.isEmpty()) return@coroutineScope emptyMap()
        val list = priceListRepository.getList(companyId, listId) ?: return@coroutineScope emptyMap()
        val overrides = runCatching { priceListRepository.getPricesForList(companyId, listId) }.getOrElse { emptyList() }
            .associateBy { it.productId }
        productIds.distinct().map { id ->
            async {
                val public = runCatching {
                    val doc = firestore.document("companies/$companyId/products/$id").get()
                    runCatching { doc.get<Double?>("salePrice") }.getOrNull()
                        ?: runCatching { doc.get<Long?>("salePrice")?.toDouble() }.getOrNull() ?: 0.0
                }.getOrElse { 0.0 }
                val override = overrides[id]?.unitPrice?.takeIf { it > 0.0 }
                val rule = list.listRulePrice(public)
                id to when {
                    override != null -> ResolvedPrice(com.bakery.erp.model.roundToCents(override), list.id, list.name,
                        found = true, source = PriceSource.PRODUCT_OVERRIDE)
                    rule != null -> ResolvedPrice(rule, list.id, list.name, found = true, source = PriceSource.LIST_FACTOR)
                    else -> ResolvedPrice(0.0, list.id, list.name, found = false, source = PriceSource.NONE)
                }
            }
        }.awaitAll().toMap()
    }

    override suspend fun deliverToCustomer(
        companyId: String, noteId: String, receivedBy: String, currentUser: User
    ): DispatchNote {
        val note = getNoteHeader(companyId, noteId) ?: error("No se encontró la nota")
        if (!note.isForCustomer) error("Esta nota no es de un cliente")
        if (note.status in setOf(DispatchStatus.DELIVERED, DispatchStatus.DELIVERED_WITH_DISCREPANCY)) return note
        if (note.status !in setOf(DispatchStatus.READY, DispatchStatus.IN_TRANSIT, DispatchStatus.ARRIVED)) {
            error("Primero hay que terminar de empacarla")
        }
        val lines = linesCol(companyId, noteId).get().documents.map { it.toLine() }
        val now = Clock.System.now().toEpochMilliseconds()
        lines.filter { it.id.isNotEmpty() }.forEach { line ->
            linesCol(companyId, noteId).document(line.id).set(line.copy(receivedQuantity = line.packedQuantity).toMap())
        }
        val delivered = note.copy(
            status = DispatchStatus.DELIVERED,
            totalValueWholesale = lines.sumOf { it.packedQuantity * it.unitWholesalePrice },
            dispatchedAt = note.dispatchedAt ?: now,
            arrivedAt = now,
            arrivedByUserId = currentUser.id,
            arrivedByUserName = currentUser.displayName,
            receivedByUserId = currentUser.id,
            receivedByUserName = currentUser.displayName,
            receivedAt = now,
            hasDiscrepancy = false,
            notes = listOfNotNull(note.notes?.ifBlank { null }, receivedBy.trim().ifBlank { null }?.let { "Recibió: $it" })
                .joinToString(" · ").ifBlank { null },
            updatedAt = now
        )
        notesCol(companyId).document(noteId).set(delivered.toMap())
        return delivered.copy(lines = lines)
    }

    private fun com.bakery.erp.model.ProductionOrderLine.toDispatchLine(unitPrice: Double) =
        DispatchNoteLine(
            productId = productId,
            productName = productName,
            productUnit = productUnit,
            requestedQuantity = requestedQuantity,
            packedQuantity = requestedQuantity,
            unitWholesalePrice = unitPrice,
            isSpecial = isSpecial,
            specialRawWeightGrams = specialRawWeightGrams,
            specialRecipeId = specialRecipeId,
            specialRecipeName = specialRecipeName
        )

    // ── Empaque ───────────────────────────────────────────────────────────────

    override suspend fun savePackedLines(
        companyId: String, noteId: String, lines: List<DispatchNoteLine>, currentUser: User
    ) {
        val note = getNoteHeader(companyId, noteId) ?: return
        if (note.status != DispatchStatus.DRAFT) error("Solo se pueden editar notas en estado DRAFT")
        val now = Clock.System.now().toEpochMilliseconds()
        lines.forEach { line ->
            if (line.id.isNotEmpty()) {
                linesCol(companyId, noteId).document(line.id).set(line.toMap())
            }
        }
        notesCol(companyId).document(noteId).set(
            note.copy(
                packedByUserId = currentUser.id,
                packedByUserName = currentUser.displayName,
                updatedAt = now
            ).toMap()
        )
        refreshPackedUnits(companyId, noteId)
    }

    override suspend fun setLineChecked(
        companyId: String, noteId: String, lineId: String, checkedAtMillis: Long?
    ) {
        val note = getNoteHeader(companyId, noteId) ?: return
        if (note.status != DispatchStatus.DRAFT)
            error("Solo se puede marcar/desmarcar líneas en notas DRAFT")
        // Update puntual — no se reescribe la línea entera, sólo el campo lineCheckedAt
        // (firestoreSafe convierte Long->Double para Web).
        linesCol(companyId, noteId).document(lineId).update(
            mapOf("lineCheckedAt" to checkedAtMillis).firestoreSafe()
        )
        // Recalcula el avance (y de paso sube updatedAt, que es lo que hace refrescar
        // el listener vivo de los demás aparatos).
        refreshPackedUnits(companyId, noteId)
    }

    /**
     * Recalcula `plannedUnits`/`packedUnits` del encabezado desde las líneas. Escritura
     * parcial: varias pantallas reescriben el encabezado completo, y un contador que
     * sumara y restara quedaría desfasado para siempre con la primera carrera; el
     * recálculo se corrige solo en la siguiente marca. Nunca lanza: que falle no puede
     * deshacer la marca del empaque, que es lo que importa.
     */
    private suspend fun refreshPackedUnits(companyId: String, noteId: String) {
        runCatching {
            val lines = linesCol(companyId, noteId).get().documents.map { it.toLine() }
            notesCol(companyId).document(noteId).update(
                mapOf(
                    "plannedUnits" to lines.sumOf { it.requestedQuantity },
                    "packedUnits" to lines.filter { it.lineCheckedAt != null }.sumOf { it.packedQuantity },
                    "updatedAt" to Clock.System.now().toEpochMilliseconds()
                ).firestoreSafe()
            )
        }
    }

    override suspend fun setLinePackedQuantity(
        companyId: String, noteId: String, lineId: String, qty: Double, reason: String?
    ) {
        val note = getNoteHeader(companyId, noteId) ?: return
        if (note.status != DispatchStatus.DRAFT)
            error("Solo se puede editar cantidades en notas DRAFT")
        linesCol(companyId, noteId).document(lineId).update(
            mapOf(
                "packedQuantity" to qty,
                "packedReason" to reason?.takeIf { it.isNotBlank() }
            ).firestoreSafe()
        )
        refreshPackedUnits(companyId, noteId)
    }

    override suspend fun recordPlantRemainderCount(
        companyId: String, noteId: String, lineId: String,
        bakerCount: Double?, sentToBranches: Double, countedByName: String
    ) {
        val note = getNoteHeader(companyId, noteId) ?: return
        if (note.status != DispatchStatus.DRAFT)
            error("Solo se puede contar el pan de la planta mientras la nota está en empaque")
        linesCol(companyId, noteId).document(lineId).update(
            mapOf(
                "plantBakerCount" to bakerCount,
                "plantSentToBranches" to sentToBranches,
                "plantCountedByName" to countedByName
            ).firestoreSafe()
        )
    }

    override suspend fun ensureNotesForStartedLots(
        companyId: String,
        producingBranchId: String,
        dayMillis: Long,
        shiftId: String,
        currentUser: User
    ): List<DispatchNote> {
        // Solo lotes ya arrancados: uno todavía OPEN no debería tener notas.
        val lots = productionRepository
            .getActiveLotsForBranchDate(companyId, producingBranchId, dayMillis, area = null)
            .filter {
                it.shiftId == shiftId &&
                    (it.status == ProductionLotStatus.IN_PROGRESS ||
                        it.status == ProductionLotStatus.COMPLETED)
            }
        if (lots.isEmpty()) return emptyList()

        val created = mutableListOf<DispatchNote>()
        for (lot in lots) {
            // Barato en el caso normal: una consulta por lote y, si están todas, no escribe.
            val existing = notesCol(companyId).where { "lotId" equalTo lot.id }.get().documents
                .map { it.get<String?>("sourceOrderId") ?: "" }
                .toSet()
            if (lot.sourceOrderIds.all { it in existing }) continue
            val lines = productionRepository.getLotLines(companyId, lot.id)
            created += createDispatchNotesForLot(companyId, lot, lines, currentUser)
        }
        return created
    }

    /**
     * Encabezados + líneas del turno, todo por listeners vivos.
     *
     * Antes escuchaba la colección ENTERA de notas (todas las de todos los días) y, con
     * cada cambio, el ViewModel volvía a bajar cada nota del turno con sus líneas. Marcar
     * un pan disparaba eso dos veces (línea + encabezado) y la deserialización corría en
     * el hilo principal: la app se congelaba 1-2 s por check. Ahora:
     *  - el encabezado se filtra por día en el servidor (solo las notas de ese día);
     *  - cada nota tiene su propio listener de líneas, que Firestore resuelve desde la
     *    caché local al instante (también con la escritura todavía pendiente);
     *  - los listeners de líneas solo se rehacen si cambia QUÉ notas hay, no con cada
     *    cambio de `packedUnits`/`updatedAt` del encabezado;
     *  - todo el armado corre fuera del hilo principal.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observePackingViewForBranchDateShift(
        companyId: String,
        producingBranchId: String,
        dayMillis: Long,
        shiftId: String
    ): Flow<List<DispatchNote>> {
        val (from, until) = calendarDayBounds(dayMillis)
        val headers: Flow<List<DispatchNote>> = notesCol(companyId).where {
            ("productionDate" greaterThanOrEqualTo from.toDouble()) and
                ("productionDate" lessThanOrEqualTo until.toDouble())
        }.snapshots.map { snapshot ->
            snapshot.documents
                .map { it.toNote() }
                .filter {
                    it.status == DispatchStatus.DRAFT &&
                        it.originBranchId == producingBranchId &&
                        it.shiftId == shiftId &&
                        it.productionDate in from..until
                }
                .sortedBy { it.destinationBranchName }
        }.distinctUntilChanged()
        val linesByNote: Flow<Map<String, List<DispatchNoteLine>>> = headers
            .map { list -> list.map { it.id } }
            .distinctUntilChanged()
            .flatMapLatest { ids ->
                if (ids.isEmpty()) flowOf(emptyMap())
                else combine(ids.map { id ->
                    linesCol(companyId, id).snapshots.map { snap ->
                        id to snap.documents.map { it.toLine() }
                    }
                }) { pairs -> pairs.toMap() }
            }
        return combine(headers, linesByNote) { hs, lines ->
            // Una nota recién aparecida espera a que llegue su primer lote de líneas
            // (unos milisegundos) en vez de mostrarse vacía.
            hs.mapNotNull { h -> lines[h.id]?.let { l -> h.copy(lines = l, lineCount = l.size) } }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    override suspend fun closePackingForBranchDateShift(
        companyId: String,
        producingBranchId: String,
        dayMillis: Long,
        shiftId: String,
        currentUser: User
    ): PackingCloseResult {
        val (from, until) = calendarDayBounds(dayMillis)
        val notes = notesCol(companyId).where {
            ("productionDate" greaterThanOrEqualTo from.toDouble()) and
                ("productionDate" lessThanOrEqualTo until.toDouble())
        }.get().documents
            .map { it.toNote() }
            .filter {
                it.status == DispatchStatus.DRAFT &&
                    it.originBranchId == producingBranchId &&
                    it.shiftId == shiftId &&
                    it.productionDate in from..until
            }
        var promoted = 0
        var pendingChecks = 0
        var pendingPrices = 0
        var deliveredLocally = 0
        for (note in notes) {
            val lines = linesCol(companyId, note.id).get().documents.map { it.toLine() }
            if (lines.isEmpty()) continue
            val allChecked = lines.all { it.lineCheckedAt != null }
            val hasUnpriced = lines.any { it.priceSource == PriceSourceTag.NONE && it.packedQuantity > 0 }
            when {
                !allChecked -> pendingChecks++
                hasUnpriced -> pendingPrices++
                else -> {
                    runCatching { closeNoteAfterPacking(companyId, note.id, currentUser) }
                        .onSuccess { local -> promoted++; if (local) deliveredLocally++ }
                        .onFailure { pendingPrices++ }
                }
            }
        }
        return PackingCloseResult(promoted, pendingChecks, pendingPrices, deliveredLocally)
    }

    override suspend fun closeNoteAfterPacking(
        companyId: String,
        noteId: String,
        currentUser: User
    ): Boolean {
        val note = getNoteHeader(companyId, noteId) ?: return false
        markReady(companyId, noteId, currentUser)
        // El pan de la propia planta no viaja: el conteo del empaque ES la recepción.
        if (note.originBranchId != note.destinationBranchId) return false
        markAsLocalDispatch(companyId, noteId, currentUser)
        return true
    }

    override suspend fun markReady(companyId: String, noteId: String, currentUser: User) {
        val note = getNoteHeader(companyId, noteId) ?: return
        if (note.status != DispatchStatus.DRAFT) error("La nota no está en estado DRAFT")
        val lines = linesCol(companyId, noteId).get().documents.map { it.toLine() }
        if (lines.any { it.priceSource == PriceSourceTag.NONE && it.packedQuantity > 0 }) {
            error("Hay líneas sin precio definido. Configura el precio en la lista o un override en el producto antes de cerrar la nota.")
        }
        val total = lines.sumOf { it.packedQuantity * it.unitWholesalePrice }
        val now = Clock.System.now().toEpochMilliseconds()
        notesCol(companyId).document(noteId).set(
            note.copy(
                status = DispatchStatus.READY,
                totalValueWholesale = total,
                hasPriceMissing = false,
                packedByUserId = currentUser.id,
                packedByUserName = currentUser.displayName,
                packedAt = now,
                updatedAt = now
            ).toMap()
        )
    }

    override suspend fun markInTransit(
        companyId: String, noteId: String, currentUser: User, deliveryRunId: String
    ) {
        val note = getNoteHeader(companyId, noteId) ?: return
        if (note.status != DispatchStatus.READY) error("La nota no está lista para enviar")
        val now = Clock.System.now().toEpochMilliseconds()
        notesCol(companyId).document(noteId).set(
            note.copy(
                status = DispatchStatus.IN_TRANSIT,
                dispatchedAt = now,
                deliveryRunId = deliveryRunId,
                updatedAt = now
            ).toMap()
        )
    }

    override suspend fun getNotesForRunForm(
        companyId: String,
        originBranchId: String,
        dayMillis: Long,
        currentRunId: String
    ): List<DispatchNote> {
        val (from, until) = calendarDayBounds(dayMillis)
        return notesCol(companyId).where { "originBranchId" equalTo originBranchId }.get()
            .documents
            .map { it.toNote() }
            .filter { it.productionDate in from..until }
            .filter {
                it.status == DispatchStatus.READY ||
                    (it.status == DispatchStatus.IN_TRANSIT && it.deliveryRunId == currentRunId)
            }
            // El pan de la propia planta no sube al camión: se queda en su mostrador.
            // Ofrecerlo como parada era una invitación a un viaje que no existe, y la
            // nota quedaba IN_TRANSIT para siempre esperando un acuse de llegada que
            // nadie iba a firmar — de paso trabando el auto-cierre de la hoja, que
            // exige que TODAS las paradas estén entregadas. Sigue apareciendo si ya
            // está en ESTA hoja, para que se pueda quitar de ahí.
            .filter {
                (it.originBranchId != it.destinationBranchId && !it.isForCustomer) ||
                    (it.status == DispatchStatus.IN_TRANSIT && it.deliveryRunId == currentRunId)
            }
            .sortedBy { it.destinationBranchName }
    }

    override suspend fun unassignFromRun(companyId: String, noteId: String) {
        val note = getNoteHeader(companyId, noteId) ?: return
        // Solo se puede desasignar si aún no se recibió. ARRIVED no se permite revertir
        // porque ya hay un acuse de llegada en la sucursal.
        if (note.status != DispatchStatus.IN_TRANSIT) return
        val now = Clock.System.now().toEpochMilliseconds()
        notesCol(companyId).document(noteId).set(
            note.copy(
                status = DispatchStatus.READY,
                deliveryRunId = "",
                dispatchedAt = null,
                updatedAt = now
            ).toMap()
        )
    }

    override suspend fun adjustNoteLineForOrder(
        companyId: String,
        noteId: String,
        orderLine: com.bakery.erp.model.ProductionOrderLine,
        newRequested: Double
    ) {
        // Trabajo de planta (pirujo con ajo, miga): nunca está en la nota, no hay nada que ajustar.
        if (orderLine.plantTask.isNotEmpty()) return
        val note = getNote(companyId, noteId) ?: error("No se encontró la nota de despacho")
        if (note.status != DispatchStatus.DRAFT) error("La nota ya no está en preparación")
        val existing = note.lines.find { it.productId == orderLine.productId && !it.isSpecial }
        if (existing?.lineCheckedAt != null) error("Ese producto ya se empacó para esta sucursal")
        val now = Clock.System.now().toEpochMilliseconds()
        var priceMissing = note.hasPriceMissing

        when {
            // Con pan ya sacado a la tienda la línea se queda (en cero pedido): es lo que
            // dice cuánto entró, y el conteo del resto la necesita.
            existing != null && newRequested <= 0.0 && existing.counterPulledQuantity <= 0.0 ->
                linesCol(companyId, noteId).document(existing.id).delete()
            existing != null -> {
                // Si el empaque todavía no tocó el número (sigue igual a lo pedido),
                // acompaña al pedido; si ya lo cambió, se respeta y la diferencia
                // queda a la vista para que la justifique.
                val packed = if (existing.packedQuantity == existing.requestedQuantity) newRequested
                    else existing.packedQuantity
                linesCol(companyId, noteId).document(existing.id).update(
                    mapOf("requestedQuantity" to newRequested, "packedQuantity" to packed).firestoreSafe()
                )
            }
            newRequested > 0.0 -> {
                val resolved = priceListRepository.resolveWholesalePrice(
                    companyId, note.destinationBranchId, orderLine.productId
                )
                val lineRef = linesCol(companyId, noteId).document
                lineRef.set(
                    DispatchNoteLine(
                        id = lineRef.id,
                        productId = orderLine.productId,
                        productName = orderLine.productName,
                        productUnit = orderLine.productUnit,
                        requestedQuantity = newRequested,
                        packedQuantity = newRequested,
                        unitWholesalePrice = resolved.unitPrice,
                        priceSource = when (resolved.source) {
                            PriceSource.PRODUCT_OVERRIDE -> PriceSourceTag.PRODUCT_OVERRIDE
                            PriceSource.LIST_FACTOR -> PriceSourceTag.LIST_FACTOR
                            PriceSource.STANDARD_COST -> PriceSourceTag.STANDARD_COST
                            else -> PriceSourceTag.NONE
                        }
                    ).toMap()
                )
                if (!resolved.found) priceMissing = true
            }
        }

        val remaining = linesCol(companyId, noteId).get().documents.size
        if (remaining == 0) {
            // Sin pan para esta sucursal en este turno: una nota vacía quedaría en el
            // empaque esperando que alguien la cierre. Es DRAFT, no documenta nada físico.
            notesCol(companyId).document(noteId).delete()
            return
        }
        notesCol(companyId).document(noteId).update(
            mapOf("lineCount" to remaining, "hasPriceMissing" to priceMissing, "updatedAt" to now).firestoreSafe()
        )
        refreshPackedUnits(companyId, noteId)
    }

    private fun legStatsCol(companyId: String) =
        firestore.collection("companies/$companyId/deliveryLegStats")

    override suspend fun getDeliveryLegStats(
        companyId: String,
        originBranchId: String
    ): Map<String, com.bakery.erp.model.DeliveryLegStat> = runCatching {
        legStatsCol(companyId).where { "originBranchId" equalTo originBranchId }.get().documents
            .map { d ->
                com.bakery.erp.model.DeliveryLegStat(
                    originBranchId = originBranchId,
                    destinationBranchId = d.get<String?>("destinationBranchId") ?: "",
                    avgMinutes = runCatching { d.get<Double?>("avgMinutes") }.getOrNull() ?: 0.0,
                    samples = runCatching { d.get<Double?>("samples") }.getOrNull()?.toInt() ?: 0
                )
            }
            .associateBy { it.destinationBranchId }
    }.getOrElse { emptyMap() }

    /**
     * Suma la llegada de [note] al promedio de su tramo (planta → sucursal). Es lo que
     * permite decirle a la sucursal cuánto le falta al camión sin GPS. Nunca lanza: un
     * fallo acá no puede deshacer la firma de la llegada, que es lo que importa.
     */
    private suspend fun recordLegSample(companyId: String, note: DispatchNote, arrivedAt: Long) {
        runCatching {
            val dispatchedAt = note.dispatchedAt ?: return
            if (note.originBranchId == note.destinationBranchId) return
            val docId = "${note.originBranchId}_${note.destinationBranchId}"
            val ref = legStatsCol(companyId).document(docId)
            val snap = ref.get()
            val current = if (!snap.exists) null else com.bakery.erp.model.DeliveryLegStat(
                originBranchId = note.originBranchId,
                destinationBranchId = note.destinationBranchId,
                avgMinutes = runCatching { snap.get<Double?>("avgMinutes") }.getOrNull() ?: 0.0,
                samples = runCatching { snap.get<Double?>("samples") }.getOrNull()?.toInt() ?: 0
            )
            val sample = (arrivedAt - dispatchedAt) / 60_000.0
            val (avg, samples) = com.bakery.erp.model.updatedLegMinutes(current, sample) ?: return
            ref.set(
                firestoreSafeOf(
                    "originBranchId" to note.originBranchId,
                    "destinationBranchId" to note.destinationBranchId,
                    "destinationBranchName" to note.destinationBranchName,
                    "avgMinutes" to avg,
                    "samples" to samples.toDouble(),
                    "updatedAt" to arrivedAt
                )
            )
        }
    }

    override suspend fun getNotesForOrder(companyId: String, orderId: String): List<DispatchNote> {
        if (orderId.isEmpty()) return emptyList()
        return notesCol(companyId).where { "sourceOrderId" equalTo orderId }
            .get().documents.map { it.toNote() }
    }

    override suspend fun deleteNote(companyId: String, noteId: String) {
        linesCol(companyId, noteId).get().documents.forEach { line ->
            runCatching { linesCol(companyId, noteId).document(line.id).delete() }
        }
        notesCol(companyId).document(noteId).delete()
    }

    private fun calendarDayBounds(dayMillis: Long): Pair<Long, Long> {
        // Acepta cualquier millis dentro del día y devuelve [00:00, 23:59:59.999] en TZ local.
        val tz = TimeZone.currentSystemDefault()
        val date: LocalDate = Instant.fromEpochMilliseconds(dayMillis).toLocalDateTime(tz).date
        val from = LocalDateTime(date, LocalTime(0, 0)).toInstant(tz).toEpochMilliseconds()
        val nextDay = date.plus(1, DateTimeUnit.DAY)
        val until = LocalDateTime(nextDay, LocalTime(0, 0)).toInstant(tz).toEpochMilliseconds() - 1
        return from to until
    }

    // ── Llegada y recepción ───────────────────────────────────────────────────

    override suspend fun setBasketsSent(companyId: String, noteId: String, count: Int) {
        notesCol(companyId).document(noteId).update(
            mapOf("basketsSent" to count, "updatedAt" to Clock.System.now().toEpochMilliseconds()).firestoreSafe()
        )
    }

    override suspend fun acknowledgeArrival(
        companyId: String, noteId: String, lines: List<DispatchNoteLine>, currentUser: User,
        basketsReceived: Int?
    ) {
        val note = getNoteHeader(companyId, noteId) ?: return
        if (note.status != DispatchStatus.IN_TRANSIT) {
            error("Solo se puede reportar llegada de notas en tránsito")
        }
        val now = Clock.System.now().toEpochMilliseconds()

        // Persistir el checklist de llegada (lineArrivedConfirmedAt) por producto.
        // Si una línea viene sin id (defensivo, no debería) se omite.
        lines.forEach { line ->
            if (line.id.isNotEmpty()) {
                linesCol(companyId, noteId).document(line.id).update(
                    mapOf("lineArrivedConfirmedAt" to line.lineArrivedConfirmedAt).firestoreSafe()
                )
            }
        }

        notesCol(companyId).document(noteId).set(
            note.copy(
                status = DispatchStatus.ARRIVED,
                arrivedAt = now,
                basketsReceived = basketsReceived ?: note.basketsReceived,
                arrivedByUserId = currentUser.id,
                arrivedByUserName = currentUser.displayName,
                updatedAt = now
            ).toMap()
        )
        recordLegSample(companyId, note, now)
    }

    override suspend fun confirmReception(
        companyId: String, noteId: String, lines: List<DispatchNoteLine>, currentUser: User
    ) {
        val note = getNoteHeader(companyId, noteId) ?: return
        // Ya recibida: el conteo quedó cerrado y no se reescribe; lo único que puede
        // faltar es que su pan termine de entrar (reintento después de una falla).
        if (note.status == DispatchStatus.DELIVERED ||
            note.status == DispatchStatus.DELIVERED_WITH_DISCREPANCY) {
            applyReceptionStock(companyId, note)
            return
        }
        if (note.status != DispatchStatus.IN_TRANSIT && note.status != DispatchStatus.ARRIVED) {
            error("La nota no está en tránsito ni en estado de llegada")
        }
        val now = Clock.System.now().toEpochMilliseconds()

        // Persistir líneas con receivedQuantity + razones.
        lines.forEach { line ->
            if (line.id.isNotEmpty()) linesCol(companyId, noteId).document(line.id).set(line.toMap())
        }

        val hasDiscrepancy = lines.any { it.receivedQuantity != it.packedQuantity }
        val newStatus = if (hasDiscrepancy) DispatchStatus.DELIVERED_WITH_DISCREPANCY
                        else DispatchStatus.DELIVERED
        // Encabezado antes que stock (un reintento choca con la guarda de estado), pero con
        // `stockPending` prendido: si el ingreso no termina, la nota no queda "recibida" a
        // secas sino marcada para que `completePendingReceptions` la termine.
        val received = note.copy(
            status = newStatus,
            hasDiscrepancy = hasDiscrepancy,
            receivedByUserId = currentUser.id,
            receivedByUserName = currentUser.displayName,
            receivedAt = now,
            updatedAt = now,
            stockPending = true
        )
        notesCol(companyId).document(noteId).set(received.toMap())
        // Flujo rápido (se contó sin firmar antes la llegada): la llegada es ahora.
        if (note.status == DispatchStatus.IN_TRANSIT) recordLegSample(companyId, note, now)

        applyReceptionStock(companyId, received, lines)
    }

    override suspend fun completePendingReceptions(companyId: String): List<DispatchNote> {
        // Las de hace un momento probablemente se están cargando en la caja que las recibió:
        // no se tocan (sería seguro por los ids fijos, pero el aviso "había quedado a
        // medias" sería falso).
        val cutoff = Clock.System.now().toEpochMilliseconds() - PENDING_GRACE_MS
        return notesCol(companyId).where { "stockPending" equalTo true }.get().documents
            .map { it.toNote() }
            .filter { it.isStalledReception(cutoff) }
            .onEach { applyReceptionStock(companyId, it) }
    }

    override fun observePendingReceptions(companyId: String): Flow<List<DispatchNote>> =
        notesCol(companyId).where { "stockPending" equalTo true }.snapshots.map { snap ->
            snap.documents.map { it.toNote() }.filter { it.isStalledReception(Long.MAX_VALUE) }
        }

    private fun DispatchNote.isStalledReception(cutoff: Long): Boolean =
        stockPending &&
            (status == DispatchStatus.DELIVERED || status == DispatchStatus.DELIVERED_WITH_DISCREPANCY) &&
            (receivedAt ?: 0L) < cutoff

    /**
     * Ingresa el pan recibido al inventario de la sucursal destino, sin poder duplicarlo.
     *
     * Un movimiento por producto con id fijo `recepcion_{nota}_{producto}` vía
     * `applyMovementOnce`: reintentar (la misma encargada, otra caja o la reparación
     * automática) nunca suma dos veces. Se agrupa por producto porque una nota puede
     * repetirlo (especiales consolidados).
     *
     * Notas recibidas antes de este cambio tienen ingresos con id al azar: lo que ya entró
     * así se resta y solo se ingresa lo que falta. Al final apaga `stockPending` con una
     * escritura parcial (otro proceso puede estar reescribiendo el encabezado).
     */
    private suspend fun applyReceptionStock(
        companyId: String,
        note: DispatchNote,
        knownLines: List<DispatchNoteLine>? = null
    ) {
        val lines = knownLines ?: linesCol(companyId, note.id).get().documents.map { it.toLine() }
        val byProduct = lines.filter { it.receivedQuantity > 0 && it.productId.isNotEmpty() }
            .groupBy { it.productId }
        val legacyByProduct = receptionQuantitiesByProduct(companyId, note.id, fixedOnly = false)

        // En paralelo: cada producto es su propio documento de stock, así que las
        // transacciones no se pisan (por eso se agrupó por producto arriba). En serie una
        // nota de 30 productos tardaba ~10 s con la encargada esperando.
        coroutineScope {
            byProduct.map { (productId, productLines) -> async {
            val expected = productLines.sumOf { it.receivedQuantity }
            val missing = expected - (legacyByProduct[productId] ?: 0.0)
            if (missing <= 0.0) return@async
            val value = productLines.sumOf { it.receivedQuantity * it.unitWholesalePrice }
            finishedStockRepository.applyMovementOnce(
                companyId = companyId,
                movementId = "$RECEPTION_MOVE_PREFIX${note.id}_$productId",
                movement = FinishedStockMovement(
                    productId = productId,
                    productName = productLines.first().productName,
                    branchId = note.destinationBranchId,
                    branchName = note.destinationBranchName,
                    type = FinishedMovementType.RECEPCION,
                    quantity = missing,
                    unitPriceAtMovement = if (expected > 0) value / expected else 0.0,
                    referenceType = FinishedMovementReference.DISPATCH,
                    referenceId = note.id,
                    reason = null,
                    createdByUserId = note.receivedByUserId,
                    createdByUserName = note.receivedByUserName
                )
            )
            } }.awaitAll()
        }
        // Verificar contra el servidor antes de dar la recepción por terminada: lo que la
        // encargada ve como "Conteo registrado" tiene que estar de verdad en el Kardex.
        val inKardex = receptionQuantitiesByProduct(companyId, note.id, fixedOnly = null)
        val short = byProduct.filter { (productId, productLines) ->
            (inKardex[productId] ?: 0.0) + 0.0001 < productLines.sumOf { it.receivedQuantity }
        }
        if (short.isNotEmpty()) {
            error(
                "faltan ${short.size} producto(s) por entrar: " +
                    short.values.joinToString(", ") { it.first().productName }
            )
        }
        notesCol(companyId).document(note.id).update(mapOf("stockPending" to false))
    }

    override suspend fun getReceptionStockByProduct(companyId: String, noteId: String): Map<String, Double> =
        receptionQuantitiesByProduct(companyId, noteId, fixedOnly = null)

    /**
     * Unidades RECEPCION ya escritas para la nota, por producto. `fixedOnly = false` solo
     * las viejas (id al azar), `true` solo las de id fijo, `null` todas.
     */
    private suspend fun receptionQuantitiesByProduct(
        companyId: String,
        noteId: String,
        fixedOnly: Boolean?
    ): Map<String, Double> = firestore
        .collection("companies/$companyId/finishedMovements")
        .where { "referenceId" equalTo noteId }
        .get().documents
        .filter { fixedOnly == null || it.id.startsWith(RECEPTION_MOVE_PREFIX) == fixedOnly }
        .filter { (it.get<String?>("type") ?: "") == FinishedMovementType.RECEPCION }
        .groupBy { it.get<String?>("productId") ?: "" }
        .mapValues { (_, docs) ->
            // Un script de administración escribe enteros: se leen igual.
            docs.sumOf { d ->
                runCatching { d.get<Double?>("quantity") }.getOrNull()
                    ?: runCatching { d.get<Long?>("quantity")?.toDouble() }.getOrNull() ?: 0.0
            }
        }

    override suspend fun cancelNote(
        companyId: String,
        noteId: String,
        currentUser: User,
        reason: String?
    ) {
        val note = getNoteHeader(companyId, noteId) ?: return
        if (note.status == DispatchStatus.IN_TRANSIT ||
            DispatchStatus.isTerminal(note.status)) {
            error("No se puede cancelar una nota en tránsito o ya cerrada")
        }
        val lines = linesCol(companyId, noteId).get().documents.map { it.toLine() }
        val hasBread = lines.any { it.packedQuantity > 0 }
        val now = Clock.System.now().toEpochMilliseconds()

        // El encabezado se escribe ANTES de mover stock, igual que `receivePurchase`:
        // si el ingreso falla a media aplicación, la nota ya está CANCELLED y un
        // reintento choca con la guarda de arriba en vez de sumar el pan dos veces.
        notesCol(companyId).document(noteId).set(
            note.copy(
                status = DispatchStatus.CANCELLED,
                statusBeforeCancel = note.status,
                cancelledAt = now,
                cancelledByUserId = currentUser.id,
                cancelledByUserName = currentUser.displayName.ifEmpty { currentUser.email },
                cancelReason = reason?.takeIf { it.isNotBlank() },
                plantAbsorbedAtCancel = hasBread,
                updatedAt = now
            ).toMap()
        )
        if (hasBread) {
            applyPlantAbsorption(
                companyId = companyId,
                note = note,
                lines = lines,
                currentUser = currentUser,
                sign = 1.0,
                reason = listOfNotNull(
                    "Nota cancelada (${note.destinationBranchName}) — el pan queda en planta",
                    reason?.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
            )
        }
    }

    override suspend fun restoreNote(companyId: String, noteId: String, currentUser: User) {
        val note = getNoteHeader(companyId, noteId) ?: return
        if (note.status != DispatchStatus.CANCELLED) {
            error("Solo se puede restaurar una nota cancelada")
        }
        // Notas canceladas antes de que existiera `statusBeforeCancel` no dicen de
        // dónde venían: vuelven a DRAFT, que es el punto del ciclo donde todo se
        // puede volver a decidir (empacar, cantidades, precios).
        val target = note.statusBeforeCancel
            .takeIf { it == DispatchStatus.DRAFT || it == DispatchStatus.READY }
            ?: DispatchStatus.DRAFT
        val lines = linesCol(companyId, noteId).get().documents.map { it.toLine() }
        val now = Clock.System.now().toEpochMilliseconds()

        notesCol(companyId).document(noteId).set(
            note.copy(
                status = target,
                statusBeforeCancel = "",
                cancelledAt = null,
                cancelledByUserId = "",
                cancelledByUserName = "",
                cancelReason = null,
                plantAbsorbedAtCancel = false,
                updatedAt = now
            ).toMap()
        )
        if (note.plantAbsorbedAtCancel) {
            applyPlantAbsorption(
                companyId = companyId,
                note = note,
                lines = lines,
                currentUser = currentUser,
                sign = -1.0,
                reason = "Nota restaurada (${note.destinationBranchName}) — el pan vuelve al despacho"
            )
        }
    }

    /**
     * Mueve el pan de la nota contra el inventario de terminado de la PLANTA
     * ([DispatchNote.originBranchId]), con `sign = +1` al cancelar y `sign = -1` al
     * restaurar. Un solo helper para los dos sentidos: si el ingreso y el egreso se
     * escribieran por separado terminarían usando cantidades distintas —el bug clásico
     * de todo reverso escrito aparte— y la planta quedaría con pan fantasma.
     *
     * Se agrupa por producto porque una nota puede traer el mismo `productId` en dos
     * líneas (especiales consolidados), y `applyMovement` lee-modifica-escribe el stock:
     * dos llamadas seguidas sobre el mismo doc pueden pisarse.
     */
    private suspend fun applyPlantAbsorption(
        companyId: String,
        note: DispatchNote,
        lines: List<DispatchNoteLine>,
        currentUser: User,
        sign: Double,
        reason: String
    ) {
        val now = Clock.System.now().toEpochMilliseconds()
        val userName = currentUser.displayName.ifEmpty { currentUser.email }
        // Lo que se sacó a la tienda durante el empaque ya entró al inventario.
        lines.filter { it.stockStillToEnter() > 0 }
            .groupBy { it.productId }
            .forEach { (productId, group) ->
                val units = group.sumOf { it.stockStillToEnter() }
                runCatching {
                    finishedStockRepository.applyMovement(
                        companyId,
                        FinishedStockMovement(
                            productId = productId,
                            productName = group.first().productName,
                            branchId = note.originBranchId,
                            branchName = note.originBranchName,
                            type = FinishedMovementType.AJUSTE,
                            quantity = sign * units,
                            unitPriceAtMovement = group.first().unitWholesalePrice,
                            referenceType = FinishedMovementReference.DISPATCH,
                            referenceId = note.id,
                            reason = reason,
                            createdByUserId = currentUser.id,
                            createdByUserName = userName,
                            createdAt = now
                        )
                    )
                }
            }
    }

    override suspend fun markAsLocalDispatch(
        companyId: String, noteId: String, currentUser: User
    ) {
        val note = getNoteHeader(companyId, noteId) ?: return
        if (note.originBranchId != note.destinationBranchId) {
            error("Solo aplica cuando la planta productora es la misma sucursal de destino")
        }
        if (note.status != DispatchStatus.READY) {
            error("La nota no está lista para mostrador (debe estar en estado Lista)")
        }
        val lines = linesCol(companyId, noteId).get().documents.map { it.toLine() }
        if (lines.any { it.priceSource == PriceSourceTag.NONE && it.packedQuantity > 0 }) {
            error("Hay líneas sin precio definido. Configura el precio antes de cerrar.")
        }
        val now = Clock.System.now().toEpochMilliseconds()

        // Salto: READY → DELIVERED (sin pasar por IN_TRANSIT/ARRIVED)
        notesCol(companyId).document(noteId).set(
            note.copy(
                status = DispatchStatus.DELIVERED,
                dispatchedAt = now,
                arrivedAt = now,
                arrivedByUserId = currentUser.id,
                arrivedByUserName = currentUser.displayName,
                receivedByUserId = currentUser.id,
                receivedByUserName = currentUser.displayName,
                receivedAt = now,
                hasDiscrepancy = false,
                updatedAt = now
            ).toMap()
        )

        // Suma directa a FinishedProductStock + Kardex.
        lines.filter { it.packedQuantity > 0 }.forEach { line ->
            // Para self-dispatch, receivedQuantity = packedQuantity (no hay merma en tránsito).
            linesCol(companyId, noteId).document(line.id).set(
                line.copy(receivedQuantity = line.packedQuantity).toMap()
            )
            // Lo sacado a tienda durante el empaque ya entró: solo falta el resto.
            val toEnter = line.stockStillToEnter()
            if (toEnter <= 0.0) return@forEach
            finishedStockRepository.applyMovement(
                companyId = companyId,
                movement = FinishedStockMovement(
                    productId = line.productId,
                    productName = line.productName,
                    branchId = note.destinationBranchId,
                    branchName = note.destinationBranchName,
                    type = FinishedMovementType.RECEPCION,
                    quantity = toEnter,
                    unitPriceAtMovement = line.unitWholesalePrice,
                    referenceType = FinishedMovementReference.DISPATCH,
                    referenceId = noteId,
                    reason = "Producción propia (mostrador)",
                    createdByUserId = currentUser.id,
                    createdByUserName = currentUser.displayName
                )
            )
        }
    }

    override suspend fun pullToPlantCounter(
        companyId: String,
        noteId: String,
        deltasByLineId: Map<String, Double>,
        currentUser: User
    ) {
        val note = getNote(companyId, noteId) ?: error("No se encontró el listado de la planta")
        if (!note.isSelfDispatch) error("Solo se saca a tienda del pan de la propia planta")
        if (note.status != DispatchStatus.DRAFT) {
            error("El empaque de la planta ya se cerró: ese pan ya está en la tienda")
        }
        val linesById = note.lines.associateBy { it.id }
        val deltas = deltasByLineId.filterValues { it != 0.0 }
        // Todo o nada en la validación: un error a la mitad dejaría la mitad del pan adentro.
        deltas.forEach { (lineId, delta) ->
            val line = linesById[lineId] ?: error("Ese pan ya no está en el listado de la planta")
            line.counterPullError(delta)?.let { error(it) }
        }
        val userName = currentUser.displayName.ifEmpty { currentUser.email }
        for ((lineId, delta) in deltas) {
            val line = linesById.getValue(lineId)
            // La línea antes que el stock (como el encabezado en `receivePurchase`): si el
            // movimiento falla, al cerrar la nota entra lo que falta y no se pierde pan.
            // Suma en el servidor: dos aparatos pueden estar sacando pan a la vez.
            linesCol(companyId, noteId).document(lineId).update(
                mapOf("counterPulledQuantity" to incrementBy(delta))
            )
            finishedStockRepository.applyMovement(
                companyId,
                FinishedStockMovement(
                    productId = line.productId,
                    productName = line.productName,
                    branchId = note.destinationBranchId,
                    branchName = note.destinationBranchName,
                    type = FinishedMovementType.RECEPCION,
                    quantity = delta,
                    unitPriceAtMovement = line.unitWholesalePrice,
                    referenceType = FinishedMovementReference.DISPATCH,
                    referenceId = noteId,
                    reason = if (delta > 0) "Sacado a tienda durante el empaque"
                             else "Corrección de lo sacado a tienda",
                    createdByUserId = currentUser.id,
                    createdByUserName = userName,
                    createdAt = Clock.System.now().toEpochMilliseconds()
                )
            )
        }
        // Despierta el listener de los demás aparatos que están empacando.
        runCatching {
            notesCol(companyId).document(noteId).update(
                mapOf("updatedAt" to Clock.System.now().toEpochMilliseconds()).firestoreSafe()
            )
        }
    }

    override suspend fun getNotesForLot(companyId: String, lotId: String): List<DispatchNote> {
        if (lotId.isEmpty()) return emptyList()
        return notesCol(companyId).where { "lotId" equalTo lotId }.get().documents
            .mapNotNull { getNote(companyId, it.id) }
    }

    override suspend fun aggregateDispatchInRange(
        companyId: String,
        fromMillis: Long,
        untilMillis: Long
    ): DispatchSummary = coroutineScope {
        val notes = notesInRange(companyId, fromMillis, untilMillis)
        if (notes.isEmpty()) return@coroutineScope DispatchSummary()

        // Solo cargamos líneas para notas DELIVERED/DELIVERED_WITH_DISCREPANCY/IN_TRANSIT/ARRIVED
        // (las que pueden tener pérdidas en tránsito). DRAFT/READY no entran al cálculo de loss.
        // Y solo las que traen `hasDiscrepancy`: la recepción la pone con las mismas líneas que
        // marca con `discrepancyType`, y una nota sin ella no aporta nada a las pérdidas. Leer las
        // líneas de todas eran ~300 consultas por mes y la mayor parte de la espera del reporte
        // (revisado 30 oct 2026: 576 notas, ninguna con discrepancia en líneas sin la bandera).
        val notesWithLines = notes.map { note ->
            async {
                val needsLines = note.hasDiscrepancy && note.status in listOf(
                    DispatchStatus.DELIVERED,
                    DispatchStatus.DELIVERED_WITH_DISCREPANCY,
                    DispatchStatus.ARRIVED,
                    DispatchStatus.IN_TRANSIT
                )
                if (needsLines) note to linesCol(companyId, note.id).get().documents.map { it.toLine() }
                else note to emptyList()
            }
        }.awaitAll()

        val deliveredCount = notes.count {
            it.status == DispatchStatus.DELIVERED ||
                it.status == DispatchStatus.DELIVERED_WITH_DISCREPANCY
        }
        val withDiscrepancyCount = notes.count { it.hasDiscrepancy }
        val cancelledCount = notes.count { it.status == DispatchStatus.CANCELLED }

        var totalLossUnits = 0.0
        var totalLossValue = 0.0
        val byDiscrepancy = HashMap<String, Pair<Int, Double>>() // type -> (count, units)
        notesWithLines.forEach { (_, lines) ->
            lines.forEach { line ->
                val type = line.discrepancyType ?: return@forEach
                val loss = (line.packedQuantity - line.receivedQuantity).coerceAtLeast(0.0)
                if (type == DiscrepancyType.SHORT || type == DiscrepancyType.DAMAGED) {
                    totalLossUnits += loss
                    totalLossValue += loss * line.unitWholesalePrice
                }
                val (count, units) = byDiscrepancy[type] ?: (0 to 0.0)
                byDiscrepancy[type] = (count + 1) to (units + loss)
            }
        }

        val byBranch = notesWithLines
            .groupBy { it.first.destinationBranchId to it.first.destinationBranchName }
            .map { (key, list) ->
                val lossUnits = list.sumOf { (_, lines) ->
                    lines.sumOf { l ->
                        if (l.discrepancyType == DiscrepancyType.SHORT ||
                            l.discrepancyType == DiscrepancyType.DAMAGED)
                            (l.packedQuantity - l.receivedQuantity).coerceAtLeast(0.0)
                        else 0.0
                    }
                }
                DispatchBranchStat(
                    branchId = key.first,
                    branchName = key.second,
                    notesCount = list.size,
                    discrepancyCount = list.count { it.first.hasDiscrepancy },
                    lossUnits = lossUnits
                )
            }
            .sortedByDescending { it.notesCount }

        DispatchSummary(
            notesCount = notes.size,
            deliveredCount = deliveredCount,
            withDiscrepancyCount = withDiscrepancyCount,
            cancelledCount = cancelledCount,
            inTransitLossUnits = totalLossUnits,
            inTransitLossValue = totalLossValue,
            byDestinationBranch = byBranch,
            byDiscrepancyType = byDiscrepancy.mapValues { (_, v) -> DiscrepancyStat(v.first, v.second) }
        )
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private suspend fun getNoteHeader(companyId: String, noteId: String): DispatchNote? {
        val doc = notesCol(companyId).document(noteId).get()
        return if (doc.exists) doc.toNote() else null
    }

    // ── Serialización ─────────────────────────────────────────────────────────

    private fun DispatchNote.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "lotId" to lotId,
        "sourceOrderId" to sourceOrderId,
        "originBranchId" to originBranchId,
        "originBranchName" to originBranchName,
        "destinationType" to destinationType,
        "destinationBranchId" to destinationBranchId,
        "destinationBranchName" to destinationBranchName,
        "destinationCustomerId" to destinationCustomerId,
        "destinationCustomerName" to destinationCustomerName,
        "productionDate" to productionDate,
        "shiftId" to shiftId,
        "shiftName" to shiftName,
        "status" to status,
        "deliveryRunId" to deliveryRunId,
        "packedByUserId" to packedByUserId,
        "packedByUserName" to packedByUserName,
        "packedAt" to packedAt,
        "dispatchedAt" to dispatchedAt,
        "arrivedAt" to arrivedAt,
        "arrivedByUserId" to arrivedByUserId,
        "arrivedByUserName" to arrivedByUserName,
        "receivedByUserId" to receivedByUserId,
        "receivedByUserName" to receivedByUserName,
        "receivedAt" to receivedAt,
        "totalValueWholesale" to totalValueWholesale,
        "priceListId" to priceListId,
        "priceListName" to priceListName,
        "hasPriceMissing" to hasPriceMissing,
        "hasDiscrepancy" to hasDiscrepancy,
        "notes" to notes,
        "statusBeforeCancel" to statusBeforeCancel,
        "cancelledAt" to cancelledAt,
        "cancelledByUserId" to cancelledByUserId,
        "cancelledByUserName" to cancelledByUserName,
        "cancelReason" to cancelReason,
        "plantAbsorbedAtCancel" to plantAbsorbedAtCancel,
        "stockPending" to stockPending,
        "createdAt" to if (createdAt == 0L) Clock.System.now().toEpochMilliseconds() else createdAt,
        "updatedAt" to Clock.System.now().toEpochMilliseconds(),
        "lineCount" to lineCount,
        "plannedUnits" to plannedUnits,
        "packedUnits" to packedUnits,
        "basketsSent" to basketsSent,
        "basketsReceived" to basketsReceived
    )

    private fun DocumentSnapshot.toNote() = DispatchNote(
        id = id,
        lotId = get<String?>("lotId") ?: "",
        sourceOrderId = get<String?>("sourceOrderId") ?: "",
        originBranchId = get<String?>("originBranchId") ?: "",
        originBranchName = get<String?>("originBranchName") ?: "",
        destinationType = get<String?>("destinationType") ?: com.bakery.erp.model.DispatchDestinationType.BRANCH,
        destinationBranchId = get<String?>("destinationBranchId") ?: "",
        destinationBranchName = get<String?>("destinationBranchName") ?: "",
        destinationCustomerId = get<String?>("destinationCustomerId") ?: "",
        destinationCustomerName = get<String?>("destinationCustomerName") ?: "",
        productionDate = readMillis("productionDate"),
        shiftId = get<String?>("shiftId") ?: "",
        shiftName = get<String?>("shiftName") ?: "",
        status = get<String?>("status") ?: DispatchStatus.DRAFT,
        deliveryRunId = get<String?>("deliveryRunId") ?: "",
        packedByUserId = get<String?>("packedByUserId") ?: "",
        packedByUserName = get<String?>("packedByUserName") ?: "",
        packedAt = readMillisOrNull("packedAt"),
        dispatchedAt = readMillisOrNull("dispatchedAt"),
        arrivedAt = readMillisOrNull("arrivedAt"),
        arrivedByUserId = get<String?>("arrivedByUserId") ?: "",
        arrivedByUserName = get<String?>("arrivedByUserName") ?: "",
        receivedByUserId = get<String?>("receivedByUserId") ?: "",
        receivedByUserName = get<String?>("receivedByUserName") ?: "",
        receivedAt = readMillisOrNull("receivedAt"),
        totalValueWholesale = get<Double?>("totalValueWholesale") ?: 0.0,
        priceListId = get<String?>("priceListId") ?: "",
        priceListName = get<String?>("priceListName") ?: "",
        hasPriceMissing = get<Boolean?>("hasPriceMissing") ?: false,
        hasDiscrepancy = get<Boolean?>("hasDiscrepancy") ?: false,
        notes = get<String?>("notes"),
        statusBeforeCancel = get<String?>("statusBeforeCancel") ?: "",
        cancelledAt = readMillisOrNull("cancelledAt"),
        cancelledByUserId = get<String?>("cancelledByUserId") ?: "",
        cancelledByUserName = get<String?>("cancelledByUserName") ?: "",
        cancelReason = get<String?>("cancelReason"),
        plantAbsorbedAtCancel = get<Boolean?>("plantAbsorbedAtCancel") ?: false,
        stockPending = runCatching { get<Boolean?>("stockPending") }.getOrNull() ?: false,
        createdAt = readMillis("createdAt"),
        updatedAt = readMillis("updatedAt"),
        lineCount = (get<Double?>("lineCount") ?: 0.0).toInt(),
        plannedUnits = runCatching { get<Double?>("plannedUnits") }.getOrNull() ?: 0.0,
        packedUnits = runCatching { get<Double?>("packedUnits") }.getOrNull() ?: 0.0,
        basketsSent = runCatching { get<Double?>("basketsSent") }.getOrNull()?.toInt() ?: 0,
        basketsReceived = runCatching { get<Double?>("basketsReceived") }.getOrNull()?.toInt()
    )

    private fun DispatchNoteLine.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "productId" to productId,
        "productName" to productName,
        "productUnit" to productUnit,
        "requestedQuantity" to requestedQuantity,
        "packedQuantity" to packedQuantity,
        "packedReason" to packedReason,
        "receivedQuantity" to receivedQuantity,
        "receivedReason" to receivedReason,
        "discrepancyType" to discrepancyType,
        "unitWholesalePrice" to unitWholesalePrice,
        "priceSource" to priceSource,
        "lineCheckedAt" to lineCheckedAt,
        "lineArrivedConfirmedAt" to lineArrivedConfirmedAt,
        "isSpecial" to isSpecial,
        "specialRawWeightGrams" to specialRawWeightGrams,
        "specialRecipeId" to specialRecipeId,
        "specialRecipeName" to specialRecipeName,
        "counterPulledQuantity" to counterPulledQuantity,
        "plantBakerCount" to plantBakerCount,
        "plantSentToBranches" to plantSentToBranches,
        "plantCountedByName" to plantCountedByName
    )

    private fun DocumentSnapshot.toLine() = DispatchNoteLine(
        id = id,
        productId = get<String?>("productId") ?: "",
        productName = get<String?>("productName") ?: "",
        productUnit = get<String?>("productUnit") ?: "",
        requestedQuantity = get<Double?>("requestedQuantity") ?: 0.0,
        packedQuantity = get<Double?>("packedQuantity") ?: 0.0,
        packedReason = get<String?>("packedReason"),
        receivedQuantity = get<Double?>("receivedQuantity") ?: 0.0,
        receivedReason = get<String?>("receivedReason"),
        discrepancyType = get<String?>("discrepancyType"),
        unitWholesalePrice = get<Double?>("unitWholesalePrice") ?: 0.0,
        priceSource = get<String?>("priceSource") ?: PriceSourceTag.NONE,
        lineCheckedAt = readMillisOrNull("lineCheckedAt"),
        lineArrivedConfirmedAt = readMillisOrNull("lineArrivedConfirmedAt"),
        isSpecial = runCatching { get<Boolean?>("isSpecial") }.getOrNull() ?: false,
        specialRawWeightGrams = runCatching { get<Double?>("specialRawWeightGrams") }.getOrNull() ?: 0.0,
        specialRecipeId = get<String?>("specialRecipeId") ?: "",
        specialRecipeName = get<String?>("specialRecipeName") ?: "",
        counterPulledQuantity = runCatching { get<Double?>("counterPulledQuantity") }.getOrNull() ?: 0.0,
        plantBakerCount = runCatching { get<Double?>("plantBakerCount") }.getOrNull(),
        plantSentToBranches = runCatching { get<Double?>("plantSentToBranches") }.getOrNull() ?: 0.0,
        plantCountedByName = runCatching { get<String?>("plantCountedByName") }.getOrNull() ?: ""
    )

    private fun DocumentSnapshot.readMillis(field: String): Long =
        runCatching { get<Timestamp?>(field)?.toMilliseconds()?.toLong() }.getOrNull()
            ?: runCatching { get<Long?>(field) }.getOrNull()
            ?: 0L

    private fun DocumentSnapshot.readMillisOrNull(field: String): Long? =
        runCatching { get<Timestamp?>(field)?.toMilliseconds()?.toLong() }.getOrNull()
            ?: runCatching { get<Long?>(field) }.getOrNull()

    private companion object {
        /** Id fijo del ingreso de una recepción: `recepcion_{nota}_{producto}`. */
        const val RECEPTION_MOVE_PREFIX = "recepcion_"
        /** Tiempo que se le da a la caja que recibió para terminar de cargar su nota. */
        const val PENDING_GRACE_MS = 2 * 60_000L
    }
}
