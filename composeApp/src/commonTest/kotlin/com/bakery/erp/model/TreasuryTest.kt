package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TreasuryTest {

    private val caja = MoneyAccount(id = "caja", name = "Caja general", openingBalance = 10_000.0, openingDate = 1_000L)

    private fun mov(account: String, amount: Double, date: Long, type: String = TreasuryMovementType.OTHER_IN) =
        TreasuryMovement(id = "m$date$amount", accountId = account, amount = amount, date = date, type = type)

    @Test
    fun balanceIsOpeningPlusMovementsSinceOpening() {
        val movements = listOf(
            mov("caja", 500.0, 2_000L),
            mov("caja", -1_200.0, 3_000L, TreasuryMovementType.OWNER_SALARY),
            mov("caja", 999.0, 500L),        // antes de abrir: ya estaba en el saldo de apertura
            mov("bac", 7_000.0, 2_000L)       // otra cuenta
        )
        assertEquals(9_300.0, accountBalance(caja, movements))
    }

    @Test
    fun transferMovesMoneyWithoutChangingTheTotal() {
        val bac = MoneyAccount(id = "bac", openingBalance = 2_000.0, openingDate = 1_000L)
        val movements = listOf(
            mov("bac", -1_000.0, 2_000L, TreasuryMovementType.TRANSFER),
            mov("caja", 1_000.0, 2_000L, TreasuryMovementType.TRANSFER)
        )
        assertEquals(11_000.0, accountBalance(caja, movements))
        assertEquals(1_000.0, accountBalance(bac, movements))
    }

    private fun session(id: String, withdrawal: Double, closedAt: Long, bankDepositId: String = "", status: String = CashSessionStatus.CLOSED) =
        CashSession(
            id = id, branchName = "Pacajá", registerName = "Caja 1", status = status,
            closedAt = closedAt, closingWithdrawal = withdrawal, closingBankDepositId = bankDepositId
        )

    @Test
    fun pendingPickupsAreClosingWithdrawalsNotYetReceived() {
        val sessions = listOf(
            session("a", 1_500.0, 2_000L),
            session("b", 800.0, 2_500L, bankDepositId = "dep1"),   // fue al banco: tiene su boleta
            session("c", 0.0, 2_600L),                              // no retiró nada
            session("d", 600.0, 500L),                              // antes de abrir la caja general
            session("e", 900.0, 3_000L),                            // ya recibido
            session("f", 700.0, 0L, status = CashSessionStatus.OPEN)
        )
        val pending = pendingPickups(sessions, receivedSessionIds = setOf("e"), since = 1_000L)
        assertEquals(listOf("a"), pending.map { it.sessionId })
        assertEquals(1_500.0, pending.single().amount)
        assertEquals("Pacajá · Caja 1", pending.single().label)
    }

    @Test
    fun onlySalaryFeesAndCountsChangeProfit() {
        assertTrue(mov("caja", -1.0, 2_000L, TreasuryMovementType.OWNER_SALARY).affectsProfit())
        assertTrue(!mov("caja", -1.0, 2_000L, TreasuryMovementType.OWNER_DRAW).affectsProfit())
        assertTrue(!mov("caja", 1.0, 2_000L, TreasuryMovementType.DRAWER_PICKUP).affectsProfit())
    }
}
