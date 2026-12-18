package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class TrayShiftSplitTest {
    private val plant = setOf("bombero")

    @Test
    fun conchitas600_quedanEnBandejas_yLasDemasSucursalesNoSeMueven() {
        val requested = mapOf("bombero" to 200.0, "demo" to 264.0, "pacaja" to 136.0)
        val base = mapOf("bombero" to 100.0, "demo" to 132.0, "pacaja" to 0.0)
        val a = trayAlignedAllocationA(base, requested, 40, plant, restrictedTrip = mapOf("pacaja" to 2))
        assertEquals(240.0, a.values.sum())
        assertEquals(108.0, a["bombero"])
        assertEquals(132.0, a["demo"])
        assertEquals(0.0, a["pacaja"])
    }

    @Test
    fun siLaTiendaNoAlcanzaParaLaMasCercana_vaALaOtra() {
        // 35 en A: lo cercano es +5, pero la tienda no tiene nada en B; quita 35... no alcanza.
        val requested = mapOf("bombero" to 10.0, "demo" to 70.0)
        val base = mapOf("bombero" to 10.0, "demo" to 35.0)
        // 45 en A, sueltos 5: quitar 5 alcanza.
        assertEquals(40.0, trayAlignedAllocationA(base, requested, 40, plant).values.sum())
        // 35 en A (tienda todo en B = 10): sumar 5 alcanza.
        val b = trayAlignedAllocationA(mapOf("bombero" to 0.0, "demo" to 35.0), requested, 40, plant)
        assertEquals(5.0, b["bombero"])
        // 50 en A, sueltos 10 de 40 y la tienda con 20 en B: no puede quitar, pero sí... no suma 30.
        val req2 = mapOf("bombero" to 30.0, "demo" to 50.0)
        val up = trayAlignedAllocationA(mapOf("bombero" to 0.0, "demo" to 50.0), req2, 40, plant)
        assertEquals(80.0, up.values.sum())
    }

    @Test
    fun sinPanDeLaTienda_noToca() {
        val requested = mapOf("demo" to 50.0, "almo" to 30.0)
        val base = mapOf("demo" to 25.0, "almo" to 15.0)
        assertEquals(base, trayAlignedAllocationA(base, requested, 16, plant))
    }

    @Test
    fun unaSolaBandeja_deNoche() {
        val requested = mapOf("bombero" to 8.0, "demo" to 7.0)
        val base = mapOf("bombero" to 4.0, "demo" to 4.0)
        assertEquals(requested, trayAlignedAllocationA(base, requested, 15, plant))
    }

    @Test
    fun unaSolaBandeja_conPacaja_vaDeDia() {
        val requested = mapOf("bombero" to 8.0, "pacaja" to 7.0)
        val base = mapOf("bombero" to 4.0, "pacaja" to 0.0)
        val a = trayAlignedAllocationA(base, requested, 15, plant, restrictedTrip = mapOf("pacaja" to 2))
        assertEquals(0.0, a.values.sum())
    }

    @Test
    fun unaSolaBandeja_conNecesidadesOpuestas_laDecideLaEncargada() {
        val requested = mapOf("demo" to 8.0, "pacaja" to 7.0)
        val base = mapOf("demo" to 8.0, "pacaja" to 0.0)
        val a = trayAlignedAllocationA(
            base, requested, 15, plant, pinnedA = mapOf("demo" to 8.0), restrictedTrip = mapOf("pacaja" to 2)
        )
        assertEquals(base, a)
    }

    @Test
    fun panQueSoloSeHaceDeDia_seQuedaDeDia() {
        val requested = mapOf("bombero" to 15.0)
        val base = mapOf("bombero" to 0.0)
        assertEquals(base, trayAlignedAllocationA(base, requested, 15, plant, allowedInA = false))
    }

    @Test
    fun encargoDeLaTienda_noSeMueve() {
        val requested = mapOf("bombero" to 40.0, "demo" to 40.0)
        val base = mapOf("bombero" to 25.0, "demo" to 20.0)
        assertEquals(base, trayAlignedAllocationA(base, requested, 40, plant, pinnedA = mapOf("bombero" to 25.0)))
    }

    @Test
    fun totalQueNoCuadraOSinBandeja_noToca() {
        val requested = mapOf("bombero" to 50.0)
        val base = mapOf("bombero" to 25.0)
        assertEquals(base, trayAlignedAllocationA(base, requested, 40, plant))
        assertEquals(base, trayAlignedAllocationA(base, requested, 0, plant))
    }

    @Test
    fun nuncaMandaMasDeLoPedidoNiNegativo() {
        for (store in 0..60) for (other in 0..60) for (u in listOf(15, 20, 24, 40)) {
            val requested = mapOf("bombero" to store.toDouble(), "demo" to other.toDouble())
            val base = requested.mapValues { kotlin.math.round(it.value / 2.0) }
            val a = trayAlignedAllocationA(base, requested, u, plant)
            requested.forEach { (id, q) -> assertFalse((a[id] ?: 0.0) < 0.0 || (a[id] ?: 0.0) > q) }
        }
    }

    private fun proposal(total: Double, perTray: Int, store: Int) =
        TrayProposal(trayRoundingOf(total, perTray)!!, store).suggestedDelta

    @Test
    fun propuesta_laMasCercanaPosible() {
        assertEquals(-5, proposal(85.0, 40, store = 30))
        assertEquals(5, proposal(75.0, 40, store = 30))
        // Quitar 5 es lo cercano, pero la tienda solo pidió 2: sumar 35 no se decide solo.
        assertEquals(0, proposal(85.0, 40, store = 2))
        // Menos de media bandeja en total: completar o "No hacer" lo decide ella.
        assertEquals(0, proposal(8.0, 40, store = 8))
        assertEquals(10, proposal(30.0, 40, store = 0))
    }
}
