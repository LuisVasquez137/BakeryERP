package com.bakery.erp.data

import com.bakery.erp.domain.BankAccountRepository
import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.BankAccountType
import com.bakery.erp.model.PosTerminal
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.toMilliseconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.time.Clock

/**
 * `bankAccounts` y `posTerminals`, planas. Las tarifas de la terminal van como arreglos
 * paralelos: el SDK no serializa listas de objetos.
 */
class FirebaseBankAccountRepository(
    private val firestore: FirebaseFirestore
) : BankAccountRepository {

    private fun banks(companyId: String) = firestore.collection("companies/$companyId/bankAccounts")
    private fun terminals(companyId: String) = firestore.collection("companies/$companyId/posTerminals")
    private fun now() = Clock.System.now().toEpochMilliseconds()
    private val bankOrder = compareBy<BankAccount>({ it.sortOrder }, { it.createdAt })

    override fun observeBankAccounts(companyId: String): Flow<List<BankAccount>> =
        banks(companyId).snapshots.map { s -> s.documents.map { it.toBank() }.sortedWith(bankOrder) }

    override suspend fun getBankAccounts(companyId: String): List<BankAccount> =
        banks(companyId).get().documents.map { it.toBank() }.sortedWith(bankOrder)

    override suspend fun saveBankAccount(companyId: String, account: BankAccount): BankAccount {
        val ref = if (account.id.isEmpty()) banks(companyId).document else banks(companyId).document(account.id)
        val saved = account.copy(id = ref.id, createdAt = account.createdAt.takeIf { it > 0 } ?: now())
        ref.set(firestoreSafeOf(
            "id" to saved.id,
            "bankName" to saved.bankName,
            "accountNumber" to saved.accountNumber,
            "holderName" to saved.holderName,
            "accountType" to saved.accountType,
            "receivesDeposits" to saved.receivesDeposits,
            "receivesTransfers" to saved.receivesTransfers,
            "paysSuppliers" to saved.paysSuppliers,
            "active" to saved.active,
            "sortOrder" to saved.sortOrder,
            "createdAt" to saved.createdAt
        ))
        return saved
    }

    override fun observeTerminals(companyId: String): Flow<List<PosTerminal>> =
        terminals(companyId).snapshots.map { s ->
            s.documents.map { it.toTerminal() }.sortedWith(compareBy({ it.branchName }, { it.name }))
        }

    override suspend fun getTerminals(companyId: String): List<PosTerminal> =
        terminals(companyId).get().documents.map { it.toTerminal() }

    override suspend fun saveTerminal(companyId: String, terminal: PosTerminal): PosTerminal {
        val ref = if (terminal.id.isEmpty()) terminals(companyId).document else terminals(companyId).document(terminal.id)
        val saved = terminal.copy(id = ref.id, createdAt = terminal.createdAt.takeIf { it > 0 } ?: now())
        ref.set(firestoreSafeOf(
            "id" to saved.id,
            "name" to saved.name,
            "branchId" to saved.branchId,
            "branchName" to saved.branchName,
            "registerIds" to saved.registerIds,
            "bankAccountId" to saved.bankAccountId,
            "rateFromDates" to saved.rateFromDates,
            "ratePercents" to saved.ratePercents,
            "monthlyRents" to saved.monthlyRents,
            "vatPercents" to saved.vatPercents,
            "retentionPercents" to saved.retentionPercents,
            "active" to saved.active,
            "createdAt" to saved.createdAt
        ))
        return saved
    }

    private fun DocumentSnapshot.str(field: String): String =
        runCatching { get<String?>(field) }.getOrNull() ?: ""

    private fun DocumentSnapshot.bool(field: String, default: Boolean): Boolean =
        runCatching { get<Boolean?>(field) }.getOrNull() ?: default

    private fun DocumentSnapshot.millis(field: String): Long =
        runCatching { get<Timestamp?>(field)?.toMilliseconds()?.toLong() }.getOrNull()
            ?: runCatching { get<Long?>(field) }.getOrNull()
            ?: runCatching { get<Double?>(field)?.toLong() }.getOrNull() ?: 0L

    /** Los números llegan como Long o Double según quién escribió (Android o web). */
    private fun DocumentSnapshot.doubles(field: String): List<Double> =
        runCatching { get<List<Double>?>(field) }.getOrNull()
            ?: runCatching { get<List<Long>?>(field)?.map { it.toDouble() } }.getOrNull()
            ?: emptyList()

    private fun DocumentSnapshot.longs(field: String): List<Long> =
        runCatching { get<List<Long>?>(field) }.getOrNull()
            ?: runCatching { get<List<Double>?>(field)?.map { it.toLong() } }.getOrNull()
            ?: emptyList()

    private fun DocumentSnapshot.toBank() = BankAccount(
        id = id,
        bankName = str("bankName"),
        accountNumber = str("accountNumber"),
        holderName = str("holderName"),
        accountType = str("accountType").ifEmpty { BankAccountType.MONETARY },
        receivesDeposits = bool("receivesDeposits", true),
        receivesTransfers = bool("receivesTransfers", false),
        paysSuppliers = bool("paysSuppliers", true),
        active = bool("active", true),
        sortOrder = runCatching { get<Long?>("sortOrder")?.toInt() }.getOrNull()
            ?: runCatching { get<Double?>("sortOrder")?.toInt() }.getOrNull() ?: 0,
        createdAt = millis("createdAt")
    )

    private fun DocumentSnapshot.toTerminal() = PosTerminal(
        id = id,
        name = str("name"),
        branchId = str("branchId"),
        branchName = str("branchName"),
        registerIds = runCatching { get<List<String>?>("registerIds") }.getOrNull() ?: emptyList(),
        bankAccountId = str("bankAccountId"),
        rateFromDates = longs("rateFromDates"),
        ratePercents = doubles("ratePercents"),
        monthlyRents = doubles("monthlyRents"),
        vatPercents = doubles("vatPercents"),
        retentionPercents = doubles("retentionPercents"),
        active = bool("active", true),
        createdAt = millis("createdAt")
    )
}
