package com.bakery.erp.model

/**
 * Un lugar donde está el dinero del negocio fuera de las gavetas: la caja general (efectivo que
 * guarda el dueño) o una cuenta de banco.
 *
 * El saldo no se guarda: es [openingBalance] más la suma de los [TreasuryMovement] desde
 * [openingDate] (ver [accountBalance]). Guardarlo obligaría a sumar y restar sobre un número que
 * un doble toque deja corrido para siempre; sumando la fuente, borrar o corregir un movimiento
 * arregla el saldo solo.
 *
 * `companies/{c}/moneyAccounts/{id}`. Ver `arquitectura/propuesta-tesoreria-y-ganancia-real.md`.
 */
data class MoneyAccount(
    val id: String = "",
    val name: String = "",
    val kind: String = MoneyAccountKind.CASH,
    /** Lo que había el día que se empezó a llevar la cuenta (se contó o se vio en el banco). */
    val openingBalance: Double = 0.0,
    /** Desde cuándo cuenta. Lo anterior ya está dentro de [openingBalance]. */
    val openingDate: Long = 0L,
    /** Una cuenta que se dejó de usar se archiva, no se borra: sus movimientos siguen siendo historia. */
    val active: Boolean = true,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L
)

object MoneyAccountKind {
    const val CASH = "CASH"
    const val BANK = "BANK"

    fun label(kind: String) = when (kind) {
        BANK -> "Banco"
        else -> "Efectivo"
    }
}

/**
 * Entrada o salida de una [MoneyAccount]. [amount] lleva signo: positivo entra, negativo sale.
 *
 * Con signo y no con "tipo que dice la dirección" (como `CashMovement`) porque aquí el mismo tipo
 * va en los dos sentidos: un arqueo puede sobrar o faltar, un traslado son dos renglones.
 *
 * `companies/{c}/treasuryMovements/{id}`, plana: el saldo de todas las cuentas sale de una sola
 * lectura.
 */
data class TreasuryMovement(
    val id: String = "",
    val accountId: String = "",
    val amount: Double = 0.0,
    /** Cuándo pasó (la fecha que el dueño eligió), no cuándo se anotó. */
    val date: Long = 0L,
    val type: String = TreasuryMovementType.OTHER_OUT,
    val description: String = "",
    /** Los dos renglones de un traslado comparten este id. */
    val transferId: String = "",
    /** En un traslado, la otra cuenta. */
    val counterpartAccountId: String = "",
    /** Retiro recibido: el turno de caja de donde salió el efectivo. */
    val sourceSessionId: String = "",
    /** Retiro recibido: de qué sucursal y caja venía, para leerlo sin abrir el turno. */
    val sourceLabel: String = "",
    /**
     * Lo que se esperaba: en un arqueo, el saldo que daba el sistema; en un retiro recibido, lo
     * que la caja dijo que salió. Junto con lo contado deja ver la diferencia sin recalcular.
     */
    val expectedAmount: Double = 0.0,
    /** Arqueo: lo que se contó. */
    val countedAmount: Double = 0.0,
    /** Sueldo del dueño: el gasto del mes que lo acompaña (ver [ownerSalaryExpenseId]). */
    val expenseId: String = "",
    /**
     * Sueldo del dueño: lo que se descontó por producto a cuenta del administrador. [amount] ya es
     * el neto que salió de la cuenta (sueldo − esto). Ver [adminAccountStatus].
     */
    val adminAccountDeducted: Double = 0.0,
    val createdByUserId: String = "",
    val createdByUserName: String = "",
    val createdAt: Long = 0L
)

object TreasuryMovementType {
    /** Sueldo del dueño: sale de la caja y ES gasto general del mes. */
    const val OWNER_SALARY = "OWNER_SALARY"
    /** Lo que el dueño saca además de su sueldo. NO es gasto: es repartir la ganancia. */
    const val OWNER_DRAW = "OWNER_DRAW"
    /** Dinero que el dueño pone de su bolsa. No es venta. */
    const val OWNER_CONTRIBUTION = "OWNER_CONTRIBUTION"
    /** Un renglón de un traslado entre cuentas (sacar del cajero, depositar efectivo). */
    const val TRANSFER = "TRANSFER"
    /** Cargo de la cuenta que se anota a mano (manejo, chequera). La comisión del POS es automática. */
    const val BANK_FEE = "BANK_FEE"
    /** Se contó la caja (o se vio el banco) y no daba: la diferencia. */
    const val COUNT_ADJUSTMENT = "COUNT_ADJUSTMENT"
    /** El dueño recibió el retiro del cierre de una caja. */
    const val DRAWER_PICKUP = "DRAWER_PICKUP"
    const val OTHER_IN = "OTHER_IN"
    const val OTHER_OUT = "OTHER_OUT"

    // ── Automáticos: se arman al leer desde el documento de origen (ver `TreasuryLedger`) ──
    /** Lo cobrado con tarjeta en un turno, en la cuenta donde deposita su terminal POS. */
    const val CARD_SALES = "CARD_SALES"
    /** Comisión de la terminal POS sobre ese cobro. */
    const val POS_COMMISSION = "POS_COMMISSION"
    /** IVA que el banco cobra sobre la comisión ("Crédito fiscal (IVA)" en la boleta). */
    const val POS_COMMISSION_VAT = "POS_COMMISSION_VAT"
    /** Retención a cuenta de impuestos sobre lo vendido con tarjeta: es impuesto adelantado, no gasto. */
    const val POS_TAX_RETENTION = "POS_TAX_RETENTION"
    /** Renta mensual de una terminal POS. */
    const val POS_RENT = "POS_RENT"
    /** Transferencias de clientes cobradas en un turno. */
    const val TRANSFER_SALES = "TRANSFER_SALES"
    /** Efectivo de una caja depositado al banco (con boleta). */
    const val BANK_DEPOSIT = "BANK_DEPOSIT"
    /** Factura de proveedor pagada (al registrarla o con un abono). */
    const val PURCHASE_PAYMENT = "PURCHASE_PAYMENT"
    /** Gasto anotado a mano y pagado desde la caja general o un banco. */
    const val EXPENSE_PAYMENT = "EXPENSE_PAYMENT"
    /** Planilla pagada desde "Planilla del mes": el neto de cada colaborador. */
    const val PAYROLL_PAYMENT = "PAYROLL_PAYMENT"
    /**
     * Pago de una cuenta de crédito cobrado por administración (13 nov 2026: Jardines paga sus
     * paches y entra directo a caja general, sin pasar por la gaveta de Bombero). Lo crea el pago
     * en la cuenta de crédito; no es venta (la venta fue la entrega, cargada a crédito).
     */
    const val CREDIT_COLLECTION = "CREDIT_COLLECTION"
    /** Efectivo que bajó de la caja general a una gaveta ("Anotar ingreso" → De caja general). */
    const val DRAWER_FUND = "DRAWER_FUND"

    fun label(type: String) = when (type) {
        OWNER_SALARY -> "Sueldo del dueño"
        OWNER_DRAW -> "Retiro del dueño"
        OWNER_CONTRIBUTION -> "Aporte del dueño"
        TRANSFER -> "Traslado"
        BANK_FEE -> "Cargo del banco"
        COUNT_ADJUSTMENT -> "Arqueo"
        DRAWER_PICKUP -> "Retiro de caja recibido"
        OTHER_IN -> "Otro ingreso"
        OTHER_OUT -> "Otro egreso"
        CARD_SALES -> "Ventas con tarjeta"
        POS_COMMISSION -> "Comisión POS"
        POS_COMMISSION_VAT -> "IVA de la comisión POS"
        POS_TAX_RETENTION -> "Retención de impuestos POS"
        POS_RENT -> "Renta POS"
        TRANSFER_SALES -> "Transferencias de clientes"
        BANK_DEPOSIT -> "Depósito de caja"
        PURCHASE_PAYMENT -> "Pago a proveedor"
        EXPENSE_PAYMENT -> "Gasto pagado"
        DRAWER_FUND -> "Fondo a una gaveta"
        PAYROLL_PAYMENT -> "Planilla"
        CREDIT_COLLECTION -> "Cobro de crédito"
        else -> "Movimiento"
    }
}

/** Nombre que se muestra de una cuenta: el de la caja, o banco y número si es de banco. */
fun MoneyAccount.displayName(bank: BankAccount?): String = bank?.label?.takeIf { it.isNotBlank() } ?: name

/**
 * Lo que guarda un pago hecho "de caja general" en vez del id de la cuenta: quien paga facturas
 * no siempre puede leer la tesorería (no sabe el id), y la empresa tiene una sola caja general.
 * La tesorería lo traduce a su cuenta de efectivo.
 */
const val TREASURY_CASH_GENERAL = "caja_general"

/** Configuración de la tesorería. `companies/{c}/treasurySettings/main`. */
data class TreasurySettings(
    /** Sueldo mensual del dueño. Se cambia cuando el dueño quiera; cada mes se paga con lo que diga ese día. */
    val ownerSalary: Double = 0.0
)

/** Saldo de la cuenta: lo de apertura más todo lo que entró y salió desde ese día. */
fun accountBalance(account: MoneyAccount, movements: List<TreasuryMovement>): Double =
    account.openingBalance + movements
        .filter { it.accountId == account.id && it.date >= account.openingDate }
        .sumOf { it.amount }

/**
 * Id fijo del pago del sueldo de un mes: pagarlo dos veces (doble toque, dos teléfonos) escribe
 * el mismo documento. Ver [ownerSalaryExpenseId].
 */
fun ownerSalaryMovementId(period: String): String = "sueldo_dueno_$period"

/**
 * Id del gasto que acompaña al sueldo del mes. Es el que hace que el sueldo cuente en la ganancia
 * (reporte financiero y "Por sucursal", como Generales).
 */
fun ownerSalaryExpenseId(period: String): String = "sueldo_dueno_$period"

/**
 * Id fijo del retiro recibido: confirmarlo dos veces no lo cuenta dos veces. [key] es el turno
 * (retiro al cerrar) o el movimiento de la gaveta (retiro a medio turno). Ver [PendingPickup.key].
 */
fun drawerPickupMovementId(key: String): String = "retiro_$key"

/** Lo que identifica un retiro ya recibido, sacado del id de su movimiento. */
fun receivedPickupKey(movement: TreasuryMovement): String = movement.id.removePrefix("retiro_")

/** Retiro de una caja que todavía no llega a la caja general ("en camino"): al cerrar o a medio turno. */
data class PendingPickup(
    val sessionId: String,
    val branchName: String,
    val registerName: String,
    val amount: Double,
    /** Cuándo salió de la gaveta: el cierre, o la hora del retiro a medio turno. */
    val closedAt: Long,
    val closedByName: String,
    /** Retiro a medio turno: el movimiento de la gaveta. Vacío = retiro al cerrar. */
    val movementId: String = ""
) {
    val label: String get() = listOf(branchName, registerName).filter { it.isNotBlank() }.joinToString(" · ")
    val isMidShift: Boolean get() = movementId.isNotEmpty()
    val key: String get() = movementId.ifEmpty { sessionId }
}

/**
 * Efectivo que pasó entre una gaveta y la caja general a medio turno, ya con sus correcciones.
 * [amount] es desde la caja general: positivo = llegó (retiro de la gaveta), negativo = salió
 * (fondo que bajó a la gaveta).
 */
data class DrawerGeneralCash(val session: CashSession, val movement: CashMovement, val amount: Double)

/**
 * Movimientos de la gaveta que van a la caja general o vienen de ella: "Entregar efectivo al
 * dueño" (WITHDRAWAL sin otro origen) e "Ingreso de caja general" (FUND_ADDITION). Los retiros
 * con origen —adelanto, devolución de anticipo, cuadre sorpresa, traslado, depósito al banco—
 * tienen su propio camino, y las correcciones ya van dentro del neto del original.
 */
fun CashMovement.movesGeneralCash(): Boolean =
    (type == CashMovementType.WITHDRAWAL || type == CashMovementType.FUND_ADDITION) &&
        !isAdjustment() && transferId == null && spotCheckId == null &&
        sourceCreditMovementId.isEmpty() && sourceDepositId.isEmpty() &&
        sourcePurchaseId.isEmpty() && sourceBankDepositId.isEmpty()

fun drawerGeneralCash(session: CashSession, movements: List<CashMovement>): List<DrawerGeneralCash> =
    movements.filter { it.movesGeneralCash() }
        .map { m -> DrawerGeneralCash(session, m, -netCashEffect(m, movements)) }
        .filter { kotlin.math.abs(it.amount) > 0.009 }

/**
 * Retiros al cerrar caja que nadie ha recibido todavía.
 *
 * Solo los que fueron retiro (no depósito al banco: ese tiene su boleta) y desde [since]: lo
 * anterior ya estaba en el saldo de apertura de la caja general.
 */
fun pendingPickups(
    sessions: List<CashSession>,
    /** [PendingPickup.key] de los ya recibidos (ver [receivedPickupKey]). */
    receivedKeys: Set<String>,
    since: Long,
    /** Lo que hace el dueño entra solo a la caja general: no queda "en camino". */
    ownerUserIds: Set<String> = emptySet(),
    /** Retiros y fondos a medio turno (ver [drawerGeneralCash]); aquí cuentan solo los retiros. */
    drawerFlows: List<DrawerGeneralCash> = emptyList()
): List<PendingPickup> {
    val atClose = sessions
        .asSequence()
        .filter { it.status == CashSessionStatus.CLOSED }
        .filter { it.closingWithdrawal > 0.009 && it.closingBankDepositId.isEmpty() }
        .filter { (it.closedAt ?: 0L) >= since }
        .filter { it.id !in receivedKeys }
        .filter { it.closedByUserId !in ownerUserIds }
        .map {
            PendingPickup(
                sessionId = it.id,
                branchName = it.branchName,
                registerName = it.registerName,
                amount = it.closingWithdrawal,
                closedAt = it.closedAt ?: 0L,
                closedByName = it.closedByUserName.ifBlank { it.cashierName }
            )
        }
    val midShift = drawerFlows
        .asSequence()
        .filter { it.amount > 0.009 && it.movement.createdAt >= since }
        .filter { it.movement.id !in receivedKeys }
        .filter { it.movement.createdByUserId !in ownerUserIds }
        .map {
            PendingPickup(
                sessionId = it.session.id,
                branchName = it.session.branchName,
                registerName = it.session.registerName,
                amount = it.amount,
                closedAt = it.movement.createdAt,
                closedByName = it.movement.createdByUserName,
                movementId = it.movement.id
            )
        }
    return (atClose + midShift).sortedBy { it.closedAt }.toList()
}

/** Movimientos que cambian la ganancia del mes. Los demás solo mueven dinero de lugar. */
fun TreasuryMovement.affectsProfit(): Boolean = when (type) {
    TreasuryMovementType.OWNER_SALARY,
    TreasuryMovementType.BANK_FEE,
    TreasuryMovementType.POS_COMMISSION,
    // Pequeño contribuyente: el IVA que paga no se recupera, es costo como la comisión.
    TreasuryMovementType.POS_COMMISSION_VAT,
    TreasuryMovementType.POS_RENT,
    TreasuryMovementType.COUNT_ADJUSTMENT -> true
    else -> false
}
