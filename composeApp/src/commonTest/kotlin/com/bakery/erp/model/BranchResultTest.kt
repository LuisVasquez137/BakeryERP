package com.bakery.erp.model

import com.bakery.erp.domain.DeliveryMonthCost
import com.bakery.erp.domain.StoreDeliveryCharge
import com.bakery.erp.domain.RestaurantSupply
import com.bakery.erp.domain.branchResults
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BranchResultTest {

    private fun near(expected: Double, actual: Double) =
        assertTrue(abs(expected - actual) < 1e-6, "esperado $expected, salió $actual")

    private val pan = Branch(id = "pan", name = "Bombero",
        capabilities = listOf(BranchCapability.CAN_PRODUCE, BranchCapability.CAN_SELL), storeSharePercent = 20.0)
    private val t1 = Branch(id = "t1", name = "Pacajá", capabilities = listOf(BranchCapability.CAN_SELL))
    private val branches = listOf(pan, t1)

    private fun note(dest: String, value: Double) = DispatchNote(
        originBranchId = "pan", destinationBranchId = dest, status = DispatchStatus.DELIVERED, totalValueWholesale = value
    )

    private fun compute(transfers: List<StockTransfer> = emptyList(), extraNotes: List<DispatchNote> = emptyList()) = branchResults(
        branches = branches,
        salesByBranch = mapOf("pan" to 30_000.0, "t1" to 20_000.0),
        notes = listOf(note("pan", 15_000.0), note("t1", 12_000.0),
            note("t1", 999.0).copy(status = DispatchStatus.CANCELLED)) + extraNotes,
        purchases = listOf(
            Purchase(branchId = "pan") to listOf(
                PurchaseLine(lineKind = PurchaseLineKind.INGREDIENT, unitCost = 1.0, quantityReceived = 9_000.0),
                PurchaseLine(lineKind = PurchaseLineKind.RESALE_PRODUCT, unitCost = 1.0, quantityReceived = 500.0),
                PurchaseLine(lineKind = PurchaseLineKind.RESALE_PRODUCT, unitCost = 1.0, quantityReceived = 300.0, branchId = "t1")
            ),
            Purchase(branchId = "t1", status = PurchaseStatus.PENDING_RECEIPT) to listOf(
                PurchaseLine(lineKind = PurchaseLineKind.RESALE_PRODUCT, unitCost = 1.0, quantityReceived = 777.0)
            )
        ),
        expenses = listOf(
            Expense(branchId = "pan", amount = 2_000.0),                               // gas: planta
            Expense(branchId = "pan", amount = 5_000.0, costCenter = CostCenter.SITE), // renta 80/20
            Expense(branchId = "pan", amount = 400.0, costCenter = CostCenter.STORE),  // bolsas
            Expense(branchId = "t1", amount = 3_000.0),                                // renta tienda
            Expense(branchId = "t1", amount = 1_500.0, costCenter = CostCenter.GENERAL), // contador
            Expense(branchId = "pan", amount = 600.0, costCenter = CostCenter.DELIVERY)  // gasolina
        ),
        employees = listOf(
            Employee(id = "a", branchId = "pan", baseSalary = 4_000.0),
            Employee(id = "b", branchId = "pan", baseSalary = 3_000.0, costCenter = CostCenter.STORE),
            Employee(id = "c", branchId = "t1", baseSalary = 3_200.0),
            Employee(id = "d", branchId = "t1", baseSalary = 6_000.0, costCenter = CostCenter.GENERAL),
            Employee(id = "e", branchId = "pan", baseSalary = 3_400.0, costCenter = CostCenter.DELIVERY)
        ),
        payrollRecords = emptyList(),
        delivery = DeliveryMonthCost(600.0, 3_400.0, 1, listOf(StoreDeliveryCharge("t1", "Pacajá", 40, 4_000.0))),
        transfers = transfers
    )

    @Test
    fun laPlantaYSuTiendaSeParten() {
        val r = compute()
        val plant = r.plants.single()
        near(27_000.0, plant.shipped)
        near(9_000.0, plant.material)
        near(2_000.0 + 4_000.0, plant.expenses)
        near(4_000.0, plant.payroll)

        val store = r.stores.first { it.branchId == "pan" }
        assertTrue(store.isPlantStore)
        near(15_000.0, store.bread)
        near(500.0, store.resale)
        near(1_000.0 + 400.0, store.expenses)
        near(3_000.0, store.payroll)
        near(0.0, store.delivery)
    }

    @Test
    fun laTiendaPagaSuRepartoYNoLosGenerales() {
        val r = compute()
        val t = r.stores.first { it.branchId == "t1" }
        near(12_000.0, t.bread)
        near(300.0, t.resale)          // la compra pendiente de recibir no cuenta
        near(3_000.0, t.expenses)
        near(3_200.0, t.payroll)
        near(4_000.0, t.delivery)
        near(20_000.0 - 12_000.0 - 300.0 - 3_000.0 - 3_200.0 - 4_000.0, t.contribution)
        near(1_500.0 + 6_000.0, r.generals.total)
    }

    @Test
    fun laSumaDeLasColumnasEsLaEmpresa() {
        val r = compute()
        assertTrue(r.balances, "columnas ${r.total} vs empresa ${r.companyCheck}")
        // Empresa: ventas − inventario comprado − gastos − planilla.
        near(50_000.0 - 9_800.0 - 12_500.0 - 19_600.0, r.companyCheck)
        assertEquals(2, r.stores.size)
    }

    /**
     * Pacajá le manda 100 panes a Bombero (llegan 90) y Bombero le manda 50 lb de harina a Pacajá.
     * El pan entra a la TIENDA de Bombero y el insumo sale de su PLANTA; el faltante lo absorbe
     * quien envió. La empresa completa no cambia: los traslados son internos.
     */
    @Test
    fun losTrasladosMuevenCostoSinCambiarLaEmpresa() {
        val panes = StockTransfer(
            originBranchId = "t1", destinationBranchId = "pan", status = StockTransferStatus.RECEIVED,
            lines = listOf(StockTransferLine(kind = StockTransferItemKind.PRODUCT, quantity = 100.0, unitCost = 0.5, receivedQuantity = 90.0))
        )
        val harina = StockTransfer(
            originBranchId = "pan", destinationBranchId = "t1", status = StockTransferStatus.RECEIVED,
            lines = listOf(StockTransferLine(kind = StockTransferItemKind.INGREDIENT, quantity = 50.0, unitCost = 2.0, receivedQuantity = 50.0))
        )
        val enCamino = harina.copy(status = StockTransferStatus.IN_TRANSIT)
        val base = compute()
        val r = compute(listOf(panes, harina, enCamino))

        near(45.0, r.stores.first { it.branchId == "pan" }.transfers)
        near(-100.0, r.plants.single().transfers)
        // Pacajá no produce: lo que manda y recibe es de su tienda.
        near(-45.0 + 100.0, r.stores.first { it.branchId == "t1" }.transfers)
        near(base.companyCheck, r.companyCheck)
        near(base.total, r.total)
        assertTrue(r.balances)
    }

    @Test
    fun loEntregadoAClientesEsVentaDeLaPlanta() {
        val base = compute()
        val jardines = note(customerDestinationId("j"), 900.0).copy(
            destinationType = DispatchDestinationType.CUSTOMER, destinationCustomerId = "j", destinationBranchName = "Jardines"
        )
        val sinEntregar = jardines.copy(status = DispatchStatus.READY, totalValueWholesale = 500.0)
        val r = compute(extraNotes = listOf(jardines, sinEntregar))
        near(900.0, r.plants.single().customerSales)
        near(base.plants.single().shipped, r.plants.single().shipped)
        near(base.total + 900.0, r.total)
        assertTrue(r.balances, "la empresa cuadra: ${r.total} vs ${r.companyCheck}")
    }

    @Test
    fun elRestauranteSaleAparteYLaEmpresaSigueCuadrando() {
        val base = compute()
        val withRest = Branch(id = "pan", name = "Bombero", storeSharePercent = 20.0, capabilities =
            listOf(BranchCapability.CAN_PRODUCE, BranchCapability.CAN_SELL, BranchCapability.HAS_RESTAURANT))
        val r = branchResults(
            branches = listOf(withRest, t1),
            salesByBranch = mapOf("pan" to 30_000.0, "t1" to 20_000.0),
            notes = listOf(note("pan", 15_000.0), note("t1", 12_000.0)),
            purchases = listOf(Purchase(branchId = "pan") to listOf(
                PurchaseLine(lineKind = PurchaseLineKind.INGREDIENT, unitCost = 1.0, quantityReceived = 9_000.0)
            )),
            expenses = listOf(
                Expense(branchId = "pan", amount = 2_000.0),
                Expense(branchId = "pan", amount = 300.0, costCenter = CostCenter.RESTAURANT)   // desechables
            ),
            employees = listOf(
                Employee(id = "a", branchId = "pan", baseSalary = 4_000.0),
                Employee(id = "k", branchId = "pan", baseSalary = 3_000.0, costCenter = CostCenter.RESTAURANT) // cocinera
            ),
            payrollRecords = emptyList(),
            delivery = DeliveryMonthCost(0.0, 0.0, 0, emptyList()),
            restaurantSalesByBranch = mapOf("pan" to 8_000.0),
            ingredientSoldCost = mapOf("pan" to 700.0, "t1" to 50.0),       // huevo vendido en tienda
            restaurantSupplies = mapOf("pan" to RestaurantSupply(bread = 400.0, ingredients = 250.0))
        )
        val rest = r.restaurants.single()
        near(8_000.0, rest.sales)
        near(400.0, rest.bread)
        near(250.0, rest.ingredients)
        near(300.0, rest.expenses)
        near(3_000.0, rest.payroll)
        near(8_000.0 - 400.0 - 250.0 - 300.0 - 3_000.0, rest.result)

        val store = r.stores.first { it.branchId == "pan" }
        near(30_000.0 - 8_000.0, store.sales)       // lo del restaurante ya no es de la tienda
        near(700.0, store.ingredientsFromPlant)     // el huevo vendido es costo de la tienda
        near(400.0, store.toRestaurant)             // el pan de los platillos se lo paga el restaurante
        near(0.0, store.payroll)

        val plant = r.plants.single()
        near(700.0, plant.toStore)
        near(250.0, plant.toRestaurant)
        near(4_000.0, plant.payroll)

        // Pacajá no tiene planta: su huevo ya era suyo, no se mueve nada.
        near(0.0, r.stores.first { it.branchId == "t1" }.ingredientsFromPlant)
        assertTrue(r.balances, "la empresa cuadra: ${r.total} vs ${r.companyCheck}")
        assertTrue(base.restaurants.isEmpty())
    }

    @Test
    fun elGasDelRestauranteVaASuRenglon() {
        val withRest = Branch(id = "t1", name = "Democracia", capabilities =
            listOf(BranchCapability.CAN_SELL, BranchCapability.HAS_RESTAURANT))
        val r = branchResults(
            branches = listOf(pan, withRest),
            salesByBranch = mapOf("t1" to 10_000.0),
            notes = emptyList(),
            purchases = emptyList(),
            expenses = listOf(Expense(branchId = "t1", amount = 1_000.0, category = ExpenseCategory.GAS)),
            employees = emptyList(),
            payrollRecords = emptyList(),
            delivery = DeliveryMonthCost(0.0, 0.0, 0, emptyList()),
            splits = mapOf("t1" to BranchCostSplit(branchId = "t1", gasRestaurantPercent = 100.0)),
            restaurantSalesByBranch = mapOf("t1" to 4_000.0)
        )
        near(1_000.0, r.restaurants.single().gas)
        near(0.0, r.generals.restaurantGas)
        near(6_000.0, r.stores.first { it.branchId == "t1" }.sales)
        assertTrue(r.balances, "la empresa cuadra: ${r.total} vs ${r.companyCheck}")
    }
}
