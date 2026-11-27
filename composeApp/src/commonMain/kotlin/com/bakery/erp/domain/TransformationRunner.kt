package com.bakery.erp.domain

import com.bakery.erp.model.Product
import com.bakery.erp.model.StockMovement
import com.bakery.erp.model.TransformationRequest
import com.bakery.erp.model.User
import com.bakery.erp.model.gramsToUnitOrNull
import com.bakery.erp.model.toGramsOrNull
import com.bakery.erp.model.transformExtrasFor
import kotlin.time.Clock

/**
 * Un solo camino para transformar (pirujo con mantequilla → pirujo con ajo): lo usa el
 * diálogo "Transformar" del inventario y el cierre del lote cuando la planta lo encargó en su
 * pedido (`model/PlantTask.kt`). Primero el inventario de pan (`applyTransformation` valida que
 * haya original); después los insumos agregados, con la misma referencia en su Kardex. Los
 * suministros que no se cuentan (la bolsa, si no lleva stock) no se descuentan.
 *
 * Lanza si el pan no se pudo transformar; lo de los insumos vuelve como avisos.
 */
suspend fun runTransformation(
    finishedStockRepository: FinishedStockRepository,
    ingredientRepository: IngredientRepository,
    companyId: String,
    product: Product,
    branchId: String,
    branchName: String,
    sourceUnits: Double,
    producedUnits: Double,
    note: String?,
    currentUser: User
): List<String> {
    val ingredientsById = if (product.transformExtras.isEmpty()) emptyMap()
        else ingredientRepository.getIngredients(companyId).associateBy { it.id }
    val extras = product.transformExtrasFor(producedUnits)
    val extrasCost = transformExtrasCost(extras, ingredientsById)
    val userName = currentUser.displayName.ifBlank { currentUser.email }
    val referenceId = finishedStockRepository.applyTransformation(
        companyId,
        TransformationRequest(
            branchId = branchId,
            branchName = branchName,
            product = product,
            sourceUnits = sourceUnits,
            producedUnits = producedUnits,
            userId = currentUser.id,
            userName = userName,
            note = note
        ),
        extrasCost.cost
    )
    val warnings = mutableListOf<String>()
    val now = Clock.System.now().toEpochMilliseconds()
    for ((extra, qty) in extras) {
        val ing = ingredientsById[extra.ingredientId] ?: continue
        if (!ing.tracksStock) continue
        val inBase = toGramsOrNull(qty, extra.unit, ing.unitWeightGrams)
            ?.let { gramsToUnitOrNull(it, ing.effectiveBaseUnit, ing.unitWeightGrams) }
            ?: if (extra.unit == ing.effectiveBaseUnit) qty else null
        if (inBase == null) {
            warnings += "${ing.name}: no se pudo pasar a ${ing.effectiveBaseUnit}"
            continue
        }
        runCatching {
            val before = ingredientRepository.updateBranchStock(
                companyId, ing.id, ing.name, branchId, branchName, -inBase
            )
            ingredientRepository.addStockMovement(
                companyId, ing.id, StockMovement(
                    type = "PRODUCCION",
                    quantity = -inBase,
                    balanceBefore = before,
                    balanceAfter = (before - inBase).coerceAtLeast(0.0),
                    branchId = branchId,
                    branchName = branchName,
                    reference = referenceId,
                    date = now,
                    createdByUserId = currentUser.id,
                    createdByUserName = userName,
                    createdByEmployeeId = currentUser.operatorEmployeeId
                )
            )
        }.onFailure { warnings += "${ing.name}: ${it.message}" }
    }
    if (extrasCost.missingPrices.isNotEmpty()) {
        warnings += "sin precio (no suman al costo): ${extrasCost.missingPrices.joinToString(", ")}"
    }
    return warnings
}
