package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlantTaskTest {
    private val pirujoAjo = Product(
        id = "aj", name = "Pirujo Con Ajo", unit = "Bolsa", isMadeForStock = true,
        transformFromProductId = "pm", transformFromProductName = "Pirujo con mantequilla", transformYield = 0.33
    )
    private val tostado = Product(
        id = "tos", name = "Pan tostado", isMadeForStock = true,
        transformFromProductId = "molde", transformYield = 1.5
    )
    private val tostadoIntegral = Product(
        id = "ti", name = "Pan Tostado Molde Integral", unit = "Unidad", isMadeForStock = true,
        transformFromProductId = "mi", transformFromProductName = "Pan molde integral", transformYield = 1.0
    )
    private val miga = Product(id = "mi", name = "Miga de pan", isMadeForStock = true, madeFromWaste = true)

    @Test
    fun `tipo de trabajo de planta`() {
        assertEquals(PlantTask.TRANSFORM, pirujoAjo.plantTask)
        assertEquals(PlantTask.FROM_WASTE, miga.plantTask)
        assertEquals(PlantTask.NONE, Product(id = "fr").plantTask)
    }

    @Test
    fun `tres pirujos por bolsa`() {
        assertEquals(3, pirujoAjo.transformSourcePerOutput)
        assertNull(tostado.transformSourcePerOutput)
    }

    @Test
    fun `el pedido va de tres en tres`() {
        assertNull(pirujoAjo.transformOrderError(30.0))
        assertNotNull(pirujoAjo.transformOrderError(31.0))
        // Lo que no va por bolsa no se valida.
        assertNull(tostado.transformOrderError(7.0))
    }

    @Test
    fun `30 pirujos son 10 bolsas y lo que no completa bolsa no se transforma`() {
        assertEquals(PlantTransformPlan(30.0, 10.0, 0.0), pirujoAjo.plantTransformPlan(30.0))
        assertEquals(PlantTransformPlan(27.0, 9.0, 2.0), pirujoAjo.plantTransformPlan(29.0))
    }

    @Test
    fun `el tostado lo embolsa servicio al cliente y el pirujo se transforma en el lote`() {
        assertTrue(tostado.bagsAtCounter)
        assertFalse(pirujoAjo.bagsAtCounter)
        assertFalse(miga.bagsAtCounter)
    }

    @Test
    fun `un molde da un tostado se transforma al cerrar el lote`() {
        assertEquals(1, tostadoIntegral.transformSourcePerOutput)
        assertFalse(tostadoIntegral.bagsAtCounter)
        assertEquals(PlantTransformPlan(4.0, 4.0, 0.0), tostadoIntegral.plantTransformPlan(4.0))
        assertNull(tostadoIntegral.transformOrderError(4.0))
    }
}
