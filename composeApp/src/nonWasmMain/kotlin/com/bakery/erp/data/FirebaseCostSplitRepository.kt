package com.bakery.erp.data

import com.bakery.erp.domain.CostSplitRepository
import com.bakery.erp.model.BranchCostSplit
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FirebaseFirestore

class FirebaseCostSplitRepository(
    private val firestore: FirebaseFirestore
) : CostSplitRepository {

    private fun col(companyId: String) = firestore.collection("companies/$companyId/costSplits")

    override suspend fun getSplits(companyId: String): List<BranchCostSplit> =
        col(companyId).get().documents.map { it.toSplit() }

    override suspend fun saveSplit(companyId: String, split: BranchCostSplit) {
        col(companyId).document(split.branchId).set(
            firestoreSafeOf(
                "branchId" to split.branchId,
                "branchName" to split.branchName,
                "gasPlantPercent" to split.gasPlantPercent,
                "gasPacheriaPercent" to split.gasPacheriaPercent,
                "gasRestaurantPercent" to split.gasRestaurantPercent,
                "gasStorePercent" to split.gasStorePercent,
                "pacheriaPowerMonthly" to split.pacheriaPowerMonthly,
                "manualPaches" to split.manualPaches,
                "manualPachesPeriod" to split.manualPachesPeriod,
                "updatedAt" to split.updatedAt.toDouble(),
                "updatedByName" to split.updatedByName
            )
        )
    }

    private fun DocumentSnapshot.num(field: String): Double =
        runCatching { get<Double?>(field) }.getOrNull()
            ?: runCatching { get<Long?>(field)?.toDouble() }.getOrNull() ?: 0.0

    private fun DocumentSnapshot.toSplit() = BranchCostSplit(
        branchId = runCatching { get<String?>("branchId") }.getOrNull() ?: id,
        branchName = runCatching { get<String?>("branchName") }.getOrNull() ?: "",
        gasPlantPercent = num("gasPlantPercent"),
        gasPacheriaPercent = num("gasPacheriaPercent"),
        gasRestaurantPercent = num("gasRestaurantPercent"),
        gasStorePercent = num("gasStorePercent"),
        pacheriaPowerMonthly = num("pacheriaPowerMonthly"),
        manualPaches = num("manualPaches"),
        manualPachesPeriod = runCatching { get<String?>("manualPachesPeriod") }.getOrNull() ?: "",
        updatedAt = num("updatedAt").toLong(),
        updatedByName = runCatching { get<String?>("updatedByName") }.getOrNull() ?: ""
    )
}
