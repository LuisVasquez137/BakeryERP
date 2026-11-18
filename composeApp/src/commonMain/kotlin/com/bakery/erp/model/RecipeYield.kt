package com.bakery.erp.model

data class RecipeYield(
    val id: String = "",
    val productId: String = "",
    val productName: String = "",
    /**
     * Solo en recetas por tanda proporcionales (paches): cuántos de ESTE producto salen de una
     * receta, cuando es distinto de [Recipe.batchYield]. De la masa de papa salen 100 de pollo o
     * 60 de espinazo (más grandes). 0 = los de la receta. Ver [Recipe.recipeUnitsFor].
     */
    val unitsPerBatch: Double = 0.0
)
