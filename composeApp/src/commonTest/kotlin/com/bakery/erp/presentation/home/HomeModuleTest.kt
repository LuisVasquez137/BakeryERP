package com.bakery.erp.presentation.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeModuleTest {

    @Test
    fun cada_modulo_esta_una_sola_vez_en_el_lanzador() {
        val inSections = ALL_SECTIONS.flatMap { s -> s.modules.map { it.module } }
        assertEquals(inSections.size, inSections.toSet().size, "módulo repetido en el lanzador")
        val missing = HomeModule.entries - inSections.toSet()
        assertTrue(missing.isEmpty(), "módulos que no aparecen en ninguna sección: $missing")
    }

    @Test
    fun los_titulos_no_se_repiten() {
        val titles = HomeModule.entries.map { it.title }
        assertEquals(titles.size, titles.toSet().size)
    }

    @Test
    fun un_acceso_directo_guardado_encuentra_su_modulo() {
        // Los accesos se guardan por título: el de cada módulo tiene que volver a él.
        HomeModule.entries.forEach { assertEquals(it, HomeModule.fromTitle(it.title)) }
        assertEquals(HomeModule.PUNTO_DE_VENTA, HomeModule.fromTitle("Punto de venta"))
        assertEquals(null, HomeModule.fromTitle("Módulo que ya no existe"))
    }
}
