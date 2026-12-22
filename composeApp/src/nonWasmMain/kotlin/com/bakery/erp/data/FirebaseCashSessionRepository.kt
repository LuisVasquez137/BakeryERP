package com.bakery.erp.data

import com.bakery.erp.domain.CashDenominationStage
import com.bakery.erp.domain.CashSessionRepository
import com.bakery.erp.model.expectedCashNow
import com.bakery.erp.model.expectedCardNow
import com.bakery.erp.model.CashMovement
import com.bakery.erp.model.CashMovementType
import com.bakery.erp.model.CashSession
import com.bakery.erp.model.CashSessionStatus
import com.bakery.erp.model.CashTransfer
import com.bakery.erp.model.CashDenominations
import com.bakery.erp.model.SalePaymentMethod
import com.bakery.erp.model.Sale
import com.bakery.erp.model.withSaleVoided
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.toMilliseconds
import dev.gitlive.firebase.firestore.where
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private fun CashDenominationStage.subcollection(): String = when (this) {
    CashDenominationStage.OPENING -> "openingDenoms"
    CashDenominationStage.CLOSING -> "closingDenoms"
}

class FirebaseCashSessionRepository(
    private val firestore: FirebaseFirestore
) : CashSessionRepository {

    private fun sessionsCol(companyId: String) =
        firestore.collection("companies/$companyId/cashSessions")

    private fun movementsCol(companyId: String, sessionId: String) =
        firestore.collection("companies/$companyId/cashSessions/$sessionId/movements")

    private fun transfersCol(companyId: String) =
        firestore.collection("companies/$companyId/cashTransfers")

    private fun denomsCol(companyId: String, sessionId: String, stage: CashDenominationStage) =
        firestore.collection("companies/$companyId/cashSessions/$sessionId/${stage.subcollection()}")

    override suspend fun openSession(companyId: String, session: CashSession): CashSession {
        // El turno que nace de una entrega tiene id fijo: un turno anterior tiene UN siguiente.
        // Dos cierres a la vez (doble toque, reintento, dos equipos) escriben el mismo documento
        // en vez de abrir dos turnos con el mismo fondo, que la tesorería contaba dos veces.
        val handoverRef = session.previousSessionId.takeIf { it.isNotEmpty() }
            ?.let { sessionsCol(companyId).document("${it}_siguiente") }
        handoverRef?.get()?.takeIf { it.exists }?.let { return it.toSession() }
        val existing = getOpenSessionForRegister(companyId, session.registerId)
        if (existing != null) {
            throw IllegalStateException("La caja ${session.registerName} ya tiene una sesión abierta por ${existing.cashierName}.")
        }
        val docRef = handoverRef ?: sessionsCol(companyId).document
        val now = Clock.System.now().toEpochMilliseconds()
        val toSave = session.copy(
            id = docRef.id,
            openedAt = if (session.openedAt == 0L) now else session.openedAt,
            status = CashSessionStatus.OPEN
        )
        docRef.set(toSave.toMap())
        return toSave
    }

    override suspend fun getSession(companyId: String, sessionId: String): CashSession? =
        sessionsCol(companyId).document(sessionId).get().takeIf { it.exists }?.toSession()

    override suspend fun getOpenSessionForRegister(
        companyId: String, registerId: String
    ): CashSession? = sessionsCol(companyId).where { "registerId" equalTo registerId }.get().documents
        .map { it.toSession() }
        .firstOrNull { it.status == CashSessionStatus.OPEN }

    override suspend fun getSessionsForRegister(
        companyId: String, registerId: String
    ): List<CashSession> = sessionsCol(companyId).where { "registerId" equalTo registerId }.get().documents
        .map { it.toSession() }
        .sortedByDescending { it.openedAt }

    override fun observeSession(companyId: String, sessionId: String): Flow<CashSession?> =
        sessionsCol(companyId).document(sessionId).snapshots.map { snap ->
            if (snap.exists) snap.toSession() else null
        }

    override suspend fun getSessionsForBranch(
        companyId: String, branchId: String, fromMillis: Long?, untilMillis: Long?
    ): List<CashSession> = sessionsCol(companyId).where { "branchId" equalTo branchId }.get().documents
        .map { it.toSession() }
        .filter { fromMillis == null || it.openedAt >= fromMillis }
        .filter { untilMillis == null || it.openedAt <= untilMillis }
        .sortedByDescending { it.openedAt }

    override fun observeOpenSessions(companyId: String): Flow<List<CashSession>> =
        // Solo las abiertas, en el servidor: la colección guarda todos los turnos de la historia
        // y cada venta sube los totales de su sesión, así que escucharla entera re-leía miles
        // de turnos viejos con cada cobro de cualquier caja.
        sessionsCol(companyId).where { "status" equalTo CashSessionStatus.OPEN }.snapshots.map { snapshot ->
            snapshot.documents
                .map { it.toSession() }
                .filter { it.status == CashSessionStatus.OPEN }
                .sortedByDescending { it.openedAt }
        }

    override suspend fun incrementSaleTotals(
        companyId: String, sessionId: String, method: String, amount: Double
    ) {
        if (getSession(companyId, sessionId) == null) return
        sessionsCol(companyId).document(sessionId).update(saleTotalsDeltas(method, amount).toSessionIncrements())
    }

    override suspend fun applySaleVoid(companyId: String, sessionId: String, sale: Sale) {
        val current = getSession(companyId, sessionId) ?: return
        sessionsCol(companyId).document(sessionId).set(current.withSaleVoided(sale).toMap())
    }

    override suspend fun applyTotalsDeltas(companyId: String, sessionId: String, deltas: Map<String, Double>) {
        if (deltas.isEmpty()) return
        sessionsCol(companyId).document(sessionId).update(deltas.toSessionIncrements())
    }

    override suspend fun addMovement(companyId: String, movement: CashMovement): String {
        val docRef = movementsCol(companyId, movement.sessionId).document
        val now = Clock.System.now().toEpochMilliseconds()
        val toSave = movement.copy(
            id = docRef.id,
            createdAt = if (movement.createdAt == 0L) now else movement.createdAt
        )
        docRef.set(toSave.toMap())

        // Acumular en denormalizado de la sesión.
        val session = getSession(companyId, movement.sessionId) ?: return toSave.id
        val sign = CashMovementType.sign(movement.type)
        val updated = when {
            sign > 0 -> session.copy(totalMovementsIn = session.totalMovementsIn + movement.amount)
            sign < 0 -> session.copy(totalMovementsOut = session.totalMovementsOut + movement.amount)
            else     -> session
        }
        sessionsCol(companyId).document(movement.sessionId).set(updated.toMap())
        return toSave.id
    }

    override suspend fun listMovements(companyId: String, sessionId: String): List<CashMovement> =
        movementsCol(companyId, sessionId).get().documents
            .map { it.toMovement() }
            .sortedBy { it.createdAt }

    override suspend fun closeSession(
        companyId: String, sessionId: String, countedCash: Double, notes: String?,
        autoClosed: Boolean,
        receivedByEmployeeId: String,
        receivedByEmployeeName: String,
        closedByUserId: String,
        closedByUserName: String,
        closedByEmployeeId: String,
        nonCash: com.bakery.erp.model.NonCashCount
    ): CashSession {
        val current = getSession(companyId, sessionId)
            ?: throw IllegalStateException("Sesión no encontrada: $sessionId")
        if (current.status == CashSessionStatus.CLOSED) return current
        val expected = current.expectedCashNow
        val now = Clock.System.now().toEpochMilliseconds()
        val closed = current.copy(
            closedAt = now,
            expectedCash = expected,
            countedCash = countedCash,
            difference = countedCash - expected,
            status = CashSessionStatus.CLOSED,
            notes = notes?.trim()?.ifEmpty { null },
            autoClosed = autoClosed,
            receivedByEmployeeId = receivedByEmployeeId,
            receivedByEmployeeName = receivedByEmployeeName,
            closedByUserId = closedByUserId,
            closedByUserName = closedByUserName,
            closedByEmployeeId = closedByEmployeeId,
            expectedCardVouchers = current.expectedCardNow,
            countedCardVouchers = nonCash.cardVouchers,
            countedTransfers = nonCash.transfers,
            countedPedidosYa = nonCash.pedidosYa
        )
        sessionsCol(companyId).document(sessionId).set(closed.toMap())
        return closed
    }

    /** Número de dinero que en Android llega entero y en JS Double. 0 si falta. */
    private fun DocumentSnapshot.readMoney(field: String): Double =
        runCatching { get<Double?>(field) }.getOrNull()
            ?: runCatching { get<Long?>(field)?.toDouble() }.getOrNull() ?: 0.0

    /** Como [readMoney], pero null si el campo falta (no es lo mismo "no se contó" que "cero"). */
    private fun DocumentSnapshot.readMoneyOrNull(field: String): Double? =
        runCatching { get<Double?>(field) }.getOrNull()
            ?: runCatching { get<Long?>(field)?.toDouble() }.getOrNull()

    override suspend fun recordHandover(
        companyId: String,
        sessionId: String,
        withdrawal: Double,
        handover: com.bakery.erp.model.ShiftHandover,
        bankDepositId: String
    ) {
        // Escritura parcial: el cierre ya reescribió la sesión y esto solo le agrega la entrega.
        sessionsCol(companyId).document(sessionId).update(
            firestoreSafeOf(
                "closingWithdrawal" to withdrawal,
                "closingBankDepositId" to bankDepositId,
                "carriedOutCash" to handover.cash,
                "carriedOutCard" to handover.card,
                "carriedOutTransfer" to handover.transfer,
                "handoverRecorded" to true
            )
        )
    }

    override suspend fun autoCloseStaleSessions(companyId: String, todayStartMillis: Long): Int {
        val stale = sessionsCol(companyId)
            .where { "status" equalTo CashSessionStatus.OPEN }
            .get().documents
            .map { it.toSession() }
            // El filtro por fecha va en memoria: `openedAt` puede venir como Timestamp en las
            // sesiones viejas y como número en las nuevas, y Firestore ordena por tipo antes
            // que por valor — mismo motivo por el que `getPurchases` no filtra en el servidor.
            .filter { it.openedAt in 1 until todayStartMillis }
        stale.forEach { session ->
            runCatching {
                closeSession(
                    companyId = companyId,
                    sessionId = session.id,
                    // Nadie contó: se asume que se recibió el pago exacto. `autoClosed` es lo
                    // que impide leer ese cero como un cuadre real.
                    countedCash = session.expectedCashNow,
                    notes = "Cerrada automáticamente: quedó abierta del día anterior. " +
                        "No se contó el efectivo; se asumió pago exacto.",
                    autoClosed = true
                ).also { closed ->
                    // Sin entrega registrada, la primera apertura de mañana no tendría contra qué
                    // comprobar lo que quedó en la gaveta: se deja lo que se asumió (nada retirado).
                    recordHandover(companyId, closed.id, 0.0,
                        com.bakery.erp.model.shiftHandover(closed, closed.countedCash, 0.0))
                }
            }
        }
        return stale.size
    }

    override suspend fun saveDenominations(
        companyId: String,
        sessionId: String,
        stage: CashDenominationStage,
        denominations: Map<String, Int>
    ) {
        val col = denomsCol(companyId, sessionId, stage)
        // Borrar todos los docs existentes (reemplazo completo).
        col.get().documents.forEach { it.reference.delete() }
        denominations.filter { it.value > 0 }.forEach { (code, qty) ->
            val denom = CashDenominations.byCode(code) ?: return@forEach
            col.document(code).set(firestoreSafeOf(
                "denomCode" to code,
                "quantity" to qty,
                "subtotal" to qty * denom.value
            ))
        }
    }

    override suspend fun getDenominations(
        companyId: String,
        sessionId: String,
        stage: CashDenominationStage
    ): Map<String, Int> = denomsCol(companyId, sessionId, stage).get().documents
        .associate { doc ->
            val code = doc.get<String?>("denomCode") ?: doc.id
            val qty  = (doc.get<Double?>("quantity") ?: 0.0).toInt()
            code to qty
        }

    override suspend fun transferBetweenSessions(
        companyId: String, transfer: CashTransfer
    ): CashTransfer {
        if (transfer.amount <= 0.0) throw IllegalStateException("Monto inválido.")
        if (transfer.fromSessionId == transfer.toSessionId)
            throw IllegalStateException("Caja origen y destino son la misma.")
        val from = getSession(companyId, transfer.fromSessionId)
            ?: throw IllegalStateException("Caja origen no encontrada.")
        val to = getSession(companyId, transfer.toSessionId)
            ?: throw IllegalStateException("Caja destino no encontrada.")
        if (from.status != CashSessionStatus.OPEN || to.status != CashSessionStatus.OPEN)
            throw IllegalStateException("Ambas cajas deben estar abiertas.")
        if (from.branchId != to.branchId)
            throw IllegalStateException("Las cajas deben estar en la misma sucursal.")

        val transferRef = transfersCol(companyId).document
        val now = Clock.System.now().toEpochMilliseconds()
        val finalTransfer = transfer.copy(
            id = transferRef.id,
            branchId = from.branchId,
            fromRegisterName = from.registerName,
            toRegisterName = to.registerName,
            createdAt = if (transfer.createdAt == 0L) now else transfer.createdAt
        )
        transferRef.set(finalTransfer.toMap())

        // Movimiento espejo en la sesión origen (TRANSFER_OUT).
        addMovement(companyId, CashMovement(
            sessionId = finalTransfer.fromSessionId,
            type = CashMovementType.TRANSFER_OUT,
            amount = finalTransfer.amount,
            reason = "Traslado a ${finalTransfer.toRegisterName}" +
                if (finalTransfer.reason.isNotBlank()) " · ${finalTransfer.reason}" else "",
            createdByUserId = finalTransfer.createdByUserId,
            createdByUserName = finalTransfer.createdByUserName,
            createdAt = finalTransfer.createdAt,
            transferId = finalTransfer.id,
            linkedSessionId = finalTransfer.toSessionId
        ))
        // Movimiento espejo en la sesión destino (TRANSFER_IN).
        addMovement(companyId, CashMovement(
            sessionId = finalTransfer.toSessionId,
            type = CashMovementType.TRANSFER_IN,
            amount = finalTransfer.amount,
            reason = "Recibido de ${finalTransfer.fromRegisterName}" +
                if (finalTransfer.reason.isNotBlank()) " · ${finalTransfer.reason}" else "",
            createdByUserId = finalTransfer.createdByUserId,
            createdByUserName = finalTransfer.createdByUserName,
            createdAt = finalTransfer.createdAt,
            transferId = finalTransfer.id,
            linkedSessionId = finalTransfer.fromSessionId
        ))
        return finalTransfer
    }

    override suspend fun getOpenSessionsForBranch(
        companyId: String, branchId: String
    ): List<CashSession> = sessionsCol(companyId).where { "branchId" equalTo branchId }.get().documents
        .map { it.toSession() }
        .filter { it.status == CashSessionStatus.OPEN }
        .sortedBy { it.openedAt }

    override suspend fun applySpotCheckAdjustment(
        companyId: String,
        sessionId: String,
        signedAmount: Double,
        spotCheckId: String,
        currentUserId: String,
        currentUserName: String
    ): String {
        if (signedAmount == 0.0) return ""
        val type = if (signedAmount > 0) CashMovementType.DEPOSIT else CashMovementType.WITHDRAWAL
        val moveRef = movementsCol(companyId, sessionId).document
        val now = Clock.System.now().toEpochMilliseconds()
        val move = CashMovement(
            id = moveRef.id,
            sessionId = sessionId,
            type = type,
            amount = kotlin.math.abs(signedAmount),
            reason = "Ajuste por cuadre sorpresa #$spotCheckId",
            createdByUserId = currentUserId,
            createdByUserName = currentUserName,
            createdAt = now,
            spotCheckId = spotCheckId
        )
        moveRef.set(move.toMap())
        // Acumular en denormalizado de la sesión.
        val session = getSession(companyId, sessionId) ?: return moveRef.id
        val sign = CashMovementType.sign(type)
        val updated = when {
            sign > 0 -> session.copy(totalMovementsIn = session.totalMovementsIn + move.amount)
            sign < 0 -> session.copy(totalMovementsOut = session.totalMovementsOut + move.amount)
            else     -> session
        }
        sessionsCol(companyId).document(sessionId).set(updated.toMap())
        return moveRef.id
    }

    override suspend fun markSessionDailyClose(
        companyId: String, sessionId: String, dailyCloseId: String?
    ) {
        val current = getSession(companyId, sessionId) ?: return
        sessionsCol(companyId).document(sessionId).set(
            current.copy(dailyCloseId = dailyCloseId).toMap()
        )
    }

    private fun CashTransfer.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "branchId" to branchId,
        "fromSessionId" to fromSessionId,
        "fromRegisterName" to fromRegisterName,
        "toSessionId" to toSessionId,
        "toRegisterName" to toRegisterName,
        "amount" to amount,
        "reason" to reason,
        "createdByUserId" to createdByUserId,
        "createdByUserName" to createdByUserName,
        "createdAt" to createdAt
    )

    // ── Serialización ────────────────────────────────────────────────────────

    private fun CashSession.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "branchId" to branchId,
        "branchName" to branchName,
        "registerId" to registerId,
        "registerName" to registerName,
        "cashierId" to cashierId,
        "cashierName" to cashierName,
        "openedAt" to openedAt,
        "closedAt" to closedAt,
        "openingBalance" to openingBalance,
        "totalCashSales" to totalCashSales,
        "totalCardSales" to totalCardSales,
        "totalTransferSales" to totalTransferSales,
        "totalCardReceipts" to totalCardReceipts,
        "totalTransferReceipts" to totalTransferReceipts,
        "totalPedidosYaSales" to totalPedidosYaSales,
        "totalCreditSales" to totalCreditSales,
        "totalSales" to totalSales,
        "totalMovementsIn" to totalMovementsIn,
        "totalMovementsOut" to totalMovementsOut,
        "expectedCash" to expectedCash,
        "countedCash" to countedCash,
        "difference" to difference,
        "status" to status,
        "saleCount" to saleCount,
        "notes" to notes,
        "dailyCloseId" to dailyCloseId,
        "autoClosed" to autoClosed,
        "openedByEmployeeId" to openedByEmployeeId,
        "openedByEmployeeName" to openedByEmployeeName,
        "receivedByEmployeeId" to receivedByEmployeeId,
        "receivedByEmployeeName" to receivedByEmployeeName,
        "closedByUserId" to closedByUserId,
        "closedByUserName" to closedByUserName,
        "closedByEmployeeId" to closedByEmployeeId,
        "previousSessionId" to previousSessionId,
        "openingExpected" to openingExpected,
        "carriedInCard" to carriedInCard,
        "carriedInTransfer" to carriedInTransfer,
        "closingWithdrawal" to closingWithdrawal,
        "closingBankDepositId" to closingBankDepositId,
        "carriedOutCash" to carriedOutCash,
        "carriedOutCard" to carriedOutCard,
        "carriedOutTransfer" to carriedOutTransfer,
        "handoverRecorded" to handoverRecorded,
        "voidedSaleCount" to voidedSaleCount,
        "totalVoidedSales" to totalVoidedSales,
        "totalVoidedNonCash" to totalVoidedNonCash,
        "expectedCardVouchers" to expectedCardVouchers,
        "countedCardVouchers" to countedCardVouchers,
        "countedTransfers" to countedTransfers,
        "countedPedidosYa" to countedPedidosYa
    )

    private fun DocumentSnapshot.toSession() = CashSession(
        id = id,
        branchId = get<String?>("branchId") ?: "",
        branchName = get<String?>("branchName") ?: "",
        registerId = get<String?>("registerId") ?: "",
        registerName = get<String?>("registerName") ?: "",
        cashierId = get<String?>("cashierId") ?: "",
        cashierName = get<String?>("cashierName") ?: "",
        openedAt = readMillis("openedAt"),
        closedAt = readMillisNullable("closedAt"),
        openingBalance = get<Double?>("openingBalance") ?: 0.0,
        totalCashSales = get<Double?>("totalCashSales") ?: 0.0,
        totalCardSales = get<Double?>("totalCardSales") ?: 0.0,
        totalTransferSales = get<Double?>("totalTransferSales") ?: 0.0,
        totalCardReceipts = runCatching { get<Double?>("totalCardReceipts") }.getOrNull() ?: 0.0,
        totalTransferReceipts = runCatching { get<Double?>("totalTransferReceipts") }.getOrNull() ?: 0.0,
        totalPedidosYaSales = get<Double?>("totalPedidosYaSales") ?: 0.0,
        totalCreditSales = get<Double?>("totalCreditSales") ?: 0.0,
        totalSales = get<Double?>("totalSales") ?: 0.0,
        totalMovementsIn = get<Double?>("totalMovementsIn") ?: 0.0,
        totalMovementsOut = get<Double?>("totalMovementsOut") ?: 0.0,
        expectedCash = get<Double?>("expectedCash") ?: 0.0,
        countedCash = get<Double?>("countedCash") ?: 0.0,
        difference = get<Double?>("difference") ?: 0.0,
        status = get<String?>("status") ?: CashSessionStatus.OPEN,
        saleCount = (get<Double?>("saleCount") ?: 0.0).toInt(),
        notes = get<String?>("notes"),
        dailyCloseId = get<String?>("dailyCloseId"),
        autoClosed = runCatching { get<Boolean?>("autoClosed") }.getOrNull() ?: false,
        openedByEmployeeId = runCatching { get<String?>("openedByEmployeeId") }.getOrNull() ?: "",
        openedByEmployeeName = runCatching { get<String?>("openedByEmployeeName") }.getOrNull() ?: "",
        receivedByEmployeeId = runCatching { get<String?>("receivedByEmployeeId") }.getOrNull() ?: "",
        receivedByEmployeeName = runCatching { get<String?>("receivedByEmployeeName") }.getOrNull() ?: "",
        closedByUserId = runCatching { get<String?>("closedByUserId") }.getOrNull() ?: "",
        closedByUserName = runCatching { get<String?>("closedByUserName") }.getOrNull() ?: "",
        closedByEmployeeId = runCatching { get<String?>("closedByEmployeeId") }.getOrNull() ?: "",
        previousSessionId = runCatching { get<String?>("previousSessionId") }.getOrNull() ?: "",
        openingExpected = readMoney("openingExpected"),
        carriedInCard = readMoney("carriedInCard"),
        carriedInTransfer = readMoney("carriedInTransfer"),
        closingWithdrawal = readMoney("closingWithdrawal"),
        closingBankDepositId = runCatching { get<String?>("closingBankDepositId") }.getOrNull() ?: "",
        carriedOutCash = readMoney("carriedOutCash"),
        carriedOutCard = readMoney("carriedOutCard"),
        carriedOutTransfer = readMoney("carriedOutTransfer"),
        handoverRecorded = runCatching { get<Boolean?>("handoverRecorded") }.getOrNull() ?: false,
        voidedSaleCount = readMoney("voidedSaleCount").toInt(),
        totalVoidedSales = readMoney("totalVoidedSales"),
        totalVoidedNonCash = readMoney("totalVoidedNonCash"),
        expectedCardVouchers = readMoney("expectedCardVouchers"),
        countedCardVouchers = readMoneyOrNull("countedCardVouchers"),
        countedTransfers = readMoneyOrNull("countedTransfers"),
        countedPedidosYa = readMoneyOrNull("countedPedidosYa")
    )

    private fun CashMovement.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "sessionId" to sessionId,
        "type" to type,
        "amount" to amount,
        "reason" to reason,
        "createdByUserId" to createdByUserId,
        "createdByUserName" to createdByUserName,
        "createdByEmployeeId" to createdByEmployeeId,
        "createdAt" to createdAt,
        "transferId" to transferId,
        "linkedSessionId" to linkedSessionId,
        "spotCheckId" to spotCheckId,
        "sourcePurchaseId" to sourcePurchaseId,
        "sourceMovementId" to sourceMovementId,
        "sourceCreditMovementId" to sourceCreditMovementId,
        "sourceDepositId" to sourceDepositId,
        "sourceBankDepositId" to sourceBankDepositId,
        "receivedByUserId" to receivedByUserId
    )

    private fun DocumentSnapshot.toMovement() = CashMovement(
        id = id,
        sessionId = get<String?>("sessionId") ?: "",
        type = get<String?>("type") ?: CashMovementType.WITHDRAWAL,
        amount = get<Double?>("amount") ?: 0.0,
        reason = get<String?>("reason") ?: "",
        createdByUserId = get<String?>("createdByUserId") ?: "",
        createdByUserName = get<String?>("createdByUserName") ?: "",
        createdByEmployeeId = runCatching { get<String?>("createdByEmployeeId") }.getOrNull() ?: "",
        createdAt = readMillis("createdAt"),
        transferId = get<String?>("transferId"),
        linkedSessionId = get<String?>("linkedSessionId"),
        spotCheckId = get<String?>("spotCheckId"),
        sourcePurchaseId = get<String?>("sourcePurchaseId") ?: "",
        sourceMovementId = get<String?>("sourceMovementId") ?: "",
        sourceCreditMovementId = get<String?>("sourceCreditMovementId") ?: "",
        sourceDepositId = runCatching { get<String?>("sourceDepositId") }.getOrNull() ?: "",
        sourceBankDepositId = runCatching { get<String?>("sourceBankDepositId") }.getOrNull() ?: "",
        receivedByUserId = runCatching { get<String?>("receivedByUserId") }.getOrNull() ?: ""
    )

    private fun DocumentSnapshot.readMillis(field: String): Long =
        runCatching { get<Timestamp?>(field)?.toMilliseconds()?.toLong() }.getOrNull()
            ?: runCatching { get<Long?>(field) }.getOrNull()
            ?: 0L

    private fun DocumentSnapshot.readMillisNullable(field: String): Long? =
        runCatching { get<Timestamp?>(field)?.toMilliseconds()?.toLong() }.getOrNull()
            ?: runCatching { get<Long?>(field) }.getOrNull()
}

/**
 * Lo que una venta le suma a los totales de su sesión (campo → monto; `saleCount` cuenta
 * ventas). Lo usan [FirebaseCashSessionRepository.incrementSaleTotals] y el cobro
 * (`FirebaseSaleRepository.createSale`, dentro de su paquete único), así que la regla "qué
 * método suma a qué total" vive solo aquí. Se escribe con [toSessionIncrements]: sumas en el
 * servidor, para que una venta cobrada sin internet que sube tarde no pise lo escrito
 * mientras tanto.
 */
internal fun saleTotalsDeltas(method: String, amount: Double): Map<String, Double> {
    val methodField = com.bakery.erp.model.sessionTotalField(method)
    return buildMap {
        put("totalSales", amount)
        methodField?.let { put(it, amount) }
        // La parte pagada con anticipo es venta de hoy, pero su dinero entró a otra gaveta
        // (o a ésta, otro día): suma al total vendido y a nada que se cuente en la gaveta. No
        // suma una venta más: la cuenta la parte que sí se cobró.
        if (method != SalePaymentMethod.CUSTOMER_DEPOSIT) put("saleCount", 1.0)
    }
}

/** [saleTotalsDeltas] como sumas en el servidor. `saleCount` sigue siendo entero. */
internal fun Map<String, Double>.toSessionIncrements(): Map<String, Any> = mapValues { (field, v) ->
    if (field == "saleCount") FieldValue.increment(v.toInt()) else incrementBy(v)
}
