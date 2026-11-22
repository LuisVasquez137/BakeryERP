package com.bakery.erp.presentation.production

import com.bakery.erp.model.ProductionLot
import com.bakery.erp.model.ProductionLotLine
import com.bakery.erp.presentation.preparationbatches.BAKE_GROUP_PREFIX

/** Lote leído de una vez para imprimirlo desde la lista (ver [ProductionViewModel.loadLotForPrint]). */
data class LotPrintSnapshot(
    val lot: ProductionLot,
    /** Ya en el orden de la planta. */
    val lines: List<ProductionLotLine>,
    val productionSortOrder: List<String>
)

/**
 * Masas del lote en el orden de la planta, como las ve el panadero: un grupo por receta y,
 * aparte, las masas que nadie pidió pero se amasan porque otro pan las lleva de relleno.
 *
 * Vive fuera de [ProductionLotDetailScreen] porque la encargada también imprime la orden
 * desde la lista de lotes sin abrirlo, y el papel tiene que salir idéntico en los dos lados.
 *
 * [batterOf]: masa del bizcocho de un pastel sin receta propia (solo dentro del lote, donde
 * está cargada la hoja de bizcochos).
 *
 * [groupRefOf]: grupo de respaldo para lo que no tiene receta ni [batterOf] (ver
 * `buildMasaGroupRefs`): desde la lista, los pasteles salen por la masa de su bizcocho; dentro
 * del lote, los de Pastelería/Repostería sin bizcocho salen por categoría y no en "Otros".
 */
internal fun buildLotMasaGroups(
    lines: List<ProductionLotLine>,
    productionSortOrder: List<String>,
    batterOf: (ProductionLotLine) -> Pair<String, String>? = { null },
    groupRefOf: (productId: String) -> RecipeRef? = { null }
): List<MasaGroup<ProductionLotLine>> {
    fun groupOf(line: ProductionLotLine): Pair<String, String?>? = when {
        line.recipeId.isNotEmpty() -> line.recipeId to line.recipeName
        else -> batterOf(line)?.let { (id, name) -> BAKE_GROUP_PREFIX + id to name }
            ?: groupRefOf(line.productId)?.let { it.id to it.name }
    }
    val itemIndex = productionSortOrder.withIndex().associate { (i, id) -> id to i }
    val recipeIndex = recipeOrderIndexFrom(productionSortOrder) { productId ->
        lines.find { it.productId == productId }?.let { groupOf(it)?.first }
    }
    val ownGroups = groupByMasa(
        items = lines,
        recipeIdOf = { groupOf(it)?.first },
        recipeNameOf = { groupOf(it)?.second },
        nameOf = { it.productName },
        groupOrderIndex = { recipeIndex[it] ?: Int.MAX_VALUE },
        itemOrderIndex = { itemIndex[it.productId] ?: Int.MAX_VALUE }
    )
    // Masas que nadie pidió directamente pero que hay que amasar igual porque otro producto
    // las lleva de relleno (Pan de Capa → Suave, ver DoughFilling): sin esto, esa masa no
    // aparecía en la lista y el panadero no tenía forma de saber que tenía que hacerla.
    val ownRecipeIds = ownGroups.map { it.key }.toSet()
    val fillingOnlyGroups = lines
        .flatMap { it.doughFillingsSnapshot }
        .map { it.recipeId to it.recipeName }
        .distinct()
        .filter { (recipeId, _) -> recipeId.isNotEmpty() && recipeId !in ownRecipeIds }
        .map { (recipeId, recipeName) ->
            MasaGroup<ProductionLotLine>(key = recipeId, title = recipeName, items = emptyList())
        }
    return ownGroups + fillingOnlyGroups
}
