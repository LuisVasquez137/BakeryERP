package com.bakery.erp.model

import kotlinx.datetime.LocalDate

/**
 * Un costo fijo de un mes que todavía no se paga: la renta de noviembre, la luz.
 *
 * Sale de dos lados. Del gasto del mes ya anotado ("Anotar los del mes" en Costos fijos), y del
 * mes en curso también de la lista de costos fijos aunque nadie lo haya anotado: pagar es la
 * forma natural de anotarlo, y obligar a pasar antes por otra pantalla es el paso que se olvida.
 * Se paga desde la tesorería escribiendo el MISMO gasto (id [fixedExpenseId]) con su cuenta y
 * su fecha de pago; no hay un documento aparte que se pueda desincronizar.
 */
data class FixedPayable(
    val period: String,
    /** El costo fijo de origen. Null si ya se borró de la lista (el gasto del mes sigue ahí). */
    val item: FixedBudgetItem?,
    /** El gasto del mes. Null = todavía no se anotó: se crea al pagarlo. */
    val expense: Expense?,
    /** Día en que vence, si el costo fijo tiene día de pago. */
    val dueDate: LocalDate?
) {
    val name: String get() = expense?.name ?: item?.name.orEmpty()
    val amount: Double get() = expense?.amount ?: item?.amount ?: 0.0
    val expenseId: String get() = expense?.id ?: fixedExpenseId(item?.id.orEmpty(), period)
    val where: String get() = expense?.branchName?.ifBlank { null } ?: item?.branchName.orEmpty()

    fun isOverdue(today: LocalDate): Boolean = dueDate != null && dueDate < today
}

/** Un gasto de costo fijo ya pagado: desde la tesorería, desde una caja, o marcado como pagado. */
val Expense.isPaidFixedExpense: Boolean
    get() = paidAt > 0L || paidFromAccountId.isNotEmpty() || paidFrom == ExpensePaidFrom.CASH_DRAWER

/** Id del costo fijo de un gasto "fijo_{item}_{YYYY-MM}", o null si el gasto no salió de uno. */
fun fixedItemIdOf(expense: Expense): String? =
    expense.id.takeIf { it.startsWith("fijo_") && expense.period.isNotEmpty() && it.endsWith("_${expense.period}") }
        ?.removePrefix("fijo_")?.removeSuffix("_${expense.period}")

/**
 * Lo que falta pagar de [periods] (los meses desde que cuenta la tesorería, en orden).
 *
 * De los meses pasados, solo lo que se anotó y no se pagó: un costo fijo que nunca se anotó en
 * octubre no aparece en diciembre (pudo haberse creado después). Del mes en curso
 * ([currentPeriod]), además, todo costo fijo activo que no tenga su gasto todavía.
 */
fun fixedPayables(
    items: List<FixedBudgetItem>,
    expenses: List<Expense>,
    periods: List<String>,
    currentPeriod: String
): List<FixedPayable> {
    val byId = items.associateBy { it.id }
    val inRange = periods.toSet()
    fun due(item: FixedBudgetItem?, period: String): LocalDate? {
        val day = item?.dueDay?.takeIf { it in 1..31 } ?: return null
        val (y, m) = period.split("-").map { it.toIntOrNull() ?: return null }
        if (m !in 1..12) return null
        // El 31 en un mes de 30 días vence el último día.
        val lastDay = (28..31).last { d -> runCatching { LocalDate(y, m, d) }.isSuccess }
        return LocalDate(y, m, minOf(day, lastDay))
    }
    val posted = expenses.filter { it.period in inRange }
        .mapNotNull { e -> fixedItemIdOf(e)?.let { e to it } }
    val unpaidPosted = posted.filter { (e, _) -> !e.isPaidFixedExpense }
        .map { (e, itemId) -> FixedPayable(e.period, byId[itemId], e, due(byId[itemId], e.period)) }
    val postedIds = posted.map { it.first.id }.toSet()
    val notPosted = if (currentPeriod !in inRange) emptyList() else items
        .filter { it.active && it.amount > 0.0 && fixedExpenseId(it.id, currentPeriod) !in postedIds }
        .map { FixedPayable(currentPeriod, it, null, due(it, currentPeriod)) }
    return (unpaidPosted + notPosted).sortedWith(
        compareBy<FixedPayable> { it.dueDate == null }.thenBy { it.dueDate }.thenBy { it.period }.thenBy { it.name.lowercase() }
    )
}
