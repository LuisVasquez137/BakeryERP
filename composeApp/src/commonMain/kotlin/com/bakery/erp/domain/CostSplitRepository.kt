package com.bakery.erp.domain

import com.bakery.erp.model.BranchCostSplit

/** Reparto del gas y luz de la pachería por sucursal (`costSplits/{branchId}`). */
interface CostSplitRepository {
    suspend fun getSplits(companyId: String): List<BranchCostSplit>
    /** Reescribe el documento entero de la sucursal: es la única pantalla que lo edita. */
    suspend fun saveSplit(companyId: String, split: BranchCostSplit)
}
