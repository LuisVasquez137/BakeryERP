package com.bakery.erp.domain

import com.bakery.erp.model.CostCenter
import com.bakery.erp.model.Employee
import com.bakery.erp.model.Expense
import com.bakery.erp.model.FixedBudgetItem
import com.bakery.erp.model.PayrollRecord
import com.bakery.erp.model.Purchase
import com.bakery.erp.model.PurchaseLine
import com.bakery.erp.model.PurchaseLineKind
import com.bakery.erp.model.fixedExpenseId
import com.bakery.erp.model.lineTotal

/**
 * Un renglón de gastos del estado de resultados. [fixed] = se paga igual venda o no venda (renta,
 * planilla, sueldo del dueño); los variables crecen con la venta (comisión de tarjeta, insumos).
 */
data class IncomeLine(val label: String, val amount: Double, val fixed: Boolean)

/**
 * Estado de resultados de la empresa en un mes, con LOS MISMOS números que "Por sucursal"
 * ([BranchResultsMonth.companyCheck]): ventas − materia prima y reventa compradas − gastos −
 * planilla − reparto. Así los dos reportes nunca dicen cosas distintas.
 *
 * Lo comprado de inventario se cuenta en el mes en que se compró (no hay conteo de bodega
 * valorizado al inicio y al fin de mes): un mes en que se llenó la bodega se ve peor y el
 * siguiente mejor. Ver `arquitectura/propuesta-tesoreria-y-ganancia-real.md`.
 */
data class IncomeStatement(
    val sales: Double,
    /** Insumos comprados en el mes (harina, azúcar, huevo...). */
    val rawMaterial: Double,
    /** Productos de reventa comprados en el mes. */
    val resale: Double,
    val expenses: List<IncomeLine>,
    /**
     * Costos fijos que todavía no están en el mes: los del presupuesto sin anotar y el sueldo del
     * dueño sin pagar. No entran a la ganancia (no han pasado) pero sí al punto de equilibrio:
     * a fin de mes van a estar.
     */
    val fixedNotYetPosted: Double
) {
    val costOfSales: Double get() = rawMaterial + resale
    val grossProfit: Double get() = sales - costOfSales
    val grossMarginPct: Double get() = if (sales > 0) grossProfit / sales * 100 else 0.0
    val totalExpenses: Double get() = expenses.sumOf { it.amount }
    val profit: Double get() = grossProfit - totalExpenses
    val profitPct: Double get() = if (sales > 0) profit / sales * 100 else 0.0

    val variableCosts: Double get() = costOfSales + expenses.filter { !it.fixed }.sumOf { it.amount }
    val fixedCosts: Double get() = expenses.filter { it.fixed }.sumOf { it.amount } + fixedNotYetPosted

    /** De cada quetzal vendido, cuánto queda para pagar los fijos (0–1). */
    val contributionRatio: Double? get() = if (sales > 0) (sales - variableCosts) / sales else null

    /**
     * Lo que hay que vender en el mes para no ganar ni perder. Null si todavía no hay ventas o si
     * lo variable se come toda la venta (no hay venta que alcance).
     */
    val breakEven: Double? get() = contributionRatio?.takeIf { it > 0.0 }?.let { fixedCosts / it }
}

/** Avance del mes contra el punto de equilibrio: "¿cómo voy?". */
data class BreakEvenPace(val daysElapsed: Int, val daysInMonth: Int, val breakEven: Double, val sales: Double) {
    val perDay: Double get() = breakEven / daysInMonth
    /** Lo que ya se debió vender a hoy para ir parejo. */
    val neededToDate: Double get() = perDay * daysElapsed
    val ahead: Double get() = sales - neededToDate
    /** Lo que falta por día, en los días que quedan, para llegar. */
    val neededPerRemainingDay: Double?
        get() = (daysInMonth - daysElapsed).takeIf { it > 0 }?.let { ((breakEven - sales) / it).coerceAtLeast(0.0) }
}

private fun money(v: Double) = kotlin.math.round(v * 100) / 100

fun incomeStatement(
    sales: Double,
    /** Compras recibidas del mes con sus líneas (las mismas que "Por sucursal"). */
    purchases: List<Pair<Purchase, List<PurchaseLine>>>,
    /** Gastos del mes, incluidos comisión y renta del POS ([posFeeExpenses]). */
    expenses: List<Expense>,
    employees: List<Employee>,
    payrollRecords: List<PayrollRecord>,
    delivery: DeliveryMonthCost,
    period: String,
    fixedItems: List<FixedBudgetItem> = emptyList(),
    /** Sueldo del dueño configurado en la tesorería (0 = no se sabe o no hay). */
    ownerSalary: Double = 0.0
): IncomeStatement {
    var raw = 0.0
    var resale = 0.0
    purchases.forEach { (_, lines) ->
        lines.forEach { l ->
            when (l.lineKind) {
                PurchaseLineKind.INGREDIENT -> raw += l.lineTotal
                PurchaseLineKind.RESALE_PRODUCT -> resale += l.lineTotal
                else -> Unit   // suministros y servicios ya son gastos del mes
            }
        }
    }

    val lines = mutableListOf<IncomeLine>()
    val recordsByEmployee = payrollRecords.groupBy { it.employeeId }
    val payroll = employees.filter { it.costCenter != CostCenter.DELIVERY }
        .sumOf { it.monthlyCost(recordsByEmployee[it.id].orEmpty()) }
    if (payroll > 0) lines += IncomeLine("Planilla y prestaciones", money(payroll), fixed = true)
    if (delivery.total > 0) lines += IncomeLine("Reparto (piloto y vehículo)", money(delivery.total), fixed = true)

    val operating = expenses.filter { it.costCenter != CostCenter.DELIVERY }
    fun group(label: String, fixed: Boolean, list: List<Expense>) {
        val total = list.sumOf { it.amount }
        if (total != 0.0) lines += IncomeLine(label, money(total), fixed)
    }
    val owner = operating.filter { it.id.startsWith("sueldo_dueno_") }
    val commission = operating.filter { it.id.startsWith("pos_comision_") }
    val rent = operating.filter { it.id.startsWith("pos_renta_") }
    val fixedPosted = operating.filter { it.id.startsWith("fijo_") }
    val rest = operating - (owner + commission + rent + fixedPosted).toSet()
    group("Sueldo del dueño", true, owner)
    fixedPosted.groupBy { it.category }.entries.sortedBy { it.key.ordinal }
        .forEach { (cat, l) -> group("Fijos · ${cat.label}", true, l) }
    group("Renta de terminales POS", true, rent)
    group("Comisión POS (con IVA)", false, commission)
    rest.groupBy { it.category }.entries.sortedBy { it.key.ordinal }
        .forEach { (cat, l) -> group(cat.label, false, l) }

    val postedIds = expenses.map { it.id }.toSet()
    val pendingFixed = fixedItems.filter { it.active && it.amount > 0 && fixedExpenseId(it.id, period) !in postedIds }
        .sumOf { it.amount }
    val pendingOwner = if (ownerSalary > 0 && owner.isEmpty()) ownerSalary else 0.0

    return IncomeStatement(
        sales = money(sales),
        rawMaterial = money(raw),
        resale = money(resale),
        expenses = lines,
        fixedNotYetPosted = money(pendingFixed + pendingOwner)
    )
}
