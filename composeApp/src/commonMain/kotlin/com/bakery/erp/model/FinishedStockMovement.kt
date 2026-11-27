package com.bakery.erp.model

data class FinishedStockMovement(
    val id: String = "",
    val productId: String = "",
    val productName: String = "",
    val branchId: String = "",
    val branchName: String = "",
    val type: String = FinishedMovementType.RECEPCION,
    /** Signed: + ingreso (recepción), − salida (merma, venta, transferencia). */
    val quantity: Double = 0.0,
    val unitPriceAtMovement: Double = 0.0,
    val referenceType: String = "",
    val referenceId: String = "",
    val reason: String? = null,
    val createdByUserId: String = "",
    val createdByUserName: String = "",
    val createdAt: Long = 0L
)

object FinishedMovementType {
    const val RECEPCION     = "RECEPCION"
    const val VENTA         = "VENTA"
    const val MERMA         = "MERMA"
    const val AJUSTE        = "AJUSTE"
    const val TRANSFERENCIA = "TRANSFERENCIA"
    /** Vuelve al estante lo de una venta anulada (positivo). Referencia SALE_VOID = la venta. */
    const val DEVOLUCION    = "DEVOLUCION"
    /**
     * Pastel cortado en porciones en la tienda: −1 del entero y +N de la porción, con el
     * mismo `referenceId`. Ver `portioningMovements`.
     */
    const val PORCIONADO    = "PORCIONADO"
    /**
     * Un producto hecho de otro: −4 pan molde y +6 pan tostado, con el mismo `referenceId`.
     * Ver `transformationMovements`.
     */
    const val TRANSFORMACION = "TRANSFORMACION"
    /** Se cayó o se arruinó en el mostrador; se le cargó a costo a una colaboradora. Ver `CounterRemoval`. */
    const val ACCIDENTE     = "ACCIDENTE"
    /** Regalado desde la caja, dentro de la cuota diaria de la sucursal. Ver `CounterRemoval`. */
    const val CORTESIA      = "CORTESIA"
    /**
     * Pan de cortesía de una colaboradora, a costo. Lo escribe el conteo de cierre al repartir
     * las unidades de grupo anotadas en caja (ver `allocateGroupSales`).
     */
    const val PAN_COLABORADOR = "PAN_COLABORADOR"
    /**
     * Pan del mostrador que llevó un platillo del restaurante (el pirujo del chicken sandwich),
     * a costo. Lo escribe el servidor al llegar la cuenta de ComandaYa. Ver `RestaurantDish`.
     */
    const val CONSUMO_RESTAURANTE = "CONSUMO_RESTAURANTE"
    /** Se lo llevó un dueño, a costo, a cuenta de su sueldo (ver CounterRemovalKind.ADMIN_ACCOUNT). */
    const val CUENTA_ADMINISTRADOR = "CUENTA_ADMINISTRADOR"
    /** Dado a probar para promocionar un producto, a costo (ver CounterRemovalKind.TASTING). */
    const val DEGUSTACION = "DEGUSTACION"

    fun label(type: String) = when (type) {
        RECEPCION     -> "Recepción"
        VENTA         -> "Venta"
        MERMA         -> "Merma"
        AJUSTE        -> "Ajuste"
        TRANSFERENCIA -> "Traslado"
        DEVOLUCION    -> "Devolución (venta anulada)"
        PORCIONADO    -> "Porcionado"
        TRANSFORMACION -> "Transformación"
        ACCIDENTE     -> "Accidente (cobrado)"
        CORTESIA      -> "Regalo"
        PAN_COLABORADOR -> "Pan de colaborador"
        CONSUMO_RESTAURANTE -> "Usado en restaurante"
        CUENTA_ADMINISTRADOR -> "A cuenta del administrador"
        DEGUSTACION -> "Degustación / promoción"
        else         -> "Desconocido"
    }
}

object FinishedMovementReference {
    const val DISPATCH    = "DISPATCH"
    const val SALE        = "SALE"
    const val WASTAGE     = "WASTAGE"
    const val ADJUSTMENT  = "ADJUSTMENT"
    const val TRANSFER    = "TRANSFER"
    const val PURCHASE    = "PURCHASE"   // compra de producto de reventa a proveedor
    const val COUNTER_REMOVAL = "COUNTER_REMOVAL" // salida del mostrador: referenceId = el CounterRemoval
    const val PORTIONING  = "PORTIONING" // pastel cortado: referenceId une la salida y la entrada
    const val TRANSFORMATION = "TRANSFORMATION" // molde → tostado: referenceId une las dos puntas
    const val PRODUCTION_LOT = "PRODUCTION_LOT" // producto usado como ingrediente (pan molde de la torta): referenceId = el lote
    const val SALE_VOID   = "SALE_VOID"  // venta anulada: referenceId = la venta
    const val RESTAURANT_ORDER = "RESTAURANT_ORDER" // pan de un platillo: referenceId = la cuenta de ComandaYa
}
