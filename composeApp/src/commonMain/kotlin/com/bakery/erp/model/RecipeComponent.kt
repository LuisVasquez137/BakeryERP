package com.bakery.erp.model

data class RecipeComponent(
    val id: String = "",
    val stageId: String = "",
    val ingredientId: String = "",
    val ingredientName: String = "",
    val ingredientUnit: String = "",
    val percentage: Double = 0.0,
    /**
     * Cantidad tal como la escribió el usuario, en [ingredientUnit], cuando la
     * receta se ingresó por peso. `percentage` sigue siendo el dato canónico —
     * esto solo permite reabrir la receta y ver los mismos números que se
     * tecleron. Sin él, editar una receta por peso releía los porcentajes como
     * si fueran pesos y los degradaba en cada guardado. 0 = recetas por %.
     */
    val inputQuantity: Double = 0.0,
    /**
     * Solo en recetas por tanda: el componente es un producto del inventario (el pan molde de
     * la torta de leche), no un insumo. [inputQuantity] = unidades por tanda entera; al
     * completar el lote salen del terminado de la planta. Vacío = insumo.
     */
    val productId: String = "",
    val productName: String = "",
    /**
     * Solo en recetas por tanda: parte de la receta a la que pertenece ("Masa", "Recado").
     * Permite que el agua vaya en las dos partes con su cantidad. Vacío = receta de una sola
     * parte. Se descuenta igual: el inventario suma por insumo sin importar la parte.
     */
    val section: String = "",
    /**
     * Solo para un [productId]: al completar el lote sale del inventario de la planta (pan molde
     * de la torta). `false` = no se descuenta: el francés de los paches casi siempre sale de la
     * merma, y si lo toman de la tienda lo registran en "Sacar de estantería" (12 nov 2026).
     */
    val deductsFromStock: Boolean = true,
    /**
     * Solo del huevo: [EggPart.YOLK] o [EggPart.WHITE] cuando la receta lleva solo esa parte.
     * El % se calcula con el peso de la parte y el inventario baja huevos enteros (ver
     * `EggPart`). Vacío = entero.
     */
    val eggPart: String = "",
    val isBase: Boolean = false,
    val order: Int = 0
)
