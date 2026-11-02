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
    /** Comisión o cargo que cobró el banco. */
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

    fun label(type: String) = when (type) {
        OWNER_SALARY -> "Sueldo del dueño"
        OWNER_DRAW -> "Retiro del dueño"
        OWNER_CONTRIBUTION -> "Aporte del dueño"
        TRANSFER -> "Traslado"
        BANK_FEE -> "Comisión del banco"
        COUNT_ADJUSTMENT -> "Arqueo"
        DRAWER_PICKUP -> "Retiro de caja recibido"
        OTHER_IN -> "Otro ingreso"
        OTHER_OUT -> "Otro egreso"
        CARD_SALES -> "Ventas con tarjeta"
        POS_COMMISSION -> "Comisión POS"
        POS_RENT -> "Renta POS"
        TRANSFER_SALES -> "Transferencias de clientes"
        BANK_DEPOSIT -> "Depósito de caja"
        PURCHASE_PAYMENT -> "Pago a proveedor"
        EXPENSE_PAYMENT -> "Gasto pagado"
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

/** Id fijo del retiro recibido de un turno: confirmarlo dos veces no lo cuenta dos veces. */
fun drawerPickupMovementId(sessionId: String): String = "retiro_$sessionId"

/** Retiro del cierre de una caja que todavía no llega a la caja general ("en camino"). */
data class PendingPickup(
    val sessionId: String,
    val branchName: String,
    val registerName: String,
    val amount: Double,
    val closedAt: Long,
    val closedByName: String
) {
    val label: String get() = listOf(branchName, registerName).filter { it.isNotBlank() }.joinToString(" · ")
}

/**
 * Retiros al cerrar caja que nadie ha recibido todavía.
 *
 * Solo los que fueron retiro (no depósito al banco: ese tiene su boleta) y desde [since]: lo
 * anterior ya estaba en el saldo de apertura de la caja general.
 */
fun pendingPickups(
    sessions: List<CashSession>,
    receivedSessionIds: Set<String>,
    since: Long,
    /** Los cierres del dueño entran solos a la caja general: no quedan "en camino". */
    ownerUserIds: Set<String> = emptySet()
): List<PendingPickup> = sessions
    .asSequence()
    .filter { it.status == CashSessionStatus.CLOSED }
    .filter { it.closingWithdrawal > 0.009 && it.closingBankDepositId.isEmpty() }
    .filter { (it.closedAt ?: 0L) >= since }
    .filter { it.id !in receivedSessionIds }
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
    .sortedBy { it.closedAt }
    .toList()

/** Movimientos que cambian la ganancia del mes. Los demás solo mueven dinero de lugar. */
fun TreasuryMovement.affectsProfit(): Boolean = when (type) {
    TreasuryMovementType.OWNER_SALARY,
    TreasuryMovementType.BANK_FEE,
    TreasuryMovementType.POS_COMMISSION,
    TreasuryMovementType.POS_RENT,
    TreasuryMovementType.COUNT_ADJUSTMENT -> true
    else -> false
}
