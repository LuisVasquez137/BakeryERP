package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeliveryJourneyTest {

    private fun nl(
        product: String = "frances",
        requested: Double = 100.0,
        packed: Double = requested,
        received: Double = packed,
        packedReason: String? = null,
        receivedReason: String? = null
    ) = DispatchNoteLine(
        id = product, productId = product, productName = product.replaceFirstChar { it.uppercase() },
        requestedQuantity = requested, packedQuantity = packed, packedReason = packedReason,
        receivedQuantity = received, receivedReason = receivedReason
    )

    private fun note(
        id: String = "n1",
        status: String = DispatchStatus.DELIVERED,
        lines: List<DispatchNoteLine>,
        sent: Int = 0,
        arrived: Int? = null,
        stockPending: Boolean = false
    ) = DispatchNote(
        id = id, lotId = "lot1", sourceOrderId = "o1", status = status,
        basketsSent = sent, basketsReceived = arrived, stockPending = stockPending,
        packedByUserName = "Ana", receivedByUserName = "Rosa", arrivedByUserName = "Rosa",
        lines = lines
    )

    private fun report(ordered: Double, assigned: Double = ordered, notYetPlanned: Double = 0.0) =
        BranchSupplyReport(
            rows = listOf(
                BranchSupplyRow("frances", "Frances", ordered = ordered, assignedTotal = assigned, notYetPlanned = notYetPlanned)
            )
        )

    private fun DeliveryJourney.step(kind: JourneyStepKind) = steps.first { it.kind == kind }

    @Test
    fun todoCuadra_sinQuiebre() {
        val n = note(lines = listOf(nl()), sent = 2, arrived = 2)
        val j = buildDeliveryJourney(report(100.0), listOf(n), stockByNote = mapOf("n1" to mapOf("frances" to 100.0)))
        assertNull(j.firstBreak)
        assertTrue(j.steps.all { it.tone == JourneyTone.OK })
        assertEquals(100.0, j.step(JourneyStepKind.IN_STOCK).units)
    }

    @Test
    fun faltoDentroDeLaCanasta_elPrimerQuiebreEsElConteo() {
        // Llegaron las 6 canastas pero contaron 7 menos: no fue el camión.
        val n = note(lines = listOf(nl(packed = 100.0, received = 93.0)), sent = 6, arrived = 6)
        val j = buildDeliveryJourney(report(100.0), listOf(n), stockByNote = mapOf("n1" to mapOf("frances" to 93.0)))
        assertEquals(JourneyStepKind.COUNTED, j.firstBreak?.kind)
        val counted = j.step(JourneyStepKind.COUNTED)
        assertEquals(-7.0, counted.diff)
        assertEquals("Dentro de la canasta", counted.causes.single().label)
        assertEquals(JourneyTone.OK, j.step(JourneyStepKind.BASKETS).tone)
        assertEquals(-7.0, j.totalLost)
    }

    @Test
    fun faltoUnaCanasta_esElCamion() {
        val n = note(lines = listOf(nl(packed = 100.0, received = 80.0)), sent = 5, arrived = 4)
        val j = buildDeliveryJourney(report(100.0), listOf(n), stockByNote = mapOf("n1" to mapOf("frances" to 80.0)))
        assertEquals(JourneyStepKind.BASKETS, j.firstBreak?.kind)
        assertEquals("Camión", j.step(JourneyStepKind.COUNTED).causes.single().label)
    }

    @Test
    fun empaqueCortoPorqueNoAlcanzo_esProduccion() {
        val n = note(lines = listOf(nl(packed = 92.0, packedReason = PackingReason.NOT_PRODUCED)))
        val j = buildDeliveryJourney(report(100.0), listOf(n), stockByNote = mapOf("n1" to mapOf("frances" to 92.0)))
        val packed = j.step(JourneyStepKind.PACKED)
        assertEquals(JourneyTone.SHORT, packed.tone)
        assertEquals(ChainStage.PRODUCTION.label(), packed.causes.single().label)
        assertEquals(listOf(PackingReason.NOT_PRODUCED), packed.products.single().reasons)
        // Lo contado se compara contra lo empacado, no contra el pedido: no se cobra dos veces.
        assertEquals(0.0, j.step(JourneyStepKind.COUNTED).diff)
    }

    @Test
    fun traspasoEntreSucursales_noEsPerdida() {
        val n = note(lines = listOf(nl(packed = 90.0, packedReason = PackingReason.givenTo("Calvario"))))
        val j = buildDeliveryJourney(report(100.0), listOf(n), stockByNote = mapOf("n1" to mapOf("frances" to 90.0)))
        assertEquals(JourneyTone.ADJUSTED, j.step(JourneyStepKind.PACKED).tone)
        assertNull(j.firstBreak)
    }

    @Test
    fun contadoPeroNoEntroAlInventario_seVeEnElPasoSeis() {
        // Caso Calvario → Bombero del 17 nov: entregada, sin ingresos.
        val n = note(lines = listOf(nl()), stockPending = true)
        val j = buildDeliveryJourney(report(100.0), listOf(n), stockByNote = mapOf("n1" to emptyMap()))
        val stock = j.step(JourneyStepKind.IN_STOCK)
        assertEquals(JourneyStepKind.IN_STOCK, j.firstBreak?.kind)
        assertEquals(-100.0, stock.diff)
        assertTrue(stock.note.contains("Falta cargar 1 nota"))
    }

    @Test
    fun kardexSinLeer_noInventaFaltante() {
        val j = buildDeliveryJourney(report(100.0), listOf(note(lines = listOf(nl()))), stockByNote = emptyMap())
        assertEquals(JourneyTone.NO_DATA, j.step(JourneyStepKind.IN_STOCK).tone)
        assertNull(j.firstBreak)
    }

    @Test
    fun enCamino_esPendienteNoFaltante() {
        val n = note(status = DispatchStatus.IN_TRANSIT, lines = listOf(nl()), sent = 3)
        val j = buildDeliveryJourney(report(100.0), listOf(n))
        val counted = j.step(JourneyStepKind.COUNTED)
        assertEquals(JourneyTone.PENDING, counted.tone)
        assertEquals(100.0, counted.pending)
        assertEquals(JourneyTone.PENDING, j.step(JourneyStepKind.BASKETS).tone)
        assertNull(j.firstBreak)
    }

    @Test
    fun plantaRedondeaABandejas_esAjusteNoPerdida() {
        val n = note(lines = listOf(nl(requested = 108.0)))
        val j = buildDeliveryJourney(report(ordered = 100.0, assigned = 108.0), listOf(n),
            stockByNote = mapOf("n1" to mapOf("frances" to 108.0)))
        val lot = j.step(JourneyStepKind.IN_LOT)
        assertEquals(JourneyTone.ADJUSTED, lot.tone)
        assertEquals(8.0, lot.diff)
        assertNull(j.firstBreak)
    }

    @Test
    fun notaCancelada_seQuedoEnLaPlanta() {
        val ok = note(id = "n1", lines = listOf(nl(requested = 60.0)))
        val cancelled = note(id = "n2", status = DispatchStatus.CANCELLED, lines = listOf(nl(requested = 40.0)))
        val j = buildDeliveryJourney(report(100.0), listOf(ok, cancelled),
            stockByNote = mapOf("n1" to mapOf("frances" to 60.0)))
        val packed = j.step(JourneyStepKind.PACKED)
        assertEquals(60.0, packed.units)
        assertEquals(JourneyTone.ADJUSTED, packed.tone)
        assertEquals(-40.0, packed.diff)
    }

    @Test
    fun personas_soloSiSePuedenVer() {
        val n = note(lines = listOf(nl()))
        assertTrue(buildDeliveryJourney(report(100.0), listOf(n)).steps.all { it.people.isEmpty() })
        val withPeople = buildDeliveryJourney(report(100.0), listOf(n), showPeople = true)
        assertEquals(listOf(JourneyPerson("Empacó", "Ana")), withPeople.step(JourneyStepKind.PACKED).people)
        assertEquals(listOf(JourneyPerson("Contó", "Rosa")), withPeople.step(JourneyStepKind.COUNTED).people)
    }

    @Test
    fun cadaPasoDiceQuienYConQueRol() {
        val n = note(lines = listOf(nl())).copy(lotId = "lot1", deliveryRunId = "r1")
        val j = buildDeliveryJourney(
            report(100.0), listOf(n), showPeople = true,
            orders = listOf(ProductionOrder(id = "o1", createdByUserName = "Encargada Calvario")),
            lots = mapOf("lot1" to ProductionLot(id = "lot1", createdByUserName = "Fernando", startedByUserName = "Obed")),
            runs = mapOf("r1" to DeliveryRun(id = "r1", driverName = "Piloto"))
        )
        assertEquals(listOf(JourneyPerson("Pidió", "Encargada Calvario")), j.step(JourneyStepKind.ORDERED).people)
        assertEquals(listOf("Armó el lote", "Inició"), j.step(JourneyStepKind.IN_LOT).people.map { it.role })
        assertEquals(listOf("Llevó", "Firmó la llegada"), j.step(JourneyStepKind.BASKETS).people.map { it.role })
    }

    @Test
    fun dosTurnos_cadaPasoSeParteYDiceDondeFalto() {
        val noche = note(id = "n1", lines = listOf(nl(requested = 60.0, packed = 60.0, received = 55.0)))
            .copy(shiftId = "s1", shiftName = "Noche", createdAt = 1L, packedByUserName = "María Angélica")
        val dia = note(id = "n2", lines = listOf(nl(requested = 40.0)))
            .copy(shiftId = "s2", shiftName = "Día", createdAt = 2L, packedByUserName = "Obed")
        val j = buildDeliveryJourney(report(100.0), listOf(dia, noche), showPeople = true,
            stockByNote = mapOf("n1" to mapOf("frances" to 55.0), "n2" to mapOf("frances" to 40.0)))
        val packed = j.step(JourneyStepKind.PACKED)
        assertEquals(listOf("Noche", "Día"), packed.byShift.map { it.shiftName })
        assertEquals(listOf("María Angélica"), packed.byShift[0].people.map { it.name })
        val counted = j.step(JourneyStepKind.COUNTED)
        assertEquals(JourneyTone.SHORT, counted.byShift[0].tone)
        assertEquals(-5.0, counted.byShift[0].diff)
        assertEquals(JourneyTone.OK, counted.byShift[1].tone)
        assertEquals(listOf("Noche"), counted.products.single().shifts)
        assertTrue(j.step(JourneyStepKind.ORDERED).byShift.isEmpty())
    }
}
