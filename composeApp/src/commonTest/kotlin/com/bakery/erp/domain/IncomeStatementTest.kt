package com.bakery.erp.domain

import com.bakery.erp.model.Branch
import com.bakery.erp.model.CostCenter
import com.bakery.erp.model.Employee
import com.bakery.erp.model.Expense
import com.bakery.erp.model.ExpenseCategory
import com.bakery.erp.model.FixedBudgetItem
import com.bakery.erp.model.Purchase
import com.bakery.erp.model.PurchaseLine
import com.bakery.erp.model.PurchaseLineKind
import com.bakery.erp.model.PurchaseStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IncomeStatementTest {

    private val delivery = DeliveryMonthCost(expenses = 0.0, payroll = 0.0, payrollPeople = 0, stores = emptyList())
    private val purchases = listOf(
        Purchase(id = "p", branchId = "pac", status = PurchaseStatus.PAID) to listOf(
            PurchaseLine(id = "1", lineKind = PurchaseLineKind.INGREDIENT, quantityReceived = 1.0, unitCost = 20_000.0),
            PurchaseLine(id = "2", lineKind = PurchaseLineKind.RESALE_PRODUCT, quantityReceived = 1.0, unitCost = 5_000.0),
            PurchaseLine(id = "3", lineKind = PurchaseLineKind.SUPPLY, quantityReceived = 1.0, unitCost = 700.0)
        )
    )
    private val expenses = listOf(
        Expense(id = "fijo_renta_2026-11", amount = 6_000.0, category = ExpenseCategory.ALQUILER, branchId = "pac", period = "2026-11"),
        Expense(id = "sueldo_dueno_2026-11", amount = 8_000.0, category = ExpenseCategory.PLANILLA, costCenter = CostCenter.GENERAL),
        Expense(id = "pos_comision_pac_2026-11", amount = 1_120.0, category = ExpenseCategory.SERVICIOS, branchId = "pac"),
        Expense(id = "cloro", amount = 700.0, category = ExpenseCategory.LIMPIEZA, branchId = "pac", sourcePurchaseId = "p")
    )
    private val employees = listOf(Employee(id = "e", branchId = "pac", baseSalary = 10_000.0, active = true))

    @Test
    fun profitMatchesTheCompanyCheckOfBranchResults() {
        val st = incomeStatement(80_000.0, purchases, expenses, employees, emptyList(), delivery, "2026-11")
        val check = branchResults(
            branches = listOf(Branch(id = "pac", name = "Pacajá", active = true)),
            salesByBranch = mapOf("pac" to 80_000.0), notes = emptyList(), purchases = purchases,
            expenses = expenses, employees = employees, payrollRecords = emptyList(), delivery = delivery
        ).companyCheck
        assertEquals(check, st.profit, 0.01)
        assertEquals(80_000.0 - 25_000.0 - 10_000.0 - 6_000.0 - 8_000.0 - 1_120.0 - 700.0, st.profit, 0.01)
    }

    @Test
    fun breakEvenUsesFixedCostsOverContributionRatio() {
        val st = incomeStatement(80_000.0, purchases, expenses, employees, emptyList(), delivery, "2026-11",
            fixedItems = listOf(FixedBudgetItem(id = "luz", amount = 1_000.0)))   // sin anotar todavía
        // Variables: 25 000 + 1 120 + 700 = 26 820 → quedan 53 180 de 80 000.
        assertEquals(26_820.0, st.variableCosts, 0.01)
        // Fijos: planilla 10 000 + renta 6 000 + dueño 8 000 + luz pendiente 1 000.
        assertEquals(25_000.0, st.fixedCosts, 0.01)
        assertEquals(25_000.0 / (53_180.0 / 80_000.0), st.breakEven!!, 0.01)
        // La luz sin anotar no baja la ganancia.
        assertEquals(1_000.0, st.fixedNotYetPosted, 0.01)
    }

    @Test
    fun paceTellsHowFarAheadOrBehind() {
        val p = BreakEvenPace(daysElapsed = 10, daysInMonth = 30, breakEven = 60_000.0, sales = 15_000.0)
        assertEquals(20_000.0, p.neededToDate, 0.01)
        assertEquals(-5_000.0, p.ahead, 0.01)
        assertEquals(2_250.0, p.neededPerRemainingDay!!, 0.01)
        assertNull(incomeStatement(0.0, emptyList(), emptyList(), emptyList(), emptyList(), delivery, "2026-11").breakEven)
    }
}
