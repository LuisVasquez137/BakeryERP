package com.bakery.erp.model

data class ProductionOrder(
    val id: String = "",
    val sellingBranchId: String = "",
    val sellingBranchName: String = "",
    val producingBranchId: String = "",
    val producingBranchName: String = "",
    /** Turno de producción al que va dirigido el pedido. Una planta con dos turnos
     *  habilitados puede recibir un pedido por turno y por sucursal. Pedidos viejos
     *  (pre-feature de turnos) pueden tener esta cadena vacía. */
    val shiftId: String = "",
    val shiftName: String = "",
    val requestedDate: Long = 0L,
    /** Panadería (vacío) o Pachería: un pedido es de una sola área. Ver [ProductionArea]. */
    val productionArea: String = ProductionArea.BAKERY,
    val status: String = ProductionOrderStatus.PENDING,
    /**
     * `true` cuando el pedido se envió aún sabiendo que ya existía otro pedido para la
     * misma combinación pero ya está en un lote. Requiere aprobación explícita de la
     * planta productora antes de incorporarse al lote en curso.
     */
    val isLateOrder: Boolean = false,
    /**
     * Pedido que la planta decidió **no** producir y sacó de la planificación.
     *
     * Sigue PENDING y sigue visible en su propia fecha (lista de pedidos,
     * consolidado de ese día): no se cancela ni se borra, solo deja de aparecer
     * en el aviso de "pendientes en otras fechas" del formulario de lote, que es
     * donde se acumulan los pedidos viejos que nunca se produjeron y terminan
     * tapando la pantalla.
     */
    val excludedFromLotPlanning: Boolean = false,
    val notes: String? = null,
    val createdByUserId: String = "",
    val createdByUserName: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val lineCount: Int = 0,
    /**
     * IDs de las [CustomerOrderLine] (de pedidos de revendedor) que se consolidaron
     * en este PO. Permite restaurar el estado de selección al editar el PO y diff
     * entre ediciones para liberar/asignar líneas correctamente.
     */
    val includedCustomerLineIds: List<String> = emptyList(),
    /**
     * Pedido de un cliente que no es sucursal (13 nov 2026, paches de Jardines): el
     * [ExternalCustomer]. [sellingBranchId] es la planta, que es quien le vende. Su nota de
     * despacho va al cliente ([DispatchDestinationType.CUSTOMER]).
     */
    val customerId: String = "",
    val customerName: String = "",
    val lines: List<ProductionOrderLine> = emptyList()
) {
    val isForCustomer: Boolean get() = customerId.isNotEmpty()
    /** A quién va: el cliente o la sucursal. */
    val destinationLabel: String get() = customerName.ifEmpty { sellingBranchName }
}

object ProductionOrderStatus {
    const val PENDING   = "PENDING"
    const val CONFIRMED = "CONFIRMED"
    const val CANCELLED = "CANCELLED"

    fun label(status: String) = when (status) {
        PENDING   -> "Pendiente"
        CONFIRMED -> "Confirmado"
        CANCELLED -> "Cancelado"
        else      -> "Desconocido"
    }
}
