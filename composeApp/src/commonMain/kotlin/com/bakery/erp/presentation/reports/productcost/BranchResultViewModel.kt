package com.bakery.erp.presentation.reports.productcost

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BranchRepository
import com.bakery.erp.domain.BranchResultsMonth
import com.bakery.erp.domain.DispatchRepository
import com.bakery.erp.domain.EmployeeRepository
import com.bakery.erp.domain.ExpenseRepository
import com.bakery.erp.domain.PayrollRepository
import com.bakery.erp.domain.PurchaseRepository
import com.bakery.erp.domain.SaleRepository
import com.bakery.erp.domain.StandardCostRepository
import com.bakery.erp.domain.branchResults
import com.bakery.erp.domain.deliveryExpenses
import com.bakery.erp.domain.deliveryMonthCost
import com.bakery.erp.domain.deliveryPayroll
import com.bakery.erp.domain.storeDeliveries
import com.bakery.erp.model.PurchaseStatus
import com.bakery.erp.model.costPerStockUnit
import com.bakery.erp.model.isIngredientBacked
import com.bakery.erp.model.nextPeriod
import com.bakery.erp.model.previousPeriod
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

data class BranchResultUiState(
    val period: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val result: BranchResultsMonth? = null,
    /** El pan del mes se valoró a costo estándar congelado (si no, con la lista "Sucursales"). */
    val standardCostFrozen: Boolean = false,
    /** La empresa entera, renglón por renglón y con punto de equilibrio. Mismos números que [result]. */
    val statement: com.bakery.erp.domain.IncomeStatement? = null,
    /** Solo en el mes en curso: avance contra el punto de equilibrio. */
    val pace: com.bakery.erp.domain.BreakEvenPace? = null
)

/** "Resultado por sucursal": cuánto aporta cada tienda, cómo salió cada planta y los generales. */
class BranchResultViewModel(
    private val branchRepository: BranchRepository,
    private val saleRepository: SaleRepository,
    private val dispatchRepository: DispatchRepository,
    private val purchaseRepository: PurchaseRepository,
    private val expenseRepository: ExpenseRepository,
    private val employeeRepository: EmployeeRepository,
    private val payrollRepository: PayrollRepository,
    private val standardCostRepository: StandardCostRepository,
    private val stockTransferRepository: com.bakery.erp.domain.StockTransferRepository,
    // Comisión y renta del POS: se cargan a la tienda que cobró con tarjeta.
    private val cashSessionRepository: com.bakery.erp.domain.CashSessionRepository,
    private val bankAccountRepository: com.bakery.erp.domain.BankAccountRepository,
    // Estado de resultados: costos fijos del presupuesto aún sin anotar y el sueldo del dueño.
    private val fixedBudgetRepository: com.bakery.erp.domain.FixedBudgetRepository,
    private val treasuryRepository: com.bakery.erp.domain.TreasuryRepository,
    private val costSplitRepository: com.bakery.erp.domain.CostSplitRepository,
    private val attendanceRepository: com.bakery.erp.domain.AttendanceRepository,
    // Huevo y leche vendidos (costo de la tienda) y lo que se lleva la cocina del restaurante.
    private val productRepository: com.bakery.erp.domain.ProductRepository,
    private val ingredientRepository: com.bakery.erp.domain.IngredientRepository,
    private val counterRemovalRepository: com.bakery.erp.domain.CounterRemovalRepository,
    private val finishedStockRepository: com.bakery.erp.domain.FinishedStockRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(BranchResultUiState(period = currentMonth()))
    val uiState: StateFlow<BranchResultUiState> = _uiState.asStateFlow()

    /** El mes en curso y los dos anteriores. */
    val periodOptions: List<String>
        get() = currentMonth().let { m -> listOf(previousPeriod(previousPeriod(m)), previousPeriod(m), m) }

    /**
     * Si quien mira puede leer salarios (`VIEW_EMPLOYEE_SALARY`). Lo fija la pantalla; sin él,
     * las fichas se leen sin la parte de pago y el costo sale sin mano de obra.
     */
    var includePay: Boolean = false

    fun load(companyId: String, period: String = _uiState.value.period) {
        viewModelScope.launch {
            _uiState.update { it.copy(period = period, isLoading = true, error = null) }
            runCatching { compute(companyId, period) }
                .onSuccess { s -> _uiState.value = s }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.message ?: "No se pudo calcular") } }
        }
    }

    private suspend fun compute(companyId: String, period: String): BranchResultUiState = coroutineScope {
        val tz = TimeZone.currentSystemDefault()
        val from = startOf(period, tz)
        val until = startOf(nextPeriod(period), tz)

        val branchesD = async { branchRepository.getBranches(companyId) }
        val salesD = async { saleRepository.aggregateSalesInRange(companyId, null, from, until) }
        // getNotesInRange incluye el extremo final.
        val notesD = async { dispatchRepository.getNotesInRange(companyId, from, until - 1) }
        val expensesD = async { expenseRepository.getExpensesForPeriod(companyId, period) }
        val employeesD = async { employeeRepository.getEmployees(
            companyId, if (includePay) setOf(EmployeeRepository.PrivatePart.PAY) else emptySet()
        ) }
        val payrollD = async { runCatching { payrollRepository.getPayrollForPeriod(companyId, from, until) }.getOrElse { emptyList() } }
        // Traslados del mes en que se RECIBIERON: es cuando el costo cambió de sucursal.
        val transfersD = async { runCatching { stockTransferRepository.getReceivedInRange(companyId, from, until) }.getOrElse { emptyList() } }
        val frozenD = async { runCatching { standardCostRepository.getPeriod(companyId, period) }.getOrNull() }
        val fixedItemsD = async { runCatching { fixedBudgetRepository.getFixedBudgetItems(companyId) }.getOrElse { emptyList() } }
        // Solo el dueño lee la tesorería: para los demás el sueldo pendiente sale en 0.
        val ownerSalaryD = async { runCatching { treasuryRepository.getSettings(companyId).ownerSalary }.getOrElse { 0.0 } }
        // Solo las compras del mes ya recibidas; sus líneas dicen qué es reventa y qué insumo.
        // Costo del huevo y la leche vendidos en caja: unidades vendidas × lo que consume cada
        // una del insumo × su costo. Al costo de hoy: el resumen diario no guarda costo.
        val ingredientSoldCostD = async {
            runCatching {
                val backed = productRepository.getProducts(companyId).filter { it.isIngredientBacked }
                if (backed.isEmpty()) return@runCatching emptyMap<String, Double>()
                val unitCost = ingredientRepository.getIngredients(companyId).associate { it.id to it.costPerStockUnit() }
                salesD.await().byBranch.associate { stat ->
                    stat.branchId to backed.sumOf { p ->
                        (stat.unitsByProduct[p.id] ?: 0.0) *
                            (p.ingredientUnitsPerSale.takeIf { it > 0.0 } ?: 1.0) *
                            (unitCost[p.linkedIngredientId] ?: 0.0)
                    }
                }.filterValues { it != 0.0 }
            }.getOrElse { emptyMap() }
        }
        // Lo que la cocina sacó del mostrador: el pan por el Kardex, el huevo por las salidas.
        val restaurantSuppliesD = async {
            runCatching {
                val bread = finishedStockRepository.restaurantConsumptionCostInRange(companyId, from, until)
                val eggs = counterRemovalRepository.getByKind(companyId, com.bakery.erp.model.CounterRemovalKind.RESTAURANT)
                    .filter { it.createdAt in from until until }
                    .groupBy { it.branchId }
                    .mapValues { (_, l) -> l.sumOf { r -> r.lines.filter { it.isIngredientBacked }.sumOf { it.costValue } } }
                (bread.keys + eggs.keys).associateWith {
                    com.bakery.erp.domain.RestaurantSupply(bread = bread[it] ?: 0.0, ingredients = eggs[it] ?: 0.0)
                }
            }.getOrElse { emptyMap() }
        }
        val purchases = purchaseRepository.getPurchases(companyId)
            .filter { it.date in from until until && it.status != PurchaseStatus.PENDING_RECEIPT }
            .map { p -> async { p to purchaseRepository.getLines(companyId, p.id) } }
            .awaitAll()

        val terminals = runCatching { bankAccountRepository.getTerminals(companyId) }.getOrElse { emptyList() }
        val posFees = if (terminals.isEmpty()) emptyList() else runCatching {
            val sessions = branchesD.await().map { b ->
                async { cashSessionRepository.getSessionsForBranch(companyId, b.id, from, until - 1) }
            }.awaitAll().flatten()
            com.bakery.erp.domain.posFeeExpenses(sessions, terminals, period, from, until)
        }.getOrElse { emptyList() }

        val notes = notesD.await()
        val expenses = expensesD.await() + posFees
        val splits = runCatching { costSplitRepository.getSplits(companyId) }.getOrElse { emptyList() }
            .associateBy { it.branchId }
        val employees = employeesD.await().withWorkedDays(attendanceRepository, companyId, period)
        val payroll = payrollD.await()
        val (deliveryPay, deliveryPeople) = deliveryPayroll(employees, payroll)
        val delivery = deliveryMonthCost(deliveryExpenses(expenses), deliveryPay, deliveryPeople, storeDeliveries(notes, tz))

        val salesStats = salesD.await().byBranch
        val salesByBranch = salesStats.associate { it.branchId to it.total }
        val restaurantSales = salesStats.associate {
            it.branchId to (it.byChannel[com.bakery.erp.model.SalesChannel.RESTAURANT] ?: 0.0)
        }.filterValues { it != 0.0 }
        val ingredientSoldCost = ingredientSoldCostD.await()
        val restaurantSupplies = restaurantSuppliesD.await()
        val statement = com.bakery.erp.domain.incomeStatement(
            sales = salesByBranch.values.sum(),
            purchases = purchases,
            expenses = expenses,
            employees = employees,
            payrollRecords = payroll,
            delivery = delivery,
            period = period,
            fixedItems = fixedItemsD.await(),
            ownerSalary = ownerSalaryD.await()
        )
        val today = Clock.System.now().toLocalDateTime(tz).date
        val pace = if (period != currentMonth()) null else statement.breakEven?.let { be ->
            val days = LocalDate(today.year, today.monthNumber, 1).let { first ->
                (28..31).last { d -> runCatching { LocalDate(first.year, first.monthNumber, d) }.isSuccess }
            }
            com.bakery.erp.domain.BreakEvenPace(today.dayOfMonth, days, be, statement.sales)
        }

        BranchResultUiState(
            period = period,
            statement = statement,
            pace = pace,
            result = branchResults(
                branches = branchesD.await(),
                salesByBranch = salesByBranch,
                notes = notes,
                purchases = purchases,
                expenses = expenses,
                employees = employees,
                payrollRecords = payroll,
                delivery = delivery,
                transfers = transfersD.await(),
                splits = splits,
                restaurantSalesByBranch = restaurantSales,
                ingredientSoldCost = ingredientSoldCost,
                restaurantSupplies = restaurantSupplies
            ),
            standardCostFrozen = frozenD.await() != null
        )
    }
}

private fun currentMonth(): String {
    val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    return "${now.year}-${now.monthNumber.toString().padStart(2, '0')}"
}

private fun startOf(period: String, tz: TimeZone): Long =
    LocalDate(period.substring(0, 4).toInt(), period.substring(5, 7).toInt(), 1)
        .atStartOfDayIn(tz).toEpochMilliseconds()
