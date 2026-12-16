package com.bakery.erp.data

import com.bakery.erp.domain.PromotionRepository
import com.bakery.erp.model.Promotion
import com.bakery.erp.model.PromotionKind
import com.bakery.erp.model.SaleCombo
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.toMilliseconds
import dev.gitlive.firebase.firestore.where
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class FirebasePromotionRepository(
    private val firestore: FirebaseFirestore
) : PromotionRepository {

    private fun col(companyId: String) = firestore.collection("companies/$companyId/promotions")

    override fun observeForBranch(companyId: String, branchId: String): Flow<List<Promotion>> =
        col(companyId).where { "branchId" equalTo branchId }.snapshots.map { snap ->
            snap.documents.map { it.toPromotion() }.sortedByDescending { it.createdAt }
        }

    override fun observeCombos(companyId: String): Flow<List<SaleCombo>> =
        firestore.collection("companies/$companyId/saleCombos").where { "active" equalTo true }.snapshots.map { snap ->
            snap.documents.map { d ->
                SaleCombo(
                    id = d.id,
                    name = d.get<String?>("name") ?: "",
                    price = d.num("price") ?: 0.0,
                    itemCount = d.num("itemCount")?.toInt() ?: 0,
                    itemProductIds = d.get<List<String>?>("itemProductIds") ?: emptyList(),
                    companionProductIds = d.get<List<String>?>("companionProductIds") ?: emptyList(),
                    startDate = d.get<String?>("startDate") ?: "",
                    endDate = d.get<String?>("endDate") ?: ""
                )
            }.sortedBy { it.name }
        }

    override suspend fun create(companyId: String, promotion: Promotion): String {
        val ref = col(companyId).document
        val now = Clock.System.now().toEpochMilliseconds()
        ref.set(promotion.copy(id = ref.id, soldUnits = 0.0, active = true, createdAt = now).toMap())
        return ref.id
    }

    override suspend fun end(companyId: String, promotionId: String, userName: String) {
        // Parcial: el cobro suma `soldUnits` en el mismo documento y un set() lo pisaría.
        col(companyId).document(promotionId).update(
            "active" to false,
            "endedByUserName" to userName,
            "endedAt" to Clock.System.now().toEpochMilliseconds().toDouble()
        )
    }

    private fun Promotion.toMap(): Map<String, Any?> = firestoreSafeOf(
        "id" to id,
        "branchId" to branchId,
        "branchName" to branchName,
        "productId" to productId,
        "productName" to productName,
        "kind" to kind,
        "promoPrice" to promoPrice,
        "percentOff" to percentOff,
        "regularPrice" to regularPrice,
        "quantityLimit" to quantityLimit,
        "soldUnits" to soldUnits,
        "startDate" to startDate,
        "endDate" to endDate,
        "weekdays" to weekdays.joinToString(","),
        "fromTime" to fromTime,
        "untilTime" to untilTime,
        "note" to note,
        "active" to active,
        "createdByUserId" to createdByUserId,
        "createdByUserName" to createdByUserName,
        "createdAt" to createdAt,
        "endedByUserName" to endedByUserName,
        "endedAt" to endedAt
    )

    private fun DocumentSnapshot.toPromotion() = Promotion(
        id = id,
        branchId = get<String?>("branchId") ?: "",
        branchName = get<String?>("branchName") ?: "",
        productId = get<String?>("productId") ?: "",
        productName = get<String?>("productName") ?: "",
        kind = get<String?>("kind") ?: PromotionKind.PRICE,
        promoPrice = num("promoPrice") ?: 0.0,
        percentOff = num("percentOff") ?: 0.0,
        regularPrice = num("regularPrice") ?: 0.0,
        quantityLimit = num("quantityLimit"),
        soldUnits = num("soldUnits") ?: 0.0,
        startDate = get<String?>("startDate") ?: "",
        endDate = get<String?>("endDate") ?: "",
        weekdays = (get<String?>("weekdays") ?: "").split(",").mapNotNull { it.trim().toIntOrNull() },
        fromTime = get<String?>("fromTime") ?: "",
        untilTime = get<String?>("untilTime") ?: "",
        note = get<String?>("note") ?: "",
        active = get<Boolean?>("active") ?: true,
        createdByUserId = get<String?>("createdByUserId") ?: "",
        createdByUserName = get<String?>("createdByUserName") ?: "",
        createdAt = millis("createdAt") ?: 0L,
        endedByUserName = get<String?>("endedByUserName") ?: "",
        endedAt = millis("endedAt")
    )

    /** Las sumas del servidor pueden dejar un entero donde se escribió un decimal. */
    private fun DocumentSnapshot.num(field: String): Double? =
        runCatching { get<Double?>(field) }.getOrNull()
            ?: runCatching { get<Long?>(field)?.toDouble() }.getOrNull()

    private fun DocumentSnapshot.millis(field: String): Long? =
        runCatching { get<Timestamp?>(field)?.toMilliseconds()?.toLong() }.getOrNull()
            ?: runCatching { get<Long?>(field) }.getOrNull()
            ?: runCatching { get<Double?>(field)?.toLong() }.getOrNull()
}
