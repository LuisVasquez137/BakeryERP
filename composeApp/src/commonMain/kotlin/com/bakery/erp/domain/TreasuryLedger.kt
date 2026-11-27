package com.bakery.erp.domain

import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.BankDeposit
import com.bakery.erp.model.BankDepositStatus
import com.bakery.erp.model.CashSession
import com.bakery.erp.model.CashSessionStatus
import com.bakery.erp.model.cardMoneyIn
import com.bakery.erp.model.transferMoneyIn
import com.bakery.erp.model.CostCenter
import com.bakery.erp.model.DrawerGeneralCash
import com.bakery.erp.model.Expense
import com.bakery.erp.model.ExpenseCategory
import com.bakery.erp.model.ExpensePaidFrom
import com.bakery.erp.model.PosTerminal
import com.bakery.erp.model.Purchase
import com.bakery.erp.model.PurchasePayment
import com.bakery.erp.model.Sale
import com.bakery.erp.model.SalePaymentMethod
import com.bakery.erp.model.SaleStatus
import com.bakery.erp.model.effectivePaymentBreakdown
import com.bakery.erp.model.listTitle
import com.bakery.erp.model.TreasuryMovement
import com.bakery.erp.model.TREASURY_CASH_GENERAL
import com.bakery.erp.model.TreasuryMovementType
import com.bakery.erp.model.posSettlement
import com.bakery.erp.model.terminalFor
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import com.bakery.erp.util.pickerDayAsLocalInstant

/**
 * Lo que la tesorería lee de los documentos de siempre. Nada de esto se escribe dos veces: el
 * movimiento se arma al leer, así que corregir o borrar la compra, el depósito o la venta corrige
 * el saldo solo (la misma regla de "las cachés se recalculan sumando la fuente").
 */
data class TreasurySources(
    /** Caja general: a donde caen los cierres del dueño. Null = todavía no se abre. */
    val cashAccountId: String?,
    val bankAccounts: List<BankAccount>,
    val terminals: List<PosTerminal>,
    val sessions: List<CashSession>,
    /** Usuarios OWNER: su retiro al cerrar entra solo a la caja general. */
    val ownerUserIds: Set<String>,
    val deposits: List<BankDeposit>,
    val purchases: List<Purchase>,
    /** Abonos de las compras que tuvieron abonos desde [since]. */
    val payments: Map<String, List<PurchasePayment>>,
    val expenses: List<Expense>,
    val since: Long,
    val now: Long,
    val timeZone: TimeZone,
    /**
     * Cobros con transferencia de las cajas de [sessions]: dicen a qué cuenta llegó cada una
     * ([Sale.transferAccountId]). Lo que la caja sumó y ningún cobro asigna se resuelve como antes.
     */
    val transferSales: List<Sale> = emptyList(),
    /** Retiros y fondos a medio turno entre las gavetas y la caja general (ver [drawerGeneralCash]). */
    val drawerFlows: List<DrawerGeneralCash> = emptyList(),
    /** Planillas pagadas; cuentan las que dicen de qué cuenta salieron. */
    val payroll: List<com.bakery.erp.model.PayrollRecord> = emptyList()
)

/** Dinero que se movió pero no se sabe a qué cuenta: se muestra para que el dueño lo resuelva. */
data class TreasuryGap(val title: String, val detail: String, val amount: Double)

data class TreasuryLedger(val movements: List<TreasuryMovement>, val gaps: List<TreasuryGap>)

/** Id de los movimientos automáticos: no viven en Firestore y no se pueden borrar desde la tesorería. */
const val AUTO_MOVEMENT_PREFIX = "auto_"

val TreasuryMovement.isAutomatic: Boolean get() = id.startsWith(AUTO_MOVEMENT_PREFIX)

fun treasuryLedger(s: TreasurySources): TreasuryLedger {
    val out = mutableListOf<TreasuryMovement>()
    val gaps = mutableListOf<TreasuryGap>()
    val transferAccounts = s.bankAccounts.filter { it.active && it.receivesTransfers }
    val knownBanks = s.bankAccounts.map { it.id }.toSet()
    fun auto(id: String, account: String, amount: Double, date: Long, type: String, label: String, detail: String = "", session: String = "") =
        TreasuryMovement(
            id = "$AUTO_MOVEMENT_PREFIX$id", accountId = account, amount = amount, date = date,
            type = type, sourceLabel = label, description = detail, sourceSessionId = session
        )

    // ── Cajas: retiro del dueño, tarjeta y transferencias ────────────────────
    var unassignedCard = 0.0
    val unassignedCardWhere = mutableSetOf<String>()
    var unassignedTransfer = 0.0
    s.sessions.forEach { ses ->
        val closed = ses.status == CashSessionStatus.CLOSED
        // Una caja abierta cuenta desde ya: lo cobrado con tarjeta hoy ya es del banco.
        val date = if (closed) ses.closedAt ?: ses.openedAt else s.now
        if (date < s.since) return@forEach
        val where = listOf(ses.branchName, ses.registerName).filter { it.isNotBlank() }.joinToString(" · ")

        if (closed && ses.closingWithdrawal > 0.009 && ses.closingBankDepositId.isEmpty() &&
            ses.closedByUserId in s.ownerUserIds && s.cashAccountId != null
        ) {
            out += auto("retiro_${ses.id}", s.cashAccountId, ses.closingWithdrawal, date,
                TreasuryMovementType.DRAWER_PICKUP, where, "Cierre de ${ses.closedByUserName}")
        }

        if (ses.cardMoneyIn > 0.009) {
            val terminal = s.terminals.terminalFor(ses.branchId, ses.registerId)
            if (terminal == null || terminal.bankAccountId.isEmpty()) {
                unassignedCard += ses.cardMoneyIn
                unassignedCardWhere += where
            } else {
                val rate = terminal.rateAt(date)
                out += auto("tarjeta_${ses.id}", terminal.bankAccountId, ses.cardMoneyIn, date,
                    TreasuryMovementType.CARD_SALES, where, terminal.name, ses.id)
                // Lo que dice la boleta del banco: comisión, IVA de la comisión y retención.
                val st = posSettlement(ses.cardMoneyIn, rate)
                if (st.commission > 0.0) out += auto("comision_${ses.id}", terminal.bankAccountId, -st.commission, date,
                    TreasuryMovementType.POS_COMMISSION, where, "${terminal.name} · ${rate.percent} %", ses.id)
                if (st.vat > 0.0) out += auto("comision_iva_${ses.id}", terminal.bankAccountId, -st.vat, date,
                    TreasuryMovementType.POS_COMMISSION_VAT, where, "${terminal.name} · ${rate.vatPercent} % de la comisión", ses.id)
                if (st.retention > 0.0) out += auto("retencion_${ses.id}", terminal.bankAccountId, -st.retention, date,
                    TreasuryMovementType.POS_TAX_RETENTION, where, "${terminal.name} · ${rate.retentionPercent} %", ses.id)
            }
        }

        if (ses.transferMoneyIn > 0.009) {
            // Lo que la cajera eligió al cobrar va a esa cuenta; el total sigue siendo el de la caja
            // (una venta anulada o corregida ya lo ajustó ahí).
            val byAccount = s.transferSales
                .filter { it.sessionId == ses.id && it.status == SaleStatus.COMPLETED && it.transferAccountId in knownBanks }
                .groupBy { it.transferAccountId }
                .mapValues { (_, sales) -> sales.sumOf { it.effectivePaymentBreakdown[SalePaymentMethod.TRANSFER] ?: 0.0 } }
                .filterValues { it > 0.009 }
            var remaining = ses.transferMoneyIn
            byAccount.entries.sortedBy { it.key }.forEach { (account, amount) ->
                val part = minOf(amount, remaining)
                if (part > 0.009) out += auto("transferencia_${ses.id}_$account", account, part, date,
                    TreasuryMovementType.TRANSFER_SALES, where)
                remaining -= part
            }
            if (remaining > 0.009) {
                val only = transferAccounts.singleOrNull()
                if (only == null) unassignedTransfer += remaining
                else out += auto("transferencia_${ses.id}", only.id, remaining, date,
                    TreasuryMovementType.TRANSFER_SALES, where)
            }
        }
    }
    // ── A medio turno: fondo que bajó a una gaveta y retiros que hizo el dueño ──
    // Los retiros de otra persona quedan "en camino" hasta el Recibí (ver pendingPickups).
    if (s.cashAccountId != null) s.drawerFlows.forEach { f ->
        val m = f.movement
        if (m.createdAt < s.since) return@forEach
        val where = listOf(f.session.branchName, f.session.registerName).filter { it.isNotBlank() }.joinToString(" · ")
        when {
            f.amount < 0 -> out += auto("fondo_${m.id}", s.cashAccountId, f.amount, m.createdAt,
                TreasuryMovementType.DRAWER_FUND, where, m.reason)
            m.createdByUserId in s.ownerUserIds -> out += auto("retiro_mov_${m.id}", s.cashAccountId, f.amount,
                m.createdAt, TreasuryMovementType.DRAWER_PICKUP, where, "Retiro de ${m.createdByUserName}")
        }
    }

    if (unassignedCard > 0.009) gaps += TreasuryGap(
        "Ventas con tarjeta sin terminal POS",
        "Agrega la terminal de ${unassignedCardWhere.sorted().joinToString(", ")} en Cuentas bancarias.",
        unassignedCard
    )
    if (unassignedTransfer > 0.009) gaps += TreasuryGap(
        "Transferencias de clientes sin cuenta",
        if (transferAccounts.isEmpty()) "Marca en Cuentas bancarias cuál cuenta recibe transferencias."
        else "Cobros en los que no se eligió la cuenta (anteriores a la pregunta en caja, o corregidos " +
            "después a transferencia). Pásalos a su cuenta con un traslado.",
        unassignedTransfer
    )

    // ── Renta de las terminales: una vez al mes, desde que se abrió la tesorería ──
    s.terminals.filter { it.active && it.bankAccountId.isNotEmpty() }.forEach { t ->
        monthStarts(s.since, s.now, s.timeZone).forEach { (period, start) ->
            val rent = t.rateAt(start).monthlyRent
            if (rent > 0.0) out += auto("renta_${t.id}_$period", t.bankAccountId, -rent, maxOf(start, s.since),
                TreasuryMovementType.POS_RENT, t.name, "Renta de $period")
        }
    }

    // ── Depósitos al banco desde las cajas ──────────────────────────────────
    var depositsWithoutAccount = 0.0
    s.deposits.filter { it.createdAt >= s.since && it.status == BankDepositStatus.SLIP_ATTACHED }.forEach { d ->
        val amount = if (d.slipAmount > 0.0) d.slipAmount else d.amount
        if (d.bankAccountId.isEmpty()) depositsWithoutAccount += amount
        else out += auto("deposito_${d.id}", d.bankAccountId, amount, d.createdAt,
            TreasuryMovementType.BANK_DEPOSIT, listOf(d.branchName, d.registerName).filter { it.isNotBlank() }.joinToString(" · "),
            d.slipNumber.takeIf { it.isNotBlank() }?.let { "Boleta $it" }.orEmpty())
    }
    if (depositsWithoutAccount > 0.009) gaps += TreasuryGap(
        "Depósitos sin cuenta", "Se hicieron antes de elegir la cuenta al depositar.", depositsWithoutAccount
    )
    val pendingDeposits = s.deposits.filter { it.createdAt >= s.since && it.status == BankDepositStatus.PENDING }
    if (pendingDeposits.isNotEmpty()) gaps += TreasuryGap(
        "En camino al banco",
        "${pendingDeposits.size} depósito(s) sin boleta todavía. Entran a la cuenta al adjuntarla.",
        pendingDeposits.sumOf { it.amount }
    )

    // "Caja general" se guarda con un id fijo (quien paga no siempre puede leer la tesorería).
    fun account(id: String): String? = when {
        id.isEmpty() -> null
        id == TREASURY_CASH_GENERAL -> s.cashAccountId
        else -> id
    }

    // ── Compras: pagadas al registrarlas y abonos ────────────────────────────
    // Compras y abonos con fecha del picker vieja (medianoche UTC = 6 p. m. del día anterior en
    // Guatemala) se leen al mediodía de su día: el gas del 3 de noviembre salía el 2.
    s.purchases.map { it.copy(date = pickerDayAsLocalInstant(it.date, s.timeZone)) }.forEach { p ->
        if (p.paidFrom == ExpensePaidFrom.CASH_DRAWER) return@forEach
        val payments = s.payments[p.id].orEmpty().map { it.copy(date = pickerDayAsLocalInstant(it.date, s.timeZone)) }
        val paidFrom = account(p.paidFromAccountId)
        if (paidFrom != null && p.date >= s.since) {
            // Lo pagado al registrarla = lo pagado menos los abonos que vinieron después.
            val upfront = p.paidAmount - payments.sumOf { it.amount }
            if (upfront > 0.009) out += auto("compra_${p.id}", paidFrom, -upfront, p.date,
                TreasuryMovementType.PURCHASE_PAYMENT, p.paymentPayee(),
                p.paymentDetail())
        }
        payments.filter { it.date >= s.since }.forEach { pay ->
            val from = account(pay.accountId) ?: return@forEach
            out += auto("abono_${p.id}_${pay.id}", from, -pay.amount, pay.date,
                TreasuryMovementType.PURCHASE_PAYMENT, p.paymentPayee(),
                p.paymentDetail(pay.reference))
        }
    }

    // ── Planilla: el neto sale de la cuenta que se eligió al pagar ──────────
    s.payroll.filter {
        it.status == com.bakery.erp.model.PayrollStatus.PAID && it.paymentDate >= s.since && it.totalNet > 0.0
    }.forEach { r ->
        val from = account(r.paidFromAccountId) ?: return@forEach
        out += auto("planilla_${r.employeeId}_${r.id}", from, -r.totalNet, r.paymentDate,
            TreasuryMovementType.PAYROLL_PAYMENT, r.employeeName, listOf(r.notes, r.paymentMethod).filter { it.isNotBlank() }.joinToString(" · "))
    }

    // ── Gastos anotados a mano desde la caja general, y costos fijos pagados ──
    // Un costo fijo se anota el 1 y se paga después: cuenta el día que se pagó ([Expense.paidAt]).
    s.expenses.filter {
        it.sourcePurchaseId.isEmpty() && it.paidFrom == ExpensePaidFrom.GENERAL &&
            (it.paidAt.takeIf { p -> p > 0L } ?: it.createdAt) >= s.since
    }.forEach { e ->
        val from = account(e.paidFromAccountId) ?: return@forEach
        out += auto("gasto_${e.id}", from, -e.amount, e.paidAt.takeIf { it > 0L } ?: e.createdAt,
            TreasuryMovementType.EXPENSE_PAYMENT, e.name)
    }

    return TreasuryLedger(out, gaps)
}

/**
 * A quién se le pagó, para el renglón de la tesorería: el proveedor; en una compra rápida (no
 * tiene), lo que trajo. Antes decía "Compra" y no se sabía qué se pagó sin abrirla.
 */
internal fun Purchase.paymentPayee(): String = listTitle()

/** Sucursal que recibió la compra, número de factura y referencia del abono. */
internal fun Purchase.paymentDetail(reference: String = ""): String =
    listOfNotNull(
        branchName.takeIf { it.isNotBlank() },
        invoiceNumber?.takeIf { it.isNotBlank() }?.let { "Factura $it" },
        reference.takeIf { it.isNotBlank() }
    ).joinToString(" · ")

/**
 * Comisión y renta del POS de un mes, como gastos de la tienda que cobró. Así "Por sucursal" las
 * resta de la tienda: una tienda que cobra mucho con tarjeta paga más comisión, y sin esto se veía
 * mejor de lo que está. Se arman al leer (no se guardan), igual que en la tesorería.
 *
 * Los turnos cuentan en el mes en que se abrieron, como las ventas del reporte.
 */
fun posFeeExpenses(
    sessions: List<CashSession>,
    terminals: List<PosTerminal>,
    period: String,
    monthStart: Long,
    monthEnd: Long
): List<Expense> {
    val fees = HashMap<Pair<String, String>, Double>()   // (sucursal, nombre de sucursal) → comisión
    sessions.filter { it.openedAt in monthStart until monthEnd && it.cardMoneyIn > 0.009 }.forEach { ses ->
        val t = terminals.terminalFor(ses.branchId, ses.registerId) ?: return@forEach
        // Comisión con su IVA: para un pequeño contribuyente los dos son costo. La retención no
        // (es impuesto adelantado).
        val st = posSettlement(ses.cardMoneyIn, t.rateAt(ses.closedAt ?: ses.openedAt))
        val fee = st.commission + st.vat
        val key = ses.branchId to ses.branchName
        fees[key] = (fees[key] ?: 0.0) + fee
    }
    val out = fees.filterValues { it > 0.0 }.map { (k, fee) ->
        Expense(
            id = "pos_comision_${k.first}_$period", branchId = k.first, branchName = k.second,
            name = "Comisión POS (con IVA)", category = ExpenseCategory.SERVICIOS, amount = fee, period = period,
            costCenter = CostCenter.STORE
        )
    }.toMutableList()
    terminals.filter { it.active && it.createdAt < monthEnd }.forEach { t ->
        val rent = t.rateAt(monthStart).monthlyRent
        if (rent > 0.0) out += Expense(
            id = "pos_renta_${t.id}_$period", branchId = t.branchId, branchName = t.branchName,
            name = "Renta POS · ${t.name}", category = ExpenseCategory.SERVICIOS, amount = rent, period = period,
            costCenter = CostCenter.STORE
        )
    }
    return out
}

/** El primer instante de cada mes entre [from] y [to], con su "YYYY-MM". */
internal fun monthStarts(from: Long, to: Long, tz: TimeZone): List<Pair<String, Long>> {
    if (to < from) return emptyList()
    val first = Instant.fromEpochMilliseconds(from).toLocalDateTime(tz).date
    val last = Instant.fromEpochMilliseconds(to).toLocalDateTime(tz).date
    var m = LocalDate(first.year, first.month, 1)
    val result = mutableListOf<Pair<String, Long>>()
    while (m <= last) {
        result += "${m.year}-${m.monthNumber.toString().padStart(2, '0')}" to m.atStartOfDayIn(tz).toEpochMilliseconds()
        m = m.plus(DatePeriod(months = 1))
    }
    return result
}
