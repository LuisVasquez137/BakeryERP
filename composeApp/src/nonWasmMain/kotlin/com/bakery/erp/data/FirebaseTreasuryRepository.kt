package com.bakery.erp.data

import com.bakery.erp.domain.ExpenseRepository
import com.bakery.erp.domain.TreasuryRepository
import com.bakery.erp.model.Expense
import com.bakery.erp.model.MoneyAccount
import com.bakery.erp.model.MoneyAccountKind
import com.bakery.erp.model.TreasuryMovement
import com.bakery.erp.model.TreasuryMovementType
import com.bakery.erp.model.TreasurySettings
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.toMilliseconds
import dev.gitlive.firebase.firestore.where
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.time.Clock

/**
 * `moneyAccounts` y `treasuryMovements`, planas: el saldo de todas las cuentas sale de dos
 * lecturas. El sueldo del dueño escribe además su gasto del mes por [ExpenseRepository], que es el
 * camino de siempre de los gastos.
 */
class FirebaseTreasuryRepository(
    private val firestore: FirebaseFirestore,
    private val expenseRepository: ExpenseRepository
) : TreasuryRepository {

    private fun accounts(companyId: String) = firestore.collection("companies/$companyId/moneyAccounts")
    private fun movements(companyId: String) = firestore.collection("companies/$companyId/treasuryMovements")
    private fun settings(companyId: String) = firestore.document("companies/$companyId/treasurySettings/main")
    private fun now() = Clock.System.now().toEpochMilliseconds()

    override fun observeAccounts(companyId: String): Flow<List<MoneyAccount>> =
        accounts(companyId).snapshots.map { snap ->
            snap.documents.map { it.toAccount() }.sortedWith(compareBy({ it.sortOrder }, { it.createdAt }))
        }

    override suspend fun saveAccount(companyId: String, account: MoneyAccount): MoneyAccount {
        val ref = if (account.id.isEmpty()) accounts(companyId).document else accounts(companyId).document(account.id)
        val saved = account.copy(id = ref.id, createdAt = account.createdAt.takeIf { it > 0 } ?: now())
        ref.set(saved.toMap())
        return saved
    }

    override fun observeMovements(companyId: String): Flow<List<TreasuryMovement>> =
        movements(companyId).snapshots.map { snap ->
            snap.documents.map { it.toMovement() }.sortedByDescending { it.date }
        }

    override suspend fun addMovements(companyId: String, movements: List<TreasuryMovement>) {
        if (movements.isEmpty()) return
        val at = now()
        val batch = firestore.batch()
        movements.forEach { m ->
            val ref = if (m.id.isEmpty()) movements(companyId).document else movements(companyId).document(m.id)
            batch.set(ref, m.copy(id = ref.id, createdAt = at).toMap())
        }
        batch.commit()
    }

    override suspend fun deleteMovement(companyId: String, movement: TreasuryMovement) {
        val batch = firestore.batch()
        batch.delete(movements(companyId).document(movement.id))
        if (movement.transferId.isNotEmpty()) {
            movements(companyId).where { "transferId" equalTo movement.transferId }.get().documents
                .forEach { batch.delete(it.reference) }
        }
        batch.commit()
        if (movement.type == TreasuryMovementType.OWNER_SALARY && movement.expenseId.isNotEmpty()) {
            expenseRepository.deleteExpense(companyId, movement.expenseId)
        }
    }

    override suspend fun getSettings(companyId: String): TreasurySettings {
        val doc = settings(companyId).get()
        if (!doc.exists) return TreasurySettings()
        return TreasurySettings(ownerSalary = doc.money("ownerSalary"))
    }

    override suspend fun saveSettings(companyId: String, settings: TreasurySettings) {
        settings(companyId).set(firestoreSafeOf("ownerSalary" to settings.ownerSalary, "updatedAt" to now()))
    }

    override suspend fun payOwnerSalary(companyId: String, movement: TreasuryMovement, expense: Expense) {
        // Primero el gasto: los dos tienen id fijo del mes, así que un reintento después de un
        // corte reescribe los mismos documentos en vez de duplicar. Que la pantalla diga
        // "pagado" depende del movimiento, que va al final.
        expenseRepository.addExpense(companyId, expense)
        addMovements(companyId, listOf(movement))
    }

    private fun MoneyAccount.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "name" to name,
        "kind" to kind,
        "openingBalance" to openingBalance,
        "openingDate" to openingDate,
        "active" to active,
        "sortOrder" to sortOrder,
        "createdAt" to createdAt
    )

    private fun TreasuryMovement.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "accountId" to accountId,
        "amount" to amount,
        "date" to date,
        "type" to type,
        "description" to description,
        "transferId" to transferId,
        "counterpartAccountId" to counterpartAccountId,
        "sourceSessionId" to sourceSessionId,
        "sourceLabel" to sourceLabel,
        "expectedAmount" to expectedAmount,
        "countedAmount" to countedAmount,
        "expenseId" to expenseId,
        "adminAccountDeducted" to adminAccountDeducted,
        "createdByUserId" to createdByUserId,
        "createdByUserName" to createdByUserName,
        "createdAt" to createdAt
    )

    private fun DocumentSnapshot.str(field: String): String =
        runCatching { get<String?>(field) }.getOrNull() ?: ""

    private fun DocumentSnapshot.money(field: String): Double =
        runCatching { get<Double?>(field) }.getOrNull()
            ?: runCatching { get<Long?>(field)?.toDouble() }.getOrNull() ?: 0.0

    private fun DocumentSnapshot.millis(field: String): Long =
        runCatching { get<Timestamp?>(field)?.toMilliseconds()?.toLong() }.getOrNull()
            ?: runCatching { get<Long?>(field) }.getOrNull()
            ?: runCatching { get<Double?>(field)?.toLong() }.getOrNull() ?: 0L

    private fun DocumentSnapshot.toAccount() = MoneyAccount(
        id = id,
        name = str("name"),
        kind = str("kind").ifEmpty { MoneyAccountKind.CASH },
        openingBalance = money("openingBalance"),
        openingDate = millis("openingDate"),
        active = runCatching { get<Boolean?>("active") }.getOrNull() ?: true,
        sortOrder = runCatching { get<Long?>("sortOrder")?.toInt() }.getOrNull()
            ?: runCatching { get<Double?>("sortOrder")?.toInt() }.getOrNull() ?: 0,
        createdAt = millis("createdAt")
    )

    private fun DocumentSnapshot.toMovement() = TreasuryMovement(
        id = id,
        accountId = str("accountId"),
        amount = money("amount"),
        date = millis("date"),
        type = str("type").ifEmpty { TreasuryMovementType.OTHER_OUT },
        description = str("description"),
        transferId = str("transferId"),
        counterpartAccountId = str("counterpartAccountId"),
        sourceSessionId = str("sourceSessionId"),
        sourceLabel = str("sourceLabel"),
        expectedAmount = money("expectedAmount"),
        countedAmount = money("countedAmount"),
        expenseId = str("expenseId"),
        adminAccountDeducted = money("adminAccountDeducted"),
        createdByUserId = str("createdByUserId"),
        createdByUserName = str("createdByUserName"),
        createdAt = millis("createdAt")
    )
}
