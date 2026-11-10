package com.bakery.erp.domain.report

import com.bakery.erp.model.BreadCount
import com.bakery.erp.model.BreadCountLine
import com.bakery.erp.model.BreadCountReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CountShortageReportTest {

    private fun count(id: String, date: String, user: String, branch: String = "b1") = BreadCount(
        id = id, countDate = date, branchId = branch, branchName = "Sucursal $branch",
        countedByUserId = user, countedByUserName = "Persona $user"
    )

    private fun line(pid: String, expected: Double, counted: Double, cost: Double,
                     reason: String = "", note: String = "", sold: Double = 0.0) = BreadCountLine(
        id = pid, productId = pid, productName = "Pan $pid",
        expectedStock = expected, countedStock = counted, difference = counted - expected,
        unitCostSnapshot = cost, reason = reason, reasonNote = note,
        soldAsGroup = sold, wasteQuantity = (expected - counted - sold).coerceAtLeast(0.0)
    )

    @Test
    fun soloCuentaLaMermaRealYNoLoVendidoComoGrupo() {
        val r = buildCountShortageReport(listOf(
            count("c1", "2026-11-01", "u1") to listOf(
                line("a", 10.0, 4.0, 2.0, sold = 6.0),  // todo vendido por grupo: no faltó nada
                line("b", 5.0, 3.0, 1.5, BreadCountReason.VENCIDO)
            )
        ))
        assertEquals(1, r.nights.size)
        assertEquals(listOf("b"), r.nights.single().lines.map { it.productId })
        assertEquals(3.0, r.totalValue)
    }

    @Test
    fun nochesSinFaltanteCuentanComoContadasPeroNoSeListan() {
        val r = buildCountShortageReport(listOf(
            count("c1", "2026-11-01", "u1") to listOf(line("a", 5.0, 5.0, 1.0)),
            count("c2", "2026-11-02", "u1") to listOf(line("a", 5.0, 4.0, 1.0, BreadCountReason.DANADO))
        ))
        assertEquals(2, r.countedNights)
        assertEquals(1, r.nights.size)
        assertEquals(1, r.byPerson.single().nightsWithShortage)
        assertEquals(2, r.byPerson.single().nights)
    }

    @Test
    fun marcaALaPersonaConMuchoSinExplicar() {
        val r = buildCountShortageReport(listOf(
            count("c1", "2026-11-01", "u1") to listOf(
                line("a", 20.0, 0.0, 2.0, BreadCountReason.DESCONOCIDO, "no sé"),
                line("b", 5.0, 0.0, 1.0, BreadCountReason.VENCIDO)
            ),
            count("c2", "2026-11-01", "u2", "b2") to listOf(
                line("a", 20.0, 0.0, 2.0, BreadCountReason.VENCIDO)
            )
        ))
        val u1 = r.byPerson.first { it.key == "u1" }
        assertEquals(40.0, u1.unexplainedValue)
        assertTrue(r.signals.any { it.title.startsWith("Persona u1") })
        assertTrue(r.signals.none { it.title.startsWith("Persona u2") })
    }

    @Test
    fun listaAparteLoQueFaltoSinCosto() {
        val r = buildCountShortageReport(listOf(
            count("c1", "2026-11-01", "u1") to listOf(
                line("a", 10.0, 6.0, 0.0, BreadCountReason.VENCIDO),
                line("b", 5.0, 3.0, 1.5, BreadCountReason.VENCIDO)
            )
        ))
        assertEquals(listOf("Pan a" to 4.0), r.uncostedProducts)
        assertEquals(3.0, r.totalValue)
    }

    @Test
    fun marcaElProductoQueFaltaTresNoches() {
        val nights = (1..3).map { d ->
            count("c$d", "2026-11-0$d", "u1") to listOf(line("a", 5.0, 4.0, 1.0, BreadCountReason.VENCIDO))
        }
        val r = buildCountShortageReport(nights)
        assertTrue(r.signals.any { it.title == "Pan a falta seguido en Sucursal b1" })
        val two = buildCountShortageReport(nights.take(2))
        assertTrue(two.signals.isEmpty())
    }
}
