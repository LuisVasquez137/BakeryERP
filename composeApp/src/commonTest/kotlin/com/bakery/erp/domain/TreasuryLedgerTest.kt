package com.bakery.erp.domain

import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.BankDeposit
import com.bakery.erp.model.BankDepositStatus
import com.bakery.erp.model.CashSession
import com.bakery.erp.model.CashSessionStatus
import com.bakery.erp.model.CostCenter
import com.bakery.erp.model.Expense
import com.bakery.erp.model.ExpensePaidFrom
import com.bakery.erp.model.PosTerminal
import com.bakery.erp.model.PosTerminalRate
import com.bakery.erp.model.Purchase
import com.bakery.erp.model.PurchasePayment
import com.bakery.erp.model.TREASURY_CASH_GENERAL
import com.bakery.erp.model.TreasuryMovementType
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
        terminals: List<PosTerminal> = listOf(terminal)
    ) = TreasurySources(
        cashAccountId = "caja", bankAccounts = banks, terminals = terminals, sessions = sessions,
        ownerUserIds = setOf("dueno", "esposa"), deposits = deposits, purchases = purchases,
        payments = payments, expenses = expenses, since = since, now = now, timeZone = tz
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
        val commission = fees.single { it.name == "Comisión POS" }
        assertEquals(35.0 + 60.0, commission.amount)
        assertEquals(CostCenter.STORE, commission.costCenter)
        assertEquals("pac", commission.branchId)
        // La renta de noviembre se toma con la tarifa del 1 de noviembre: 0.
        assertTrue(fees.none { it.name.startsWith("Renta") })
    }
}
