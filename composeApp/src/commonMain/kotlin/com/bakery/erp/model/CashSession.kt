package com.bakery.erp.model

/**
 * Una sesión de caja: apertura+cierre de una [CashRegister] por un cajero específico.
 * Mientras [status] sea OPEN solo ese cajero puede operar la caja.
 *
 * Los totales [totalCashSales] / [totalCardSales] / [totalTransferSales] / [totalSales] / [saleCount]
 * son denormalizados — se incrementan al confirmar cada venta para evitar query N+1 al cerrar.
 */
data class CashSession(
    val id: String = "",
    val branchId: String = "",
    val branchName: String = "",
    val registerId: String = "",
    val registerName: String = "",
    val cashierId: String = "",
    val cashierName: String = "",
    val openedAt: Long = 0L,
    val closedAt: Long? = null,
    /** Fondo de cambio inicial. */
    val openingBalance: Double = 0.0,
    val totalCashSales: Double = 0.0,
    val totalCardSales: Double = 0.0,
    val totalTransferSales: Double = 0.0,
    /**
     * Cobrado con tarjeta o transferencia que NO es venta: anticipos de clientes y abonos a
     * crédito. El voucher (o el comprobante) queda en esta gaveta y el dinero llega al banco hoy,
     * así que cuenta en el cuadre de vouchers y en tesorería, pero no en ventas: la venta del
     * anticipo es el día que se entrega. En efectivo esto no hace falta: entra como movimiento.
     * Ver [nonSaleReceiptField].
     */
    val totalCardReceipts: Double = 0.0,
    val totalTransferReceipts: Double = 0.0,
    /**
     * Pedidos de PedidosYa. No hay dinero ni voucher en la gaveta: lo liquida PedidosYa. Por eso
     * no pasa de turno como los vouchers ([ShiftHandover]); el total del día sale de sumar turnos.
     */
    val totalPedidosYaSales: Double = 0.0,
    /** Vendido a crédito en el turno. Informativo: no es dinero que esté en la gaveta. */
    val totalCreditSales: Double = 0.0,
    val totalSales: Double = 0.0,
    val totalMovementsIn: Double = 0.0,
    val totalMovementsOut: Double = 0.0,
    /** Calculado al cerrar: openingBalance + totalCashSales + movsIn - movsOut. */
    val expectedCash: Double = 0.0,
    val countedCash: Double = 0.0,
    /** countedCash - expectedCash. Negativo = faltante, positivo = sobrante. */
    val difference: Double = 0.0,
    val status: String = CashSessionStatus.OPEN,
    val saleCount: Int = 0,
    val notes: String? = null,
    /** Si la sesión fue incluida en un cierre del día (`DailyCashClose`), su id. Bloquea ediciones. */
    val dailyCloseId: String? = null,
    /**
     * `true` si la cerró el sistema porque quedó abierta de un día para otro, no una persona.
     *
     * El cuadre de una sesión así dice cero diferencia **porque se asumió pago exacto**, no
     * porque alguien haya contado. Sin este campo, el reporte mostraría una caja perfectamente
     * cuadrada y nadie sabría que nunca se contó — que es peor que un faltante declarado.
     */
    val autoClosed: Boolean = false,
    /**
     * Colaborador que abrió la caja. La tablet del mostrador tiene un solo usuario para todas,
     * así que el usuario no dice quién estaba: el colaborador sí.
     */
    val openedByEmployeeId: String = "",
    val openedByEmployeeName: String = "",
    /** Colaborador que recibe la gaveta al cerrar (el del siguiente turno). Vacío = fin del día. */
    val receivedByEmployeeId: String = "",
    val receivedByEmployeeName: String = "",
    /** Usuario de la app que cerró. Puede no ser el que abrió (un supervisor, otro turno). */
    val closedByUserId: String = "",
    val closedByUserName: String = "",
    /** Colaborador que cerró, identificado con PIN en un equipo de sucursal. */
    val closedByEmployeeId: String = "",

    // ── Cadena de turnos (ver ShiftHandover) ────────────────────────────────
    /** Turno de la misma caja del que se recibió la gaveta. Vacío = el primero del día. */
    val previousSessionId: String = "",
    /**
     * Efectivo que se esperaba recibir al abrir (lo que dejó el turno anterior o el cierre del día
     * anterior). 0 si no había de dónde saberlo. Con [openingBalance], que es lo que se contó o
     * se recibió, dice si faltaba algo al empezar.
     */
    val openingExpected: Double = 0.0,
    /** Vouchers de tarjeta y transferencias que se recibieron del turno anterior (mismo día). */
    val carriedInCard: Double = 0.0,
    val carriedInTransfer: Double = 0.0,
    /** Efectivo que se retiró de la gaveta al cerrar (permiso aparte). */
    val closingWithdrawal: Double = 0.0,
    /**
     * Si lo que salió al cerrar fue al banco, el [BankDeposit] (queda pendiente de boleta). Vacío =
     * fue un retiro.
     */
    val closingBankDepositId: String = "",
    /** Lo que se entregó al cerrar: al siguiente turno, o lo que quedó para mañana. */
    val carriedOutCash: Double = 0.0,
    val carriedOutCard: Double = 0.0,
    val carriedOutTransfer: Double = 0.0,
    /** El cierre registró la entrega (los cierres anteriores a esto no la traen). */
    val handoverRecorded: Boolean = false,

    // ── Ventas anuladas en el turno (ver SaleVoid.kt) ────────────────────────
    val voidedSaleCount: Int = 0,
    /** Total de las ventas anuladas. Ya NO está en [totalSales]. */
    val totalVoidedSales: Double = 0.0,
    /**
     * De lo anulado, lo que se había pagado con tarjeta o transferencia. Sigue en
     * [totalCardSales]/[totalTransferSales] porque el voucher sigue en la gaveta: se devuelve por
     * el banco.
     */
    val totalVoidedNonCash: Double = 0.0,

    // ── Cuadre de lo que no es efectivo al cerrar (ver NonCashCount) ─────────
    /** Vouchers que debía haber al cerrar: los recibidos del turno anterior + los del turno. */
    val expectedCardVouchers: Double = 0.0,
    /** Suma de los vouchers que se contaron al cerrar. Null = no se contó (cierres viejos o automáticos). */
    val countedCardVouchers: Double? = null,
    /** Transferencias revisadas en el banco al cerrar, contra [expectedTransferNow]. Null = no se ingresó. */
    val countedTransfers: Double? = null,
    /** Lo que dice la app de PedidosYa al cerrar, contra [totalPedidosYaSales]. Null = no se ingresó. */
    val countedPedidosYa: Double? = null
) {
    /** Diferencia al abrir: contado/recibido menos lo que se esperaba. Solo si había qué esperar. */
    val openingDifference: Double get() = if (openingExpected > 0.004) openingBalance - openingExpected else 0.0
}

/**
 * Efectivo que DEBERÍA haber en la gaveta ahora mismo.
 *
 * `expectedCash` (el campo) solo se llena al cerrar la sesión, así que mientras está abierta
 * vale 0 y no sirve para nada. Esta es la misma fórmula, calculada sobre los totales
 * denormalizados que se van actualizando con cada venta y cada movimiento.
 *
 * Vive acá y no en cada pantalla porque estaba copiada en cuatro (cierre de caja, cuadre
 * sorpresa —dos veces— y el diálogo de traslado), y de eso depende ahora también el tope de
 * lo que se puede pagar desde la caja: cuatro copias de la regla que decide si alcanza el
 * dinero es una que se va a olvidar de sumar algo.
 */
val CashSession.expectedCashNow: Double
    get() = openingBalance + totalCashSales + totalMovementsIn - totalMovementsOut

/** Todo lo que entró por tarjeta en el turno (ventas + anticipos y abonos): lo que manda la terminal al banco. */
val CashSession.cardMoneyIn: Double get() = totalCardSales + totalCardReceipts

/** Todo lo que entró por transferencia en el turno (ventas + anticipos y abonos). */
val CashSession.transferMoneyIn: Double get() = totalTransferSales + totalTransferReceipts

/**
 * Total de la sesión al que suma un cobro que no es venta (anticipo, abono a crédito) según su
 * método, o null si no suma a ninguno: el efectivo entra como movimiento de caja.
 */
fun nonSaleReceiptField(method: String): String? = when (method) {
    SalePaymentMethod.CARD -> "totalCardReceipts"
    SalePaymentMethod.TRANSFER -> "totalTransferReceipts"
    else -> null
}

object CashSessionStatus {
    const val OPEN   = "OPEN"
    const val CLOSED = "CLOSED"

    fun label(status: String) = when (status) {
        OPEN   -> "Abierta"
        CLOSED -> "Cerrada"
        else   -> "Desconocido"
    }
}
