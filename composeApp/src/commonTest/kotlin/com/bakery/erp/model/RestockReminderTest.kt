package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestockReminderTest {
    private val bombero = Branch(
        id = "bom", name = "Bombero",
        capabilities = listOf(BranchCapability.CAN_PRODUCE, BranchCapability.CAN_SELL),
        assignedProductIds = listOf("molde", "miga", "pache")
    )
    private val calvario = Branch(
        id = "cal", name = "Calvario",
        capabilities = listOf(BranchCapability.CAN_PRODUCE, BranchCapability.CAN_SELL),
        assignedProductIds = listOf("ajo")
    )
    private val democracia = Branch(id = "dem", name = "Democracia", capabilities = listOf(BranchCapability.CAN_SELL))
    private val branches = listOf(bombero, calvario, democracia)

    private val molde = Product(id = "molde", name = "Pan molde", isMadeForStock = true, restockReminderBelow = 8.0)
    private val miga = Product(id = "miga", name = "Miga", unit = "bolsa", isMadeForStock = true, madeFromWaste = true)
    private val ajo = Product(id = "ajo", name = "Pirujo con ajo", isMadeForStock = true)
    private val pache = Product(id = "pache", name = "Pache", isMadeForStock = true, productionArea = ProductionArea.PACHERIA)
    private val products = listOf(molde, miga, ajo, pache)

    private fun reminders(stock: Map<String, Double>, open: List<StockTransfer> = emptyList()) =
        restockRemindersFor(democracia, products, branches, { stock[it] }, open)

    @Test
    fun `recuerda lo que esta bajo el minimo del producto`() {
        val r = reminders(mapOf("molde" to 7.0, "miga" to 12.0, "ajo" to 3.0))
        // Molde 7 < 8 (su mínimo); miga 12 ≥ 10; ajo 3 < 10 (por defecto).
        assertEquals(listOf("molde", "ajo").sorted(), r.map { it.product.id }.sorted())
        assertEquals("Calvario", r.first { it.product.id == "ajo" }.keeperPlantName)
    }

    @Test
    fun `lo que nunca tuvo y no tiene asignado no se recuerda`() {
        val r = reminders(mapOf("molde" to 2.0))
        assertEquals(listOf("molde"), r.map { it.product.id })
    }

    @Test
    fun `los paches y la planta que lo guarda no se recuerdan`() {
        assertTrue(reminders(mapOf("pache" to 0.0)).none { it.product.id == "pache" })
        val own = restockRemindersFor(bombero, products, branches, { 0.0 }, emptyList())
        assertTrue(own.none { it.product.id == "molde" || it.product.id == "miga" })
    }

    @Test
    fun `si ya lo pidio dice el folio y no se vuelve a pedir`() {
        val open = StockTransfer(
            id = "abcdef123456", originBranchId = "bom", destinationBranchId = "dem",
            status = StockTransferStatus.REQUESTED,
            lines = listOf(StockTransferLine(itemId = "molde", requestedQuantity = 10.0))
        )
        val r = reminders(mapOf("molde" to 2.0), listOf(open)).single()
        assertEquals("123456", r.alreadyRequestedFolio)
        val req = restockRequestsFor(democracia, listOf(r), mapOf("molde" to 5.0), 0L, DISPATCH_TRIP_FIRST)
        assertTrue(req.isEmpty())
    }

    @Test
    fun `una solicitud por planta y la miga sin cantidad`() {
        val r = reminders(mapOf("molde" to 2.0, "miga" to 0.0, "ajo" to 0.0))
        val req = restockRequestsFor(
            democracia, r, mapOf("molde" to 10.0, "miga" to null, "ajo" to 0.0), 5L, DISPATCH_TRIP_SECOND
        )
        // El ajo va en 0 y no es "la planta decide": no se pide.
        assertEquals(1, req.size)
        val t = req.single()
        assertEquals("bom", t.originBranchId)
        assertEquals(DISPATCH_TRIP_SECOND, t.trip)
        val mig = t.lines.first { it.itemId == "miga" }
        assertTrue(mig.senderDecides)
        assertEquals(0.0, mig.requestedQuantity)
        assertNull(stockTransferRequestError(t.copy(forDate = 86_400_000L)))
    }

    @Test
    fun `una solicitud atrasada sin enviar sigue saliendo hoy`() {
        val day = 10 * 86_400_000L
        val old = StockTransfer(status = StockTransferStatus.REQUESTED, trip = DISPATCH_TRIP_FIRST, forDate = day - 86_400_000L)
        assertTrue(old.ridesOnDay(day, day + 86_400_000L, isToday = true))
        // Un día pasado que se consulta no la arrastra, ni una ya enviada.
        assertTrue(!old.ridesOnDay(day, day + 86_400_000L, isToday = false))
        assertTrue(!old.copy(status = StockTransferStatus.IN_TRANSIT).ridesOnDay(day, day + 86_400_000L, isToday = true))
    }

    @Test
    fun `la planta ve lo que le piden y solo insiste si no le alcanza`() {
        fun req(dest: String, name: String, item: String, q: Double, decides: Boolean = false) = StockTransfer(
            originBranchId = "bom", destinationBranchId = dest, destinationBranchName = name,
            status = StockTransferStatus.REQUESTED,
            lines = listOf(StockTransferLine(itemId = item, requestedQuantity = q, senderDecides = decides))
        )
        val open = listOf(
            req("dem", "Democracia", "molde", 6.0),
            req("dem", "Democracia", "molde", 4.0),
            req("pac", "Pacajá", "molde", 5.0),
            req("dem", "Democracia", "miga", 0.0, decides = true),
            // Ya enviada: no cuenta.
            req("pac", "Pacajá", "miga", 3.0).copy(status = StockTransferStatus.IN_TRANSIT)
        )
        val d = plantDemandFor("bom", listOf(molde, miga), open) { mapOf("molde" to 20.0, "miga" to 40.0)[it] }
        val m = d.first { it.product.id == "molde" }
        assertEquals(15.0, m.requestedTotal)
        assertEquals(listOf("Democracia", "Pacajá"), m.requests.map { it.branchName })
        // 20 - 15 = 5 < 8 (mínimo del producto): hay que hacer.
        assertTrue(m.shouldMake)
        val g = d.first { it.product.id == "miga" }
        // 40 de miga, piden "lo que decidas": alcanza, no insiste.
        assertTrue(!g.shouldMake)
        assertEquals("Democracia (lo que decidas)", g.requestsLabel())
        assertEquals("molde", d.first().product.id)
    }
}

