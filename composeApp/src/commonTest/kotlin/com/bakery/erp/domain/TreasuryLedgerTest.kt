package com.bakery.erp.domain

import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.BankDeposit
import com.bakery.erp.model.BankDepositStatus
import com.bakery.erp.model.CashMovement
import com.bakery.erp.model.CashMovementType
import com.bakery.erp.model.CashSession
import com.bakery.erp.model.CashSessionStatus
import com.bakery.erp.model.CostCenter
import com.bakery.erp.model.Expense
import com.bakery.erp.model.ExpensePaidFrom
import com.bakery.erp.model.PosTerminal
import com.bakery.erp.model.PosTerminalRate
import com.bakery.erp.model.Purchase
import com.bakery.erp.model.PurchasePayment
import com.bakery.erp.model.Sale
import com.bakery.erp.model.SalePaymentMethod
import com.bakery.erp.model.SaleStatus
import com.bakery.erp.model.TREASURY_CASH_GENERAL
import com.bakery.erp.model.TreasuryMovementType
import com.bakery.erp.model.drawerGeneralCash
import com.bakery.erp.model.pendingPickups
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TreasuryLedgerTest {

    private val tz = TimeZone.UTC
    private fun day(d: Int, month: Int = 11) = LocalDate(2026, month, d).atStartOfDayIn(tz).toEpochMilliseconds()
    private val since = day(2)
    private val now = day(20)

    private val bac = BankAccount(id = "bac", bankName = "BAC", accountNumber = "901", receivesTransfers = true)
    private val zigi = BankAccount(id = "bi", bankName = "BI", accountNumber = "77")
    private val terminal = PosTerminal(id = "t1", name = "POS BAC Pacajá", branchId = "pac", bankAccountId = "bac")
        .withRates(listOf(PosTerminalRate(0L, 3.5, 0.0), PosTerminalRate(day(10), 3.0, 150.0)))

    private fun sources(
        sessions: List<CashSession> = emptyList(),
        deposits: List<BankDeposit> = emptyList(),
        purchases: List<Purchase> = emptyList(),
        payments: Map<String, List<PurchasePayment>> = emptyMap(),
        expenses: List<Expense> = emptyList(),
        banks: List<BankAccount> = listOf(bac, zigi),
        terminals: List<PosTerminal> = listOf(terminal),
        transferSales: List<Sale> = emptyList(),
        drawerFlows: List<com.bakery.erp.model.DrawerGeneralCash> = emptyList()
    ) = TreasurySources(
        cashAccountId = "caja", bankAccounts = banks, terminals = terminals, sessions = sessions,
        ownerUserIds = setOf("dueno", "esposa"), deposits = deposits, purchases = purchases,
        payments = payments, expenses = expenses, since = since, now = now, timeZone = tz,
        transferSales = transferSales, drawerFlows = drawerFlows
    )

    private fun session(
        id: String, closedAt: Long, withdrawal: Double = 0.0, card: Double = 0.0, transfer: Double = 0.0,
        closedBy: String = "dueno", branch: String = "pac", bankDepositId: String = ""
    ) = CashSession(
        id = id, branchId = branch, branchName = "Pacajá", registerId = "r1", registerName = "Caja 1",
        status = CashSessionStatus.CLOSED, openedAt = closedAt - 3_600_000, closedAt = closedAt,
        closingWithdrawal = withdrawal, closingBankDepositId = bankDepositId, closedByUserId = closedBy,
        totalCardSales = card, totalTransferSales = transfer
    )

    @Test
    fun ownerCloseGoesStraightToCashGeneralOthersStayPending() {
        val sessions = listOf(
            session("a", day(3), withdrawal = 1_500.0),
            session("b", day(3), withdrawal = 900.0, closedBy = "encargada"),
            session("c", day(4), withdrawal = 700.0, bankDepositId = "dep")
        )
        val ledger = treasuryLedger(sources(sessions = sessions))
        val pickups = ledger.movements.filter { it.type == TreasuryMovementType.DRAWER_PICKUP }
        assertEquals(listOf("caja" to 1_500.0), pickups.map { it.accountId to it.amount })
        assertEquals(listOf("b"), pendingPickups(sessions, emptySet(), since, setOf("dueno", "esposa")).map { it.sessionId })
    }

    @Test
    fun cardSalesEnterTheTerminalAccountMinusTheRateOfThatDay() {
        val ledger = treasuryLedger(sources(sessions = listOf(
            session("antes", day(5), card = 1_000.0),
            session("despues", day(12), card = 1_000.0)
        )))
        fun sum(type: String) = ledger.movements.filter { it.type == type }.sumOf { it.amount }
        assertEquals(2_000.0, sum(TreasuryMovementType.CARD_SALES))
        assertEquals(-(35.0 + 30.0), sum(TreasuryMovementType.POS_COMMISSION))
        assertTrue(ledger.movements.filter { it.type == TreasuryMovementType.CARD_SALES }.all { it.accountId == "bac" })
    }

    @Test
    fun cardSalesWithoutTerminalAreAGap() {
        val ledger = treasuryLedger(sources(sessions = listOf(session("x", day(5), card = 400.0, branch = "bombero"))))
        assertTrue(ledger.movements.none { it.type == TreasuryMovementType.CARD_SALES })
        assertEquals(400.0, ledger.gaps.single { it.title.contains("tarjeta") }.amount)
    }

    @Test
    fun transfersGoToTheOnlyReceivingAccountOrBecomeAGap() {
        val s = listOf(session("x", day(5), transfer = 250.0))
        val one = treasuryLedger(sources(sessions = s))
        assertEquals("bac", one.movements.single { it.type == TreasuryMovementType.TRANSFER_SALES }.accountId)
        val two = treasuryLedger(sources(sessions = s, banks = listOf(bac, zigi.copy(receivesTransfers = true))))
        assertTrue(two.movements.none { it.type == TreasuryMovementType.TRANSFER_SALES })
        assertEquals(250.0, two.gaps.single { it.title.contains("Transferencias") }.amount)
    }

    @Test
    fun depositCountsWhenTheSlipIsAttachedWithTheSlipAmount() {
        val deposits = listOf(
            BankDeposit(id = "d1", bankAccountId = "bi", amount = 1_000.0, slipAmount = 990.0,
                status = BankDepositStatus.SLIP_ATTACHED, createdAt = day(4)),
            BankDeposit(id = "d2", bankAccountId = "bi", amount = 500.0, status = BankDepositStatus.PENDING, createdAt = day(5))
        )
        val ledger = treasuryLedger(sources(deposits = deposits))
        assertEquals(990.0, ledger.movements.single { it.type == TreasuryMovementType.BANK_DEPOSIT }.amount)
        assertEquals(500.0, ledger.gaps.single { it.title == "En camino al banco" }.amount)
    }

    @Test
    fun purchasesPaidUpfrontAndPaymentsLeaveTheirAccount() {
        val paidAtOnce = Purchase(id = "p1", supplierName = "Molinos", date = day(3), totalAmount = 800.0,
            paidAmount = 800.0, paidFrom = ExpensePaidFrom.GENERAL, paidFromAccountId = TREASURY_CASH_GENERAL)
        val onCredit = Purchase(id = "p2", supplierName = "Lácteos", date = day(1), totalAmount = 600.0,
            paidAmount = 600.0, lastPaymentAt = day(6))
        val fromDrawer = Purchase(id = "p3", date = day(3), totalAmount = 50.0, paidAmount = 50.0,
            paidFrom = ExpensePaidFrom.CASH_DRAWER, paidFromAccountId = "bac")
        val ledger = treasuryLedger(sources(
            purchases = listOf(paidAtOnce, onCredit, fromDrawer),
            payments = mapOf("p2" to listOf(
                PurchasePayment(id = "x", amount = 200.0, date = day(1), accountId = "bac"),   // antes de abrir
                PurchasePayment(id = "y", amount = 400.0, date = day(6), accountId = "bac")
            ))
        ))
        val pays = ledger.movements.filter { it.type == TreasuryMovementType.PURCHASE_PAYMENT }
        assertEquals(setOf("caja" to -800.0, "bac" to -400.0), pays.map { it.accountId to it.amount }.toSet())
    }

    @Test
    fun manualGeneralExpensesWithAccountLeaveIt() {
        val ledger = treasuryLedger(sources(expenses = listOf(
            Expense(id = "luz", name = "Luz", amount = 300.0, paidFrom = ExpensePaidFrom.GENERAL,
                paidFromAccountId = "bac", createdAt = day(7)),
            Expense(id = "sueldo", name = "Sueldo del dueño", amount = 8_000.0, paidFrom = ExpensePaidFrom.GENERAL, createdAt = day(7)),
            Expense(id = "compra", name = "Cloro", amount = 20.0, paidFrom = ExpensePaidFrom.GENERAL,
                paidFromAccountId = "bac", sourcePurchaseId = "p9", createdAt = day(7))
        )))
        assertEquals(listOf(-300.0), ledger.movements.filter { it.type == TreasuryMovementType.EXPENSE_PAYMENT }.map { it.amount })
    }

    @Test
    fun terminalRentIsChargedOncePerMonthWithTheRateOfThatMonth() {
        val ledger = treasuryLedger(sources().copy(now = day(5, 12)))
        val rents = ledger.movements.filter { it.type == TreasuryMovementType.POS_RENT }
        // Noviembre aún sin renta (la tarifa con renta empieza el 10), diciembre sí.
        assertEquals(listOf(-150.0), rents.map { it.amount })
    }

    @Test
    fun posFeesBecomeStoreExpensesOfTheMonth() {
        val sessions = listOf(session("a", day(5), card = 1_000.0), session("b", day(12), card = 2_000.0))
        val fees = posFeeExpenses(sessions, listOf(terminal), "2026-11", day(1), day(1, 12))
        val commission = fees.single { it.name.startsWith("Comisión POS") }
        // 35 + IVA 4.20 y 60 + IVA 7.20.
        assertEquals(35.0 + 4.2 + 60.0 + 7.2, commission.amount, 0.001)
        assertEquals(CostCenter.STORE, commission.costCenter)
        assertEquals("pac", commission.branchId)
        // La renta de noviembre se toma con la tarifa del 1 de noviembre: 0.
        assertTrue(fees.none { it.name.startsWith("Renta") })
    }

    @Test
    fun transfersGoToTheAccountTheCashierChose() {
        val banks = listOf(bac, zigi.copy(receivesTransfers = true))
        val sales = listOf(
            Sale(id = "s1", sessionId = "x", total = 100.0, paymentMethod = SalePaymentMethod.TRANSFER, transferAccountId = "bi"),
            Sale(id = "s2", sessionId = "x", total = 80.0, paymentMethod = SalePaymentMethod.MIXED, transferAccountId = "bac",
                paymentBreakdown = mapOf(SalePaymentMethod.CASH to 30.0, SalePaymentMethod.TRANSFER to 50.0)),
            // Anulada: la caja ya la restó, no cuenta.
            Sale(id = "s3", sessionId = "x", total = 40.0, paymentMethod = SalePaymentMethod.TRANSFER, transferAccountId = "bi",
                status = SaleStatus.VOIDED)
        )
        // 100 + 50 elegidas; 70 de cobros viejos sin cuenta.
        val ledger = treasuryLedger(sources(sessions = listOf(session("x", day(5), transfer = 220.0)), banks = banks,
            transferSales = sales))
        val byAccount = ledger.movements.filter { it.type == TreasuryMovementType.TRANSFER_SALES }
            .associate { it.accountId to it.amount }
        assertEquals(mapOf("bi" to 100.0, "bac" to 50.0), byAccount)
        assertEquals(70.0, ledger.gaps.single { it.title.contains("Transferencias") }.amount)
    }

    @Test
    fun midShiftFundAndPickupsMoveCashGeneral() {
        val ses = session("x", day(5)).copy(status = CashSessionStatus.OPEN, closedAt = null)
        fun mov(id: String, type: String, amount: Double, by: String = "encargada", reason: String = "", source: String = "") =
            CashMovement(id = id, sessionId = "x", type = type, amount = amount, createdAt = day(5),
                createdByUserId = by, createdByUserName = by, reason = reason, sourceMovementId = source)
        val movements = listOf(
            mov("f1", CashMovementType.FUND_ADDITION, 300.0),
            mov("w1", CashMovementType.WITHDRAWAL, 1_000.0, by = "dueno"),
            mov("w2", CashMovementType.WITHDRAWAL, 500.0),
            // Se corrigió el retiro de la encargada a 450.
            mov("c1", CashMovementType.DEPOSIT, 50.0, reason = "Corrección: Entregado a Fernando", source = "w2"),
            // Adelanto a un colaborador: tiene su propio camino.
            mov("a1", CashMovementType.WITHDRAWAL, 80.0).copy(sourceCreditMovementId = "cr")
        )
        val flows = drawerGeneralCash(ses, movements)
        assertEquals(setOf("f1" to -300.0, "w1" to 1_000.0, "w2" to 450.0), flows.map { it.movement.id to it.amount }.toSet())

        val ledger = treasuryLedger(sources(drawerFlows = flows))
        val caja = ledger.movements.filter { it.accountId == "caja" }.associate { it.type to it.amount }
        assertEquals(mapOf(TreasuryMovementType.DRAWER_FUND to -300.0, TreasuryMovementType.DRAWER_PICKUP to 1_000.0), caja)

        val pending = pendingPickups(emptyList(), emptySet(), since, setOf("dueno", "esposa"), flows)
        assertEquals(listOf("w2" to 450.0), pending.map { it.key to it.amount })
        assertTrue(pendingPickups(emptyList(), setOf("w2"), since, setOf("dueno"), flows).isEmpty())
    }

    @Test
    fun settlementMatchesTheBankSlip() {
        // Boleta BAC real: ventas Q544.50, comisión Q17.02, IVA Q2.04, retención Q0.00, neto Q525.44.
        val st = com.bakery.erp.model.posSettlement(544.50, PosTerminalRate(percent = 3.125))
        assertEquals(17.02, st.commission, 0.001)
        assertEquals(2.04, st.vat, 0.001)
        assertEquals(0.0, st.retention, 0.001)
        assertEquals(525.44, st.net, 0.001)
    }

    @Test
    fun fixedCostPaidLaterLeavesTheAccountOnThePaymentDay() {
        val rent = Expense(id = "fijo_renta_2026-11", name = "Renta", amount = 3_000.0, period = "2026-11",
            paidFrom = ExpensePaidFrom.GENERAL, paidFromAccountId = "bac", createdAt = day(1), paidAt = day(6))
        val alreadyPaid = rent.copy(id = "fijo_agua_2026-11", paidFromAccountId = "")
        val ledger = treasuryLedger(sources(expenses = listOf(rent, alreadyPaid)))
        val pay = ledger.movements.single { it.type == TreasuryMovementType.EXPENSE_PAYMENT }
        assertEquals(Triple("bac", -3_000.0, day(6)), Triple(pay.accountId, pay.amount, pay.date))
    }

    @Test
    fun paidPayrollLeavesTheChosenAccount() {
        val paid = com.bakery.erp.model.PayrollRecord(id = "planilla_2026-11-Q1_ana", employeeId = "ana", employeeName = "Ana",
            totalNet = 1_850.0, paymentDate = day(15), status = com.bakery.erp.model.PayrollStatus.PAID,
            paidFromAccountId = TREASURY_CASH_GENERAL)
        val fromForm = paid.copy(id = "x", paidFromAccountId = "")     // anotada en la ficha: no mueve dinero
        val draft = paid.copy(id = "y", status = com.bakery.erp.model.PayrollStatus.DRAFT)
        val ledger = treasuryLedger(sources().copy(payroll = listOf(paid, fromForm, draft)))
        val pay = ledger.movements.single { it.type == TreasuryMovementType.PAYROLL_PAYMENT }
        assertEquals("caja" to -1_850.0, pay.accountId to pay.amount)
    }
}
