package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BreadAuditTest {

    private fun line(product: String = "frances", requested: Double = 100.0, packed: Double = requested, received: Double = packed) =
        DispatchNoteLine(id = product, productId = product, productName = product, requestedQuantity = requested,
            packedQuantity = packed, receivedQuantity = received)

    private fun note(id: String, status: String, vararg lines: DispatchNoteLine) =
        DispatchNote(id = id, sourceOrderId = "o1", status = status, lines = lines.toList())

    private fun report(vararg rows: BranchSupplyRow) = BranchSupplyReport(rows = rows.toList())
    private fun row(product: String = "frances", ordered: Double = 100.0, assigned: Double = ordered, notYetPlanned: Double = 0.0) =
        BranchSupplyRow(product, product, ordered = ordered, assignedTotal = assigned, notYetPlanned = notYetPlanned)

    private fun auditRow(
        notes: List<DispatchNote>,
        stock: Map<String, Map<String, Double>> = emptyMap(),
        night: BreadCount? = null,
        review: BreadAuditReview? = null
    ): BranchAuditRow {
        val r = report(row())
        return BranchAuditRow(
            branchId = "b1", branchName = "Calvario",
            plants = listOf(PlantAudit("p1", "Bombero", buildDeliveryJourney(r, notes, stockByNote = stock), buildProductTrails(r, notes, stock))),
            progress = auditProgressOf(true, notes, hasNotYetPlanned = false, nightCounted = night != null),
            nightCount = night,
            review = review
        )
    }

    @Test
    fun progreso_laNotaMenosAvanzadaManda() {
        val notes = listOf(note("a", DispatchStatus.DELIVERED), note("b", DispatchStatus.IN_TRANSIT))
        assertEquals(AuditProgress.IN_TRANSIT, auditProgressOf(true, notes, false, false))
        assertEquals(AuditProgress.NOT_PLANNED, auditProgressOf(true, emptyList(), false, false))
        assertEquals(AuditProgress.NOT_PLANNED, auditProgressOf(true, listOf(note("a", DispatchStatus.DELIVERED)), true, false))
        assertEquals(AuditProgress.NIGHT_COUNTED, auditProgressOf(true, listOf(note("a", DispatchStatus.DELIVERED)), false, true))
        assertEquals(AuditProgress.NO_ORDERS, auditProgressOf(false, emptyList(), false, false))
        // Una cancelada no detiene a la que sí llegó.
        assertEquals(AuditProgress.RECEIVED, auditProgressOf(true,
            listOf(note("a", DispatchStatus.DELIVERED), note("b", DispatchStatus.CANCELLED)), false, false))
    }

    @Test
    fun aMediodia_enCaminoEsEnCursoNoFaltante() {
        val r = auditRow(listOf(note("a", DispatchStatus.IN_TRANSIT, line())))
        assertEquals(AuditStatus.IN_PROGRESS, r.status)
        assertEquals("En camino", r.headline)
        assertEquals(0.0, r.lost)
    }

    @Test
    fun faltoAlContar_esProblemaConSuPaso() {
        val r = auditRow(listOf(note("a", DispatchStatus.DELIVERED, line(received = 93.0))), mapOf("a" to mapOf("frances" to 93.0)))
        assertEquals(AuditStatus.PROBLEM, r.status)
        assertEquals(-7.0, r.lost)
        assertTrue(r.headline.startsWith("Contado"))
    }

    @Test
    fun faltanteDeLaNoche_aunqueElRecorridoCuadre() {
        val night = BreadCount(id = "c", status = BreadCountStatus.CLOSED, totalShortageValue = 38.5)
        val r = auditRow(listOf(note("a", DispatchStatus.DELIVERED, line())), mapOf("a" to mapOf("frances" to 100.0)), night)
        assertEquals(AuditStatus.PROBLEM, r.status)
        assertEquals("Conteo de la noche", r.headline)
    }

    @Test
    fun revisadaAMediodia_yLuegoSeCuenta_hayNovedades() {
        val atNoon = auditRow(listOf(note("a", DispatchStatus.IN_TRANSIT, line())))
        val review = BreadAuditReview(signature = atNoon.signature, reviewedAt = 1L)
        assertFalse(atNoon.copy(review = review).changedSinceReview)

        val later = auditRow(listOf(note("a", DispatchStatus.DELIVERED, line(received = 95.0))),
            mapOf("a" to mapOf("frances" to 95.0)), review = review)
        assertTrue(later.changedSinceReview)
    }

    @Test
    fun orden_faltantesSinRevisarPrimero_revisadasAlFinal() {
        val problem = auditRow(listOf(note("a", DispatchStatus.DELIVERED, line(received = 90.0))), mapOf("a" to mapOf("frances" to 90.0)))
            .copy(branchId = "p", branchName = "P")
        val reviewed = problem.copy(branchId = "r", branchName = "R", review = BreadAuditReview(signature = problem.signature))
        val transit = auditRow(listOf(note("a", DispatchStatus.IN_TRANSIT, line()))).copy(branchId = "t", branchName = "T")
        val none = BranchAuditRow("n", "N", emptyList(), AuditProgress.NO_ORDERS, null, null)
        assertEquals(listOf("p", "t", "r", "n"), sortForAudit(listOf(none, reviewed, transit, problem)).map { it.branchId })
    }

    @Test
    fun porProducto_marcaDondeEmpezoAFaltar() {
        val r = report(row("frances"), row("concha", ordered = 50.0))
        val notes = listOf(note("a", DispatchStatus.DELIVERED,
            line("frances", packed = 100.0, received = 96.0),
            line("concha", requested = 50.0, packed = 45.0, received = 45.0)))
        val trails = buildProductTrails(r, notes, mapOf("a" to mapOf("frances" to 96.0, "concha" to 45.0))).associateBy { it.productId }
        assertEquals(JourneyStepKind.COUNTED, trails["frances"]?.breakAt)
        assertEquals(-4.0, trails["frances"]?.breakDiff)
        assertEquals(JourneyStepKind.PACKED, trails["concha"]?.breakAt)
    }

    @Test
    fun porProducto_diceElTurnoDondeFalto() {
        val notes = listOf(
            note("a", DispatchStatus.DELIVERED, line(requested = 60.0, received = 50.0)).copy(shiftName = "Noche"),
            note("b", DispatchStatus.DELIVERED, line(requested = 40.0)).copy(shiftName = "Día")
        )
        val t = buildProductTrails(report(row()), notes, mapOf("a" to mapOf("frances" to 50.0), "b" to mapOf("frances" to 40.0))).single()
        assertEquals(listOf("Noche"), t.breakShifts)
    }

    @Test
    fun porProducto_sinContarTodavia_noAfirmaNada() {
        val trails = buildProductTrails(report(row()), listOf(note("a", DispatchStatus.IN_TRANSIT, line())), emptyMap())
        val t = trails.single()
        assertEquals(100.0, t.packed)
        assertNull(t.received)
        assertNull(t.breakAt)
        assertTrue(t.isPartial)
    }

    @Test
    fun cadaPasoLlevaASuDocumento() {
        val n = note("a", DispatchStatus.DELIVERED, line()).copy(lotId = "lot1", deliveryRunId = "r1")
        val j = buildDeliveryJourney(report(row()), listOf(n),
            orders = listOf(ProductionOrder(id = "o1")), runs = mapOf("r1" to DeliveryRun(id = "r1", driverName = "Piloto")))
        fun links(k: JourneyStepKind) = j.steps.first { it.kind == k }.links
        assertEquals(listOf(JourneyLink(JourneyLinkKind.ORDER, "o1", "Ver pedido")), links(JourneyStepKind.ORDERED))
        assertEquals(JourneyLinkKind.LOT, links(JourneyStepKind.IN_LOT).single().kind)
        assertEquals("Ver hoja de reparto · Piloto", links(JourneyStepKind.BASKETS).single().label)
        assertEquals("a", links(JourneyStepKind.COUNTED).single().id)
    }

    @Test
    fun conteoDeLaNoche_elPanDeGrupoVendidoNoEsFaltante() {
        val count = BreadCount(id = "c", status = BreadCountStatus.CLOSED)
        val lines = listOf(
            // Concha de grupo: esperaba 120, contó 40; la caja vendió 80 → no faltó nada.
            BreadCountLine(id = "1", productId = "concha", productName = "Concha", expectedStock = 120.0, countedStock = 40.0,
                difference = -80.0, soldAsGroup = 80.0, wasteQuantity = 0.0, unitCostSnapshot = 0.3),
            // Pirujo de grupo: faltaban 50, la caja cubrió 45 → 5 sin cobrar.
            BreadCountLine(id = "2", productId = "pirujo", productName = "Pirujo", expectedStock = 100.0, countedStock = 50.0,
                difference = -50.0, soldAsGroup = 40.0, staffBread = 5.0, wasteQuantity = 5.0, unitCostSnapshot = 0.3,
                reason = BreadCountReason.FALTANTE_GRUPO),
            // Pastel con tipo: faltó 1 de verdad.
            BreadCountLine(id = "3", productId = "pastel", productName = "Pastel", expectedStock = 3.0, countedStock = 2.0,
                difference = -1.0, wasteQuantity = 1.0, unitCostSnapshot = 40.0, reason = BreadCountReason.DESCONOCIDO, reasonNote = "no sé"),
            BreadCountLine(id = "4", productId = "frances", productName = "Francés", expectedStock = 10.0, countedStock = 10.0)
        )
        val v = buildNightCountView(count, lines)
        assertEquals(listOf("pastel", "pirujo"), v.missing.map { it.productId })
        assertEquals(41.5, v.missingValue, 0.0001)
        assertEquals(listOf("concha"), v.coveredByRegister.map { it.productId })
        assertEquals(125.0, v.registerUnits)
        assertEquals(1, v.matchedCount)
    }
}
