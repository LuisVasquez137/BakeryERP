package com.bakery.erp.domain

import com.bakery.erp.model.Promotion
import com.bakery.erp.model.SaleCombo
import kotlinx.coroutines.flow.Flow

/** Ofertas por producto y sucursal. Ver `model/Promotion.kt`. */
interface PromotionRepository {
    /** Todas las de la sucursal (activas, programadas y terminadas), en vivo. */
    fun observeForBranch(companyId: String, branchId: String): Flow<List<Promotion>>

    /** Crea la oferta y devuelve su id. */
    suspend fun create(companyId: String, promotion: Promotion): String

    /** "Terminar oferta": desde ya deja de aplicar en todas las cajas. */
    suspend fun end(companyId: String, promotionId: String, userName: String)

    /** Combos activos de la empresa (todas las sucursales), en vivo. */
    fun observeCombos(companyId: String): Flow<List<SaleCombo>>
}
